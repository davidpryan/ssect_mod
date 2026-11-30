package coop.debug;

import com.fs.starfarer.api.campaign.SectorAPI;
import coop.net.CoopNetPump;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The test run's safeguards on the agent bridge: the launch-line token and the verb allow-list. */
class CoopBridgeAccessTest {

    private static final CoopAgentCommands.Context EMPTY = new CoopAgentCommands.Context() {
        @Override
        public SectorAPI sector() {
            return null;
        }

        @Override
        public CoopNetPump pump() {
            return null;
        }
    };

    private static JSONObject request(String verb, String token) throws JSONException {
        JSONObject r = new JSONObject();
        r.put("id", 7);
        r.put("cmd", verb);
        if (token != null) {
            r.put("token", token);
        }
        return r;
    }

    @Test
    void openAccessIsTheOldBridgeNoTokenEveryVerb() throws JSONException {
        CoopBridgeAccess open = CoopBridgeAccess.open();
        assertFalse(open.tokenRequired());
        assertNull(open.allowedVerbs());
        assertNull(open.refusal(request("give", null), "give", false));
        assertNull(open.refusal(request("memory", null), "memory", false));
    }

    @Test
    void aBlankTokenOrVerbsSettingMeansNone() {
        CoopBridgeAccess access = new CoopBridgeAccess("   ", "  ");
        assertFalse(access.tokenRequired());
        assertNull(access.allowedVerbs());
    }

    @Test
    void withATokenEveryRequestMustCarryItExactly() throws JSONException {
        CoopBridgeAccess access = new CoopBridgeAccess("s3cret-token", "all");
        assertTrue(access.tokenRequired());
        assertNull(access.refusal(request("status", "s3cret-token"), "status", false));
        assertTrue(access.refusal(request("status", null), "status", false).contains("token"));
        assertTrue(access.refusal(request("status", ""), "status", false).contains("token"));
        assertTrue(access.refusal(request("status", "s3cret-toke"), "status", false).contains("token"));
        assertTrue(access.refusal(request("status", "s3cret-token2"), "status", false).contains("token"));
        assertTrue(access.refusal(request("status", "S3CRET-TOKEN"), "status", false).contains("token"));
    }

    @Test
    void aWrongTokenIsRefusedBeforeTheVerbListIsConsulted() throws JSONException {
        CoopBridgeAccess access = new CoopBridgeAccess("abc", "test");
        String refusal = access.refusal(request("memory", "nope"), "memory", false);
        assertTrue(refusal.contains("token"), refusal);
        assertFalse(refusal.contains("memory"), "a caller without the token learns nothing about the list");
    }

    @Test
    void theTestPresetAllowsTheRunnerVerbsAndNoQaLevers() {
        CoopBridgeAccess access = new CoopBridgeAccess(null, "test");
        for (String verb : new String[]{"hello", "connect", "status", "lobby", "press", "dialog", "battle",
                "combat", "combatscript", "cleanup", "ability", "ships", "archon", "save"}) {
            assertTrue(access.allows(verb), verb);
        }
        for (String verb : new String[]{"memory", "give", "addship", "wallet", "xp", "storypoints", "netfault",
                "setcr", "rep", "option", "refit", "gift", "teleport", "lightspawn", "wreckspawn"}) {
            assertFalse(access.allows(verb), verb);
        }
    }

    @Test
    void theCampaignPresetAddsTheSharedCampaignChecksAndStillNoQaLevers() {
        CoopBridgeAccess access = new CoopBridgeAccess(null, "test,campaign");
        for (String verb : new String[]{"hello", "lobby", "battle", "screenshot", "wallet", "xp", "storypoints",
                "gift", "rep", "intel", "cargo", "market", "dock", "trade"}) {
            assertTrue(access.allows(verb), verb);
        }
        for (String verb : new String[]{"memory", "give", "addship", "netfault", "setcr", "option", "refit",
                "teleport", "lightspawn", "wreckspawn", "encounterspawn", "objective", "expedition"}) {
            assertFalse(access.allows(verb), verb);
        }
        assertFalse(new CoopBridgeAccess(null, "test").allows("dock"), "the plain test list makes no campaign edits");
        assertTrue(new CoopBridgeAccess(null, "campaign").allows("hello"), "hello answers on any list");
    }

    @Test
    void theFullPresetAddsSeedingOptionsAndRefitOnTopOfTheCampaignList() {
        CoopBridgeAccess full = new CoopBridgeAccess(null, "test,campaign,full");
        for (String verb : new String[]{"hello", "battle", "wallet", "trade", "testcampaign", "seed", "option",
                "refit"}) {
            assertTrue(full.allows(verb), verb);
        }
        for (String verb : new String[]{"memory", "give", "addship", "netfault", "setcr", "teleport", "lightspawn",
                "wreckspawn", "encounterspawn"}) {
            assertFalse(full.allows(verb), "the full list is still not the QA levers: " + verb);
        }
        CoopBridgeAccess campaign = new CoopBridgeAccess(null, "test,campaign");
        for (String verb : CoopBridgeAccess.FULL_VERBS) {
            assertFalse(campaign.allows(verb), "bridge both on (test,campaign) must not seed: " + verb);
        }
        assertTrue(CoopBridgeAccess.namesFullList("test,campaign,full"));
        assertTrue(CoopBridgeAccess.namesFullList(" FULL "));
        assertFalse(CoopBridgeAccess.namesFullList("test,campaign"));
        assertFalse(CoopBridgeAccess.namesFullList("fullish"));
        assertFalse(CoopBridgeAccess.namesFullList(null));
    }

    @Test
    void everyTestVerbExistsInTheLiveRegistry() {
        Set<String> live = new CoopAgentCommands(CoopAgentCommands.liveHandlers(), CoopBridgeAccess.open()).verbs();
        for (String verb : CoopBridgeAccess.TEST_VERBS) {
            assertTrue(live.contains(verb), "the test preset names a verb nothing answers: " + verb);
        }
        for (String verb : CoopBridgeAccess.COMBAT_VERBS) {
            assertTrue(live.contains(verb), "the combat set names a verb nothing answers: " + verb);
        }
        for (String verb : CoopBridgeAccess.CAMPAIGN_VERBS) {
            assertTrue(live.contains(verb), "the campaign set names a verb nothing answers: " + verb);
        }
        for (String verb : CoopBridgeAccess.FULL_VERBS) {
            assertTrue(live.contains(verb), "the full set names a verb nothing answers: " + verb);
        }
    }

    @Test
    void aCommaListIsExactlyThoseVerbsPlusHello() {
        CoopBridgeAccess access = new CoopBridgeAccess(null, " Status, lobby ,,");
        assertEquals(Set.of("status", "lobby", "hello"), access.allowedVerbs());
        assertFalse(access.allows("battle"));
    }

    @Test
    void aCommaListCanExtendTheTestPreset() {
        CoopBridgeAccess access = new CoopBridgeAccess(null, "test,wallet");
        assertTrue(access.allows("wallet"));
        assertTrue(access.allows("lobby"));
        assertFalse(access.allows("memory"));
    }

    @Test
    void duringABattleOnlyTheCombatVerbsAnswer() throws JSONException {
        CoopBridgeAccess access = new CoopBridgeAccess(null, "all");
        assertNull(access.refusal(request("combat", null), "combat", true));
        assertNull(access.refusal(request("hello", null), "hello", true));
        assertTrue(access.refusal(request("status", null), "status", true).startsWith("busy"));
        assertTrue(access.refusal(request("lobby", null), "lobby", true).startsWith("busy"));
        assertNull(access.refusal(request("status", null), "status", false));
    }

    @Test
    void theSecretComparisonIsExact() {
        assertTrue(CoopBridgeAccess.sameSecret("abc", "abc"));
        assertFalse(CoopBridgeAccess.sameSecret("abc", "ab"));
        assertFalse(CoopBridgeAccess.sameSecret("abc", "abcd"));
        assertFalse(CoopBridgeAccess.sameSecret("abc", ""));
        assertFalse(CoopBridgeAccess.sameSecret("abc", null));
        assertFalse(CoopBridgeAccess.sameSecret("abc", "abd"));
    }

    @Test
    void theDescriptionNeverPrintsTheToken() {
        String line = new CoopBridgeAccess("very-secret-value", "test").describe();
        assertFalse(line.contains("very-secret-value"), line);
        assertTrue(line.contains("token required"), line);
        assertTrue(line.contains("verbs=test"), line);
    }

    @Test
    void dispatchRefusesWithoutTheTokenAndAnswersWithIt() throws JSONException {
        Map<String, CoopAgentCommands.Handler> handlers = new LinkedHashMap<>();
        handlers.put("echo", (args, context) -> new JSONObject().put("ok", "yes"));
        handlers.put("memory", (args, context) -> new JSONObject().put("ok", "never"));
        CoopAgentCommands commands = new CoopAgentCommands(handlers, new CoopBridgeAccess("t0k", "echo"));

        JSONObject missing = new JSONObject(commands.dispatch("{\"id\":1,\"cmd\":\"echo\"}", EMPTY));
        assertFalse(missing.getBoolean("ok"));
        assertTrue(missing.getString("error").contains("token"));

        JSONObject good = new JSONObject(commands.dispatch("{\"id\":2,\"cmd\":\"echo\",\"token\":\"t0k\"}", EMPTY));
        assertTrue(good.getBoolean("ok"), good.toString());
        assertEquals(2, good.getInt("id"));

        JSONObject notListed = new JSONObject(commands.dispatch("{\"id\":3,\"cmd\":\"memory\",\"token\":\"t0k\"}", EMPTY));
        assertFalse(notListed.getBoolean("ok"));
        assertTrue(notListed.getString("error").contains("not allowed"), notListed.toString());
    }

    @Test
    void aBridgePumpedFromABattleAnswersOnlyCombatVerbs() throws JSONException {
        Map<String, CoopAgentCommands.Handler> handlers = new LinkedHashMap<>();
        handlers.put("combat", (args, context) -> new JSONObject().put("seen", true));
        handlers.put("status", (args, context) -> new JSONObject().put("seen", true));
        // Socketless sessions and the dispatch seam: a full frame would first bind port 1 on
        // loopback, which a sandboxed or non-root run refuses, and a frame whose bind fails
        // dispatches nothing (zero replies on william's Mac, #128). Only the access rule is tested.
        CoopAgentBridge bridge = new CoopAgentBridge(1, new CoopAgentCommands(handlers), EMPTY);
        bridge.enqueueRequestForTesting("{\"id\":1,\"cmd\":\"combat\"}");
        bridge.enqueueRequestForTesting("{\"id\":2,\"cmd\":\"status\"}");
        assertEquals(2, bridge.dispatchFromCombatForTesting());
        java.util.List<String> responses = bridge.drainResponsesForTesting();
        assertEquals(2, responses.size(), responses.toString());
        assertTrue(new JSONObject(responses.get(0)).getBoolean("ok"));
        JSONObject busy = new JSONObject(responses.get(1));
        assertFalse(busy.getBoolean("ok"));
        assertTrue(busy.getString("error").contains("busy"), busy.toString());

        bridge.enqueueRequestForTesting("{\"id\":3,\"cmd\":\"status\"}");
        assertEquals(1, bridge.dispatchBuffered());
        assertTrue(new JSONObject(bridge.drainResponsesForTesting().get(0)).getBoolean("ok"),
                "outside the battle the same verb answers");
    }
}
