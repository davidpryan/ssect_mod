package coop.joint;

import java.util.Locale;

/** How joint orders pay command points. Host policy {@code coop.joint.cp}. */
public enum JointCpMode {
    /** Joint orders are free ({@code createAssignment(..., false)}). Predictable first-test default. */
    FREE,
    /**
     * Vanilla's pools: an order to a partner ship spends the ally task manager's pool, an order to a
     * fighter ship spends the player pool. The engine fails a paid order silently on an empty pool, so
     * the result is read back and reported.
     */
    VANILLA_POOLS,
    /** A mod-side ledger ({@link JointCommandPoints}) with its own size and regeneration. */
    MOD_LEDGER;

    public static JointCpMode parse(String text, JointCpMode fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        try {
            return valueOf(text.trim().toUpperCase(Locale.ROOT).replace('-', '_'));
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }
}
