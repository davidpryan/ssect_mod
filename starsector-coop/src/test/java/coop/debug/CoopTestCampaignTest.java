package coop.debug;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.net.CoopNetPump;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The test runner's dock and trade verbs: the parts that need no game. */
class CoopTestCampaignTest {

    @Test
    void aBuyAddsTheTariffAndASaleTakesItOff() {
        assertEquals(130L, CoopTestCampaign.tradePrice(100f, 0.3f, true));
        assertEquals(70L, CoopTestCampaign.tradePrice(100f, 0.3f, false));
        assertEquals(100L, CoopTestCampaign.tradePrice(100f, 0f, true));
    }

    @Test
    void aBrokenTariffOrPriceNeverMakesANegativeOrRunawayTrade() {
        assertEquals(100L, CoopTestCampaign.tradePrice(100f, Float.NaN, true));
        assertEquals(200L, CoopTestCampaign.tradePrice(100f, 5f, true), "a tariff is at most 100%");
        assertEquals(0L, CoopTestCampaign.tradePrice(100f, 5f, false));
        assertEquals(0L, CoopTestCampaign.tradePrice(-50f, 0.3f, true));
    }

    @Test
    void theFirstCommodityWithEnoughOnHandThatIsLegalIsPicked() {
        Map<String, Double> stock = Map.of("supplies", 3d, "fuel", 40d, "food", 900d);
        List<String> order = List.of("supplies", "fuel", "food");
        assertEquals("fuel", CoopTestCampaign.pickCommodity(order, 5, id -> stock.getOrDefault(id, 0d), id -> false));
        assertEquals("food", CoopTestCampaign.pickCommodity(order, 5, id -> stock.getOrDefault(id, 0d),
                "fuel"::equals));
        assertNull(CoopTestCampaign.pickCommodity(order, 1000, id -> stock.getOrDefault(id, 0d), id -> false));
    }

    @Test
    void theNearestQualifyingItemWinsAndNaNMeansItDoesNotQualify() {
        List<String> names = List.of("far", "hostile", "near");
        Map<String, Double> distance = Map.of("far", 900d, "hostile", Double.NaN, "near", 40d);
        assertEquals("near", CoopTestCampaign.nearest(names, distance::get));
        assertEquals("far", CoopTestCampaign.nearest(List.of("far", "hostile"), distance::get));
        assertNull(CoopTestCampaign.nearest(List.of("hostile"), distance::get));
        assertNull(CoopTestCampaign.nearest(null, distance::get));
    }

    @Test
    void theFleetParksJustOutsideThePlanetOnTheSideItCameFrom() {
        float[] spot = CoopTestCampaign.besidePoint(1000f, 0f, 200f, 5000f, 0f);
        assertArrayEquals(new float[]{1000f + 200f + CoopTestCampaign.DOCK_MARGIN, 0f}, spot, 0.01f);
        float[] onTop = CoopTestCampaign.besidePoint(0f, 0f, 100f, 0f, 0f);
        assertArrayEquals(new float[]{100f + CoopTestCampaign.DOCK_MARGIN, 0f}, onTop, 0.01f,
                "a fleet already on the planet's centre still ends up outside it");
    }

    @Test
    void neitherVerbTouchesTheFleetWithoutALiveSession() {
        CampaignFleetAPI fleet = proxy(CampaignFleetAPI.class, null);
        SectorAPI sector = proxy(SectorAPI.class, fleet);
        CoopAgentCommands.Context noSession = new CoopAgentCommands.Context() {
            @Override
            public SectorAPI sector() {
                return sector;
            }

            @Override
            public CoopNetPump pump() {
                return null;
            }
        };
        IllegalStateException dock = assertThrows(IllegalStateException.class,
                () -> CoopTestCampaign.dock(new JSONObject(), noSession));
        assertTrue(dock.getMessage().contains("session past the lobby"), dock.getMessage());
        IllegalStateException trade = assertThrows(IllegalStateException.class,
                () -> CoopTestCampaign.trade(new JSONObject(), noSession));
        assertTrue(trade.getMessage().contains("session past the lobby"), trade.getMessage());
    }

    /** An engine interface that answers getPlayerFleet with {@code fleet} and null or zero to the rest. */
    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, CampaignFleetAPI fleet) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            if ("getPlayerFleet".equals(method.getName())) {
                return fleet;
            }
            Class<?> r = method.getReturnType();
            if (r == boolean.class) {
                return false;
            }
            if (r.isPrimitive() && r != void.class) {
                return r == float.class ? 0f : r == double.class ? 0d : r == long.class ? 0L : 0;
            }
            return null;
        });
    }
}
