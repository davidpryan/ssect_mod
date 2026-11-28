package coop.joint;

import java.util.List;

/**
 * Runs a plan against a {@link JointTaskPort} and reports what the engine actually took. A step
 * that throws counts as zero and the rest still run; a combat plugin must never let an engine
 * exception escape.
 */
public final class JointOrderExecutor {

    /** {@code attempted} counts subjects (or one per subject-less step); {@code applied} what took. */
    public record Result(int attempted, int applied, String firstError) {
        public boolean tookAny() {
            return applied > 0;
        }
    }

    private JointOrderExecutor() {
    }

    public static Result run(List<JointOrderPlan.Step> steps, JointTaskPort port) {
        int attempted = 0;
        int applied = 0;
        String firstError = null;
        for (JointOrderPlan.Step step : steps) {
            int want = Math.max(1, step.subjects().size());
            if (step.kind() == JointOrderPlan.StepKind.FULL_ASSAULT_FLAG) {
                want = 0; // a flag rides on the CANCEL step before it; do not double count
            }
            attempted += want;
            try {
                int got = switch (step.kind()) {
                    case ASSIGN -> port.assign(step);
                    case MARK -> port.mark(step) ? 1 : 0;
                    case RETREAT -> port.retreat(step);
                    case CANCEL -> port.cancel(step);
                    case FULL_ASSAULT_FLAG -> {
                        port.fullAssault(step.ally());
                        yield 0;
                    }
                    case STANCE -> port.stance(step);
                };
                applied += Math.max(0, Math.min(want, got));
            } catch (RuntimeException ex) {
                if (firstError == null) {
                    firstError = step.kind() + ": " + ex;
                }
            }
        }
        return new Result(attempted, applied, firstError);
    }
}
