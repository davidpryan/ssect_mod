package coop.joint;

/**
 * Whether the partner's battle view is open, so the fighting machine streams
 * {@link JointWire#JOINT_VIEW} only while someone is looking: a full view is 100 to 800 KB/s.
 *
 * <p>The partner says so in a {@link JointWire#JOINT_ORDER} body, as {@link JointMapWatch} does for
 * the map: {@code JW1|open} when the view opens and every {@link #HEARTBEAT_MILLIS} while it stays
 * open, {@code JW1|closed} when it closes. A fighter without the battle view reads the line as an
 * unreadable order and skips it. A missed close or a dropped link stops the stream after
 * {@link #TIMEOUT_MILLIS}. Pure, on a wall clock.
 */
public final class JointViewWatch {

    public static final String TAG = "JW1";
    public static final long HEARTBEAT_MILLIS = 2_000L;
    public static final long TIMEOUT_MILLIS = 6_000L;
    /** Frames per second unless {@value #KEY_RATE} says otherwise. */
    public static final int DEFAULT_RATE = 20;
    public static final int MIN_RATE = 5;
    public static final int MAX_RATE = 30;
    /** Host setting: frames per second for the partner's battle view. */
    public static final String KEY_RATE = "coop.joint.viewRate";

    private boolean open;
    private long openSeenAt;

    public static String encode(boolean open) {
        return TAG + "|" + (open ? "open" : "closed");
    }

    /** TRUE or FALSE for a view line, null for anything else. */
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

    /** @return true when the view has just opened, so every definition goes out again */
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

    /** Partner side: whether an open view is due to repeat itself. */
    public static boolean heartbeatDue(long lastSentMillis, long nowMillis) {
        return nowMillis - lastSentMillis >= HEARTBEAT_MILLIS || nowMillis < lastSentMillis;
    }

    /** Milliseconds between frames for a {@value #KEY_RATE} setting (frames per second). */
    public static long intervalMillis(java.util.Map<String, String> settings) {
        int rate = DEFAULT_RATE;
        String text = settings == null ? null : settings.get(KEY_RATE);
        if (text != null) {
            try {
                rate = Integer.parseInt(text.trim());
            } catch (NumberFormatException ex) {
                rate = DEFAULT_RATE;
            }
        }
        rate = Math.max(MIN_RATE, Math.min(MAX_RATE, rate));
        return Math.round(1000.0 / rate);
    }
}
