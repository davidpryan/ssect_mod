package coop.joint;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Join any battle hands the partner a ship in a battle their fleet is not in, so joint command stays
 * idle there; the partner's keys (the remote pilot) must still reach Cooperative Combat.
 */
class JointIdlePilotTest {

    @AfterEach
    void reset() {
        JointHooks.reset();
    }

    /** A campaign battle with no partner fleet (no sector in a unit test, so no mirror is found). */
    private static CombatEngineAPI engine(Map<String, Object> data, boolean[] over) {
        return (CombatEngineAPI) Proxy.newProxyInstance(JointIdlePilotTest.class.getClassLoader(),
                new Class<?>[]{CombatEngineAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getCustomData" -> data;
                    case "isInCampaign" -> true;
                    case "isCombatOver" -> over[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "fake engine";
                    default -> method.getReturnType() == boolean.class ? false
                            : method.getReturnType() == float.class ? 0f
                            : method.getReturnType() == int.class ? 0 : null;
                });
    }

    @Test
    void aPartnerWhoJoinedStillFliesWhileJointCommandIsIdle() {
        JointHooks.setSettingsSource(() -> Map.of(JointCommandSettings.KEY_MODE, "CO_ADMIRALS"));
        Map<String, Object> data = new HashMap<>();
        boolean[] over = {false};
        JointCommandCombatPlugin plugin = new JointCommandCombatPlugin();
        plugin.init(engine(data, over));

        String order = JointOrderCodec.encode(JointOrder.untargeted(3L, JointSeat.PARTNER, JointOrderType.CANCEL,
                List.of("p:a"), ""));
        JointHooks.offerRemoteOrder(order);
        JointHooks.offerRemoteOrder(new JointPilotInput(1L, System.currentTimeMillis(), Set.of("FIRE"),
                JointPilotInput.AIM_NONE, 0f, 0f, 0L).encode());
        plugin.advance(0.016f, List.of());

        Object published = data.get(JointRemotePilot.key(JointRemotePilot.DEFAULT_PLAYER));
        assertTrue(published instanceof Map, "the partner's keys are published for Cooperative Combat");
        assertEquals(Set.of("FIRE"), ((Map<?, ?>) published).get("actions"));
        assertTrue(JointHooks.drainRemoteOrders().isEmpty(), "orders need joint command and are dropped");

        over[0] = true;
        plugin.advance(0.016f, List.of());
        assertFalse(data.containsKey(JointRemotePilot.key(JointRemotePilot.DEFAULT_PLAYER)),
                "the end of the battle lets go of the ship");
    }

    @Test
    void aPartnerWhoseConnectionDropsWhileFlyingPausesTheBattleOnce() {
        JointHooks.setSettingsSource(() -> Map.of(JointCommandSettings.KEY_MODE, "CO_ADMIRALS"));
        long[] silence = {0L};
        JointHooks.setPartnerSilence(() -> silence[0]);
        Map<String, Object> data = new HashMap<>();
        boolean[] over = {false};
        int[] pauses = {0};
        boolean[] paused = {false};
        CombatEngineAPI engine = (CombatEngineAPI) Proxy.newProxyInstance(JointIdlePilotTest.class.getClassLoader(),
                new Class<?>[]{CombatEngineAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getCustomData" -> data;
                    case "isInCampaign" -> true;
                    case "isCombatOver" -> over[0];
                    case "isPaused" -> paused[0];
                    case "setPaused" -> {
                        paused[0] = (Boolean) args[0];
                        if (paused[0]) {
                            pauses[0]++;
                        }
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "fake engine";
                    default -> method.getReturnType() == boolean.class ? false
                            : method.getReturnType() == float.class ? 0f
                            : method.getReturnType() == int.class ? 0 : null;
                });
        JointCommandCombatPlugin plugin = new JointCommandCombatPlugin();
        plugin.init(engine);

        JointHooks.offerRemoteOrder(new JointPilotInput(1L, System.currentTimeMillis(), Set.of("FIRE"),
                JointPilotInput.AIM_NONE, 0f, 0f, 0L).encode());
        plugin.advance(0.016f, List.of());
        assertEquals(0, pauses[0], "a partner who is heard from is fine");

        silence[0] = JointPilotDropWatch.DROP_AFTER_MILLIS;
        plugin.advance(0.016f, List.of());
        assertEquals(1, pauses[0], "nothing from a partner who was flying: the battle pauses");

        paused[0] = false; // the player still fighting unpauses
        plugin.advance(0.016f, List.of());
        plugin.advance(0.016f, List.of());
        assertEquals(1, pauses[0], "once per drop, never again while it lasts");

        silence[0] = 0L;
        plugin.advance(0.016f, List.of());
        assertFalse(paused[0], "their traffic coming back never pauses or unpauses anything");
        assertEquals(1, pauses[0]);
    }
}
