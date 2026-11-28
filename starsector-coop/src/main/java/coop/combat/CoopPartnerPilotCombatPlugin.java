package coop.combat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.util.IntervalUtil;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.List;

/**
 * Archon track: prepares a joint battle for Cooperative Combat's second pilot.
 *
 * <p>Runs on the machine fighting the battle. When the partner's fleet is in it as an AI ally (the
 * Phase 33 {@code coop_ally} toggle), it:
 * <ol>
 *   <li>tags every partner ship and the partner's flagship in ship custom data (see
 *       {@link CoopPartnerPilot}), which the Cooperative Combat fork reads to offer player 2 only the
 *       partner's ships and to hand them the flagship automatically;</li>
 *   <li>deploys the partner's flagship once, a few seconds in, if the allied admiral left it in
 *       reserve;</li>
 *   <li>shows one line telling the partner to open their stream.</li>
 * </ol>
 *
 * <p>With the host policy {@code coop.jointCommand} on, it also clears the combat ship's ally flag
 * on each partner ship so the fighting player can order it, and restores the flag the frame the
 * battle ends (see {@link CoopJointCommand}).
 *
 * <p><b>Inert unless Cooperative Combat is enabled or joint command is on</b>, a coop session is live and this is a
 * campaign battle with a partner mirror on it. Otherwise nothing is tagged, deployed or shown, so
 * every existing battle behaves as before.
 *
 * <p>Never throws: an exception escaping a combat-plugin frame would take the player's battle down.
 */
public class CoopPartnerPilotCombatPlugin extends BaseEveryFrameCombatPlugin {

    private CombatEngineAPI engine;
    private final IntervalUtil scan = new IntervalUtil(0.5f, 0.5f);
    private Boolean coopCombatEnabled;
    private String partnerFlagshipId;
    private boolean bannerShown;
    private boolean deployChecked;
    private Boolean jointCommandOn;
    private boolean jointBannerShown;
    private final CoopJointCommand<ShipAPI> jointCommand = new CoopJointCommand<>(
            new CoopJointCommand.Flags<ShipAPI>() {
                @Override
                public String id(ShipAPI ship) {
                    FleetMemberAPI member = ship.getFleetMember();
                    return member == null ? ship.getId() : member.getId();
                }

                @Override
                public boolean isAlly(ShipAPI ship) {
                    return ship.isAlly();
                }

                @Override
                public void setAlly(ShipAPI ship, boolean ally) {
                    ship.setAlly(ally);
                }
            });

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        try {
            if (engine == null) {
                return;
            }
            if (engine.isCombatOver()) {
                restoreJointCommand();
                return;
            }
            if (engine.isPaused() || !engine.isInCampaign()
                    || engine.isInCampaignSim() || engine.isSimulation()) {
                return;
            }
            boolean coopCombat = coopCombatEnabled();
            if (!CoopPartnerPilot.pluginActive(coopCombat, jointCommandOn())) {
                return;
            }
            if (CoopBattleBridge.active() == null) {
                return; // no coop session
            }
            scan.advance(amount);
            if (!scan.intervalElapsed()) {
                return;
            }
            BattleAPI battle = currentBattle();
            if (battle == null) {
                return;
            }
            int tagged = tagPartnerShips(battle);
            if (coopCombat && tagged > 0 && !bannerShown) {
                bannerShown = true;
                showBanner(CoopPartnerPilot.fighterBanner());
            }
            if (jointCommandOn() && jointCommand.grantedCount() > 0 && !jointBannerShown) {
                jointBannerShown = true;
                showBanner(CoopPartnerPilot.jointCommandBanner(jointCommand.grantedCount()));
                CoopLog.info(CoopPartnerPilotCombatPlugin.class, "Coop joint command: "
                        + jointCommand.grantedCount() + " partner ship(s) now take this player's orders");
            }
            float elapsed = engine.getTotalElapsedTime(false);
            if (coopCombat
                    && CoopPartnerPilot.shouldCheckDeploy(elapsed, deployChecked, partnerFlagshipId != null)) {
                deployChecked = true;
                deployPartnerFlagshipIfHeldBack();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPartnerPilotCombatPlugin.class, "Coop partner-pilot frame failed", ex);
        }
    }

    /** The host policy, read once per battle so a mid-fight change cannot half-apply. */
    private boolean jointCommandOn() {
        if (jointCommandOn == null) {
            boolean on = false;
            try {
                coop.config.CoopOptionsPolicy policy = coop.config.CoopOptionsPolicy.active();
                on = policy != null
                        && policy.effectiveBool(coop.config.CoopOptionsRegistry.JOINT_COMMAND);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPartnerPilotCombatPlugin.class, "Coop could not read joint command", ex);
            }
            jointCommandOn = on;
        }
        return jointCommandOn;
    }

    /** Puts back every ally flag joint command cleared, before anything reads them after combat. */
    private void restoreJointCommand() {
        if (jointCommand.isRestored()) {
            return;
        }
        List<String> ids = jointCommand.restoreAll();
        if (!ids.isEmpty()) {
            CoopLog.info(CoopPartnerPilotCombatPlugin.class,
                    "Coop joint command: restored the ally flag on " + ids.size() + " partner ship(s)");
        }
    }

    private boolean coopCombatEnabled() {
        if (coopCombatEnabled == null) {
            boolean enabled = false;
            try {
                enabled = Global.getSettings().getModManager()
                        .isModEnabled(CoopPartnerPilot.COOP_COMBAT_MOD_ID);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPartnerPilotCombatPlugin.class,
                        "Coop could not check for Cooperative Combat", ex);
            }
            coopCombatEnabled = enabled;
        }
        return coopCombatEnabled;
    }

    private static BattleAPI currentBattle() {
        if (Global.getSector() == null) {
            return null;
        }
        CampaignFleetAPI player = Global.getSector().getPlayerFleet();
        return player == null ? null : player.getBattle();
    }

    private static boolean isPartnerMirror(CampaignFleetAPI fleet) {
        return fleet != null && fleet.getMemoryWithoutUpdate() != null
                && fleet.getMemoryWithoutUpdate().getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG);
    }

    /** Tags partner ships on side 0 and remembers the flagship's member id. Returns ships tagged. */
    private int tagPartnerShips(BattleAPI battle) {
        int tagged = 0;
        for (ShipAPI ship : engine.getShips()) {
            // Modules too stay untagged: Cooperative Combat must never offer, or auto-pilot, a module.
            if (ship == null || ship.getOwner() != 0 || ship.isFighter() || ship.isDrone()
                    || ship.isShuttlePod() || ship.isStationModule()) {
                continue;
            }
            FleetMemberAPI member = ship.getFleetMember();
            if (member == null) {
                continue;
            }
            CampaignFleetAPI source = battle.getSourceFleet(member);
            if (!isPartnerMirror(source)) {
                continue;
            }
            ship.setCustomData(CoopPartnerPilot.PARTNER_SHIP_KEY, Boolean.TRUE);
            tagged++;
            if (jointCommandOn()) {
                jointCommand.grant(ship);
            }
            FleetMemberAPI flagship = partnerFlagshipOf(source);
            if (flagship != null && flagship.getId() != null) {
                partnerFlagshipId = flagship.getId();
                if (flagship.getId().equals(member.getId())) {
                    ship.setCustomData(CoopPartnerPilot.PARTNER_FLAGSHIP_KEY, Boolean.TRUE);
                }
            }
        }
        if (partnerFlagshipId == null) {
            rememberFlagshipFromBattle(battle);
        }
        return tagged;
    }

    /** No partner ship deployed yet: still learn the flagship id from the battle's fleets. */
    private void rememberFlagshipFromBattle(BattleAPI battle) {
        CampaignFleetAPI player = Global.getSector().getPlayerFleet();
        List<CampaignFleetAPI> side = battle.getSideFor(player);
        if (side == null) {
            return;
        }
        for (CampaignFleetAPI fleet : side) {
            FleetMemberAPI flagship = isPartnerMirror(fleet) ? partnerFlagshipOf(fleet) : null;
            if (flagship != null && flagship.getId() != null) {
                partnerFlagshipId = flagship.getId();
                String reported = CoopPartnerPilot.partnerFlagshipOwnerId();
                String how = reported == null
                        ? " (the mirror's own pick; the partner has not reported theirs)"
                        : reported.equals(coop.joint.JointHooks.ownerMemberId(flagship.getId()))
                        ? " (reported by the partner)"
                        : " (the mirror's own pick; the partner's reported ship " + reported + " is not in this battle)";
                CoopLog.info(CoopPartnerPilotCombatPlugin.class, "Coop partner flagship is the "
                        + flagship.getShipName() + how);
                return;
            }
        }
    }

    /**
     * The partner's real flagship in their mirror fleet: the ship their {@code FLEET_REFIT} named, by
     * its id in the partner's own fleet, else the mirror's {@code getFlagship()}. The fleet stream
     * does not say which ship is the flagship, so the mirror's own answer is the engine's guess (or
     * null). Shared with {@code JointCommandCombatPlugin}'s deploy-next key.
     */
    public static FleetMemberAPI partnerFlagshipOf(CampaignFleetAPI mirror) {
        if (mirror == null) {
            return null;
        }
        FleetMemberAPI engineFlagship = null;
        try {
            engineFlagship = mirror.getFlagship();
        } catch (RuntimeException | LinkageError ex) {
            // fall through with no engine answer
        }
        List<FleetMemberAPI> members = mirror.getFleetData() == null ? List.of()
                : mirror.getFleetData().getMembersListCopy();
        return CoopPartnerPilot.pickFlagship(members, m -> coop.joint.JointHooks.ownerMemberId(m.getId()),
                CoopPartnerPilot.partnerFlagshipOwnerId(), engineFlagship);
    }

    private void deployPartnerFlagshipIfHeldBack() {
        for (ShipAPI ship : engine.getShips()) {
            FleetMemberAPI member = ship == null ? null : ship.getFleetMember();
            if (member != null && partnerFlagshipId.equals(member.getId())) {
                return; // already on the field
            }
        }
        CombatFleetManagerAPI manager = engine.getFleetManager(0);
        if (manager == null) {
            return;
        }
        for (FleetMemberAPI reserve : manager.getReservesCopy()) {
            if (reserve == null || !partnerFlagshipId.equals(reserve.getId())) {
                continue;
            }
            boolean mothballed = reserve.isMothballed();
            float cr = reserve.getRepairTracker() == null ? 1f : reserve.getRepairTracker().getCR();
            if (!CoopPartnerPilot.canForceDeploy(mothballed, cr)) {
                CoopLog.info(CoopPartnerPilotCombatPlugin.class, "Coop left the partner's flagship "
                        + reserve.getShipName() + " in reserve: " + (mothballed ? "mothballed" : "no combat readiness"));
                return;
            }
            Vector2f where = new Vector2f(0f, -engine.getMapHeight() / 2f + 1200f);
            ShipAPI spawned = manager.spawnFleetMember(reserve, where, 90f,
                    CoopPartnerPilot.SPAWN_INITIAL_BURN_SECONDS);
            // spawnFleetMember can leave the member listed in reserves; vanilla's own deploy path
            // removes it, so do the same or the admiral could deploy it a second time.
            if (spawned != null) {
                manager.removeFromReserves(reserve);
            }
            CoopLog.info(CoopPartnerPilotCombatPlugin.class, "Coop deployed the partner's flagship "
                    + reserve.getShipName() + " from reserve" + (spawned == null ? " (spawn returned null)" : ""));
            return;
        }
        CoopLog.info(CoopPartnerPilotCombatPlugin.class, "Coop partner flagship " + partnerFlagshipId
                + " is neither deployed nor in reserve; nothing to deploy");
    }

    private void showBanner(String text) {
        try {
            if (engine.getCombatUI() != null) {
                engine.getCombatUI().addMessage(1, new Color(120, 220, 255), text);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPartnerPilotCombatPlugin.class, "Coop could not show the partner banner", ex);
        }
    }
}
