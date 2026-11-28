package coop.joint;

import java.util.Locale;

/**
 * What happens when the fighting player transfers command into one of the partner's ships (only
 * possible if a partner ship ever becomes orderable from the war room). Host policy
 * {@code coop.joint.transferIntoPartner}.
 */
public enum JointTransferRule {
    /** Allowed silently. */
    ALLOW,
    /** Allowed, with a combat message and a log line. Default: the revert below is unverified. */
    WARN,
    /** Switched back to the fighter's previous ship with {@code setPlayerShipExternal}. Unverified. */
    BLOCK;

    public static JointTransferRule parse(String text, JointTransferRule fallback) {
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
