package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.econ.RecentUnrest;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** The game side of {@link CoopColonyDamage}. */
public final class CoopColonyDamageLive implements CoopColonyDamage.Engine {

    /** How far apart a disruption may be before the guest's is rewritten; the countdown jitter. */
    static final float APPLY_EPSILON_DAYS = 0.5f;

    @Override
    public Map<String, CoopColonyDamage.Damage> damage() {
        Map<String, CoopColonyDamage.Damage> out = new LinkedHashMap<>();
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.getEconomy() == null) {
                return out;
            }
            for (MarketAPI market : sector.getEconomy().getMarketsCopy()) {
                if (!CoopColonyManagement.isManaged(market)) {
                    continue;
                }
                try {
                    Map<String, Float> disrupted = new LinkedHashMap<>();
                    if (market.getIndustries() != null) {
                        for (Industry industry : market.getIndustries()) {
                            if (industry != null && industry.getId() != null && industry.isDisrupted()) {
                                disrupted.put(industry.getId(), industry.getDisruptedDays());
                            }
                        }
                    }
                    out.put(market.getId(), new CoopColonyDamage.Damage(market.getId(),
                            RecentUnrest.getPenalty(market), disrupted));
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopColonyDamageLive.class, "Coop could not read damage on " + market.getId(), ex);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopColonyDamageLive.class, "Coop could not list player colonies", ex);
        }
        return out;
    }

    @Override
    public boolean apply(CoopColonyDamage.Damage damage) {
        try {
            SectorAPI sector = Global.getSector();
            MarketAPI market = sector == null || sector.getEconomy() == null ? null
                    : sector.getEconomy().getMarket(damage.marketId());
            if (!CoopColonyManagement.isManaged(market)) {
                return false;
            }
            boolean wrote = false;
            if (RecentUnrest.getPenalty(market) != damage.unrest()) {
                CoopRaidOutcomeSync.applyUnrest(market, damage.unrest(), CoopRaidOutcomeSync.DEFAULT_RAID_REASON);
                wrote = true;
            }
            for (Industry industry : new ArrayList<>(market.getIndustries())) {
                if (industry == null || industry.getId() == null) {
                    continue;
                }
                Float wantedDays = damage.disrupted().get(industry.getId());
                float wanted = wantedDays == null ? 0f : wantedDays;
                float have = industry.isDisrupted() ? industry.getDisruptedDays() : 0f;
                if (Math.abs(have - wanted) > APPLY_EPSILON_DAYS) {
                    industry.setDisrupted(wanted);
                    wrote = true;
                }
            }
            if (wrote) {
                market.reapplyIndustries();
                CoopLog.info(CoopColonyDamageLive.class, "Coop colony " + damage.marketId()
                        + " damage set to the host's: unrest=" + damage.unrest()
                        + " disrupted=" + damage.disrupted().keySet());
            }
            return wrote;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopColonyDamageLive.class, "Coop could not apply damage to " + damage.marketId(), ex);
            return false;
        }
    }

    @Override
    public float nowDays() {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null || sector.getClock() == null ? 0f
                    : sector.getClock().getElapsedDaysSince(0L);
        } catch (RuntimeException | LinkageError ex) {
            return 0f;
        }
    }
}
