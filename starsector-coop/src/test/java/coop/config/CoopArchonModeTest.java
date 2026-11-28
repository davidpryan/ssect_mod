package coop.config;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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
            assertTrue(CoopArchonMode.on(policy, key), key);
        }
        assertEquals("CO_ADMIRALS", CoopArchonMode.jointMode(policy));
    }

    @Test
    void withArchonModeOffEverythingIsOff() {
        CoopOptionsPolicy policy = policy();
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "false");
        for (String key : CoopArchonMode.COVERED) {
            assertFalse(CoopArchonMode.on(policy, key), key);
        }
        assertEquals("OFF", CoopArchonMode.jointMode(policy));
    }

    @Test
    void theOneSwitchTurnsOnEveryCoveredRule() {
        CoopOptionsPolicy policy = policy();
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "true");
        for (String key : CoopArchonMode.COVERED) {
            assertTrue(CoopArchonMode.on(policy, key), key);
        }
        assertFalse(CoopArchonMode.on(policy, CoopOptionsRegistry.JOINT_COMMAND),
                "experimental joint command is never covered");
        assertEquals("CO_ADMIRALS", CoopArchonMode.jointMode(policy));
    }

    @Test
    void anExplicitJointModeWinsOverArchonMode() {
        CoopOptionsPolicy policy = policy();
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "true");
        policy.set(CoopOptionsRegistry.JOINT_MODE, "OWN_SHIPS");
        assertEquals("OWN_SHIPS", CoopArchonMode.jointMode(policy));
    }

    @Test
    void eachRuleStillWorksOnItsOwn() {
        CoopOptionsPolicy policy = policy();
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "false");
        policy.set(CoopOptionsRegistry.FREE_RESPEC, "true");
        assertTrue(CoopArchonMode.on(policy, CoopOptionsRegistry.FREE_RESPEC));
        assertFalse(CoopArchonMode.on(policy, CoopOptionsRegistry.SHARED_XP));
    }
}
