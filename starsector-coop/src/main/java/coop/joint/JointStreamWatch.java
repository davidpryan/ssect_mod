package coop.joint;

/**
 * Whether the partner's battle stream ("Watch and fly") is open, and the last frame it showed. The
 * fighting machine captures and sends {@link JointWire#JOINT_FRAME} only while it is.
 *
 * <p>The partner says so inside {@link JointWire#JOINT_ORDER}, the one message the fighting machine
 * reads mid-combat, as {@link JointMapWatch}'s {@code JV1} does: {@code JS1|open|<ackSeq>} when the
 * view opens, after every frame it shows (at most {@link #MAX_ACKS_PER_SECOND} a second) and every
 * {@link #HEARTBEAT_MILLIS} while it stays open; {@code JS1|closed} when it closes. {@code ackSeq}
 * is the newest frame seq it has shown, or 0. {@link JointHooks#offerRemoteOrder} routes these lines
 * to their own queue. A missed close or a dropped link stops the stream after
 * {@link #TIMEOUT_MILLIS}: video is the most expensive thing the link carries, so it gives up fast.
 *
 * <p>Pure, on a wall clock: combat time stands still while combat is paused, and the stream keeps
 * running then.
 */
public final class JointStreamWatch {

    public static final String TAG = "JS1";
    /** Partner side: how often an open view repeats itself with no new frame to ack. */
    public static final long HEARTBEAT_MILLIS = 1_000L;
    /** Fighter side: an {@code open} older than this no longer counts. */
    public static final long TIMEOUT_MILLIS = 3_500L;
    /** Partner side: acks are rate-limited so a fast stream costs at most this many orders a second. */
    public static final int MAX_ACKS_PER_SECOND = 30;

    /** One decoded line. */
    public record Signal(boolean open, long ackSeq) {
    }

    private boolean open;
    private long openSeenAt;
    private long ackSeq;

    public static String encodeOpen(long ackSeq) {
        return TAG + "|open|" + Math.max(0L, ackSeq);
    }

    public static String encodeClosed() {
        return TAG + "|closed";
    }

    /** Cheap test for the router: is this a stream line at all (well formed or not)? */
    public static boolean isLine(String body) {
        return body != null && body.startsWith(TAG + "|");
    }

    /** The signal in a stream line, or null for anything else or anything malformed. */
    public static Signal decode(String body) {
        if (!isLine(body)) {
            return null;
        }
        String[] parts = body.trim().split("\\|", -1);
        if (parts.length == 2 && parts[1].equals("closed")) {
            return new Signal(false, 0L);
        }
        if (parts.length == 3 && parts[1].equals("open")) {
            try {
                long seq = Long.parseLong(parts[2]);
                return seq < 0L ? null : new Signal(true, seq);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    /**
     * One signal from the partner.
     *
     * @return true when the view has just opened, so the caller sends a frame now rather than wait
     */
    public boolean onSignal(Signal signal, long nowMillis) {
        if (signal == null) {
            return false;
        }
        boolean was = watching(nowMillis);
        open = signal.open();
        if (signal.open()) {
            openSeenAt = nowMillis;
            ackSeq = Math.max(ackSeq, signal.ackSeq());
        }
        return signal.open() && !was;
    }

    public boolean watching(long nowMillis) {
        return open && nowMillis >= openSeenAt && nowMillis - openSeenAt <= TIMEOUT_MILLIS;
    }

    /** The newest frame seq the partner has said it showed. */
    public long ackSeq() {
        return ackSeq;
    }

    /** Partner side: whether an open view is due to repeat itself. */
    public static boolean heartbeatDue(long lastSentMillis, long nowMillis) {
        return nowMillis - lastSentMillis >= HEARTBEAT_MILLIS || nowMillis < lastSentMillis;
    }

    /** Partner side: whether a new ack may go out now (rate limit). */
    public static boolean ackAllowed(long lastSentMillis, long nowMillis) {
        return nowMillis - lastSentMillis >= 1000L / MAX_ACKS_PER_SECOND || nowMillis < lastSentMillis;
    }
}
