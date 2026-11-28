package coop.joint;

import com.fs.starfarer.api.combat.AdmiralAIPlugin;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatAssignmentType;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.CombatTaskManagerAPI;
import com.fs.starfarer.api.combat.DeployedFleetMemberAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * One-battle probe that answers the engine questions joint command rests on. Off unless the game
 * is launched with {@code -Dcoop.joint.probe=<steps>}; every line it writes starts with
 * {@code Coop joint probe} in {@code starsector.log}.
 *
 * <p>Steps (comma-separated):
 * <ul>
 *   <li>{@code read} (always on with any step): allied admiral present and its class; whether
 *       {@code advance} runs while paused; both side-0 command-point pools at frame 1 and every 10 s;
 *       for every side-0 ship the three ally flags ({@code ShipAPI}, {@code FleetMemberAPI},
 *       {@code DeployedFleetMemberAPI}), {@code canBeGivenOrders} and the assignment each task manager
 *       reports; enemies visible to side 0's fog.</li>
 *   <li>{@code order}: 8 s in, a free ENGAGE through the ally manager for the first partner ship,
 *       read back from both managers at once, after 2 s and after 5 s (does it stick against the
 *       allied admiral?).</li>
 *   <li>{@code flipShip}: 6 s in, {@code ShipAPI.setAlly(false)} on the first partner ship, flags
 *       logged before and after, then a free ENGAGE through the <em>player</em> manager read back from
 *       both. Then open the tactical map and try to select that ship. Restored at the end.</li>
 *   <li>{@code flipMember}: on the first frame, {@code FleetMemberAPI.setAlly(false)} on the partner
 *       members still in reserve, to see whether they deploy into the player's war room. Restored at
 *       the end of combat. <b>Throwaway saves only</b>: if the game exits mid-battle, the flag may
 *       stay off and change recovery.</li>
 * </ul>
 */
public class JointCommandProbePlugin extends BaseEveryFrameCombatPlugin {

    public static final String PROPERTY = "coop.joint.probe";
    private static final String P = "Coop joint probe: ";

    private CombatEngineAPI engine;
    private Set<String> steps = Set.of();
    private boolean started;
    private boolean done;
    private int pausedFrames;
    private boolean pausedReported;
    private float lastDump = -100f;
    private final List<FleetMemberAPI> flippedMembers = new ArrayList<>();
    private ShipAPI flippedShip;
    private boolean flipShipDone;
    private boolean orderDone;
    private ShipAPI orderedShip;
    private float orderedAt;
    private int orderChecks;

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
        String value = null;
        try {
            value = System.getProperty(PROPERTY);
        } catch (RuntimeException ex) {
            // unreadable: probe stays off
        }
        if (value == null || value.isBlank()) {
            return;
        }
        Set<String> parsed = new HashSet<>();
        for (String part : value.split(",")) {
            if (!part.isBlank()) {
                parsed.add(part.trim().toLowerCase(Locale.ROOT));
            }
        }
        parsed.add("read");
        steps = parsed;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (steps.isEmpty() || done || engine == null) {
            return;
        }
        try {
            if (!engine.isInCampaign() || engine.isSimulation()) {
                return;
            }
            if (!started) {
                started = true;
                firstFrame();
            }
            if (engine.isPaused()) {
                pausedFrames++;
                if (!pausedReported && pausedFrames >= 30) {
                    pausedReported = true;
                    CoopLog.info(JointCommandProbePlugin.class, P + "advance runs while combat is paused (30 frames seen)");
                }
            }
            if (engine.isCombatOver()) {
                restore();
                CoopLog.info(JointCommandProbePlugin.class, P + "combat over; paused frames seen " + pausedFrames);
                done = true;
                return;
            }
            float t = engine.getTotalElapsedTime(false);
            if (t - lastDump >= 10f) {
                lastDump = t;
                dump("t=" + Math.round(t) + "s");
            }
            if (steps.contains("flipship") && !flipShipDone && t >= 6f) {
                flipShipDone = true;
                flipShip();
            }
            if (steps.contains("order") && !orderDone && t >= 8f) {
                orderDone = true;
                orderOne();
            }
            if (orderedShip != null && orderChecks < 2) {
                float since = t - orderedAt;
                if ((orderChecks == 0 && since >= 2f) || (orderChecks == 1 && since >= 5f)) {
                    orderChecks++;
                    CoopLog.info(JointCommandProbePlugin.class, P + "order read-back after " + Math.round(since)
                            + "s: " + assignments(orderedShip));
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointCommandProbePlugin.class, P + "frame failed", ex);
            done = true;
            restore();
        }
    }

    private void firstFrame() {
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        AdmiralAIPlugin admiral = side0 == null ? null : side0.getAdmiralAI();
        CoopLog.info(JointCommandProbePlugin.class, P + "steps " + steps + "; side-0 admiral "
                + (admiral == null ? "null" : admiral.getClass().getName()));
        if (steps.contains("flipmember") && side0 != null) {
            JointRosterReader.Snapshot snap = JointRosterReader.read(engine);
            Set<String> partnerIds = new HashSet<>();
            for (Map.Entry<String, ShipAPI> e : snap.ships().entrySet()) {
                if (e.getKey().startsWith("p:") && e.getValue().getFleetMember() != null) {
                    partnerIds.add(e.getValue().getFleetMember().getId());
                }
            }
            for (FleetMemberAPI member : side0.getReservesCopy()) {
                if (member != null && member.isAlly() && !partnerIds.contains(member.getId())
                        && isPartnerMember(member)) {
                    member.setAlly(false);
                    flippedMembers.add(member);
                }
            }
            CoopLog.info(JointCommandProbePlugin.class, P + "flipMember: cleared the ally flag on "
                    + flippedMembers.size() + " partner reserve member(s); watch whether they appear in your deploy list");
        }
        dump("frame 1");
    }

    private boolean isPartnerMember(FleetMemberAPI member) {
        com.fs.starfarer.api.campaign.BattleAPI battle = JointRosterReader.currentBattle();
        return battle != null && JointRosterReader.isPartnerMirror(battle.getSourceFleet(member));
    }

    private void dump(String when) {
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        if (side0 == null) {
            return;
        }
        CombatTaskManagerAPI player = side0.getTaskManager(false);
        CombatTaskManagerAPI ally = side0.getTaskManager(true);
        CoopLog.info(JointCommandProbePlugin.class, P + when + " CP player " + cp(player) + ", ally " + cp(ally)
                + ", same manager object " + (player == ally));
        int reserves = 0;
        int allyReserves = 0;
        int partnerReserves = 0;
        for (FleetMemberAPI member : side0.getReservesCopy()) {
            reserves++;
            if (member.isAlly()) {
                allyReserves++;
            }
            if (isPartnerMember(member)) {
                partnerReserves++;
            }
        }
        CoopLog.info(JointCommandProbePlugin.class, P + when + " side-0 reserves " + reserves + " (ally " + allyReserves
                + ", partner " + partnerReserves + "), strength " + side0.getCurrStrength() + "/" + side0.getMaxStrength());
        FogOfWarAPI fog = engine.getFogOfWar(0);
        int enemies = 0;
        int visible = 0;
        JointRosterReader.Snapshot snap = JointRosterReader.read(engine);
        for (Map.Entry<String, ShipAPI> e : snap.ships().entrySet()) {
            ShipAPI ship = e.getValue();
            if (ship.getOwner() == 1) {
                enemies++;
                if (fog != null && fog.isVisible(ship)) {
                    visible++;
                }
                continue;
            }
            FleetMemberAPI member = ship.getFleetMember();
            DeployedFleetMemberAPI dfm = side0.getDeployedFleetMemberEvenIfDisabled(ship);
            CoopLog.info(JointCommandProbePlugin.class, P + when + " ship " + e.getKey() + " '" + ship.getName()
                    + "' ship.isAlly=" + ship.isAlly() + " member.isAlly=" + (member == null ? "n/a" : member.isAlly())
                    + " dfm.isAlly=" + (dfm == null ? "n/a" : dfm.isAlly()) + " canBeGivenOrders="
                    + (dfm == null ? "n/a" : dfm.canBeGivenOrders()) + " " + assignments(ship)
                    + " memberId=" + (member == null ? "n/a" : member.getId()));
        }
        CoopLog.info(JointCommandProbePlugin.class, P + when + " enemies " + enemies + ", visible to side 0 " + visible);
    }

    private static String cp(CombatTaskManagerAPI tm) {
        return tm == null ? "n/a" : tm.getCommandPointsLeft() + " (stat " + tm.getCommandPointsStat().getModifiedValue()
                + ", full retreat " + tm.isInFullRetreat() + ")";
    }

    private String assignments(ShipAPI ship) {
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        return "playerMgr=" + typeOf(side0.getTaskManager(false).getAssignmentFor(ship)) + " allyMgr="
                + typeOf(side0.getTaskManager(true).getAssignmentFor(ship));
    }

    private static String typeOf(CombatFleetManagerAPI.AssignmentInfo info) {
        return info == null || info.getType() == null ? "none" : info.getType().name();
    }

    private ShipAPI firstPartnerShip(JointRosterReader.Snapshot snap) {
        for (Map.Entry<String, ShipAPI> e : snap.ships().entrySet()) {
            JointRoster.Entry entry = snap.roster().get(e.getKey());
            if (entry != null && entry.owner() == JointShipOwner.PARTNER_FLEET && entry.alive() && !entry.piloted()) {
                return e.getValue();
            }
        }
        return null;
    }

    private DeployedFleetMemberAPI nearestEnemy(ShipAPI from) {
        CombatFleetManagerAPI side1 = engine.getFleetManager(1);
        DeployedFleetMemberAPI best = null;
        float bestDist = Float.MAX_VALUE;
        for (DeployedFleetMemberAPI dfm : side1.getDeployedCopyDFM()) {
            if (dfm.getShip() == null || dfm.isFighterWing() || !dfm.getShip().isAlive()) {
                continue;
            }
            float dx = dfm.getShip().getLocation().x - from.getLocation().x;
            float dy = dfm.getShip().getLocation().y - from.getLocation().y;
            if (dx * dx + dy * dy < bestDist) {
                bestDist = dx * dx + dy * dy;
                best = dfm;
            }
        }
        return best;
    }

    private void orderOne() {
        JointRosterReader.Snapshot snap = JointRosterReader.read(engine);
        ShipAPI ship = firstPartnerShip(snap);
        if (ship == null) {
            CoopLog.info(JointCommandProbePlugin.class, P + "order: no partner ship deployed");
            return;
        }
        giveEngage(ship, true, "order");
        orderedShip = ship;
        orderedAt = engine.getTotalElapsedTime(false);
    }

    private void giveEngage(ShipAPI ship, boolean allyManager, String label) {
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        DeployedFleetMemberAPI member = side0.getDeployedFleetMember(ship);
        DeployedFleetMemberAPI enemy = nearestEnemy(ship);
        if (member == null || enemy == null) {
            CoopLog.info(JointCommandProbePlugin.class, P + label + ": no member or no enemy");
            return;
        }
        CombatTaskManagerAPI tm = side0.getTaskManager(allyManager);
        CombatFleetManagerAPI.AssignmentInfo info = tm.createAssignment(CombatAssignmentType.ENGAGE, enemy, false);
        if (info != null) {
            tm.giveAssignment(member, info, false);
        }
        CoopLog.info(JointCommandProbePlugin.class, P + label + ": ENGAGE via " + (allyManager ? "ally" : "player")
                + " manager, created " + (info != null) + ", read-back " + assignments(ship) + " on '" + ship.getName() + "'");
    }

    private void flipShip() {
        JointRosterReader.Snapshot snap = JointRosterReader.read(engine);
        ShipAPI ship = firstPartnerShip(snap);
        if (ship == null) {
            CoopLog.info(JointCommandProbePlugin.class, P + "flipShip: no partner ship deployed");
            return;
        }
        CombatFleetManagerAPI side0 = engine.getFleetManager(0);
        DeployedFleetMemberAPI dfm = side0.getDeployedFleetMember(ship);
        String before = "ship.isAlly=" + ship.isAlly() + " dfm.isAlly=" + (dfm == null ? "n/a" : dfm.isAlly());
        ship.setAlly(false);
        flippedShip = ship;
        DeployedFleetMemberAPI after = side0.getDeployedFleetMember(ship);
        CoopLog.info(JointCommandProbePlugin.class, P + "flipShip on '" + ship.getName() + "': before " + before
                + "; after ship.isAlly=" + ship.isAlly() + " dfm.isAlly=" + (after == null ? "n/a" : after.isAlly())
                + ". Now open the tactical map and try to select it.");
        giveEngage(ship, false, "flipShip");
    }

    private void restore() {
        for (FleetMemberAPI member : flippedMembers) {
            member.setAlly(true);
        }
        if (!flippedMembers.isEmpty()) {
            CoopLog.info(JointCommandProbePlugin.class, P + "restored the ally flag on " + flippedMembers.size()
                    + " member(s)");
        }
        flippedMembers.clear();
        if (flippedShip != null) {
            flippedShip.setAlly(true);
            CoopLog.info(JointCommandProbePlugin.class, P + "restored ShipAPI ally flag on '" + flippedShip.getName() + "'");
            flippedShip = null;
        }
        orderedShip = null;
    }
}
