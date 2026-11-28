package data.scripts.coopcombat;

import data.scripts.coopcombat.util.PartnerShips;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** starsector-coop pairing: the filter and the hand-off window, without the game. */
public class PartnerShipsTest {

    private static final PartnerShips.Tagged<String> STARTS_WITH_P = new PartnerShips.Tagged<String>() {
        @Override
        public boolean isPartner(String ship) {
            return ship.startsWith("p:");
        }
    };

    @Test
    public void offIsTheShippedBehaviour() {
        List<String> ships = Arrays.asList("host:Onslaught", "p:Eagle", "p:Wolf");
        assertEquals(ships, PartnerShips.selectable(ships, STARTS_WITH_P, false));
    }

    @Test
    public void onKeepsOnlyPartnerShips() {
        List<String> ships = Arrays.asList("host:Onslaught", "p:Eagle", "host:Lasher", "p:Wolf");
        assertEquals(Arrays.asList("p:Eagle", "p:Wolf"), PartnerShips.selectable(ships, STARTS_WITH_P, true));
    }

    @Test
    public void onWithNothingTaggedFallsBackToEverything() {
        List<String> ships = Arrays.asList("host:Onslaught", "host:Lasher");
        assertEquals(ships, PartnerShips.selectable(ships, STARTS_WITH_P, true));
        assertEquals(Collections.<String>emptyList(),
                PartnerShips.selectable(Collections.<String>emptyList(), STARTS_WITH_P, true));
    }

    @Test
    public void handOffWindow() {
        assertFalse(PartnerShips.inAutoPilotWindow(0.5f, true, false, false));
        assertTrue(PartnerShips.inAutoPilotWindow(5f, true, false, false));
        assertFalse(PartnerShips.inAutoPilotWindow(5f, false, false, false));
        assertFalse(PartnerShips.inAutoPilotWindow(5f, true, true, false));
        assertFalse(PartnerShips.inAutoPilotWindow(5f, true, false, true));
        assertFalse(PartnerShips.inAutoPilotWindow(25f, true, false, false));
    }

    @Test
    public void keysMatchStarsectorCoop() {
        assertEquals("coop.partnerShip", PartnerShips.PARTNER_SHIP_KEY);
        assertEquals("coop.partnerFlagship", PartnerShips.PARTNER_FLAGSHIP_KEY);
        assertEquals("coop.orderModifierKey", PartnerShips.ORDER_MODIFIER_KEY);
        assertEquals("coop.orderModifierKeys", PartnerShips.ORDER_MODIFIER_KEYS);
        assertEquals("coop.ccKeys.p", PartnerShips.KEYS_PREFIX);
        // starsector-coop keeps a copy of the Mac keys for its collision checks (JointKeyBindings).
        assertEquals(Integer.valueOf(39), data.scripts.coopcombat.util.MacKeys.P2_MAC_KEYS.get("FIRE"));
        assertEquals(Integer.valueOf(49), data.scripts.coopcombat.util.MacKeys.P2_MAC_KEYS.get("SELECT_SHIP"));
        assertEquals(Integer.valueOf(23), data.scripts.coopcombat.util.MacKeys.P2_MAC_KEYS.get("ACCELERATE"));
        assertEquals(Integer.valueOf(50), data.scripts.coopcombat.util.MacKeys.P2_MAC_KEYS.get("DECELERATE"));
        assertEquals(Integer.valueOf(51), data.scripts.coopcombat.util.MacKeys.P2_MAC_KEYS.get("TOGGLE_SHIELD_OR_PHASE_CLOAK"));
        assertEquals(Integer.valueOf(28), data.scripts.coopcombat.util.MacKeys.P2_MAC_KEYS.get("SELECT_GROUP"));
    }

    @Test
    public void eitherPublishedModifierPausesKeys() {
        PartnerShips.KeyState rightOptionDown = new PartnerShips.KeyState() {
            @Override
            public boolean isDown(int keyCode) {
                return keyCode == 184;
            }
        };
        assertTrue(PartnerShips.orderModifierHeld(Arrays.asList(157, 184), 157, rightOptionDown));
        assertFalse("an older starsector-coop writes only Right Ctrl",
                PartnerShips.orderModifierHeld(null, 157, rightOptionDown));
        assertTrue(PartnerShips.orderModifierHeld(null, 184, rightOptionDown));
        assertFalse(PartnerShips.orderModifierHeld(Arrays.asList("184", null), 157, rightOptionDown));
        assertFalse("nothing published: shipped behaviour", PartnerShips.orderModifierHeld(null, null, rightOptionDown));
        assertFalse(PartnerShips.orderModifierHeld(Arrays.asList(157, 184), 157, null));
    }

    @Test
    public void orderModifierPausesKeysOnlyWhilePublishedAndHeld() {
        PartnerShips.KeyState rightCtrlDown = new PartnerShips.KeyState() {
            @Override
            public boolean isDown(int keyCode) {
                return keyCode == 157;
            }
        };
        assertTrue(PartnerShips.orderModifierHeld(157, rightCtrlDown));
        assertFalse(PartnerShips.orderModifierHeld(29, rightCtrlDown));
        assertFalse("nothing published: shipped behaviour", PartnerShips.orderModifierHeld(null, rightCtrlDown));
        assertFalse(PartnerShips.orderModifierHeld("157", rightCtrlDown));
        assertFalse(PartnerShips.orderModifierHeld(0, rightCtrlDown));
    }

    @Test
    public void publishedKeysDropUnsetBindings() {
        Map<String, Integer> raw = new HashMap<>();
        raw.put("FIRE", 82);
        raw.put("VENT_FLUX", 0);
        raw.put("SELECT_SHIP", null);
        Map<String, Integer> out = PartnerShips.publishedKeys(raw);
        assertEquals(1, out.size());
        assertEquals(Integer.valueOf(82), out.get("FIRE"));
        assertTrue(PartnerShips.publishedKeys(null).isEmpty());
    }

    @Test
    public void lastShipRestoreWaitsForTheFlagshipHandOff() {
        // auto-pilot on, not yet done, a starsector-coop battle: the hand-off wins
        assertFalse(PartnerShips.mayRestoreLastShip(true, false, true));
        // hand-off already happened, or the option is off: shipped restore
        assertTrue(PartnerShips.mayRestoreLastShip(true, true, true));
        assertTrue(PartnerShips.mayRestoreLastShip(false, false, true));
        // no partner ships at all: not a starsector-coop battle, shipped restore
        assertTrue(PartnerShips.mayRestoreLastShip(true, false, false));
    }
}
