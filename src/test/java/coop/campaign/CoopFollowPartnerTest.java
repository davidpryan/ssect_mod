package coop.campaign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The follow distance setting. The steering is {@link CoopFollowSteeringTest}. */
class CoopFollowPartnerTest {

    @Test
    void theSettingReadsAsANumberOfUnits() {
        assertEquals(600f, CoopFollowPartner.parseDistance(" 600 "), 1e-3f);
        assertEquals(CoopFollowPartner.MIN_DISTANCE,
                CoopFollowPartner.parseDistance(String.valueOf(CoopFollowPartner.MIN_DISTANCE)), 1e-3f);
    }

    @Test
    void tooLargeIsCappedAndUnusableFallsBackToTheDefault() {
        assertEquals(2000f, CoopFollowPartner.parseDistance("99999"), 1e-3f);
        assertEquals(CoopFollowPartner.CLOSE_ENOUGH, CoopFollowPartner.parseDistance("50"), 1e-3f);
        assertEquals(CoopFollowPartner.CLOSE_ENOUGH, CoopFollowPartner.parseDistance("near"), 1e-3f);
        assertEquals(CoopFollowPartner.CLOSE_ENOUGH, CoopFollowPartner.parseDistance(""), 1e-3f);
        assertEquals(CoopFollowPartner.CLOSE_ENOUGH, CoopFollowPartner.parseDistance(null), 1e-3f);
        assertEquals(CoopFollowPartner.CLOSE_ENOUGH, CoopFollowPartner.parseDistance("NaN"), 1e-3f);
    }
}
