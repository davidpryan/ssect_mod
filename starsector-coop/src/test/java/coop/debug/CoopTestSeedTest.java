package coop.debug;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The full test run's seeding: its three gates, its bounds and the marked campaign's notice. */
class CoopTestSeedTest {

    @Test
    void seedingNeedsALiveSessionThePartnerOnThisComputerAndAMarkedCampaign() {
        assertNull(CoopTestSeed.refusal(true, true, true, true));
        assertNull(CoopTestSeed.refusal(true, true, false, false), "marking needs no mark");
        assertTrue(CoopTestSeed.refusal(false, true, true, true).contains("no live co-op session"));
        String other = CoopTestSeed.refusal(true, false, true, true);
        assertNotNull(other);
        assertTrue(other.contains("another computer"), "real play is two computers: " + other);
        assertTrue(CoopTestSeed.refusal(true, false, false, false).contains("another computer"),
                "marking is refused from another computer too");
        assertTrue(CoopTestSeed.refusal(true, true, false, true).contains("not marked"));
    }

    @Test
    void aMarkedCampaignSaysSoAndAnUnmarkedOneSaysNothing() {
        assertEquals(List.of(), CoopTestSeed.noticeLines(null, null));
        assertEquals(List.of(), CoopTestSeed.noticeLines("  ", "1000 credits"));
        List<String> lines = CoopTestSeed.noticeLines("marked by the full test run on 3 Mar 206", null);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).contains("co-op test campaign"), lines.get(0));
        assertTrue(lines.get(0).contains("play for real on a save of your own"), lines.get(0));
        String seeded = CoopTestSeed.noticeLines("marked", "1000000 credits, 500 supplies").get(0);
        assertTrue(seeded.contains("gave it 1000000 credits, 500 supplies"), seeded);
    }

    @Test
    void theRunningTotalAddsUpAcrossCallsAndSkipsJunk() {
        Map<String, Long> units = new LinkedHashMap<>();
        units.put("supplies", 500L);
        units.put("fuel", 300L);
        String first = CoopTestSeed.addToTotal("", 1_000_000L, units, 2);
        assertEquals("1000000 credits, 500 supplies, 300 fuel, 2 ships", first);
        String second = CoopTestSeed.addToTotal(first, 5L, Map.of("supplies", 10L), 0);
        assertEquals("1000005 credits, 510 supplies, 300 fuel, 2 ships", second);
        assertEquals(Map.of("credits", 7L), CoopTestSeed.parseTotal("7 credits, lots of fuel, , x"));
        assertEquals(Map.of(), CoopTestSeed.parseTotal(null));
    }

    @Test
    void cargoAndShipsAreBoundedPerCall() throws JSONException {
        JSONObject ok = new JSONObject().put("commodities", new JSONObject().put("supplies", 500).put("fuel", 5000));
        assertEquals(Map.of("supplies", 500L, "fuel", 5000L), CoopTestSeed.units(ok));
        assertEquals(Map.of(), CoopTestSeed.units(new JSONObject()));
        assertThrows(IllegalArgumentException.class, () -> CoopTestSeed.units(
                new JSONObject().put("commodities", new JSONObject().put("supplies", 5001))));
        assertThrows(IllegalArgumentException.class, () -> CoopTestSeed.units(
                new JSONObject().put("commodities", new JSONObject().put("supplies", 0))));
        assertThrows(IllegalArgumentException.class, () -> CoopTestSeed.units(
                new JSONObject().put("commodities", new JSONObject().put("supplies", 1.5))));
        JSONObject many = new JSONObject();
        for (int i = 0; i <= CoopTestSeed.MAX_COMMODITIES; i++) {
            many.put("c" + i, 1);
        }
        assertThrows(IllegalArgumentException.class,
                () -> CoopTestSeed.units(new JSONObject().put("commodities", many)));

        assertEquals(List.of("buffalo_Standard", "wolf_CS"), CoopTestSeed.variants(new JSONObject().put("ships",
                new JSONArray(List.of("buffalo_Standard", " wolf_CS ", "")))));
        JSONArray five = new JSONArray(List.of("a", "b", "c", "d", "e"));
        assertThrows(IllegalArgumentException.class, () -> CoopTestSeed.variants(new JSONObject().put("ships", five)));
    }

    @Test
    void theVerbsAreOnTheFullListOnly() {
        assertTrue(CoopBridgeAccess.FULL_VERBS.contains("seed"));
        assertTrue(CoopBridgeAccess.FULL_VERBS.contains("testcampaign"));
        assertTrue(!CoopBridgeAccess.CAMPAIGN_VERBS.contains("seed") && !CoopBridgeAccess.TEST_VERBS.contains("seed"));
    }
}
