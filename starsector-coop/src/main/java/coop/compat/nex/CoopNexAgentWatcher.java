package coop.compat.nex;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Guest side: notices when one of the guest's agents finishes an action whose effect lands on a
 * market, so the host's copy of that market gets the same effect (Archon track,
 * {@code coop.nexerelinCompat}; {@link CoopNexActions#RUN_ON_BOTH}).
 *
 * <p>The guest's agent runs on the guest's game, as it always did: its cost, its travel, its
 * experience, its reputation result (which reaches the host as a guest reputation change). What
 * nothing copied is the market part: the stability lost, the industry disrupted, the stock
 * destroyed, the rebellion started, the Pather cell disrupted. Those happen on the guest's copy of a
 * market the host's game owns. So each scan looks at the guest's agents' actions, and an action
 * first seen unfinished and later seen finished with success becomes one request carrying the
 * numbers the guest's roll produced; the host applies exactly those.
 *
 * <p>An action already finished the first time it is seen (a save loaded after it ended) is never
 * sent: only a finish this watcher saw happen counts. An action that disappears unfinished (aborted)
 * is forgotten. Pure: the live scan is {@link CoopNexLive#scanAgents}.
 */
public final class CoopNexAgentWatcher {

    /** How often the guest looks. Agent actions take days of game time. */
    public static final long SCAN_INTERVAL_MILLIS = 1000L;

    /** One agent action as a scan saw it. */
    public record Seen(Object key, String action, boolean finished, boolean success, Map<String, String> fields) {
        public Seen {
            fields = fields == null ? Map.of() : Map.copyOf(fields);
        }
    }

    /** A finished action to send. */
    public record Finished(String action, Map<String, String> fields) {
    }

    private final Set<Object> unfinished = Collections.newSetFromMap(new IdentityHashMap<>());
    private long lastScanMillis = Long.MIN_VALUE;

    /** Whether a scan is due. */
    public boolean due(long nowMillis) {
        if (lastScanMillis != Long.MIN_VALUE && nowMillis - lastScanMillis < SCAN_INTERVAL_MILLIS) {
            return false;
        }
        lastScanMillis = nowMillis;
        return true;
    }

    /** One scan's results: the successes to send. */
    public List<Finished> observe(List<Seen> seen) {
        List<Finished> out = new ArrayList<>();
        Set<Object> present = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Seen s : seen) {
            if (s == null || s.key() == null || s.action() == null) {
                continue;
            }
            present.add(s.key());
            if (!s.finished()) {
                unfinished.add(s.key());
            } else if (unfinished.remove(s.key()) && s.success()) {
                out.add(new Finished(s.action(), s.fields()));
            }
        }
        unfinished.retainAll(present);
        return out;
    }

    /** Session start, game load, tests. */
    public void reset() {
        unfinished.clear();
        lastScanMillis = Long.MIN_VALUE;
    }

    /** Actions being watched (tests, diagnostics). */
    public int watching() {
        return unfinished.size();
    }
}
