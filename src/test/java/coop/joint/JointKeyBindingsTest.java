package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointKeyBindingsTest {

    @Test
    void defaultsCoverEveryActionAndAvoidCooperativeCombat() {
        JointKeyBindings keys = JointKeyBindings.partnerDefaults();
        assertEquals(JointWingman.Action.values().length, keys.asMap().size());
        for (Integer code : keys.asMap().keySet()) {
            assertFalse(JointKeyBindings.COOP_COMBAT_P2_DEFAULTS.contains(code), "collides with player 2: " + code);
        }
        Set<JointWingman.Action> actions = new HashSet<>(keys.asMap().values());
        assertEquals(JointWingman.Action.values().length, actions.size());
    }

    @Test
    void fighterHasNoHotkeysByDefault() {
        assertTrue(JointKeyBindings.none().asMap().isEmpty());
    }

    @Test
    void overridesRebindAndUnbind() {
        JointKeyBindings keys = JointKeyBindings.parse("escort_me=59, CANCEL_ALL=0; nonsense, RALLY_ON_ME=x",
                JointKeyBindings.partnerDefaults());
        assertEquals(JointWingman.Action.ESCORT_ME, keys.actionFor(59));
        assertNull(keys.actionFor(199));
        assertNull(keys.actionFor(209));
        assertEquals(JointWingman.Action.RALLY_ON_ME, keys.actionFor(207));
    }

    @Test
    void aKeyMovedOntoAnotherActionsKeyTakesIt() {
        JointKeyBindings keys = JointKeyBindings.parse("FULL_ASSAULT=199", JointKeyBindings.partnerDefaults());
        assertEquals(JointWingman.Action.FULL_ASSAULT, keys.actionFor(199));
        assertFalse(keys.asMap().containsValue(JointWingman.Action.ESCORT_ME));
        assertNull(keys.actionFor(200));
    }
}
