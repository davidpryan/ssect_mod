package coop.fleet;

/**
 * The render cursor for one remote sender's state streams (Phase 29 M1). All of a peer's mirrors
 * share it: the cursor lives on the sender's stream-time axis ({@code CoopStreamClock} stamps), sits
 * {@link #DELAY_SECONDS} behind the newest received stamp, and advances by the local campaign frame
 * dt — so a shared pause freezes every mirror in place for free, and both peers' rates match by the
 * Phase 11 shared clock rather than any RTT estimate (no RTT/2 anywhere; see the research banner).
 *
 * <p>Drift between the cursor and its target is absorbed by <em>time-scaling with a dead zone</em>,
 * never positional blending: inside ±half a send interval ({@link #deadZoneSeconds()}) the timescale is exactly 1 (Mirror's
 * documented anti-ping-pong guard), outside it the cursor runs 2% fast or 4% slow at the band's edge,
 * and faster or slower in proportion to how far past the edge the drift is, up to
 * {@link #MAX_CATCHUP_TIMESCALE} and down to {@link #MIN_SLOWDOWN_TIMESCALE} (see the 2026-11-28 note
 * below). A drift beyond {@link #RESEAT_SECONDS} (reconnect outage, session hiccup) re-seats
 * the cursor outright: replaying or slow-absorbing 30 s of motion is worse than the one visible jump
 * the mirrors' own teleport guard already handles.
 *
 * <p><b>The re-seat is forward-only, and the cursor is bounded ahead of its target (2026-09-04).</b>
 * While the stream is starved the target stands still and the cursor keeps advancing on local frame
 * time, so a symmetric {@code |drift|} test made the cursor overrun by a full re-seat window and then
 * snap <em>back</em> a second — once a second, for the whole outage. Every mirror hopped from its
 * parked pose to the last received sample and re-coasted, a sawtooth that read as rubber-banding.
 * Advancing past {@code target + }{@link #RESEAT_SECONDS} is now simply refused: the mirrors run out
 * their starvation ladder ({@code CoopMotionInterpolator}: coast, decay, park) and stay parked, which
 * is what the phase's acceptance criterion asks for. A cursor left <em>behind</em> its target by more
 * than the window (a real outage, a resume) still re-seats, as before.
 *
 * <p><b>The cursor runs at the sender's measured stream rate (2026-11-28).</b> The cursor used to
 * advance by exactly the local frame dt, which assumes both games turn one wall second into the same
 * amount of game time. Two games on one Mac break that: a window in the background is frame-capped,
 * its capped dt makes its game time run slow, and the other game's stamps then arrive faster or
 * slower than the cursor moves. The ±dead-zone correction then covered only -4% to +2%, so a bigger
 * mismatch turned into stop-and-go: the cursor ran dry and the mirrors coasted, decayed and parked,
 * then a new sample started them again, or the cursor fell a second behind and re-seated with a
 * jump. The timeline now fits the sender's stamps against its own accumulated frame time (the median
 * of half-window pair slopes over the last {@link #RATE_WINDOW_SECONDS}, which a late packet or a
 * burst cannot pull) and advances the cursor at that rate times the dead-zone timescale. A rate
 * within {@link #RATE_SNAP} of 1 is taken as exactly 1, so two games running at the same pace behave
 * exactly as before. A pause, a hole in the stream or a step in the stamps restarts the fit and keeps
 * the last rate, since none of them changes how fast either game runs.
 *
 * <p><b>The correction grows with the drift (2026-11-28).</b> A fixed 2% catch-up absorbs 0.1 s of lag
 * every 5 s, so a cursor left half a second behind (a stall on either machine, a narrowed delay, the
 * rate fit still learning) drew the partner that far behind for half a minute: the test run of
 * 2026-11-28 measured the host's mirror of the guest 0.3 to 0.9 s behind its stamps against a 0.18 s
 * delay. Past the dead zone the timescale is now {@link #CATCHUP_TIMESCALE} plus
 * {@link #CATCHUP_GAIN} per second of drift beyond the band (and the mirror image below it), clamped to
 * [{@link #MIN_SLOWDOWN_TIMESCALE}, {@link #MAX_CATCHUP_TIMESCALE}], so 0.7 s of lag is caught up in
 * about 8 s instead of 30. The gain is held under 1 / (4 x {@link #DRIFT_EMA_SECONDS}) so the drift
 * EMA and the correction never overshoot into the opposite path: the loop is overdamped. Drift just
 * past the band still gets exactly the old 2% and 4%, and inside the band nothing changed.
 *
 * <p><b>The target is a ramp between samples (#87).</b> See {@link #target()}: it runs on from the
 * newest stamp at the fitted stream rate, for at most one send interval, instead of standing still
 * until the next sample lands. The dead zone shrank to half an interval with it.
 *
 * <p>Pure math, no engine types; the pump owns one per remote peer (exactly one in v1).
 */
public final class CoopMotionTimeline {

    /**
     * Default render delay: two send intervals at the 10 Hz default tier, the Valve 2-interval rule.
     * Since Phase 29 M2 this is the starting value and the session-edge reset value, not a constant —
     * {@link #setDelaySeconds(double)} resizes it from the measured jitter and the peer's announced
     * cadence tier. A clean link at the default tier lands back on exactly this number.
     */
    public static final double DELAY_SECONDS = 0.200;
    /**
     * Lower clamp on the adaptive delay: two send intervals at the 20 Hz top tier. At 10 Hz the
     * two-interval rule never asks for less than 200 ms, so this only binds at 20 Hz, where it lets a
     * clean link draw the partner about 100 ms closer to real time than 10 Hz can.
     */
    public static final double MIN_DELAY_SECONDS = 0.100;
    /** Upper clamp: past half a second the mirror is visibly behind the world it is drawn into. */
    public static final double MAX_DELAY_SECONDS = 0.500;
    /**
     * ±half a send interval around the target where the timescale is exactly 1, at most this much.
     * The band follows the peer's stream ({@link #setSampleIntervalSeconds}): 50 ms at 10 Hz and
     * 5 Hz, 25 ms at the 20 Hz top tier.
     *
     * <p>It was ±one whole interval (100 ms at 10 Hz) while the target was the staircase
     * {@code latest - delay}: the band had to swallow that staircase's own one-interval sawtooth.
     * The target is a ramp now ({@link #target()}, #87), so the sawtooth is gone and a full-interval
     * band only let the cursor rest up to an interval off where the delay puts it. Measured in a
     * 60 fps sim after a delay step: at 10 Hz the cursor used to settle 0.107 s further behind the
     * delay (catching up) or 0.05 s ahead of it (catching down); with the ramp and this band, 0.031 s
     * and 0.016 s, and across 5/10/20 Hz with 0-100 ms jitter never more than 0.04 s either way.
     * Against the ramp the old band would have let the cursor rest within 2 ms of the newest stamp,
     * which is why the two changes go together.
     */
    static final double DEAD_ZONE_SECONDS = 0.050;
    /** The send interval assumed until the pump reports the peer's tier: the 10 Hz default. */
    static final double DEFAULT_SAMPLE_INTERVAL_SECONDS = 0.100;
    /** The timescale just past the dead zone's leading edge (the cursor is behind its target). */
    static final double CATCHUP_TIMESCALE = 1.02;
    /** The timescale just past the dead zone's trailing edge (the cursor is ahead of its target). */
    static final double SLOWDOWN_TIMESCALE = 0.96;
    /**
     * Extra timescale per second of smoothed drift beyond the dead zone. Kept below
     * 1 / (4 x {@link #DRIFT_EMA_SECONDS}) so the correction cannot overshoot (an overdamped loop).
     */
    static final double CATCHUP_GAIN = 0.2;
    /** The fastest the cursor runs to catch up: 10% over the stream's pace. */
    static final double MAX_CATCHUP_TIMESCALE = 1.10;
    /** The slowest it runs to let its target catch up: 10% under the stream's pace. */
    static final double MIN_SLOWDOWN_TIMESCALE = 0.90;
    /** Drift EMA horizon, in game seconds. */
    static final double DRIFT_EMA_SECONDS = 1.0;
    /** Drift beyond this re-seats the cursor at the target instead of time-scaling toward it. */
    static final double RESEAT_SECONDS = 1.0;
    /** Local frame time the stream-rate fit looks back over. */
    static final double RATE_WINDOW_SECONDS = 3.0;
    /** The fit needs at least this much local time and {@link #RATE_MIN_POINTS} points to count. */
    static final double RATE_MIN_SPAN_SECONDS = 1.0;
    static final int RATE_MIN_POINTS = 8;
    /** No new stamp for this long (local time) restarts the fit: a hole in the stream. */
    static final double RATE_GAP_SECONDS = 0.5;
    /**
     * A stamp that lands this far (plus half the predicted advance) off the current rate's
     * prediction restarts the fit: a step, such as a local hitch whose dt the engine capped.
     */
    static final double RATE_STEP_SECONDS = 0.15;
    /** A fitted rate this close to 1 is taken as exactly 1. */
    static final double RATE_SNAP = 0.01;
    static final double MIN_STREAM_RATE = 0.25;
    static final double MAX_STREAM_RATE = 4.0;
    private static final int RATE_RING = 256;

    private double delaySeconds = DELAY_SECONDS;
    private double deadZoneSeconds = DEAD_ZONE_SECONDS;
    private double latestSampleTime = Double.NaN;
    /** {@link #localSeconds} when {@link #latestSampleTime} last rose; anchors the smooth target. */
    private double localAtLatestSample;
    /** The peer's send interval: how far past the newest stamp the target may run (#87). */
    private double sampleIntervalSeconds = DEFAULT_SAMPLE_INTERVAL_SECONDS;
    private double cursor = Double.NaN;
    private double driftEma;
    private double lastTimescale = 1.0;
    /** The sender's stream seconds per local frame second, 1 until the fit has enough points. */
    private double streamRate = 1.0;
    /** Unpaused local frame time, the x axis of the rate fit. */
    private double localSeconds;
    private double lastPointStamp = Double.NaN;
    private boolean pausedSincePoint;
    private final double[] pointLocal = new double[RATE_RING];
    private final double[] pointStamp = new double[RATE_RING];
    private final double[] slopes = new double[RATE_RING / 2];
    private int pointHead;
    private int pointCount;

    /**
     * Resizes the render delay (Phase 29 M2). Clamped to
     * [{@link #MIN_DELAY_SECONDS}, {@link #MAX_DELAY_SECONDS}].
     *
     * <p><b>No teleport.</b> Changing the delay moves the <em>target</em>, not the cursor, so the
     * move is absorbed by the same time-scaling that absorbs ordinary drift: a widening delay pulls
     * the target back and the cursor runs at ×{@link #SLOWDOWN_TIMESCALE} or slower (in proportion to
     * the step, down to ×{@link #MIN_SLOWDOWN_TIMESCALE}) until it has caught down.
     * A step smaller than the dead zone is simply absorbed into it and produces no correction at all,
     * which is the desirable outcome — the delay is a buffer target, not a position. The pump's own
     * hysteresis keeps steps at least 25 ms and five seconds apart, so the cursor never chases a
     * moving target.
     */
    public void setDelaySeconds(double seconds) {
        delaySeconds = Math.max(MIN_DELAY_SECONDS, Math.min(MAX_DELAY_SECONDS, seconds));
    }

    /** The render delay currently in force, in game seconds. */
    public double delaySeconds() {
        return delaySeconds;
    }

    /**
     * The peer's send interval, which sizes the dead zone (half an interval, capped at
     * {@link #DEAD_ZONE_SECONDS}) and caps how far the target runs past the newest stamp. A
     * non-positive or NaN value is ignored.
     */
    public void setSampleIntervalSeconds(double seconds) {
        if (seconds > 0.0) {
            deadZoneSeconds = Math.min(DEAD_ZONE_SECONDS, 0.5 * seconds);
            sampleIntervalSeconds = seconds;
        }
    }

    /** The dead zone currently in force, in game seconds. */
    public double deadZoneSeconds() {
        return deadZoneSeconds;
    }

    /** Raises the newest-known sender stamp; older stamps (redundant sections) are ignored. */
    public void noteSample(double sampleTimeSeconds) {
        if (Double.isNaN(latestSampleTime) || sampleTimeSeconds > latestSampleTime) {
            latestSampleTime = sampleTimeSeconds;
        }
    }

    /**
     * The point the cursor steers toward: one delay behind the sender's estimated <em>current</em>
     * stamp, not behind its newest received one (#87). The newest stamp only moves when a sample
     * lands, so a target of {@code latest - delay} is a staircase that drops a full send interval
     * behind between samples. The drift EMA averages that sawtooth, so the cursor settled about half
     * an interval behind where the delay put it, and the ±one-interval dead zone then hid up to
     * another interval on top (measured at 10 Hz: 0.107 s of extra lag after a catch-up, beyond the
     * 0.2 s delay). Advancing the target from the newest stamp at the fitted stream rate makes it a
     * ramp between samples. The run past the newest stamp is capped at one send interval, so a
     * starved stream stops the target one interval later than before and never walks it off into
     * motion nobody has sent; the cursor's own starvation bound below is unchanged. NaN until the
     * first sample. Package-private for tests.
     */
    double target() {
        double sinceSample = Math.max(0.0, localSeconds - localAtLatestSample);
        return latestSampleTime + Math.min(sinceSample * streamRate, sampleIntervalSeconds) - delaySeconds;
    }

    /**
     * Advances by one campaign frame (dt 0 while paused) and returns the render cursor, or NaN until
     * the first sample arrives.
     */
    public double advance(double gameDtSeconds) {
        if (Double.isNaN(latestSampleTime)) {
            return Double.NaN;
        }
        if (gameDtSeconds > 0.0) {
            localSeconds += gameDtSeconds;
        } else {
            pausedSincePoint = true;
        }
        if (Double.isNaN(lastPointStamp) || latestSampleTime > lastPointStamp) {
            notePoint(latestSampleTime);
            // A stamp counts as received on the frame that first sees it, after that frame's dt:
            // the sample landed somewhere inside the frame, and counting the whole frame as time
            // since it put the cursor a frame ahead (the 60 fps sim ran dry at 20 Hz that way).
            localAtLatestSample = localSeconds;
        }
        double target = target();
        if (Double.isNaN(cursor)) {
            cursor = target;
            driftEma = 0.0;
            return cursor;
        }
        // Against where this frame's dt carries the cursor at the stream's pace, not where the last
        // frame left it: the target already includes this frame's dt, so comparing it with the old
        // cursor read one frame of drift into every sample (#87). The band used to hide that.
        double drift = target - (cursor + Math.max(0.0, gameDtSeconds) * streamRate);
        if (drift > RESEAT_SECONDS) {
            cursor = target;
            driftEma = 0.0;
            return cursor;
        }
        if (gameDtSeconds > 0.0) {
            double alpha = Math.min(1.0, gameDtSeconds / DRIFT_EMA_SECONDS);
            driftEma += (drift - driftEma) * alpha;
            lastTimescale = streamRate * correction(driftEma, deadZoneSeconds);
            // The cursor never runs more than one re-seat window past its target: with the stream
            // starved the target stands still, and an unbounded cursor would walk off it forever.
            // Monotonic on purpose — min() alone would rewind the cursor whenever a widened delay
            // moved the target back under it, and a rewind is the visible hop this bound exists to
            // remove. See the starvation note on the class.
            cursor = Math.min(cursor + gameDtSeconds * lastTimescale,
                    Math.max(cursor, target + RESEAT_SECONDS));
        }
        return cursor;
    }

    /**
     * The dead-zone timescale for a smoothed drift (target minus cursor, game seconds): exactly 1
     * inside ±{@code deadZone}, {@link #CATCHUP_TIMESCALE} or {@link #SLOWDOWN_TIMESCALE} at its edges,
     * then {@link #CATCHUP_GAIN} more per second past them, clamped to
     * [{@link #MIN_SLOWDOWN_TIMESCALE}, {@link #MAX_CATCHUP_TIMESCALE}].
     */
    static double correction(double drift, double deadZone) {
        if (drift > deadZone) {
            return Math.min(MAX_CATCHUP_TIMESCALE, CATCHUP_TIMESCALE + CATCHUP_GAIN * (drift - deadZone));
        }
        if (drift < -deadZone) {
            return Math.max(MIN_SLOWDOWN_TIMESCALE, SLOWDOWN_TIMESCALE + CATCHUP_GAIN * (drift + deadZone));
        }
        return 1.0;
    }

    /**
     * Adds the newest stamp to the rate fit, restarting it after a pause, a hole or a step, and
     * refits once there are enough points. A restart keeps the last rate.
     */
    private void notePoint(double stamp) {
        boolean restart = pointCount == 0 || pausedSincePoint;
        if (!restart) {
            int last = (pointHead + pointCount - 1) % RATE_RING;
            double dLocal = localSeconds - pointLocal[last];
            double dStamp = stamp - pointStamp[last];
            // The tolerance grows with the interval so a slow tier can still teach a rate the fit
            // does not know yet (5 Hz at twice the pace is 0.2 s off the rate-1 guess per sample).
            double predicted = streamRate * dLocal;
            restart = dLocal > RATE_GAP_SECONDS
                    || Math.abs(dStamp - predicted) > RATE_STEP_SECONDS + 0.5 * predicted;
        }
        if (restart) {
            pointHead = 0;
            pointCount = 0;
        }
        pausedSincePoint = false;
        lastPointStamp = stamp;
        if (pointCount == RATE_RING) {
            pointHead = (pointHead + 1) % RATE_RING;
            pointCount--;
        }
        int slot = (pointHead + pointCount) % RATE_RING;
        pointLocal[slot] = localSeconds;
        pointStamp[slot] = stamp;
        pointCount++;
        while (pointCount > 2 && localSeconds - pointLocal[pointHead] > RATE_WINDOW_SECONDS) {
            pointHead = (pointHead + 1) % RATE_RING;
            pointCount--;
        }
        if (pointCount < RATE_MIN_POINTS || localSeconds - pointLocal[pointHead] < RATE_MIN_SPAN_SECONDS) {
            return;
        }
        int half = pointCount / 2;
        int n = 0;
        for (int i = 0; i < half; i++) {
            int a = (pointHead + i) % RATE_RING;
            int b = (pointHead + i + half) % RATE_RING;
            double dLocal = pointLocal[b] - pointLocal[a];
            if (dLocal >= RATE_MIN_SPAN_SECONDS / 4.0) {
                slopes[n++] = (pointStamp[b] - pointStamp[a]) / dLocal;
            }
        }
        if (n == 0) {
            return;
        }
        java.util.Arrays.sort(slopes, 0, n);
        double median = (n % 2 == 1) ? slopes[n / 2] : 0.5 * (slopes[n / 2 - 1] + slopes[n / 2]);
        if (!Double.isFinite(median)) {
            return;
        }
        streamRate = Math.abs(median - 1.0) <= RATE_SNAP
                ? 1.0
                : Math.max(MIN_STREAM_RATE, Math.min(MAX_STREAM_RATE, median));
    }

    /** The cursor without advancing (diagnostics + tests). NaN until the first sample. */
    public double cursor() {
        return cursor;
    }

    /** The sender's stream seconds per local frame second, as fitted (1 until it has enough data). */
    public double streamRate() {
        return streamRate;
    }

    /** The newest sender stamp seen, in stream seconds, or NaN (diagnostics and traces). */
    public double latestSampleTime() {
        return latestSampleTime;
    }

    /** The smoothed distance from the cursor to its target, in stream seconds (diagnostics). */
    public double driftEma() {
        return driftEma;
    }

    /** The cursor's rate on the last unpaused frame: stream rate times the dead-zone timescale. */
    public double lastTimescale() {
        return lastTimescale;
    }

    /** Forgets everything (session teardown); the next sample re-bootstraps the cursor. */
    public void reset() {
        latestSampleTime = Double.NaN;
        cursor = Double.NaN;
        driftEma = 0.0;
        delaySeconds = DELAY_SECONDS;
        deadZoneSeconds = DEAD_ZONE_SECONDS;
        sampleIntervalSeconds = DEFAULT_SAMPLE_INTERVAL_SECONDS;
        localAtLatestSample = 0.0;
        lastTimescale = 1.0;
        streamRate = 1.0;
        localSeconds = 0.0;
        lastPointStamp = Double.NaN;
        pausedSincePoint = false;
        pointHead = 0;
        pointCount = 0;
    }
}
