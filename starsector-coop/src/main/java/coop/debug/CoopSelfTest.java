package coop.debug;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.net.CoopNetPump;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Test bot, self-driven: with {@code -Dcoop.selftest=record} (or {@code script}) each copy writes a
 * timeline of its own state into {@code saves/common/coop_selftest_<run>_<n>.json.data}, which the
 * offline analyzer ({@code coopbot analyze}) compares between host and guest afterwards. Nothing
 * outside the game drives it and nothing is listening on a socket.
 *
 * <p>Every sample is the same reading the bridge's {@code status} and {@code archon} verbs give, cut
 * down to what the analyzer compares; fleet fits every 30 s (and, on the host, the partner's mirrored
 * fits); market owners every 60 s. {@code script} mode also runs {@link CoopSelfTestPlan#script()}
 * on each side, through the same harness calls the bridge verbs use, and marks each step in the
 * timeline. Battles are recorded by {@link CoopTestHarnessCombatPlugin}'s census while this is on.
 *
 * <p>Transient, like the bridge: re-installed on every load and never written into a save. Absent or
 * unknown property values mean off: no script, no file, no log line.
 */
public final class CoopSelfTest implements EveryFrameScript {

    private static volatile CoopSelfTest active;

    /** Battle census rows from the combat plugin, collected while the campaign script is not running. */
    private static final List<JSONObject> PENDING_BATTLE_ROWS = new ArrayList<>();

    private final CoopSelfTestPlan.Mode mode;
    private final String runId;
    private final CoopAgentCommands.Context context;

    private float sinceSample = 0f;
    // Issue #139: the first file write and the first market dump are staggered after load (they used
    // to run on the first frame and then once a minute together); CoopRecordPacing keeps them apart.
    private float sinceFlush = CoopSelfTestPlan.FLUSH_SECONDS
            - CoopRecordPacing.firstDelayMillis(CoopRecordPacing.Job.TIMELINE) / 1000f;
    private float sinceShips = CoopSelfTestPlan.SHIPS_SECONDS;
    private float sinceMarkets = CoopSelfTestPlan.MARKETS_SECONDS
            - CoopRecordPacing.firstDelayMillis(CoopRecordPacing.Job.MARKETS) / 1000f;
    private int chunk = 0;
    private JSONArray samples = new JSONArray();
    private JSONArray marks = new JSONArray();
    private JSONArray battles = new JSONArray();
    private boolean dirty = false;

    // script mode
    private float secondsLive = -1f;
    private List<CoopSelfTestPlan.Step> sideSteps;
    private int nextStep = 0;
    private long walletBaseline = Long.MIN_VALUE;
    private String optionBefore;

    CoopSelfTest(CoopSelfTestPlan.Mode mode, String runId, CoopAgentCommands.Context context) {
        this.mode = mode;
        this.runId = runId;
        this.context = context;
    }

    /** Installs the recorder when the property asks for it. Called on every game load. */
    public static void install(SectorAPI sector) {
        CoopSelfTest previous = active;
        if (previous != null) {
            previous.flush("reload");
        }
        active = null;
        CoopSelfTestPlan.Mode mode = CoopSelfTestPlan.parse(System.getProperty(CoopSelfTestPlan.PROPERTY));
        if (mode == CoopSelfTestPlan.Mode.OFF && CoopRecordMode.on()) {
            mode = CoopSelfTestPlan.Mode.RECORD; // record mode keeps the state timeline too (issue #132)
        }
        if (mode == CoopSelfTestPlan.Mode.OFF) {
            return;
        }
        Objects.requireNonNull(sector, "sector");
        sector.removeTransientScriptsOfClass(CoopSelfTest.class);
        CoopSelfTest test = new CoopSelfTest(mode, String.valueOf(System.currentTimeMillis()),
                new CoopAgentBridge.LiveContext());
        sector.addTransientScript(test);
        active = test;
        firstWriteLogged = false;
        String first = CoopSelfTestPlan.fileName(test.runId, 0);
        CoopLog.warn(CoopSelfTest.class, "Coop selftest " + mode.name().toLowerCase(Locale.ROOT) + " on: writing "
                + "saves/common/" + first + ".data at " + CoopSelfTestPlan.commonPath(System.getProperty("user.dir"),
                System.getProperty("com.fs.starfarer.settings.paths.saves"), first)
                + (mode == CoopSelfTestPlan.Mode.SCRIPT
                ? "; the script changes credits, XP, story points, supplies and one ship fit, use a test campaign"
                : ""));
    }

    /** Whether a recorder is running, for the combat plugin's census. */
    static boolean recording() {
        return active != null;
    }

    /**
     * Called by the combat plugin, possibly many times per battle. Campaign scripts do not run in a
     * battle, so the recorder also writes from here: once as the battle starts (keeping the seconds
     * before it) and then every FLUSH_SECONDS, so quitting from a battle loses little.
     */
    static void battleRow(JSONObject row) {
        synchronized (PENDING_BATTLE_ROWS) {
            if (PENDING_BATTLE_ROWS.size() < 2000) {
                PENDING_BATTLE_ROWS.add(row);
            }
        }
        CoopSelfTest test = active;
        if (test == null) {
            return;
        }
        long now = System.currentTimeMillis();
        boolean starting = row != null && row.optLong("elapsed", -1L) == 0L;
        if (starting || now - test.lastCombatFlushMillis >= CoopSelfTestPlan.FLUSH_SECONDS * 1000L
                && CoopRecordPacing.SHARED.claim(CoopRecordPacing.Job.TIMELINE, now)) {
            test.lastCombatFlushMillis = now;
            try {
                test.drainBattleRows();
                test.flush("battle");
            } catch (RuntimeException | LinkageError | JSONException ex) {
                CoopLog.warn(CoopSelfTest.class, "Coop selftest could not write during the battle", ex);
            }
        }
    }

    private long lastCombatFlushMillis = 0L;
    private static boolean firstWriteLogged = false;

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        // Sampling has to go on while the lobby or a dialog holds the clock.
        return true;
    }

    @Override
    public void advance(float amount) {
        try {
            tick(Math.max(0f, Math.min(amount, 1f)));
        } catch (RuntimeException | LinkageError | JSONException ex) {
            CoopLog.warn(CoopSelfTest.class, "Coop selftest tick failed", ex);
        }
    }

    private void tick(float amount) throws JSONException {
        // amount is game-frame time and stops while paused; real seconds are what the samples need.
        float step = realSeconds();
        sinceSample += step;
        sinceFlush += step;
        sinceShips += step;
        sinceMarkets += step;
        drainBattleRows();
        if (sinceSample >= CoopSelfTestPlan.SAMPLE_SECONDS) {
            sinceSample = 0f;
            JSONObject sample = sample();
            if (sample != null) {
                samples.put(sample);
                dirty = true;
                if (mode == CoopSelfTestPlan.Mode.SCRIPT) {
                    script(sample, CoopSelfTestPlan.SAMPLE_SECONDS);
                }
            }
        }
        // A due write that the pacing holds back is asked for again next frame, not skipped.
        long now = System.currentTimeMillis();
        if (sinceMarkets >= CoopSelfTestPlan.MARKETS_SECONDS
                && CoopRecordPacing.SHARED.claim(CoopRecordPacing.Job.MARKETS, now)) {
            sinceMarkets = 0f;
            writeMarkets();
        } else if ((sinceFlush >= CoopSelfTestPlan.FLUSH_SECONDS
                || samples.length() >= CoopSelfTestPlan.samplesPerChunk(CoopRecordMode.on()))
                && CoopRecordPacing.SHARED.claim(CoopRecordPacing.Job.TIMELINE, now)) {
            sinceFlush = 0f;
            flush("periodic");
        }
    }

    private long lastRealMillis = -1L;

    private float realSeconds() {
        long now = System.currentTimeMillis();
        if (lastRealMillis < 0L) {
            lastRealMillis = now;
            return 0f;
        }
        long delta = now - lastRealMillis;
        lastRealMillis = now;
        // A long stall (alt-tab, a battle the script did not see) counts once, not as a flood.
        return Math.max(0f, Math.min(delta / 1000f, 10f));
    }

    // ---- sampling ------------------------------------------------------------------------------

    private JSONObject sample() throws JSONException {
        SectorAPI sector = context.sector();
        if (sector == null || sector.getPlayerFleet() == null) {
            return null;
        }
        JSONObject out = new JSONObject();
        out.put("t", System.currentTimeMillis());
        JSONObject status;
        JSONObject archon;
        try {
            status = CoopAgentCommands.status(new JSONObject(), context);
            archon = CoopTestHarness.archon(new JSONObject(), context);
        } catch (RuntimeException ex) {
            out.put("error", String.valueOf(ex));
            return out;
        }
        out.put("role", status.optString("role", ""));
        out.put("session", status.optBoolean("sessionActive", false));
        out.put("sessionId", status.optString("sessionId", ""));
        out.put("paused", status.optBoolean("paused", false));
        JSONObject clock = status.optJSONObject("clock");
        out.put("game", clock == null ? 0L : clock.optLong("timestamp", 0L));
        out.put("date", clock == null ? "" : clock.optString("date", ""));
        JSONObject fleet = status.optJSONObject("playerFleet");
        if (fleet != null) {
            out.put("loc", fleet.optString("locationId", ""));
            out.put("x", fleet.optDouble("x", 0d));
            out.put("y", fleet.optDouble("y", 0d));
        }
        for (String key : new String[]{"inForce", "jointMode", "policyVersion", "credits", "supplies",
                "fleetSize", "abilities", "stats", "treasuryRunning", "persistent"}) {
            if (archon.has(key)) {
                out.put(key, archon.get(key));
            }
        }
        if (sinceShips >= CoopSelfTestPlan.SHIPS_SECONDS) {
            sinceShips = 0f;
            out.put("ships", fits(CoopTestHarness.ships(new JSONObject().put("fleet", "own"), context)));
            if ("HOST".equals(out.optString("role"))) {
                try {
                    out.put("partnerShips", fits(CoopTestHarness.ships(new JSONObject().put("fleet", "partner"),
                            context)));
                } catch (RuntimeException ex) {
                    out.put("partnerShips", JSONObject.NULL);
                }
            }
        }
        return out;
    }

    /** The parts of each ship the analyzer compares: hull, mods, D-mods, weapons, wings, hull damage. */
    static JSONArray fits(JSONObject shipsAnswer) throws JSONException {
        JSONArray out = new JSONArray();
        JSONArray ships = shipsAnswer == null ? null : shipsAnswer.optJSONArray("ships");
        if (ships == null) {
            return out;
        }
        for (int i = 0; i < ships.length(); i++) {
            JSONObject ship = ships.optJSONObject(i);
            if (ship == null) {
                continue;
            }
            JSONObject row = new JSONObject();
            for (String key : new String[]{"memberId", "hullId", "flagship", "hullmods", "dmods", "weapons",
                    "wings", "hullFraction", "officer"}) {
                if (ship.has(key)) {
                    row.put(key, ship.get(key));
                }
            }
            out.put(row);
        }
        return out;
    }

    private void drainBattleRows() throws JSONException {
        synchronized (PENDING_BATTLE_ROWS) {
            for (JSONObject row : PENDING_BATTLE_ROWS) {
                battles.put(row);
            }
            if (!PENDING_BATTLE_ROWS.isEmpty()) {
                dirty = true;
            }
            PENDING_BATTLE_ROWS.clear();
        }
    }

    private void writeMarkets() {
        long startNanos = System.nanoTime();
        try {
            JSONObject markets = CoopAgentCommands.markets(new JSONObject(), context);
            markets.put("t", System.currentTimeMillis());
            markets.put("role", roleName());
            // The guest's hidden pirate bases go by other ids there; the analyzer must not call them missing.
            Object bases = CoopAgentCommands.status(new JSONObject(), context).opt("baseMarketIds");
            markets.put("baseMarketIds", bases == null ? JSONObject.NULL : bases);
            write(CoopSelfTestPlan.marketsFileName(runId), markets);
            if (CoopRecordMode.on()) {
                CoopLog.info(CoopSelfTest.class, "Coop record market dump in "
                        + (System.nanoTime() - startNanos) / 1_000_000L + " ms");
            }
        } catch (RuntimeException | JSONException ex) {
            // No campaign yet, or no markets verb data: the next minute tries again.
        }
    }

    // ---- script mode ---------------------------------------------------------------------------

    private void script(JSONObject sample, float elapsed) throws JSONException {
        if (!sample.optBoolean("session", false)) {
            return;
        }
        if (secondsLive < 0f) {
            secondsLive = 0f;
            String role = sample.optString("role", "");
            java.net.InetAddress partner = partnerAddress();
            if (!CoopTestTools.sameComputer(partner)) {
                // The script changes credits, XP, story points, supplies and a ship's fit, and a flag
                // left on the launch line after a test would otherwise run it on a real campaign. A
                // test run is two copies on one computer; real play is two computers.
                sideSteps = List.of();
                String why = "the partner is on another computer (" + (partner == null ? "unknown"
                        : partner.getHostAddress()) + "); the script only runs with both games on this"
                        + " computer, so it changes nothing here. Recording goes on.";
                mark("script-refused", false, why);
                CoopLog.warn(CoopSelfTest.class, "Coop selftest script refused: " + why);
                return;
            }
            sideSteps = CoopSelfTestPlan.script("HOST".equals(role) ? CoopSelfTestPlan.Side.HOST
                    : CoopSelfTestPlan.Side.GUEST);
            mark("script-start", true, "role=" + role + " steps=" + sideSteps.size());
        } else {
            secondsLive += elapsed;
        }
        List<CoopSelfTestPlan.Step> due = new ArrayList<>();
        nextStep = CoopSelfTestPlan.due(sideSteps, nextStep, secondsLive, due);
        for (CoopSelfTestPlan.Step step : due) {
            run(step, sample);
        }
    }

    /** The address the session's partner is connected from, or null when none can be read. */
    private java.net.InetAddress partnerAddress() {
        try {
            CoopNetPump pump = context.pump();
            coop.net.CoopNetService service = pump == null ? null : pump.netServiceForBridge();
            return service == null ? null : service.activePeerAddress();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private void run(CoopSelfTestPlan.Step step, JSONObject sample) throws JSONException {
        JSONObject args = new JSONObject(step.argsJson());
        try {
            JSONObject result;
            switch (step.verb()) {
                case "mark" -> {
                    if ("wallet-baseline".equals(step.name())) {
                        walletBaseline = sample.optLong("credits", Long.MIN_VALUE);
                    }
                    result = new JSONObject().put("credits", sample.opt("credits"));
                }
                case "option" -> {
                    result = CoopTestHarness.option(args, context);
                    optionBefore = result.optString("before", "false");
                }
                case "option-restore" -> {
                    String value = optionBefore == null ? "false" : optionBefore;
                    result = CoopTestHarness.option(new JSONObject().put("key", args.getString("key"))
                            .put("value", value), context);
                }
                case "wallet" -> result = CoopTestHarness.wallet(args, context);
                case "wallet-restore" -> {
                    long now = sample.optLong("credits", walletBaseline);
                    if (walletBaseline == Long.MIN_VALUE || now == walletBaseline) {
                        result = new JSONObject().put("skipped", "nothing to restore");
                    } else {
                        result = CoopTestHarness.wallet(new JSONObject().put("add", walletBaseline - now), context);
                    }
                }
                case "xp" -> result = CoopTestHarness.xp(args, context);
                case "storypoints" -> result = CoopTestHarness.storypoints(args, context);
                case "gift" -> result = CoopTestHarness.gift(args, context);
                case "refit-any" -> result = refitAny(args.getString("addHullmod"));
                default -> throw new IllegalStateException("unknown step verb " + step.verb());
            }
            mark(step.name(), true, result.toString());
        } catch (RuntimeException | JSONException ex) {
            mark(step.name(), false, String.valueOf(ex));
        }
    }

    private JSONObject refitAny(String hullmod) throws JSONException {
        JSONArray ships = CoopTestHarness.ships(new JSONObject().put("fleet", "own"), context).optJSONArray("ships");
        if (ships != null) {
            for (int i = 0; i < ships.length(); i++) {
                JSONObject ship = ships.getJSONObject(i);
                JSONArray mods = ship.optJSONArray("hullmods");
                boolean has = false;
                for (int j = 0; mods != null && j < mods.length(); j++) {
                    has |= hullmod.equals(mods.optString(j));
                }
                if (!ship.optBoolean("flagship", false) && !has) {
                    JSONObject done = CoopTestHarness.refit(new JSONObject().put("memberId", ship.getString("memberId"))
                            .put("addHullmod", hullmod), context);
                    // Short, so the analyzer finds the hull within the mark's 600 characters.
                    return new JSONObject().put("hullId", ship.optString("hullId")).put("memberId",
                            ship.getString("memberId")).put("addHullmod", hullmod)
                            .put("alreadyHad", done.optBoolean("alreadyHad", false));
                }
            }
        }
        throw new IllegalStateException("no non-flagship ship without " + hullmod);
    }

    private void mark(String name, boolean ok, String detail) throws JSONException {
        JSONObject row = new JSONObject();
        row.put("t", System.currentTimeMillis());
        row.put("step", name);
        row.put("ok", ok);
        row.put("detail", detail == null ? "" : (detail.length() > 600 ? detail.substring(0, 600) : detail));
        marks.put(row);
        dirty = true;
        CoopLog.info(CoopSelfTest.class, "Coop selftest step " + name + (ok ? " ok: " : " FAILED: ") + detail);
    }

    // ---- files ---------------------------------------------------------------------------------

    private String roleName() {
        CoopNetPump pump = context.pump();
        return CoopTestHarness.roleOf(pump).name();
    }

    private void flush(String why) {
        if (!dirty) {
            return;
        }
        long startNanos = System.nanoTime();
        try {
            JSONObject file = new JSONObject();
            file.put("format", 1);
            file.put("runId", runId);
            file.put("chunk", chunk);
            file.put("mode", mode.name().toLowerCase(Locale.ROOT));
            file.put("role", roleName());
            file.put("why", why);
            file.put("samples", samples);
            file.put("marks", marks);
            file.put("battles", battles);
            write(CoopSelfTestPlan.fileName(runId, chunk), file);
            dirty = false;
            String text = file.toString();   // the game's org.json returns null when it cannot serialize
            boolean record = CoopRecordMode.on();
            if (record) {
                CoopLog.info(CoopSelfTest.class, "Coop record timeline write (" + why + "): chunk " + chunk + ", "
                        + (text == null ? "?" : String.valueOf(text.length() / 1024)) + " KB in "
                        + (System.nanoTime() - startNanos) / 1_000_000L + " ms");
            }
            if (samples.length() >= CoopSelfTestPlan.samplesPerChunk(record)
                    || text == null || text.length() >= CoopSelfTestPlan.chunkChars(record)) {
                chunk++;
                samples = new JSONArray();
                marks = new JSONArray();
                battles = new JSONArray();
            }
        } catch (RuntimeException | JSONException ex) {
            CoopLog.warn(CoopSelfTest.class, "Coop selftest could not build its file", ex);
        }
    }

    private static void write(String name, JSONObject json) {
        try {
            SettingsAPI settings = Global.getSettings();
            settings.writeJSONToCommon(name, json, false);
            if (!firstWriteLogged) {
                firstWriteLogged = true;
                CoopLog.info(CoopSelfTest.class, "Coop selftest wrote " + name + ".data, the first file of this run");
            }
        } catch (Throwable ex) {
            // writeJSONToCommon declares IOException; the script classloader forbids naming it.
            CoopLog.warn(CoopSelfTest.class, "Coop selftest could not write " + name, ex);
        }
    }
}
