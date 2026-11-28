package coop.joint;

import com.fs.starfarer.api.combat.AssignmentTargetAPI;
import com.fs.starfarer.api.combat.BattleObjectiveAPI;
import com.fs.starfarer.api.combat.CombatAssignmentType;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatFleetManagerAPI;
import com.fs.starfarer.api.combat.CombatTaskManagerAPI;
import com.fs.starfarer.api.combat.DeployedFleetMemberAPI;
import com.fs.starfarer.api.combat.ShipAIPlugin;
import com.fs.starfarer.api.combat.ShipAPI;
import org.lwjgl.util.vector.Vector2f;

import java.util.List;
import java.util.Map;

/**
 * {@link JointTaskPort} against the real combat engine. Every count is read back from the engine
 * ({@code getAssignmentFor}, {@code isRetreating}), because a paid order on an empty pool fails
 * silently.
 *
 * <p>Unverified in game (see the probe): that a direct assignment from the ally manager sticks
 * against the allied admiral's reassignment pass, and that an escort target governed by the other
 * manager is accepted.
 */
public final class JointEngineTaskPort implements JointTaskPort {

    private final CombatEngineAPI engine;
    private final Map<String, ShipAPI> ships;
    private final JointStanceBook stances;

    public JointEngineTaskPort(CombatEngineAPI engine, Map<String, ShipAPI> ships, JointStanceBook stances) {
        this.engine = engine;
        this.ships = ships;
        this.stances = stances;
    }

    private CombatFleetManagerAPI side0() {
        return engine.getFleetManager(0);
    }

    private CombatTaskManagerAPI tasks(boolean ally) {
        CombatFleetManagerAPI fm = side0();
        return fm == null ? null : fm.getTaskManager(ally);
    }

    private DeployedFleetMemberAPI deployed(String key) {
        ShipAPI ship = ships.get(key);
        if (ship == null) {
            return null;
        }
        CombatFleetManagerAPI fm = engine.getFleetManager(ship.getOwner());
        return fm == null ? null : fm.getDeployedFleetMember(ship);
    }

    private AssignmentTargetAPI target(JointOrderPlan.Step step, CombatTaskManagerAPI tm) {
        return switch (step.targetKind()) {
            case SHIP -> deployed(step.targetRef());
            case OBJECTIVE -> {
                List<BattleObjectiveAPI> objectives = engine.getObjectives();
                int index;
                try {
                    index = Integer.parseInt(step.targetRef().trim());
                } catch (NumberFormatException ex) {
                    yield null;
                }
                yield objectives != null && index >= 0 && index < objectives.size() ? objectives.get(index) : null;
            }
            case POINT -> tm.createWaypoint2(new Vector2f(step.x(), step.y()), step.ally());
            case NONE -> null;
        };
    }

    @Override
    public int assign(JointOrderPlan.Step step) {
        CombatTaskManagerAPI tm = tasks(step.ally());
        if (tm == null) {
            return 0;
        }
        AssignmentTargetAPI target = target(step, tm);
        if (target == null) {
            return 0;
        }
        CombatFleetManagerAPI.AssignmentInfo info = tm.createAssignment(
                CombatAssignmentType.valueOf(step.assignmentType()), target, step.useCp());
        if (info == null) {
            return 0;
        }
        int confirmed = 0;
        for (String key : step.subjects()) {
            DeployedFleetMemberAPI member = deployed(key);
            if (member == null || member.getShip() == null) {
                continue;
            }
            tm.giveAssignment(member, info, step.useCp());
            CombatFleetManagerAPI.AssignmentInfo now = tm.getAssignmentFor(member.getShip());
            if (now != null && now.getType() == info.getType()) {
                confirmed++;
            }
        }
        return confirmed;
    }

    @Override
    public boolean mark(JointOrderPlan.Step step) {
        CombatTaskManagerAPI tm = tasks(step.ally());
        if (tm == null) {
            return false;
        }
        AssignmentTargetAPI target = target(step, tm);
        return target != null && tm.createAssignment(CombatAssignmentType.valueOf(step.assignmentType()), target,
                step.useCp()) != null;
    }

    @Override
    public int retreat(JointOrderPlan.Step step) {
        CombatTaskManagerAPI tm = tasks(step.ally());
        if (tm == null) {
            return 0;
        }
        int confirmed = 0;
        for (String key : step.subjects()) {
            DeployedFleetMemberAPI member = deployed(key);
            if (member == null || member.getShip() == null || !member.canBeGivenRetreatOrders()) {
                continue;
            }
            tm.orderRetreat(member, step.useCp(), false);
            CombatFleetManagerAPI.AssignmentInfo now = tm.getAssignmentFor(member.getShip());
            if (member.getShip().isRetreating() || (now != null && now.getType() == CombatAssignmentType.RETREAT)) {
                confirmed++;
            }
        }
        return confirmed;
    }

    @Override
    public int cancel(JointOrderPlan.Step step) {
        CombatTaskManagerAPI tm = tasks(step.ally());
        if (tm == null) {
            return 0;
        }
        int confirmed = 0;
        for (String key : step.subjects()) {
            DeployedFleetMemberAPI member = deployed(key);
            if (member == null) {
                continue;
            }
            tm.orderSearchAndDestroy(member, false);
            confirmed++;
        }
        return confirmed;
    }

    @Override
    public boolean fullAssault(boolean ally) {
        CombatTaskManagerAPI tm = tasks(ally);
        if (tm == null) {
            return false;
        }
        tm.setFullAssault(true);
        return tm.isFullAssault();
    }

    @Override
    public int stance(JointOrderPlan.Step step) {
        int changed = 0;
        for (String key : step.subjects()) {
            ShipAPI ship = ships.get(key);
            ShipAIPlugin ai = ship == null || ship == engine.getPlayerShip() ? null : ship.getShipAI();
            if (ai == null || ai.getConfig() == null || JointRosterReader.flownByCoopCombat(ship)) {
                continue;
            }
            String value = stances.change(key, ai.getConfig().personalityOverride, step.arg());
            ai.getConfig().personalityOverride = value;
            ai.forceCircumstanceEvaluation();
            changed++;
        }
        return changed;
    }

    /** Puts every stance back; call when the battle ends. */
    public static void restoreStances(Map<String, ShipAPI> ships, JointStanceBook stances) {
        for (Map.Entry<String, String> entry : stances.restoreAll().entrySet()) {
            ShipAPI ship = ships.get(entry.getKey());
            ShipAIPlugin ai = ship == null ? null : ship.getShipAI();
            if (ai != null && ai.getConfig() != null) {
                ai.getConfig().personalityOverride = entry.getValue();
            }
        }
    }
}
