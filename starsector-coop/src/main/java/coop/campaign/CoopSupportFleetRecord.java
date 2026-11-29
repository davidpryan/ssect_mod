package coop.campaign;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One support fleet message on the wire (Archon track, {@code coop.guestSupportFleets}): a guest's
 * request, a guest's order to a fleet, the host's answer to either, or the host's whole set of
 * support fleets. It rides {@code COLONY_MGMT} under its own field
 * ({@code CoopMessages.SUPPORT_FLEET_FIELD}), so it is reliable and replayed across a reconnect.
 *
 * <p>Text form: a header line {@code kind|id}, then one {@code key|value} line per field, each value
 * escaped by {@link CoopDelimited}. An unknown kind decodes, so an older build ignores it. Pure.
 */
public record CoopSupportFleetRecord(String kind, String id, Map<String, String> fields) {

    /** Guest to host: send this support fleet, on your game. */
    public static final String REQUEST = "req";
    /** Guest to host: give this fleet an order ({@link #F_ORDER}). */
    public static final String ORDER = "order";
    /** Host to guest: what happened to one request or order. */
    public static final String RESULT = "result";
    /** Host to guest: every support fleet on the host's game ({@link #F_ENTRIES}). */
    public static final String STATE = "state";

    public static final String F_TYPE = "type";
    public static final String F_SIZE = "size";
    public static final String F_DEST_ENTITY = "destEntity";
    public static final String F_DEST_SYSTEM = "destSystem";
    public static final String F_SOURCE = "source";
    public static final String F_INSTANT = "instant";
    public static final String F_ORDER = "order";
    public static final String F_OK = "ok";
    public static final String F_TEXT = "text";
    public static final String F_ENTRIES = "entries";

    public CoopSupportFleetRecord {
        kind = CoopDelimited.normalize(kind);
        id = CoopDelimited.normalize(id);
        fields = fields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public String get(String key) {
        String value = fields.get(key);
        return value == null ? "" : value;
    }

    public boolean getBool(String key) {
        return "true".equalsIgnoreCase(get(key).trim());
    }

    public String encode() {
        StringBuilder out = new StringBuilder();
        out.append(CoopDelimited.field(kind)).append('|').append(CoopDelimited.field(id));
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            if (entry.getKey() == null || entry.getKey().isEmpty()) {
                continue;
            }
            out.append('\n').append(CoopDelimited.field(entry.getKey())).append('|')
                    .append(CoopDelimited.field(entry.getValue()));
        }
        return out.toString();
    }

    /** The record, or {@code null} for text that is not one. */
    public static CoopSupportFleetRecord decode(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String[] lines = text.split("\n", -1);
        List<String> header = CoopDelimited.split(lines[0]);
        if (header.size() < 2 || header.get(0).isEmpty()) {
            return null;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            List<String> pair = CoopDelimited.split(lines[i]);
            if (pair.size() >= 2 && !pair.get(0).isEmpty()) {
                fields.put(pair.get(0), pair.get(1));
            }
        }
        return new CoopSupportFleetRecord(header.get(0), header.get(1), fields);
    }
}
