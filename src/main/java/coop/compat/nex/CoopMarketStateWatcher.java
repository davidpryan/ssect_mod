package coop.compat.nex;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure decision half of the market sync: given this engine's fingerprinted markets on each poll,
 * say which ones changed owner or size, and which are new, since the last poll.
 *
 * <p>The markets polled are exactly the ones {@code CoopSectorFingerprint} hashes (not hidden, in a
 * permanent system), because those are the ones whose owner, size and existence a reconnect checks.
 * Anything this watcher misses is a reconnect refusal later.
 *
 * <p><b>Seeding.</b> The first poll of a session records the baseline and reports nothing: the
 * fingerprint has just proved both engines hold the same markets. A market that appears after the
 * seed is reported once as {@link Kind#CREATED} (its owner and size ride with it, so no separate
 * owner or size change is reported for it). A market that disappears is dropped silently, because
 * decivilization already has its own channel ({@code WORLD_DELTA(DECIV)}).
 */
public final class CoopMarketStateWatcher {

    /** What one fingerprinted market looks like right now. */
    public record MarketState(String factionId, int size, boolean playerOwned) {
        public MarketState {
            factionId = factionId == null ? "" : factionId;
        }
    }

    public enum Kind { OWNER, SIZE, CREATED }

    /** One reportable change. {@code state} is the new faction id, the new size, or empty. */
    public record Change(Kind kind, String marketId, String state) {
        public Change {
            kind = Objects.requireNonNull(kind, "kind");
            marketId = Objects.requireNonNull(marketId, "marketId");
            state = state == null ? "" : state;
        }
    }

    private final Map<String, MarketState> baseline = new LinkedHashMap<>();
    private boolean seeded;

    /** Diffs the current markets against the last poll and remembers them. */
    public List<Change> diff(Map<String, MarketState> current) {
        Objects.requireNonNull(current, "current");
        List<Change> changes = new ArrayList<>();
        if (seeded) {
            for (Map.Entry<String, MarketState> entry : current.entrySet()) {
                String marketId = entry.getKey();
                MarketState now = entry.getValue();
                if (marketId == null || now == null) {
                    continue;
                }
                MarketState before = baseline.get(marketId);
                if (before == null) {
                    changes.add(new Change(Kind.CREATED, marketId, ""));
                    continue;
                }
                if (!before.factionId().equals(now.factionId())) {
                    changes.add(new Change(Kind.OWNER, marketId, now.factionId()));
                }
                if (before.size() != now.size()) {
                    changes.add(new Change(Kind.SIZE, marketId, Integer.toString(now.size())));
                }
            }
        }
        baseline.clear();
        baseline.putAll(current);
        seeded = true;
        return changes;
    }

    /** Forgets the baseline, so the next poll re-seeds silently (session end). */
    public void clear() {
        baseline.clear();
        seeded = false;
    }

    public boolean seeded() {
        return seeded;
    }

    /** The last state recorded for a market, or {@code null}. Tests and diagnostics. */
    public MarketState last(String marketId) {
        return baseline.get(marketId);
    }
}
