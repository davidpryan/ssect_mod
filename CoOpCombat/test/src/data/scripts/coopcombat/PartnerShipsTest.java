package data.scripts.coopcombat;

import data.scripts.coopcombat.util.PartnerShips;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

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
    }
}
