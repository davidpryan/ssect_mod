package coop.time;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopHostStallHoldTest {

    @Test
    void nothingHoldsBeforeANotice() {
        CoopHostStallHold hold = new CoopHostStallHold();
        assertFalse(hold.holding(0L));
        assertFalse(hold.onHostTimeSnapshot(5_000L));
        assertEquals("", hold.reason());
    }

    @Test
    void aNoticeHoldsUntilASnapshotSentAfterIt() {
        CoopHostStallHold hold = new CoopHostStallHold();
        hold.onHostStallNotice("local save", 10_000L, 500L);
        assertTrue(hold.holding(600L));
        assertEquals("local save", hold.reason());

        assertFalse(hold.onHostTimeSnapshot(9_900L), "a snapshot taken before the notice is stale");
        assertFalse(hold.onHostTimeSnapshot(10_000L), "the notice's own frame is still before the stall");
        assertTrue(hold.holding(700L));

        assertTrue(hold.onHostTimeSnapshot(18_000L));
        assertFalse(hold.holding(800L));
    }

    @Test
    void repeatedNoticesKeepTheHoldAndTheNewestStampWins() {
        CoopHostStallHold hold = new CoopHostStallHold();
        hold.onHostStallNotice("simulator battle", 10_000L, 0L);
        hold.onHostStallNotice("simulator battle", 15_000L, 5_000L);
        assertFalse(hold.onHostTimeSnapshot(12_000L));
        assertTrue(hold.holding(6_000L));
        assertTrue(hold.onHostTimeSnapshot(15_001L));
    }

    @Test
    void theHoldGivesUpAfterTheLimitWithNothingArriving() {
        CoopHostStallHold hold = new CoopHostStallHold();
        hold.onHostStallNotice("local save", 10_000L, 1_000L);
        assertTrue(hold.holding(1_000L + CoopHostStallHold.GIVE_UP_MILLIS - 1L));
        assertFalse(hold.holding(1_000L + CoopHostStallHold.GIVE_UP_MILLIS));
        assertFalse(hold.holding(1_000L), "once let go it stays let go");
    }

    @Test
    void resetForgetsTheHold() {
        CoopHostStallHold hold = new CoopHostStallHold();
        hold.onHostStallNotice("local save", 10_000L, 1_000L);
        hold.reset();
        assertFalse(hold.holding(1_000L));
        assertEquals("", hold.reason());
        // A new connection's host may count from a smaller wall clock; the old stamp must not linger.
        hold.onHostStallNotice("local save", 100L, 2_000L);
        assertTrue(hold.onHostTimeSnapshot(200L));
    }
}
