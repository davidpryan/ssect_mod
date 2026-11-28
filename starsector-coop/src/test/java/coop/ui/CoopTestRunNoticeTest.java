package coop.ui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The test runner's on-screen line: cleaning, expiry and the once-per-line version. */
class CoopTestRunNoticeTest {

    @AfterEach
    void clear() {
        CoopTestRunNotice.clear();
    }

    @Test
    void aLineStaysUntilItsTimeRunsOut() {
        CoopTestRunNotice.show("Coop test run, step 3 of 10: connect", false, 5_000L, 1_000L);
        assertEquals("Coop test run, step 3 of 10: connect", CoopTestRunNotice.current(5_999L));
        assertEquals("", CoopTestRunNotice.current(6_000L));
        assertFalse(CoopTestRunNotice.yourTurn());
    }

    @Test
    void noTimeMeansTheDefaultAndALongAskIsCapped() {
        CoopTestRunNotice.show("waiting", true, 0L, 0L);
        assertEquals("waiting", CoopTestRunNotice.current(CoopTestRunNotice.DEFAULT_TTL_MILLIS - 1));
        assertEquals("", CoopTestRunNotice.current(CoopTestRunNotice.DEFAULT_TTL_MILLIS));
        assertTrue(CoopTestRunNotice.yourTurn());
        CoopTestRunNotice.show("waiting", true, 10 * CoopTestRunNotice.MAX_TTL_MILLIS, 0L);
        assertEquals("", CoopTestRunNotice.current(CoopTestRunNotice.MAX_TTL_MILLIS));
    }

    @Test
    void blankClearsTheSlotAndEveryShowBumpsTheVersion() {
        long before = CoopTestRunNotice.version();
        CoopTestRunNotice.show("one", true, 1_000L, 0L);
        CoopTestRunNotice.show("   ", true, 1_000L, 0L);
        assertEquals(before + 2, CoopTestRunNotice.version());
        assertEquals("", CoopTestRunNotice.current(1L));
        assertFalse(CoopTestRunNotice.yourTurn());
    }

    @Test
    void cleaningKeepsPrintableAsciiCollapsesSpaceAndCuts() {
        assertEquals("a b ? c", CoopTestRunNotice.clean("  a \t\n b é c  "));
        assertEquals("bell?", CoopTestRunNotice.clean("bell\u0007"));
        String longLine = "x".repeat(CoopTestRunNotice.MAX_CHARS + 40);
        assertEquals(CoopTestRunNotice.MAX_CHARS, CoopTestRunNotice.clean(longLine).length());
        assertEquals("", CoopTestRunNotice.clean(null));
    }
}
