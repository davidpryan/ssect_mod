package coop.debug;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Test bot: what {@code -Dcoop.selftest} asks for, and the timed steps of its {@code script} mode.
 * Pure (no engine types) so the schedule and the parsing are unit-tested.
 *
 * <p>{@code record}: every copy samples its own state every {@link #SAMPLE_SECONDS} and writes it to
 * {@code saves/common}; nothing in the game changes. {@code script}: the same recording, plus the
 * steps below once the session has been live for {@link #SETTLE_SECONDS}, each on its own side, timed
 * from that side's own session start. The two sides start within a few seconds of each other (the
 * lobby's Start), and the offline analyzer reads each step's own mark, so the gaps only need to be
 * longer than one 15-second treasury sync.
 */
public final class CoopSelfTestPlan {

    public static final String PROPERTY = "coop.selftest";

    public enum Mode { OFF, RECORD, SCRIPT }

    public enum Side { HOST, GUEST }

    /** One scripted step: who runs it, when (seconds after the settle time), and what. */
    public record Step(String name, Side side, int at, String verb, String argsJson) {
    }

    static final float SAMPLE_SECONDS = 2f;
    static final float FLUSH_SECONDS = 15f;
    static final float SHIPS_SECONDS = 30f;
    static final float MARKETS_SECONDS = 60f;
    static final float SETTLE_SECONDS = 20f;
    /** Samples per file: the engine caps a common file at 1 MB, and one sample is about 1 KB. */
    static final int SAMPLES_PER_CHUNK = 300;
    /** writeJSONToCommon refuses files over 1 MB; start a new file well before that (fleets with many fits). */
    static final int CHUNK_CHARS = 600_000;
    /**
     * Record mode's smaller files (issue #139): every flush rewrites the whole current file, so its
     * cost grew with the file, to a 600 KB rewrite every 15 s in the tenth minute of a play session.
     * Two minutes of samples per file keeps one flush to a few tens of KB; the analyzer merges files.
     */
    static final int RECORD_SAMPLES_PER_CHUNK = 60;
    static final int RECORD_CHUNK_CHARS = 150_000;

    /** Samples per file: smaller in record mode, where the flush shares the frame with real play. */
    static int samplesPerChunk(boolean recordMode) {
        return recordMode ? RECORD_SAMPLES_PER_CHUNK : SAMPLES_PER_CHUNK;
    }

    /** Characters per file before the next one starts; smaller in record mode. */
    static int chunkChars(boolean recordMode) {
        return recordMode ? RECORD_CHUNK_CHARS : CHUNK_CHARS;
    }

    /** The hullmod the refit step adds: any hull can take it, and it changes no slot. */
    static final String REFIT_HULLMOD = "reinforcedhull";

    private static final List<Step> SCRIPT;

    static {
        List<Step> steps = new ArrayList<>();
        steps.add(new Step("archon-on", Side.HOST, 0, "option", "{\"key\":\"coop.archonMode\",\"value\":\"true\"}"));
        steps.add(new Step("wallet-baseline", Side.HOST, 30, "mark", "{}"));
        steps.add(new Step("host-credits", Side.HOST, 35, "wallet", "{\"add\":1234}"));
        steps.add(new Step("guest-credits", Side.GUEST, 65, "wallet", "{\"add\":-567}"));
        steps.add(new Step("host-xp", Side.HOST, 95, "xp", "{\"add\":1500}"));
        steps.add(new Step("guest-xp", Side.GUEST, 125, "xp", "{\"add\":1500}"));
        steps.add(new Step("host-storypoint", Side.HOST, 155, "storypoints", "{\"add\":1}"));
        steps.add(new Step("guest-storypoint", Side.GUEST, 185, "storypoints", "{\"add\":-1}"));
        steps.add(new Step("host-gift-supplies", Side.HOST, 215, "gift", "{\"commodity\":\"supplies\",\"quantity\":10}"));
        steps.add(new Step("guest-gift-supplies", Side.GUEST, 245, "gift", "{\"commodity\":\"supplies\",\"quantity\":10}"));
        steps.add(new Step("guest-refit", Side.GUEST, 275, "refit-any", "{\"addHullmod\":\"" + REFIT_HULLMOD + "\"}"));
        steps.add(new Step("wallet-restore", Side.HOST, 335, "wallet-restore", "{}"));
        steps.add(new Step("archon-restore", Side.HOST, 345, "option-restore", "{\"key\":\"coop.archonMode\"}"));
        steps.add(new Step("host-done", Side.HOST, 355, "mark", "{}"));
        steps.add(new Step("guest-done", Side.GUEST, 355, "mark", "{}"));
        SCRIPT = Collections.unmodifiableList(steps);
    }

    private CoopSelfTestPlan() {
    }

    /** The mode a property value asks for. Unknown text means OFF, so a typo can never change a save. */
    public static Mode parse(String value) {
        if (value == null) {
            return Mode.OFF;
        }
        switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "record":
            case "on":
            case "true":
                return Mode.RECORD;
            case "script":
                return Mode.SCRIPT;
            default:
                return Mode.OFF;
        }
    }

    public static List<Step> script() {
        return SCRIPT;
    }

    /** Steps for one side, in order. */
    public static List<Step> script(Side side) {
        List<Step> out = new ArrayList<>();
        for (Step step : SCRIPT) {
            if (step.side() == side) {
                out.add(step);
            }
        }
        return out;
    }

    /**
     * The steps of this side due by {@code secondsLive} (seconds since this side's session went live),
     * starting from index {@code next} of {@link #script(Side)}. Returns the new next index, so a
     * caller runs each step exactly once even after a long frame.
     */
    public static int due(List<Step> sideSteps, int next, float secondsLive, List<Step> into) {
        int index = next;
        while (index < sideSteps.size() && secondsLive >= SETTLE_SECONDS + sideSteps.get(index).at()) {
            into.add(sideSteps.get(index));
            index++;
        }
        return index;
    }

    /** Seconds the whole script takes on a side, settle time included. */
    public static float length() {
        int last = 0;
        for (Step step : SCRIPT) {
            last = Math.max(last, step.at());
        }
        return SETTLE_SECONDS + last;
    }

    /** {@code coop_selftest_<run>_<chunk>.json}; the engine stores it as {@code ...json.data}. */
    public static String fileName(String runId, int chunk) {
        return "coop_selftest_" + runId + "_" + chunk + ".json";
    }

    /**
     * Where writeJSONToCommon puts a file, as a full path for the log: the saves folder from the
     * launch line, relative to the game's working folder unless it is absolute. Plain strings only,
     * because the script classloader refuses the java.io File class.
     */
    public static String commonPath(String workingDir, String savesSetting, String fileName) {
        String saves = savesSetting == null || savesSetting.isBlank() ? "saves" : savesSetting.trim().replace('\\', '/');
        String path = saves + "/common/" + fileName + ".data";
        if (path.startsWith("/") || path.matches("^[A-Za-z]:/.*") || workingDir == null || workingDir.isBlank()) {
            return path;
        }
        String base = workingDir.replace('\\', '/');
        return (base.endsWith("/") ? base : base + "/") + path;
    }

    public static String marketsFileName(String runId) {
        return "coop_selftest_" + runId + "_markets.json";
    }
}
