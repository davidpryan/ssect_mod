package coop.ui;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import coop.util.CoopLog;

/**
 * Keeps a co-op game running while its window is in the background.
 *
 * <p><b>What vanilla does.</b> The game loop ({@code BaseGameState.traverse}) reads the
 * {@code idleWhileWindowNotVisible} setting every frame. While it is true and the window is not the
 * active one, the loop only sleeps 50 ms and pumps window messages whenever the campaign is paused,
 * always on the title screen, and in a battle while the battle is paused ({@code CombatState} checks
 * {@code CombatEngine.isPaused} first; RC9 bytecode). No {@code EveryFrameScript} runs, so the network
 * pump stops: nothing is accepted, read, answered or sent. An unpaused campaign or battle runs on in
 * the background either way.
 *
 * <p><b>Why co-op cannot live with it.</b> The lobby holds the campaign paused by design, so the
 * window without focus froze. With both games on one Mac, the guest's connection sat in the host's
 * accept backlog for as long as the guest window had focus, and the guest gave up after 30 seconds
 * ("The host's port answered but the session never started") while the host still read "Waiting for
 * a player to connect". On two machines the same thing happens to a host who switches to another app
 * while paused, and to the test bridge, which has to drive a window that does not have focus. It is
 * real play, not only a test convenience: a paused player who switches to a chat window for longer
 * than {@code CoopLinkQuality.DEAD_TCP_SILENCE_MILLIS} (15 s) would otherwise have the partner's game
 * call the link dead. The only cost is that a paused game keeps drawing frames while in the background.
 *
 * <p><b>What this does.</b> {@link SettingsAPI#setBoolean} writes the in-memory value the loop reads,
 * so this launch keeps running in the background. Nothing is written to the player's
 * {@code settings.json}, and a launch with no co-op role never reaches this class.
 * {@code -Dcoop.idleInBackground=true} keeps vanilla's idle.
 */
public final class CoopBackgroundRun {

    /** The vanilla {@code settings.json} key the game loop reads. */
    public static final String IDLE_SETTING = "idleWhileWindowNotVisible";

    /** {@code -Dcoop.idleInBackground=true} leaves vanilla's idle on. */
    public static final String KEEP_VANILLA_IDLE_PROPERTY = "coop.idleInBackground";

    /** Once per process: the setting outlives every campaign load in the same launch. */
    private static boolean applied;

    private CoopBackgroundRun() {
    }

    /**
     * Turns vanilla's background idle off for the rest of this launch.
     *
     * @param reason what made this launch a co-op one, for the log line
     * @return true when the setting is now off (this call or an earlier one)
     */
    public static synchronized boolean keepRunningInBackground(String reason) {
        if (applied) {
            return true;
        }
        SettingsAPI settings;
        try {
            settings = Global.getSettings();
        } catch (RuntimeException | LinkageError ex) {
            settings = null;
        }
        applied = apply(settings, reason, System.getProperty(KEEP_VANILLA_IDLE_PROPERTY));
        return applied;
    }

    /** The decision, separated from the statics so it can be tested. */
    static boolean apply(SettingsAPI settings, String reason, String keepVanillaIdle) {
        if (settings == null) {
            return false;
        }
        if (Boolean.parseBoolean(keepVanillaIdle == null ? "" : keepVanillaIdle.trim())) {
            CoopLog.info(CoopBackgroundRun.class, "Coop leaves vanilla's background idle on (-D"
                    + KEEP_VANILLA_IDLE_PROPERTY + "=true): this game stops running whenever its window"
                    + " is not the active one and the campaign is paused, the co-op lobby included");
            return false;
        }
        try {
            settings.setBoolean(IDLE_SETTING, Boolean.FALSE);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopBackgroundRun.class, "Coop could not turn off vanilla's background idle;"
                    + " click into a paused game's window to keep it running", ex);
            return false;
        }
        CoopLog.info(CoopBackgroundRun.class, "Coop keeps this game running while its window is in the"
                + " background (" + IDLE_SETTING + "=false for this launch, " + reason + "). Vanilla"
                + " stops a paused game whose window is not active, which froze the co-op lobby.");
        return true;
    }

    /** Test-only: forgets that the setting was applied. */
    static synchronized void resetForTests() {
        applied = false;
    }
}
