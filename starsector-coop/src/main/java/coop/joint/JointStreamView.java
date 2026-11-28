package coop.joint;

import coop.util.CoopLog;

import java.awt.image.BufferedImage;
import java.util.Locale;
import java.util.function.LongSupplier;

/**
 * The partner's side of the battle stream, minus drawing: takes the newest
 * {@link JointWire#JOINT_FRAME} from {@link JointHooks}, decodes it, and tells the fighting machine
 * what it showed ({@link JointStreamWatch}). {@link JointStreamPanel} draws {@link #image()}.
 *
 * <p>Single-threaded on the partner's game thread. Decoding a 960x540 frame takes about 3 ms.
 */
public final class JointStreamView {

    /** Turns JPEG bytes into a picture; {@link JointJpeg#decode} in the game, a fake in tests. */
    @FunctionalInterface
    public interface Decoder {
        BufferedImage decode(byte[] jpeg) throws Exception;
    }

    private static final long STATS_WINDOW_MILLIS = 2_000L;

    private final LongSupplier clock;
    private final Decoder decoder;
    private boolean open;
    private long shownSeq;
    private long ackSentAt = Long.MIN_VALUE;
    private long ackSentSeq;
    private long heartbeatAt = Long.MIN_VALUE;
    private BufferedImage image;
    private int imageVersion;
    private JointFrameCodec.Frame lastFrame;
    private long lastFrameAt;
    private String notice;
    private int badFrames;

    // rolling stats
    private long windowAt;
    private int windowFrames;
    private long windowBytes;
    private float fps;
    private float mbit;
    private int lastDecodeMillis;

    public JointStreamView(LongSupplier clock, Decoder decoder) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.decoder = decoder == null ? new JointJpeg()::decode : decoder;
    }

    public static JointStreamView create() {
        JointJpeg jpeg = new JointJpeg();
        return new JointStreamView(System::currentTimeMillis, jpeg::decode);
    }

    public boolean isOpen() {
        return open;
    }

    /** The view opened: tell the fighter at once, and forget any frame left from before. */
    public void open() {
        if (open) {
            return;
        }
        open = true;
        JointHooks.takeFrame();
        notice = null;
        windowAt = clock.getAsLong();
        sendOpen(clock.getAsLong());
    }

    public void close() {
        if (!open) {
            return;
        }
        open = false;
        JointHooks.send(JointWire.JOINT_ORDER, JointStreamWatch.encodeClosed());
    }

    /**
     * One frame on the partner's machine: decode the newest frame if one came, ack it, and repeat
     * {@code open} on the heartbeat. Safe to call more than once a frame.
     */
    public void tick() {
        if (!open) {
            return;
        }
        long now = clock.getAsLong();
        String body = JointHooks.takeFrame();
        if (body != null) {
            accept(body, now);
        }
        if (shownSeq > ackSentSeq && JointStreamWatch.ackAllowed(ackSentAt, now)) {
            sendOpen(now);
        } else if (JointStreamWatch.heartbeatDue(heartbeatAt, now)) {
            sendOpen(now);
        }
        if (now - windowAt >= STATS_WINDOW_MILLIS || now < windowAt) {
            long span = Math.max(1L, now - windowAt);
            fps = windowFrames * 1000f / span;
            mbit = windowBytes * 8f / 1000f / span;
            windowAt = now;
            windowFrames = 0;
            windowBytes = 0;
        }
    }

    private void accept(String body, long now) {
        String why = JointFrameCodec.decodeNotice(body);
        if (why != null) {
            notice = why;
            return;
        }
        JointFrameCodec.Frame header = JointFrameCodec.decodeHeader(body);
        if (header == null) {
            badFrame("unreadable frame header", null);
            return;
        }
        if (header.seq() <= shownSeq) {
            return; // older than what is on screen
        }
        JointFrameCodec.Frame frame = JointFrameCodec.decode(body);
        if (frame == null) {
            badFrame("unreadable frame data", null);
            return;
        }
        long t0 = System.nanoTime();
        BufferedImage decoded;
        try {
            decoded = decoder.decode(frame.jpeg());
        } catch (Throwable ex) {
            badFrame("JPEG decode failed", ex);
            return;
        }
        if (decoded == null) {
            badFrame("JPEG decode returned nothing", null);
            return;
        }
        lastDecodeMillis = (int) ((System.nanoTime() - t0) / 1_000_000L);
        image = decoded;
        imageVersion++;
        lastFrame = frame;
        lastFrameAt = now;
        shownSeq = frame.seq();
        notice = null;
        windowFrames++;
        windowBytes += body.length();
    }

    private void badFrame(String what, Throwable ex) {
        if (badFrames++ < 3) {
            if (ex == null) {
                CoopLog.warn(JointStreamView.class, "Coop battle stream: " + what);
            } else {
                CoopLog.warn(JointStreamView.class, "Coop battle stream: " + what, ex);
            }
        }
    }

    private void sendOpen(long now) {
        JointHooks.send(JointWire.JOINT_ORDER, JointStreamWatch.encodeOpen(shownSeq));
        ackSentAt = now;
        ackSentSeq = shownSeq;
        heartbeatAt = now;
    }

    /** The newest picture, or null before the first one. */
    public BufferedImage image() {
        return image;
    }

    /** Goes up by one every time {@link #image()} changes, so the panel uploads only new pictures. */
    public int imageVersion() {
        return imageVersion;
    }

    /** The header of the newest picture, or null. */
    public JointFrameCodec.Frame lastFrame() {
        return lastFrame;
    }

    public long shownSeq() {
        return shownSeq;
    }

    /** The fighting machine's own reason for sending nothing, or null. */
    public String notice() {
        return notice;
    }

    /** One line for the dialog's status label. */
    public String statusLine(String pilotName) {
        String pilot = pilotName == null || pilotName.isBlank() ? "your partner" : pilotName;
        if (notice != null) {
            return "No picture from " + pilot + ": " + notice;
        }
        if (lastFrame == null) {
            return "Waiting for the first picture from " + pilot + "...";
        }
        long now = clock.getAsLong();
        long age = now - lastFrameAt;
        StringBuilder out = new StringBuilder();
        out.append(String.format(Locale.ROOT, "%.0f fps, %.1f Mbit/s, %dx%d", fps, mbit, lastFrame.width(),
                lastFrame.height()));
        long delay = now - lastFrame.capturedAtMillis();
        if (delay >= 0L && delay < 5_000L) {
            // Meaningful on one machine, or when both clocks agree; skipped when they plainly do not.
            out.append(", ").append(delay).append(" ms behind");
        }
        if (age > 1_500L) {
            out.append(", no new picture for ").append(age / 1000L).append(" s");
        }
        return out.toString();
    }

    /** Milliseconds the last decode took, for the status line and the log. */
    public int lastDecodeMillis() {
        return lastDecodeMillis;
    }
}
