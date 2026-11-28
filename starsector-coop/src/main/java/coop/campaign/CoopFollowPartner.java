package coop.campaign;

/**
 * Archon track: the Follow Partner settings and limits. The steering itself is
 * {@link CoopFollowSteering}.
 */
public final class CoopFollowPartner {

    private CoopFollowPartner() {
    }

    /**
     * The default follow ring (campaign units): with the partner stopped, the follower is steered only
     * from outside it; the station behind a moving partner is half of it.
     */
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

    /** After the player clicks or holds the mouse, steering stays off this long (seconds). */
    public static final float YIELD_AFTER_CLICK = 2f;
}
