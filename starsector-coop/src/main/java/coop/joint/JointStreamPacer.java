package coop.joint;

/**
 * The fighting machine's pace for the battle stream: a frame is captured when the frame interval
 * has passed <em>and</em> fewer than {@code inFlight} sent frames are still unacknowledged. A slow
 * link or a slow partner therefore lowers the frame rate instead of filling the TCP queue, and
 * nothing else in the queue (orders, acks, the tactical snapshot) waits behind more than a couple
 * of frames.
 *
 * <p>Seqs start at the wall clock in milliseconds when the battle starts, so an ack the partner
 * still repeats from an earlier battle is always lower than every seq of this one and is ignored.
 * If no ack moves for {@link #STALL_MILLIS}, one more frame is allowed, so a lost ack (the partner
 * reopening the view, a coalesced line) can never stop the stream for good.
 *
 * <p>Pure, on a wall clock.
 */
public final class JointStreamPacer {

    public static final long STALL_MILLIS = 1_500L;

    private final long firstSeq;
    private long lastSentSeq;
    private long lastAckSeq;
    private long lastCaptureAt = Long.MIN_VALUE;
    private long progressAt;
    private boolean captureNow;

    // stats, for the log line
    private long framesSent;
    private long bytesSent;
    private long stalls;

    public JointStreamPacer(long startMillis) {
        this.firstSeq = Math.max(1L, startMillis);
        this.lastSentSeq = firstSeq - 1L;
        this.lastAckSeq = firstSeq - 1L;
        this.progressAt = startMillis;
    }

    /** The next capture happens on the next frame, whatever the interval says (the view just opened). */
    public void captureSoon() {
        captureNow = true;
    }

    /** Whether to capture a frame now. */
    public boolean due(long nowMillis, long intervalMillis, int inFlight) {
        boolean timeUp = captureNow || lastCaptureAt == Long.MIN_VALUE || nowMillis < lastCaptureAt
                || nowMillis - lastCaptureAt >= intervalMillis;
        return timeUp && windowOpen(nowMillis, inFlight);
    }

    /** Fewer than {@code inFlight} frames unacknowledged, or the acks have stalled. */
    public boolean windowOpen(long nowMillis, int inFlight) {
        if (unacked() < Math.max(1, inFlight)) {
            return true;
        }
        return nowMillis < progressAt || nowMillis - progressAt >= STALL_MILLIS;
    }

    /** A frame was captured (whether or not it is sent yet); restarts the interval. */
    public void onCaptured(long nowMillis) {
        lastCaptureAt = nowMillis;
        captureNow = false;
    }

    /** Hands out the seq for a frame about to be sent. */
    public long nextSeq(long nowMillis) {
        if (unacked() > 0 && (nowMillis < progressAt || nowMillis - progressAt >= STALL_MILLIS)) {
            stalls++;
            progressAt = nowMillis; // one probe frame per stall period
        }
        lastSentSeq++;
        return lastSentSeq;
    }

    public void onSent(int bytes) {
        framesSent++;
        bytesSent += Math.max(0, bytes);
    }

    /** The partner showed frame {@code seq}. Anything outside this battle's sent range is ignored. */
    public void onAck(long seq, long nowMillis) {
        if (seq > lastAckSeq && seq <= lastSentSeq) {
            lastAckSeq = seq;
            progressAt = nowMillis;
        }
    }

    public long unacked() {
        return lastSentSeq - lastAckSeq;
    }

    public long lastSentSeq() {
        return lastSentSeq;
    }

    public long lastAckSeq() {
        return lastAckSeq;
    }

    public long framesSent() {
        return framesSent;
    }

    public long bytesSent() {
        return bytesSent;
    }

    public long stalls() {
        return stalls;
    }

    /** Frames the partner has shown this battle. */
    public long framesShown() {
        return lastAckSeq - (firstSeq - 1L);
    }
}
