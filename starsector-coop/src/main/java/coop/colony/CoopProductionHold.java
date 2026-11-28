package coop.colony;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.EconomyTickListener;
import coop.util.CoopLog;

import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Archon track ({@code coop.sharedProduction}): keeps the guest's game from producing the shared
 * order book at month end, so it is produced and charged once, by the host.
 *
 * <p><b>Why this hook works.</b> {@code ReachEconomyStepper.nextFrame} ends a month with
 * {@code doEndOfStepStuff(NUM_ITER_PER_MONTH - 1)} and then {@code doEndOfMonthStuff()} in the same
 * frame, and that last step index is fired only there; every step inside the month gets
 * {@code 0..NUM_ITER_PER_MONTH-2} (read from RC9's bytecode). {@code doEndOfMonthStuff} calls
 * {@code SectorAPI.reportEconomyMonthEnd}, which reaches {@code CoreScript.doCustomProduction}, and
 * then {@code ListenerUtil.reportEconomyMonthEnd}, which reaches this listener. So: empty the
 * gathering point on the last tick, and {@code doCustomProduction} returns on its first check
 * ({@code if (gatheringPoint == null) return;}) without producing, charging or posting a report;
 * put it back on the month end right after. The replicator also calls {@link #release} every frame,
 * so a vanilla throw in between cannot leave the gathering point empty.
 */
public final class CoopProductionHold implements EconomyTickListener {

    /** What this touches on the engine. */
    public interface Engine {
        MarketAPI gatheringPoint();

        void setGatheringPoint(MarketAPI market);

        /** {@code economyIterPerMonth - 1}: the step index fired only at a month's end. */
        int lastIterIndex();
    }

    private final Engine engine;
    private final BooleanSupplier holdHere;
    private MarketAPI held;

    /**
     * @param holdHere true on the guest while the shared order book is in force
     */
    public CoopProductionHold(Engine engine, BooleanSupplier holdHere) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.holdHere = Objects.requireNonNull(holdHere, "holdHere");
    }

    @Override
    public void reportEconomyTick(int iterIndex) {
        try {
            if (held != null || iterIndex != engine.lastIterIndex() || !holdHere.getAsBoolean()) {
                return;
            }
            MarketAPI point = engine.gatheringPoint();
            if (point == null) {
                return;
            }
            held = point;
            engine.setGatheringPoint(null);
            CoopLog.info(CoopProductionHold.class, "Coop shared production: the host produces this month's"
                    + " orders; holding the local gathering point " + point.getId() + " for the month end");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopProductionHold.class, "Coop shared production: could not hold the gathering point", ex);
            release();
        }
    }

    @Override
    public void reportEconomyMonthEnd() {
        release();
    }

    /** Puts a held gathering point back. Safe to call every frame. */
    public void release() {
        if (held == null) {
            return;
        }
        MarketAPI point = held;
        held = null;
        try {
            if (engine.gatheringPoint() == null) {
                engine.setGatheringPoint(point);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopProductionHold.class, "Coop shared production: could not restore the gathering point "
                    + point.getId(), ex);
        }
    }

    /** The gathering point while it is held, else null. The order book reads through this. */
    public MarketAPI held() {
        return held;
    }
}
