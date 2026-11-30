package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** Fork issue #81: the host's shipping disruption on the guest's markets. */
class CoopShippingDisruptionTest {

    private static CoopShippingDisruption.Entry entry(String id, float lost, float days, Map<String, Integer> loss) {
        return new CoopShippingDisruption.Entry(id, lost, days, loss);
    }

    @Test
    void theSetRoundTrips() {
        List<CoopShippingDisruption.Entry> set = List.of(
                entry("jangala", 4.5f, 80f, Map.of("food", 2, "fuel", 4)),
                entry("odd|id", 0f, 12.5f, Map.of("organics", 2)));
        List<CoopShippingDisruption.Entry> back = CoopShippingDisruption.decodeSet(CoopShippingDisruption.encodeSet(set));
        assertEquals(2, back.size());
        assertEquals(set.get(0), back.get(0));
        assertEquals(set.get(1), back.get(1));
        assertEquals(List.of(), CoopShippingDisruption.decodeSet(""));
        assertThrows(IllegalArgumentException.class, () -> CoopShippingDisruption.decodeSet("a|b"));
    }

    @Test
    void theTimeLeftDoesNotCountAsAChange() {
        String a = CoopShippingDisruption.setHash(List.of(entry("j", 4f, 80f, Map.of("food", 2))));
        String b = CoopShippingDisruption.setHash(List.of(entry("j", 4f, 79f, Map.of("food", 2))));
        String c = CoopShippingDisruption.setHash(List.of(entry("j", 6f, 79f, Map.of("food", 2))));
        assertEquals(a, b, "counting down is not news");
        assertFalse(a.equals(c), "a new loss is");
    }

    @Test
    void theGuestTakesTheHostsSetAndDropsWhatTheHostNoLongerHas() {
        FakeWorld world = new FakeWorld();
        world.local.put("stale", entry("stale", 2f, 10f, Map.of()));
        List<CoopShippingDisruption.Entry> hostSet = List.of(entry("jangala", 4f, 80f, Map.of("food", 2)));

        assertEquals(2, CoopShippingDisruption.apply(world, hostSet));
        assertEquals(hostSet.get(0), world.local.get("jangala"));
        assertNull(world.local.get("stale"));

        assertEquals(0, CoopShippingDisruption.apply(world, hostSet), "applied once: a second pass changes nothing");
        assertEquals(1, world.writes);

        assertEquals(1, CoopShippingDisruption.apply(world, List.of()), "the host's disruption ended");
        assertEquals(0, world.local.size());
    }

    @Test
    void theLostShippingTotalIsReadableOnTheRc9Class() {
        com.fs.starfarer.api.impl.campaign.econ.ShippingDisruption plugin =
                new com.fs.starfarer.api.impl.campaign.econ.ShippingDisruption();
        com.fs.starfarer.api.combat.MutableStatWithTempMods stat = CoopShippingDisruption.SectorWorld.lostStat(plugin);
        org.junit.jupiter.api.Assertions.assertNotNull(stat, "the protected shippingLost field must resolve");
        assertEquals(0f, stat.getModifiedValue());
    }

    @Test
    void commodityLossesAreReadAndReplacedUnderVanillasPrefix() {
        com.fs.starfarer.api.combat.MutableStatWithTempMods available =
                new com.fs.starfarer.api.combat.MutableStatWithTempMods(0f);
        available.addTemporaryModFlat(90f, "sh_loss_a", "x", -2f);
        available.addTemporaryModFlat(90f, "sh_loss_b", "x", -2f);
        available.addTemporaryModFlat(90f, "other", "x", -5f);
        com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI food = proxy(
                com.fs.starfarer.api.campaign.econ.CommodityOnMarketAPI.class,
                Map.of("getId", "food", "getAvailableStat", available));
        com.fs.starfarer.api.campaign.econ.MarketAPI market = proxy(
                com.fs.starfarer.api.campaign.econ.MarketAPI.class,
                Map.of("getCommoditiesCopy", new ArrayList<>(List.of(food))));

        assertEquals(Map.of("food", 4), CoopShippingDisruption.SectorWorld.commodityLoss(market));

        CoopShippingDisruption.SectorWorld.writeCommodityLoss(market, Map.of("food", 6));
        assertEquals(Map.of("food", 6), CoopShippingDisruption.SectorWorld.commodityLoss(market));
        assertEquals(-11f, available.getModifiedValue(), 1e-4f, "the unrelated mod stays");

        CoopShippingDisruption.SectorWorld.writeCommodityLoss(market, Map.of());
        assertEquals(Map.of(), CoopShippingDisruption.SectorWorld.commodityLoss(market));
        assertEquals(-5f, available.getModifiedValue(), 1e-4f);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Map<String, Object> answers) {
        return (T) java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (p, m, a) -> switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    case "toString" -> "Fake" + type.getSimpleName();
                    default -> answers.containsKey(m.getName()) ? answers.get(m.getName())
                            : coop.testing.ProxyDefaults.defaultValue(m.getReturnType());
                });
    }

    private static final class FakeWorld implements CoopShippingDisruption.World {
        final Map<String, CoopShippingDisruption.Entry> local = new HashMap<>();
        int writes;

        @Override
        public List<String> disruptedMarketIds() {
            return new ArrayList<>(local.keySet());
        }

        @Override
        public CoopShippingDisruption.Entry read(String marketId) {
            return local.get(marketId);
        }

        @Override
        public boolean write(CoopShippingDisruption.Entry entry) {
            local.put(entry.marketId(), entry);
            writes++;
            return true;
        }

        @Override
        public void clear(String marketId) {
            local.remove(marketId);
        }
    }
}
