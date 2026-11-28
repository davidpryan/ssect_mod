package coop.joint;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Fighting machine: holds the partner's latest {@link JointPilotInput} and turns it into the engine
 * custom data Cooperative Combat reads for that player's seat. The contract with the fork:
 *
 * <pre>
 * engine.getCustomData()["coop.remotePilot.p" + player] = Map {
 *   "actions"  : Set&lt;String&gt;  Cooperative Combat action names held now
 *   "aim"      : float[2]     world point to aim at (absent when the partner is not aiming)
 *   "atMillis" : Long         this machine's wall clock when the line arrived
 *   "seq"      : Long         the line's sequence number
 * }
 * </pre>
 *
 * The fork treats an action as held when its local key is down or the action is in that set, and
 * ignores the entry once {@code atMillis} is older than its own stale limit. This class also stops
 * publishing after {@link #STALE_MILLIS} without a line, so a dropped link lets go of the ship.
 *
 * <p>Only plain JDK types cross over, because the fork is a different mod jar.
 */
public final class JointRemotePilot {

    public static final String KEY_PREFIX = "coop.remotePilot.p";
    /** Written by the Cooperative Combat fork each frame: the combat id of the ship player N flies. */
    public static final String PILOT_SHIP_PREFIX = "coop.ccPilot.p";
    /** Which Cooperative Combat player the partner flies (2 unless the fighter has a third player). */
    public static final String KEY_PLAYER = "coop.joint.pilotPlayer";
    public static final int DEFAULT_PLAYER = 2;
    /** No line for this long and the partner is treated as having let go. */
    public static final long STALE_MILLIS = 300L;
    /** A sequence that goes backwards is a restarted partner, accepted after this much silence. */
    static final long RESTART_SILENCE_MILLIS = 1_000L;

    /** Screen aim (0..1 from the bottom left of the fighter's own view) to world coordinates. */
    public interface ScreenToWorld {
        float[] convert(float fractionX, float fractionY);
    }

    private JointPilotInput latest;
    private long receivedAt;
    private long accepted;
    private long rejected;

    /**
     * Takes a {@link JointWire#JOINT_ORDER} body.
     *
     * @return true if it was a pilot line (used or not), so the caller does not read it as an order
     */
    public boolean offer(String body, long nowMillis) {
        if (!JointPilotInput.isPilotLine(body)) {
            return false;
        }
        JointPilotInput input = JointPilotInput.decode(body);
        if (input == null) {
            rejected++;
            return true;
        }
        if (latest != null && input.seq() <= latest.seq() && nowMillis - receivedAt < RESTART_SILENCE_MILLIS) {
            rejected++;
            return true;
        }
        latest = input;
        receivedAt = nowMillis;
        accepted++;
        return true;
    }

    public JointPilotInput latest() {
        return latest;
    }

    /** Whether the partner is flying now (a fresh line arrived). */
    public boolean active(long nowMillis) {
        return latest != null && nowMillis - receivedAt <= STALE_MILLIS && nowMillis >= receivedAt;
    }

    /** The last frame the partner reported showing, for flow control; 0 if none. */
    public long ackSeq() {
        return latest == null ? 0L : latest.ackSeq();
    }

    public long acceptedCount() {
        return accepted;
    }

    public long rejectedCount() {
        return rejected;
    }

    /**
     * The custom-data value to publish now, or null to remove it (nothing fresh).
     *
     * @param screenToWorld converts a screen aim; may be null, which drops screen aims
     */
    public Map<String, Object> publishable(long nowMillis, ScreenToWorld screenToWorld) {
        if (!active(nowMillis)) {
            return null;
        }
        Map<String, Object> out = new HashMap<>();
        Set<String> actions = new LinkedHashSet<>(latest.actions());
        out.put("actions", actions);
        out.put("atMillis", receivedAt);
        out.put("seq", latest.seq());
        float[] aim = null;
        if (latest.aimKind() == JointPilotInput.AIM_WORLD) {
            aim = new float[]{latest.aimX(), latest.aimY()};
        } else if (latest.aimKind() == JointPilotInput.AIM_SCREEN && screenToWorld != null) {
            try {
                aim = screenToWorld.convert(latest.aimX(), latest.aimY());
            } catch (RuntimeException ex) {
                aim = null;
            }
        }
        if (aim != null && aim.length >= 2 && Float.isFinite(aim[0]) && Float.isFinite(aim[1])) {
            out.put("aim", new float[]{aim[0], aim[1]});
        }
        return out;
    }

    /** The custom-data key where the fork names the ship one Cooperative Combat player flies. */
    public static String pilotShipKey(int player) {
        return PILOT_SHIP_PREFIX + player;
    }

    /** The custom-data key for one Cooperative Combat player. */
    public static String key(int player) {
        return KEY_PREFIX + player;
    }

    /** The player the partner flies, from {@value #KEY_PLAYER} (2 or 3), else {@value #DEFAULT_PLAYER}. */
    public static int player(Map<String, String> settings) {
        String text = settings == null ? null : settings.get(KEY_PLAYER);
        if (text == null) {
            return DEFAULT_PLAYER;
        }
        try {
            int p = Integer.parseInt(text.trim());
            return p == 2 || p == 3 ? p : DEFAULT_PLAYER;
        } catch (NumberFormatException ex) {
            return DEFAULT_PLAYER;
        }
    }

    /**
     * A point on the fighter's view as 0..1 fractions from the bottom left, in world coordinates.
     * Pure; the combat plugin passes the viewport's lower-left corner and visible size.
     */
    public static float[] screenFractionToWorld(float fx, float fy, float llx, float lly, float visibleW,
                                                float visibleH) {
        return new float[]{llx + fx * visibleW, lly + fy * visibleH};
    }
}
