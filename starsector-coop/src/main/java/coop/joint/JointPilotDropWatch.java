package coop.joint;

/**
 * Tells the fighting machine when the partner who flies a ship in its battle stops being heard, so
 * the battle can pause once and say so instead of leaving a ship sitting idle with no explanation.
 *
 * <p>Another co-op mod's players hit exactly this: the partner's connection dropped mid-battle, the
 * ship they flew stopped answering, and the player still fighting saw nothing until the battle was
 * over. Here, the partner's pump pings every 3 s and their pilot input arrives every 100 ms while
 * they fly, so a live link is never quiet for {@link #DROP_AFTER_MILLIS}. Stepping away on purpose
 * (closing the battle view, the window losing focus) lets the ship go but keeps the pings coming,
 * so it never reads as a lost connection.
 *
 * <p>The silence is the link clock's TCP silence ({@code CoopLinkQuality.tcpSilenceMillis}), which
 * the battle bridge's mid-combat drain keeps current on every combat frame, paused or not. A
 * negative silence means "not measurable right now" (no session, or the drain has stopped reading
 * because its park is full) and never counts as a drop. A long gap between this machine's own
 * frames (an OS stall, a save) describes this machine, not the link, so the frame after one is
 * skipped.
 *
 * <p>Pure and wall-clock driven, so it is unit-tested without the game.
 */
public final class JointPilotDropWatch {

    /** Two ping intervals with nothing at all from the partner: the link is gone, not quiet. */
    public static final long DROP_AFTER_MILLIS = 6_000L;
    /**
     * "They were flying when it went quiet": their input goes stale {@link JointRemotePilot#STALE_MILLIS}
     * after the last line, so the last flying frame trails the silence by about that much.
     */
    static final long FLYING_GRACE_MILLIS = JointRemotePilot.STALE_MILLIS + 1_000L;
    /** A gap this long between two of our own frames means we were not running; skip that frame. */
    static final long LOCAL_GAP_MILLIS = 1_000L;

    /** What changed this frame. */
    public enum Change {
        NONE,
        /** The partner was flying a ship when their traffic stopped: pause once and say so. */
        LOST_WHILE_FLYING,
        /** The partner was in this battle (flew earlier, or watched it) and their traffic stopped. */
        LOST,
        /** Traffic from a partner reported lost has come back. */
        BACK
    }

    private long lastFrameMillis = Long.MIN_VALUE;
    private long lastFlyingMillis = Long.MIN_VALUE;
    private boolean engaged;
    private boolean lost;
    private boolean announced;
    private int drops;

    /**
     * Call once per combat frame.
     *
     * @param partnerFlying whether the partner's pilot input is live this frame
     * @param partnerWatching whether the partner's battle view is open this frame
     * @param partnerSilenceMillis how long since anything arrived from the partner; negative when it
     *                             cannot be measured
     */
    public Change onFrame(long nowMillis, boolean partnerFlying, boolean partnerWatching, long partnerSilenceMillis) {
        boolean resumedAfterGap = lastFrameMillis != Long.MIN_VALUE && nowMillis - lastFrameMillis > LOCAL_GAP_MILLIS;
        lastFrameMillis = nowMillis;
        if (partnerFlying) {
            lastFlyingMillis = nowMillis;
        }
        engaged |= partnerFlying || partnerWatching;
        if (resumedAfterGap || partnerSilenceMillis < 0L) {
            return Change.NONE;
        }
        boolean silent = partnerSilenceMillis >= DROP_AFTER_MILLIS;
        if (!lost) {
            if (!silent) {
                return Change.NONE;
            }
            lost = true;
            drops++;
            announced = engaged;
            if (!engaged) {
                return Change.NONE;
            }
            return wasFlying(nowMillis, partnerSilenceMillis) ? Change.LOST_WHILE_FLYING : Change.LOST;
        }
        if (silent) {
            return Change.NONE;
        }
        lost = false;
        return announced ? Change.BACK : Change.NONE;
    }

    private boolean wasFlying(long nowMillis, long silenceMillis) {
        if (lastFlyingMillis == Long.MIN_VALUE) {
            return false;
        }
        // Written so that a silence near Long.MAX_VALUE cannot overflow.
        long sinceFlying = nowMillis - lastFlyingMillis;
        return sinceFlying - FLYING_GRACE_MILLIS <= silenceMillis;
    }

    /** Whether the partner is currently reported lost. */
    public boolean lost() {
        return lost;
    }

    /** How many times this battle the partner's traffic stopped. */
    public int drops() {
        return drops;
    }
}
