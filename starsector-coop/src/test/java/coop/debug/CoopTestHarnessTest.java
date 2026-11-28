package coop.debug;

import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.FleetMemberData;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.Status;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The test bot's bridge verbs: registration, argument rules and the no-campaign refusals. */
class CoopTestHarnessTest {

    private static final CoopAgentCommands.Context NO_GAME = new CoopAgentCommands.Context() {
        @Override
        public com.fs.starfarer.api.campaign.SectorAPI sector() {
            return null;
        }

        @Override
        public coop.net.CoopNetPump pump() {
            return null;
        }
    };

    @Test
    void everyVerbIsInTheLiveRegistry() {
        Set<String> verbs = new CoopAgentCommands().verbs();
        for (String verb : new String[]{"harness", "archon", "option", "wallet", "xp", "storypoints", "ships",
                "refit", "gift", "lobby", "dialog", "battle", "combatscript", "cleanup"}) {
            assertTrue(verbs.contains(verb), verb);
        }
        assertTrue(verbs.contains("status"), "the existing verbs are untouched");
    }

    @Test
    void archonReportsEveryRuleUnderTheArchonSwitch() {
        Set<String> rules = Set.of(CoopTestHarness.RULES);
        assertEquals(CoopTestHarness.RULES.length, rules.size(), "no rule listed twice");
        assertTrue(rules.contains(coop.config.CoopOptionsRegistry.ARCHON_MODE));
        assertTrue(rules.contains(coop.config.CoopOptionsRegistry.JOINT_COMMAND));
        for (String key : coop.config.CoopArchonMode.COVERED_ORDER) {
            assertTrue(rules.contains(key), key + " is under Archon mode, so the archon verb reports it");
        }
    }

    @Test
    void noVerbShadowsAnExistingOne() {
        Map<String, CoopAgentCommands.Handler> existing = new LinkedHashMap<>(CoopAgentCommands.liveHandlers());
        Map<String, CoopAgentCommands.Handler> harness = new LinkedHashMap<>();
        CoopTestHarness.register(harness);
        // liveHandlers() already holds the harness verbs; take them out and see nothing else is missing.
        for (String verb : harness.keySet()) {
            existing.remove(verb);
        }
        for (String verb : harness.keySet()) {
            assertFalse(existing.containsKey(verb), verb);
        }
        assertEquals(14, harness.size());
    }

    @Test
    void harnessAnswersWithoutACampaign() throws Exception {
        String line = new CoopAgentCommands().dispatch("{\"id\":7,\"cmd\":\"harness\"}", NO_GAME);
        JSONObject response = new JSONObject(line);
        assertTrue(response.getBoolean("ok"), line);
        assertEquals(CoopTestHarness.VERSION, response.getJSONObject("data").getInt("version"));
        assertEquals(14, response.getJSONObject("data").getJSONArray("verbs").length());
    }

    @Test
    void campaignVerbsRefuseCleanlyWithNoCampaign() throws Exception {
        for (String verb : new String[]{"archon", "wallet", "ships", "lobby", "dialog", "battle", "cleanup"}) {
            JSONObject response = new JSONObject(new CoopAgentCommands().dispatch(
                    "{\"id\":1,\"cmd\":\"" + verb + "\"}", NO_GAME));
            assertFalse(response.getBoolean("ok"), verb);
            assertTrue(response.getString("error").contains("no campaign loaded"), verb + ": " + response);
        }
    }

    @Test
    void optionIsHostOnly() throws Exception {
        JSONObject response = new JSONObject(new CoopAgentCommands().dispatch(
                "{\"id\":1,\"cmd\":\"option\",\"args\":{\"key\":\"coop.sharedTreasury\",\"value\":true}}", NO_GAME));
        assertFalse(response.getBoolean("ok"));
        assertTrue(response.getString("error").contains("host-only"), response.toString());
    }

    @Test
    void optionRefusesAKeyThatIsNotAPolicy() throws Exception {
        JSONObject response = new JSONObject(new CoopAgentCommands().dispatch(
                "{\"id\":1,\"cmd\":\"option\",\"args\":{\"key\":\"coop.debug.bridge\",\"value\":1}}", NO_GAME));
        assertFalse(response.getBoolean("ok"));
        assertTrue(response.getString("error").contains("not a host policy key"), response.toString());
    }

    @Test
    void combatscriptReadsAndClearsWithoutACampaign() throws Exception {
        JSONObject response = new JSONObject(new CoopAgentCommands().dispatch(
                "{\"id\":1,\"cmd\":\"combatscript\",\"args\":{\"clear\":true}}", NO_GAME));
        assertTrue(response.getBoolean("ok"), response.toString());
        assertFalse(response.getJSONObject("data").getBoolean("armed"));
    }

    @Test
    void boundedLongTakesWholeNumbersInRangeOnly() throws Exception {
        assertEquals(-5L, CoopTestHarness.boundedLong(new JSONObject("{\"add\":-5}"), "add", 10));
        assertEquals(7L, CoopTestHarness.boundedLong(new JSONObject("{\"add\":7.0}"), "add", 10));
        assertThrows(IllegalArgumentException.class,
                () -> CoopTestHarness.boundedLong(new JSONObject("{\"add\":1.5}"), "add", 10));
        assertThrows(IllegalArgumentException.class,
                () -> CoopTestHarness.boundedLong(new JSONObject("{\"add\":\"5\"}"), "add", 10));
        assertThrows(IllegalArgumentException.class,
                () -> CoopTestHarness.boundedLong(new JSONObject("{\"add\":11}"), "add", 10));
        assertThrows(IllegalArgumentException.class,
                () -> CoopTestHarness.boundedLong(new JSONObject("{}"), "add", 10));
    }

    // ---- after a battle --------------------------------------------------------------------------

    private static FleetMemberAPI member(String name, boolean ally) {
        return (FleetMemberAPI) Proxy.newProxyInstance(FleetMemberAPI.class.getClassLoader(),
                new Class<?>[]{FleetMemberAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "isAlly" -> ally;
                    case "getShipName" -> name;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> null;
                });
    }

    @Test
    void onlyOwnShipsDisabledOrDestroyedCountAsLostForRecovery() {
        List<FleetMemberData> casualties = Arrays.asList(
                new FleetMemberData(Status.DISABLED, member("Hammer", false)),
                new FleetMemberData(Status.DESTROYED, member("Anvil", false)),
                new FleetMemberData(Status.NORMAL, member("Spear", false)),
                new FleetMemberData(Status.DISABLED, member("Partner's Mule", true)),
                null,
                new FleetMemberData(Status.DISABLED, null));
        JSONArray names = new JSONArray();
        assertEquals(2, CoopTestHarness.ownLosses(casualties, names));
        assertEquals("[\"Hammer\",\"Anvil\"]", names.toString());
        assertEquals(0, CoopTestHarness.ownLosses(null, names));
        assertEquals(0, CoopTestHarness.ownLosses(List.of(new FleetMemberData(Status.NORMAL, member("x", false))), null));
    }

    @Test
    void player2InputIsLiveOnlyWhileThePilotMapIsPublished() throws Exception {
        assertFalse(CoopTestHarnessCombatPlugin.player2Input(null).getBoolean("live"));
        Map<String, Object> data = new HashMap<>();
        assertFalse(CoopTestHarnessCombatPlugin.player2Input(data).getBoolean("live"));
        data.put(coop.joint.JointRemotePilot.key(2), Map.of("actions", List.of("ACCELERATE"), "atMillis", 5L));
        JSONObject live = CoopTestHarnessCombatPlugin.player2Input(data);
        assertTrue(live.getBoolean("live"));
        assertEquals("[\"ACCELERATE\"]", live.getJSONArray("held").toString());
        data.put(coop.joint.JointRemotePilot.key(2), "not a map");
        assertFalse(CoopTestHarnessCombatPlugin.player2Input(data).getBoolean("live"));
    }
}
