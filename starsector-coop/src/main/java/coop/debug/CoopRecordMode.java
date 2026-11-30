package coop.debug;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.util.CoopLog;
import org.apache.log4j.Level;
import org.apache.log4j.Logger;

import java.util.Locale;

/**
 * Record mode for real two-player play (issue #132): with {@code -Dcoop.record=1} on the launch line
 * this copy logs more, keeps the self-test recorder's state timeline, and takes one in-mod screenshot
 * now and then, so a real session can be debugged afterwards. Nothing is checked, driven or changed:
 * no bridge, no script, no help popups held back, no AI flying anything, and it is not a test tool, so
 * no orange test line appears in the feed.
 *
 * <p>Screenshots reuse the test runner's capture ({@link CoopTestScreenshot}: this game's own frame,
 * read back with OpenGL, never the desktop). Each one is written into saves/common as
 * {@code coop_rec_<run>_<n>.jpg.b64.data} (base64 JPEG text: the game only writes text files), and
 * {@code coop-mac.sh logs} turns them back into .jpg files. Only the newest {@link #KEEP_SHOTS} of a
 * launch are kept. A shot costs the frame it is taken in roughly 10 to 30 ms; one every
 * {@link #CAMPAIGN_SECONDS} s on the map and every {@link #BATTLE_SECONDS} s in a battle.
 *
 * <p>Issue #139 (lag spikes in a recorded session): the shot, the state timeline's file write and its
 * market dump go through {@link CoopRecordPacing}, so they never land on one frame and all of them
 * wait out the first seconds after a join. Record mode also turns on the pump's frame profiler
 * ({@code CoopFrameProfiler}, one summary line every 5 s), logs each shot's cost, and logs a
 * {@code Coop record hitch} line for every campaign frame that took longer than
 * {@link CoopFrameGapWatch#HITCH_MILLIS}, with the last record job and how long ago it ran, so the
 * next log says which spikes are record mode's own. The per-message lines of the high-frequency
 * streams stay off unless {@link #WIRE_PROPERTY} is set too (one line per packet at 20 Hz was
 * itself a cost on the campaign thread).
 *
 * <p>Off while the test bridge is on: the runner takes its own shots through the same slot.
 */
public final class CoopRecordMode implements EveryFrameScript {

    public static final String PROPERTY = "coop.record";
    /** With record mode, also log every high-frequency stream message at debug level (off by default). */
    public static final String WIRE_PROPERTY = "coop.record.wire";
    static final long CAMPAIGN_SECONDS = 60L;
    static final long BATTLE_SECONDS = 20L;
    static final int KEEP_SHOTS = 300;
    static final int SHOT_WIDTH = 960;
    static final float SHOT_QUALITY = 0.6f;

    private static final boolean ON = switchedOn(read(PROPERTY));
    private static final boolean WIRE = ON && switchedOn(read(WIRE_PROPERTY));
    private static final String RUN_ID = String.valueOf(System.currentTimeMillis());
    private static long nextShotAt = -1L;
    private static int pendingId = -1;
    private static String pendingWhere = "";
    private static int written = 0;
    private static boolean announced = false;

    private CoopRecordMode() {
    }

    private final CoopFrameGapWatch gapWatch = new CoopFrameGapWatch();

    /** Whether this launch records. One static read, so a per-frame caller can afford it. */
    public static boolean on() {
        return ON;
    }

    /**
     * Whether the per-message debug lines of the high-frequency streams may be written: always when
     * record mode is off (the log level alone decides, as before), only with {@link #WIRE_PROPERTY}
     * when it is on, because record mode raises the level to debug for everything else.
     */
    public static boolean wireLinesAllowed() {
        return !ON || WIRE;
    }

    /**
     * The pump, once a frame: whether a session is live, so heavy record work waits out a join's
     * burst. Free when record mode is off.
     */
    public static void noteSession(boolean live) {
        if (ON) {
            CoopRecordPacing.SHARED.noteSession(live, System.currentTimeMillis());
        }
    }

    static boolean switchedOn(String raw) {
        if (raw == null) {
            return false;
        }
        switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "1":
            case "true":
            case "on":
            case "yes":
                return true;
            default:
                return false;
        }
    }

    /** The common file name of shot number n of this launch. */
    static String shotName(String runId, int n) {
        return String.format(Locale.ROOT, "coop_rec_%s_%04d.jpg.b64", runId, n);
    }

    /** On every load: turns the extra logging on and adds the campaign's shot timer. Dormant when off. */
    public static void onGameLoad(SectorAPI sector) {
        if (!ON || sector == null) {
            return;
        }
        if (!announced) {
            announced = true;
            try {
                Logger.getLogger("coop").setLevel(Level.DEBUG);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopRecordMode.class, "Coop record mode could not raise the log level", ex);
            }
            coop.util.CoopFrameProfiler.forceOn();
            CoopLog.info(CoopRecordMode.class, "Coop record mode on (run " + RUN_ID + "): debug logging, the state "
                    + "timeline, the frame profile, hitch lines, and a screenshot every " + CAMPAIGN_SECONDS
                    + " s on the map and " + BATTLE_SECONDS
                    + " s in battle into saves/common/coop_rec_" + RUN_ID + "_*.jpg.b64.data"
                    + (bridgeOn() ? "; screenshots off while the test bridge is on" : "")
                    + (WIRE ? "; every stream message logged" : ""));
        }
        if (nextShotAt < 0L) {
            nextShotAt = System.currentTimeMillis() + CoopRecordPacing.firstDelayMillis(CoopRecordPacing.Job.SHOT);
        }
        if (!bridgeOn()) {
            CoopTestScreenshotHook.install(sector);
        }
        sector.removeTransientScriptsOfClass(CoopRecordMode.class);
        sector.addTransientScript(new CoopRecordMode());
    }

    private static boolean bridgeOn() {
        return CoopTestTools.port(read(CoopAgentBridge.PORT_PROPERTY)) > 0;
    }

    /**
     * One frame of the shot timer, from the campaign script or the battle plugin. Arms a shot when one
     * is due, and writes it out once a drawn frame has taken it. Free between shots.
     */
    static void tick(String where, boolean battle) {
        if (!ON) {
            return;
        }
        long now = System.currentTimeMillis();
        if (pendingId >= 0) {
            CoopTestScreenshot.Shot shot = CoopTestScreenshot.fetch(pendingId, now);
            if ("pending".equals(shot.state())) {
                return;
            }
            pendingId = -1;
            if ("ready".equals(shot.state()) && shot.jpegBase64() != null) {
                write(shot.jpegBase64());
            } else {
                CoopLog.debug(CoopRecordMode.class, "Coop record shot in " + pendingWhere + " " + shot.state()
                        + (shot.error() != null ? ": " + shot.error() : ""));
            }
            return;
        }
        if (nextShotAt < 0L || now < nextShotAt || bridgeOn()
                || !CoopRecordPacing.SHARED.claim(CoopRecordPacing.Job.SHOT, now)) {
            return;
        }
        nextShotAt = now + 1000L * (battle ? BATTLE_SECONDS : CAMPAIGN_SECONDS);
        pendingWhere = where;
        pendingId = CoopTestScreenshot.arm("rec-" + where, SHOT_WIDTH, SHOT_QUALITY, now).id();
        if (battle) {
            CoopTestScreenshotCombatPlugin.addToBattle();
        }
    }

    /** A battle just started: its first shot comes a few seconds in, not a minute later. */
    static void battleStarted() {
        if (ON && pendingId < 0) {
            nextShotAt = Math.min(nextShotAt, System.currentTimeMillis() + 5000L);
        }
    }

    private static void write(String base64) {
        int n = written++;
        long startNanos = System.nanoTime();
        try {
            Global.getSettings().writeTextFileToCommon(shotName(RUN_ID, n), base64);
            if (n >= KEEP_SHOTS) {
                Global.getSettings().deleteTextFileFromCommon(shotName(RUN_ID, n - KEEP_SHOTS));
            }
            CoopLog.info(CoopRecordMode.class, "Coop record shot " + n + " (" + pendingWhere + "), "
                    + base64.length() / 1024 + " KB written in " + (System.nanoTime() - startNanos) / 1_000_000L
                    + " ms");
        } catch (Throwable ex) {
            // writeTextFileToCommon declares IOException; the script classloader forbids naming it.
            CoopLog.warn(CoopRecordMode.class, "Coop record mode could not write shot " + n, ex);
        }
    }

    private static String read(String key) {
        try {
            return System.getProperty(key);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        return true;
    }

    @Override
    public void advance(float amount) {
        long now = System.currentTimeMillis();
        CoopFrameGapWatch.Hitch hitch = gapWatch.noteFrame(now);
        if (hitch != null) {
            CoopLog.info(CoopRecordMode.class, hitchLine(hitch, CoopRecordPacing.SHARED.lastJobAgo(now),
                    CoopRecordPacing.SHARED.quiet(now)));
        }
        tick("campaign", false);
    }

    /** The hitch line; its words are what the next two-Mac log is searched for. */
    static String hitchLine(CoopFrameGapWatch.Hitch hitch, String lastJob, boolean joinWindow) {
        return "Coop record hitch: " + hitch.gapMillis() + " ms between campaign frames"
                + (hitch.sinceLastLine() > 0 ? " (+" + hitch.sinceLastLine() + " more since the last line, worst "
                + hitch.worstSinceLastLine() + " ms)" : "")
                + "; last record job: " + lastJob + (joinWindow ? "; in the join window" : "");
    }
}
