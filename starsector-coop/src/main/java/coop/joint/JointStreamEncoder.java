package coop.joint;

import coop.util.CoopLog;

import java.awt.image.BufferedImage;

/**
 * JPEG-encodes grabbed frames, inline on the game thread (the default) or on one worker thread
 * ({@code -Dcoop.joint.stream.thread=true}). Mod threads have died silently in this game before,
 * so the worker is opt-in, and if it dies or throws, encoding falls back to inline for the rest of
 * the battle with one log line.
 *
 * <p>The grab always fills {@link #captureTarget}. Inline, {@link #submit} encodes it at once and the
 * result is ready for {@link #take}. With the worker, {@link #submit} copies the picture into the
 * worker's own image and returns; {@link #busy} stays true until {@link #take} has the result.
 */
public final class JointStreamEncoder {

    /** One finished frame. {@code jpeg} holds {@code length} meaningful bytes and is owned by the caller. */
    public record Encoded(long capturedAtMillis, int width, int height, int sourceWidth, int sourceHeight,
                          int encodeMillis, byte[] jpeg, int length) {
    }

    private final JointJpeg capture = new JointJpeg();
    private Encoded ready;
    private String failure;

    // worker mode
    private final Object lock = new Object();
    private Thread worker;
    private boolean stop;
    private boolean jobWaiting;
    private boolean jobRunning;
    private JointJpeg workerJpeg;
    private float jobQuality;
    private long jobCapturedAt;
    private int jobSourceW;
    private int jobSourceH;
    private int jobW;
    private int jobH;
    private Encoded workerResult;
    private Throwable workerError;
    private boolean workerFailed;

    public JointStreamEncoder(boolean useThread) {
        if (useThread) {
            startWorker();
        }
    }

    /** The image the grab writes into, {@code w x h}. */
    public JointJpeg captureTarget() {
        return capture;
    }

    /** Why encoding stopped, or null. */
    public String failure() {
        return failure;
    }

    /** True while a frame is being encoded or waits to be taken. */
    public boolean busy() {
        if (ready != null) {
            return true;
        }
        synchronized (lock) {
            return jobWaiting || jobRunning || workerResult != null;
        }
    }

    /** Hands the picture now in {@link #captureTarget} to the encoder. */
    public void submit(int width, int height, int sourceW, int sourceH, long capturedAtMillis, float quality) {
        if (failure != null) {
            return;
        }
        if (threadUsable()) {
            synchronized (lock) {
                if (!jobWaiting && !jobRunning && workerResult == null) {
                    BufferedImage into = workerJpeg.encodeTarget(width, height);
                    byte[] src = JointJpeg.bgr(capture.encodeTarget(width, height));
                    System.arraycopy(src, 0, JointJpeg.bgr(into), 0, src.length);
                    jobQuality = quality;
                    jobCapturedAt = capturedAtMillis;
                    jobSourceW = sourceW;
                    jobSourceH = sourceH;
                    jobW = width;
                    jobH = height;
                    jobWaiting = true;
                    lock.notifyAll();
                    return;
                }
            }
            return;
        }
        long t0 = System.nanoTime();
        try {
            capture.encodeTarget(width, height);
            JointByteSink sink = capture.encode(quality);
            if (sink == null) {
                fail("the JPEG encoder produced nothing", null);
                return;
            }
            int ms = (int) ((System.nanoTime() - t0) / 1_000_000L);
            // The sink is reused next frame, so the caller gets its own copy.
            ready = new Encoded(capturedAtMillis, width, height, sourceW, sourceH, ms, sink.toByteArray(), sink.size());
        } catch (Throwable ex) {
            fail("the JPEG encoder threw " + ex.getClass().getSimpleName(), ex);
        }
    }

    /** The finished frame, if one is ready; it is handed out once. */
    public Encoded take() {
        if (ready != null) {
            Encoded out = ready;
            ready = null;
            return out;
        }
        if (worker == null) {
            return null;
        }
        synchronized (lock) {
            if (workerError != null) {
                Throwable error = workerError;
                workerError = null;
                workerFailed = true;
                jobWaiting = false;
                jobRunning = false;
                CoopLog.warn(JointStreamEncoder.class, "Coop battle stream encode thread failed; encoding inline from now on",
                        error);
            }
            Encoded out = workerResult;
            workerResult = null;
            return out;
        }
    }

    /** Stops the worker; safe to call twice. */
    public void close() {
        synchronized (lock) {
            stop = true;
            lock.notifyAll();
        }
        worker = null;
    }

    private boolean threadUsable() {
        Thread t = worker;
        if (t == null || workerFailed) {
            return false;
        }
        if (!t.isAlive()) {
            workerFailed = true;
            CoopLog.warn(JointStreamEncoder.class, "Coop battle stream encode thread is gone; encoding inline from now on");
            synchronized (lock) {
                jobWaiting = false;
                jobRunning = false;
            }
            return false;
        }
        return true;
    }

    private void startWorker() {
        try {
            workerJpeg = new JointJpeg();
            Thread t = new Thread(this::runWorker, "coop-battle-stream-encoder");
            t.setDaemon(true);
            t.setPriority(Math.max(Thread.MIN_PRIORITY, Thread.NORM_PRIORITY - 1));
            t.start();
            worker = t;
            CoopLog.info(JointStreamEncoder.class, "Coop battle stream: encoding on its own thread");
        } catch (Throwable ex) {
            worker = null;
            CoopLog.warn(JointStreamEncoder.class, "Coop battle stream could not start its encode thread; encoding inline", ex);
        }
    }

    private void runWorker() {
        while (true) {
            float quality;
            long capturedAt;
            int sw;
            int sh;
            int w;
            int h;
            synchronized (lock) {
                while (!stop && !jobWaiting) {
                    try {
                        lock.wait(500L);
                    } catch (InterruptedException ex) {
                        return;
                    }
                }
                if (stop) {
                    return;
                }
                jobWaiting = false;
                jobRunning = true;
                quality = jobQuality;
                capturedAt = jobCapturedAt;
                sw = jobSourceW;
                sh = jobSourceH;
                w = jobW;
                h = jobH;
            }
            Encoded out = null;
            Throwable error = null;
            long t0 = System.nanoTime();
            try {
                JointByteSink sink = workerJpeg.encode(quality);
                if (sink != null) {
                    int ms = (int) ((System.nanoTime() - t0) / 1_000_000L);
                    out = new Encoded(capturedAt, w, h, sw, sh, ms, sink.toByteArray(), sink.size());
                }
            } catch (Throwable ex) {
                error = ex;
            }
            synchronized (lock) {
                jobRunning = false;
                if (error != null) {
                    workerError = error;
                    return;
                }
                workerResult = out;
            }
        }
    }

    private void fail(String why, Throwable ex) {
        if (failure != null) {
            return;
        }
        failure = why;
        if (ex == null) {
            CoopLog.warn(JointStreamEncoder.class, "Coop battle stream stopped: " + why);
        } else {
            CoopLog.warn(JointStreamEncoder.class, "Coop battle stream stopped: " + why, ex);
        }
    }
}
