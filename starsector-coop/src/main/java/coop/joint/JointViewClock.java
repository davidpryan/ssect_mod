package coop.joint;

import java.util.ArrayDeque;

/**
 * Partner side: when to show the battle. Frames carry the fighting machine's wall clock, which
 * ticks evenly whether combat is running, paused or slowed, so the view plays them back on that
 * clock a little behind the newest frame, and moves smoothly between frames however unevenly they
 * arrive.
 *
 * <p>{@code offset} estimates "fighter's clock minus ours, less the fastest trip": the largest
 * {@code sentAt - arrivedAt} over the last {@link #WINDOW_MILLIS}. Playback follows it slowly (see
 * below), so a change of route never makes the picture jump.
 * Playback runs {@link #delayMillis} behind: a little over two frame intervals, so one late frame
 * still has a frame after it to move toward. Pure.
 *
 * <p><b>Playback offset with a dead zone (2026-11-28).</b> The shown moment used to be
 * {@code now + offset - delay} with both terms re-read on every call: the window maximum steps
 * whenever its best sample ages out, the 10% slew turned each step into a stretch of 10% too fast
 * or too slow, and the delay moved by a millisecond at every frame arrival. Together with whole
 * milliseconds and a "now" read after decoding, a ship flying straight sped up and slowed down at
 * the frame rate. Now one playback offset ({@code goal = target - delay}) is kept, left alone inside
 * ±{@link #PLAY_DEAD_ZONE_MILLIS}, moved at {@link #PLAY_SLEW} of real time outside it, and snapped
 * only past {@link #PLAY_SNAP_MILLIS} or after a stall. {@link #showAt(double)} takes and returns
 * fractional milliseconds, so the panel can pass one precise time read at the top of its frame.
 */
public final class JointViewClock {

    static final long WINDOW_MILLIS = 2_000L;
    static final long MIN_DELAY_MILLIS = 70L;
    static final long MAX_DELAY_MILLIS = 400L;
    /** Playback error left alone, in milliseconds: the window maximum's ordinary wander. */
    static final double PLAY_DEAD_ZONE_MILLIS = 25.0;
    /** Fraction of real time the playback offset moves at outside the dead zone. */
    static final double PLAY_SLEW = 0.03;
    /** Error past which playback jumps to its goal instead of easing there. */
    static final double PLAY_SNAP_MILLIS = 250.0;
    /** How far back frame lateness is remembered for the jitter-sized delay. */
    static final long JITTER_WINDOW_MILLIS = 10_000L;
    /** The share of frames the delay must have arrived in time for. */
    static final double JITTER_QUANTILE = 0.90;
    static final long JITTER_MARGIN_MILLIS = 10L;
    private static final int JITTER_CAP = 512;

    private final ArrayDeque<long[]> samples = new ArrayDeque<>();
    private boolean started;
    private double offset;
    private long lastSent = Long.MIN_VALUE;
    private double interval = 50.0;
    /** Shown moment minus our clock, in fractional milliseconds; NaN until the first showAt. */
    private double play = Double.NaN;
    private double lastShowNow = Double.NaN;
    /** {arrivedMillis, lateMillis}: how much slower than the fastest trip in its window each frame came. */
    private final ArrayDeque<long[]> lateness = new ArrayDeque<>();
    private final long[] lateScratch = new long[JITTER_CAP];
    private long jitterMillis;

    /** One frame stamped {@code sentMillis} on the fighter's clock arrived at {@code arrivedMillis}. */
    public void onFrame(long sentMillis, long arrivedMillis) {
        long sample = sentMillis - arrivedMillis;
        samples.addLast(new long[]{arrivedMillis, sample});
        while (!samples.isEmpty() && arrivedMillis - samples.peekFirst()[0] > WINDOW_MILLIS) {
            samples.pollFirst();
        }
        if (lastSent != Long.MIN_VALUE) {
            long gap = sentMillis - lastSent;
            if (gap > 0 && gap < 1_000) {
                interval += (gap - interval) * 0.1;
            }
        }
        lastSent = sentMillis;
        if (!started) {
            started = true;
        }
        offset = target();
        noteLateness(arrivedMillis, Math.max(0L, Math.round(offset) - sample));
    }

    /** The fighter-clock moment to show at {@code nowMillis}, rounded; Long.MIN_VALUE before any frame. */
    public long showAt(long nowMillis) {
        if (!started) {
            return Long.MIN_VALUE;
        }
        return Math.round(showAt((double) nowMillis));
    }

    /**
     * The fighter-clock moment to show at {@code nowMillis}, in fractional milliseconds; NaN before
     * any frame. Call it once per drawn frame with the frame's own time: it moves the playback.
     */
    public double showAt(double nowMillis) {
        if (!started) {
            return Double.NaN;
        }
        double dt = Double.isNaN(lastShowNow) ? 0.0 : nowMillis - lastShowNow;
        lastShowNow = nowMillis;
        double goal = target() - delayMillis();
        double error = Double.isNaN(play) ? Double.POSITIVE_INFINITY : goal - play;
        if (dt > 1_000.0 || dt < 0.0 || Math.abs(error) > PLAY_SNAP_MILLIS) {
            play = goal; // first frame, a stall, or a new route: jump rather than crawl
        } else if (Math.abs(error) > PLAY_DEAD_ZONE_MILLIS) {
            play += Math.signum(error) * Math.min(dt * PLAY_SLEW, Math.abs(error) - PLAY_DEAD_ZONE_MILLIS);
        }
        return nowMillis + play;
    }

    /** The clock-offset estimate, fighter minus ours less the fastest trip, in ms (diagnostics). */
    public double offsetMillis() {
        return started ? target() : Double.NaN;
    }

    /** Shown moment minus our clock, as last played, in ms; NaN before the first showAt (diagnostics). */
    public double playOffsetMillis() {
        return play;
    }

    /**
     * Playback delay: a little over two frame intervals, or, on a link whose frames often come late,
     * one interval plus the lateness that {@link #JITTER_QUANTILE} of the last
     * {@link #JITTER_WINDOW_MILLIS} of frames stayed within. A frame that comes {@code L} ms slower
     * than the fastest trip is in time when the delay is at least one interval plus {@code L}.
     * Loopback and a clean link stay on the interval rule; a lost TCP segment now and then (one
     * frame and the few behind it held for a retransmit) is too rare to move the quantile and is
     * coasted over instead, so it costs no lag the rest of the time.
     */
    public long delayMillis() {
        long d = Math.round(interval * 2.2 + 15.0);
        d = Math.max(d, Math.round(interval) + jitterMillis + JITTER_MARGIN_MILLIS);
        return Math.max(MIN_DELAY_MILLIS, Math.min(MAX_DELAY_MILLIS, d));
    }

    /** The lateness {@link #JITTER_QUANTILE} of recent frames stayed within, in ms (diagnostics). */
    public long jitterMillis() {
        return jitterMillis;
    }

    private void noteLateness(long arrivedMillis, long lateMillis) {
        lateness.addLast(new long[]{arrivedMillis, lateMillis});
        while (lateness.size() > JITTER_CAP
                || (!lateness.isEmpty() && arrivedMillis - lateness.peekFirst()[0] > JITTER_WINDOW_MILLIS)) {
            lateness.pollFirst();
        }
        int n = 0;
        for (long[] l : lateness) {
            lateScratch[n++] = l[1];
        }
        java.util.Arrays.sort(lateScratch, 0, n);
        jitterMillis = n == 0 ? 0L : lateScratch[Math.min(n - 1, (int) Math.ceil(JITTER_QUANTILE * n) - 1)];
    }

    public double intervalMillis() {
        return interval;
    }

    private double target() {
        long best = Long.MIN_VALUE;
        for (long[] s : samples) {
            best = Math.max(best, s[1]);
        }
        return best == Long.MIN_VALUE ? offset : best;
    }

    public void reset() {
        samples.clear();
        started = false;
        offset = 0;
        play = Double.NaN;
        lastShowNow = Double.NaN;
        lateness.clear();
        jitterMillis = 0L;
        lastSent = Long.MIN_VALUE;
        interval = 50.0;
    }
}
