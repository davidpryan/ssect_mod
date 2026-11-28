package coop.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: the Cooperative Combat contract and the flagship deploy window. */
class CoopPartnerPilotTest {

    @Test
    void deployCheckWaitsForTheAlliedAdmiral() {
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(1f, false, true));
        assertTrue(CoopPartnerPilot.shouldCheckDeploy(4f, false, true));
    }

    @Test
    void deployCheckRunsOnceAndNotLate() {
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(6f, true, true));
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(30f, false, true));
    }

    @Test
    void noFlagshipMeansNoCheck() {
        assertFalse(CoopPartnerPilot.shouldCheckDeploy(6f, false, false));
    }

    @Test
    void keysMatchTheCooperativeCombatFork() {
        // The fork reads these literals; changing one here breaks the pairing silently.
        assertEquals("coop.partnerShip", CoopPartnerPilot.PARTNER_SHIP_KEY);
        assertEquals("coop.partnerFlagship", CoopPartnerPilot.PARTNER_FLAGSHIP_KEY);
        assertEquals("CoOpCombat", CoopPartnerPilot.COOP_COMBAT_MOD_ID);
        assertEquals("coop.orderModifierKey", CoopPartnerPilot.ORDER_MODIFIER_KEY);
        assertEquals("coop.ccKeys.p", CoopPartnerPilot.COOP_COMBAT_KEYS_PREFIX);
    }

    @Test
    void ownerHintNamesThePilot() {
        assertTrue(CoopPartnerPilot.ownerHint("Ayo").contains("Ayo's screen"));
        assertTrue(CoopPartnerPilot.ownerHint(" ").contains("your partner's screen"));
    }
}
