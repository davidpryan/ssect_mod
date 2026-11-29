package coop.compat.nex;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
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
 *
 * <p>The same pass covers Nexerelin's agent orders dialog ({@code AgentOrdersDialog}, opened from an
 * agent's intel entry), whose action options carry {@code CovertActionDef} objects: the
 * {@link #AGENT_ACTIONS} that act on an NPC market the host owns are disabled, the rest stay.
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

    /**
     * Nexerelin agent actions ({@code CovertOpsManager.CovertActionDef} ids) whose effect lands on
     * an NPC market that only the host's game owns: its stability, industries, stock, rebellion or
     * Pather cell. On the guest they change the guest's copy only and still cost shared credits.
     * The rest stay open to the guest: travel, raising or lowering relations (forwarded to the
     * host), procuring ships and equipment, finding a pirate base and recruiting an agent.
     */
    public static final List<String> AGENT_ACTIONS = List.of(
            "destabilizeMarket",
            "sabotageIndustry",
            "destroyCommodities",
            "instigateRebellion",
            "infiltrateCell");

    /** The agent action tooltip line. */
    public static final String AGENT_TOOLTIP = "Co-op: this agent action would change only your"
            + " game, because the host's game owns that market. Ask your partner to send an agent.";

    /**
     * The dialog's options, as far as this class needs them. Rules options use their id string as
     * data; Nexerelin's agent dialog uses its {@code CovertActionDef} objects.
     */
    public interface Panel {

        boolean hasOption(Object id);

        void disable(Object id);

        boolean hasTooltipAppender(Object id);

        void addTooltipLine(Object id, String text);
    }

    private final Set<String> loggedThisSession = new HashSet<>();
    private Map<Object, String> agentDefs = Map.of();
    private int agentDefRetry;

    /** Session start. */
    public void reset() {
        loggedThisSession.clear();
    }

    /** One pass over an open dialog, rules options only. */
    public int apply(Panel panel) {
        return apply(panel, Map.of());
    }

    /**
     * One pass over an open dialog.
     *
     * @param agentDefs Nexerelin's agent action objects to disable, each mapped to its action id
     * @return how many options this pass found and disabled
     */
    public int apply(Panel panel, Map<Object, String> agentDefs) {
        if (panel == null) {
            return 0;
        }
        int found = 0;
        for (String id : OPTIONS) {
            found += disable(panel, id, id, TOOLTIP);
        }
        if (agentDefs != null) {
            for (Map.Entry<Object, String> def : agentDefs.entrySet()) {
                found += disable(panel, def.getKey(), "agent action " + def.getValue(), AGENT_TOOLTIP);
            }
        }
        return found;
    }

    private int disable(Panel panel, Object key, String name, String tooltip) {
        if (key == null || !panel.hasOption(key)) {
            return 0;
        }
        panel.disable(key);
        if (!panel.hasTooltipAppender(key)) {
            // Another appender already there (Nexerelin's own) is left alone: replacing it would
            // drop its text, and the option is disabled either way.
            panel.addTooltipLine(key, tooltip);
        }
        if (loggedThisSession.add(name)) {
            CoopLog.info(CoopNexHostOnlyOptions.class,
                    "Coop guest: Nexerelin " + name + " disabled (host-only in co-op)");
        }
        return 1;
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
            return options == null ? 0 : apply(live(options), agentDefs());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexHostOnlyOptions.class, "Could not check the dialog's options", ex);
            return 0;
        }
    }

    static final String COVERT_OPS = "exerelin.campaign.CovertOpsManager";

    /**
     * Nexerelin's agent action objects for {@link #AGENT_ACTIONS}, through
     * {@code CovertOpsManager.getDef(String)}. They are loaded once from Nexerelin's config, so the
     * map is kept; an empty answer (Nexerelin not loaded yet) is asked again a few hundred frames on.
     */
    private Map<Object, String> agentDefs() {
        if (!agentDefs.isEmpty() || agentDefRetry-- > 0) {
            return agentDefs;
        }
        agentDefRetry = 300;
        Class<?> manager = CoopNexBridge.findClass(COVERT_OPS);
        Class<?> defClass = CoopNexBridge.findClass(COVERT_OPS + "$CovertActionDef");
        if (manager == null || defClass == null) {
            return agentDefs;
        }
        Map<Object, String> found = new IdentityHashMap<>();
        try {
            MethodHandle getDef = MethodHandles.publicLookup().findStatic(manager, "getDef",
                    MethodType.methodType(defClass, String.class));
            for (String id : AGENT_ACTIONS) {
                Object def = getDef.invoke(id);
                if (def != null) {
                    found.put(def, id);
                }
            }
        } catch (Throwable ex) {
            CoopLog.warn(CoopNexHostOnlyOptions.class, "Nexerelin agent actions not readable: " + ex);
            return agentDefs;
        }
        agentDefs = found;
        return agentDefs;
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
