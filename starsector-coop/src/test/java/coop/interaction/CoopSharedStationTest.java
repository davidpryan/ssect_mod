package coop.interaction;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: the naming rules behind two players at one station. */
class CoopSharedStationTest {

    @Test
    void aShopIdNamesItsStationAndNothingElseIsAShop() {
        String shop = CoopSharedStation.shopIdFor("jangala");

        assertTrue(CoopSharedStation.isShopId(shop));
        assertEquals("jangala", CoopSharedStation.stationOfShop(shop));
        assertFalse(CoopSharedStation.isShopId("jangala"));
        assertFalse(CoopSharedStation.isShopId(CoopSharedStation.SHOP_PREFIX), "no station key");
        assertFalse(CoopSharedStation.isShopId(null));
        assertNull(CoopSharedStation.stationOfShop("coop:colony-management"));
    }

    @Test
    void aClaimPutsItsHolderAtAStationOnlyWhenSharedOrAtTheShop() {
        assertEquals("jangala", CoopSharedStation.stationOf(new CoopInteractionClaim("jangala", "p", "J", 1L, true)));
        assertEquals("jangala", CoopSharedStation.stationOf(
                new CoopInteractionClaim(CoopSharedStation.shopIdFor("jangala"), "p", "J", 1L)));
        assertNull(CoopSharedStation.stationOf(new CoopInteractionClaim("jangala", "p", "J", 1L)),
                "an exclusive dock (the rule off) is no shared station");
        assertNull(CoopSharedStation.stationOf(null));
    }

    @Test
    void theShopIsTheTradeShipAndRefitScreensOnly() {
        assertTrue(CoopSharedStation.isShopTab("CARGO"));
        assertTrue(CoopSharedStation.isShopTab("FLEET"));
        assertTrue(CoopSharedStation.isShopTab("REFIT"));
        for (String other : new String[]{"CHARACTER", "INTEL", "MAP", "OUTPOSTS", "CODEX", null}) {
            assertFalse(CoopSharedStation.isShopTab(other), String.valueOf(other));
        }
        // The names are the real enum's: a renamed constant would silently stop the lock.
        assertEquals("CARGO", com.fs.starfarer.api.campaign.CoreUITabId.CARGO.name());
        assertEquals("FLEET", com.fs.starfarer.api.campaign.CoreUITabId.FLEET.name());
        assertEquals("REFIT", com.fs.starfarer.api.campaign.CoreUITabId.REFIT.name());
    }
}
