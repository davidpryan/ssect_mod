package coop.combat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import com.fs.starfarer.api.combat.ShipVariantAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.impl.campaign.DModManager;
import com.fs.starfarer.api.impl.campaign.ids.Stats;
import com.fs.starfarer.api.util.Misc;
import coop.util.CoopLog;

import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Archon track: after the partner's battle cost this player ships, offer to recover them the way
 * vanilla offers a player their own disabled ships.
 *
 * <p>The loss applier ({@link CoopAllyLossApplier}) still removes each lost ship from the fleet as
 * it always has; with the host policy {@code coop.allyRecovery} on it first hands the
 * {@code FleetMemberAPI} to {@link #hold}. The next campaign frame with no dialog open shows a small
 * dialog listing them. A recovered ship is treated like a vanilla own-ship recovery
 * ({@code FleetEncounterContext.recoverShips}): it gains D-mods through {@code DModManager}, comes
 * back at the fleet's recovered hull and CR range, and rejoins the fleet with its officer if that
 * officer is still free.
 *
 * <p>Which ships are offered follows vanilla's own-ship roll ({@link #recoverable}); the rest are
 * lost, as they would be after a battle of one's own.
 */
public final class CoopPartnerRecovery {

    private CoopPartnerRecovery() {
    }

    private static final CoopRecoveryPen<FleetMemberAPI> PEN = new CoopRecoveryPen<>();

    /**
     * A game load or a new game: the held ships belong to the campaign that just ended. The pen is
     * a JVM static, so without this the offer showed up in the next save loaded, and recovering
     * there added the old campaign's ships to it (or, after reloading the autosave the battle
     * wrote, ships the reloaded fleet still had: a duplicate).
     */
    public static void clearForGameLoad() {
        List<FleetMemberAPI> dropped = PEN.releaseAll();
        if (!dropped.isEmpty()) {
            CoopLog.info(CoopPartnerRecovery.class, "Coop recovery: dropped " + dropped.size()
                    + " unanswered ship(s) from the previous game");
        }
    }

    /** Ships waiting for the offer. */
    public static int heldCount() {
        return PEN.heldCopy().size();
    }

    /** Test seam: holds a ship without the policy or vanilla's roll. */
    static void holdForTest(FleetMemberAPI member, String partnerName) {
        PEN.hold(member, partnerName);
    }

    /**
     * Whether a recovered ship keeps its captain: an officer still on this fleet's books, or an AI
     * core (never on the books; vanilla keeps the core in the ship), and in either case not now
     * commanding another ship.
     */
    static boolean keepsCaptain(boolean aiCore, boolean registeredOfficer, boolean commandingAnother) {
        return (aiCore || registeredOfficer) && !commandingAnother;
    }

    /** Whether the host policy wants the offer. */
    public static boolean enabled() {
        try {
            coop.config.CoopOptionsPolicy policy = coop.config.CoopOptionsPolicy.active();
            return coop.config.CoopArchonMode.on(policy, coop.config.CoopOptionsRegistry.ALLY_RECOVERY);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** Called by the loss applier just before it removes a lost ship. */
    public static void hold(FleetMemberAPI member, String partnerName) {
        if (member == null || !enabled()) {
            return;
        }
        try {
            if (recoverable(member)) {
                PEN.hold(member, partnerName);
            } else {
                CoopLog.info(CoopPartnerRecovery.class, "Coop recovery: the " + member.getShipName()
                        + " failed vanilla's recovery roll and is lost");
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPartnerRecovery.class, "Coop recovery: could not check " + member.getShipName(), ex);
        }
    }

    /**
     * Vanilla's own-ship rule ({@code FleetEncounterContext.getRecoverableShips}): never an
     * unboardable hull; always a ship with an officer or s-mods; otherwise
     * {@code Misc.isShipRecoverable}'s roll on {@code baseOwnShipRecoveryChance}, seeded the way
     * vanilla seeds it. The owner cannot tell disabled from destroyed, so the roll uses the
     * disabled multiplier (1); vanilla halves the chance for a destroyed ship.
     */
    static boolean recoverable(FleetMemberAPI member) {
        if (Misc.isUnboardable(member)) {
            return false;
        }
        boolean officer = member.getCaptain() != null && !member.getCaptain().isDefault();
        return Misc.isShipRecoverable(member, Global.getSector().getPlayerFleet(), true, officer, 1f);
    }

    /** Per campaign frame: show the offer once nothing else is on screen. */
    public static void tick() {
        if (PEN.isEmpty()) {
            return;
        }
        try {
            if (Global.getSector() == null || Global.getSector().getCampaignUI() == null
                    || Global.getSector().getPlayerFleet() == null) {
                return;
            }
            if (Global.getSector().getCampaignUI().isShowingDialog()
                    || Global.getSector().getCampaignUI().isShowingMenu()) {
                return;
            }
            Global.getSector().getCampaignUI().showInteractionDialog(new OfferDialog(),
                    Global.getSector().getPlayerFleet());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPartnerRecovery.class, "Coop could not show the ship recovery offer", ex);
            PEN.releaseAll();
        }
    }

    /** Vanilla's own-ship recovery, applied to one ship. */
    static void recover(FleetMemberAPI member, CampaignFleetAPI fleet) {
        ShipVariantAPI variant = member.getVariant().clone();
        variant.setSource(com.fs.starfarer.api.loading.VariantSource.REFIT);
        member.setVariant(variant, false, true);
        Random random = Misc.getRandom(1000000L * member.getId().hashCode()
                + Global.getSector().getPlayerBattleSeed(), 5);
        DModManager.addDMods(new FleetEncounterContextPlugin.FleetMemberData(
                FleetEncounterContextPlugin.Status.DISABLED, member), true, fleet, random);
        if (DModManager.getNumDMods(member.getVariant()) > 0) {
            DModManager.setDHull(member.getVariant());
        }
        if (member.getStatus().getNumStatuses() <= 1) {
            member.getStatus().repairDisabledABit();
        }
        float minHull = stat(fleet, member, Stats.RECOVERED_HULL_MIN);
        float maxHull = stat(fleet, member, Stats.RECOVERED_HULL_MAX);
        float minCr = stat(fleet, member, Stats.RECOVERED_CR_MIN);
        float maxCr = stat(fleet, member, Stats.RECOVERED_CR_MAX);
        float hull = Math.max(0.01f, Math.min(1f, minHull + random.nextFloat() * (maxHull - minHull)));
        member.getStatus().setHullFraction(hull);
        float cr = minCr + random.nextFloat() * (maxCr - minCr);
        float maxAllowed = member.getRepairTracker() == null ? 1f : member.getRepairTracker().getMaxCR();
        cr = Math.max(0f, Math.min(maxAllowed, cr));
        if (member.getRepairTracker() != null) {
            member.getRepairTracker().setCR(cr);
        }
        PersonAPI captain = member.getCaptain();
        if (captain != null && !captain.isDefault() && !captain.isPlayer()) {
            boolean stillOurs = fleet.getFleetData().getOfficerData(captain) != null;
            boolean busy = false;
            for (FleetMemberAPI other : fleet.getFleetData().getMembersListCopy()) {
                if (other.getCaptain() == captain) {
                    busy = true;
                    break;
                }
            }
            if (!keepsCaptain(captain.isAICore(), stillOurs, busy)) {
                member.setCaptain(null);
            }
        }
        coop.debug.CoopOwnFleetProbe.noteSanctionedWrite(member, "allyRecovery.add");
        fleet.getFleetData().addFleetMember(member);
        fleet.getFleetData().setSyncNeeded();
    }

    private static float stat(CampaignFleetAPI fleet, FleetMemberAPI member, String id) {
        return fleet.getStats().getDynamic().getValue(id, 0f) + member.getStats().getDynamic().getValue(id, 0f);
    }

    /** One screen: a line per lost ship, Recover per ship, Recover all, Leave them. */
    private static final class OfferDialog implements InteractionDialogPlugin {
        private static final Object ALL = "coop.recover.all";
        private static final Object LEAVE = "coop.recover.leave";
        private InteractionDialogAPI dialog;

        @Override
        public void init(InteractionDialogAPI dialog) {
            this.dialog = dialog;
            dialog.getTextPanel().addPara("Ships lost fighting alongside " + PEN.partnerName()
                    + " can be recovered, as you would recover your own after a battle. A recovered"
                    + " ship comes back damaged, at low combat readiness, and may gain D-mods.");
            refresh();
        }

        private void refresh() {
            dialog.getOptionPanel().clearOptions();
            List<FleetMemberAPI> held = PEN.heldCopy();
            if (held.isEmpty()) {
                dialog.dismiss();
                return;
            }
            for (FleetMemberAPI member : held) {
                dialog.getOptionPanel().addOption("Recover the " + member.getShipName() + " ("
                        + member.getHullSpec().getHullNameWithDashClass() + ")", member);
            }
            if (held.size() > 1) {
                dialog.getOptionPanel().addOption("Recover all", ALL);
            }
            dialog.getOptionPanel().addOption("Leave them", LEAVE);
        }

        @Override
        public void optionSelected(String optionText, Object optionData) {
            CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            try {
                if (optionData == LEAVE) {
                    List<FleetMemberAPI> gone = PEN.releaseAll();
                    CoopLog.info(CoopPartnerRecovery.class, "Coop recovery: left " + gone.size() + " ship(s)");
                    dialog.dismiss();
                    return;
                }
                List<FleetMemberAPI> picked = optionData == ALL ? PEN.heldCopy()
                        : optionData instanceof FleetMemberAPI ? List.of((FleetMemberAPI) optionData) : List.of();
                for (FleetMemberAPI member : picked) {
                    if (PEN.release(member)) {
                        recover(member, fleet);
                        dialog.getTextPanel().addPara("Recovered the " + member.getShipName() + ".");
                        CoopLog.info(CoopPartnerRecovery.class, "Coop recovery: recovered " + member.getShipName());
                    }
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPartnerRecovery.class, "Coop recovery failed", ex);
            }
            refresh();
        }

        @Override public void optionMousedOver(String optionText, Object optionData) { }
        @Override public void advance(float amount) { }
        @Override public void backFromEngagement(EngagementResultAPI battleResult) { }
        @Override public Object getContext() { return null; }
        @Override public Map<String, MemoryAPI> getMemoryMap() { return null; }
    }
}
