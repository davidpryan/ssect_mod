package coop.debug;

import coop.joint.JointByteSink;
import coop.joint.JointJpeg;
import coop.joint.JointScreenGrab;
import coop.joint.JointStreamSettings;
import coop.util.CoopLog;

import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Iterator;

/**
 * The test runner's in-game screenshots: this game's own frame, read back with OpenGL from its own
 * framebuffer and handed to the runner as a JPEG over the bridge, so the runner can save what each
 * window looked like at each step and in battle.
 *
 * <p>Only this game's picture. {@code glReadPixels} reads the framebuffer of the context the game
 * draws into, nothing else: no other window, no desktop, no macOS Screen Recording permission. The
 * mod never writes a file for it either (the script sandbox forbids that); the runner writes the
 * JPEG into its report folder.
 *
 * <p>Two steps, because the bridge answers in a frame's {@code advance} and pixels can only be read
 * while the frame is drawn: {@code screenshot} arms one shot, the next drawn frame takes it (the
 * campaign's topmost UI layer via {@link CoopTestScreenshotHook}, or a battle's last plugin via
 * {@link CoopTestScreenshotCombatPlugin}), and {@code screenshotget} hands it over. A shot no frame
 * takes within {@link #MISS_AFTER_MILLIS} is reported as missed rather than left pending.
 *
 * <p>The read reuses the battle stream's grab ({@link JointScreenGrab}: GPU scale-down, GraphicsLib's
 * framebuffer, Retina pixels, every GL binding put back) and its JPEG encoder. One shot costs the
 * frame it is taken in roughly 10 to 30 ms; the runner takes one every few seconds at most.
 *
 * <p>The slot is static and pure apart from {@link #captureIfArmed}: the caller passes the time in.
 */
public final class CoopTestScreenshot {

    public static final int DEFAULT_WIDTH = 1280;
    public static final int MIN_WIDTH = JointStreamSettings.MIN_WIDTH;
    public static final int MAX_WIDTH = JointStreamSettings.MAX_WIDTH;
    public static final float DEFAULT_QUALITY = 0.8f;
    public static final float MIN_QUALITY = 0.3f;
    public static final float MAX_QUALITY = JointStreamSettings.MAX_QUALITY;
    /** An armed shot that no drawn frame took in this long is reported as missed. */
    static final long MISS_AFTER_MILLIS = 5000L;
    /** In a battle, how long the late plugin gets before the harness plugin's own frame takes the shot. */
    static final long LATE_GRACE_MILLIS = 500L;
    /** Finished shots kept for {@code screenshotget}, newest last. */
    static final int KEEP_SHOTS = 4;
    static final int MAX_LABEL_CHARS = 60;

    /** One armed shot. */
    record Request(int id, String label, int width, float quality, long armedAtMillis) {
    }

    /**
     * A finished, failed or missed shot. {@code state} is {@code ready}, {@code failed}, {@code missed},
     * or, for {@link #fetch} only, {@code pending} and {@code unknown}.
     */
    record Shot(int id, String label, String state, String where, int width, int height, int sourceWidth,
                int sourceHeight, long takenAtMillis, String jpegBase64, String error) {

        static Shot of(Request r, String state, String where, String error, long now) {
            return new Shot(r.id(), r.label(), state, where, 0, 0, 0, 0, now, null, error);
        }
    }

    private static volatile Request armed;
    private static final ArrayDeque<Shot> finished = new ArrayDeque<>();
    private static int nextId = 1;

    // GL thread only.
    private static JointScreenGrab grab;
    private static JointJpeg jpeg;

    private CoopTestScreenshot() {
    }

    /**
     * Arms one shot for the next drawn frame. A shot still armed from before is replaced and reported
     * missed: the runner asks for one at a time, so an untaken one means no frame drew.
     */
    static synchronized Request arm(String label, int width, float quality, long nowMillis) {
        Request previous = armed;
        if (previous != null) {
            keep(Shot.of(previous, "missed", "", "replaced by a newer shot before any frame drew", nowMillis));
        }
        Request request = new Request(nextId++, cleanLabel(label), clampWidth(width), clampQuality(quality), nowMillis);
        armed = request;
        return request;
    }

    /** Whether a shot is waiting for a frame; one field read, so a render hook can afford it every frame. */
    static boolean isArmed() {
        return armed != null;
    }

    /**
     * Hands the armed shot to a render hook and clears the slot, if it has been armed at least
     * {@code minAgeMillis}; otherwise null.
     */
    static synchronized Request take(long nowMillis, long minAgeMillis) {
        Request request = armed;
        if (request == null || nowMillis - request.armedAtMillis() < minAgeMillis) {
            return null;
        }
        armed = null;
        return request;
    }

    static synchronized void finish(Request r, String where, int width, int height, int sourceWidth,
                                    int sourceHeight, String jpegBase64, long nowMillis) {
        keep(new Shot(r.id(), r.label(), "ready", where, width, height, sourceWidth, sourceHeight, nowMillis,
                jpegBase64, null));
    }

    static synchronized void fail(Request r, String where, String why, long nowMillis) {
        keep(Shot.of(r, "failed", where, why, nowMillis));
    }

    /**
     * The shot with this id: ready, failed or missed once something happened to it, pending while it
     * waits for a frame (and missed once it has waited {@link #MISS_AFTER_MILLIS}), unknown when it was
     * never armed or has been dropped for newer ones.
     */
    static synchronized Shot fetch(int id, long nowMillis) {
        Request request = armed;
        if (request != null && request.id() == id) {
            if (nowMillis - request.armedAtMillis() < MISS_AFTER_MILLIS) {
                return Shot.of(request, "pending", "", null, nowMillis);
            }
            armed = null;
            keep(Shot.of(request, "missed", "", "no frame drew it within " + MISS_AFTER_MILLIS / 1000L
                    + " s (a screen the mod has no drawing hook on, or a window that is not drawing)", nowMillis));
        }
        for (Iterator<Shot> it = finished.descendingIterator(); it.hasNext(); ) {
            Shot shot = it.next();
            if (shot.id() == id) {
                return shot;
            }
        }
        return new Shot(id, "", "unknown", "", 0, 0, 0, 0, nowMillis, null,
                "no such shot (never armed, or dropped for newer ones)");
    }

    /** Empties the slot and the kept shots (a test's clean start). */
    static synchronized void reset() {
        armed = null;
        finished.clear();
    }

    private static void keep(Shot shot) {
        finished.addLast(shot);
        while (finished.size() > KEEP_SHOTS) {
            finished.removeFirst();
        }
    }

    static int clampWidth(int width) {
        return Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, width)) & ~1;
    }

    static float clampQuality(float quality) {
        if (!Float.isFinite(quality)) {
            return DEFAULT_QUALITY;
        }
        return Math.max(MIN_QUALITY, Math.min(MAX_QUALITY, quality));
    }

    /** Letters, digits, '-' and '_', cut to {@link #MAX_LABEL_CHARS}: the runner puts it in a file name. */
    static String cleanLabel(String raw) {
        if (raw == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < raw.length() && out.length() < MAX_LABEL_CHARS; i++) {
            char c = raw.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '-' || c == '_') {
                out.append(c);
            } else if (out.length() > 0 && out.charAt(out.length() - 1) != '-') {
                out.append('-');
            }
        }
        return out.toString();
    }

    /**
     * Takes the armed shot, if any, from the frame being drawn now. GL thread only, from a render
     * hook; {@code where} names the hook for the runner's report. Free when nothing is armed.
     */
    static void captureIfArmed(String where, long minAgeMillis) {
        if (armed == null) {
            return;
        }
        long now = System.currentTimeMillis();
        Request request = take(now, minAgeMillis);
        if (request == null) {
            return;
        }
        long startNanos = System.nanoTime();
        try {
            Grabbed shot = grabFrame(request.width(), request.quality(), now, false);
            String encoded = Base64.getEncoder().encodeToString(shot.jpeg());
            finish(request, where, shot.width(), shot.height(), shot.sourceWidth(), shot.sourceHeight(), encoded, now);
            // Issue #139: what the shot cost the frame it was taken in (grab, JPEG and base64).
            CoopLog.info(CoopTestScreenshot.class, "Coop test screenshot " + request.id()
                    + (request.label().isEmpty() ? "" : " (" + request.label() + ")") + ": " + shot.width() + "x"
                    + shot.height() + " from " + where + ", " + shot.jpeg().length / 1024 + " KB in "
                    + (System.nanoTime() - startNanos) / 1_000_000L + " ms");
        } catch (Throwable ex) {
            String why = ex instanceof GrabFailed ? ex.getMessage() : "the capture threw " + ex.getClass().getSimpleName();
            fail(request, where, why, now);
            if (!(ex instanceof GrabFailed)) {
                CoopLog.warn(CoopTestScreenshot.class, "Coop test screenshot " + request.id() + " failed", ex);
            }
        }
    }

    /** One frame read back and encoded. */
    record Grabbed(int width, int height, int sourceWidth, int sourceHeight, byte[] jpeg) {
    }

    /** A frame that could not be read or encoded; the message says why, for the runner's report. */
    static final class GrabFailed extends RuntimeException {
        GrabFailed(String why) {
            super(why);
        }
    }

    /**
     * Reads this game's frame as drawn so far and encodes it as a JPEG {@code width} pixels wide. GL
     * thread only, from a render hook. {@code keepBuffers} keeps the grab's framebuffers for the next
     * call (a burst takes one every few frames); otherwise they are let go after the shot.
     *
     * @throws GrabFailed when the frame cannot be read or encoded (the grab is dropped)
     */
    static Grabbed grabFrame(int width, float quality, long nowMillis, boolean keepBuffers) {
        try {
            if (grab == null) {
                grab = new JointScreenGrab(false, "Coop test screenshot");
            }
            if (jpeg == null) {
                jpeg = new JointJpeg();
            }
            JointStreamSettings settings = new JointStreamSettings(true, clampWidth(width), JointStreamSettings.MIN_FPS,
                    clampQuality(quality), 1, false, false);
            if (!grab.start(settings, nowMillis) || !grab.collect(jpeg)) {
                String why = grab.failure() != null ? grab.failure() : "the frame could not be read";
                dropGrab();
                throw new GrabFailed(why);
            }
            JointByteSink sink = jpeg.encode(clampQuality(quality));
            if (sink == null) {
                throw new GrabFailed("the JPEG encoder returned nothing");
            }
            return new Grabbed(grab.width(), grab.height(), grab.sourceWidth(), grab.sourceHeight(), sink.toByteArray());
        } catch (GrabFailed ex) {
            throw ex;
        } catch (RuntimeException | LinkageError ex) {
            dropGrab();
            throw ex;
        } catch (Exception ex) {
            dropGrab();
            throw new GrabFailed("the JPEG encoder threw " + ex.getClass().getSimpleName());
        } finally {
            if (!keepBuffers && grab != null) {
                grab.release(); // its framebuffers are a few MB; a shot every few seconds can rebuild them
            }
        }
    }

    /** Lets go of the grab's framebuffers, after a burst. GL thread only. */
    static void releaseBuffers() {
        if (grab != null) {
            grab.release();
        }
    }

    /** A grab that failed stays off for good; the next shot starts a fresh one. */
    private static void dropGrab() {
        if (grab != null) {
            grab.release();
            grab = null;
        }
    }
}
