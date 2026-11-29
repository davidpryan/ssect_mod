package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel;
import com.fs.starfarer.api.util.Misc;

/**
 * The guest's copy of one of the host's Luddic Path cells ({@link CoopPatherCells}): vanilla's class,
 * so the market condition, its stability penalty, the intel entry and every vanilla reader
 * ({@code LuddicPathCellsIntel.getCellsForMarket}, a Pather base's support list) treat it as cells,
 * with its per-day step turned off. That step is where vanilla's cells roll incidents (sabotage, a
 * planetbuster), send smugglers and age their timers, all of which the host's own cells already do
 * on the host's game; on the guest it would be a second, different roll. The host's incidents come
 * in through {@link #recordHostIncident} instead. The ended days still count down, because they live
 * in {@code BaseIntelPlugin.advance}, not here, and so do the disruption timer and the incident's
 * age, which this step keeps.
 *
 * <p>No fields: the save holds exactly vanilla's.
 */
public class CoopMirroredCellsIntel extends LuddicPathCellsIntel {

    /** Vanilla's {@code advanceImpl} forgets the last incident after this many days. */
    static final float INCIDENT_MEMORY_DAYS = 180f;

    public CoopMirroredCellsIntel(MarketAPI market, boolean sleeper) {
        super(market, sleeper);
    }

    @Override
    protected void advanceImpl(float amount) {
        // The host's cells run; these only show. Kept from vanilla: the disruption countdown, so the
        // entry's "disrupted for N more days" counts down as the host's does (waking the cells stays
        // the host's, through the reconcile); the incident's age, so "Recent events" goes after 180
        // days (counted through a sleeper spell too, where vanilla's pauses: the host's record is the
        // one that matters, and a copy forgotten early is never taken again); and the end of cells on
        // a market that has left the economy (decivilized, abandoned), which the host's set can no
        // longer name.
        float days = Misc.getDays(amount);
        if (sleeperTimeout > 0f) {
            sleeperTimeout = Math.max(0f, sleeperTimeout - days);
        }
        if (prevIncident != null) {
            sincePrevIncident += days;
            if (sincePrevIncident >= INCIDENT_MEMORY_DAYS) {
                forgetIncident();
            }
        }
        MarketAPI market = getMarket();
        if (market == null || !market.isInEconomy()) {
            endImmediately();
        }
    }

    /** The incident this copy holds, timed on this game's clock, or null. */
    CoopPatherCells.Incident incidentRecord(long now) {
        if (prevIncident == null) {
            return null;
        }
        String industryId = prevIncidentData instanceof Industry industry ? industry.getId() : "";
        return new CoopPatherCells.Incident(prevIncident.name(), prevIncidentSucceeded, industryId,
                now - Math.round((double) sincePrevIncident * CoopPatherCells.DAY_MILLIS), 0L, 0);
    }

    /**
     * Takes the host's incident as vanilla's {@code doIncident} records its own: what it was, whether
     * it worked, and its data (the industry for a sabotage, vanilla's three points for a successful
     * attack). The effects are the caller's.
     */
    void recordHostIncident(IncidentType type, boolean succeeded, Industry industry, float ageDays) {
        prevIncident = type;
        prevIncidentSucceeded = succeeded;
        if (type == IncidentType.INDUSTRY_SABOTAGE) {
            prevIncidentData = industry;
        } else if (type == IncidentType.REDUCED_STABILITY && succeeded) {
            prevIncidentData = CoopPatherCells.INCIDENT_UNREST;
        } else {
            prevIncidentData = null;
        }
        sincePrevIncident = Math.max(0f, ageDays);
    }

    /** Vanilla's "Incident" or "Incident Averted" feed line, on vanilla's conditions. */
    void announceIncident() {
        MarketAPI market = getMarket();
        if (market == null || prevIncident == null) {
            return;
        }
        boolean inRange = Global.getSector().getIntelManager().isPlayerInRangeOfCommRelay();
        if (!inRange && !market.isPlayerOwned()) {
            return;
        }
        if (!market.isPlayerOwned() && prevIncident != IncidentType.INDUSTRY_SABOTAGE
                && prevIncident != IncidentType.PLANETBUSTER) {
            return;
        }
        if (prevIncident == IncidentType.INDUSTRY_SABOTAGE && prevIncidentSucceeded
                && !(prevIncidentData instanceof Industry)) {
            // Vanilla's update line casts the data to the industry; without one there is no line.
            return;
        }
        sendUpdateIfPlayerHasIntel(INCIDENT_HAPPENED, false);
    }

    private void forgetIncident() {
        sincePrevIncident = 0f;
        prevIncident = null;
        prevIncidentData = null;
        prevIncidentSucceeded = false;
    }
}
