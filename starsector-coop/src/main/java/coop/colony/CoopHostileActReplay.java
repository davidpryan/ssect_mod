package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.listeners.ColonyPlayerHostileActListener;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MarketCMD;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Fork issue #111: the host tells its own vanilla hostile-act listeners about the guest's raid or
 * bombardment.
 *
 * <p>{@link CoopRaidOutcomeSync} replays what a guest's act did to the market (industries, unrest,
 * memory flags), but vanilla also hangs crisis logic on the act itself through
 * {@link ColonyPlayerHostileActListener}. The colony crises are the host's: the guest's game has no
 * meter to move. So without this, a guest disrupting a Tri-Tachyon world's industries, or
 * tactically bombarding Kazeron or Hesperus, counted on neither game.
 *
 * <p>Only an allow-list is told ({@link #TOLD}), each checked against the RC9 source for what it reads:
 * <ul>
 *   <li>{@code TriTachyonHostileActivityFactor}: disrupt and bombardment calls add counter-raid
 *       progress from the market's industries as they now stand (applied just before this runs).
 *       Reads the market and the industry; the dialog only as an optional text panel.</li>
 *   <li>{@code PerseanLeagueHostileActivityFactor}, {@code LuddicChurchHostileActivityFactor}: a
 *       tactical bombardment of Kazeron / Hesperus lowers the crisis. Reads the market only.</li>
 *   <li>{@code PlaythroughLog}: the saturation-bombardment entry. Reads the market only.</li>
 * </ul>
 * Missions ({@code BaseDisruptIndustry}, {@code SecurityCodes}, {@code TacticallyBombardColony},
 * Kanta's) are left out on purpose: a shared mission has a copy on each game, and whether the
 * guest's copy already completed it is the shared-missions path's question. The protection deal's
 * raid-for-valuables check needs the loot, which the outcome does not carry. The mod's own
 * listeners are never on the list, so the host's capture does not echo the act back.
 *
 * <p>Each call gets a null dialog and a fresh {@link MarketCMD.TempData} naming the raid or
 * bombardment type. A listener that throws is logged and the rest still run.
 */
public final class CoopHostileActReplay {

    private CoopHostileActReplay() {
    }

    /** The listener classes the host tells, by full class name. */
    public static final Set<String> TOLD = Set.of(
            "com.fs.starfarer.api.impl.campaign.intel.events.TriTachyonHostileActivityFactor",
            "com.fs.starfarer.api.impl.campaign.intel.events.PerseanLeagueHostileActivityFactor",
            "com.fs.starfarer.api.impl.campaign.intel.events.LuddicChurchHostileActivityFactor",
            "com.fs.starfarer.api.impl.campaign.plog.PlaythroughLog");

    /** Whether the host tells this listener about a guest's act. */
    public static boolean tells(String listenerClassName) {
        return listenerClassName != null && TOLD.contains(listenerClassName);
    }

    /** One vanilla listener call: which method, and for a disrupt call, which industry. */
    public record Call(CoopRaidOutcomeSync.Kind kind, String industryId) {
        public Call {
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * The calls vanilla made for this act that a listener on {@link #TOLD} acts on. A disrupt raid
     * calls once per disrupted industry ({@code MarketCMD.java:1903-1906}), a bombardment once. A raid
     * for valuables gets none: no listener on the list reads it.
     */
    public static List<Call> callsFor(CoopRaidOutcomeSync.Outcome outcome) {
        List<Call> calls = new ArrayList<>();
        if (outcome == null || outcome.kind() == CoopRaidOutcomeSync.Kind.RAID_VALUABLES) {
            return calls;
        }
        if (outcome.kind() == CoopRaidOutcomeSync.Kind.RAID_DISRUPT) {
            for (CoopRaidOutcomeSync.IndustryState industry : outcome.industries()) {
                if (industry != null && industry.industryId() != null && !industry.industryId().isEmpty()) {
                    calls.add(new Call(outcome.kind(), industry.industryId()));
                }
            }
            return calls;
        }
        calls.add(new Call(outcome.kind(), null));
        return calls;
    }

    /** Host, inside the replay guard, after the outcome was applied: tell the allow-listed listeners. */
    public static int replayOnEngine(CoopRaidOutcomeSync.Outcome outcome) {
        SectorAPI sector;
        try {
            sector = Global.getSector();
        } catch (RuntimeException | LinkageError ex) {
            return 0;
        }
        if (sector == null || sector.getEconomy() == null || sector.getListenerManager() == null) {
            return 0;
        }
        MarketAPI market = sector.getEconomy().getMarket(outcome.marketId());
        if (market == null) {
            return 0;
        }
        List<ColonyPlayerHostileActListener> listeners =
                sector.getListenerManager().getListeners(ColonyPlayerHostileActListener.class);
        return replay(outcome, market, listeners == null ? List.of() : new ArrayList<>(listeners),
                CoopHostileActReplay::tells);
    }

    /**
     * Calls each allow-listed listener for each of the act's calls. Returns how many calls went out.
     * Package-visible for the tests.
     */
    static int replay(CoopRaidOutcomeSync.Outcome outcome, MarketAPI market,
                      List<? extends ColonyPlayerHostileActListener> listeners,
                      java.util.function.Predicate<String> tells) {
        int told = 0;
        for (Call call : callsFor(outcome)) {
            Industry industry = null;
            if (call.industryId() != null) {
                industry = market.getIndustry(call.industryId());
                if (industry == null) {
                    continue;
                }
            }
            MarketCMD.TempData data = tempData(call.kind(), industry);
            for (ColonyPlayerHostileActListener listener : listeners) {
                if (listener == null || !tells.test(listener.getClass().getName())) {
                    continue;
                }
                try {
                    switch (call.kind()) {
                        case RAID_VALUABLES -> {
                            continue;
                        }
                        case RAID_DISRUPT -> listener.reportRaidToDisruptFinished(null, market, data, industry);
                        case BOMBARD_TACTICAL -> listener.reportTacticalBombardmentFinished(null, market, data);
                        case BOMBARD_SATURATION -> listener.reportSaturationBombardmentFinished(null, market, data);
                    }
                    told++;
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopHostileActReplay.class, "Coop: " + listener.getClass().getName()
                            + " failed on the partner's " + call.kind() + " at " + outcome.marketId(), ex);
                }
            }
        }
        if (told > 0) {
            CoopLog.info(CoopHostileActReplay.class, "Coop told " + told + " vanilla hostile-act listener call(s)"
                    + " about the partner's " + outcome.kind() + " at " + outcome.marketId());
        }
        return told;
    }

    private static MarketCMD.TempData tempData(CoopRaidOutcomeSync.Kind kind, Industry industry) {
        MarketCMD.TempData data = new MarketCMD.TempData();
        switch (kind) {
            case RAID_VALUABLES -> data.raidType = MarketCMD.RaidType.VALUABLE;
            case RAID_DISRUPT -> data.raidType = MarketCMD.RaidType.DISRUPT;
            case BOMBARD_TACTICAL -> data.bombardType = MarketCMD.BombardType.TACTICAL;
            case BOMBARD_SATURATION -> data.bombardType = MarketCMD.BombardType.SATURATION;
        }
        data.target = industry;
        return data;
    }
}
