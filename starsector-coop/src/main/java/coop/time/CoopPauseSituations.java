package coop.time;

import coop.config.CoopOptionsRegistry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Issues #142, #145 and #146: which of one player's screens pause the partner's game.
 *
 * <p>Each frame the pump reads what this player has on screen into a {@link Screen}, sorts it into
 * one {@link Situation}, and asks {@link #pausesPartner} whether that situation stops the shared
 * clock. The answer comes from the host's campaign policy: a master switch,
 * {@link CoopOptionsRegistry#PAUSE_PARTNER_MENUS}, and one switch per situation. The table of every
 * situation, with the reasons for each default, is {@code docs/PAUSE_SITUATIONS.md}.
 *
 * <p>Two situations have no switch on purpose: a dialog at a market ({@link Situation#MARKET_DIALOG})
 * always pauses, because the Phase 12 market model trades against the state at the moment the
 * dialog opened, and {@link Situation#NONE} never does. Battles, the reconnect hold, the lobby hold
 * and a pressed pause key are not screens and never pass through here: they keep their own terms in
 * {@link CoopSharedPauseCoordinator#effectivePaused()}.
 *
 * <p>Pure data and logic: nothing here touches the engine, so it tests headless.
 */
public final class CoopPauseSituations {

    private CoopPauseSituations() {
    }

    /** What one player has open, in the order {@link #classify} checks them. */
    public enum Situation {
        /** Nothing that takes the campaign away: the map is live. */
        NONE,
        /**
         * A screen that only shows or edits this player's own things: the intel, map, cargo, fleet,
         * refit and character tabs opened from the campaign, the codex, and the in-game menu.
         */
        PERSONAL_SCREEN,
        /**
         * A short prompt: a jump point's or a warning beacon's dialog, and a confirmation popup with
         * no dialog behind it (the transponder, an ability prompt).
         */
        QUICK_ACTION,
        /**
         * Any other interaction dialog: a planet, a derelict, a salvage site, an NPC fleet, a station
         * that is not a market open to trade, and the mod's own dialogs.
         */
        ENTITY_DIALOG,
        /** The colony management screen, which edits colonies both players share. */
        COLONY_SCREEN,
        /** The read-only copy of the partner's conversation (Listen in). */
        LISTEN_IN,
        /** A dialog at a market, including its trade, ship and refit screens. Always pauses. */
        MARKET_DIALOG
    }

    /**
     * One frame of what this player has on screen, read off {@code CampaignUIAPI} by the pump.
     *
     * @param coreTab           a core tab is open ({@code getCurrentCoreTab() != null})
     * @param colonyTab         that core tab is the colony management one ({@code OUTPOSTS})
     * @param interactionDialog an interaction dialog is open ({@code getCurrentInteractionDialog()})
     * @param dialogShowing     {@code isShowingDialog()}: also true for a core tab, and for a popup
     * @param menuShowing       {@code isShowingMenu()}: the in-game menu
     * @param quickTarget       the dialog's target is a jump point or a warning beacon
     * @param marketTarget      the dialog's target has a market open to trade
     * @param listenInCopy      the dialog is the Listen in copy of the partner's conversation
     */
    public record Screen(boolean coreTab, boolean colonyTab, boolean interactionDialog,
                         boolean dialogShowing, boolean menuShowing, boolean quickTarget,
                         boolean marketTarget, boolean listenInCopy) {

        /** Nothing open. */
        public static final Screen NOTHING = new Screen(false, false, false, false, false, false, false, false);
    }

    /**
     * Sorts one frame into a situation. An interaction dialog outranks everything else, so a core
     * tab opened from a dialog (a market's trade screen, a planet's refit) counts as that dialog;
     * the colony screen outranks the other core tabs.
     */
    public static Situation classify(Screen screen) {
        if (screen == null) {
            return Situation.NONE;
        }
        if (screen.interactionDialog()) {
            if (screen.listenInCopy()) {
                return Situation.LISTEN_IN;
            }
            if (screen.marketTarget()) {
                return Situation.MARKET_DIALOG;
            }
            if (screen.quickTarget()) {
                return Situation.QUICK_ACTION;
            }
            return Situation.ENTITY_DIALOG;
        }
        if (screen.colonyTab()) {
            return Situation.COLONY_SCREEN;
        }
        if (screen.coreTab() || screen.menuShowing()) {
            return Situation.PERSONAL_SCREEN;
        }
        if (screen.dialogShowing()) {
            // A dialog with no interaction dialog and no core tab behind it is a popup: a
            // confirmation, an ability prompt, or the codex.
            return Situation.QUICK_ACTION;
        }
        return Situation.NONE;
    }

    /** The switch for a situation, or null for the two that have none. */
    public static String keyFor(Situation situation) {
        if (situation == null) {
            return null;
        }
        switch (situation) {
            case PERSONAL_SCREEN:
                return CoopOptionsRegistry.PAUSE_PERSONAL_SCREENS;
            case QUICK_ACTION:
                return CoopOptionsRegistry.PAUSE_QUICK_ACTIONS;
            case ENTITY_DIALOG:
                return CoopOptionsRegistry.PAUSE_ENTITY_DIALOGS;
            case COLONY_SCREEN:
                return CoopOptionsRegistry.PAUSE_COLONY_SCREEN;
            case LISTEN_IN:
                return CoopOptionsRegistry.PAUSE_LISTEN_IN;
            case MARKET_DIALOG:
            case NONE:
            default:
                return null;
        }
    }

    /** Every pause key, master first, in the order the options page lists them. */
    public static final List<String> KEYS = List.of(
            CoopOptionsRegistry.PAUSE_PARTNER_MENUS,
            CoopOptionsRegistry.PAUSE_PERSONAL_SCREENS,
            CoopOptionsRegistry.PAUSE_QUICK_ACTIONS,
            CoopOptionsRegistry.PAUSE_ENTITY_DIALOGS,
            CoopOptionsRegistry.PAUSE_COLONY_SCREEN,
            CoopOptionsRegistry.PAUSE_LISTEN_IN);

    /**
     * Whether this situation stops the shared clock under the given policy values.
     *
     * @param applied the value in force per key (the pump passes {@code CoopOptionsPolicy::applied});
     *                a null or unreadable value reads as the registry default
     */
    public static boolean pausesPartner(Situation situation, Function<String, String> applied) {
        if (situation == null || situation == Situation.NONE) {
            return false;
        }
        if (situation == Situation.MARKET_DIALOG) {
            return true;
        }
        String key = keyFor(situation);
        return bool(applied, CoopOptionsRegistry.PAUSE_PARTNER_MENUS) && bool(applied, key);
    }

    /**
     * The pause keys whose apply boundary has come round: every key except the ones that decide the
     * situation on screen now. A switch never changes underneath a screen that it governs, so the
     * pause a player is reading under cannot be taken away (or added) mid-screen; every other key
     * applies at once.
     */
    public static List<String> keysAtBoundary(Situation current) {
        String own = keyFor(current);
        List<String> keys = new ArrayList<>(KEYS.size());
        for (String key : KEYS) {
            if (own != null && (key.equals(own) || key.equals(CoopOptionsRegistry.PAUSE_PARTNER_MENUS))) {
                continue;
            }
            keys.add(key);
        }
        return keys;
    }

    /**
     * The words for the pause holder line: what kind of screen the player is in, for the HUD and
     * the log. Never null.
     */
    public static String describe(Situation situation) {
        if (situation == null) {
            return "nothing";
        }
        switch (situation) {
            case PERSONAL_SCREEN:
                return "a personal screen";
            case QUICK_ACTION:
                return "a quick action";
            case ENTITY_DIALOG:
                return "a dialog";
            case COLONY_SCREEN:
                return "the colony screen";
            case LISTEN_IN:
                return "Listen in";
            case MARKET_DIALOG:
                return "a market";
            case NONE:
            default:
                return "nothing";
        }
    }

    private static boolean bool(Function<String, String> applied, String key) {
        String value = null;
        try {
            value = applied == null ? null : applied.apply(key);
        } catch (RuntimeException ex) {
            value = null;
        }
        if (value == null) {
            CoopOptionsRegistry.Option option = CoopOptionsRegistry.option(key);
            value = option == null ? "true" : option.defaultValue();
        }
        return Boolean.parseBoolean(value.trim());
    }
}
