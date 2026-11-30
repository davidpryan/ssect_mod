package coop.campaign;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Rate limit for the guest's diagnostics-only {@code Coop ORBIT_SNAPSHOT applied} line (#87).
 *
 * <p>The host sends up to four {@code ORBIT_SNAPSHOT}s a second (both players' systems, one managed
 * encounter, one jump-point sweep system), so with {@code -Dcoop.debug.diagnostics=true} the guest
 * wrote up to four INFO lines a second, about 14,000 an hour, which buried the lines a diagnostics
 * run is for. The line is kept because the orbit-desync smoke tests read it, but per location it is
 * now written only when its {@code entries}/{@code snapped} counts change (a body that stopped
 * resolving is exactly what those tests look for) or once every {@link #REPEAT_MILLIS} otherwise,
 * with the number of applies it stood for since the last line.
 *
 * <p>Pure state, no engine types; one instance per replicator, game thread only.
 */
final class CoopOrbitLogGate {

    /** An unchanged location is logged again after this long. */
    static final long REPEAT_MILLIS = 60_000L;
    /** Locations remembered; the oldest is forgotten past this (a long hyperspace trip). */
    static final int MAX_LOCATIONS = 64;

    private static final class Last {
        int entries;
        int snapped;
        long loggedAtMillis;
        int suppressed;
    }

    private final Map<String, Last> byLocation = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Last> eldest) {
            return size() > MAX_LOCATIONS;
        }
    };

    /**
     * Records one apply. Returns null when it should not be logged, else the suffix for the line:
     * empty for a first or changed apply, or {@code " (+N unchanged)"} naming the applies the
     * previous line stood for.
     */
    String admit(String locationId, int entries, int snapped, long nowMillis) {
        Last last = byLocation.get(locationId);
        if (last == null) {
            last = new Last();
            byLocation.put(locationId, last);
        } else if (last.entries == entries && last.snapped == snapped
                && nowMillis - last.loggedAtMillis < REPEAT_MILLIS
                && nowMillis >= last.loggedAtMillis) {
            last.suppressed++;
            return null;
        }
        String suffix = last.suppressed > 0 ? " (+" + last.suppressed + " unchanged)" : "";
        last.entries = entries;
        last.snapped = snapped;
        last.loggedAtMillis = nowMillis;
        last.suppressed = 0;
        return suffix;
    }
}
