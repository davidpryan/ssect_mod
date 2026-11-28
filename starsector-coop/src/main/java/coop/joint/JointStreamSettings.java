package coop.joint;

import java.util.Locale;
import java.util.Map;

/**
 * The fighting machine's battle-stream settings ({@code -Dcoop.joint.stream.*}, read through
 * {@link JointHooks#rawSettings}). The fighter's own upload is what the stream costs, so the fighter
 * chooses; the partner only says whether it is watching ({@link JointStreamWatch}).
 *
 * <p>A preset sets all four numbers at once and any single key overrides it:
 * <table>
 *   <caption>Presets</caption>
 *   <tr><th>{@value #KEY_PRESET}</th><th>width</th><th>fps</th><th>quality</th><th>about</th></tr>
 *   <tr><td>low</td><td>640</td><td>12</td><td>0.40</td><td>4 to 6 Mbit/s</td></tr>
 *   <tr><td>medium (default)</td><td>960</td><td>15</td><td>0.50</td><td>12 to 15 Mbit/s</td></tr>
 *   <tr><td>high</td><td>1280</td><td>20</td><td>0.60</td><td>25 to 35 Mbit/s</td></tr>
 * </table>
 * The medium numbers were measured on synthetic combat frames; the others are scaled from them.
 * Flow control ({@link JointStreamPacer}) lowers the frame rate by itself when the link cannot keep up.
 */
public record JointStreamSettings(boolean enabled, int width, int fps, float quality, int inFlight,
                                  boolean encodeThread, boolean pbo) {

    public static final String KEY_ENABLED = "coop.joint.stream";
    public static final String KEY_PRESET = "coop.joint.stream.preset";
    public static final String KEY_WIDTH = "coop.joint.stream.width";
    public static final String KEY_FPS = "coop.joint.stream.fps";
    public static final String KEY_QUALITY = "coop.joint.stream.quality";
    public static final String KEY_IN_FLIGHT = "coop.joint.stream.inFlight";
    public static final String KEY_THREAD = "coop.joint.stream.thread";
    public static final String KEY_PBO = "coop.joint.stream.pbo";

    public static final int MIN_WIDTH = 320;
    public static final int MAX_WIDTH = 1920;
    public static final int MIN_FPS = 2;
    public static final int MAX_FPS = 30;
    public static final float MIN_QUALITY = 0.1f;
    public static final float MAX_QUALITY = 0.95f;
    public static final int MAX_IN_FLIGHT = 4;

    public static final JointStreamSettings LOW = new JointStreamSettings(true, 640, 12, 0.40f, 2, false, false);
    public static final JointStreamSettings MEDIUM = new JointStreamSettings(true, 960, 15, 0.50f, 2, false, false);
    public static final JointStreamSettings HIGH = new JointStreamSettings(true, 1280, 20, 0.60f, 2, false, false);
    public static final JointStreamSettings DEFAULTS = MEDIUM;

    public JointStreamSettings {
        width = clamp(width, MIN_WIDTH, MAX_WIDTH) & ~1;
        fps = clamp(fps, MIN_FPS, MAX_FPS);
        quality = Float.isFinite(quality) ? Math.max(MIN_QUALITY, Math.min(MAX_QUALITY, quality)) : MEDIUM_QUALITY;
        inFlight = clamp(inFlight, 1, MAX_IN_FLIGHT);
    }

    private static final float MEDIUM_QUALITY = 0.50f;

    /** Milliseconds between captures at this frame rate. */
    public long intervalMillis() {
        return Math.max(1L, Math.round(1000.0 / fps));
    }

    public static JointStreamSettings fromMap(Map<String, String> values) {
        if (values == null) {
            return DEFAULTS;
        }
        JointStreamSettings base = preset(values.get(KEY_PRESET));
        return new JointStreamSettings(
                bool(values.get(KEY_ENABLED), true),
                integer(values.get(KEY_WIDTH), base.width()),
                integer(values.get(KEY_FPS), base.fps()),
                decimal(values.get(KEY_QUALITY), base.quality()),
                integer(values.get(KEY_IN_FLIGHT), base.inFlight()),
                bool(values.get(KEY_THREAD), false),
                bool(values.get(KEY_PBO), false));
    }

    /** low, medium or high (any case); anything else is medium. */
    public static JointStreamSettings preset(String name) {
        if (name == null) {
            return DEFAULTS;
        }
        return switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "low" -> LOW;
            case "high" -> HIGH;
            default -> MEDIUM;
        };
    }

    /** Capture size for a source of this shape: {@link #width} wide (never wider than the source), even. */
    public int[] captureSize(int sourceWidth, int sourceHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0) {
            return new int[]{0, 0};
        }
        int w = Math.min(width, sourceWidth) & ~1;
        int h = (int) Math.round((double) sourceHeight * w / sourceWidth) & ~1;
        return new int[]{Math.max(2, w), Math.max(2, h)};
    }

    /** One line for the log. */
    public String describe() {
        return width + " wide, " + fps + " fps, quality " + String.format(Locale.ROOT, "%.2f", quality)
                + ", " + inFlight + " in flight" + (encodeThread ? ", encode thread" : "") + (pbo ? ", PBO" : "");
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static boolean bool(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String v = raw.trim().toLowerCase(Locale.ROOT);
        if (v.equals("true") || v.equals("on") || v.equals("yes") || v.equals("1")) {
            return true;
        }
        if (v.equals("false") || v.equals("off") || v.equals("no") || v.equals("0")) {
            return false;
        }
        return fallback;
    }

    private static int integer(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static float decimal(String raw, float fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            float v = Float.parseFloat(raw.trim());
            return Float.isFinite(v) ? v : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
