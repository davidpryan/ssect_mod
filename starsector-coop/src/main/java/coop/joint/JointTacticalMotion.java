package coop.joint;

import java.util.HashMap;
import java.util.Map;

/**
 * Where the partner's tactical map draws each ship between snapshots. The fighting machine sends a
 * snapshot every 150 ms while the map is open; drawn as received, every ship hopped six or seven
 * times a second and showed where it was a snapshot ago. Here each ship moves on from its last
 * reported position at the speed and turn rate its last two reports imply, for at most
 * {@link #EXTRAPOLATE_CAP_SECONDS}, and when the next report lands, the gap between where the ship was
 * drawn and where it really is closes over {@link #BLEND_SECONDS} instead of in one jump.
 *
 * <p>Speed is measured on the battle's own clock ({@link JointTacticalSnapshot#elapsedMillis()}, which
 * stops while combat is paused), so a paused battle reports zero speed and nothing drifts. The
 * extrapolation runs on the partner's local clock, at the battle's pace as learned from arrivals
 * ({@link #battleRate()}): one battle second a second normally, more if combat is sped up.
 *
 * <p>Pure: no engine types, unit-tested on its own.
 */
public final class JointTacticalMotion {

    /** Longest a ship is moved past its last report: two snapshot intervals. */
    public static final float EXTRAPOLATE_CAP_SECONDS = 0.3f;
    /** How long the correction at a new report takes to close. */
    public static final float BLEND_SECONDS = 0.12f;
    /** Speeds are only taken from two reports at most this far apart on the battle clock. */
    static final float MAX_VELOCITY_GAP_SECONDS = 1f;
    /** A correction this large (world units) is a jump, not drift: drawn at once. */
    static final float SNAP_DISTANCE = 600f;
    /** Share of each new pace reading taken into {@link #battleRate()}: about a second of memory at 150 ms. */
    static final float RATE_SMOOTHING = 0.2f;
    /** Arrivals closer than this (a burst after a stall) or further apart say nothing about pace. */
    static final float MIN_RATE_GAP_SECONDS = 0.05f;
    static final float MAX_RATE = 4f;
    static final float MIN_RATE = 0.25f;

    private record Track(float x, float y, float facing, float vx, float vy, float turn, float at,
                         float offX, float offY, float offFacing) {

        float[] shownAt(float now) {
            float since = Math.max(0f, now - at);
            float ahead = Math.min(since, EXTRAPOLATE_CAP_SECONDS);
            float blend = since >= BLEND_SECONDS ? 0f : 1f - since / BLEND_SECONDS;
            return new float[]{
                    x + vx * ahead + offX * blend,
                    y + vy * ahead + offY * blend,
                    wrapDegrees(facing + turn * ahead + offFacing * blend)};
        }
    }

    private Map<String, Track> tracks = new HashMap<>();
    private String battleId;
    private long lastElapsedMillis;
    private float lastAcceptedAt;
    /** Battle seconds per local second; see {@link #battleRate()}. */
    private float battleRate = 1f;

    /** A snapshot the map accepted, at the partner's local time {@code now} in seconds. */
    public void accept(JointTacticalSnapshot snapshot, float now) {
        if (snapshot == null) {
            return;
        }
        boolean sameBattle = battleId != null && battleId.equals(snapshot.battleId());
        float battleDt = sameBattle ? (snapshot.elapsedMillis() - lastElapsedMillis) / 1000f : 0f;
        boolean speedsValid = battleDt > 0f && battleDt <= MAX_VELOCITY_GAP_SECONDS;
        if (!sameBattle) {
            battleRate = 1f;
        }
        float localDt = now - lastAcceptedAt;
        // A paused battle (no battle time passed) teaches nothing about its pace: the last pace stands.
        if (speedsValid && localDt >= MIN_RATE_GAP_SECONDS && localDt <= MAX_VELOCITY_GAP_SECONDS) {
            float sample = Math.max(MIN_RATE, Math.min(MAX_RATE, battleDt / localDt));
            battleRate += (sample - battleRate) * RATE_SMOOTHING;
        }
        Map<String, Track> next = new HashMap<>();
        for (JointRoster.Entry e : snapshot.ships()) {
            Track old = sameBattle ? tracks.get(e.key()) : null;
            float vx = 0f;
            float vy = 0f;
            float turn = 0f;
            float offX = 0f;
            float offY = 0f;
            float offFacing = 0f;
            if (old != null) {
                if (speedsValid) {
                    float perLocalSecond = battleRate / battleDt;
                    vx = (e.x() - old.x()) * perLocalSecond;
                    vy = (e.y() - old.y()) * perLocalSecond;
                    turn = wrapDegrees(e.facing() - old.facing()) * perLocalSecond;
                }
                float[] shown = old.shownAt(now);
                float dx = shown[0] - e.x();
                float dy = shown[1] - e.y();
                if (dx * dx + dy * dy < SNAP_DISTANCE * SNAP_DISTANCE) {
                    offX = dx;
                    offY = dy;
                    offFacing = wrapDegrees(shown[2] - e.facing());
                }
            }
            next.put(e.key(), new Track(e.x(), e.y(), e.facing(), vx, vy, turn, now, offX, offY, offFacing));
        }
        tracks = next;
        battleId = snapshot.battleId();
        lastElapsedMillis = snapshot.elapsedMillis();
        lastAcceptedAt = now;
    }

    /**
     * Battle seconds that pass per second on the partner's clock, smoothed over about a second of
     * arrivals: 1 at normal speed, 2 or 3 while the fighting player speeds combat up.
     */
    public float battleRate() {
        return battleRate;
    }

    /**
     * {@code {x, y, facing}} to draw {@code entry} at local time {@code now}; the reported values for
     * a ship this has no track for.
     */
    public float[] shown(JointRoster.Entry entry, float now) {
        Track track = tracks.get(entry.key());
        if (track == null) {
            return new float[]{entry.x(), entry.y(), entry.facing()};
        }
        return track.shownAt(now);
    }

    static float wrapDegrees(float degrees) {
        float d = degrees % 360f;
        if (d > 180f) {
            d -= 360f;
        } else if (d <= -180f) {
            d += 360f;
        }
        return d;
    }
}
