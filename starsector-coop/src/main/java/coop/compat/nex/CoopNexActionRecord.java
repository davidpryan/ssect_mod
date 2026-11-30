package coop.compat.nex;

import coop.campaign.CoopDelimited;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One Nexerelin action on the wire (Archon track, {@code coop.nexerelinCompat}): a guest's request,
 * the host's answer to it, or the host's Nexerelin state for the guest. It rides {@code COLONY_MGMT}
 * under its own field ({@code CoopMessages.NEX_ACTION_FIELD}), so it is reliable and replayed across
 * a reconnect like every other faction edit.
 *
 * <p>Text form: a header line {@code kind|id|action}, then one {@code key|value} line per field, each
 * value escaped by {@link CoopDelimited}. Unknown kinds decode, so an older build ignores what it does
 * not know instead of failing. Pure: no game types.
 */
public record CoopNexActionRecord(String kind, String id, String action, Map<String, String> fields) {

    /** Guest to host: please do this on your game. */
    public static final String REQUEST = "req";
    /** Host to guest: what happened to one request. */
    public static final String DONE = "done";
    /** Host to guest: the host's alliances and governed colonies, whole. */
    public static final String STATE = "state";
    /** Host to guest: the host's player task groups, whole ({@link CoopNexTaskGroups}). */
    public static final String GROUPS = "groups";

    public CoopNexActionRecord {
        kind = kind == null ? "" : kind;
        id = id == null ? "" : id;
        action = action == null ? "" : action;
        fields = fields == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(fields));
    }

    public static CoopNexActionRecord request(String id, String action, Map<String, String> fields) {
        return new CoopNexActionRecord(REQUEST, id, action, fields);
    }

    public String get(String key) {
        String value = fields.get(key);
        return value == null ? "" : value;
    }

    public int getInt(String key, int fallback) {
        try {
            return Math.round(Float.parseFloat(get(key).trim()));
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public float getFloat(String key, float fallback) {
        try {
            float value = Float.parseFloat(get(key).trim());
            return Float.isFinite(value) ? value : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    public boolean getBool(String key) {
        return "true".equalsIgnoreCase(get(key).trim());
    }

    public String encode() {
        StringBuilder out = new StringBuilder();
        out.append(CoopDelimited.field(kind)).append('|').append(CoopDelimited.field(id)).append('|')
                .append(CoopDelimited.field(action));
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
    public static CoopNexActionRecord decode(String text) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        String[] lines = text.split("\n", -1);
        List<String> header = CoopDelimited.split(lines[0]);
        if (header.size() < 3 || header.get(0).isEmpty()) {
            return null;
        }
        Map<String, String> fields = new LinkedHashMap<>();
        for (int i = 1; i < lines.length; i++) {
            List<String> pair = CoopDelimited.split(lines[i]);
            if (pair.size() >= 2 && !pair.get(0).isEmpty()) {
                fields.put(pair.get(0), pair.get(1));
            }
        }
        return new CoopNexActionRecord(header.get(0), header.get(1), header.get(2), fields);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CoopNexActionRecord that && kind.equals(that.kind) && id.equals(that.id)
                && action.equals(that.action) && fields.equals(that.fields);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, id, action, fields);
    }
}
