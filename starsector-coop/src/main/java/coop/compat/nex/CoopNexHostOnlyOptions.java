package coop.compat.nex;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;

import coop.util.CoopLog;

/**
 * Guest side: greys out the Nexerelin dialog options that still only work on the host's game.
 *
 * <p>Almost every Nexerelin action a guest picks now goes to the host's game, which carries it out
 * once for both ({@link CoopNexActions}; william, 2026-11-29: "Can you have both players be able to
 * do all actions?"). What is left here is the one that cannot yet: creating a player task group
 * ({@code nex_configSF_createNew}). A task group is a route the special-forces manager spawns as a
 * fleet, and the guest's game neither runs that manager nor spawns route fleets, while the host's has
 * no way yet to be handed the guest's task-group setup screen. Disabled rather than removed, so the
 * player can see the feature exists and who can use it. The host's dialogs are never touched.
 *
 * <p>While a dialog is open on a guest, every frame, each of {@link #OPTIONS} that the dialog shows
 * is disabled and gets one tooltip line. Options are rebuilt by every click, so the check repeats;
 * the tooltip appender doubles as the "already done for this build" marker, because a rebuilt option
 * comes back without one.
 */
public final class CoopNexHostOnlyOptions {

    /** Nexerelin 0.12.3 option ids (its {@code data/campaign/rules.csv}) that stay host-only. */
    public static final List<String> OPTIONS = List.of("nex_configSF_createNew");

    /** The tooltip line. Public for the docs and the tests. */
    public static final String TOOLTIP = "Co-op: only the host can create a task group for now."
            + " Nexerelin runs task groups on the host's computer, so ask your partner to set it up.";

    /** The dialog's options, as far as this class needs them. */
    public interface Panel {

        boolean hasOption(Object id);

        void disable(Object id);

        boolean hasTooltipAppender(Object id);

        void addTooltipLine(Object id, String text);
    }

    private final Set<String> loggedThisSession = new HashSet<>();

    /** Session start. */
    public void reset() {
        loggedThisSession.clear();
    }

    /**
     * One pass over an open dialog.
     *
     * @return how many options this pass found and disabled
     */
    public int apply(Panel panel) {
        if (panel == null) {
            return 0;
        }
        int found = 0;
        for (String id : OPTIONS) {
            if (!panel.hasOption(id)) {
                continue;
            }
            panel.disable(id);
            if (!panel.hasTooltipAppender(id)) {
                // Another appender already there (Nexerelin's own) is left alone: replacing it would
                // drop its text, and the option is disabled either way.
                panel.addTooltipLine(id, TOOLTIP);
            }
            if (loggedThisSession.add(id)) {
                CoopLog.info(CoopNexHostOnlyOptions.class, "Coop guest: Nexerelin " + id
                        + " disabled (host-only in co-op)");
            }
            found++;
        }
        return found;
    }

    /** One frame on the guest: the open dialog, if any. Never throws. */
    public int tick(SectorAPI sector, boolean guest) {
        if (!guest || sector == null || !CoopNexBridge.nexEnabled()) {
            return 0;
        }
        try {
            CampaignUIAPI ui = sector.getCampaignUI();
            InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
            OptionPanelAPI options = dialog == null ? null : dialog.getOptionPanel();
            return options == null ? 0 : apply(live(options));
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexHostOnlyOptions.class, "Could not check the dialog's options", ex);
            return 0;
        }
    }

    /** The seam over the engine's option panel. */
    static Panel live(OptionPanelAPI options) {
        Objects.requireNonNull(options, "options");
        return new Panel() {
            @Override
            public boolean hasOption(Object id) {
                return options.hasOption(id);
            }

            @Override
            public void disable(Object id) {
                options.setEnabled(id, false);
            }

            @Override
            public boolean hasTooltipAppender(Object id) {
                return options.hasOptionTooltipAppender(id);
            }

            @Override
            public void addTooltipLine(Object id, String text) {
                options.addOptionTooltipAppender(id, new OptionPanelAPI.OptionTooltipCreator() {
                    @Override
                    public void createTooltip(TooltipMakerAPI tooltip, boolean hadOtherText) {
                        tooltip.addPara(text, hadOtherText ? 10f : 0f);
                    }
                });
            }
        };
    }
}
