package coop.joint;

import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.List;
import java.util.Locale;

/**
 * The battle stream's fighting side: while the partner's "Watch and fly" view is open
 * ({@link JointStreamWatch}), grab this screen ({@link JointScreenGrab}), encode it to JPEG
 * ({@link JointStreamEncoder}) and send it as {@link JointWire#JOINT_FRAME}, paced by
 * {@link JointStreamPacer} so at most a couple of frames are ever unacknowledged.
 *
 * <p>Grabbing happens in {@link #renderInUICoords}, when the battle has been drawn. The partner's
 * lines are read there as well as in {@link #advance}, because the engine may stop calling advance
 * while combat is paused ({@code CoopStalledAdvance}) and the stream keeps running then.
 *
 * <p><b>Inert</b> unless joint command is on ({@code coop.joint.mode} not OFF), the stream is on
 * ({@code coop.joint.stream}, default true), this is a campaign battle, and the partner asks.
 * Never throws: an exception escaping a combat plugin ends the player's battle.
 */
public class JointStreamCombatPlugin extends BaseEveryFrameCombatPlugin {

    private static final Color INFO = new Color(120, 220, 255);
    private static final long STATS_EVERY_MILLIS = 10_000L;
    private static final int MAX_FAILURES_LOGGED = 5;

    private static final long NOTICE_EVERY_MILLIS = 5_000L;

    private CombatEngineAPI engine;
    private JointStreamSettings settings;
    private boolean inert = true;
    /** Set when the stream cannot run here; told to a partner who asks, every few seconds. */
    private String unavailable;
    private long noticeAt = Long.MIN_VALUE;
    private boolean finished;
    private final JointStreamWatch watch = new JointStreamWatch();
    private JointStreamPacer pacer;
    private JointScreenGrab grab;
    private JointStreamEncoder encoder;
    private Boolean watchingShown;
    private long statsAt;
    private long statsFrames;
    private long statsBytes;
    private long statsEncodeMillis;
    private float quality;
    private int failures;
    private boolean tooBigWarned;

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        try {
            if (!JointHooks.settings().enabled()) {
                return;
            }
            settings = JointStreamSettings.fromMap(JointHooks.rawSettings());
            if (!engine.isInCampaign() || engine.isInCampaignSim() || engine.isSimulation()) {
                return;
            }
            if (!settings.enabled()) {
                unavailable = "the battle stream is turned off on this machine (coop.joint.stream=false)";
            }
            long now = System.currentTimeMillis();
            pacer = new JointStreamPacer(now);
            quality = settings.quality();
            int stale = JointHooks.drainStreamSignals().size();
            inert = false;
            CoopLog.info(JointStreamCombatPlugin.class, "Coop battle stream ready (" + settings.describe() + ")"
                    + (stale > 0 ? "; dropped " + stale + " stream line(s) from before this battle" : ""));
        } catch (RuntimeException | LinkageError ex) {
            inert = true;
            CoopLog.warn(JointStreamCombatPlugin.class, "Coop battle stream could not start", ex);
        }
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (inert || finished) {
            return;
        }
        try {
            if (engine.isCombatOver()) {
                finish();
                return;
            }
            long now = System.currentTimeMillis();
            readSignals(now);
            if (unavailable != null) {
                return;
            }
            if (!watch.watching(now) && grab != null) {
                stopStreaming("the partner closed the view");
            }
            sendReady(now);
        } catch (RuntimeException | LinkageError ex) {
            failed("frame", ex);
        }
    }

    @Override
    public void renderInUICoords(ViewportAPI viewport) {
        if (inert || finished) {
            return;
        }
        try {
            long now = System.currentTimeMillis();
            readSignals(now);
            if (unavailable != null || !watch.watching(now)) {
                return;
            }
            if (grab == null) {
                startStreaming(now);
            }
            // A PBO grab started last frame is ready now.
            if (grab.pending() && grab.collect(encoder.captureTarget())) {
                submit();
            }
            if (!encoder.busy() && !grab.pending()
                    && pacer.due(now, settings.intervalMillis(), settings.inFlight())) {
                pacer.onCaptured(now);
                if (grab.start(settings, now) && grab.collect(encoder.captureTarget())) {
                    submit();
                }
            }
            sendReady(now);
            // A frame bigger than the socket buffer goes out over several flushes.
            JointHooks.flush();
            String why = grab.failure() != null ? grab.failure() : encoder.failure();
            if (why != null) {
                stopStreaming(why);
                unavailable = why;
                noticeAt = Long.MIN_VALUE;
                message("Battle stream stopped: " + why);
            }
            maybeLogStats(now);
        } catch (RuntimeException | LinkageError ex) {
            failed("render", ex);
        }
    }

    private void readSignals(long now) {
        for (String line : JointHooks.drainStreamSignals()) {
            JointStreamWatch.Signal signal = JointStreamWatch.decode(line);
            if (signal == null) {
                continue;
            }
            if (watch.onSignal(signal, now)) {
                pacer.captureSoon();
            }
        }
        pacer.onAck(watch.ackSeq(), now);
        boolean watching = watch.watching(now);
        if (watching && unavailable != null && (noticeAt == Long.MIN_VALUE || now - noticeAt >= NOTICE_EVERY_MILLIS
                || now < noticeAt)) {
            noticeAt = now;
            JointHooks.send(JointWire.JOINT_FRAME, JointFrameCodec.encodeNotice(unavailable));
        }
        if (watchingShown == null || watchingShown != watching) {
            boolean first = watchingShown == null;
            watchingShown = watching;
            if (!first || watching) {
                String who = JointHooks.partnerName();
                who = who.isBlank() ? "Your partner" : who;
                message(watching ? who + " is watching your screen (battle stream)" : who + " stopped watching");
                CoopLog.info(JointStreamCombatPlugin.class, "Coop battle stream " + (watching ? "open" : "closed")
                        + " on the partner's side");
            }
        }
    }

    /**
     * {@code now} is the frame's own reading: a fresh one taken after the grab setup was later than
     * the frame's, and the first stats line then divided by a 1 ms span (1000 fps, 150 Mbit/s).
     */
    private void startStreaming(long now) {
        grab = new JointScreenGrab(settings.pbo());
        encoder = new JointStreamEncoder(settings.encodeThread());
        statsAt = now;
        statsFrames = 0;
        statsBytes = 0;
        statsEncodeMillis = 0;
    }

    private void submit() {
        encoder.submit(grab.width(), grab.height(), grab.sourceWidth(), grab.sourceHeight(), grab.grabbedAtMillis(),
                quality);
    }

    private void sendReady(long now) {
        if (encoder == null) {
            return;
        }
        JointStreamEncoder.Encoded frame = encoder.take();
        if (frame == null) {
            return;
        }
        long seq = pacer.lastSentSeq() + 1L;
        String body = JointFrameCodec.encode(seq, frame.capturedAtMillis(), frame.width(), frame.height(),
                frame.sourceWidth(), frame.sourceHeight(), frame.encodeMillis(), frame.jpeg(), frame.length());
        if (body == null) {
            // Too big for one message: drop it and lower the quality for the rest of the battle.
            quality = Math.max(JointStreamSettings.MIN_QUALITY, quality - 0.1f);
            if (!tooBigWarned) {
                tooBigWarned = true;
                CoopLog.warn(JointStreamCombatPlugin.class, "Coop battle stream: a " + frame.length()
                        + "-byte frame is too big to send; quality lowered to "
                        + String.format(Locale.ROOT, "%.2f", quality));
            }
            return;
        }
        pacer.nextSeq(now);
        JointHooks.send(JointWire.JOINT_FRAME, body);
        pacer.onSent(body.length());
        statsFrames++;
        statsBytes += body.length();
        statsEncodeMillis += frame.encodeMillis();
    }

    private void maybeLogStats(long now) {
        if (now - statsAt < STATS_EVERY_MILLIS && now >= statsAt) {
            return;
        }
        long span = Math.max(1L, now - statsAt);
        if (statsFrames > 0) {
            double fps = statsFrames * 1000.0 / span;
            double mbit = statsBytes * 8.0 / 1000.0 / span;
            CoopLog.info(JointStreamCombatPlugin.class, String.format(Locale.ROOT,
                    "Coop battle stream: %.1f fps, %d KB a frame, %.1f Mbit/s, encode %d ms, %d unacked, %d stalls,"
                            + " %dx%d from %dx%d",
                    fps, statsBytes / statsFrames / 1024, mbit, statsEncodeMillis / statsFrames, pacer.unacked(),
                    pacer.stalls(), grab.width(), grab.height(), grab.sourceWidth(), grab.sourceHeight()));
        }
        statsAt = now;
        statsFrames = 0;
        statsBytes = 0;
        statsEncodeMillis = 0;
    }

    private void stopStreaming(String why) {
        if (grab != null) {
            grab.release();
            grab = null;
        }
        if (encoder != null) {
            encoder.close();
            encoder = null;
        }
        CoopLog.info(JointStreamCombatPlugin.class, "Coop battle stream stopped: " + why + " (" + pacer.framesSent()
                + " frames, " + pacer.bytesSent() / 1024 + " KB this battle)");
    }

    private void finish() {
        finished = true;
        if (grab != null) {
            stopStreaming("the battle ended");
        }
    }

    private void failed(String where, Throwable ex) {
        if (failures++ < MAX_FAILURES_LOGGED) {
            CoopLog.warn(JointStreamCombatPlugin.class, "Coop battle stream " + where + " failed", ex);
        }
        if (failures > 50) {
            inert = true;
            try {
                if (grab != null) {
                    stopStreaming("too many errors");
                }
            } catch (RuntimeException | LinkageError ignored) {
                // already off
            }
        }
    }

    private void message(String text) {
        try {
            if (engine.getCombatUI() != null) {
                engine.getCombatUI().addMessage(1, INFO, text);
            }
        } catch (RuntimeException | LinkageError ex) {
            // a missing line is not worth a battle
        }
    }
}
