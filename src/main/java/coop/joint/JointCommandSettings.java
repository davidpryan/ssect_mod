package coop.joint;

import java.util.Locale;
import java.util.Map;

/**
 * Every joint-command knob, parsed from option text. Host policy keys live under
 * {@code coop.joint.*}; the main mod registers them in {@code CoopOptionsRegistry} and hands their
 * effective values to {@link JointHooks#setSettingsSource}. Missing or malformed values fall back to
 * the defaults below, which keep joint command off.
 *
 * @param mode                who may order which ships
 * @param cpMode              how orders pay command points
 * @param ledgerMax           {@link JointCpMode#MOD_LEDGER} pool size
 * @param ledgerSecondsPerPoint seconds of unpaused combat per regenerated point
 * @param ledgerShared        one pool for both players ({@code true}) or one each
 * @param maxOrdersPerSecond  per-seat spam guard; the doctrine is exempt
 * @param transferRule        transfer of command into a partner ship
 * @param sharedFullRetreat   the fighter's full retreat also retreats the partner's ships
 * @param quietAllyAdmiral    silence the allied admiral once the partner gives an order
 * @param remoteMap           stream the tactical snapshot so the partner's own machine can draw a map
 */
public record JointCommandSettings(JointCommandMode mode, JointCpMode cpMode, int ledgerMax,
                                   float ledgerSecondsPerPoint, boolean ledgerShared,
                                   int maxOrdersPerSecond, JointTransferRule transferRule,
                                   boolean sharedFullRetreat, boolean quietAllyAdmiral,
                                   boolean remoteMap) {

    public static final String KEY_MODE = "coop.joint.mode";
    public static final String KEY_CP = "coop.joint.cp";
    public static final String KEY_LEDGER_MAX = "coop.joint.ledgerMax";
    public static final String KEY_LEDGER_SECONDS = "coop.joint.ledgerSecondsPerPoint";
    public static final String KEY_LEDGER_SHARED = "coop.joint.ledgerShared";
    public static final String KEY_MAX_ORDERS = "coop.joint.maxOrdersPerSecond";
    public static final String KEY_TRANSFER = "coop.joint.transferIntoPartner";
    public static final String KEY_SHARED_RETREAT = "coop.joint.sharedFullRetreat";
    public static final String KEY_QUIET_ADMIRAL = "coop.joint.quietAllyAdmiral";
    public static final String KEY_REMOTE_MAP = "coop.joint.remoteMap";

    public static final JointCommandSettings DEFAULTS = new JointCommandSettings(JointCommandMode.OFF,
            JointCpMode.FREE, 6, 20f, true, 4, JointTransferRule.WARN, false, false, false);

    public JointCommandSettings {
        mode = mode == null ? JointCommandMode.OFF : mode;
        cpMode = cpMode == null ? JointCpMode.FREE : cpMode;
        ledgerMax = Math.max(0, Math.min(99, ledgerMax));
        ledgerSecondsPerPoint = Float.isFinite(ledgerSecondsPerPoint) && ledgerSecondsPerPoint > 0f
                ? ledgerSecondsPerPoint : 20f;
        maxOrdersPerSecond = Math.max(1, Math.min(60, maxOrdersPerSecond));
        transferRule = transferRule == null ? JointTransferRule.WARN : transferRule;
    }

    public boolean enabled() {
        return mode != JointCommandMode.OFF;
    }

    /** Parses option text; {@code values} may be {@code null} or partial. */
    public static JointCommandSettings fromMap(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return DEFAULTS;
        }
        JointCommandSettings d = DEFAULTS;
        return new JointCommandSettings(
                JointCommandMode.parse(values.get(KEY_MODE), d.mode()),
                JointCpMode.parse(values.get(KEY_CP), d.cpMode()),
                parseInt(values.get(KEY_LEDGER_MAX), d.ledgerMax()),
                parseFloat(values.get(KEY_LEDGER_SECONDS), d.ledgerSecondsPerPoint()),
                parseBool(values.get(KEY_LEDGER_SHARED), d.ledgerShared()),
                parseInt(values.get(KEY_MAX_ORDERS), d.maxOrdersPerSecond()),
                JointTransferRule.parse(values.get(KEY_TRANSFER), d.transferRule()),
                parseBool(values.get(KEY_SHARED_RETREAT), d.sharedFullRetreat()),
                parseBool(values.get(KEY_QUIET_ADMIRAL), d.quietAllyAdmiral()),
                parseBool(values.get(KEY_REMOTE_MAP), d.remoteMap()));
    }

    static int parseInt(String text, int fallback) {
        if (text == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    static float parseFloat(String text, float fallback) {
        if (text == null) {
            return fallback;
        }
        try {
            float value = Float.parseFloat(text.trim());
            return Float.isFinite(value) ? value : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    static boolean parseBool(String text, boolean fallback) {
        if (text == null) {
            return fallback;
        }
        String normal = text.trim().toLowerCase(Locale.ROOT);
        if (normal.equals("true") || normal.equals("on") || normal.equals("yes") || normal.equals("1")) {
            return true;
        }
        if (normal.equals("false") || normal.equals("off") || normal.equals("no") || normal.equals("0")) {
            return false;
        }
        return fallback;
    }
}
