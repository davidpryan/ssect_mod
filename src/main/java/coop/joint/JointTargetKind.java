package coop.joint;

/** What an order points at. */
public enum JointTargetKind {
    NONE,
    /** A roster key. */
    SHIP,
    /** An index into {@code CombatEngineAPI.getObjectives()}, as text. */
    OBJECTIVE,
    /** A map point (x, y in world units, map centre at 0,0). */
    POINT
}
