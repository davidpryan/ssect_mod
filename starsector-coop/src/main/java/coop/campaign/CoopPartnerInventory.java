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

    /** Format tag on the first line of every body this build sends. */
    public static final String HEADER = "INV2";
    /** The first format (PR #46): the head line, then bare stack lines; still read. */
    public static final String HEADER_V1 = "INV1";
    /** How often the local hold is read. */
    public static final long POLL_MILLIS = 5_000L;
    /** A full resend even with no change, so a lost or pre-join copy heals. */
    public static final long RESEND_MILLIS = 30_000L;
    /** Quantities are rounded to this step before sending (cargo screens show whole units). */
    public static final float QUANTITY_STEP = 1f;
    /** At most this many stacks go out; a hold with more is cut, and says so. */
    public static final int MAX_STACKS = 400;
    /** At most this many storage lockers go out (#84). */
    public static final int MAX_LOCKERS = 30;
    /** At most this many stacks per locker; a locker with more is cut, and says so. */
    public static final int MAX_LOCKER_STACKS = 120;
    /** At most this many stored ships are named per locker. */
    public static final int MAX_LOCKER_SHIPS = 60;
    /** At most this many unassigned officers go out (#84). */
    public static final int MAX_OFFICERS = 40;

    private static final int HEADER_FIELDS = 8;

    /** Line tags in an {@link #HEADER} body. Unknown tags are skipped, so a later build can add one. */
    static final String TAG_CARGO = "C";
    static final String TAG_LOCKER = "L";
    static final String TAG_LOCKER_STACK = "l";
    static final String TAG_LOCKER_SHIP = "s";
    static final String TAG_OFFICER = "O";
    /** The sender's fleet logistics (fork #41); optional, an older sender has none. */
    static final String TAG_LOGISTICS = "F";

    /** The game, as this feature needs it. */
    public interface Engine {
        /** Whether {@code coop.partnerInventory} is in force (Archon mode and its own switch). */
        boolean ruleOn();

        /** This player's hold now, or null when there is no fleet to read. */
        Hold localHold();
    }

    /**
     * One market's storage locker as the sender's game has it (#84). Storage is shared, so on the
     * host this is the canonical locker; on the guest it is what that game last saw.
     *
     * @param ships     the stored ships, each as "name (hull)", at most {@link #MAX_LOCKER_SHIPS}
     * @param truncated how many stacks and ships were left out past the limits
     */
    public record Locker(String marketId, String marketName, List<CoopGift.Stack> stacks, List<String> ships,
                         int truncated) {
        public Locker {
            marketId = CoopDelimited.normalize(marketId);
            marketName = CoopDelimited.normalize(marketName);
            stacks = stacks == null ? List.of() : List.copyOf(stacks);
            ships = ships == null ? List.of() : List.copyOf(ships);
            truncated = Math.max(0, truncated);
        }

        public boolean isEmpty() {
            return stacks.isEmpty() && ships.isEmpty();
        }
    }

    /** One officer skill, by its display name; elite when the skill is at level 2. */
    public record Skill(String name, boolean elite) {
        public Skill {
            name = CoopDelimited.normalize(name);
        }
    }

    /** An officer on the sender's books with no ship to captain (#84). */
    public record Officer(String name, int level, String personality, List<Skill> skills) {
        public Officer {
            name = CoopDelimited.normalize(name);
            personality = CoopDelimited.normalize(personality);
            skills = skills == null ? List.of() : List.copyOf(skills);
        }
    }

    /**
     * What the sender's own game says its fleet uses (fork #41). The receiver cannot work these out
     * from the mirror fleet: skills, hullmods and the real CR are the owner's, not the mirror's.
     *
     * @param suppliesPerDay   {@code FleetLogisticsAPI.getTotalSuppliesPerDay}, repairs included
     * @param fuelPerLightYear {@code FleetLogisticsAPI.getFuelCostPerLightYear}
     * @param crewNeeded       {@code FleetDataAPI.getMinCrew}, the skeleton crew of every ship
     * @param repairing        whether any ship is still repairing or recovering CR
     */
    public record Logistics(float suppliesPerDay, float fuelPerLightYear, int crewNeeded, boolean repairing) {
        public Logistics {
            suppliesPerDay = tenths(suppliesPerDay);
            fuelPerLightYear = tenths(fuelPerLightYear);
            crewNeeded = Math.max(0, crewNeeded);
        }

        /** Rounded to a tenth, so a picture does not change on every poll; 0 for anything not positive. */
        static float tenths(float value) {
            if (!(value > 0f) || Float.isInfinite(value)) {
                return 0f;
            }
            return Math.round(value * 10f) / 10f;
        }
    }

    /**
     * One player's hold. Credits ride along for the shared-wallet-off case; with the shared wallet on
     * both numbers are the same. The storage lockers and the spare officers ride with it (#84).
     *
     * @param stacks    every stack, each quantity already rounded (see {@link #rounded})
     * @param truncated how many stacks were left out past {@link #MAX_STACKS}
     * @param storage   every storage locker with something in it, see {@link Locker}
     * @param officers  the officers with no ship, see {@link Officer}
     * @param logistics the sender's fleet logistics, or null when it sent none (fork #41)
     */
    public record Hold(long credits, int cargoUsed, int cargoMax, int fuelMax, int personnelUsed,
                       int personnelMax, List<CoopGift.Stack> stacks, int truncated, List<Locker> storage,
                       List<Officer> officers, Logistics logistics) {
        public Hold {
            stacks = stacks == null ? List.of() : List.copyOf(stacks);
            truncated = Math.max(0, truncated);
            storage = storage == null ? List.of() : List.copyOf(storage);
            officers = officers == null ? List.of() : List.copyOf(officers);
        }

        /** A hold with no logistics line (the #84 shape). */
        public Hold(long credits, int cargoUsed, int cargoMax, int fuelMax, int personnelUsed,
                    int personnelMax, List<CoopGift.Stack> stacks, int truncated, List<Locker> storage,
                    List<Officer> officers) {
            this(credits, cargoUsed, cargoMax, fuelMax, personnelUsed, personnelMax, stacks, truncated,
                    storage, officers, null);
        }

        /** A hold with no storage and no spare officers (the PR #46 shape). */
        public Hold(long credits, int cargoUsed, int cargoMax, int fuelMax, int personnelUsed,
                    int personnelMax, List<CoopGift.Stack> stacks, int truncated) {
            this(credits, cargoUsed, cargoMax, fuelMax, personnelUsed, personnelMax, stacks, truncated,
                    List.of(), List.of());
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

        /** How much of one item (type, id and data all match) the hold has; 0 when none. */
        public float quantityOf(String type, String id, String data) {
            float total = 0f;
            for (CoopGift.Stack stack : stacks) {
                if (stack.type().equals(type) && stack.id().equals(id)
                        && stack.data().equals(CoopDelimited.normalize(data))) {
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
            for (CoopGift.Stack stack : stacks) {
                out.append('\n').append(TAG_CARGO).append('|').append(stackFields(stack));
            }
            for (Locker locker : storage) {
                out.append('\n').append(TAG_LOCKER).append('|').append(CoopDelimited.field(locker.marketId()))
                        .append('|').append(CoopDelimited.field(locker.marketName()))
                        .append('|').append(locker.truncated());
                for (CoopGift.Stack stack : locker.stacks()) {
                    out.append('\n').append(TAG_LOCKER_STACK).append('|').append(stackFields(stack));
                }
                for (String ship : locker.ships()) {
                    out.append('\n').append(TAG_LOCKER_SHIP).append('|').append(CoopDelimited.field(ship));
                }
            }
            for (Officer officer : officers) {
                out.append('\n').append(TAG_OFFICER).append('|').append(CoopDelimited.field(officer.name()))
                        .append('|').append(officer.level())
                        .append('|').append(CoopDelimited.field(officer.personality()))
                        .append('|').append(CoopDelimited.field(encodeSkills(officer.skills())));
            }
            if (logistics != null) {
                out.append('\n').append(TAG_LOGISTICS)
                        .append('|').append(Float.toString(logistics.suppliesPerDay()))
                        .append('|').append(Float.toString(logistics.fuelPerLightYear()))
                        .append('|').append(logistics.crewNeeded())
                        .append('|').append(logistics.repairing() ? '1' : '0');
            }
            return out.toString();
        }

        /**
         * Reads a body, either format; throws {@link IllegalArgumentException} on anything malformed.
         * Lines with a tag this build does not know (the partner's requests among them, read by
         * {@link CoopPartnerRequests}) are skipped.
         */
        public static Hold decode(String body) {
            Objects.requireNonNull(body, "body");
            int newline = body.indexOf('\n');
            String head = newline < 0 ? body : body.substring(0, newline);
            List<String> f = CoopDelimited.split(head);
            if (f.size() != HEADER_FIELDS || !(HEADER.equals(f.get(0)) || HEADER_V1.equals(f.get(0)))) {
                throw new IllegalArgumentException("not a cargo view");
            }
            try {
                String rest = newline < 0 ? "" : body.substring(newline + 1);
                List<CoopGift.Stack> stacks = new ArrayList<>();
                List<Locker> storage = new ArrayList<>();
                List<Officer> officers = new ArrayList<>();
                Logistics[] logistics = new Logistics[1];
                if (HEADER_V1.equals(f.get(0))) {
                    stacks.addAll(CoopGift.decodeStacks(rest));
                } else if (!rest.isEmpty()) {
                    decodeLines(rest, stacks, storage, officers, logistics);
                }
                return new Hold(Long.parseLong(f.get(1)), Integer.parseInt(f.get(2)),
                        Integer.parseInt(f.get(3)), Integer.parseInt(f.get(4)), Integer.parseInt(f.get(5)),
                        Integer.parseInt(f.get(6)), stacks, Integer.parseInt(f.get(7)), storage, officers,
                        logistics[0]);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("bad number in a cargo view", ex);
            }
        }

        private static void decodeLines(String rest, List<CoopGift.Stack> stacks, List<Locker> storage,
                                        List<Officer> officers, Logistics[] logistics) {
            String lockerId = null;
            String lockerName = null;
            int lockerCut = 0;
            List<CoopGift.Stack> lockerStacks = null;
            List<String> lockerShips = null;
            for (String line : rest.split("\n", -1)) {
                List<String> f = CoopDelimited.split(line);
                String tag = f.get(0);
                switch (tag) {
                    case TAG_CARGO -> stacks.add(stackOf(f));
                    case TAG_LOCKER -> {
                        if (lockerStacks != null) {
                            storage.add(new Locker(lockerId, lockerName, lockerStacks, lockerShips, lockerCut));
                        }
                        need(f, 4, "locker");
                        lockerId = f.get(1);
                        lockerName = f.get(2);
                        lockerCut = Integer.parseInt(f.get(3));
                        lockerStacks = new ArrayList<>();
                        lockerShips = new ArrayList<>();
                    }
                    case TAG_LOCKER_STACK -> {
                        if (lockerStacks == null) {
                            throw new IllegalArgumentException("a locker stack before its locker");
                        }
                        lockerStacks.add(stackOf(f));
                    }
                    case TAG_LOCKER_SHIP -> {
                        if (lockerShips == null) {
                            throw new IllegalArgumentException("a stored ship before its locker");
                        }
                        need(f, 2, "stored ship");
                        lockerShips.add(f.get(1));
                    }
                    case TAG_OFFICER -> {
                        need(f, 5, "officer");
                        officers.add(new Officer(f.get(1), Integer.parseInt(f.get(2)), f.get(3),
                                decodeSkills(f.get(4))));
                    }
                    case TAG_LOGISTICS -> {
                        // At least the four fields this build writes; a later build may add more.
                        if (f.size() < 5) {
                            throw new IllegalArgumentException("malformed logistics");
                        }
                        logistics[0] = new Logistics(Float.parseFloat(f.get(1)), Float.parseFloat(f.get(2)),
                                Integer.parseInt(f.get(3)), "1".equals(f.get(4)));
                    }
                    default -> {
                        // a request line (CoopPartnerRequests) or a later build's addition
                    }
                }
            }
            if (lockerStacks != null) {
                storage.add(new Locker(lockerId, lockerName, lockerStacks, lockerShips, lockerCut));
            }
        }
    }

    // ---- line codec shared with CoopPartnerRequests ----------------------------------------------

    /** A stack as four escaped fields: type, id, data, quantity. */
    static String stackFields(CoopGift.Stack stack) {
        return CoopDelimited.field(stack.type()) + '|' + CoopDelimited.field(stack.id()) + '|'
                + CoopDelimited.field(stack.data()) + '|' + Float.toString(stack.quantity());
    }

    /** The stack in fields 1 to 4 of a tagged line. */
    static CoopGift.Stack stackOf(List<String> f) {
        return stackAt(f, 1, 5);
    }

    /** The stack in fields {@code from} to {@code from + 3}, the line having exactly {@code size} fields. */
    static CoopGift.Stack stackAt(List<String> f, int from, int size) {
        need(f, size, "stack");
        try {
            return new CoopGift.Stack(f.get(from), f.get(from + 1), f.get(from + 2),
                    Float.parseFloat(f.get(from + 3)));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("bad quantity", ex);
        }
    }

    private static void need(List<String> f, int size, String what) {
        if (f.size() != size) {
            throw new IllegalArgumentException("malformed " + what);
        }
    }

    /** Skills as one nested field: each entry is "+name" (elite) or "-name". */
    static String encodeSkills(List<Skill> skills) {
        StringBuilder out = new StringBuilder();
        for (Skill skill : skills) {
            if (out.length() > 0) {
                out.append('|');
            }
            out.append(CoopDelimited.field((skill.elite() ? "+" : "-") + skill.name()));
        }
        return out.toString();
    }

    static List<Skill> decodeSkills(String text) {
        List<Skill> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String entry : CoopDelimited.split(text)) {
            if (entry.length() < 2 || (entry.charAt(0) != '+' && entry.charAt(0) != '-')) {
                throw new IllegalArgumentException("malformed skill");
            }
            out.add(new Skill(entry.substring(1), entry.charAt(0) == '+'));
        }
        return out;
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
    private int requestChangesPolled;
    private volatile Received received;
    private final CoopPartnerRequests requests = new CoopPartnerRequests();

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

    /**
     * The live instance's next tick reads the hold without waiting out {@link #POLL_MILLIS}, and
     * sends it if it changed: a gift just left or landed (fork #75). Never fails.
     */
    public static void refreshSoon() {
        CoopPartnerInventory inventory = active;
        if (inventory != null) {
            inventory.lastPollAt = Long.MIN_VALUE;
        }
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
            boolean keptIsThisSessions = kept != null && Objects.equals(kept.sessionId(), sessionId);
            if (!keptIsThisSessions) {
                received = null;
            }
            // Requests belong to one session: a new partner never sees, or answers, the old one's.
            requests.newSession(keptIsThisSessions);
            lastSentBody = null;
            rearm();
        }
        // A request, a withdrawal or an answer goes out at once rather than with the next poll (fork #75).
        boolean requestsMoved = requests.changeCount() != requestChangesPolled;
        if (!requestsMoved && lastPollAt != Long.MIN_VALUE && nowMillis - lastPollAt < POLL_MILLIS) {
            return null;
        }
        requestChangesPolled = requests.changeCount();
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
        String body = hold.encode() + requests.lines();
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
        requests.receive(body);
        return hold;
    }

    /** The requests both ways that ride on this picture (#84). */
    public CoopPartnerRequests requests() {
        return requests;
    }

    /** The live instance's requests, or null with no session pump. */
    public static CoopPartnerRequests activeRequests() {
        CoopPartnerInventory inventory = active;
        return inventory == null ? null : inventory.requests;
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
     * supplies 320, crew 210, marines 50 (260 of 400 berths), cargo 820 of 1,200 used." With the
     * sender's logistics (fork #41) it also says how far the fuel and how long the supplies last,
     * the crew the fleet needs and whether ships are repairing: "Fuel 450 of 600 (about 22
     * light-years), supplies 320 (about 40 days), crew 210 (180 needed), ... used. Ships repairing."
     */
    public static String summary(Hold hold) {
        if (hold == null) {
            return "";
        }
        Logistics logistics = hold.logistics();
        float fuel = hold.commodity("fuel");
        float supplies = hold.commodity("supplies");
        StringBuilder out = new StringBuilder();
        out.append("Fuel ").append(number(fuel));
        if (hold.fuelMax() > 0) {
            out.append(" of ").append(number(hold.fuelMax()));
        }
        if (logistics != null && logistics.fuelPerLightYear() > 0f) {
            out.append(" (").append(lasts(fuel / logistics.fuelPerLightYear(), "light-year")).append(')');
        }
        out.append(", supplies ").append(number(supplies));
        if (logistics != null && logistics.suppliesPerDay() > 0f) {
            out.append(" (").append(lasts(supplies / logistics.suppliesPerDay(), "day")).append(')');
        }
        out.append(", crew ").append(number(hold.commodity("crew")));
        if (logistics != null && logistics.crewNeeded() > 0) {
            out.append(" (").append(number(logistics.crewNeeded())).append(" needed)");
        }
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
        if (logistics != null && logistics.repairing()) {
            out.append(" Ships repairing.");
        }
        return out.toString();
    }

    /** "about 40 days", "about 1 light-year", "less than a day". */
    static String lasts(float amount, String unit) {
        long whole = Float.isFinite(amount) && amount > 0f ? (long) Math.floor(amount) : 0L;
        if (whole < 1L) {
            return "less than a " + unit;
        }
        return "about " + number(whole) + " " + unit + (whole == 1L ? "" : "s");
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

    /**
     * One locker ready to send: stacks rounded, at most {@link #MAX_LOCKER_STACKS} of them and
     * {@link #MAX_LOCKER_SHIPS} ships, the rest counted. Null when nothing is left in it.
     */
    public static Locker prepareLocker(String marketId, String marketName, List<CoopGift.Stack> stacks,
                                       List<String> ships) {
        List<CoopGift.Stack> kept = new ArrayList<>();
        int left = 0;
        if (stacks != null) {
            for (CoopGift.Stack stack : stacks) {
                float q = stack == null ? 0f : rounded(stack.quantity());
                if (q <= 0f) {
                    continue;
                }
                if (kept.size() >= MAX_LOCKER_STACKS) {
                    left++;
                    continue;
                }
                kept.add(new CoopGift.Stack(stack.type(), stack.id(), stack.data(), q));
            }
        }
        List<String> named = new ArrayList<>();
        if (ships != null) {
            for (String ship : ships) {
                if (ship == null || ship.isBlank()) {
                    continue;
                }
                if (named.size() >= MAX_LOCKER_SHIPS) {
                    left++;
                    continue;
                }
                named.add(ship);
            }
        }
        if (kept.isEmpty() && named.isEmpty()) {
            return null;
        }
        String name = marketName == null || marketName.isBlank() ? CoopDelimited.normalize(marketId) : marketName;
        return new Locker(marketId, name, kept, named, left);
    }

    /** Non-empty lockers sorted by market name, at most {@link #MAX_LOCKERS}. */
    public static List<Locker> prepareStorage(List<Locker> lockers) {
        List<Locker> out = new ArrayList<>();
        if (lockers != null) {
            for (Locker locker : lockers) {
                if (locker != null && !locker.isEmpty()) {
                    out.add(locker);
                }
            }
        }
        out.sort((a, b) -> {
            int byName = a.marketName().compareToIgnoreCase(b.marketName());
            return byName != 0 ? byName : a.marketId().compareTo(b.marketId());
        });
        return out.size() > MAX_LOCKERS ? new ArrayList<>(out.subList(0, MAX_LOCKERS)) : out;
    }

    /** Officers sorted highest level first, then by name, at most {@link #MAX_OFFICERS}. */
    public static List<Officer> prepareOfficers(List<Officer> officers) {
        List<Officer> out = new ArrayList<>();
        if (officers != null) {
            for (Officer officer : officers) {
                if (officer != null) {
                    out.add(officer);
                }
            }
        }
        out.sort((a, b) -> a.level() != b.level() ? Integer.compare(b.level(), a.level())
                : a.name().compareToIgnoreCase(b.name()));
        return out.size() > MAX_OFFICERS ? new ArrayList<>(out.subList(0, MAX_OFFICERS)) : out;
    }

    // ---- words for storage and officers (#84) ----------------------------------------------------

    /** "Jangala: 120 Supplies, 4 Heavy Mauler and 2 more; ships: Hammer (Enforcer)". */
    public static String lockerLine(Locker locker, java.util.function.Function<CoopGift.Stack, String> names) {
        List<CoopExchangeText.Item> items = new ArrayList<>();
        for (CoopGift.Stack stack : locker.stacks()) {
            String name = names == null ? null : names.apply(stack);
            items.add(new CoopExchangeText.Item(name == null || name.isBlank() ? stack.id() : name,
                    stack.quantity()));
        }
        StringBuilder out = new StringBuilder(locker.marketName()).append(": ");
        out.append(items.isEmpty() ? "no cargo" : CoopExchangeText.describe(items));
        if (!locker.ships().isEmpty()) {
            out.append("; ").append(locker.ships().size() == 1 ? "1 ship: " : locker.ships().size() + " ships: ");
            int shown = Math.min(4, locker.ships().size());
            out.append(String.join(", ", locker.ships().subList(0, shown)));
            if (locker.ships().size() > shown) {
                out.append(" and ").append(locker.ships().size() - shown).append(" more");
            }
        }
        if (locker.truncated() > 0) {
            out.append(" (").append(locker.truncated()).append(" more not listed)");
        }
        return out.append('.').toString();
    }

    /** "Jane Doe, level 5, steady: Helmsmanship (elite), Target Analysis, Field Modulation". */
    public static String officerLine(Officer officer) {
        StringBuilder out = new StringBuilder(officer.name().isBlank() ? "An officer" : officer.name());
        out.append(", level ").append(officer.level());
        if (!officer.personality().isBlank()) {
            out.append(", ").append(officer.personality().toLowerCase(Locale.ROOT));
        }
        if (officer.skills().isEmpty()) {
            return out.append(", no skills yet.").toString();
        }
        out.append(": ");
        for (int i = 0; i < officer.skills().size(); i++) {
            Skill skill = officer.skills().get(i);
            if (i > 0) {
                out.append(", ");
            }
            out.append(skill.name()).append(skill.elite() ? " (elite)" : "");
        }
        return out.append('.').toString();
    }
}
