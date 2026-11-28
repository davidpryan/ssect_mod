package coop.config;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopArchonModeTest {

    private final Map<String, Object> persistent = new LinkedHashMap<>();

    private static CoopOptionsStore storeWith(Map<String, Object> common) {
        JSONObject json = new JSONObject();
        try {
            for (Map.Entry<String, Object> entry : common.entrySet()) {
                json.put(entry.getKey(), entry.getValue());
            }
        } catch (JSONException ex) {
            throw new IllegalStateException(ex);
        }
        return new CoopOptionsStore(new CoopOptionsStore.JsonSource() {
            @Override
            public JSONObject shipped() {
                return null;
            }

            @Override
            public JSONObject common() {
                return json;
            }
        }, key -> null);
    }


    private CoopOptionsPolicy policy() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, () -> persistent);
        policy.ensureSeeded(storeWith(Map.of()));
        return policy;
    }

    @Test
    void archonModeIsOnByDefaultSoEveryCoveredRuleIs() {
        CoopOptionsPolicy policy = policy();
        assertTrue(policy.effectiveBool(CoopOptionsRegistry.ARCHON_MODE));
        for (String key : CoopArchonMode.COVERED) {
            assertTrue(policy.effectiveBool(key), key + ": its own switch is on by default");
            assertTrue(CoopArchonMode.on(policy, key), key);
        }
        assertEquals("CO_ADMIRALS", CoopArchonMode.jointMode(policy));
        assertFalse(CoopArchonMode.on(policy, CoopOptionsRegistry.JOINT_COMMAND),
                "experimental joint command is never covered");
    }

    @Test
    void withArchonModeOffEverythingIsOffWhateverItsOwnSwitchSays() {
        CoopOptionsPolicy policy = policy();
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "false");
        for (String key : CoopArchonMode.COVERED) {
            assertTrue(policy.effectiveBool(key), key);
            assertFalse(CoopArchonMode.on(policy, key), key);
        }
        assertEquals("OFF", CoopArchonMode.jointMode(policy));
    }

    @Test
    void oneRuleTurnsOffAloneWhileArchonModeStaysOn() {
        CoopOptionsPolicy policy = policy();
        policy.set(CoopOptionsRegistry.SHARED_XP, "false");
        assertFalse(CoopArchonMode.on(policy, CoopOptionsRegistry.SHARED_XP));
        for (String key : CoopArchonMode.COVERED) {
            if (!CoopOptionsRegistry.SHARED_XP.equals(key)) {
                assertTrue(CoopArchonMode.on(policy, key), key + " stays shared");
            }
        }
        policy.set(CoopOptionsRegistry.JOINT_MODE, "OFF");
        assertEquals("OFF", CoopArchonMode.jointMode(policy), "joint command turns off alone too");
        policy.set(CoopOptionsRegistry.JOINT_MODE, "OWN_SHIPS");
        assertEquals("OWN_SHIPS", CoopArchonMode.jointMode(policy));
    }

    @Test
    void everyRuleUnderArchonModeIsOnTheOptionsPage() {
        for (String key : CoopArchonMode.COVERED_ORDER) {
            assertTrue(coop.ui.CoopOptionsView.ARCHON_SECTION_ORDER.contains(key), key);
        }
        assertTrue(coop.ui.CoopOptionsView.ARCHON_SECTION_ORDER.contains(CoopOptionsRegistry.JOINT_MODE));
        assertEquals(CoopArchonMode.COVERED.size() + 2, coop.ui.CoopOptionsView.ARCHON_SECTION_ORDER.size());
    }

    // ---- campaigns stored under the old "own switch or Archon mode" rule ----------------------------

    /** Persistent data as an older build left it: every policy value and a version, no marker. */
    private void storedByAnOlderBuild(Map<String, String> values) {
        for (CoopOptionsRegistry.Option option : CoopOptionsPolicy.policyOptions()) {
            String old = switch (option.key()) {
                case CoopOptionsRegistry.JOINT_MODE -> "OFF";
                default -> CoopArchonMode.COVERED.contains(option.key()) ? "false" : option.defaultValue();
            };
            persistent.put(CoopOptionsPolicy.PERSIST_PREFIX + option.key(), values.getOrDefault(option.key(), old));
        }
        persistent.put(CoopOptionsPolicy.PERSIST_VERSION_KEY, "7");
    }

    @Test
    void anOlderCampaignUnderArchonModeKeepsEveryRuleOn() {
        storedByAnOlderBuild(Map.of(CoopOptionsRegistry.ARCHON_MODE, "true"));
        CoopOptionsPolicy policy = policy();
        for (String key : CoopArchonMode.COVERED) {
            assertTrue(CoopArchonMode.on(policy, key), key);
            assertEquals("true", persistent.get(CoopOptionsPolicy.PERSIST_PREFIX + key), key + " is stored moved");
        }
        assertEquals("CO_ADMIRALS", CoopArchonMode.jointMode(policy));
        assertEquals(CoopArchonMode.RULES_VERSION, persistent.get(CoopArchonMode.RULES_VERSION_KEY));
        assertEquals(7, policy.version(), "a move is not a host edit");
    }

    @Test
    void anOlderCampaignWithSomeRulesOnByTheirOwnSwitchKeepsExactlyThose() {
        storedByAnOlderBuild(Map.of(CoopOptionsRegistry.ARCHON_MODE, "false",
                CoopOptionsRegistry.SHARED_TREASURY, "true",
                CoopOptionsRegistry.JOINT_MODE, "OWN_SHIPS"));
        CoopOptionsPolicy policy = policy();
        assertTrue(policy.effectiveBool(CoopOptionsRegistry.ARCHON_MODE), "Archon mode carries the one rule");
        for (String key : CoopArchonMode.COVERED) {
            assertEquals(CoopOptionsRegistry.SHARED_TREASURY.equals(key), CoopArchonMode.on(policy, key), key);
        }
        assertEquals("OWN_SHIPS", CoopArchonMode.jointMode(policy));
    }

    @Test
    void anOlderCampaignWithNothingOnStaysOffAndGetsTheNewDefaultsForLater() {
        storedByAnOlderBuild(Map.of(CoopOptionsRegistry.ARCHON_MODE, "false"));
        CoopOptionsPolicy policy = policy();
        for (String key : CoopArchonMode.COVERED) {
            assertFalse(CoopArchonMode.on(policy, key), key);
        }
        assertEquals("OFF", CoopArchonMode.jointMode(policy));
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "true");
        for (String key : CoopArchonMode.COVERED) {
            assertTrue(CoopArchonMode.on(policy, key), key + ": turning Archon mode on later shares it");
        }
        assertEquals("CO_ADMIRALS", CoopArchonMode.jointMode(policy));
    }

    @Test
    void aMovedCampaignIsNeverMovedAgain() {
        storedByAnOlderBuild(Map.of(CoopOptionsRegistry.ARCHON_MODE, "true"));
        policy().set(CoopOptionsRegistry.SHARED_XP, "false");
        CoopOptionsPolicy reloaded = policy();
        assertFalse(CoopArchonMode.on(reloaded, CoopOptionsRegistry.SHARED_XP),
                "the host's own off survives the next load");
    }

    @Test
    void aNewCampaignIsNotMoved() {
        CoopOptionsPolicy policy = policy();
        assertEquals(CoopArchonMode.RULES_VERSION, persistent.get(CoopArchonMode.RULES_VERSION_KEY));
        policy.set(CoopOptionsRegistry.SHARED_XP, "false");
        assertFalse(CoopArchonMode.on(policy(), CoopOptionsRegistry.SHARED_XP));
    }

    @Test
    void theMoveKeepsWhatWasInForceForEveryOldCombination() {
        String[] modes = {"OFF", "OWN_SHIPS"};
        for (int mask = 0; mask < (1 << (CoopArchonMode.COVERED_ORDER.size() + 1)); mask++) {
            for (String mode : modes) {
                Map<String, String> old = new HashMap<>();
                old.put(CoopOptionsRegistry.ARCHON_MODE, String.valueOf((mask & 1) != 0));
                for (int i = 0; i < CoopArchonMode.COVERED_ORDER.size(); i++) {
                    old.put(CoopArchonMode.COVERED_ORDER.get(i), String.valueOf((mask & (2 << i)) != 0));
                }
                old.put(CoopOptionsRegistry.JOINT_MODE, mode);
                Map<String, String> moved = CoopArchonMode.migrateFromEitherRule(old);
                boolean archonOld = Boolean.parseBoolean(old.get(CoopOptionsRegistry.ARCHON_MODE));
                boolean archonNew = Boolean.parseBoolean(moved.get(CoopOptionsRegistry.ARCHON_MODE));
                for (String key : CoopArchonMode.COVERED_ORDER) {
                    boolean before = Boolean.parseBoolean(old.get(key)) || archonOld;
                    boolean after = Boolean.parseBoolean(moved.get(key)) && archonNew;
                    assertEquals(before, after, key + " for " + old);
                }
                String jointBefore = archonOld && "OFF".equals(mode) ? "CO_ADMIRALS" : mode;
                String jointAfter = archonNew ? moved.get(CoopOptionsRegistry.JOINT_MODE) : "OFF";
                assertEquals(jointBefore, jointAfter, "joint mode for " + old);
            }
        }
    }

    @Test
    void noStoredRuleReadsAsTheOldDefault() {
        Map<String, String> moved = CoopArchonMode.migrateFromEitherRule(Map.of(CoopOptionsRegistry.ARCHON_MODE, "false"));
        assertEquals("false", moved.get(CoopOptionsRegistry.ARCHON_MODE));
        assertEquals("CO_ADMIRALS", moved.get(CoopOptionsRegistry.JOINT_MODE));
    }
}
