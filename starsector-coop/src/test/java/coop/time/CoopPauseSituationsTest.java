package coop.time;

import coop.config.CoopOptionsRegistry;
import coop.time.CoopPauseSituations.Screen;
import coop.time.CoopPauseSituations.Situation;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issues #142, #145 and #146: which screens pause the partner, under which switches. */
class CoopPauseSituationsTest {

    // coreTab, colonyTab, interactionDialog, dialogShowing, menuShowing, quickTarget, marketTarget, listenIn
    private static final Screen MAP_TAB = new Screen(true, false, false, true, false, false, false, false);
    private static final Screen COLONY_TAB = new Screen(true, true, false, true, false, false, false, false);
    private static final Screen GAME_MENU = new Screen(false, false, false, false, true, false, false, false);
    private static final Screen POPUP = new Screen(false, false, false, true, false, false, false, false);
    private static final Screen JUMP_POINT = new Screen(false, false, true, true, false, true, false, false);
    private static final Screen DERELICT = new Screen(false, false, true, true, false, false, false, false);
    private static final Screen MARKET = new Screen(false, false, true, true, false, false, true, false);
    private static final Screen MARKET_TRADE_TAB = new Screen(true, false, true, true, false, false, true, false);
    private static final Screen LISTEN_COPY = new Screen(false, false, true, true, false, false, false, true);

    private static Map<String, String> defaults() {
        Map<String, String> values = new HashMap<>();
        for (String key : CoopPauseSituations.KEYS) {
            values.put(key, CoopOptionsRegistry.require(key).defaultValue());
        }
        return values;
    }

    @Test
    void everyScreenSortsIntoOneSituation() {
        assertEquals(Situation.NONE, CoopPauseSituations.classify(Screen.NOTHING));
        assertEquals(Situation.NONE, CoopPauseSituations.classify(null));
        assertEquals(Situation.PERSONAL_SCREEN, CoopPauseSituations.classify(MAP_TAB),
                "a core tab also reports isShowingDialog, and it is still a personal screen");
        assertEquals(Situation.PERSONAL_SCREEN, CoopPauseSituations.classify(GAME_MENU));
        assertEquals(Situation.COLONY_SCREEN, CoopPauseSituations.classify(COLONY_TAB));
        assertEquals(Situation.QUICK_ACTION, CoopPauseSituations.classify(POPUP));
        assertEquals(Situation.QUICK_ACTION, CoopPauseSituations.classify(JUMP_POINT));
        assertEquals(Situation.ENTITY_DIALOG, CoopPauseSituations.classify(DERELICT));
        assertEquals(Situation.MARKET_DIALOG, CoopPauseSituations.classify(MARKET));
        assertEquals(Situation.MARKET_DIALOG, CoopPauseSituations.classify(MARKET_TRADE_TAB),
                "a market's trade screen is the dialog's, not a personal screen");
        assertEquals(Situation.LISTEN_IN, CoopPauseSituations.classify(LISTEN_COPY));
    }

    @Test
    void theDefaultsAreTheOwnersRuling() {
        Map<String, String> values = defaults();
        assertFalse(CoopPauseSituations.pausesPartner(Situation.PERSONAL_SCREEN, values::get), "#142");
        assertFalse(CoopPauseSituations.pausesPartner(Situation.QUICK_ACTION, values::get), "#142");
        assertTrue(CoopPauseSituations.pausesPartner(Situation.ENTITY_DIALOG, values::get), "unchanged until william rules");
        assertTrue(CoopPauseSituations.pausesPartner(Situation.COLONY_SCREEN, values::get), "unchanged until william rules");
        assertTrue(CoopPauseSituations.pausesPartner(Situation.LISTEN_IN, values::get), "unchanged until william rules");
        assertTrue(CoopPauseSituations.pausesPartner(Situation.MARKET_DIALOG, values::get));
        assertFalse(CoopPauseSituations.pausesPartner(Situation.NONE, values::get));
    }

    @Test
    void aMissingValueReadsAsTheRegistryDefault() {
        assertFalse(CoopPauseSituations.pausesPartner(Situation.PERSONAL_SCREEN, key -> null));
        assertTrue(CoopPauseSituations.pausesPartner(Situation.ENTITY_DIALOG, key -> null));
        assertTrue(CoopPauseSituations.pausesPartner(Situation.ENTITY_DIALOG, null));
        assertTrue(CoopPauseSituations.pausesPartner(Situation.ENTITY_DIALOG, key -> {
            throw new IllegalStateException("no policy");
        }));
    }

    @Test
    void eachSwitchGovernsOnlyItsOwnSituation() {
        for (Situation situation : Situation.values()) {
            String key = CoopPauseSituations.keyFor(situation);
            if (key == null) {
                continue;
            }
            Map<String, String> on = defaults();
            on.put(key, "true");
            Map<String, String> off = defaults();
            off.put(key, "false");
            assertTrue(CoopPauseSituations.pausesPartner(situation, on::get), situation + " on");
            assertFalse(CoopPauseSituations.pausesPartner(situation, off::get), situation + " off");
            for (Situation other : Situation.values()) {
                if (other != situation) {
                    assertEquals(CoopPauseSituations.pausesPartner(other, on::get),
                            CoopPauseSituations.pausesPartner(other, off::get),
                            key + " must not move " + other);
                }
            }
        }
    }

    @Test
    void theMasterSwitchOffStopsEveryScreenButAMarket() {
        Map<String, String> values = defaults();
        for (String key : CoopPauseSituations.KEYS) {
            values.put(key, "true");
        }
        values.put(CoopOptionsRegistry.PAUSE_PARTNER_MENUS, "false");
        for (Situation situation : Situation.values()) {
            assertEquals(situation == Situation.MARKET_DIALOG,
                    CoopPauseSituations.pausesPartner(situation, values::get), situation.toString());
        }
    }

    @Test
    void theTwoSituationsWithoutASwitch() {
        assertNull(CoopPauseSituations.keyFor(Situation.NONE));
        assertNull(CoopPauseSituations.keyFor(Situation.MARKET_DIALOG));
        assertNull(CoopPauseSituations.keyFor(null));
    }

    @Test
    void aSwitchWaitsOnlyForTheScreenItGoverns() {
        assertEquals(CoopPauseSituations.KEYS, CoopPauseSituations.keysAtBoundary(Situation.NONE));
        assertEquals(CoopPauseSituations.KEYS, CoopPauseSituations.keysAtBoundary(Situation.MARKET_DIALOG),
                "no switch decides a market dialog, so none waits for one");
        List<String> underMap = CoopPauseSituations.keysAtBoundary(Situation.PERSONAL_SCREEN);
        assertFalse(underMap.contains(CoopOptionsRegistry.PAUSE_PERSONAL_SCREENS));
        assertFalse(underMap.contains(CoopOptionsRegistry.PAUSE_PARTNER_MENUS),
                "the master decides the open screen too");
        assertTrue(underMap.contains(CoopOptionsRegistry.PAUSE_ENTITY_DIALOGS));
        assertEquals(CoopPauseSituations.KEYS.size() - 2, underMap.size());
    }

    @Test
    void everyPauseKeyIsARegisteredHostPolicyThatAppliesAtTheScreenBoundary() {
        assertEquals(6, CoopPauseSituations.KEYS.size());
        for (String key : CoopPauseSituations.KEYS) {
            CoopOptionsRegistry.Option option = CoopOptionsRegistry.require(key);
            assertEquals(CoopOptionsRegistry.Tier.POLICY, option.tier(), key + " is the host's rule");
            assertEquals(CoopOptionsRegistry.Type.BOOL, option.type(), key);
            assertEquals(CoopOptionsRegistry.ApplyBoundary.NEXT_SCREEN_TOGGLE, option.boundary(), key);
            assertFalse(option.dOnly(), key + " belongs in the settings file and on the page");
            assertTrue(CoopOptionsRegistry.fileBackedOptions().contains(option), key + " gets a config key");
        }
        assertFalse(CoopOptionsRegistry.isRegistered("coop.pauseOnGuestScreens"),
                "replaced by coop.pause.personalScreens, which covers both players");
    }

    @Test
    void everySituationHasWords() {
        for (Situation situation : Situation.values()) {
            assertFalse(CoopPauseSituations.describe(situation).isEmpty(), situation.toString());
        }
        assertEquals("nothing", CoopPauseSituations.describe(null));
    }
}
