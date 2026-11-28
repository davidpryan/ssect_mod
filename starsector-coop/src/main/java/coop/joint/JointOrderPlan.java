package coop.joint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns an accepted order into task-manager steps. Pure.
 *
 * <p>One vanilla assignment lives in one task manager, and side 0 has two: the player's
 * ({@code getTaskManager(false)}) and the ally's ({@code getTaskManager(true)}), chosen per ship by
 * {@code DeployedFleetMemberAPI.isAlly()}. So an order whose subjects span both fleets becomes one
 * step per manager. Under {@link JointCpMode#VANILLA_POOLS} each manager then charges its own pool,
 * so each fleet pays for orders to its own ships.
 */
public final class JointOrderPlan {

    public enum StepKind {
        /** {@code createAssignment(type, target, useCp)} then {@code giveAssignment} per subject. */
        ASSIGN,
        /** {@code createAssignment} only, no subjects (AVOID marks). */
        MARK,
        /** {@code orderRetreat(member, useCp, false)} per subject. */
        RETREAT,
        /** {@code orderSearchAndDestroy(member, false)} per subject. */
        CANCEL,
        /** {@code setFullAssault(true)} on the manager; only when the issuer commands all of it. */
        FULL_ASSAULT_FLAG,
        /** {@code ShipAIConfig.personalityOverride} per subject. */
        STANCE
    }

    /**
     * @param ally            which side-0 task manager
     * @param assignmentType  {@code CombatAssignmentType} name for ASSIGN and MARK
     */
    public record Step(StepKind kind, boolean ally, String assignmentType, List<String> subjects,
                       JointTargetKind targetKind, String targetRef, float x, float y, boolean useCp,
                       String arg) {
        public Step {
            subjects = subjects == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(subjects));
            targetRef = targetRef == null ? "" : targetRef;
            arg = arg == null ? "" : arg;
        }
    }

    private JointOrderPlan() {
    }

    public static List<Step> plan(JointVerdict verdict, JointRoster roster, JointCpMode cpMode) {
        if (verdict == null || !verdict.accepted() || verdict.order() == null) {
            return List.of();
        }
        JointOrder order = verdict.order();
        JointRoster ships = roster == null ? JointRoster.empty() : roster;
        boolean useCp = cpMode == JointCpMode.VANILLA_POOLS && order.issuer() != JointSeat.DOCTRINE;
        Map<Boolean, List<String>> byManager = splitByManager(order.subjects(), ships);
        List<Step> steps = new ArrayList<>();
        JointOrderType type = order.type();
        switch (type.shape()) {
            case ASSIGN -> byManager.forEach((ally, subjects) -> steps.add(step(StepKind.ASSIGN, ally,
                    type.assignmentType(order.arg()), subjects, order, useCp)));
            case MARK -> {
                // A mark belongs to a manager; put it in every manager that has ships the issuer commands,
                // or the player's manager if none do.
                if (byManager.isEmpty()) {
                    steps.add(step(StepKind.MARK, false, type.assignmentType(order.arg()), List.of(), order, useCp));
                } else {
                    byManager.keySet().forEach(ally -> steps.add(step(StepKind.MARK, ally,
                            type.assignmentType(order.arg()), List.of(), order, useCp)));
                }
            }
            case RETREAT, FLEET_RETREAT -> byManager.forEach((ally, subjects) ->
                    steps.add(step(StepKind.RETREAT, ally, null, subjects, order, useCp)));
            case CANCEL -> byManager.forEach((ally, subjects) ->
                    steps.add(step(StepKind.CANCEL, ally, null, subjects, order, false)));
            case FLEET_ASSAULT -> byManager.forEach((ally, subjects) -> {
                steps.add(step(StepKind.CANCEL, ally, null, subjects, order, false));
                if (commandsWholeManager(ally, subjects, ships)) {
                    steps.add(step(StepKind.FULL_ASSAULT_FLAG, ally, null, List.of(), order, false));
                }
            });
            case STANCE -> byManager.forEach((ally, subjects) ->
                    steps.add(step(StepKind.STANCE, ally, null, subjects, order, false)));
        }
        return steps;
    }

    private static Step step(StepKind kind, boolean ally, String assignmentType, List<String> subjects,
                             JointOrder order, boolean useCp) {
        return new Step(kind, ally, assignmentType, subjects, order.targetKind(), order.targetRef(), order.x(),
                order.y(), useCp, order.arg());
    }

    /** Player manager first, then ally, each in the order's subject order. Unknown keys are dropped. */
    static Map<Boolean, List<String>> splitByManager(List<String> subjects, JointRoster roster) {
        Map<Boolean, List<String>> out = new LinkedHashMap<>();
        for (boolean ally : new boolean[]{false, true}) {
            for (String key : subjects) {
                JointRoster.Entry entry = roster.get(key);
                if (entry != null && entry.allyManager() == ally) {
                    out.computeIfAbsent(ally, k -> new ArrayList<>()).add(key);
                }
            }
        }
        return out;
    }

    /** True when every living, non-station side-0 ship in that manager is among {@code subjects}. */
    static boolean commandsWholeManager(boolean ally, List<String> subjects, JointRoster roster) {
        for (JointRoster.Entry entry : roster.entries()) {
            if (entry.owner() == JointShipOwner.ENEMY || entry.allyManager() != ally || !entry.alive()
                    || entry.station() || entry.piloted()) {
                continue;
            }
            if (!subjects.contains(entry.key())) {
                return false;
            }
        }
        return true;
    }
}
