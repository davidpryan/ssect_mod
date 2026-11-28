package coop.joint;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Remembers each ship's AI personality override before joint command changed it, so the battle's
 * end (or a "officers' own" stance) puts every ship back exactly. Pure bookkeeping; the adapter
 * reads and writes {@code ShipAIConfig.personalityOverride}.
 *
 * <p>{@code null} is a real original value (no override), stored as such.
 */
public final class JointStanceBook {

    private final Map<String, String> originals = new LinkedHashMap<>();
    private final Map<String, String> current = new LinkedHashMap<>();

    /** Records the change and returns the value to write. Blank {@code stance} means restore. */
    public String change(String key, String originalOverride, String stance) {
        String normal = JointDoctrine.normalizeStance(stance);
        if (!originals.containsKey(key)) {
            originals.put(key, originalOverride);
        }
        if (normal.isEmpty()) {
            current.remove(key);
            return originals.get(key);
        }
        current.put(key, normal);
        return normal;
    }

    public String stanceOf(String key) {
        String value = current.get(key);
        return value == null ? "" : value;
    }

    /** Everything to put back at the end of the battle: key to original override (may be null). */
    public Map<String, String> restoreAll() {
        Map<String, String> out = Collections.unmodifiableMap(new LinkedHashMap<>(originals));
        originals.clear();
        current.clear();
        return out;
    }

    public boolean isEmpty() {
        return originals.isEmpty();
    }
}
