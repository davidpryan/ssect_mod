package coop.debug;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CoopFrameGapWatchTest {

    @Test
    void smoothFramesSayNothing() {
        CoopFrameGapWatch watch = new CoopFrameGapWatch();
        for (long t = 1_000L; t < 10_000L; t += 16L) {
            assertNull(watch.noteFrame(t));
        }
    }

    @Test
    void aLongFrameIsReportedWithItsGap() {
        CoopFrameGapWatch watch = new CoopFrameGapWatch();
        watch.noteFrame(10_000L);
        CoopFrameGapWatch.Hitch hitch = watch.noteFrame(10_000L + 120L);
        assertNotNull(hitch);
        assertEquals(120L, hitch.gapMillis());
        assertEquals(0, hitch.sinceLastLine());
    }

    @Test
    void aPauseOrALoadIsNotAHitch() {
        CoopFrameGapWatch watch = new CoopFrameGapWatch();
        watch.noteFrame(10_000L);
        assertNull(watch.noteFrame(10_000L + CoopFrameGapWatch.IDLE_MILLIS + 1L));
        assertNull(watch.noteFrame(10_000L + CoopFrameGapWatch.IDLE_MILLIS + 1L + CoopFrameGapWatch.HITCH_MILLIS - 1L));
    }

    @Test
    void aBadPatchIsOneLineWithTheRestCounted() {
        CoopFrameGapWatch watch = new CoopFrameGapWatch();
        long t = 10_000L;
        watch.noteFrame(t);
        assertNotNull(watch.noteFrame(t += 100L));
        assertNull(watch.noteFrame(t += 200L));
        assertNull(watch.noteFrame(t += 90L));
        long lineAgain = 10_100L + CoopFrameGapWatch.LINE_EVERY_MILLIS;
        while (t < lineAgain) {
            assertNull(watch.noteFrame(t += 16L));
        }
        CoopFrameGapWatch.Hitch next = watch.noteFrame(t + 70L);
        assertNotNull(next);
        assertEquals(2, next.sinceLastLine());
        assertEquals(200L, next.worstSinceLastLine());
    }
}
