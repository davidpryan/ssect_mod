package coop.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: who stays in command of a ship recovered after the partner's battle. */
class CoopPartnerRecoveryCaptainTest {

    @Test
    void anAiCoreStaysWithItsShip() {
        // Vanilla never puts an AI core on the fleet's officer books, so "still our officer" was
        // false for every core and the recovery threw it away.
        assertTrue(CoopPartnerRecovery.keepsCaptain(true, false, false));
    }

    @Test
    void anOfficerStillOnTheBooksStays() {
        assertTrue(CoopPartnerRecovery.keepsCaptain(false, true, false));
    }

    @Test
    void aCaptainCommandingAnotherShipOrGoneFromTheFleetDoesNot() {
        assertFalse(CoopPartnerRecovery.keepsCaptain(false, true, true));
        assertFalse(CoopPartnerRecovery.keepsCaptain(true, false, true));
        assertFalse(CoopPartnerRecovery.keepsCaptain(false, false, false));
    }
}
