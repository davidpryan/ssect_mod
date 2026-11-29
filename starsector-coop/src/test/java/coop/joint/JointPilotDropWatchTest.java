package coop.joint;

import org.junit.jupiter.api.Test;

import static coop.joint.JointPilotDropWatch.Change.BACK;
import static coop.joint.JointPilotDropWatch.Change.LOST;
import static coop.joint.JointPilotDropWatch.Change.LOST_WHILE_FLYING;
import static coop.joint.JointPilotDropWatch.Change.NONE;
import static coop.joint.JointPilotDropWatch.DROP_AFTER_MILLIS;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Another co-op mod's players lost a partner mid-battle with no word on the screen: the ship they
 * flew just stopped. Here a partner flying a ship whose traffic stops pauses the battle once and
 * says so, and stepping away on purpose (pings still arriving) never reads as a drop.
 */
class JointPilotDropWatchTest {

    private static final long FRAME = 16L;

    /** Frames from {@code from} to {@code to}, the partner's last message at {@code lastHeard}. */
    private static JointPilotDropWatch.Change run(JointPilotDropWatch watch, long from, long to, long lastHeard,
                                                  boolean flying, boolean watching) {
        JointPilotDropWatch.Change seen = NONE;
        for (long t = from; t <= to; t += FRAME) {
            JointPilotDropWatch.Change change = watch.onFrame(t, flying, watching, t - lastHeard);
            if (change != NONE) {
                assertEquals(NONE, seen, "one change per stretch, at " + t);
                seen = change;
            }
        }
        return seen;
    }

    @Test
    void aPartnerFlyingAShipWhoseTrafficStopsIsReportedOnceAfterSixSeconds() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        // Flying, input every frame, until t=10 s; then nothing at all arrives.
        for (long t = 0; t <= 10_000L; t += FRAME) {
            assertEquals(NONE, watch.onFrame(t, true, true, 0L));
        }
        long cut = 10_000L;
        // The ship's input goes stale 600 ms later; the watch speaks once silence reaches 6 s.
        assertEquals(NONE, run(watch, cut + FRAME, cut + JointRemotePilot.STALE_MILLIS, cut, true, true));
        long reported = -1L;
        for (long t = cut + JointRemotePilot.STALE_MILLIS + FRAME; t <= cut + 20_000L; t += FRAME) {
            JointPilotDropWatch.Change change = watch.onFrame(t, false, false, t - cut);
            if (change != NONE) {
                assertEquals(LOST_WHILE_FLYING, change);
                assertEquals(-1L, reported, "reported once");
                reported = t;
            }
        }
        assertTrue(reported - cut >= DROP_AFTER_MILLIS && reported - cut < DROP_AFTER_MILLIS + FRAME,
                "reported as silence reaches " + DROP_AFTER_MILLIS + " ms, was " + (reported - cut));
        assertTrue(watch.lost());
        assertEquals(1, watch.drops());
    }

    @Test
    void theirTrafficComingBackIsReportedAndASecondDropIsCountedAgain() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        watch.onFrame(0L, true, false, 0L);
        assertEquals(LOST_WHILE_FLYING, run(watch, FRAME, 7_000L, 0L, false, false));
        assertEquals(BACK, watch.onFrame(7_000L + FRAME, false, false, 0L));
        assertFalse(watch.lost());
        for (long t = 7_000L + 2 * FRAME; t <= 9_000L; t += FRAME) {
            assertEquals(NONE, watch.onFrame(t, true, false, 0L), "flying again");
        }
        assertEquals(LOST_WHILE_FLYING, run(watch, 9_000L + FRAME, 16_000L, 9_000L, false, false));
        assertEquals(2, watch.drops());
    }

    @Test
    void aPartnerWhoStoppedFlyingLongBeforeIsLostButNotPaused() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        // Flew for a second, then let go (window lost focus): pings still came every 3 s.
        for (long t = 0; t <= 1_000L; t += FRAME) {
            assertEquals(NONE, watch.onFrame(t, true, false, 0L));
        }
        for (long t = 1_000L + FRAME; t <= 60_000L; t += FRAME) {
            long lastPing = (t / 3_000L) * 3_000L;
            assertEquals(NONE, watch.onFrame(t, false, false, t - lastPing), "pings keep a quiet partner present");
        }
        // Then the link drops at 60 s: they were not flying any more, so no pause.
        assertEquals(LOST, run(watch, 60_000L + FRAME, 70_000L, 60_000L, false, false));
    }

    @Test
    void aPartnerWhoOnlyWatchedIsLostButNotPaused() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        assertEquals(LOST, run(watch, 0L, 8_000L, 0L, false, true));
    }

    @Test
    void aPartnerWhoNeverTookPartInThisBattleIsNeverAnnounced() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        assertEquals(NONE, run(watch, 0L, 20_000L, 0L, false, false));
        assertTrue(watch.lost(), "still tracked, so it is not announced later either");
        assertEquals(NONE, watch.onFrame(20_000L + FRAME, false, false, 0L), "no 'back' for a drop never announced");
    }

    @Test
    void anUnmeasurableSilenceIsNeverADrop() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        for (long t = 0; t <= 30_000L; t += FRAME) {
            assertEquals(NONE, watch.onFrame(t, t < 1_000L, true, -1L));
        }
        assertFalse(watch.lost());
    }

    @Test
    void theFrameAfterOurOwnStallIsSkipped() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        watch.onFrame(0L, true, true, 0L);
        // Our machine stood still for 8 s (a save, an OS stall); the drain has not read yet.
        assertEquals(NONE, watch.onFrame(8_000L, false, false, 8_000L), "the stall is ours, not the link's");
        // The next frame sees what the drain read: the partner was there all along.
        assertEquals(NONE, watch.onFrame(8_000L + FRAME, false, false, 100L));
        assertFalse(watch.lost());
    }

    @Test
    void aSilenceNearTheLargestLongStillReadsAsFlying() {
        JointPilotDropWatch watch = new JointPilotDropWatch();
        watch.onFrame(0L, true, true, 0L);
        assertEquals(LOST_WHILE_FLYING, watch.onFrame(FRAME, false, true, Long.MAX_VALUE));
    }
}
