package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static coop.joint.JointTestShips.standard;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointOrderPlanTest {

    private static List<JointOrderPlan.Step> plan(JointOrder order, JointCpMode cp) {
        return JointOrderPlan.plan(JointVerdict.accept(order, 0), standard(), cp);
    }

    @Test
    void mixedFleetsSplitIntoOneStepPerManager() {
        List<JointOrderPlan.Step> steps = plan(JointOrder.atShip(1, JointSeat.PARTNER, JointOrderType.ENGAGE,
                List.of("p:x", "f:a", "p:y"), "e:1", ""), JointCpMode.FREE);
        assertEquals(2, steps.size());
        assertFalse(steps.get(0).ally());
        assertEquals(List.of("f:a"), steps.get(0).subjects());
        assertTrue(steps.get(1).ally());
        assertEquals(List.of("p:x", "p:y"), steps.get(1).subjects());
        assertEquals("ENGAGE", steps.get(1).assignmentType());
        assertEquals("e:1", steps.get(1).targetRef());
    }

    @Test
    void escortSizeComesFromTheArgument() {
        assertEquals("HEAVY_ESCORT", plan(JointOrder.atShip(1, JointSeat.PARTNER, JointOrderType.ESCORT,
                List.of("p:x"), "p:y", "heavy"), JointCpMode.FREE).get(0).assignmentType());
        assertEquals("MEDIUM_ESCORT", plan(JointOrder.atShip(1, JointSeat.PARTNER, JointOrderType.ESCORT,
                List.of("p:x"), "p:y", ""), JointCpMode.FREE).get(0).assignmentType());
    }

    @Test
    void vanillaPoolsPayExceptForTheDoctrine() {
        assertTrue(plan(JointOrder.untargeted(1, JointSeat.PARTNER, JointOrderType.RETREAT, List.of("p:x"), ""),
                JointCpMode.VANILLA_POOLS).get(0).useCp());
        assertFalse(plan(JointOrder.untargeted(1, JointSeat.DOCTRINE, JointOrderType.RETREAT, List.of("p:x"), ""),
                JointCpMode.VANILLA_POOLS).get(0).useCp());
        assertFalse(plan(JointOrder.untargeted(1, JointSeat.PARTNER, JointOrderType.RETREAT, List.of("p:x"), ""),
                JointCpMode.FREE).get(0).useCp());
        assertFalse(plan(JointOrder.untargeted(1, JointSeat.PARTNER, JointOrderType.CANCEL, List.of("p:x"), ""),
                JointCpMode.VANILLA_POOLS).get(0).useCp());
    }

    @Test
    void fullAssaultFlagOnlyWhenTheIssuerCommandsTheWholeManager() {
        // The ally manager also holds the NPC ally, so the partner cannot flag it.
        List<JointOrderPlan.Step> partner = plan(JointOrder.untargeted(1, JointSeat.PARTNER,
                JointOrderType.FULL_ASSAULT, List.of("p:x", "p:y", "p:z"), ""), JointCpMode.FREE);
        assertEquals(1, partner.size());
        assertEquals(JointOrderPlan.StepKind.CANCEL, partner.get(0).kind());
        List<JointOrderPlan.Step> fighter = plan(JointOrder.untargeted(1, JointSeat.FIGHTER,
                JointOrderType.FULL_ASSAULT, List.of("f:a", "f:b"), ""), JointCpMode.FREE);
        assertEquals(2, fighter.size());
        assertEquals(JointOrderPlan.StepKind.FULL_ASSAULT_FLAG, fighter.get(1).kind());
        assertFalse(fighter.get(1).ally());
    }

    @Test
    void avoidMarksEveryCommandedManager() {
        List<JointOrderPlan.Step> steps = plan(JointOrder.atShip(1, JointSeat.PARTNER, JointOrderType.AVOID,
                List.of("p:x", "f:a"), "e:2", ""), JointCpMode.FREE);
        assertEquals(2, steps.size());
        assertTrue(steps.stream().allMatch(s -> s.kind() == JointOrderPlan.StepKind.MARK && s.subjects().isEmpty()));
        assertEquals(1, plan(JointOrder.atShip(1, JointSeat.PARTNER, JointOrderType.AVOID, List.of(), "e:2", ""),
                JointCpMode.FREE).size());
    }

    @Test
    void refusedVerdictPlansNothing() {
        assertTrue(JointOrderPlan.plan(JointVerdict.reject(null, JointRejectReason.DISABLED), standard(),
                JointCpMode.FREE).isEmpty());
    }

    @Test
    void unknownSubjectsAreDropped() {
        List<JointOrderPlan.Step> steps = plan(JointOrder.untargeted(1, JointSeat.PARTNER, JointOrderType.STANCE,
                new ArrayList<>(List.of("p:x", "p:ghost")), "aggressive"), JointCpMode.FREE);
        assertEquals(List.of("p:x"), steps.get(0).subjects());
        assertEquals("aggressive", steps.get(0).arg());
    }
}
