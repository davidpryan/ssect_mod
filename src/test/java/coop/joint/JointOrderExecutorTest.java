package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointOrderExecutorTest {

    /** Takes every subject except those named in {@code refuse}; can be told to throw on one kind. */
    static final class FakePort implements JointTaskPort {
        final List<String> calls = new ArrayList<>();
        final List<String> refuse = new ArrayList<>();
        JointOrderPlan.StepKind throwOn;

        private int take(JointOrderPlan.Step step) {
            calls.add(step.kind() + (step.ally() ? "@ally" : "@player") + step.subjects());
            if (step.kind() == throwOn) {
                throw new IllegalStateException("engine said no");
            }
            return (int) step.subjects().stream().filter(s -> !refuse.contains(s)).count();
        }

        @Override
        public int assign(JointOrderPlan.Step step) {
            return take(step);
        }

        @Override
        public boolean mark(JointOrderPlan.Step step) {
            take(step);
            return true;
        }

        @Override
        public int retreat(JointOrderPlan.Step step) {
            return take(step);
        }

        @Override
        public int cancel(JointOrderPlan.Step step) {
            return take(step);
        }

        @Override
        public boolean fullAssault(boolean ally) {
            calls.add("FLAG" + (ally ? "@ally" : "@player"));
            return true;
        }

        @Override
        public int stance(JointOrderPlan.Step step) {
            return take(step);
        }
    }

    private static List<JointOrderPlan.Step> plan(JointOrder order) {
        return JointOrderPlan.plan(JointVerdict.accept(order, 0), JointTestShips.standard(), JointCpMode.FREE);
    }

    @Test
    void countsWhatTheEngineConfirmed() {
        FakePort port = new FakePort();
        port.refuse.add("p:y");
        JointOrderExecutor.Result r = JointOrderExecutor.run(plan(JointOrder.atShip(1, JointSeat.PARTNER,
                JointOrderType.ENGAGE, List.of("p:x", "p:y", "f:a"), "e:1", "")), port);
        assertEquals(3, r.attempted());
        assertEquals(2, r.applied());
        assertTrue(r.tookAny());
    }

    @Test
    void oneFailingStepDoesNotStopTheRest() {
        FakePort port = new FakePort();
        port.throwOn = JointOrderPlan.StepKind.RETREAT;
        JointOrderExecutor.Result r = JointOrderExecutor.run(plan(JointOrder.untargeted(1, JointSeat.PARTNER,
                JointOrderType.RETREAT, List.of("f:a", "p:x"), "")), port);
        assertEquals(2, port.calls.size());
        assertEquals(0, r.applied());
        assertNotNull(r.firstError());
        assertFalse(r.tookAny());
    }

    @Test
    void assaultFlagIsNotDoubleCounted() {
        FakePort port = new FakePort();
        JointOrderExecutor.Result r = JointOrderExecutor.run(plan(JointOrder.untargeted(1, JointSeat.FIGHTER,
                JointOrderType.FULL_ASSAULT, List.of("f:a", "f:b"), "")), port);
        assertEquals(2, r.attempted());
        assertEquals(2, r.applied());
        assertTrue(port.calls.contains("FLAG@player"));
    }
}
