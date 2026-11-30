package coop.debug;

/**
 * Record mode's hitch log (issue #139): the wall time between two campaign frames, the whole frame
 * (engine, drawing, every mod) and not only the co-op pump that {@code CoopFrameProfiler} times. A
 * gap over {@link #HITCH_MILLIS} is a hitch the player sees; the watch hands back one line for it,
 * at most one per {@link #LINE_EVERY_MILLIS}, and counts the rest into that line, so a bad patch
 * cannot flood the log. A gap over {@link #IDLE_MILLIS} is a pause screen, a load or a window in the
 * background, not a hitch, and is not reported.
 *
 * <p>Pure: the caller passes the time in. Campaign thread only.
 */
public final class CoopFrameGapWatch {

    /** Two frames at 30 fps: below this nobody sees it. */
    public static final long HITCH_MILLIS = 66L;
    /** Longer than this is a load, a menu or a minimised window, not a hitch. */
    public static final long IDLE_MILLIS = 5_000L;
    /** At most one hitch line this often; the hitches in between are counted into it. */
    public static final long LINE_EVERY_MILLIS = 2_000L;

    private long lastFrameMillis = -1L;
    private long lastLineMillis = Long.MIN_VALUE / 2;
    private int unreported;
    private long worstUnreported;

    /**
     * One campaign frame at {@code nowMillis}. Returns the hitch's numbers to log, or null when there
     * is nothing to say this frame.
     */
    public Hitch noteFrame(long nowMillis) {
        long last = lastFrameMillis;
        lastFrameMillis = nowMillis;
        if (last < 0L) {
            return null;
        }
        long gap = nowMillis - last;
        if (gap < HITCH_MILLIS || gap > IDLE_MILLIS) {
            return null;
        }
        if (nowMillis - lastLineMillis < LINE_EVERY_MILLIS) {
            unreported++;
            worstUnreported = Math.max(worstUnreported, gap);
            return null;
        }
        Hitch hitch = new Hitch(gap, unreported, worstUnreported);
        lastLineMillis = nowMillis;
        unreported = 0;
        worstUnreported = 0L;
        return hitch;
    }

    /** One reported hitch: this gap, and the hitches folded in since the last line. */
    public record Hitch(long gapMillis, int sinceLastLine, long worstSinceLastLine) {
    }
}
