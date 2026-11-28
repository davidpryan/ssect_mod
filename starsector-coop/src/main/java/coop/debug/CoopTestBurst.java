package coop.debug;

import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The test runner's burst capture, for measuring jerkiness: for a few seconds, one trace row for
 * every frame this game draws, and a small picture of the frame every few frames (about 15 a
 * second). The runner saves both into the report: the pictures to look at, the rows to measure.
 *
 * <p>A row holds the frame's number, when it was drawn ({@link System#nanoTime}, in ms from the
 * burst's start) and how long since the frame before, then whatever the code drawing that frame
 * {@link #note noted}: this game's own fleet and camera, the partner's mirror fleet as placed this
 * frame with the newest sample it was placed from, the battle view's camera and picture clock.
 * Anything may call {@link #note}; it is one field read when no burst runs.
 *
 * <p>Everything here runs on the game's one thread: the bridge answers in a frame's advance and
 * the rows close in a render hook ({@link CoopTestScreenshotHook} on the campaign, which also draws
 * the battle view, and {@link CoopTestHarnessCombatPlugin} in a battle). A picture costs the frame
 * it is taken in a few milliseconds; rows mark those frames, so a measurement can leave them out.
 */
public final class CoopTestBurst {

    public static final double DEFAULT_SECONDS = 4d;
    public static final double MAX_SECONDS = 15d;
    public static final double DEFAULT_SHOT_FPS = 15d;
    public static final double MAX_SHOT_FPS = 30d;
    public static final int DEFAULT_WIDTH = 640;
    public static final float DEFAULT_QUALITY = 0.6f;
    /** Rows kept per burst: 15 s at 260 fps. */
    static final int MAX_ROWS = 4_000;
    /** Pictures kept per burst: 15 s at 16 a second. */
    static final int MAX_SHOTS = 240;
    /** Distinct values one row takes; more are dropped (a runaway caller must not grow a row). */
    static final int MAX_NOTES_PER_ROW = 64;
    /** Pictures handed over per {@code burstget} call, so one reply stays a few hundred KB. */
    static final int MAX_SHOTS_PER_FETCH = 8;
    /** Rows handed over per {@code burstget} call. */
    static final int MAX_ROWS_PER_FETCH = 1_000;
    /** Events kept per burst. */
    static final int MAX_EVENTS = 6_000;
    /** Events handed over per {@code burstget} call. */
    static final int MAX_EVENTS_PER_FETCH = 2_000;
    /** After this many failed pictures the burst goes on with rows only. */
    static final int MAX_SHOT_FAILURES = 3;

    /** One drawn frame. {@code tMs}: from the burst's start; {@code dtMs}: since the frame before (0 first). */
    record Row(int frame, double tMs, double dtMs, String where, boolean shot, Map<String, Double> values) {
    }

    /** One thing that happened between frames (a snapshot in or out), during frame {@code frame}. */
    record Event(String kind, int frame, double tMs, Map<String, Double> values) {
    }

    /** One picture, taken in frame {@code frame}. */
    record Shot(int n, int frame, double tMs, int width, int height, byte[] jpeg) {
    }

    /** Takes one picture of the frame being drawn; GL thread. Tests pass a fake. */
    interface Camera {
        CoopTestScreenshot.Grabbed take(int width, float quality);
    }

    private static volatile boolean recording;
    private static String label = "";
    private static long startNanos;
    private static long endNanos;
    private static long shotEveryNanos;
    private static long nextShotNanos;
    private static long lastFrameNanos;
    private static int width = DEFAULT_WIDTH;
    private static float quality = DEFAULT_QUALITY;
    private static int frameNo;
    private static int burstNo;
    private static boolean done;
    private static int shotFailures;
    private static String shotFailure = "";
    private static String lastWhere = "";
    private static Map<String, Double> pending = new LinkedHashMap<>();
    private static final List<Row> rows = new ArrayList<>();
    private static final List<Shot> shots = new ArrayList<>();
    private static final List<Event> events = new ArrayList<>();

    private CoopTestBurst() {
    }

    /** True while a burst records; one field read, for callers that have to work out a value first. */
    public static boolean recording() {
        return recording;
    }

    /** A value for the row of the frame being drawn now. Free when no burst runs. Game thread only. */
    public static void note(String key, double value) {
        if (!recording || key == null) {
            return;
        }
        if (pending.size() < MAX_NOTES_PER_ROW || pending.containsKey(key)) {
            pending.put(key, value);
        }
    }

    /** Adds to a value for this frame's row (a count of samples that arrived, say). */
    public static void add(String key, double amount) {
        if (!recording || key == null) {
            return;
        }
        Double was = pending.get(key);
        note(key, (was == null ? 0d : was) + amount);
    }

    /**
     * One event row: {@code kind} and name/value pairs (numbers; booleans as 1/0), stamped now and
     * with the frame being drawn. Free when no burst runs. Game thread only.
     */
    public static void event(String kind, Object... namesAndValues) {
        if (!recording || kind == null) {
            return;
        }
        eventAt(kind, System.nanoTime(), namesAndValues);
    }

    static synchronized void eventAt(String kind, long nowNanos, Object... namesAndValues) {
        if (!recording || events.size() >= MAX_EVENTS) {
            return;
        }
        Map<String, Double> values = new LinkedHashMap<>();
        for (int i = 0; i + 1 < namesAndValues.length && values.size() < MAX_NOTES_PER_ROW; i += 2) {
            Object v = namesAndValues[i + 1];
            double d = v instanceof Number n ? n.doubleValue() : v instanceof Boolean b ? (b ? 1d : 0d) : Double.NaN;
            values.put(String.valueOf(namesAndValues[i]), d);
        }
        events.add(new Event(kind, frameNo, ms(nowNanos - startNanos), values));
    }

    /**
     * Starts a burst, dropping any earlier one. {@code shotFps} 0 records rows only.
     *
     * @throws IllegalArgumentException for a length, rate, width or quality out of range
     */
    static synchronized JSONObject start(String name, double seconds, double shotFps, int shotWidth,
                                         double shotQuality, long nowNanos) throws JSONException {
        if (!(seconds > 0d && seconds <= MAX_SECONDS)) {
            throw new IllegalArgumentException("seconds must be over 0 and at most " + (int) MAX_SECONDS + ", got "
                    + seconds);
        }
        if (!(shotFps >= 0d && shotFps <= MAX_SHOT_FPS)) {
            throw new IllegalArgumentException("fps must be 0.." + (int) MAX_SHOT_FPS + ", got " + shotFps);
        }
        if (!(shotQuality > 0d && shotQuality <= 1d)) {
            throw new IllegalArgumentException("quality must be over 0 and at most 1, got " + shotQuality);
        }
        reset();
        label = CoopTestScreenshot.cleanLabel(name);
        burstNo++;
        width = CoopTestScreenshot.clampWidth(shotWidth);
        quality = CoopTestScreenshot.clampQuality((float) shotQuality);
        startNanos = nowNanos;
        endNanos = nowNanos + Math.round(seconds * 1e9);
        shotEveryNanos = shotFps <= 0d ? 0L : Math.round(1e9 / shotFps);
        nextShotNanos = nowNanos;
        lastFrameNanos = Long.MIN_VALUE;
        recording = true;
        CoopLog.info(CoopTestBurst.class, "Coop test burst " + burstNo + (label.isEmpty() ? "" : " (" + label + ")")
                + ": " + seconds + " s, " + (shotFps <= 0d ? "rows only" : shotFps + " pictures a second at " + width
                + " px"));
        return status();
    }

    /** Stops a running burst early and keeps what it has. */
    static synchronized JSONObject stop() throws JSONException {
        if (recording) {
            finish("stopped by the runner");
        }
        return status();
    }

    /** Empties everything (a test's clean start, or the next burst). */
    static synchronized void reset() {
        recording = false;
        done = false;
        label = "";
        frameNo = 0;
        shotFailures = 0;
        shotFailure = "";
        lastWhere = "";
        pending = new LinkedHashMap<>();
        rows.clear();
        shots.clear();
        events.clear();
    }

    /** Once per drawn frame, from the topmost render hook. Free when no burst runs. */
    static void frame(String where) {
        if (!recording) {
            return;
        }
        frame(where, System.nanoTime(), CoopTestBurst::grab);
    }

    /** Closes this frame's row and takes its picture when one is due. Pure but for {@code camera}. */
    static synchronized void frame(String where, long nowNanos, Camera camera) {
        if (!recording) {
            return;
        }
        boolean shot = false;
        if (shotEveryNanos > 0L && nowNanos >= nextShotNanos && shots.size() < MAX_SHOTS
                && shotFailures < MAX_SHOT_FAILURES) {
            // Next due time counts from the due time, not from now, so the rate holds over the burst;
            // a frame that came very late does not owe a run of catch-up pictures.
            nextShotNanos = Math.max(nextShotNanos + shotEveryNanos, nowNanos + shotEveryNanos / 2);
            try {
                CoopTestScreenshot.Grabbed g = camera.take(width, quality);
                if (g != null) {
                    shots.add(new Shot(shots.size() + 1, frameNo, ms(nowNanos - startNanos), g.width(), g.height(),
                            g.jpeg()));
                    shot = true;
                }
            } catch (RuntimeException | LinkageError ex) {
                shotFailures++;
                shotFailure = ex instanceof CoopTestScreenshot.GrabFailed ? ex.getMessage()
                        : "the capture threw " + ex.getClass().getSimpleName();
                if (shotFailures == MAX_SHOT_FAILURES) {
                    CoopLog.warn(CoopTestBurst.class, "Coop test burst pictures stopped after " + shotFailures
                            + " failures (" + shotFailure + "); the rows go on");
                }
            }
        }
        double dt = lastFrameNanos == Long.MIN_VALUE ? 0d : ms(nowNanos - lastFrameNanos);
        if (rows.size() < MAX_ROWS) {
            rows.add(new Row(frameNo, ms(nowNanos - startNanos), dt, where == null ? "" : where, shot, pending));
        }
        pending = new LinkedHashMap<>();
        lastWhere = where == null ? "" : where;
        lastFrameNanos = nowNanos;
        frameNo++;
        if (nowNanos >= endNanos || rows.size() >= MAX_ROWS) {
            finish(rows.size() >= MAX_ROWS ? "row limit" : "time");
        }
    }

    private static void finish(String why) {
        recording = false;
        done = true;
        pending = new LinkedHashMap<>();
        try {
            CoopTestScreenshot.releaseBuffers();
        } catch (RuntimeException | LinkageError ignored) {
            // only framebuffers; the next grab rebuilds them
        }
        CoopLog.info(CoopTestBurst.class, "Coop test burst " + burstNo + " done (" + why + "): " + rows.size()
                + " frames, " + shots.size() + " pictures" + (shotFailure.isEmpty() ? "" : "; pictures: " + shotFailure));
    }

    private static CoopTestScreenshot.Grabbed grab(int width, float quality) {
        return CoopTestScreenshot.grabFrame(width, quality, System.currentTimeMillis(), true);
    }

    /** Where the burst is, without its rows or pictures. */
    static synchronized JSONObject status() throws JSONException {
        JSONObject out = new JSONObject();
        out.put("burst", burstNo);
        out.put("label", label);
        out.put("state", recording ? "recording" : done ? "done" : "idle");
        out.put("rows", rows.size());
        out.put("shots", shots.size());
        out.put("events", events.size());
        out.put("where", lastWhere);
        out.put("width", width);
        if (!shotFailure.isEmpty()) {
            out.put("shotFailure", shotFailure);
        }
        return out;
    }

    /**
     * Rows from {@code rowFrom} and pictures from {@code shotFrom} (both 0-based), a page at a time:
     * the runner asks again from where the last answer stopped until it has them all.
     */
    static synchronized JSONObject fetch(int rowFrom, int shotFrom, int maxShots, int eventFrom)
            throws JSONException {
        JSONObject out = status();
        JSONArray eventArray = new JSONArray();
        int ev = Math.max(0, eventFrom);
        int eventEnd = Math.min(events.size(), ev + MAX_EVENTS_PER_FETCH);
        for (int i = ev; i < eventEnd; i++) {
            Event e = events.get(i);
            JSONObject o = new JSONObject();
            o.put("kind", e.kind());
            o.put("frame", e.frame());
            o.put("tMs", round3(e.tMs()));
            o.put("v", values(e.values()));
            eventArray.put(o);
        }
        out.put("eventFrom", ev);
        out.put("eventList", eventArray);
        JSONArray rowArray = new JSONArray();
        int r = Math.max(0, rowFrom);
        int rowEnd = Math.min(rows.size(), r + MAX_ROWS_PER_FETCH);
        for (int i = r; i < rowEnd; i++) {
            Row row = rows.get(i);
            JSONObject o = new JSONObject();
            o.put("frame", row.frame());
            o.put("tMs", round3(row.tMs()));
            o.put("dtMs", round3(row.dtMs()));
            o.put("where", row.where());
            if (row.shot()) {
                o.put("shot", true);
            }
            o.put("v", values(row.values()));
            rowArray.put(o);
        }
        out.put("rowFrom", r);
        out.put("rowList", rowArray);
        JSONArray shotArray = new JSONArray();
        int s = Math.max(0, shotFrom);
        int shotEnd = Math.min(shots.size(), s + Math.max(0, Math.min(MAX_SHOTS_PER_FETCH, maxShots)));
        for (int i = s; i < shotEnd; i++) {
            Shot shot = shots.get(i);
            JSONObject o = new JSONObject();
            o.put("n", shot.n());
            o.put("frame", shot.frame());
            o.put("tMs", round3(shot.tMs()));
            o.put("width", shot.width());
            o.put("height", shot.height());
            o.put("jpegBase64", Base64.getEncoder().encodeToString(shot.jpeg()));
            shotArray.put(o);
        }
        out.put("shotFrom", s);
        out.put("shotList", shotArray);
        return out;
    }

    /** Finite values only: JSON has no NaN, and a missing value reads as "not known this frame". */
    private static JSONObject values(Map<String, Double> map) throws JSONException {
        JSONObject values = new JSONObject();
        for (Map.Entry<String, Double> e : map.entrySet()) {
            double v = e.getValue() == null ? Double.NaN : e.getValue();
            if (Double.isFinite(v)) {
                values.put(e.getKey(), round3(v));
            }
        }
        return values;
    }

    private static double ms(long nanos) {
        return nanos / 1e6;
    }

    /** Three decimals; a value too big for that (a game clock in ms) is kept whole. */
    static double round3(double v) {
        return Math.abs(v) >= 1e12 ? Math.rint(v) : Math.round(v * 1000d) / 1000d;
    }

    /** For tests. */
    static synchronized int rowCount() {
        return rows.size();
    }

    /** For tests. */
    static synchronized List<Row> rowsCopy() {
        return new ArrayList<>(rows);
    }

    /** For tests. */
    static synchronized List<Event> eventsCopy() {
        return new ArrayList<>(events);
    }

    /** For tests. */
    static synchronized int shotCount() {
        return shots.size();
    }
}
