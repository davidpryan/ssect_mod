package coop.colony;

import coop.rewards.CoopRewardSplitter;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Splits the refund of an aborted queued construction like colony income, so the shared faction is
 * refunded once.
 *
 * <h2>The double refund</h2>
 *
 * <p>When a building finishes, vanilla's {@code BaseIndustry.buildNextInQueue} takes the next queued
 * item; if it can no longer be built (the colony lost a slot, or the industry is no longer
 * available) it is dropped with "Construction aborted" and its cost is added to the player's wallet
 * ({@code BaseIndustry.java:726-754}). Both games run the same replicated colonies, so both games pay
 * that refund to their own player for one cost one player paid. With separate wallets the faction got
 * the money twice; with the shared treasury both payments were mirrored, so the shared wallet got it
 * twice.
 *
 * <h2>Fix: the colony income model</h2>
 *
 * <p>Each game takes half of each refund it paid back out of its own wallet, the same local-half
 * deduction {@link CoopColonyIncome} uses for colony income: separate wallets end with half each,
 * and the shared treasury mirrors each side's net half, so the shared wallet ends with the refund once.
 *
 * <p>An engine abort is seen as a queued item that left a colony's queue without the colony gaining
 * that industry. Two other ways an item leaves are not aborts and are excluded: the local player
 * removing it on the colony screen (vanilla refunds that itself, to whoever removed it, and the
 * screen is open, so nothing is compared while it is), and a {@code COLONY_MGMT} from the partner
 * replacing the queue ({@link #forget}).
 */
public final class CoopConstructionRefunds {

    /** One queued item: the industry id and the cost vanilla refunds. */
    public record Item(String id, int cost) {
        public Item {
            Objects.requireNonNull(id, "id");
        }
    }

    /** What this reads and writes on the engine. */
    public interface Engine {
        /** Every player colony's construction queue, in queue order. Null when unreadable. */
        Map<String, List<Item>> queues();

        boolean hasIndustry(String marketId, String industryId);

        /** Takes {@code amount} out of the local wallet; returns what was taken. */
        long deduct(long amount);
    }

    private final Engine engine;
    private Map<String, List<Item>> last;
    private final Set<String> forgotten = new LinkedHashSet<>();

    public CoopConstructionRefunds(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /**
     * One comparison against the last one.
     *
     * @param editingLocally true while the local player has the colony screen open
     * @return the refunds found aborted this tick (before the split)
     */
    public long tick(boolean editingLocally) {
        Map<String, List<Item>> current;
        try {
            current = engine.queues();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopConstructionRefunds.class, "Coop construction refunds: could not read the queues", ex);
            return 0L;
        }
        if (current == null) {
            return 0L;
        }
        long aborted = 0L;
        if (last != null && !editingLocally) {
            for (Map.Entry<String, List<Item>> market : current.entrySet()) {
                List<Item> before = last.get(market.getKey());
                if (before == null || forgotten.contains(market.getKey())) {
                    continue;
                }
                for (Item gone : removed(before, market.getValue())) {
                    if (gone.cost() > 0 && !hasIndustry(market.getKey(), gone.id())) {
                        aborted += gone.cost();
                        CoopLog.info(CoopConstructionRefunds.class, "Coop construction refunds: "
                                + gone.id() + " at " + market.getKey() + " was aborted by the engine"
                                + " (refund " + gone.cost() + ")");
                    }
                }
            }
        }
        forgotten.clear();
        last = current;
        if (aborted > 0L) {
            CoopRewardSplitter.Split split = CoopRewardSplitter.split(aborted);
            long taken = engine.deduct(split.remoteShare());
            CoopLog.info(CoopConstructionRefunds.class, "Coop construction refunds: kept "
                    + split.localShare() + " of " + aborted + ", took back " + taken
                    + " (the partner's game paid the same refund)");
        }
        return aborted;
    }

    /** A partner's colony change replaced this market's queue: do not read the difference as an abort. */
    public void forget(String marketId) {
        if (marketId != null) {
            forgotten.add(marketId);
        }
    }

    /** Session edge: the next tick only takes a baseline. */
    public void reset() {
        last = null;
        forgotten.clear();
    }

    private boolean hasIndustry(String marketId, String industryId) {
        try {
            return engine.hasIndustry(marketId, industryId);
        } catch (RuntimeException | LinkageError ex) {
            // Unknown is not an abort: a wrong deduction is worse than a missed one.
            return true;
        }
    }

    /** {@code before} minus {@code after}, as multisets by id. */
    static List<Item> removed(List<Item> before, List<Item> after) {
        Map<String, Integer> left = new LinkedHashMap<>();
        for (Item item : after == null ? List.<Item>of() : after) {
            left.merge(item.id(), 1, Integer::sum);
        }
        List<Item> out = new ArrayList<>();
        for (Item item : before) {
            Integer count = left.get(item.id());
            if (count != null && count > 0) {
                left.put(item.id(), count - 1);
            } else {
                out.add(item);
            }
        }
        return out;
    }
}
