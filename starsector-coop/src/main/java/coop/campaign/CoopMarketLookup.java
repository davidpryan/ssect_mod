package coop.campaign;

import java.util.List;

import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;

import coop.util.CoopLog;

/** Resolves a local market id, including markets attached only to campaign entities. */
public final class CoopMarketLookup {
    private CoopMarketLookup() {
    }

    /**
     * Economy first, then entity markets in every system and hyperspace. Vanilla's
     * {@code Misc.setAbandonedStationMarket} attaches an already-unlocked storage market to its
     * station without registering it in the economy (#111). The market id need not equal the
     * entity id, and no suffix convention is assumed. Callers translate wire ids before calling.
     *
     * <p>No cache: a colony or hidden base can be rebuilt or removed between calls. This runs on
     * market events, not every frame, and an economy hit avoids the sector walk altogether.
     */
    public static MarketAPI find(SectorAPI sector, String localMarketId) {
        if (sector == null || localMarketId == null || localMarketId.isEmpty()) {
            return null;
        }
        try {
            EconomyAPI economy = sector.getEconomy();
            MarketAPI market = economy == null ? null : economy.getMarket(localMarketId);
            if (market != null) {
                return market;
            }
            List<LocationAPI> locations = sector.getAllLocations();
            if (locations == null) {
                return null;
            }
            for (LocationAPI location : locations) {
                if (location == null) {
                    continue;
                }
                List<SectorEntityToken> entities = location.getAllEntities();
                if (entities == null) {
                    continue;
                }
                for (SectorEntityToken entity : entities) {
                    MarketAPI attached = entity == null ? null : entity.getMarket();
                    if (attached != null && localMarketId.equals(attached.getId())) {
                        return attached;
                    }
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopMarketLookup.class, "Could not resolve market=" + localMarketId, ex);
        }
        return null;
    }
}
