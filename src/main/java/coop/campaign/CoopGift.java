package coop.campaign;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;

/**
 * Archon track, answers 5a and 7a: hand a ship or some cargo straight to the partner.
 *
 * <p>One {@code COOP_GIFT} message per gift, reliable one-shot on the wire. The giver checks the link
 * first, sends, and only then removes the gift from its own fleet; a send that throws removes
 * nothing. The receiver adds the gift once per ledger id, so a transport replay gives nothing twice.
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
        removeFromGiver.run();
        return true;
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
        boolean added = SHIP.equals(gift.kind()) ? engine.addShip(gift.shipDetail())
                : engine.addCargo(gift.stacks());
        if (added) {
            applied.add(gift.ledgerId());
            while (applied.size() > LEDGER_CAPACITY) {
                applied.remove(applied.iterator().next());
            }
        }
        return added;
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
