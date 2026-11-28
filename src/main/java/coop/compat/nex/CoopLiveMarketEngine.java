package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.population.CoreImmigrationPluginImpl;
import com.fs.starfarer.api.util.Misc;
import coop.colony.CoopColonySync;
import coop.seed.CoopSectorFingerprint;
import coop.util.CoopLog;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The game side of {@link CoopMarketOwnershipSync}. Reads only what the reconnect fingerprint reads, and
 * writes through Nexerelin when it is there ({@link CoopNexBridge}) and through plain market calls
 * when it is not. Never throws.
 */
public final class CoopLiveMarketEngine implements CoopMarketOwnershipSync.Engine {

    /** The largest population condition vanilla defines ({@code population_10}). */
    private static final int MAX_POPULATION_CONDITION = 10;

    @Override
    public Map<String, CoopMarketStateWatcher.MarketState> markets() {
        Map<String, CoopMarketStateWatcher.MarketState> out = new LinkedHashMap<>();
        try {
            SectorAPI sector = Global.getSector();
            EconomyAPI economy = sector == null ? null : sector.getEconomy();
            if (economy == null) {
                return out;
            }
            for (MarketAPI market : economy.getMarketsCopy()) {
                if (!CoopSectorFingerprint.includeMarket(market)
                        || !CoopSectorFingerprint.includeSystem(market.getStarSystem())
                        || market.getId() == null) {
                    continue;
                }
                out.put(market.getId(), new CoopMarketStateWatcher.MarketState(market.getFactionId(),
                        market.getSize(), market.isPlayerOwned()));
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopLiveMarketEngine.class, "Coop market poll failed", ex);
        }
        return out;
    }

    @Override
    public String playerFactionId() {
        return Factions.PLAYER;
    }

    @Override
    public String commissionFactionId() {
        try {
            return Misc.getCommissionFactionId();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    @Override
    public boolean transferOwner(String marketId, String factionId, boolean playerCapture) {
        try {
            MarketAPI market = market(marketId);
            SectorAPI sector = Global.getSector();
            FactionAPI newOwner = sector == null || factionId == null ? null : sector.getFaction(factionId);
            if (market == null || newOwner == null) {
                CoopLog.warn(CoopLiveMarketEngine.class, "Coop MARKET_OWNER names market " + marketId
                        + " / faction " + factionId + ", which this game does not have; dropped");
                return false;
            }
            if (factionId.equals(market.getFactionId())) {
                return false;
            }
            FactionAPI oldOwner = market.getFaction();
            // The guest applies the host's change quietly and as a hand-over, not a conquest: the
            // conquest side effects (rebellion roll, credits lost, stability timeout) are the host's
            // to run once. The host applying a guest's capture runs them, as the guest's invasion did.
            if (CoopNexBridge.transferMarket(market, newOwner, oldOwner, playerCapture, playerCapture,
                    !playerCapture)) {
                return true;
            }
            genericTransfer(market, factionId);
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopLiveMarketEngine.class, "Coop failed to transfer market " + marketId, ex);
            return false;
        }
    }

    /** What a market hand-over needs when Nexerelin is not there to do it. */
    static void genericTransfer(MarketAPI market, String factionId) {
        for (SectorEntityToken entity : market.getConnectedEntities()) {
            entity.setFaction(factionId);
            CampaignFleetAPI station = Misc.getStationFleet(entity);
            if (station != null) {
                station.setFaction(factionId, true);
            }
        }
        market.setFactionId(factionId);
        market.setPlayerOwned(Factions.PLAYER.equals(factionId));
        market.reapplyConditions();
        market.reapplyIndustries();
    }

    @Override
    public boolean setSize(String marketId, int size) {
        try {
            MarketAPI market = market(marketId);
            if (market == null) {
                CoopLog.warn(CoopLiveMarketEngine.class, "Coop MARKET_SIZE names market " + marketId
                        + ", which this game does not have; dropped");
                return false;
            }
            if (market.getSize() == size) {
                return false;
            }
            // CoreImmigrationPluginImpl.increaseMarketSize / reduceMarketSize, generalised to any
            // step: they refuse beyond the colony cap and below 3, and Nexerelin goes past both.
            for (int i = 0; i <= MAX_POPULATION_CONDITION; i++) {
                market.removeCondition("population_" + i);
            }
            market.addCondition("population_" + size);
            market.setSize(size);
            if (market.getPopulation() != null) {
                market.getPopulation().setWeight(CoreImmigrationPluginImpl.getWeightForMarketSizeStatic(size));
                market.getPopulation().normalize();
            }
            market.reapplyConditions();
            market.reapplyIndustries();
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopLiveMarketEngine.class, "Coop failed to resize market " + marketId, ex);
            return false;
        }
    }

    @Override
    public String captureCreated(String marketId, String eventId) {
        try {
            MarketAPI market = market(marketId);
            SectorEntityToken primary = market == null ? null : market.getPrimaryEntity();
            if (primary == null || primary.getId() == null) {
                return null;
            }
            return CoopColonySync.captureFounded(eventId, "", primary.getId(), market).encode();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopLiveMarketEngine.class, "Coop failed to read new market " + marketId, ex);
            return null;
        }
    }

    @Override
    public boolean applyCreated(String encodedEvent) {
        try {
            CoopColonySync.Event event = CoopColonySync.decode(encodedEvent);
            CoopColonySync.applyToEngine(event);
            // CoopColonySync builds a player colony; this one belongs to an NPC faction.
            MarketAPI market = market(event.marketId());
            if (market == null && Global.getSector() != null) {
                SectorEntityToken planet = Global.getSector().getEntityById(event.planetId());
                market = planet == null ? null : planet.getMarket();
            }
            if (market != null) {
                boolean player = Factions.PLAYER.equals(event.factionId());
                market.setPlayerOwned(player);
                if (market.getPrimaryEntity() != null && !event.name().isEmpty()) {
                    // Nexerelin renames a generic-named planet when it colonizes it.
                    market.getPrimaryEntity().setName(event.name());
                }
                market.reapplyIndustries();
            }
            return true;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopLiveMarketEngine.class, "Coop failed to build an NPC market", ex);
            return false;
        }
    }

    @Override
    public long timestamp() {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null || sector.getClock() == null ? 0L : sector.getClock().getTimestamp();
        } catch (RuntimeException | LinkageError ex) {
            return 0L;
        }
    }

    private static MarketAPI market(String marketId) {
        SectorAPI sector = Global.getSector();
        if (sector == null || sector.getEconomy() == null || marketId == null) {
            return null;
        }
        return sector.getEconomy().getMarket(marketId);
    }
}
