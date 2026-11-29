package coop.campaign;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Archon track ({@code coop.partnerInventory}): each player can look at the other's cargo. Ships need
 * nothing new: the partner's mirror fleet already holds every ship, officer, CR and hull state, and
 * with this rule on {@code FLEET_REFIT} carries the real loadouts too (see the pump's refit broadcast).
 *
 * <p><b>Read-only by construction.</b> Each side sends {@code CARGO_VIEW}, a whole picture of its own
 * cargo hold, and the receiver only ever draws it: it builds a throwaway cargo object for the intel
 * page and the Partner Exchange "View partner's cargo" screen, attached to no fleet. Nothing here
 * adds, removes or moves an item on either side. Moving items stays the job of {@link CoopGift}.
 *
 * <p><b>When it is sent.</b> The local hold is read every {@link #POLL_MILLIS}; the picture goes out
 * when it changed, every {@link #RESEND_MILLIS} anyway, and at once after a session start or resume.
 * Quantities are rounded to {@link #QUANTITY_STEP} first, so fuel burning off a little every frame in
 * hyperspace does not count as a change on every poll. The message is coalesced whole state: a lost
 * or superseded copy costs only the wait for the next one.
 *
 * <p>Engine-free: the game is read through {@link Engine}, so the rules are unit-tested without a
 * sector. {@link CoopPartnerInventoryLive} is the one implementation that talks to {@code Global}.
 */
public final class CoopPartnerInventory {

    /** Format tag on the first line of every body. */
    public static final String HEADER = "INV1";
    /** How often the local hold is read. */
    public static final long POLL_MILLIS = 5_000L;
    /** A full resend even with no change, so a lost or pre-join copy heals. */
    public static final long RESEND_MILLIS = 30_000L;
    /** Quantities are rounded to this step before sending (cargo screens show whole units). */
    public static final float QUANTITY_STEP = 1f;
    /** At most this many stacks go out; a hold with more is cut, and says so. */
    public static final int MAX_STACKS = 400;

    private static final int HEADER_FIELDS = 8;

    /** The game, as this feature needs it. */
    public interface Engine {
        /** Whether {@code coop.partnerInventory} is in force (Archon mode and its own switch). */
        boolean ruleOn();

        /** This player's hold now, or null when there is no fleet to read. */
        Hold localHold();
    }

    /**
     * One player's hold. Credits ride along for the shared-wallet-off case; with the shared wallet on
     * both numbers are the same.
     *
     * @param stacks    every stack, each quantity already rounded (see {@link #rounded})
     * @param truncated how many stacks were left out past {@link #MAX_STACKS}
     */
    public record Hold(long credits, int cargoUsed, int cargoMax, int fuelMax, int personnelUsed,
                       int personnelMax, List<CoopGift.Stack> stacks, int truncated) {
        public Hold {
            stacks = stacks == null ? List.of() : List.copyOf(stacks);
            truncated = Math.max(0, truncated);
        }

        /** The quantity of one commodity, 0 when the hold has none. */
        public float commodity(String commodityId) {
            float total = 0f;
            for (CoopGift.Stack stack : stacks) {
                if (RESOURCES.equals(stack.type()) && stack.id().equals(commodityId)) {
                    total += stack.quantity();
                }
            }
            return total;
        }

        public String encode() {
            StringBuilder out = new StringBuilder(64 + stacks.size() * 32);
            out.append(HEADER)
                    .append('|').append(credits)
                    .append('|').append(cargoUsed)
                    .append('|').append(cargoMax)
                    .append('|').append(fuelMax)
                    .append('|').append(personnelUsed)
                    .append('|').append(personnelMax)
                    .append('|').append(truncated);
            if (!stacks.isEmpty()) {
                out.append('\n').append(CoopGift.encodeStacks(stacks));
            }
            return out.toString();
        }

        /** Reads a body; throws {@link IllegalArgumentException} on anything malformed. */
        public static Hold decode(String body) {
            Objects.requireNonNull(body, "body");
            int newline = body.indexOf('\n');
            String head = newline < 0 ? body : body.substring(0, newline);
            List<String> f = CoopDelimited.split(head);
            if (f.size() != HEADER_FIELDS || !HEADER.equals(f.get(0))) {
                throw new IllegalArgumentException("not a cargo view");
            }
            try {
                List<CoopGift.Stack> stacks = newline < 0 ? List.of()
                        : CoopGift.decodeStacks(body.substring(newline + 1));
                return new Hold(Long.parseLong(f.get(1)), Integer.parseInt(f.get(2)),
                        Integer.parseInt(f.get(3)), Integer.parseInt(f.get(4)), Integer.parseInt(f.get(5)),
                        Integer.parseInt(f.get(6)), stacks, Integer.parseInt(f.get(7)));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("bad number in a cargo view", ex);
            }
        }
    }

    /** The partner's last hold, when it arrived (this engine's clock), and in which session. */
    public record Received(Hold hold, long receivedAtMillis, String sessionId) {
    }

    /** Vanilla's {@code CargoItemType.RESOURCES}, the commodity stacks. */
    public static final String RESOURCES = "RESOURCES";

    private static volatile CoopPartnerInventory active;

    private final Engine engine;
    private long lastPollAt = Long.MIN_VALUE;
    private long lastSentAt = Long.MIN_VALUE;
    private String lastSentBody;
    private String sessionId;
    private boolean rearmed = true;
    private int sentCount;
    private volatile Received received;

    public CoopPartnerInventory(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /** Makes this the instance the intel page and the exchange dialog read. */
    public static void install(CoopPartnerInventory inventory) {
        active = inventory;
    }

    /** The live instance; null before any session pump was built. */
    public static CoopPartnerInventory active() {
        return active;
    }

    /**
     * What the screens show: the partner's last hold while the rule is in force, else null. The
     * rule is read on this side; the guest follows the host's value, so both agree.
     */
    public static Received partnerView() {
        CoopPartnerInventory inventory = active;
        if (inventory == null) {
            return null;
        }
        try {
            return inventory.engine.ruleOn() ? inventory.received : null;
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** Whether the look-only views are offered now: a live instance and the rule in force. */
    public static boolean viewOn() {
        CoopPartnerInventory inventory = active;
        return inventory != null && inventory.ruleOn();
    }

    /** The next poll sends the whole picture whatever it holds: a session started or resumed. */
    public void rearm() {
        rearmed = true;
        lastPollAt = Long.MIN_VALUE;
    }

    /**
     * One poll, throttled to {@link #POLL_MILLIS}: the body to send now, or null.
     *
     * @param sessionId the live session; a new id forgets the old partner's hold and sends at once
     */
    public String tick(long nowMillis, String sessionId) {
        if (!Objects.equals(this.sessionId, sessionId)) {
            this.sessionId = sessionId;
            // The last session's partner is not this one's. A picture this session already
            // brought (the inbound drain runs before this tick) stays.
            Received kept = received;
            if (kept != null && !Objects.equals(kept.sessionId(), sessionId)) {
                received = null;
            }
            lastSentBody = null;
            rearm();
        }
        if (lastPollAt != Long.MIN_VALUE && nowMillis - lastPollAt < POLL_MILLIS) {
            return null;
        }
        lastPollAt = nowMillis;
        if (!engine.ruleOn()) {
            // Off: send nothing, and owe the partner a fresh picture the moment it comes back on.
            rearmed = true;
            return null;
        }
        Hold hold = engine.localHold();
        if (hold == null) {
            return null;
        }
        String body = hold.encode();
        boolean due = rearmed || !body.equals(lastSentBody)
                || lastSentAt == Long.MIN_VALUE || nowMillis - lastSentAt >= RESEND_MILLIS;
        if (!due) {
            return null;
        }
        rearmed = false;
        lastSentBody = body;
        lastSentAt = nowMillis;
        sentCount++;
        return body;
    }

    /**
     * Keeps the partner's picture. A body that does not decode throws and the previous picture
     * stays; the next resend replaces it.
     *
     * @param sessionId the session the picture arrived in
     */
    public Hold receive(String body, long nowMillis, String sessionId) {
        Hold hold = Hold.decode(body);
        received = new Received(hold, nowMillis, sessionId);
        return hold;
    }

    /** The partner's last picture, whatever the rule says (for the bridge). */
    public Received received() {
        return received;
    }

    public int sentCount() {
        return sentCount;
    }

    public long lastSentAt() {
        return lastSentAt;
    }

    public boolean ruleOn() {
        try {
            return engine.ruleOn();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    // ---- words ---------------------------------------------------------------------------------

    /**
     * One sentence for the intel page and the exchange dialog, for example "Fuel 450 of 600,
     * supplies 320, crew 210, marines 50 (260 of 400 berths), cargo 820 of 1,200 used."
     */
    public static String summary(Hold hold) {
        if (hold == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        out.append("Fuel ").append(number(hold.commodity("fuel")));
        if (hold.fuelMax() > 0) {
            out.append(" of ").append(number(hold.fuelMax()));
        }
        out.append(", supplies ").append(number(hold.commodity("supplies")));
        out.append(", crew ").append(number(hold.commodity("crew")));
        out.append(", marines ").append(number(hold.commodity("marines")));
        if (hold.personnelMax() > 0) {
            out.append(" (").append(number(hold.personnelUsed())).append(" of ")
                    .append(number(hold.personnelMax())).append(" berths)");
        }
        out.append(", cargo ").append(number(hold.cargoUsed()));
        if (hold.cargoMax() > 0) {
            out.append(" of ").append(number(hold.cargoMax()));
        }
        out.append(" used.");
        return out.toString();
    }

    /** "just now", "40 seconds ago", "3 minutes ago": how old the partner's picture is. */
    public static String age(long receivedAtMillis, long nowMillis) {
        long seconds = Math.max(0L, (nowMillis - receivedAtMillis) / 1000L);
        if (seconds < 10L) {
            return "just now";
        }
        if (seconds < 120L) {
            return seconds + " seconds ago";
        }
        return (seconds / 60L) + " minutes ago";
    }

    /** A whole number with thousands commas, as the game's own screens write it. */
    static String number(double value) {
        return String.format(Locale.ROOT, "%,d", Math.round(value));
    }

    // ---- helpers for the engine half ------------------------------------------------------------

    /** {@code quantity} rounded to {@link #QUANTITY_STEP}; 0 for anything that rounds away. */
    public static float rounded(float quantity) {
        if (!(quantity > 0f) || Float.isInfinite(quantity)) {
            return 0f;
        }
        return Math.round(quantity / QUANTITY_STEP) * QUANTITY_STEP;
    }

    /**
     * Rounds every stack and drops the ones that round to nothing, keeping the first
     * {@link #MAX_STACKS}. Returns the kept stacks; {@code cut[0]} gets how many were left out.
     */
    public static List<CoopGift.Stack> prepare(List<CoopGift.Stack> stacks, int[] cut) {
        List<CoopGift.Stack> out = new ArrayList<>();
        int left = 0;
        if (stacks != null) {
            for (CoopGift.Stack stack : stacks) {
                if (stack == null) {
                    continue;
                }
                float q = rounded(stack.quantity());
                if (q <= 0f) {
                    continue;
                }
                if (out.size() >= MAX_STACKS) {
                    left++;
                    continue;
                }
                out.add(new CoopGift.Stack(stack.type(), stack.id(), stack.data(), q));
            }
        }
        if (cut != null && cut.length > 0) {
            cut[0] = left;
        }
        return out;
    }
}
