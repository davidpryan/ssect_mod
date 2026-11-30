package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketImmigrationModifier;
import com.fs.starfarer.api.impl.campaign.TempImmigrationModifier;
import com.fs.starfarer.api.impl.campaign.population.CoreImmigrationPluginImpl;
import com.fs.starfarer.api.impl.campaign.population.PopulationComposition;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The game side of {@link CoopColonyGrowth}: reads and writes {@code TempImmigrationModifier}s and
 * the population of every player colony.
 *
 * <p>The modifier's fields are protected with no getters, so they are read and the start time
 * written through {@link MethodHandles} (the script classloader refuses {@code java.lang.reflect}).
 * The handles are resolved once; when they cannot be, bonuses are left alone and sizes still sync.
 */
public final class CoopColonyGrowthLive implements CoopColonyGrowth.Engine {

    /** The largest population condition vanilla defines ({@code population_10}). */
    private static final int MAX_POPULATION_CONDITION = 10;

    private static boolean handlesTried;
    private static MethodHandle getPoints;
    private static MethodHandle getDur;
    private static MethodHandle getStart;
    private static MethodHandle getDesc;
    private static MethodHandle setStart;

    private static synchronized boolean handles() {
        if (!handlesTried) {
            handlesTried = true;
            try {
                MethodHandles.Lookup priv = MethodHandles.privateLookupIn(TempImmigrationModifier.class,
                        MethodHandles.lookup());
                getPoints = priv.findGetter(TempImmigrationModifier.class, "pointsPerMonth", float.class);
                getDur = priv.findGetter(TempImmigrationModifier.class, "durDays", float.class);
                getStart = priv.findGetter(TempImmigrationModifier.class, "startTime", long.class);
                getDesc = priv.findGetter(TempImmigrationModifier.class, "desc", String.class);
                setStart = priv.findSetter(TempImmigrationModifier.class, "startTime", long.class);
            } catch (Throwable ex) {
                getPoints = null;
                CoopLog.warn(CoopColonyGrowthLive.class,
                        "Coop cannot read colony growth bonuses; they will stay on one game", ex);
            }
        }
        return getPoints != null;
    }

    private static List<MarketAPI> colonies() {
        List<MarketAPI> out = new ArrayList<>();
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.getEconomy() == null) {
                return out;
            }
            for (MarketAPI market : sector.getEconomy().getMarketsCopy()) {
                if (CoopColonyManagement.isManaged(market)) {
                    out.add(market);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopColonyGrowthLive.class, "Coop could not list player colonies", ex);
        }
        return out;
    }

    @Override
    public List<CoopColonyGrowth.Bonus> bonuses() {
        List<CoopColonyGrowth.Bonus> out = new ArrayList<>();
        if (!handles()) {
            return out;
        }
        for (MarketAPI market : colonies()) {
            try {
                if (market.getImmigrationModifiers() == null) {
                    continue;
                }
                for (MarketImmigrationModifier modifier : market.getImmigrationModifiers()) {
                    if (modifier instanceof TempImmigrationModifier temp) {
                        out.add(new CoopColonyGrowth.Bonus(market.getId(),
                                (float) getPoints.invoke(temp), (float) getDur.invoke(temp),
                                (long) getStart.invoke(temp), (String) getDesc.invoke(temp)));
                    }
                }
            } catch (Throwable ex) {
                CoopLog.warn(CoopColonyGrowthLive.class,
                        "Coop could not read growth bonuses on " + market.getId(), ex);
            }
        }
        return out;
    }

    @Override
    public boolean addBonus(CoopColonyGrowth.Bonus bonus) {
        MarketAPI market = market(bonus.marketId());
        if (market == null || !CoopColonyManagement.isManaged(market) || !handles()) {
            return false;
        }
        try {
            // The constructor registers the modifier on the market and as an economy listener, as
            // vanilla's AddPopGrowth does; the start time is then the sender's, so both expire together.
            TempImmigrationModifier temp = new TempImmigrationModifier(market, bonus.pointsPerMonth(),
                    bonus.durDays(), bonus.desc());
            setStart.invoke(temp, bonus.startTime());
            return true;
        } catch (Throwable ex) {
            CoopLog.warn(CoopColonyGrowthLive.class, "Coop could not add a growth bonus to " + bonus.marketId(), ex);
            return false;
        }
    }

    @Override
    public Map<String, CoopColonyGrowth.Size> sizes() {
        Map<String, CoopColonyGrowth.Size> out = new LinkedHashMap<>();
        for (MarketAPI market : colonies()) {
            try {
                PopulationComposition pop = market.getPopulation();
                out.put(market.getId(), new CoopColonyGrowth.Size(market.getId(), market.getSize(),
                        pop == null ? 0f : pop.getWeightValue()));
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopColonyGrowthLive.class, "Coop could not read the size of " + market.getId(), ex);
            }
        }
        return out;
    }

    @Override
    public boolean applySize(CoopColonyGrowth.Size size) {
        MarketAPI market = market(size.marketId());
        if (market == null || !CoopColonyManagement.isManaged(market)) {
            return false;
        }
        try {
            boolean wrote = false;
            if (market.getSize() != size.size()) {
                // CoreImmigrationPluginImpl.increaseMarketSize / reduceMarketSize, to any step.
                for (int i = 0; i <= MAX_POPULATION_CONDITION; i++) {
                    market.removeCondition("population_" + i);
                }
                market.addCondition("population_" + size.size());
                market.setSize(size.size());
                market.reapplyConditions();
                market.reapplyIndustries();
                CoopLog.info(CoopColonyGrowthLive.class, "Coop colony " + market.getId()
                        + " size set to the host's " + size.size());
                wrote = true;
            }
            PopulationComposition pop = market.getPopulation();
            if (pop != null && Math.abs(pop.getWeightValue() - size.weight()) >= CoopColonyGrowth.WEIGHT_EPSILON) {
                float weight = size.weight() > 0f ? size.weight()
                        : CoreImmigrationPluginImpl.getWeightForMarketSizeStatic(size.size());
                pop.setWeight(weight);
                pop.normalize();
                wrote = true;
            }
            return wrote;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopColonyGrowthLive.class, "Coop could not set the size of " + size.marketId(), ex);
            return false;
        }
    }

    private static MarketAPI market(String marketId) {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null || sector.getEconomy() == null ? null : sector.getEconomy().getMarket(marketId);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }
}
