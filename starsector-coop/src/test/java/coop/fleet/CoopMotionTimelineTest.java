package coop.fleet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopMotionTimelineTest {

    private static final double DELAY = CoopMotionTimeline.DELAY_SECONDS;
    private static final double DEAD_ZONE = CoopMotionTimeline.DEAD_ZONE_SECONDS;

    private final CoopMotionTimeline timeline = new CoopMotionTimeline();

    /**
     * How far the target sits ahead of where the next frame of {@code dt} carries the cursor at the
     * stream's pace: the drift the timeline itself steers on (#87). Read after a sample is noted.
     */
    private double offset(double dt) {
        return timeline.target() - (timeline.cursor() + dt * timeline.streamRate());
    }

    @Test
    void cursorIsNanUntilTheFirstSample() {
        assertTrue(Double.isNaN(timeline.advance(0.016)));
        assertTrue(Double.isNaN(timeline.cursor()));
    }

    @Test
    void bootstrapsOneDelayBehindTheFirstSample() {
        timeline.noteSample(10.0);
        assertEquals(10.0 - DELAY, timeline.advance(0.016), 1e-9);
    }

    @Test
    void insideTheDeadZoneTheTimescaleIsExactlyOne() {
        timeline.noteSample(10.0);
        double cursor = timeline.advance(0.016);
        // Samples keep arriving at exactly the cursor's own rate: drift stays 0, dt passes through.
        for (int i = 1; i <= 10; i++) {
            timeline.noteSample(10.0 + i * 0.1);
            double before = timeline.cursor();
            timeline.advance(0.1);
            assertEquals(0.1, timeline.cursor() - before, 1e-9,
                    "no ping-pong: zero drift must not scale time");
        }
        assertEquals(cursor + 1.0, timeline.cursor(), 1e-9);
    }

    @Test
    void sustainedPositiveDriftCatchesUpFasterThanTwoPercentWithoutJumping() {
        timeline.noteSample(10.0);
        timeline.advance(0.016);
        // The target leaps 0.5 s ahead (burst of buffered samples) — below the re-seat limit.
        timeline.noteSample(10.5);
        // Warm the drift EMA past the dead zone, then confirm the catch-up rate.
        for (int i = 0; i < 30; i++) {
            timeline.noteSample(10.5 + (i + 1) * 0.1);
            timeline.advance(0.1);
        }
        double before = timeline.cursor();
        timeline.noteSample(14.0);
        timeline.advance(0.1);
        double moved = timeline.cursor() - before;
        // Still well past the dead zone, so the proportional path runs faster than the edge's 2%.
        assertTrue(moved > 0.1 * CoopMotionTimeline.CATCHUP_TIMESCALE + 1e-6
                        && moved <= 0.1 * CoopMotionTimeline.MAX_CATCHUP_TIMESCALE + 1e-9,
                "catch-up runs between 2% and 10% fast, never jumps: " + moved);
    }

    @Test
    void sustainedDriftShrinksOverTime() {
        timeline.noteSample(10.0);
        timeline.advance(0.016);
        timeline.noteSample(10.4);
        double initialDrift = (10.4 - DELAY) - timeline.cursor();
        double latest = 10.4;
        for (int i = 0; i < 200; i++) {
            latest += 0.1;
            timeline.noteSample(latest);
            timeline.advance(0.1);
        }
        double finalDrift = (latest - DELAY) - timeline.cursor();
        assertTrue(finalDrift < initialDrift - 0.15,
                "the catch-up must have absorbed most of the burst: " + finalDrift);
        assertTrue(finalDrift > -DEAD_ZONE, "and never overshot into the past");
    }

    @Test
    void cursorAheadOfTargetSlowsDownBetweenFourAndTenPercent() {
        timeline.noteSample(10.0);
        timeline.advance(0.016);
        // Starved stream, frozen target: seven 0.1 s frames push the cursor ~0.7 s ahead — enough
        // for the drift EMA to cross the dead zone, still short of the re-seat limit.
        for (int i = 0; i < 7; i++) {
            timeline.advance(0.1);
        }
        double before = timeline.cursor();
        timeline.advance(0.1);
        double moved = timeline.cursor() - before;
        assertTrue(moved < 0.1 * CoopMotionTimeline.SLOWDOWN_TIMESCALE - 1e-6
                        && moved >= 0.1 * CoopMotionTimeline.MIN_SLOWDOWN_TIMESCALE - 1e-9,
                "slow-down runs between 4% and 10% slow, never rewinds: " + moved);
    }

    @Test
    void driftBeyondTheReseatLimitSnapsTheCursorToTheTarget() {
        timeline.noteSample(10.0);
        timeline.advance(0.016);
        // A 30 s outage ends: absorbing it at 2% would take minutes, so the cursor re-seats.
        timeline.noteSample(40.0);
        assertEquals(40.0 - DELAY, timeline.advance(0.016), 1e-9);
    }

    /**
     * The starved-stream sawtooth (2026-09-04). With the target frozen and the game unpaused the
     * cursor used to overrun by a full re-seat window, snap back a second, and do it again roughly
     * once a second for the whole outage — every mirror hopping from its parked pose back to the last
     * received sample and re-coasting. A cursor that is ahead of its target is starved, not out of
     * sync; it parks instead.
     */
    @Test
    void aStarvedStreamParksTheCursorInsteadOfRewindingItOnceASecond() {
        timeline.noteSample(10.0);
        double previous = timeline.advance(0.1);

        for (int frame = 0; frame < 300; frame++) {   // 30 s of frames with nothing arriving
            double cursor = timeline.advance(0.1);
            assertTrue(cursor >= previous - 1e-9,
                    "the cursor rewound from " + previous + " to " + cursor);
            previous = cursor;
        }

        // The target runs on one send interval past the newest stamp (#87), then stops.
        assertTrue(timeline.cursor() <= (10.0 - DELAY) + CoopMotionTimeline.DEFAULT_SAMPLE_INTERVAL_SECONDS
                        + CoopMotionTimeline.RESEAT_SECONDS + 1e-9,
                "a starved cursor must stop, not walk off: " + timeline.cursor());
        // Far enough past the last sample that CoopMotionInterpolator's ladder has coasted, decayed
        // and parked the mirror — the outcome the phase's acceptance criterion asks for.
        assertTrue(timeline.cursor() - 10.0 >= CoopMotionInterpolator.EXTRAPOLATION_CAP_SECONDS
                        + CoopMotionInterpolator.DECAY_WINDOW_SECONDS,
                "the ladder must still run out: " + (timeline.cursor() - 10.0));
    }

    @Test
    void trafficResumingAfterAStarvedStretchStillReSeatsForward() {
        timeline.noteSample(10.0);
        timeline.advance(0.1);
        for (int frame = 0; frame < 300; frame++) {
            timeline.advance(0.1);
        }

        timeline.noteSample(40.0);

        assertEquals(40.0 - DELAY, timeline.advance(0.1), 1e-9,
                "a cursor left far behind a resumed stream still re-seats");
    }

    @Test
    void pausedFramesFreezeTheCursor() {
        timeline.noteSample(10.0);
        double cursor = timeline.advance(0.016);
        timeline.noteSample(10.1);
        assertEquals(cursor, timeline.advance(0.0), 1e-9, "dt 0 must not move the cursor");
        assertEquals(cursor, timeline.advance(0.0), 1e-9);
    }

    @Test
    void olderStampsNeverLowerTheLatest() {
        timeline.noteSample(10.0);
        timeline.advance(0.016);
        timeline.noteSample(9.0); // redundant section, already superseded
        assertEquals(10.0 - DELAY, timeline.cursor(), 1e-9);
    }

    @Test
    void resetForgetsEverything() {
        timeline.noteSample(10.0);
        timeline.advance(0.016);
        timeline.reset();
        assertTrue(Double.isNaN(timeline.advance(0.016)));
    }

    // ---- Phase 29 M2: the adaptive delay ---------------------------------------------------------

    @Test
    void theDelayStartsAtTheDefaultAndIsClampedAtBothEnds() {
        assertEquals(DELAY, timeline.delaySeconds(), 1e-9);

        timeline.setDelaySeconds(0.05);
        assertEquals(CoopMotionTimeline.MIN_DELAY_SECONDS, timeline.delaySeconds(), 1e-9);

        timeline.setDelaySeconds(2.0);
        assertEquals(CoopMotionTimeline.MAX_DELAY_SECONDS, timeline.delaySeconds(), 1e-9);

        timeline.setDelaySeconds(0.35);
        assertEquals(0.35, timeline.delaySeconds(), 1e-9);
    }

    @Test
    void resetPutsTheDelayBackToTheDefault() {
        timeline.setDelaySeconds(CoopMotionTimeline.MAX_DELAY_SECONDS);
        timeline.reset();
        assertEquals(DELAY, timeline.delaySeconds(), 1e-9);
    }

    /**
     * The tier change a floor downshift produces: 200 ms to 400 ms in one step. The cursor has to
     * absorb it through the time-scaling path and never through the re-seat, because a re-seat is the
     * visible teleport this whole mechanism exists to avoid.
     */
    /**
     * Settles the cursor with zero steady-state drift: the sample for frame N+1 is noted after frame
     * N has advanced, which is the phase a real stream and a real frame loop converge on. Returns the
     * newest sample stamp, already noted for the caller's next frame.
     */
    private double settle(double startStamp, int frames) {
        timeline.noteSample(startStamp);
        timeline.advance(0.1);
        double latest = startStamp;
        // Every frame sees a fresh stamp, including the first after the bootstrap: a frame with
        // none lets the target ramp on (#87) and then the next stamp lands a frame late.
        for (int i = 0; i < frames; i++) {
            latest += 0.1;
            timeline.noteSample(latest);
            timeline.advance(0.1);
        }
        latest += 0.1;
        timeline.noteSample(latest);
        return latest;
    }

    /**
     * The step a floor downshift plus jitter produces: 200 ms to 500 ms. The cursor has to absorb it
     * through the time-scaling path and never through the re-seat, because a re-seat is the visible
     * teleport this whole mechanism exists to avoid.
     */
    @Test
    void aWidenedDelayIsAbsorbedByTimeScalingAndNeverByTheReseat() {
        double latest = settle(10.0, 20);

        timeline.setDelaySeconds(0.500);

        boolean sawSlowdown = false;
        for (int i = 0; i < 100; i++) {
            double before = timeline.cursor();
            timeline.advance(0.1);
            double moved = timeline.cursor() - before;
            assertTrue(moved >= 0.1 * CoopMotionTimeline.MIN_SLOWDOWN_TIMESCALE - 1e-9
                            && moved <= 0.1 * CoopMotionTimeline.MAX_CATCHUP_TIMESCALE + 1e-9,
                    "the cursor jumped by " + moved + " - that is a re-seat, not time-scaling");
            if (moved < 0.1 - 1e-9) {
                sawSlowdown = true;
            }
            latest += 0.1;
            timeline.noteSample(latest);
        }

        assertTrue(sawSlowdown, "a widened delay must be absorbed by the slow-down path");
        double residual = offset(0.1);
        assertTrue(Math.abs(residual) <= DEAD_ZONE + 1e-6,
                "the correction settles inside the dead zone; residual was " + residual);
    }

    @Test
    void aNarrowedDelayIsAbsorbedByTheCatchUpPath() {
        timeline.setDelaySeconds(0.500);
        double latest = settle(10.0, 20);

        timeline.setDelaySeconds(0.200);

        boolean sawCatchUp = false;
        for (int i = 0; i < 100; i++) {
            double before = timeline.cursor();
            timeline.advance(0.1);
            double moved = timeline.cursor() - before;
            assertTrue(moved >= 0.1 * CoopMotionTimeline.MIN_SLOWDOWN_TIMESCALE - 1e-9
                            && moved <= 0.1 * CoopMotionTimeline.MAX_CATCHUP_TIMESCALE + 1e-9,
                    "the cursor jumped by " + moved + " - that is a re-seat, not time-scaling");
            if (moved > 0.1 + 1e-9) {
                sawCatchUp = true;
            }
            latest += 0.1;
            timeline.noteSample(latest);
        }

        assertTrue(sawCatchUp, "a narrowed delay must be absorbed by the catch-up path");
    }

    /**
     * A one-interval delay step at the default tier is exactly one dead zone wide, so the correct
     * outcome is that nothing visible happens at all: no re-seat, no rate change, the step lands
     * inside the guard band. Asserted because "no correction" is the desirable behaviour here and
     * would otherwise read as the feature not working.
     */
    @Test
    void aOneDeadZoneDelayStepProducesNoCorrectionAtAll() {
        double latest = settle(10.0, 20);

        timeline.setDelaySeconds(DELAY + DEAD_ZONE);

        for (int i = 0; i < 60; i++) {
            double before = timeline.cursor();
            timeline.advance(0.1);
            assertEquals(0.1, timeline.cursor() - before, 1e-9,
                    "one dead zone of delay change must not move the cursor off real time");
            latest += 0.1;
            timeline.noteSample(latest);
        }
    }

    /**
     * #87: the target used to be the staircase {@code latest - delay}, which the drift EMA averaged
     * half an interval behind the delay, and the one-interval band then let the cursor rest another
     * interval off. Caught up from a 0.5 s delay to 0.2 s at 60 fps and 10 Hz, the old cursor settled
     * 0.107 s further behind the sender than the delay asks for. It now settles within the band.
     */
    @Test
    void afterACatchUpTheCursorSitsOneDelayBehindTheSenderNotAnIntervalMore() {
        double dt = 1.0 / 60.0;
        double now = 0.0;
        long sent = 0;
        timeline.setDelaySeconds(0.5);
        for (int frame = 0; frame < 60 * 60; frame++) {
            now += dt;
            if (frame == 60 * 20) {
                timeline.setDelaySeconds(0.2);
            }
            while (sent * 0.1 <= now) {
                timeline.noteSample(sent * 0.1);
                sent++;
            }
            timeline.advance(dt);
        }
        double lag = now - timeline.cursor();
        assertTrue(Math.abs(lag - 0.2) <= DEAD_ZONE + dt, "settled " + (lag - 0.2) + " s off the delay");
    }

    // ---- the 20 Hz tier: the dead zone follows the send interval ---------------------------------

    @Test
    void theDeadZoneIsHalfASendIntervalAtMostFiftyMilliseconds() {
        assertEquals(DEAD_ZONE, timeline.deadZoneSeconds(), 1e-9);
        assertEquals(0.05, DEAD_ZONE, 1e-9, "half the 10 Hz default interval");
        timeline.setSampleIntervalSeconds(0.05);
        assertEquals(0.025, timeline.deadZoneSeconds(), 1e-9);
        timeline.setSampleIntervalSeconds(0.2);
        assertEquals(DEAD_ZONE, timeline.deadZoneSeconds(), 1e-9, "the 5 Hz band is capped like 10 Hz");
        timeline.setSampleIntervalSeconds(0.05);
        timeline.setSampleIntervalSeconds(0.0);
        timeline.setSampleIntervalSeconds(Double.NaN);
        assertEquals(0.025, timeline.deadZoneSeconds(), 1e-9, "nonsense is ignored");
        timeline.reset();
        assertEquals(DEAD_ZONE, timeline.deadZoneSeconds(), 1e-9);
    }

    @Test
    void theTwentyHertzBufferFloorIsTwoOfItsIntervals() {
        timeline.setDelaySeconds(0.0);
        assertEquals(0.100, timeline.delaySeconds(), 1e-9);
    }

    /**
     * A narrowing of 80 ms sits inside the 100 ms band of a 10 Hz stream and is left alone, which is
     * what the band is for. At 20 Hz the band is 50 ms, so the same narrowing is caught up and the
     * partner really is drawn closer to real time.
     */
    @Test
    void atTwentyHertzANarrowedDelayIsCaughtUpThatTenHertzWouldLeave() {
        timeline.setSampleIntervalSeconds(0.05);
        timeline.setDelaySeconds(0.190);
        double latest = settle(10.0, 0.05, 40);

        timeline.setDelaySeconds(0.110);

        boolean sawCatchUp = false;
        for (int i = 0; i < 200; i++) {
            double before = timeline.cursor();
            timeline.advance(0.05);
            double moved = timeline.cursor() - before;
            assertTrue(moved <= 0.05 * CoopMotionTimeline.MAX_CATCHUP_TIMESCALE + 1e-9, "no jump: " + moved);
            if (moved > 0.05 + 1e-9) {
                sawCatchUp = true;
            }
            latest += 0.05;
            timeline.noteSample(latest);
        }

        assertTrue(sawCatchUp, "the catch-up path must run");
        double residual = offset(0.05);
        assertTrue(residual <= timeline.deadZoneSeconds() + 1e-6,
                "settles inside the 20 Hz band; residual was " + residual);
    }

    // ---- the correction grows with the drift (2026-11-28) ------------------------------------------

    @Test
    void theCorrectionIsOneInsideTheBandMirrorsOldConstantsAtItsEdgesAndIsClampedBeyond() {
        double dz = DEAD_ZONE;
        assertEquals(1.0, CoopMotionTimeline.correction(0.0, dz), 0.0);
        assertEquals(1.0, CoopMotionTimeline.correction(dz, dz), 0.0);
        assertEquals(1.0, CoopMotionTimeline.correction(-dz, dz), 0.0);
        assertEquals(CoopMotionTimeline.CATCHUP_TIMESCALE, CoopMotionTimeline.correction(dz + 1e-9, dz), 1e-6);
        assertEquals(CoopMotionTimeline.SLOWDOWN_TIMESCALE, CoopMotionTimeline.correction(-dz - 1e-9, dz), 1e-6);
        assertEquals(1.02 + 0.2 * 0.2, CoopMotionTimeline.correction(dz + 0.2, dz), 1e-9);
        assertEquals(0.96 - 0.2 * 0.2, CoopMotionTimeline.correction(-dz - 0.2, dz), 1e-9);
        assertEquals(CoopMotionTimeline.MAX_CATCHUP_TIMESCALE, CoopMotionTimeline.correction(0.9, dz), 0.0);
        assertEquals(CoopMotionTimeline.MIN_SLOWDOWN_TIMESCALE, CoopMotionTimeline.correction(-0.9, dz), 0.0);
        assertTrue(CoopMotionTimeline.CATCHUP_GAIN < 1.0 / (4.0 * CoopMotionTimeline.DRIFT_EMA_SECONDS),
                "the gain keeps the drift loop overdamped");
    }

    /**
     * The test run of 2026-11-28: the host's mirror of the guest sat 0.3 to 0.9 s behind against a
     * 0.18 s delay. A fixed 2% took half a minute to absorb 0.7 s; the proportional path takes under
     * ten seconds, never jumps, and never overshoots into the slow-down path.
     */
    @Test
    void sevenTenthsOfASecondBehindIsCaughtUpInUnderTenSecondsWithoutOvershoot() {
        double latest = settle(10.0, 0.05, 200);
        // A local stall: the engine capped this machine's frame time while the partner's stamps kept
        // coming, so the newest stamp is 0.7 s further on than the cursor has moved.
        latest += 0.7;
        timeline.noteSample(latest);

        double caughtUpAt = Double.NaN;
        boolean sawSlowdown = false;
        for (int i = 0; i < 600; i++) {
            double before = timeline.cursor();
            timeline.advance(0.05);
            double moved = timeline.cursor() - before;
            assertTrue(moved <= 0.05 * CoopMotionTimeline.MAX_CATCHUP_TIMESCALE + 1e-9, "no jump: " + moved);
            if (moved < 0.05 - 1e-9) {
                sawSlowdown = true;
            }
            latest += 0.05;
            timeline.noteSample(latest);
            double behind = (latest - 0.200) - timeline.cursor();
            if (Double.isNaN(caughtUpAt) && behind <= DEAD_ZONE + 0.05) {
                caughtUpAt = (i + 1) * 0.05;
            }
        }
        assertTrue(caughtUpAt < 10.0, "caught up after " + caughtUpAt + " s");
        assertTrue(!sawSlowdown, "the correction overshot into the slow-down path");
        double residual = offset(0.05);
        assertTrue(residual >= -1e-6 && residual <= DEAD_ZONE + 1e-6, "settles inside the band: " + residual);
    }

    @Test
    void aSenderWhoseGameRunsSlowIsFollowedWithoutRunningDry() {
        // The partner's game time runs at 0.9x ours (a frame-capped background window). The old
        // cursor ran at 1x, hit the 4% slow-down floor and still outran the stream.
        Stream stream = new Stream(0.9, 0.05, 0.0, 1L);
        stream.run(3.0);
        assertEquals(0.9, timeline.streamRate(), 0.01, "the fit finds the partner's pace");
        stream.checkFrames = true;
        stream.run(20.0);
        assertTrue(stream.maxLead < 0.0, "the cursor never passes the newest stamp; lead " + stream.maxLead);
        assertTrue(stream.minStep >= 0.9 * CoopMotionTimeline.MIN_SLOWDOWN_TIMESCALE - 0.01
                        && stream.maxStep <= 0.9 * CoopMotionTimeline.MAX_CATCHUP_TIMESCALE + 0.01,
                "moves at the partner's pace every frame: " + stream.minStep + ".." + stream.maxStep);
        // What ran ahead while the fit was still learning has been absorbed by the slow-down path.
        stream.clearStats();
        stream.run(10.0);
        assertTrue(stream.maxOffTarget <= timeline.deadZoneSeconds() + 0.03,
                "settles near its target; off by " + stream.maxOffTarget);
    }

    @Test
    void aSenderWhoseGameRunsFastIsFollowedWithoutReSeating() {
        // At 1.5x the old cursor fell a second behind every two seconds and re-seated with a jump.
        Stream stream = new Stream(1.5, 0.05, 0.0, 2L);
        stream.run(3.0);
        assertEquals(1.5, timeline.streamRate(), 0.015);
        stream.checkFrames = true;
        stream.run(30.0);
        assertTrue(stream.maxStep <= 1.5 * CoopMotionTimeline.MAX_CATCHUP_TIMESCALE + 0.01,
                "no re-seat jump: fastest frame moved " + stream.maxStep + "x dt");
        assertTrue(stream.minStep >= 1.5 - 0.01, "and never slowed below the partner's pace");
        // What it fell behind while the fit was learning is caught up by time-scaling, never jumped.
        assertTrue(stream.offTarget <= timeline.deadZoneSeconds() + 0.03, "off by " + stream.offTarget);
    }

    @Test
    void latencyJitterAtTheSamePaceKeepsTheRateAtExactlyOne() {
        Stream stream = new Stream(1.0, 0.05, 0.030, 3L);
        stream.run(3.0);
        int notOne = 0;
        for (int i = 0; i < 60 * 30; i++) {
            stream.frame();
            if (timeline.streamRate() != 1.0) {
                notOne++;
            }
        }
        assertTrue(notOne < 60, "rate left exactly 1 on " + notOne + " of 1800 frames");
    }

    @Test
    void aPauseEdgeTeachesNoFalseRate() {
        Stream stream = new Stream(1.0, 0.05, 0.0, 4L);
        stream.run(3.0);
        // Our pause lands 80 ms before the partner's stamps stop and our unpause 80 ms after
        // theirs, so its stamps gain 160 ms on our frame time across the pause: a step, not a pace.
        for (int i = 0; i < 120; i++) {
            timeline.advance(0.0);
        }
        stream.skipStamps(0.16);
        for (int i = 0; i < 60 * 5; i++) {
            stream.frame();
            assertEquals(1.0, timeline.streamRate(), 1e-12, "frame " + i);
        }
    }

    @Test
    void aSlowTierStillTeachesAFasterRate() {
        // 5 Hz, partner at 2x: each stamp lands 0.2 s past the rate-1 guess, inside the step tolerance.
        Stream stream = new Stream(2.0, 0.2, 0.0, 5L);
        stream.run(6.0);
        assertEquals(2.0, timeline.streamRate(), 0.02);
    }

    @Test
    void resetPutsTheRateBackToOne() {
        Stream stream = new Stream(1.4, 0.05, 0.0, 6L);
        stream.run(4.0);
        assertTrue(timeline.streamRate() > 1.3);
        timeline.reset();
        assertEquals(1.0, timeline.streamRate(), 0.0);
        assertEquals(1.0, timeline.lastTimescale(), 0.0);
        assertTrue(Double.isNaN(timeline.latestSampleTime()));
    }

    /**
     * A partner whose game time runs at {@code rate} times ours, sending every {@code interval} of
     * our time with up to {@code jitter} seconds of extra latency, watched at 60 frames a second.
     */
    private final class Stream {
        final double rate;
        final double interval;
        final double jitter;
        final java.util.Random random;
        final java.util.PriorityQueue<double[]> inFlight =
                new java.util.PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
        double now;
        double partnerTime = 100.0;
        double nextSend;
        boolean checkFrames;
        double maxLead = Double.NEGATIVE_INFINITY;
        double maxOffTarget;
        double minStep = Double.POSITIVE_INFINITY;
        double maxStep;
        double offTarget;

        void clearStats() {
            maxLead = Double.NEGATIVE_INFINITY;
            maxOffTarget = 0.0;
            minStep = Double.POSITIVE_INFINITY;
            maxStep = 0.0;
        }

        Stream(double rate, double interval, double jitter, long seed) {
            this.rate = rate;
            this.interval = interval;
            this.jitter = jitter;
            this.random = new java.util.Random(seed);
        }

        void run(double seconds) {
            for (int i = 0, n = (int) Math.round(seconds * 60); i < n; i++) {
                frame();
            }
        }

        /** The partner's stamps jump forward, as they do when its pause ended before ours. */
        void skipStamps(double ourSeconds) {
            partnerTime += ourSeconds * rate;
        }

        void frame() {
            double dt = 1.0 / 60.0;
            now += dt;
            partnerTime += dt * rate;
            while (nextSend <= now) {
                nextSend += interval;
                inFlight.add(new double[] {now + 0.005 + random.nextDouble() * jitter, partnerTime});
            }
            while (!inFlight.isEmpty() && inFlight.peek()[0] <= now) {
                timeline.noteSample(inFlight.poll()[1]);
            }
            double before = timeline.cursor();
            double cursor = timeline.advance(dt);
            if (!checkFrames || Double.isNaN(before)) {
                return;
            }
            double step = (cursor - before) / dt;
            minStep = Math.min(minStep, step);
            maxStep = Math.max(maxStep, step);
            maxLead = Math.max(maxLead, cursor - timeline.latestSampleTime());
            double target = timeline.target();
            offTarget = Math.abs(cursor - target);
            maxOffTarget = Math.max(maxOffTarget, offTarget);
        }
    }

    /** {@link #settle(double, int)} at any frame and sample step. */
    private double settle(double startStamp, double step, int frames) {
        timeline.noteSample(startStamp);
        timeline.advance(step);
        double latest = startStamp;
        // Every frame sees a fresh stamp, including the first after the bootstrap: a frame with
        // none lets the target ramp on (#87) and then the next stamp lands a frame late.
        for (int i = 0; i < frames; i++) {
            latest += step;
            timeline.noteSample(latest);
            timeline.advance(step);
        }
        latest += step;
        timeline.noteSample(latest);
        return latest;
    }
}
