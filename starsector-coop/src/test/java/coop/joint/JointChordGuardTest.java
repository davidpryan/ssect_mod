package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointChordGuardTest {

    private static final int ENTER = 28;
    private static final int MAC_L = 38;
    private static final int MAC_H = 35;
    private static final int MAC_I = 23;
    private static final int NUMPAD_4 = 75;

    private static JointChordGuard pcDefaults() {
        JointKeyBindings partner = JointKeyBindings.partnerDefaults(JointPlatform.PC);
        JointKeyBindings fighter = JointKeyBindings.fighterDefaults(JointPlatform.PC).without(partner.asMap().keySet());
        return JointChordGuard.of(null, partner, fighter);
    }

    private static JointChordGuard mac() {
        Map<String, Integer> cc = JointKeyBindings.COOP_COMBAT_P2_MAC_KEYS;
        JointKeyBindings partner = JointKeyBindings.fromCoopCombat(cc, JointKeyBindings.modifiersFor(JointPlatform.MAC));
        JointKeyBindings fighter = JointKeyBindings.fighterDefaults(JointPlatform.MAC).without(partner.asMap().keySet());
        return JointChordGuard.of(cc, partner, fighter);
    }

    @Test
    void modifierPlusEnterNeverReachesTheGame() {
        // Enter is the partner's cycle-stance order and vanilla's retreat key for player 1's flagship.
        assertTrue(pcDefaults().hides(ENTER, true, true));
    }

    @Test
    void theWholeChordIsHiddenNotOnlyTheOrderKeys() {
        // Turning is no order, but Right Option + L must not fire the map's light-escort shortcut.
        JointChordGuard guard = mac();
        assertTrue(guard.hides(MAC_L, true, true));
        assertTrue(guard.hides(MAC_H, true, true));
        assertTrue(guard.hides(MAC_I, true, true));
        assertTrue(pcDefaults().hides(NUMPAD_4, true, true), "turn left on the numpad");
    }

    @Test
    void nothingIsHiddenWithoutTheModifier() {
        // Without the modifier the Cooperative Combat fork decides, from who is flying.
        JointChordGuard guard = pcDefaults();
        assertFalse(guard.hides(ENTER, false, false));
        assertFalse(guard.hides(NUMPAD_4, false, false));
        assertFalse(guard.hides(199, false, false), "Home, the fighter's escort order");
    }

    @Test
    void theFightersOrderKeysAreHiddenWithTheirModifier() {
        JointChordGuard guard = pcDefaults();
        assertTrue(guard.hides(199, false, true), "Home");
        assertTrue(guard.hides(211, false, true), "Delete");
        assertTrue(mac().hides(9, false, true), "8 on a Mac, vanilla's control group 8");
    }

    @Test
    void escapeAndTheModifiersAlwaysReachTheGame() {
        Map<String, Integer> cc = new HashMap<>(JointKeyBindings.COOP_COMBAT_P2_DEFAULT_KEYS);
        cc.put("TURN_LEFT", JointChordGuard.ESCAPE);
        JointKeyBindings partner = JointKeyBindings.fromCoopCombat(cc, JointKeyBindings.modifiersFor(JointPlatform.PC));
        JointChordGuard guard = JointChordGuard.of(cc, partner, JointKeyBindings.fighterDefaults(JointPlatform.PC));
        assertFalse(guard.hides(JointChordGuard.ESCAPE, true, true));
        assertFalse(guard.hides(JointKeyBindings.RIGHT_CTRL, true, true));
        assertFalse(guard.hides(JointKeyBindings.RIGHT_OPTION, true, true));
    }

    @Test
    void followsThePlayersOwnKeysAndFillsMissingOnesFromTheDefaults() {
        Map<String, Integer> cc = Map.of("TURN_LEFT", 30, "FIRE", 57);
        JointKeyBindings partner = JointKeyBindings.fromCoopCombat(cc, JointKeyBindings.RIGHT_CTRL);
        JointChordGuard guard = JointChordGuard.of(cc, partner, JointKeyBindings.none());
        assertTrue(guard.hides(30, true, false), "their own turn-left key");
        assertTrue(guard.hides(57, true, false), "their own fire key");
        assertFalse(guard.hides(NUMPAD_4, true, false), "the default turn-left key they moved away from");
        assertTrue(guard.hides(ENTER, true, false), "weapon group keeps its default");
    }

    @Test
    void anOverrideKeyIsPartOfTheChord() {
        JointKeyBindings partner = JointKeyBindings.parse("ESCORT_ME=44",
                JointKeyBindings.partnerDefaults(JointPlatform.PC));
        JointChordGuard guard = JointChordGuard.of(null, partner, JointKeyBindings.none());
        assertTrue(guard.hides(44, true, false));
    }

    @Test
    void aSeatWithNoModifierHidesNothingHere() {
        JointKeyBindings partner = JointKeyBindings.parse("MODIFIER=0", JointKeyBindings.partnerDefaults(JointPlatform.PC));
        JointChordGuard guard = JointChordGuard.of(null, partner, JointKeyBindings.none());
        assertFalse(guard.hides(ENTER, true, true));
        assertFalse(JointChordGuard.NONE.hides(ENTER, true, true));
    }
}
