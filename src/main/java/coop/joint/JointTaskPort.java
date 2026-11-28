package coop.joint;

/**
 * The engine calls a plan needs, so plans can run against a fake in tests.
 * {@code JointEngineTaskPort} is the real implementation. Each method returns how many subjects
 * the engine confirmed by reading back (assignment or retreat state), never a hopeful count.
 */
public interface JointTaskPort {

    int assign(JointOrderPlan.Step step);

    /** Creates the assignment with no subjects; true when the engine returned one. */
    boolean mark(JointOrderPlan.Step step);

    int retreat(JointOrderPlan.Step step);

    int cancel(JointOrderPlan.Step step);

    boolean fullAssault(boolean ally);

    int stance(JointOrderPlan.Step step);
}
