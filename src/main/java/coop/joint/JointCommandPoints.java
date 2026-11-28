package coop.joint;

import java.util.EnumMap;
import java.util.Map;

/**
 * The {@link JointCpMode#MOD_LEDGER} command-point ledger for one battle: either one pool both
 * players draw from or one pool per player, each regenerating one point per
 * {@code secondsPerPoint} of unpaused combat up to its maximum. Under any other CP mode the ledger
 * is unmetered and every spend succeeds. The doctrine never pays.
 */
public final class JointCommandPoints {

    private static final class Pool {
        int points;
        float progress;
    }

    private final boolean metered;
    private final boolean shared;
    private final int max;
    private final float secondsPerPoint;
    private final Map<JointSeat, Pool> pools = new EnumMap<>(JointSeat.class);
    private final Pool sharedPool = new Pool();

    public JointCommandPoints(JointCommandSettings settings) {
        this.metered = settings.cpMode() == JointCpMode.MOD_LEDGER;
        this.shared = settings.ledgerShared();
        this.max = settings.ledgerMax();
        this.secondsPerPoint = settings.ledgerSecondsPerPoint();
        sharedPool.points = max;
        for (JointSeat seat : new JointSeat[]{JointSeat.FIGHTER, JointSeat.PARTNER}) {
            Pool pool = new Pool();
            pool.points = max;
            pools.put(seat, pool);
        }
    }

    public boolean metered() {
        return metered;
    }

    /** Regenerates; call with unpaused combat seconds only. */
    public void advance(float seconds) {
        if (!metered || !(seconds > 0f)) {
            return;
        }
        if (shared) {
            regen(sharedPool, seconds);
        } else {
            for (Pool pool : pools.values()) {
                regen(pool, seconds);
            }
        }
    }

    private void regen(Pool pool, float seconds) {
        if (pool.points >= max) {
            pool.progress = 0f;
            return;
        }
        pool.progress += seconds;
        while (pool.progress >= secondsPerPoint && pool.points < max) {
            pool.progress -= secondsPerPoint;
            pool.points++;
        }
        if (pool.points >= max) {
            pool.progress = 0f;
        }
    }

    /** Points {@code seat} can spend now; -1 when unmetered. */
    public int left(JointSeat seat) {
        if (!metered) {
            return -1;
        }
        Pool pool = poolFor(seat);
        return pool == null ? -1 : pool.points;
    }

    /** Seconds until {@code seat}'s pool gains its next point; 0 when full or unmetered. */
    public float secondsToNext(JointSeat seat) {
        Pool pool = metered ? poolFor(seat) : null;
        if (pool == null || pool.points >= max) {
            return 0f;
        }
        return Math.max(0f, secondsPerPoint - pool.progress);
    }

    public boolean trySpend(JointSeat seat, int cost) {
        if (!metered || cost <= 0 || seat == JointSeat.DOCTRINE) {
            return true;
        }
        Pool pool = poolFor(seat);
        if (pool == null || pool.points < cost) {
            return false;
        }
        pool.points -= cost;
        return true;
    }

    /** Gives points back after an order the engine refused. Never above the maximum. */
    public void refund(JointSeat seat, int cost) {
        if (!metered || cost <= 0 || seat == JointSeat.DOCTRINE) {
            return;
        }
        Pool pool = poolFor(seat);
        if (pool != null) {
            pool.points = Math.min(max, pool.points + cost);
        }
    }

    private Pool poolFor(JointSeat seat) {
        if (seat == null || seat == JointSeat.DOCTRINE) {
            return null;
        }
        return shared ? sharedPool : pools.get(seat);
    }
}
