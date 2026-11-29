package coop.colony;

import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel;
import com.fs.starfarer.api.util.Misc;

/**
 * The guest's copy of one of the host's Luddic Path cells ({@link CoopPatherCells}): vanilla's class,
 * so the market condition, its stability penalty, the intel entry and every vanilla reader
 * ({@code LuddicPathCellsIntel.getCellsForMarket}, a Pather base's support list) treat it as cells,
 * with its per-day step turned off. That step is where vanilla's cells roll incidents (sabotage, a
 * planetbuster), send smugglers and age their timers, all of which the host's own cells already do
 * on the host's game; on the guest it would be a second, different roll. The ended days still count
 * down, because they live in {@code BaseIntelPlugin.advance}, not here, and so does the disruption
 * timer, which this step keeps.
 *
 * <p>No fields: the save holds exactly vanilla's.
 */
public class CoopMirroredCellsIntel extends LuddicPathCellsIntel {

    public CoopMirroredCellsIntel(MarketAPI market, boolean sleeper) {
        super(market, sleeper);
    }

    @Override
    protected void advanceImpl(float amount) {
        // The host's cells run; these only show. Kept from vanilla: the disruption countdown, so the
        // entry's "disrupted for N more days" counts down as the host's does (waking the cells stays
        // the host's, through the reconcile), and the end of cells on a market that has left the
        // economy (decivilized, abandoned), which the host's set can no longer name.
        if (sleeperTimeout > 0f) {
            sleeperTimeout = Math.max(0f, sleeperTimeout - Misc.getDays(amount));
        }
        MarketAPI market = getMarket();
        if (market == null || !market.isInEconomy()) {
            endImmediately();
        }
    }
}
