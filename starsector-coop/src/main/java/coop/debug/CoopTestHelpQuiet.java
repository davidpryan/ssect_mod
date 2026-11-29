package coop.debug;

import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/**
 * Holds the campaign's help popups back while the test bridge is on.
 *
 * <p>The first Mac run of the test runner stopped at one: after the battle the game put up "Your
 * fleet's supply consumption has just gone up!" (vanilla's campaign help,
 * {@code CampaignHelpManager.INCREASED_SUPPLY_USE_AFTER_BATTLE}). It is not an interaction dialog,
 * so no bridge verb sees or closes it, yet it counts as a dialog on screen: the run's save was
 * refused and the person had to press Dismiss. A test run trips several of these (over capacity
 * after a gift, low supplies, a bought ship), and nobody is there to read them.
 *
 * <p>So when a campaign loads in a launch with the bridge installed, and that campaign has its help
 * popups on, this turns them off through the engine's own switch
 * ({@code CampaignEngine.getCampaignHelp().setEnabled(false)}, both public on the RC9 classes;
 * checked with javap on starfarer_obf.jar, 2026-11-29). The switch is a saved field, so every save
 * is bracketed: on again in {@code beforeGameSave}, off again once the save is written (or failed).
 * The save file always carries what the player chose, and a launch without the bridge never comes
 * here. A campaign whose popups the player turned off is left alone.
 *
 * <p>Reached with {@link MethodHandles#publicLookup()}, as {@link CoopTestAutoDeploy} reaches the
 * combat engine. {@code -Dcoop.debug.bridge.keepHelpPopups=true} leaves the popups alone, for a
 * test of the popups themselves.
 */
public final class CoopTestHelpQuiet {

    public static final String KEEP_PROPERTY = "coop.debug.bridge.keepHelpPopups";
    static final String HELP_CLASS = "com.fs.starfarer.campaign.CampaignHelpManager";
    static final String GETTER = "getCampaignHelp";

    /** This launch turned the loaded campaign's help popups off and owes them back at every save. */
    private static boolean held;
    /** The help manager this holds, so the save bracket needs no second lookup. */
    private static Object heldManager;

    private CoopTestHelpQuiet() {
    }

    /** True while this launch holds the loaded campaign's help popups back. */
    public static boolean held() {
        return held;
    }

    /** A campaign has just loaded (after the bridge was installed, if it is going to be). */
    public static void onLoad(Object sector) {
        held = false;
        heldManager = null;
        if (!CoopAgentBridge.installed() || Boolean.getBoolean(KEEP_PROPERTY)) {
            return;
        }
        String why = hold(sector, helpType(sector));
        if (why == null) {
            CoopLog.warn(CoopTestHelpQuiet.class, "Coop test bridge: this campaign's help popups are held back"
                    + " while the bridge is on (they stop a test run); every save still stores them as on");
        } else if (!why.isEmpty()) {
            CoopLog.info(CoopTestHelpQuiet.class, "Coop test bridge: help popups left as they are (" + why + ")");
        }
    }

    /** The game is about to write a save: the campaign goes into the file with its popups on. */
    public static void beforeSave() {
        if (held) {
            set(heldManager, true);
        }
    }

    /** The save is written, or failed: back to quiet for the rest of the test session. */
    public static void afterSave() {
        if (held) {
            set(heldManager, false);
        }
    }

    /**
     * Turns the popups off when they are on. {@code null} when this now holds them, {@code ""} when
     * the player already had them off (nothing to do, nothing owed), else why it could not.
     */
    static String hold(Object sector, Class<?> helpType) {
        Object manager = manager(sector, helpType);
        if (manager == null) {
            return "this build has no campaign help switch";
        }
        Boolean on = enabled(manager);
        if (on == null) {
            return "the campaign help switch cannot be read";
        }
        if (!on) {
            return "";
        }
        String why = set(manager, false);
        if (why != null) {
            return why;
        }
        held = true;
        heldManager = manager;
        return null;
    }

    static void resetForTests() {
        held = false;
        heldManager = null;
    }

    private static Class<?> helpType(Object sector) {
        if (sector == null) {
            return null;
        }
        try {
            return Class.forName(HELP_CLASS, false, sector.getClass().getClassLoader());
        } catch (ClassNotFoundException | LinkageError | RuntimeException ex) {
            return null;
        }
    }

    /** The engine's help manager, or {@code null}. */
    static Object manager(Object sector, Class<?> helpType) {
        if (sector == null || helpType == null) {
            return null;
        }
        try {
            MethodHandle getter = MethodHandles.publicLookup().findVirtual(sector.getClass(), GETTER,
                    MethodType.methodType(helpType));
            return getter.invoke(sector);
        } catch (Throwable ex) {
            return null;
        }
    }

    static Boolean enabled(Object manager) {
        if (manager == null) {
            return null;
        }
        try {
            MethodHandle getter = MethodHandles.publicLookup().findVirtual(manager.getClass(), "isEnabled",
                    MethodType.methodType(boolean.class));
            return (boolean) getter.invoke(manager);
        } catch (Throwable ex) {
            return null;
        }
    }

    /** {@code null} when set, else why not. */
    static String set(Object manager, boolean on) {
        if (manager == null) {
            return "no campaign help manager";
        }
        try {
            MethodHandle setter = MethodHandles.publicLookup().findVirtual(manager.getClass(), "setEnabled",
                    MethodType.methodType(void.class, boolean.class));
            setter.invoke(manager, on);
            return null;
        } catch (Throwable ex) {
            return ex.getClass().getSimpleName() + (ex.getMessage() == null ? "" : ": " + ex.getMessage());
        }
    }
}
