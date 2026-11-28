package coop.joint;

import java.util.Locale;

/**
 * Whether the partner may steer this player's fleet on the campaign map. A client preference
 * ({@code coop.joint.steering}), never a host policy: each player decides for their own fleet.
 */
public enum JointSteeringConsent {
    /** Refuse every request except stop and hold. */
    NEVER,
    /** Show the request and wait for a yes. Default. */
    ASK,
    /** Carry requests out at once. */
    ALWAYS;

    public static final String KEY = "coop.joint.steering";

    public static JointSteeringConsent parse(String text, JointSteeringConsent fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        try {
            return valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }
}
