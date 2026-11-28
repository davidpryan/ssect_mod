package coop.joint;

/**
 * Whether the partner's tactical map is open, so the fighting machine streams
 * {@link JointWire#JOINT_TACTICAL} fast only while someone is looking. That machine is also sending
 * the Parsec or Steam Remote Play video, and a full stream (up to about 80 KB/s) is upload the
 * video could use.
 *
 * <p>The partner says so in a {@link JointWire#JOINT_ORDER} body, because that is the one message
 * the fighting machine reads during combat: {@code JV1|open} when the map opens and every
 * {@link #HEARTBEAT_MILLIS} while it stays open, {@code JV1|closed} when it closes. An older
 * fighter decodes the line as an unreadable order and skips it. A missed close or a dropped link
 * falls back to the idle rate after {@link #TIMEOUT_MILLIS}.
 *
 * <p>Pure, on a wall clock: combat time stands still while combat is paused, and that is when the
 * partner is most likely to be using the map.
 */
public final class JointMapWatch {

    public static final String TAG = "JV1";
    /** Partner side: how often an open map repeats {@code open}. */
    public static final long HEARTBEAT_MILLIS = 4_000L;
    /** Fighter side: an {@code open} older than this no longer counts. */
    public static final long TIMEOUT_MILLIS = 12_000L;
    /** Snapshot interval while the partner's map is open. */
    public static final long WATCHED_INTERVAL_MILLIS = 150L;
    /** Snapshot interval otherwise, so a map that opens without a word still fills within a second. */
    public static final long IDLE_INTERVAL_MILLIS = 1_000L;

    private boolean open;
    private long openSeenAt;

    public static String encode(boolean open) {
        return TAG + "|" + (open ? "open" : "closed");
    }

    /** TRUE or FALSE for a map-view line, null for anything else (an order). */
    public static Boolean decode(String body) {
        if (body == null || !body.startsWith(TAG + "|")) {
            return null;
        }
        String state = body.substring(TAG.length() + 1).trim();
        if (state.equals("open")) {
            return Boolean.TRUE;
        }
        if (state.equals("closed")) {
            return Boolean.FALSE;
        }
        return null;
    }

    /**
     * One signal from the partner.
     *
     * @return true when the map has just opened, so the caller sends a snapshot now rather than wait
     */
    public boolean onSignal(boolean nowOpen, long nowMillis) {
        boolean was = watching(nowMillis);
        open = nowOpen;
        if (nowOpen) {
            openSeenAt = nowMillis;
        }
        return nowOpen && !was;
    }

    public boolean watching(long nowMillis) {
        return open && nowMillis - openSeenAt <= TIMEOUT_MILLIS && nowMillis >= openSeenAt;
    }

    public long intervalMillis(long nowMillis) {
        return watching(nowMillis) ? WATCHED_INTERVAL_MILLIS : IDLE_INTERVAL_MILLIS;
    }

    /** Partner side: whether an open map is due to repeat itself. */
    public static boolean heartbeatDue(long lastSentMillis, long nowMillis) {
        return nowMillis - lastSentMillis >= HEARTBEAT_MILLIS || nowMillis < lastSentMillis;
    }
}
