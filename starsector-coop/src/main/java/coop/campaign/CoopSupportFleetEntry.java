package coop.campaign;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One support fleet as the host's game has it, for the guest's copy (Archon track,
 * {@code coop.guestSupportFleets}; see {@link CoopSupportFleets}).
 *
 * <p>{@code id} names the host's intel entry for the fleet's whole life: a guest's request keeps the
 * id the guest gave it, and a fleet the host asked for gets {@code h} plus its route seed.
 * {@code fleetId} is the spawned fleet's id, which is also the coop id of the guest's mirror of it,
 * empty while the fleet exists only as a route. {@code memory} carries the fleet memory the game's
 * support fleet conversations read, each value typed ({@link #memoryValue(Object)}), so the guest's
 * dialog with the mirror offers what the host's would.
 *
 * <p>Pure: one {@code |} line per entry through {@link CoopDelimited}.
 */
public record CoopSupportFleetEntry(String id, boolean guestOwned, String type, String size, Phase phase,
                                    String fleetId, float etaDays, float waitDays, float opDays,
                                    String destSystemId, String destName, String sourceMarketId,
                                    String sourceName, boolean followsGuest, Map<String, String> memory) {

    /** Where the fleet is in its life, as the vanilla intel's {@code is*} questions answer it. */
    public enum Phase {
        ORGANIZING, TRAVELING, WAITING, FOLLOWING, STAYING, RETURNING, IDLE;

        static Phase parse(String text) {
            try {
                return valueOf(text.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException | NullPointerException ex) {
                return IDLE;
            }
        }

        /** Whether the intel, not the route, steers the fleet (vanilla {@code intelIsInControl}). */
        public boolean inControl() {
            return this == FOLLOWING || this == STAYING || this == IDLE;
        }
    }

    /** Fields before the memory pairs. */
    static final int FIXED_FIELDS = 14;

    /**
     * The fleet memory keys copied onto the guest's mirror. These are what {@code SupportFleetSpawner}
     * stamps on the fleet it spawns and what {@code SupportFleetIntel} sets for an order, which the
     * support fleet rules rows and {@code MiscCMD} read. {@code $resuppliedPlayer} is set by the rules
     * once a resupply fleet has given its cargo.
     */
    public static final List<String> MEMORY_KEYS = List.of(
            "$supportFleet", "$supportFleetType", "$supportFleetSize", "$supportFleetSpawnFP",
            "$sourceMarket", "$fleetBuysStuff", "$fleetBuysStuffRate", "$doNotGetSidetracked",
            "$supportFleetFollow", "$supportFleetStay", "$resuppliedPlayer");

    public CoopSupportFleetEntry {
        id = CoopDelimited.normalize(id);
        type = CoopDelimited.normalize(type);
        size = CoopDelimited.normalize(size);
        phase = phase == null ? Phase.IDLE : phase;
        fleetId = CoopDelimited.normalize(fleetId);
        etaDays = finite(etaDays);
        waitDays = finite(waitDays);
        opDays = finite(opDays);
        destSystemId = CoopDelimited.normalize(destSystemId);
        destName = CoopDelimited.normalize(destName);
        sourceMarketId = CoopDelimited.normalize(sourceMarketId);
        sourceName = CoopDelimited.normalize(sourceName);
        memory = memory == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(memory));
    }

    /** The same entry in another phase (tests, and the guest's guess right after an order). */
    public CoopSupportFleetEntry withPhase(Phase next) {
        return new CoopSupportFleetEntry(id, guestOwned, type, size, next, fleetId, etaDays, waitDays, opDays,
                destSystemId, destName, sourceMarketId, sourceName, followsGuest, memory);
    }

    public boolean hasFleet() {
        return !fleetId.isEmpty();
    }

    public String encode() {
        StringBuilder out = new StringBuilder(128);
        out.append(CoopDelimited.field(id))
                .append('|').append(guestOwned ? "guest" : "host")
                .append('|').append(CoopDelimited.field(type))
                .append('|').append(CoopDelimited.field(size))
                .append('|').append(phase.name())
                .append('|').append(CoopDelimited.field(fleetId))
                .append('|').append(Float.toString(etaDays))
                .append('|').append(Float.toString(waitDays))
                .append('|').append(Float.toString(opDays))
                .append('|').append(CoopDelimited.field(destSystemId))
                .append('|').append(CoopDelimited.field(destName))
                .append('|').append(CoopDelimited.field(sourceMarketId))
                .append('|').append(CoopDelimited.field(sourceName))
                .append('|').append(followsGuest);
        for (Map.Entry<String, String> pair : memory.entrySet()) {
            out.append('|').append(CoopDelimited.field(pair.getKey()))
                    .append('|').append(CoopDelimited.field(pair.getValue()));
        }
        return out.toString();
    }

    /** One entry, or {@code null} for a line that is not one (an older or newer build's). */
    public static CoopSupportFleetEntry decode(String line) {
        if (line == null || line.isEmpty()) {
            return null;
        }
        List<String> f = CoopDelimited.split(line);
        if (f.size() < FIXED_FIELDS || f.get(0).isEmpty()) {
            return null;
        }
        Map<String, String> memory = new LinkedHashMap<>();
        for (int i = FIXED_FIELDS; i + 1 < f.size(); i += 2) {
            if (!f.get(i).isEmpty()) {
                memory.put(f.get(i), f.get(i + 1));
            }
        }
        return new CoopSupportFleetEntry(f.get(0), "guest".equals(f.get(1)), f.get(2), f.get(3),
                Phase.parse(f.get(4)), f.get(5), number(f.get(6)), number(f.get(7)), number(f.get(8)),
                f.get(9), f.get(10), f.get(11), f.get(12), Boolean.parseBoolean(f.get(13)), memory);
    }

    /** The whole set, one entry per line, sorted by id so the same set always reads the same. */
    public static String encodeAll(List<CoopSupportFleetEntry> entries) {
        List<CoopSupportFleetEntry> sorted = new java.util.ArrayList<>(entries == null ? List.of() : entries);
        sorted.removeIf(java.util.Objects::isNull);
        sorted.sort(java.util.Comparator.comparing(CoopSupportFleetEntry::id));
        StringBuilder out = new StringBuilder();
        for (CoopSupportFleetEntry entry : sorted) {
            if (out.length() > 0) {
                out.append('\n');
            }
            out.append(entry.encode());
        }
        return out.toString();
    }

    public static List<CoopSupportFleetEntry> decodeAll(String body) {
        List<CoopSupportFleetEntry> out = new java.util.ArrayList<>();
        if (body == null || body.isEmpty()) {
            return out;
        }
        for (String line : body.split("\n", -1)) {
            CoopSupportFleetEntry entry = decode(line);
            if (entry != null) {
                out.add(entry);
            }
        }
        return out;
    }

    /**
     * A fleet memory value as text the guest can put back with its type: {@code b:} boolean,
     * {@code i:} whole number, {@code f:} decimal, {@code s:} text. {@code null} for anything else
     * (a game object), which is not copied.
     */
    public static String memoryValue(Object value) {
        if (value instanceof Boolean b) {
            return "b:" + b;
        }
        if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return "i:" + ((Number) value).longValue();
        }
        if (value instanceof Float || value instanceof Double) {
            double d = ((Number) value).doubleValue();
            return Double.isFinite(d) ? "f:" + ((Number) value).floatValue() : null;
        }
        if (value instanceof String s) {
            return "s:" + s;
        }
        return null;
    }

    /** The value {@link #memoryValue(Object)} wrote, or {@code null} for text it did not write. */
    public static Object memoryObject(String text) {
        if (text == null || text.length() < 2 || text.charAt(1) != ':') {
            return null;
        }
        String body = text.substring(2);
        try {
            return switch (text.charAt(0)) {
                case 'b' -> Boolean.parseBoolean(body);
                case 'i' -> {
                    long v = Long.parseLong(body);
                    yield v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE ? (Object) (int) v : (Object) v;
                }
                case 'f' -> Float.parseFloat(body);
                case 's' -> body;
                default -> null;
            };
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static float number(String text) {
        try {
            return finite(Float.parseFloat(text));
        } catch (NumberFormatException | NullPointerException ex) {
            return 0f;
        }
    }

    private static float finite(float value) {
        return Float.isFinite(value) ? value : 0f;
    }
}
