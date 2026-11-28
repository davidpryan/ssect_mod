package coop.campaign;

/**
 * Archon track: where a fleet following its partner should steer. Pure, so the distances are
 * unit-tested without the game.
 *
 * <p>The follower closes to inside {@link #CLOSE_ENOUGH} of the partner and then lets go, so the
 * player can still steer within that ring (and stays inside the vanilla pull-in range for the
 * partner's fights). It aims at a point {@link #STAND_OFF} short of the partner rather than at the
 * partner itself, so the two fleets never sit on top of each other. A click or held mouse button
 * pauses following for {@link #YIELD_AFTER_CLICK} seconds, because the steering call it uses
 * overrides player input.
 */
public final class CoopFollowPartner {

    private CoopFollowPartner() {
    }

    /** Beyond this distance (campaign units) the follower steers toward the partner. */
    public static final float CLOSE_ENOUGH = 250f;

    /** The smallest follow distance the setting accepts. */
    public static final float MIN_DISTANCE = 100f;

    /** Parses the {@code coop.followDistance} setting; the default for anything unusable. */
    public static float parseDistance(String raw) {
        if (raw == null || raw.isBlank()) {
            return CLOSE_ENOUGH;
        }
        try {
            float v = Float.parseFloat(raw.trim());
            return Float.isNaN(v) || v < MIN_DISTANCE ? CLOSE_ENOUGH : Math.min(v, 2000f);
        } catch (NumberFormatException ex) {
            return CLOSE_ENOUGH;
        }
    }

    /** How far short of the partner the follower aims. */
    public static final float STAND_OFF = 120f;

    /** After the player clicks or holds the mouse, steering stays off this long (seconds). */
    public static final float YIELD_AFTER_CLICK = 2f;

    /** Seconds left before following resumes, given the mouse state this frame. */
    public static float yieldLeft(float before, float amount, boolean mouseDown) {
        if (mouseDown) {
            return YIELD_AFTER_CLICK;
        }
        return Math.max(0f, before - Math.max(0f, amount));
    }

    /**
     * The point to steer at, or null when the follower is already close enough (or the positions
     * are unusable).
     */
    public static float[] steerTarget(float selfX, float selfY, float partnerX, float partnerY) {
        return steerTarget(selfX, selfY, partnerX, partnerY, CLOSE_ENOUGH);
    }

    /** As above, with the player's own follow distance (the {@code coop.followDistance} setting). */
    public static float[] steerTarget(float selfX, float selfY, float partnerX, float partnerY,
                                      float closeEnough) {
        if (!finite(selfX) || !finite(selfY) || !finite(partnerX) || !finite(partnerY)) {
            return null;
        }
        float dx = partnerX - selfX;
        float dy = partnerY - selfY;
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        float ring = Float.isNaN(closeEnough) || closeEnough < MIN_DISTANCE ? CLOSE_ENOUGH : closeEnough;
        if (dist <= ring) {
            return null;
        }
        float standOff = Math.min(STAND_OFF, ring * 0.5f);
        float keep = (dist - standOff) / dist;
        return new float[] {selfX + dx * keep, selfY + dy * keep};
    }

    private static boolean finite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }
}
