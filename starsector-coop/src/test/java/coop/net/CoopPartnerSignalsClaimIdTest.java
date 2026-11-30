package coop.net;

import coop.ui.CoopPartnerStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The partner status reads the pump's colony-management claim id; the two strings must stay one. */
class CoopPartnerSignalsClaimIdTest {

    @Test
    void thePartnerStatusKnowsThePumpsColonyManagementClaim() {
        assertEquals(CoopNetPump.COLONY_MANAGEMENT_ENTITY_ID, CoopPartnerStatus.COLONY_MANAGEMENT_CLAIM);
        assertEquals(CoopPartnerStatus.Activity.MANAGING_COLONIES,
                CoopPartnerStatus.dialogActivity(CoopNetPump.COLONY_MANAGEMENT_ENTITY_ID));
    }
}
