package coop.combat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopStalledAdvanceTest {

    @Test
    void neverStandsInBeforeTheFirstAdvance() {
        CoopStalledAdvance stall = new CoopStalledAdvance();
        assertFalse(stall.renderShouldStandIn(1_000_000L));
        assertEquals(0L, stall.sinceAdvanceMillis(1_000_000L));
    }

    @Test
    void standsInOnlyAfterAdvanceGoesQuiet() {
        CoopStalledAdvance stall = new CoopStalledAdvance();
        stall.onAdvance(10_000L);
        assertFalse(stall.renderShouldStandIn(10_000L + CoopStalledAdvance.STALL_MILLIS - 1));
        assertTrue(stall.renderShouldStandIn(10_000L + CoopStalledAdvance.STALL_MILLIS));
        assertEquals(400L, stall.sinceAdvanceMillis(10_400L));
        stall.onAdvance(10_500L);
        assertFalse(stall.renderShouldStandIn(10_600L));
    }

    @Test
    void reportsTheFindingOnce() {
        CoopStalledAdvance stall = new CoopStalledAdvance();
        assertTrue(stall.firstStandIn());
        assertFalse(stall.firstStandIn());
    }

    @Test
    void clockGoingBackwardsNeverGivesNegativeGaps() {
        CoopStalledAdvance stall = new CoopStalledAdvance();
        stall.onAdvance(5_000L);
        assertEquals(0L, stall.sinceAdvanceMillis(4_000L));
        assertFalse(stall.renderShouldStandIn(4_000L));
    }
}
