package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.net.CoopConnectionRole;
import coop.net.CoopNetPump;
import coop.net.CoopNetService;
import coop.net.CoopNetStartupConfig;
import coop.ui.CoopBackgroundRun;
import coop.ui.CoopDismissableDialog;
import coop.ui.CoopLobbyDialog;
import coop.ui.CoopTestRunNotice;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Verbs for the semi-automated two-window test (archon-coop/test-bot, {@code coopbot drive}). They
 * exist only with the bridge, {@code -Dcoop.debug.bridge=<port>}, and the runner's launch line
 * allows them by name ({@code -Dcoop.debug.bridge.verbs=test}, see {@link CoopBridgeAccess}).
 *
 * <table>
 *   <tr><th>verb</th><th>args</th><th>what</th></tr>
 *   <tr><td>hello</td><td>none</td><td>who this game is: role, screen, campaign loaded, session live,
 *       player name, whether its window keeps running in the background, the verbs it answers</td></tr>
 *   <tr><td>connect</td><td>none</td><td>where the connection stands, as a named stage with a hint:
 *       listening, TCP up, lobby open, session live; never polls the socket itself</td></tr>
 *   <tr><td>press</td><td>{text?}</td><td>the open dialog's options, or press one by its visible text
 *       ({@code "#1"} is the first enabled one), exactly as a click would</td></tr>
 *   <tr><td>combat</td><td>none</td><td>during a battle: ships on the field, who flies what, the
 *       deployment screen, the armed test script</td></tr>
 *   <tr><td>notice</td><td>{text, yourTurn?, ttl?}</td><td>the runner's line on this game's screen</td></tr>
 *   <tr><td>moveaway</td><td>{fromX?, fromY?, distance?, travel?}</td><td>puts this game's own fleet away
 *       from a point in the same location (before the Teleport to Partner check); with travel, sends it
 *       there at its own speed instead (for a burst of a fleet on the move)</td></tr>
 *   <tr><td>screenshot</td><td>{label?, width?, quality?}</td><td>arms one shot of this game's own frame
 *       for the next drawn frame; answers its id</td></tr>
 *   <tr><td>screenshotget</td><td>{id}</td><td>that shot: pending, or a JPEG in Base64 with its size,
 *       or why it failed or was missed</td></tr>
 *   <tr><td>burst</td><td>{label?, seconds?, fps?, width?, quality?, stop?}</td><td>starts a burst: a
 *       trace row every drawn frame and a small picture {@code fps} times a second
 *       ({@link CoopTestBurst}); stop ends one early</td></tr>
 *   <tr><td>burstget</td><td>{rowFrom?, shotFrom?, eventFrom?, maxShots?}</td><td>the burst's state and
 *       a page of its rows, events and pictures</td></tr>
 * </table>
 */
public final class CoopTestDrive {

    /** Bumped when a verb's shape changes, so the runner can refuse a build it does not understand. */
    public static final int VERSION = 1;

    private CoopTestDrive() {
    }

    static void register(Map<String, CoopAgentCommands.Handler> map) {
        map.put("hello", CoopTestDrive::hello);
        map.put("connect", CoopTestDrive::connect);
        map.put("press", CoopTestDrive::press);
        map.put("combat", CoopTestDrive::combat);
        map.put("notice", CoopTestDrive::notice);
        map.put("moveaway", CoopTestDrive::moveaway);
        map.put("screenshot", CoopTestDrive::screenshot);
        map.put("screenshotget", CoopTestDrive::screenshotget);
        map.put("burst", CoopTestDrive::burst);
        map.put("burstget", CoopTestDrive::burstget);
        // The shared-campaign trade check's dock and trade (test,campaign verbs only).
        CoopTestCampaign.register(map);
        CoopTestFactionShare.register(map);
        // The shared-missions check: missions (read, test verbs), missionseed (test,campaign only).
        CoopTestMissions.register(map);
        // The expanded run's test-campaign mark and seeding (test,campaign,full verbs only).
        CoopTestSeed.register(map);
    }

    // ---- hello --------------------------------------------------------------------------------------

    static JSONObject hello(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        JSONObject out = new JSONObject();
        out.put("driveVersion", VERSION);
        out.put("harnessVersion", CoopTestHarness.VERSION);
        out.put("build", buildStamp());
        String state = CoopAgentCommands.currentStateName();
        out.put("state", state);
        SectorAPI sector = safeSector(context);
        out.put("campaignLoaded", sector != null);
        CoopNetPump pump = "COMBAT".equals(state) ? null : context.pump();
        out.put("role", roleName(pump));
        out.put("handshakeDone", pump != null && pump.gameplaySessionActiveForBridge());
        out.put("sessionActive", pump != null && pump.sessionPlayableForBridge());
        out.put("player", playerName(sector));
        out.put("bridgePort", CoopAgentBridge.activePort());
        out.put("idleWhileWindowNotVisible", idleSetting());
        out.put("keepsRunningInBackground", Boolean.FALSE.equals(idleSetting()));
        out.put("verbs", verbList());
        // The campaign's help popups are held back for this test session (CoopTestHelpQuiet).
        out.put("helpPopupsHeld", CoopTestHelpQuiet.held());
        return out;
    }

    static String buildStamp() {
        try {
            return coop.build.CoopBuildInfo.VERSION + " " + coop.build.CoopBuildInfo.GIT_COMMIT;
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    /** The vanilla idle setting as the game loop reads it now, or {@code null} when it cannot be read. */
    static Boolean idleSetting() {
        try {
            return Global.getSettings().getBoolean(CoopBackgroundRun.IDLE_SETTING);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static Object verbList() {
        Set<String> allowed = CoopBridgeAccess.fromSystemProperties().allowedVerbs();
        return allowed == null ? "all" : new JSONArray(allowed);
    }

    // ---- connect ------------------------------------------------------------------------------------

    static JSONObject connect(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        JSONObject out = new JSONObject();
        String state = CoopAgentCommands.currentStateName();
        CoopNetPump pump = "COMBAT".equals(state) ? null : context.pump();
        SectorAPI sector = "COMBAT".equals(state) ? null : safeSector(context);
        String role = roleName(pump);
        // Past the lobby, not just past the handshake: the handshake finishes while the lobby still
        // waits for Ready and Start, and a runner that took it for a live session never pressed them.
        boolean handshake = pump != null && pump.gameplaySessionActiveForBridge();
        boolean session = pump != null && pump.sessionPlayableForBridge();
        CoopNetService service = pump == null ? null : pump.netServiceForBridge();
        Map<String, Object> link = service == null ? null : service.bridgeLinkSummary();
        InteractionDialogPlugin plugin = dialogPlugin(sector);
        boolean lobbyOpen = plugin instanceof CoopLobbyDialog;

        out.put("state", state);
        out.put("role", role);
        out.put("handshakeDone", handshake);
        out.put("sessionActive", session);
        out.put("lobbyOpen", lobbyOpen);
        out.put("lobbyActions", lobbyOpen ? new JSONArray(((CoopLobbyDialog) plugin).harnessAvailable()) : new JSONArray());
        out.put("dialog", dialogTitle(plugin));
        out.put("link", link == null ? JSONObject.NULL : new JSONObject(link));
        out.put("idleWhileWindowNotVisible", idleSetting());

        Stage stage = stageOf(state, role, session, lobbyOpen, link);
        out.put("stage", stage.name().toLowerCase(Locale.ROOT));
        out.put("hint", stage.hint);
        return out;
    }

    /** Where a connect stands, in the order a good one moves through them. */
    enum Stage {
        NOT_IN_CAMPAIGN("Load the co-op save (or start the New Game) in this window."),
        NO_ROLE("This game has no co-op role on its launch line; run coop-mac.sh role APP host|guest."),
        NO_PUMP("The campaign is loaded but the co-op pump is not running yet; wait a few seconds."),
        HOST_NOT_LISTENING("The host has a role but is not listening; look for 'Unable to start coop TCP host' in its log."),
        HOST_WAITING("The host is listening and no guest has connected yet. Load the campaign in the guest window."),
        GUEST_CONNECTING("The guest is trying to reach the host; it retries until the host listens."),
        LOBBY("Both games are connected and in the lobby: the guest presses Ready, then the host presses Start."),
        HANDSHAKE("Connected, and no lobby on screen: it has not opened yet (seed check, first snapshot) or has"
                + " just closed and the session is starting."),
        SESSION_LIVE("The session is live: past the lobby and playing.");

        final String hint;

        Stage(String hint) {
            this.hint = hint;
        }
    }

    /**
     * Pure, so every branch is unit-tested without a game. {@code session} is "past the lobby"
     * ({@link CoopNetPump#sessionPlayableForBridge()}); an open lobby is never a live session.
     */
    static Stage stageOf(String state, String role, boolean session, boolean lobbyOpen, Map<String, Object> link) {
        if (session && !lobbyOpen) {
            return Stage.SESSION_LIVE;
        }
        if (!"CAMPAIGN".equals(state)) {
            return Stage.NOT_IN_CAMPAIGN;
        }
        if ("NONE".equals(role)) {
            return Stage.NO_ROLE;
        }
        if (link == null) {
            return Stage.NO_PUMP;
        }
        boolean tcp = Boolean.TRUE.equals(link.get("tcpConnected"));
        if ("HOST".equals(role)) {
            if (!Boolean.TRUE.equals(link.get("listening"))) {
                return Stage.HOST_NOT_LISTENING;
            }
            if (!tcp) {
                return Stage.HOST_WAITING;
            }
        } else if (!tcp) {
            return Stage.GUEST_CONNECTING;
        }
        return lobbyOpen ? Stage.LOBBY : Stage.HANDSHAKE;
    }

    // ---- press --------------------------------------------------------------------------------------

    static JSONObject press(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        SectorAPI sector = safeSector(context);
        if (sector == null) {
            throw new IllegalStateException("no campaign loaded");
        }
        InteractionDialogAPI dialog = CoopTestHarness.currentDialog(sector);
        InteractionDialogPlugin plugin = dialog == null ? null : dialog.getPlugin();
        JSONObject out = new JSONObject();
        out.put("open", dialog != null);
        out.put("dialog", dialogTitle(plugin));
        out.put("options", new JSONArray(optionsOf(plugin)));
        String text = args.optString("text", "").trim();
        if (text.isEmpty()) {
            return out;
        }
        if (dialog == null) {
            throw new IllegalStateException("no dialog open to press '" + text + "' on");
        }
        boolean pressed;
        if (plugin instanceof CoopLobbyDialog lobby) {
            pressed = lobby.pressForHarness(text.toLowerCase(Locale.ROOT));
        } else if (plugin instanceof CoopDismissableDialog coop && !coop.bridgeOptions().isEmpty()) {
            pressed = coop.bridgePress(text);
        } else {
            Object data = CoopTestHarness.optionData(plugin, dialog.getOptionPanel(), text);
            pressed = data != null;
            if (pressed) {
                plugin.optionSelected(null, data);
            }
        }
        out.put("pressed", pressed);
        out.put("text", text);
        coop.util.CoopLog.info(CoopTestDrive.class, "Coop harness press '" + text + "' on "
                + out.optString("dialog") + " pressed=" + pressed);
        InteractionDialogAPI after = CoopTestHarness.currentDialog(sector);
        InteractionDialogPlugin afterPlugin = after == null ? null : after.getPlugin();
        out.put("openAfter", after != null);
        out.put("dialogAfter", dialogTitle(afterPlugin));
        out.put("optionsAfter", new JSONArray(optionsOf(afterPlugin)));
        return out;
    }

    static List<String> optionsOf(InteractionDialogPlugin plugin) {
        if (plugin instanceof CoopLobbyDialog lobby) {
            return lobby.harnessAvailable();
        }
        if (plugin instanceof CoopDismissableDialog coop) {
            try {
                return coop.bridgeOptions();
            } catch (RuntimeException | LinkageError ex) {
                return List.of();
            }
        }
        return List.of();
    }

    // ---- combat -------------------------------------------------------------------------------------

    static JSONObject combat(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        if (!"COMBAT".equals(CoopAgentCommands.currentStateName())) {
            JSONObject out = new JSONObject();
            out.put("inCombat", false);
            out.put("lastRun", CoopTestHarnessCombatPlugin.lastRunSummary());
            return out;
        }
        return CoopTestHarnessCombatPlugin.combatReport();
    }

    // ---- notice -------------------------------------------------------------------------------------

    /**
     * Puts the runner's line on this game's screen ({@link CoopTestRunNotice}): the campaign HUD row,
     * a battle message in combat, and with {@code yourTurn} a campaign message too, so the person sees
     * what the run is doing and what it waits for in the window it waits on. Blank text clears it.
     * Answers in combat as well (the runner's "deploy your ships" is a battle-time line).
     */
    static JSONObject notice(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        String text = args.optString("text", "");
        boolean turn = args.optBoolean("yourTurn", false);
        double ttlSeconds = args.optDouble("ttl", CoopTestRunNotice.DEFAULT_TTL_MILLIS / 1000d);
        if (!(ttlSeconds > 0d) || ttlSeconds * 1000d > CoopTestRunNotice.MAX_TTL_MILLIS) {
            throw new IllegalArgumentException("ttl must be 1.." + CoopTestRunNotice.MAX_TTL_MILLIS / 1000L
                    + " seconds, got " + ttlSeconds);
        }
        long now = System.currentTimeMillis();
        CoopTestRunNotice.show(text, turn, Math.round(ttlSeconds * 1000d), now);
        String shown = CoopTestRunNotice.current(now);
        boolean messaged = false;
        if (turn && !shown.isEmpty() && "CAMPAIGN".equals(CoopAgentCommands.currentStateName())) {
            SectorAPI sector = safeSector(context);
            try {
                if (sector != null && sector.getCampaignUI() != null) {
                    sector.getCampaignUI().addMessage(shown, TURN_COLOR);
                    messaged = true;
                }
            } catch (RuntimeException | LinkageError ex) {
                // The HUD row still shows it; a message feed that refuses is not worth a failed step.
            }
        }
        if (!shown.isEmpty()) {
            coop.util.CoopLog.info(CoopTestDrive.class, "Coop test run notice" + (turn ? " (your turn)" : "")
                    + ": " + shown);
        }
        JSONObject out = new JSONObject();
        out.put("shown", shown);
        out.put("yourTurn", turn && !shown.isEmpty());
        out.put("messaged", messaged);
        return out;
    }

    /** The "your turn" colour: the HUD's, the message feed's and the battle message's. */
    static final java.awt.Color TURN_COLOR = CoopTestRunNotice.TURN_COLOR;

    // ---- screenshot ---------------------------------------------------------------------------------

    /**
     * Arms one shot of this game's own frame ({@link CoopTestScreenshot}); the runner collects it with
     * {@code screenshotget}. In a battle it also adds the one-shot plugin that takes it above every
     * other battle overlay. Answers in combat as well.
     */
    static JSONObject screenshot(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        int width = args.optInt("width", CoopTestScreenshot.DEFAULT_WIDTH);
        double quality = args.optDouble("quality", CoopTestScreenshot.DEFAULT_QUALITY);
        if (width < CoopTestScreenshot.MIN_WIDTH || width > CoopTestScreenshot.MAX_WIDTH) {
            throw new IllegalArgumentException("width must be " + CoopTestScreenshot.MIN_WIDTH + ".."
                    + CoopTestScreenshot.MAX_WIDTH + ", got " + width);
        }
        if (!(quality >= CoopTestScreenshot.MIN_QUALITY && quality <= CoopTestScreenshot.MAX_QUALITY)) {
            throw new IllegalArgumentException("quality must be " + CoopTestScreenshot.MIN_QUALITY + ".."
                    + CoopTestScreenshot.MAX_QUALITY + ", got " + quality);
        }
        String state = CoopAgentCommands.currentStateName();
        CoopTestScreenshot.Request request = CoopTestScreenshot.arm(args.optString("label", ""), width,
                (float) quality, System.currentTimeMillis());
        boolean battleLayer = "COMBAT".equals(state) && CoopTestScreenshotCombatPlugin.addToBattle();
        JSONObject out = new JSONObject();
        out.put("id", request.id());
        out.put("label", request.label());
        out.put("state", state);
        out.put("width", request.width());
        out.put("battleLayer", battleLayer);
        return out;
    }

    /** The shot {@code screenshot} armed: pending, ready (Base64 JPEG), failed or missed. */
    static JSONObject screenshotget(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        if (!args.has("id")) {
            throw new IllegalArgumentException("screenshotget needs the id screenshot answered");
        }
        CoopTestScreenshot.Shot shot = CoopTestScreenshot.fetch(args.getInt("id"), System.currentTimeMillis());
        JSONObject out = new JSONObject();
        out.put("id", shot.id());
        out.put("state", shot.state());
        out.put("label", shot.label());
        out.put("where", shot.where());
        if ("ready".equals(shot.state())) {
            out.put("width", shot.width());
            out.put("height", shot.height());
            out.put("sourceWidth", shot.sourceWidth());
            out.put("sourceHeight", shot.sourceHeight());
            out.put("takenAt", shot.takenAtMillis());
            out.put("jpegBase64", shot.jpegBase64());
        }
        if (shot.error() != null) {
            out.put("error", shot.error());
        }
        return out;
    }

    // ---- moveaway -----------------------------------------------------------------------------------

    /** How far {@code moveaway} puts the fleet when the runner names no distance. */
    static final double MOVEAWAY_DEFAULT = 3000d;
    static final double MOVEAWAY_MIN = 500d;
    static final double MOVEAWAY_MAX = 20000d;

    /**
     * Puts this game's own fleet {@code distance} units away in the same location, away from
     * {@code fromX, fromY} (the partner, which the runner reads from the other game) and stops it
     * there. For the Teleport to Partner check: a new game starts both fleets on one spot, and a jump
     * between fleets that are already together proves nothing. The first Mac run had the person click
     * the map for it; this is the same move without the click.
     *
     * <p>Own fleet only, same location only, never mid-jump or with a dialog open, and only while the
     * session is past the lobby. Its new position reaches the partner the way every move does.
     */
    static JSONObject moveaway(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        if (!"CAMPAIGN".equals(CoopAgentCommands.currentStateName())) {
            throw new IllegalStateException("moveaway needs the campaign map on screen");
        }
        SectorAPI sector = safeSector(context);
        if (sector == null || sector.getPlayerFleet() == null) {
            throw new IllegalStateException("no campaign loaded");
        }
        CoopNetPump pump = context.pump();
        if (pump == null || !pump.sessionPlayableForBridge()) {
            throw new IllegalStateException("moveaway needs a session past the lobby");
        }
        if (dialogPlugin(sector) != null) {
            throw new IllegalStateException("close the open dialog first");
        }
        com.fs.starfarer.api.campaign.CampaignFleetAPI fleet = sector.getPlayerFleet();
        if (fleet.isInHyperspaceTransition()) {
            throw new IllegalStateException("the fleet is in a jump; try again once it lands");
        }
        double distance = args.optDouble("distance", MOVEAWAY_DEFAULT);
        if (!(distance >= MOVEAWAY_MIN && distance <= MOVEAWAY_MAX)) {
            throw new IllegalArgumentException("distance must be " + (int) MOVEAWAY_MIN + ".." + (int) MOVEAWAY_MAX
                    + ", got " + distance);
        }
        float fromX = fleet.getLocation().x;
        float fromY = fleet.getLocation().y;
        float[] to = awayPoint(fromX, fromY, args.optDouble("fromX", Double.NaN),
                args.optDouble("fromY", Double.NaN), distance);
        boolean travel = args.optBoolean("travel", false);
        if (!travel) {
            fleet.setLocation(to[0], to[1]);
        }
        // With travel the fleet flies there at its own speed, as after a click on that spot.
        fleet.setMoveDestination(to[0], to[1]);
        String where = String.valueOf(coop.fleet.CoopLocations.keyOf(fleet.getContainingLocation()));
        coop.util.CoopLog.info(CoopTestDrive.class, "Coop harness moveaway" + (travel ? " (travel)" : "")
                + ": own fleet in " + where + " from ("
                + Math.round(fromX) + ", " + Math.round(fromY) + ") to (" + Math.round(to[0]) + ", "
                + Math.round(to[1]) + ")");
        JSONObject out = new JSONObject();
        out.put("locationId", where);
        JSONObject from = new JSONObject();
        from.put("x", Math.round(fromX));
        from.put("y", Math.round(fromY));
        out.put("from", from);
        out.put("x", Math.round(to[0]));
        out.put("y", Math.round(to[1]));
        out.put("distance", Math.round(distance));
        out.put("travel", travel);
        return out;
    }

    // ---- burst --------------------------------------------------------------------------------------

    /** Starts (or with {@code stop}, ends) a burst of per-frame rows and pictures ({@link CoopTestBurst}). */
    static JSONObject burst(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        if (args.optBoolean("stop", false)) {
            return CoopTestBurst.stop();
        }
        CoopTestBurstFrame.reset();
        return CoopTestBurst.start(args.optString("label", ""),
                args.optDouble("seconds", CoopTestBurst.DEFAULT_SECONDS),
                args.optDouble("fps", CoopTestBurst.DEFAULT_SHOT_FPS),
                args.optInt("width", CoopTestBurst.DEFAULT_WIDTH),
                args.optDouble("quality", CoopTestBurst.DEFAULT_QUALITY),
                System.nanoTime());
    }

    /** The burst's state and one page of its rows, events and pictures. */
    static JSONObject burstget(JSONObject args, CoopAgentCommands.Context context) throws JSONException {
        return CoopTestBurst.fetch(args.optInt("rowFrom", 0), args.optInt("shotFrom", 0),
                args.optInt("maxShots", CoopTestBurst.MAX_SHOTS_PER_FETCH), args.optInt("eventFrom", 0));
    }

    /**
     * {@code distance} from (x, y), directly away from (awayX, awayY); straight +x when that point is
     * missing or on top of (x, y), so two runs of the same request land in the same place. Pure.
     */
    static float[] awayPoint(float x, float y, double awayX, double awayY, double distance) {
        double dx = 1d;
        double dy = 0d;
        if (Double.isFinite(awayX) && Double.isFinite(awayY)) {
            double vx = x - awayX;
            double vy = y - awayY;
            double length = Math.hypot(vx, vy);
            if (length >= 1d) {
                dx = vx / length;
                dy = vy / length;
            }
        }
        return new float[]{(float) (x + dx * distance), (float) (y + dy * distance)};
    }

    // ---- helpers ------------------------------------------------------------------------------------

    static String roleName(CoopNetPump pump) {
        if (pump != null && pump.netServiceForBridge() != null) {
            CoopConnectionRole role = pump.netServiceForBridge().role();
            if (role != null && role != CoopConnectionRole.NONE) {
                return role.name();
            }
        }
        try {
            CoopConnectionRole configured = CoopNetStartupConfig.fromSystemProperties().role();
            return configured == null ? "NONE" : configured.name();
        } catch (RuntimeException | LinkageError ex) {
            return "NONE";
        }
    }

    private static SectorAPI safeSector(CoopAgentCommands.Context context) {
        try {
            return context.sector();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static String playerName(SectorAPI sector) {
        try {
            return sector == null || sector.getPlayerPerson() == null ? ""
                    : String.valueOf(sector.getPlayerPerson().getNameString());
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    private static InteractionDialogPlugin dialogPlugin(SectorAPI sector) {
        if (sector == null) {
            return null;
        }
        try {
            InteractionDialogAPI dialog = CoopTestHarness.currentDialog(sector);
            return dialog == null ? null : dialog.getPlugin();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    static String dialogTitle(InteractionDialogPlugin plugin) {
        if (plugin == null) {
            return "";
        }
        if (plugin instanceof CoopDismissableDialog coop) {
            try {
                return coop.bridgeTitle();
            } catch (RuntimeException | LinkageError ex) {
                return plugin.getClass().getSimpleName();
            }
        }
        return plugin.getClass().getSimpleName();
    }
}
