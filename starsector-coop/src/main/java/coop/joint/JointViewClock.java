package coop.joint;

import java.util.ArrayDeque;

/**
 * Partner side: when to show the battle. Frames carry the fighting machine's wall clock, which
 * ticks evenly whether combat is running, paused or slowed, so the view plays them back on that
 * clock a little behind the newest frame, and moves smoothly between frames however unevenly they
 * arrive.
 *
 * <p>{@code offset} estimates "fighter's clock minus ours, less the fastest trip": the largest
 * {@code sentAt - arrivedAt} over the last {@link #WINDOW_MILLIS}. It follows the estimate at no
 * more than {@link #SLEW} of real time, so a change of route never makes the picture jump.
 * Playback runs {@link #delayMillis} behind: a little over two frame intervals, so one late frame
 * still has a frame after it to move toward. Pure.
 */
public final class JointViewClock {

    static final long WINDOW_MILLIS = 2_000L;
    static final float SLEW = 0.1f;
    static final long MIN_DELAY_MILLIS = 70L;
    static final long MAX_DELAY_MILLIS = 400L;

    private final ArrayDeque<long[]> samples = new ArrayDeque<>();
    private boolean started;
    private double offset;
    private long lastNow;
    private long lastSent = Long.MIN_VALUE;
    private double interval = 50.0;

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
            offset = target();
            lastNow = arrivedMillis;
        }
    }

    /** The fighter-clock moment to show at {@code nowMillis}. */
    public long showAt(long nowMillis) {
        if (!started) {
            return Long.MIN_VALUE;
        }
        long dt = nowMillis - lastNow;
        lastNow = nowMillis;
        double goal = target();
        double step = Math.max(0, dt) * SLEW;
        if (Math.abs(goal - offset) <= step || dt > 1_000 || dt < 0) {
            offset = goal; // after a stall, catch up at once rather than crawl
        } else {
            offset += Math.signum(goal - offset) * step;
        }
        return nowMillis + Math.round(offset) - delayMillis();
    }

    public long delayMillis() {
        long d = Math.round(interval * 2.2 + 15.0);
        return Math.max(MIN_DELAY_MILLIS, Math.min(MAX_DELAY_MILLIS, d));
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
        lastSent = Long.MIN_VALUE;
        interval = 50.0;
    }
}
