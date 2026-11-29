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
 * Guest side: greys out the Nexerelin dialog options whose result only the host's engine can make.
 *
 * <p>The guest does not run Nexerelin's diplomacy, alliance, strategic and fleet-event simulations
 * ({@link CoopNexGuestScripts}); the host does, and its results reach the guest as market owners,
 * relations and fleets. An option that asks one of those simulations to do something therefore
 * cannot work on the guest. Either the manager it needs is gone (alliances), or the result is
 * something the host will not accept from a guest and puts back (handing a market to an NPC
 * faction, see {@link CoopMarketOwnershipSync#judgeGuestOwner}), or the result is a local change
 * nobody mirrors (a stabilization package, a donated administrator, a requested fleet the guest's
 * own suppression then removes). Each one would cost credits from the shared wallet and do nothing,
 * or do something only on one screen.
 *
 * <p>So while a dialog is open on a guest, every frame, each of {@link #OPTIONS} that the dialog
 * shows is disabled and gets one tooltip line saying why. Options are rebuilt by every click, so the
 * check repeats; the tooltip appender doubles as the "already done for this build" marker, because a
 * rebuilt option comes back without one. Disabled rather than removed, so the player can see the
 * feature exists and who can use it. The host's dialogs are never touched.
 */
public final class CoopNexHostOnlyOptions {

    /**
     * Nexerelin 0.12.3 option ids (its {@code data/campaign/rules.csv}) that need the host's
     * simulation. Grouped by what they ask for.
     */
    public static final List<String> OPTIONS = List.of(
            // Fleet requests and player task groups: spawn a Nexerelin fleet event.
            "nex_fleetRequest_main",
            "nex_configSF_createNew",
            // Alliances: AllianceManager does not run on the guest.
            "exerelinJoinAlliance",
            "exerelinInviteToAlliance",
            "exerelinMergeAlliance",
            "exerelinMergeAllianceReverse",
            "exerelinFormAlliance",
            "exerelinLeaveAlliance",
            // Colony deals with NPC factions: the host refuses a guest's owner change to them.
            "nex_transferMarketMainWithDialog",
            "nex_buyColony",
            "nex_cedeColony",
            // Colony autonomy: Nexerelin's colony manager does not tick on the guest.
            "nex_grantAutonomy",
            "nex_revokeAutonomy",
            "nex_suspendAutonomy",
            "nex_suspendAutonomyRemote",
            // Paid help for an NPC market and admin gifts: a local change nobody mirrors.
            "nex_stabilizePackage_main",
            "nex_donateAdmin");

    /** The tooltip line. Public for the docs and the tests. */
    public static final String TOOLTIP = "Co-op: only the host can do this. Nexerelin runs"
            + " diplomacy, alliances, fleet requests and colony deals on the host's computer, so ask"
            + " your partner to do it there.";

    /** The dialog's options, as far as this class needs them. */
    public interface Panel {

        boolean hasOption(String id);

        void disable(String id);

        boolean hasTooltipAppender(String id);

        void addTooltipLine(String id, String text);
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
            found++;
            panel.disable(id);
            if (!panel.hasTooltipAppender(id)) {
                // Another appender already there (Nexerelin's own) is left alone: replacing it would
                // drop its text, and the option is disabled either way.
                panel.addTooltipLine(id, TOOLTIP);
            }
            if (loggedThisSession.add(id)) {
                CoopLog.info(CoopNexHostOnlyOptions.class,
                        "Coop guest: Nexerelin option " + id + " disabled (host-only in co-op)");
            }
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

    /** The seam over the engine's option panel. Rules options use their id string as data. */
    static Panel live(OptionPanelAPI options) {
        Objects.requireNonNull(options, "options");
        return new Panel() {
            @Override
            public boolean hasOption(String id) {
                return options.hasOption(id);
            }

            @Override
            public void disable(String id) {
                options.setEnabled(id, false);
            }

            @Override
            public boolean hasTooltipAppender(String id) {
                return options.hasOptionTooltipAppender(id);
            }

            @Override
            public void addTooltipLine(String id, String text) {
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
