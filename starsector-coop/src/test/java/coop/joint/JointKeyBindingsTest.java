package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointKeyBindingsTest {

    @Test
    void partnerDefaultsAreRightCtrlPlusCooperativeCombatKeys() {
        JointKeyBindings keys = JointKeyBindings.partnerDefaults();
        assertEquals(JointKeyBindings.RIGHT_CTRL, keys.modifier());
        assertEquals(JointWingman.Action.values().length, keys.asMap().size());
        assertEquals(JointWingman.Action.ENGAGE_MY_TARGET, keys.actionFor(82, true), "Numpad 0, fire");
        assertEquals(JointWingman.Action.DEPLOY_NEXT, keys.actionFor(210, true), "Insert, pilot next ship");
        for (Integer code : keys.asMap().keySet()) {
            assertTrue(JointKeyBindings.COOP_COMBAT_P2_DEFAULTS.contains(code), "not a Cooperative Combat key: " + code);
        }
        assertEquals(JointWingman.Action.values().length, new HashSet<>(keys.asMap().values()).size());
    }

    @Test
    void nothingFiresWithoutTheModifier() {
        JointKeyBindings keys = JointKeyBindings.partnerDefaults();
        assertNull(keys.actionFor(82, false), "a plain Numpad 0 is Cooperative Combat's fire, not an order");
        assertEquals(JointWingman.Action.ENGAGE_MY_TARGET, keys.actionFor(82));
    }

    @Test
    void followsThePlayersOwnCooperativeCombatKeys() {
        JointKeyBindings keys = JointKeyBindings.fromCoopCombat(Map.of("FIRE", 57, "SELECT_SHIP", 210),
                JointKeyBindings.RIGHT_CTRL);
        assertEquals(JointWingman.Action.ENGAGE_MY_TARGET, keys.actionFor(57, true), "rebound fire key");
        assertNull(keys.actionFor(82, true), "the old fire key no longer orders");
        assertEquals(JointWingman.Action.ESCORT_ME, keys.actionFor(76, true), "missing actions keep the shipped key");
    }

    @Test
    void fighterFallbackIsRightCtrlPlusTheNavigationBlockAndSharesNoKey() {
        JointKeyBindings fighter = JointKeyBindings.fighterDefaults();
        JointKeyBindings partner = JointKeyBindings.partnerDefaults();
        assertEquals(JointKeyBindings.RIGHT_CTRL, fighter.modifier());
        assertEquals(JointWingman.Action.ESCORT_ME, fighter.actionFor(199, true));
        Set<Integer> shared = new HashSet<>(fighter.asMap().keySet());
        shared.retainAll(partner.asMap().keySet());
        assertTrue(shared.isEmpty(), "who pressed is decided by the key: " + shared);
        for (Integer code : fighter.asMap().keySet()) {
            assertFalse(JointKeyBindings.COOP_COMBAT_P2_DEFAULTS.contains(code), "collides with player 2: " + code);
        }
    }

    @Test
    void overridesRebindUnbindAndSetTheModifier() {
        JointKeyBindings keys = JointKeyBindings.parse("escort_me=59, CANCEL_ALL=0; nonsense, RALLY_ON_ME=x, MODIFIER=0",
                JointKeyBindings.partnerDefaults());
        assertEquals(0, keys.modifier());
        assertEquals(JointWingman.Action.ESCORT_ME, keys.actionFor(59, false));
        assertNull(keys.actionFor(76), "escort moved off Numpad 5");
        assertNull(keys.actionFor(74), "cancel unbound");
        assertEquals(JointWingman.Action.RALLY_ON_ME, keys.actionFor(80, false));
    }

    @Test
    void aKeyMovedOntoAnotherActionsKeyTakesIt() {
        JointKeyBindings keys = JointKeyBindings.parse("FULL_ASSAULT=82", JointKeyBindings.partnerDefaults());
        assertEquals(JointWingman.Action.FULL_ASSAULT, keys.actionFor(82));
        assertFalse(keys.asMap().containsValue(JointWingman.Action.ENGAGE_MY_TARGET));
        assertNull(keys.actionFor(72));
        assertEquals(JointKeyBindings.RIGHT_CTRL, keys.modifier(), "the base modifier is kept");
    }

    @Test
    void noneHasNoKeys() {
        assertTrue(JointKeyBindings.none().asMap().isEmpty());
        assertNull(JointKeyBindings.none().actionFor(82, true));
    }
}
