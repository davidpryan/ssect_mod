package coop.debug;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopRecordPacingTest {

    @Test
    void twoHeavyJobsNeverRunCloserThanTheSpacing() {
        CoopRecordPacing pacing = CoopRecordPacing.forTesting();
        assertTrue(pacing.claim(CoopRecordPacing.Job.SHOT, 100_000L));
        assertFalse(pacing.claim(CoopRecordPacing.Job.MARKETS, 100_000L), "the same frame");
        assertFalse(pacing.claim(CoopRecordPacing.Job.TIMELINE, 100_000L + CoopRecordPacing.SPACING_MILLIS - 1L));
        assertTrue(pacing.claim(CoopRecordPacing.Job.TIMELINE, 100_000L + CoopRecordPacing.SPACING_MILLIS));
        assertEquals(2, pacing.deferrals(), "a held-back job is counted, and asks again");
    }

    @Test
    void aJobDueTogetherWithAnotherRunsAFewFramesLaterNotNever() {
        CoopRecordPacing pacing = CoopRecordPacing.forTesting();
        long now = 50_000L;
        assertTrue(pacing.claim(CoopRecordPacing.Job.SHOT, now));
        int frames = 0;
        while (!pacing.claim(CoopRecordPacing.Job.MARKETS, now)) {
            now += 16L;
            frames++;
        }
        assertTrue(frames > 0 && frames <= CoopRecordPacing.SPACING_MILLIS / 16L + 1, "waited " + frames);
    }

    @Test
    void aSessionGoingLiveHoldsHeavyWorkForTheQuietWindow() {
        CoopRecordPacing pacing = CoopRecordPacing.forTesting();
        pacing.noteSession(false, 10_000L);
        assertFalse(pacing.quiet(10_000L));
        pacing.noteSession(true, 20_000L);
        assertTrue(pacing.quiet(20_000L));
        assertFalse(pacing.claim(CoopRecordPacing.Job.SHOT, 20_000L + CoopRecordPacing.QUIET_AFTER_JOIN_MILLIS - 1L));
        // Staying live every frame does not push the window on.
        pacing.noteSession(true, 30_000L);
        assertTrue(pacing.claim(CoopRecordPacing.Job.SHOT, 20_000L + CoopRecordPacing.QUIET_AFTER_JOIN_MILLIS));
    }

    @Test
    void aResumeAfterADropStartsANewQuietWindow() {
        CoopRecordPacing pacing = CoopRecordPacing.forTesting();
        pacing.noteSession(true, 0L);
        pacing.noteSession(false, 100_000L);
        assertFalse(pacing.quiet(100_000L));
        pacing.noteSession(true, 200_000L);
        assertTrue(pacing.quiet(200_000L + CoopRecordPacing.QUIET_AFTER_JOIN_MILLIS - 1L));
        assertFalse(pacing.quiet(200_000L + CoopRecordPacing.QUIET_AFTER_JOIN_MILLIS));
    }

    @Test
    void firstRunsAfterLoadAreStaggeredAndNoneIsOnTheFirstFrame() {
        long[] delays = EnumSet.allOf(CoopRecordPacing.Job.class).stream()
                .mapToLong(CoopRecordPacing::firstDelayMillis).sorted().toArray();
        assertTrue(delays[0] > 0L, "nothing heavy on the load's own frame");
        for (int i = 1; i < delays.length; i++) {
            assertTrue(delays[i] - delays[i - 1] >= CoopRecordPacing.SPACING_MILLIS, "staggered: "
                    + java.util.Arrays.toString(delays));
        }
    }

    @Test
    void theOldOnceAMinuteTimersNoLongerShareAFrame() {
        // Before #139 the shot and the market dump were both due at load + 0 s, 60 s, 120 s, ... and
        // the 15 s timeline write at 15 s, 30 s, 45 s, 60 s. Run three minutes of frames with every job
        // due on that old schedule and check that no two claims are ever within the spacing.
        CoopRecordPacing pacing = CoopRecordPacing.forTesting();
        long last = Long.MIN_VALUE / 2;
        boolean shotOwed = false;
        boolean marketsOwed = false;
        boolean timelineOwed = false;
        int ran = 0;
        for (long now = 0L; now < 180_000L; now += 16L) {
            if (now % 60_000L < 16L) {
                shotOwed = true;
                marketsOwed = true;
            }
            if (now % 15_000L < 16L) {
                timelineOwed = true;
            }
            for (CoopRecordPacing.Job job : CoopRecordPacing.Job.values()) {
                boolean owed = job == CoopRecordPacing.Job.SHOT ? shotOwed
                        : job == CoopRecordPacing.Job.MARKETS ? marketsOwed : timelineOwed;
                if (owed && pacing.claim(job, now)) {
                    assertTrue(now - last >= CoopRecordPacing.SPACING_MILLIS);
                    last = now;
                    ran++;
                    if (job == CoopRecordPacing.Job.SHOT) {
                        shotOwed = false;
                    } else if (job == CoopRecordPacing.Job.MARKETS) {
                        marketsOwed = false;
                    } else {
                        timelineOwed = false;
                    }
                }
            }
        }
        assertEquals(3 + 3 + 12, ran, "every due job still ran");
    }

    @Test
    void theHitchLineNamesTheLastJob() {
        CoopRecordPacing pacing = CoopRecordPacing.forTesting();
        assertEquals("none", pacing.lastJobAgo(5L));
        pacing.claim(CoopRecordPacing.Job.MARKETS, 1_000L);
        assertEquals("markets 250 ms ago", pacing.lastJobAgo(1_250L));
    }
}
