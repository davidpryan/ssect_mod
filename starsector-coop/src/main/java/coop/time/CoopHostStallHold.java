package coop.time;

/**
 * Fork issue #10: the guest's clock waits while the host's game is not advancing on purpose.
 *
 * <p>The host announces a stall with {@code STALL_NOTICE} before it stops pumping: a save (the write
 * blocks its frames for seconds) or a refit Simulator battle (the campaign does not advance while
 * the host fights it, and since issue #142 the refit screen no longer pauses the guest). No
 * {@code TIME_SNAPSHOT} goes out meanwhile, so the guest used to keep applying the last one, which
 * said "running", and ran ahead of a frozen host. The clock reconciler can only slow a guest that is
 * ahead, never rewind it, so the two dates stayed apart long after the stall ended.
 *
 * <p>The rule: a host stall notice holds the guest's clock paused until a host snapshot sent
 * <em>after</em> that notice arrives. Both stamps are the host's own wall clock, so the comparison
 * needs no clock agreement between the two machines. A snapshot taken before the notice (the same
 * frame, or one still in a queue) does not release the hold. If nothing at all comes for
 * {@link #GIVE_UP_MILLIS} after the last notice, the hold lets go: by then the link-death rule owns
 * the silence, and a hold that outlived its reason would be a pause nobody can explain.
 *
 * <p>Pure state, no engine calls; the pump applies the pause.
 */
public final class CoopHostStallHold {

    /**
     * How long after the last notice the hold lets go with no fresh snapshot. The same span the
     * link-death rule exempts after a stall notice ({@code CoopLinkQuality.DEATH_SAVE_EXEMPT_MILLIS}).
     */
    public static final long GIVE_UP_MILLIS = 60_000L;

    private boolean holding;
    private String reason = "";
    private long noticeSentAtMillis;
    private long noticeReceivedAtMillis;

    /**
     * The host announced a stall.
     *
     * @param stallReason    the notice's reason ({@code CoopStallNotice.REASON_*}), or "" when absent
     * @param sentAtMillis   the notice's send stamp, on the host's clock
     * @param receivedAtMillis this game's clock when it arrived
     */
    public synchronized void onHostStallNotice(String stallReason, long sentAtMillis, long receivedAtMillis) {
        holding = true;
        reason = stallReason == null ? "" : stallReason;
        noticeSentAtMillis = Math.max(noticeSentAtMillis, sentAtMillis);
        noticeReceivedAtMillis = receivedAtMillis;
    }

    /**
     * A host time snapshot arrived. Releases the hold when it was taken after the notice.
     *
     * @param sentAtMillis the snapshot's send stamp, on the host's clock
     * @return true when this snapshot ended the hold
     */
    public synchronized boolean onHostTimeSnapshot(long sentAtMillis) {
        if (!holding || sentAtMillis <= noticeSentAtMillis) {
            return false;
        }
        holding = false;
        return true;
    }

    /**
     * Whether the guest's clock should stay paused now. Lets go (and stays let go) once
     * {@link #GIVE_UP_MILLIS} pass after the last notice.
     */
    public synchronized boolean holding(long nowMillis) {
        if (holding && nowMillis - noticeReceivedAtMillis >= GIVE_UP_MILLIS) {
            holding = false;
        }
        return holding;
    }

    /** The reason of the notice that started the current hold; "" when none was given. */
    public synchronized String reason() {
        return reason;
    }

    /** Session edges: nothing from the last session or connection holds the next one. */
    public synchronized void reset() {
        holding = false;
        reason = "";
        noticeSentAtMillis = 0L;
        noticeReceivedAtMillis = 0L;
    }
}
