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
