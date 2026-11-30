package coop.campaign;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Archon track, answers 5a and 7a: hand a ship or some cargo straight to the partner.
 *
 * <p>One {@code COOP_GIFT} message per gift, reliable one-shot on the wire. The giver checks the link
 * first, sends, and only then removes the gift from its own fleet; a send that throws removes
 * nothing. The receiver adds the gift once per ledger id, so a transport replay gives nothing twice.
 *
 * <p>Nothing is lost between the two. The transport acknowledges a gift on arrival, before it is
 * added, so the receiver keeps one it could not add ({@link #tick} retries it each frame for
 * {@link #RETRY_FRAMES} frames) and then sends it back to the giver under a {@code return-} id. The
 * giver remembers what it sent, and a gift the transport discards undelivered ({@link #onDiscarded})
 * goes back into the giver's fleet, the same trade-off the credit transfer makes.
 *
 * <p>Body: {@code kind|ledgerId|payload}, {@link CoopDelimited} escaped. A ship's payload is one
 * {@link CoopShipDetail} line (the full refit, D-mods, S-mods, hull, CR, name, modules). The
 * captain stays with the giver, as vanilla keeps an officer when a ship is stored. Cargo's payload
 * is newline-separated stacks of {@code type|id|data|quantity}.
 *
 * <p>Pure apart from {@link Engine} and {@link Link}.
 */
public final class CoopGift {

    public static final String SHIP = "S";
    public static final String CARGO = "C";
    /** Ledger ids remembered for dedup; one session never sends anywhere near this many gifts. */
    static final int LEDGER_CAPACITY = 512;
    /** Frames a gift that could not be added is retried before it goes back (about 5 s). */
    static final int RETRY_FRAMES = 300;
    /** Ledger id prefix of a gift sent back by a receiver that could not take it. Never bounced. */
    static final String RETURN_PREFIX = "return-";

    /** One cargo stack: a vanilla {@code CargoItemType} name, an id, special data or "", a count. */
    public record Stack(String type, String id, String data, float quantity) {
        public Stack {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(id, "id");
            data = data == null ? "" : data;
            if (!(quantity > 0f) || Float.isInfinite(quantity)) {
                throw new IllegalArgumentException("bad quantity " + quantity);
            }
        }
    }

    /** A decoded gift. Exactly one of {@code shipDetail} and {@code stacks} is meaningful. */
    public record Gift(String kind, String ledgerId, String shipDetail, List<Stack> stacks) {
    }

    /** This engine's fleet. */
    public interface Engine {
        /** Adds the decoded ship to this player's fleet; false when it cannot be built here. */
        boolean addShip(String encodedDetail);

        /** Adds the stacks to this player's cargo; false when nothing could be added. */
        boolean addCargo(List<Stack> stacks);

        /** A line for the player. */
        void notifyPlayer(String text);
    }

    /** The outbound half. */
    public interface Link {
        boolean canSend();

        String mintLedgerId();

        void send(String body);
    }

    private static CoopGift active;

    private final Engine engine;
    private final Link link;
    private final LinkedHashSet<String> applied = new LinkedHashSet<>();
    /** Gifts this side sent and may have to take back: ledger id to {kind, payload}. */
    private final LinkedHashMap<String, String[]> sent = new LinkedHashMap<>();
    /** Gifts (received, returned or refunded) that could not be added yet, oldest first. */
    private final LinkedHashMap<String, Pending> pending = new LinkedHashMap<>();

    /** A gift waiting to be added here. {@code refund}: our own gift coming back to us. */
    private static final class Pending {
        final Gift gift;
        final boolean refund;
        int frames;

        Pending(Gift gift, boolean refund) {
            this.gift = gift;
            this.refund = refund;
        }
    }

    public CoopGift(Engine engine, Link link) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.link = Objects.requireNonNull(link, "link");
    }

    public static void install(CoopGift gift) {
        active = gift;
    }

    /** The live instance, for the exchange dialog; null with no session. */
    public static CoopGift active() {
        return active;
    }

    public boolean canSend() {
        try {
            return link.canSend();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    // ---- sending -------------------------------------------------------------------------------

    /**
     * Sends a ship. {@code removeFromGiver} runs only after the send succeeded.
     *
     * @return true when the ship left this fleet
     */
    public boolean giveShip(String encodedDetail, Runnable removeFromGiver) {
        if (encodedDetail == null || encodedDetail.isEmpty()) {
            return false;
        }
        return give(SHIP, encodedDetail, removeFromGiver);
    }

    /** Sends cargo. {@code removeFromGiver} runs only after the send succeeded. */
    public boolean giveCargo(List<Stack> stacks, Runnable removeFromGiver) {
        if (stacks == null || stacks.isEmpty()) {
            return false;
        }
        return give(CARGO, encodeStacks(stacks), removeFromGiver);
    }

    private boolean give(String kind, String payload, Runnable removeFromGiver) {
        if (!canSend()) {
            engine.notifyPlayer("Your partner is not connected; nothing was sent");
            return false;
        }
        String ledgerId;
        try {
            ledgerId = link.mintLedgerId();
            link.send(encode(kind, ledgerId, payload));
        } catch (RuntimeException ex) {
            engine.notifyPlayer("The gift could not be sent; you kept it");
            return false;
        }
        sent.put(ledgerId, new String[]{kind, payload});
        while (sent.size() > LEDGER_CAPACITY) {
            sent.remove(sent.keySet().iterator().next());
        }
        removeFromGiver.run();
        // The partner's look at this hold, and this side's, should not wait for the next poll (fork #75).
        CoopPartnerInventory.refreshSoon();
        return true;
    }

    /**
     * The transport threw one of our gifts away undelivered (session end, shutdown, a full queue):
     * it goes back into this fleet. A gift the partner added whose acknowledgement died with the
     * socket comes back too; that is the accepted cost, as for a credit gift.
     */
    public void onDiscarded(String body, String cause) {
        Gift gift;
        try {
            gift = decode(body);
        } catch (RuntimeException ex) {
            return;
        }
        String[] mine = sent.remove(gift.ledgerId());
        if (mine == null) {
            return; // not ours, or already taken back
        }
        coop.util.CoopLog.warn(CoopGift.class, "Coop gift " + gift.ledgerId() + " was not delivered ("
                + cause + "); returning it to this fleet");
        Pending back = new Pending(gift, true);
        pending.put(RETURN_PREFIX + gift.ledgerId(), back);
        attempt(RETURN_PREFIX + gift.ledgerId(), back);
    }

    // ---- receiving -----------------------------------------------------------------------------

    /** Applies one inbound body. Returns true when something was added. */
    public boolean receive(String body) {
        Gift gift;
        try {
            gift = decode(body);
        } catch (RuntimeException ex) {
            engine.notifyPlayer("A gift from your partner could not be read");
            return false;
        }
        if (applied.contains(gift.ledgerId())) {
            return false;
        }
        Pending waiting = pending.get(gift.ledgerId());
        if (waiting == null) {
            waiting = new Pending(gift, false);
            pending.put(gift.ledgerId(), waiting);
        }
        return attempt(gift.ledgerId(), waiting);
    }

    /**
     * Per campaign frame: retries gifts that could not be added (no fleet in a respawn window, a
     * full cargo hold). After {@link #RETRY_FRAMES} a partner's gift is sent back to them; our own
     * returned or refunded gift is given up with a line for the player.
     */
    public void tick() {
        if (pending.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Pending> e : new ArrayList<>(pending.entrySet())) {
            Pending p = e.getValue();
            if (attempt(e.getKey(), p)) {
                continue;
            }
            p.frames++;
            if (p.frames < RETRY_FRAMES) {
                continue;
            }
            if (p.refund || p.gift.ledgerId().startsWith(RETURN_PREFIX)) {
                pending.remove(e.getKey());
                markApplied(e.getKey());
                coop.util.CoopLog.warn(CoopGift.class, "Coop gift " + e.getKey() + " could not be added"
                        + " back to this fleet; it is lost");
                engine.notifyPlayer("A returned gift could not be added to your fleet and was lost");
            } else if (canSend()) {
                try {
                    link.send(encode(p.gift.kind(), RETURN_PREFIX + p.gift.ledgerId(), payloadOf(p.gift)));
                } catch (RuntimeException ex) {
                    continue; // try again next frame
                }
                pending.remove(e.getKey());
                markApplied(e.getKey());
                engine.notifyPlayer("A gift from your partner could not be added here; it was sent back");
            }
        }
    }

    /** Gifts waiting to be added, for the bridge and tests. */
    public int pendingCount() {
        return pending.size();
    }

    private boolean attempt(String key, Pending p) {
        boolean added;
        try {
            added = SHIP.equals(p.gift.kind()) ? engine.addShip(p.gift.shipDetail())
                    : engine.addCargo(p.gift.stacks());
        } catch (RuntimeException | LinkageError ex) {
            // Unknown how far the add got: never retry into a possible duplicate.
            coop.util.CoopLog.warn(CoopGift.class, "Coop gift " + key + " threw while being added", ex);
            added = true;
        }
        if (!added) {
            return false;
        }
        pending.remove(key);
        markApplied(key);
        CoopPartnerInventory.refreshSoon();
        if (p.refund) {
            engine.notifyPlayer("A gift could not reach your partner; it is back with you");
        }
        return true;
    }

    private void markApplied(String ledgerId) {
        applied.add(ledgerId);
        while (applied.size() > LEDGER_CAPACITY) {
            applied.remove(applied.iterator().next());
        }
    }

    private static String payloadOf(Gift gift) {
        return SHIP.equals(gift.kind()) ? gift.shipDetail() : encodeStacks(gift.stacks());
    }

    // ---- codec ---------------------------------------------------------------------------------

    static String encode(String kind, String ledgerId, String payload) {
        return CoopDelimited.field(kind) + "|" + CoopDelimited.field(ledgerId) + "|"
                + CoopDelimited.field(payload);
    }

    static Gift decode(String body) {
        List<String> f = CoopDelimited.split(Objects.requireNonNull(body, "body"));
        if (f.size() != 3 || f.get(1).isEmpty()) {
            throw new IllegalArgumentException("malformed gift");
        }
        String kind = f.get(0);
        if (SHIP.equals(kind)) {
            return new Gift(kind, f.get(1), f.get(2), List.of());
        }
        if (CARGO.equals(kind)) {
            return new Gift(kind, f.get(1), "", decodeStacks(f.get(2)));
        }
        throw new IllegalArgumentException("unknown gift kind " + kind);
    }

    static String encodeStacks(List<Stack> stacks) {
        StringBuilder out = new StringBuilder();
        for (Stack s : stacks) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(CoopDelimited.field(s.type())).append('|').append(CoopDelimited.field(s.id()))
                    .append('|').append(CoopDelimited.field(s.data())).append('|')
                    .append(Float.toString(s.quantity()));
        }
        return out.toString();
    }

    static List<Stack> decodeStacks(String text) {
        if (text == null || text.isEmpty()) {
            return Collections.emptyList();
        }
        List<Stack> out = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            List<String> f = CoopDelimited.split(line);
            if (f.size() != 4) {
                throw new IllegalArgumentException("malformed stack");
            }
            out.add(new Stack(f.get(0), f.get(1), f.get(2), Float.parseFloat(f.get(3))));
        }
        return out;
    }
}
