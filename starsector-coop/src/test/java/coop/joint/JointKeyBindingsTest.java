package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointKeyBindingsTest {

    @Test
    void partnerDefaultsAreRightCtrlPlusCooperativeCombatKeys() {
        JointKeyBindings keys = JointKeyBindings.partnerDefaults(JointPlatform.PC);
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
        JointKeyBindings keys = JointKeyBindings.partnerDefaults(JointPlatform.PC);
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
        JointKeyBindings fighter = JointKeyBindings.fighterDefaults(JointPlatform.PC);
        JointKeyBindings partner = JointKeyBindings.partnerDefaults(JointPlatform.PC);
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
                JointKeyBindings.partnerDefaults(JointPlatform.PC));
        assertEquals(0, keys.modifier());
        assertEquals(JointWingman.Action.ESCORT_ME, keys.actionFor(59, false));
        assertNull(keys.actionFor(76), "escort moved off Numpad 5");
        assertNull(keys.actionFor(74), "cancel unbound");
        assertEquals(JointWingman.Action.RALLY_ON_ME, keys.actionFor(80, false));
    }

    @Test
    void aKeyMovedOntoAnotherActionsKeyTakesIt() {
        JointKeyBindings keys = JointKeyBindings.parse("FULL_ASSAULT=82", JointKeyBindings.partnerDefaults(JointPlatform.PC));
        assertEquals(JointWingman.Action.FULL_ASSAULT, keys.actionFor(82));
        assertFalse(keys.asMap().containsValue(JointWingman.Action.ENGAGE_MY_TARGET));
        assertNull(keys.actionFor(72));
        assertEquals(JointKeyBindings.RIGHT_CTRL, keys.modifier(), "the base modifier is kept");
    }

    /** Keys a MacBook keyboard does not have: numpad, Insert, Home, End, Page Up and Down, forward Delete, Right Ctrl. */
    private static final Set<Integer> NOT_ON_A_MACBOOK = Set.of(71, 72, 73, 74, 75, 76, 77, 78, 79, 80, 81, 82, 83,
            55, 181, 156, 210, 199, 201, 207, 209, 211, 157);

    @Test
    void eitherModifierWorksOnEveryComputer() {
        JointKeyBindings pc = JointKeyBindings.partnerDefaults(JointPlatform.PC);
        JointKeyBindings mac = JointKeyBindings.partnerDefaults(JointPlatform.MAC);
        assertEquals(List.of(JointKeyBindings.RIGHT_CTRL, JointKeyBindings.RIGHT_OPTION), pc.modifiers());
        assertEquals(List.of(JointKeyBindings.RIGHT_OPTION, JointKeyBindings.RIGHT_CTRL), mac.modifiers());
        assertEquals(JointKeyBindings.RIGHT_OPTION, mac.modifier(), "a Mac names Right Option and tells an older fork that one");
        assertTrue(pc.modifierHeld(code -> code == JointKeyBindings.RIGHT_OPTION), "a Mac partner over Parsec into a PC");
        assertTrue(mac.modifierHeld(code -> code == JointKeyBindings.RIGHT_CTRL), "a PC keyboard plugged into a Mac");
        assertFalse(pc.modifierHeld(code -> code == 56), "Left Alt is not a modifier");
        assertFalse(pc.modifierHeld(code -> false));
        assertTrue(JointKeyBindings.parse("MODIFIER=0", pc).modifierHeld(code -> false), "no modifier needed");
    }

    @Test
    void theFirstModifierOverrideReplacesTheDefaultsAndFurtherOnesAdd() {
        JointKeyBindings base = JointKeyBindings.partnerDefaults(JointPlatform.PC);
        assertEquals(List.of(184), JointKeyBindings.parse("MODIFIER=184", base).modifiers());
        assertEquals(List.of(184, 220), JointKeyBindings.parse("MODIFIER=184,MODIFIER=220", base).modifiers());
        assertEquals(List.of(), JointKeyBindings.parse("MODIFIER=184 MODIFIER=0", base).modifiers());
        assertEquals(base.modifiers(), JointKeyBindings.parse("ESCORT_ME=59", base).modifiers());
    }

    @Test
    void onAMacTheFighterAlsoHasKeysAMacBookHas() {
        JointKeyBindings mac = JointKeyBindings.fighterDefaults(JointPlatform.MAC);
        assertEquals(JointWingman.Action.ESCORT_ME, mac.actionFor(9, true), "8");
        assertEquals(JointWingman.Action.ENGAGE_MY_TARGET, mac.actionFor(10, true), "9");
        assertEquals(JointWingman.Action.RALLY_ON_ME, mac.actionFor(11, true), "0");
        assertEquals(JointWingman.Action.CANCEL_ALL, mac.actionFor(43, true), "backslash");
        assertEquals(JointWingman.Action.RETREAT_DAMAGED, mac.actionFor(14, true), "delete");
        assertEquals(JointWingman.Action.ESCORT_ME, mac.actionFor(199, true), "Home (fn + Left) still works");
        assertNull(JointKeyBindings.fighterDefaults(JointPlatform.PC).actionFor(9, true), "a PC keeps the navigation block only");
        Set<JointWingman.Action> reachable = new HashSet<>();
        mac.asMap().forEach((code, action) -> {
            if (!NOT_ON_A_MACBOOK.contains(code)) {
                reachable.add(action);
            }
        });
        assertEquals(Set.of(JointWingman.Action.values()), reachable,
                "every fighter order on a key a MacBook has without fn");
    }

    @Test
    void theMacLayoutIsAllOnAMacBookAndSharesNoKeyWithTheFighter() {
        Map<String, Integer> mac = JointKeyBindings.COOP_COMBAT_P2_MAC_KEYS;
        assertEquals(JointKeyBindings.COOP_COMBAT_P2_DEFAULT_KEYS.keySet(), mac.keySet(), "every action has a Mac key");
        assertEquals(mac.size(), new HashSet<>(mac.values()).size(), "no Mac key twice");
        for (int code : mac.values()) {
            assertFalse(NOT_ON_A_MACBOOK.contains(code), "not on a MacBook: " + code);
        }
        JointKeyBindings partner = JointKeyBindings.fromCoopCombat(mac, JointKeyBindings.modifiersFor(JointPlatform.MAC));
        assertEquals(JointWingman.Action.ENGAGE_MY_TARGET, partner.actionFor(39, true), "; is fire on a Mac");
        assertEquals(JointWingman.Action.DEPLOY_NEXT, partner.actionFor(49, true), "N is pilot next ship on a Mac");
        for (JointPlatform platform : JointPlatform.values()) {
            Set<Integer> shared = new HashSet<>(JointKeyBindings.fighterDefaults(platform).asMap().keySet());
            shared.retainAll(new HashSet<>(mac.values()));
            assertTrue(shared.isEmpty(), platform + " fighter keys collide with the Mac layout: " + shared);
            shared = new HashSet<>(JointKeyBindings.fighterDefaults(platform).asMap().keySet());
            shared.retainAll(JointKeyBindings.COOP_COMBAT_P2_DEFAULTS);
            assertTrue(shared.isEmpty(), platform + " fighter keys collide with player 2's PC keys: " + shared);
        }
    }

    @Test
    void anActionGivenAKeyLosesItsOtherKeys() {
        JointKeyBindings keys = JointKeyBindings.parse("ESCORT_ME=59", JointKeyBindings.fighterDefaults(JointPlatform.MAC));
        assertEquals(JointWingman.Action.ESCORT_ME, keys.actionFor(59, true));
        assertNull(keys.actionFor(199), "Home no longer escorts");
        assertNull(keys.actionFor(9), "8 no longer escorts");
        assertEquals(JointWingman.Action.ENGAGE_MY_TARGET, keys.actionFor(10), "other actions keep both keys");
        assertEquals(JointWingman.Action.ENGAGE_MY_TARGET, keys.actionFor(201));
    }

    @Test
    void withoutDropsKeysThePartnerUses() {
        JointKeyBindings fighter = JointKeyBindings.fighterDefaults(JointPlatform.MAC).without(Set.of(9, 199));
        assertNull(fighter.actionFor(9));
        assertNull(fighter.actionFor(199));
        assertEquals(JointWingman.Action.RALLY_ON_ME, fighter.actionFor(11));
        assertEquals(JointKeyBindings.modifiersFor(JointPlatform.MAC), fighter.modifiers());
    }

    @Test
    void noneHasNoKeys() {
        assertTrue(JointKeyBindings.none().asMap().isEmpty());
        assertNull(JointKeyBindings.none().actionFor(82, true));
    }
}
