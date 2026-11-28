package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.CombatTaskManagerAPI;
import com.fs.starfarer.api.combat.DeployedFleetMemberAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.combat.ShipAIPlugin;
import coop.fleet.CoopMirrorTags;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the combat engine into a {@link JointRoster} and keeps the key to {@link ShipAPI} map the
 * task port needs. Fighters, drones and shuttle pods are skipped, as in {@code CoopBattleBridge}.
 *
 * <p>Ownership: side 1 is {@link JointShipOwner#ENEMY}. On side 0, a ship whose source fleet (per
 * {@code BattleAPI.getSourceFleet}) carries {@link CoopMirrorTags#PLAYER_MIRROR_TAG} is the
 * partner's; the player fleet's ships are the fighter's; any other ally is an NPC ally. Which task
 * manager governs it is {@code DeployedFleetMemberAPI.isAlly()}, the flag vanilla itself branches on.
 */
public final class JointRosterReader {

    /** The roster plus the live ships behind its keys. */
    public record Snapshot(JointRoster roster, Map<String, ShipAPI> ships) {
    }

    private JointRosterReader() {
    }

    public static Snapshot read(CombatEngineAPI engine) {
        List<JointRoster.Entry> entries = new ArrayList<>();
        Map<String, ShipAPI> ships = new HashMap<>();
        if (engine == null) {
            return new Snapshot(JointRoster.empty(), ships);
        }
        BattleAPI battle = currentBattle();
        CampaignFleetAPI playerFleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        CombatTaskManagerAPI playerTasks = side0 == null ? null : side0.getTaskManager(false);
        CombatTaskManagerAPI allyTasks = side0 == null ? null : side0.getTaskManager(true);
        ShipAPI playerShip = engine.getPlayerShip();
        for (ShipAPI ship : engine.getShips()) {
            if (!listed(ship)) {
                continue;
            }
            int owner = ship.getOwner();
            if (owner != 0 && owner != 1) {
                continue;
            }
            FleetMemberAPI member = ship.getFleetMember();
            JointShipOwner who;
            boolean ally = false;
            String key;
            if (owner == 1) {
                who = JointShipOwner.ENEMY;
                key = "e:" + idOf(ship, member);
            } else {
                DeployedFleetMemberAPI dfm = side0 == null ? null : side0.getDeployedFleetMemberEvenIfDisabled(ship);
                ally = dfm != null && dfm.isAlly();
                CampaignFleetAPI source = battle == null || member == null ? null : battle.getSourceFleet(member);
                if (isPartnerMirror(source)) {
                    who = JointShipOwner.PARTNER_FLEET;
                    key = "p:" + JointHooks.ownerMemberId(idOf(ship, member));
                } else if ((source != null && source == playerFleet) || (source == null && !ally)) {
                    who = JointShipOwner.FIGHTER_FLEET;
                    key = "f:" + idOf(ship, member);
                } else {
                    who = JointShipOwner.NPC_ALLY;
                    key = "n:" + idOf(ship, member);
                }
            }
            CombatTaskManagerAPI tasks = owner == 0 ? (ally ? allyTasks : playerTasks) : null;
            String assignment = "";
            if (tasks != null) {
                CombatFleetManagerAPI.AssignmentInfo info = tasks.getAssignmentFor(ship);
                if (info != null && info.getType() != null) {
                    assignment = info.getType().name();
                }
            }
            boolean alive = ship.isAlive() && !ship.isHulk();
            if (ships.containsKey(key)) {
                continue; // first one wins, as in JointRoster, so the key and the ship it orders agree
            }
            entries.add(new JointRoster.Entry(key, who, ally, hullSize(ship), ship.isStation(),
                    alive, ship.isRetreating(), ship == playerShip || flownByCoopCombat(ship),
                    ship.getLocation().x, ship.getLocation().y, ship.getFacing(), ship.getHullLevel(),
                    ship.getCurrentCR(), ship.getFluxLevel(), ship.getName(), assignment));
            ships.put(key, ship);
        }
        return new Snapshot(JointRoster.of(entries), ships);
    }

    /**
     * Whether a combat ship gets a roster line. Fighters, drones and shuttle pods never do. Nor does a
     * module of a multi-module ship or station: it is part of its parent, cannot be ordered on its own
     * (orders go to the parent's {@code DeployedFleetMemberAPI}), and if it reports the parent's fleet
     * member it would take the parent's key, so an order or a target could land on the module.
     */
    static boolean listed(ShipAPI ship) {
        return ship != null && !ship.isFighter() && !ship.isDrone() && !ship.isShuttlePod()
                && !ship.isStationModule();
    }

    static String idOf(ShipAPI ship, FleetMemberAPI member) {
        if (member != null && member.getId() != null) {
            return member.getId();
        }
        return ship.getId();
    }

    static int hullSize(ShipAPI ship) {
        if (ship.getHullSize() == null) {
            return 0;
        }
        return switch (ship.getHullSize()) {
            case FRIGATE -> JointRoster.FRIGATE;
            case DESTROYER -> JointRoster.DESTROYER;
            case CRUISER -> JointRoster.CRUISER;
            case CAPITAL_SHIP -> JointRoster.CAPITAL;
            default -> 0;
        };
    }

    /**
     * Custom-data key a Cooperative Combat fork may set on the ship a second player flies (proposed
     * contract addition, see HOOKS.md). Checked first; the class-name fallback below needs no change
     * to that mod.
     */
    public static final String FLOWN_BY_KEY = "coop.flownByPlayer";

    private static final Map<Class<?>, MethodHandle> UNWRAP = new HashMap<>();
    private static final MethodHandle NO_UNWRAP = MethodHandles.constant(Object.class, null);

    /**
     * Cooperative Combat swaps in its own {@code CoOpShipAI} for a ship a second player flies; the
     * engine hands it back wrapped in {@code Ship.ShipAIWrapper}, whose {@code getAI()} the fork itself
     * calls. Reached through {@code java.lang.invoke} because {@code java.lang.reflect} is blocked.
     */
    static boolean flownByCoopCombat(ShipAPI ship) {
        Map<String, Object> data = ship.getCustomData();
        if (data != null && data.get(FLOWN_BY_KEY) != null) {
            return true;
        }
        Object ai = ship.getShipAI();
        if (ai == null) {
            return false;
        }
        if (isCoopCombatAi(ai)) {
            return true;
        }
        Object inner = unwrap(ai);
        return inner != null && isCoopCombatAi(inner);
    }

    private static boolean isCoopCombatAi(Object ai) {
        return ai.getClass().getSimpleName().startsWith("CoOpShipAI");
    }

    private static Object unwrap(Object wrapper) {
        MethodHandle handle = UNWRAP.computeIfAbsent(wrapper.getClass(), JointRosterReader::findGetAi);
        if (handle == NO_UNWRAP) {
            return null;
        }
        try {
            return handle.invoke(wrapper);
        } catch (Throwable ex) {
            return null;
        }
    }

    private static MethodHandle findGetAi(Class<?> type) {
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        for (Class<?> returns : new Class<?>[]{ShipAIPlugin.class, Object.class}) {
            try {
                return lookup.findVirtual(type, "getAI", MethodType.methodType(returns));
            } catch (Throwable ex) {
                // try the next return type
            }
        }
        return NO_UNWRAP;
    }

    static BattleAPI currentBattle() {
        if (Global.getSector() == null || Global.getSector().getPlayerFleet() == null) {
            return null;
        }
        return Global.getSector().getPlayerFleet().getBattle();
    }

    static boolean isPartnerMirror(CampaignFleetAPI fleet) {
        return fleet != null && fleet.getMemoryWithoutUpdate() != null
                && fleet.getMemoryWithoutUpdate().getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG);
    }
}
