package coop.joint;

import java.util.Locale;

/**
 * The joint order vocabulary and how each maps onto vanilla's task manager.
 *
 * <p>{@code IGNORE} is left out on purpose: vanilla guards it out for the ally task manager.
 */
public enum JointOrderType {
    /** Attack an enemy ship. {@code CombatAssignmentType.ENGAGE}. */
    ENGAGE(Shape.ASSIGN, JointTargetKind.SHIP, "ENGAGE", 1),
    /** Carrier or bomber strike on an enemy ship. {@code STRIKE}. */
    STRIKE(Shape.ASSIGN, JointTargetKind.SHIP, "STRIKE", 1),
    /** Mark an enemy ship to keep clear of. Fleet-wide, no subjects. {@code AVOID}. */
    AVOID(Shape.MARK, JointTargetKind.SHIP, "AVOID", 1),
    /** Escort a friendly ship; {@code arg} is LIGHT, MEDIUM or HEAVY. {@code *_ESCORT}. */
    ESCORT(Shape.ASSIGN, JointTargetKind.SHIP, "MEDIUM_ESCORT", 1),
    /** Hold an objective or a point. {@code DEFEND}. */
    DEFEND(Shape.ASSIGN, null, "DEFEND", 1),
    /** Take an objective. {@code CAPTURE}. */
    CAPTURE(Shape.ASSIGN, JointTargetKind.OBJECTIVE, "CAPTURE", 1),
    /** Hold an objective you own. {@code CONTROL}. */
    CONTROL(Shape.ASSIGN, JointTargetKind.OBJECTIVE, "CONTROL", 1),
    /** Gather at a point. {@code RALLY_TASK_FORCE} on a waypoint. */
    RALLY(Shape.ASSIGN, JointTargetKind.POINT, "RALLY_TASK_FORCE", 1),
    /** Leave the field. {@code orderRetreat}. */
    RETREAT(Shape.RETREAT, JointTargetKind.NONE, null, 1),
    /** Drop every order, back to the AI's own judgement. {@code orderSearchAndDestroy(member)}. Free. */
    CANCEL(Shape.CANCEL, JointTargetKind.NONE, null, 0),
    /** Everyone you command: cancel orders and attack. Free. */
    FULL_ASSAULT(Shape.FLEET_ASSAULT, JointTargetKind.NONE, null, 0),
    /** Everyone you command retreats, ship by ship (never the ally manager's full retreat). Free. */
    FULL_RETREAT(Shape.FLEET_RETREAT, JointTargetKind.NONE, null, 0),
    /** Combat stance; {@code arg} is a personality id, or blank to restore officers' own. Free. */
    STANCE(Shape.STANCE, JointTargetKind.NONE, null, 0);

    /** How the order is carried out. */
    public enum Shape {
        ASSIGN, MARK, RETREAT, CANCEL, FLEET_ASSAULT, FLEET_RETREAT, STANCE
    }

    private final Shape shape;
    private final JointTargetKind target;
    private final String assignmentType;
    private final int defaultCost;

    JointOrderType(Shape shape, JointTargetKind target, String assignmentType, int defaultCost) {
        this.shape = shape;
        this.target = target;
        this.assignmentType = assignmentType;
        this.defaultCost = defaultCost;
    }

    public Shape shape() {
        return shape;
    }

    /** Required target kind; {@code null} means OBJECTIVE or POINT (DEFEND). */
    public JointTargetKind requiredTarget() {
        return target;
    }

    public boolean acceptsTarget(JointTargetKind kind) {
        if (target == null) {
            return kind == JointTargetKind.OBJECTIVE || kind == JointTargetKind.POINT;
        }
        return target == kind;
    }

    /** Orders that act on every ship the issuer commands rather than a selection. */
    public boolean fleetWide() {
        return shape == Shape.MARK || shape == Shape.FLEET_ASSAULT || shape == Shape.FLEET_RETREAT;
    }

    /** Command points this order costs under {@link JointCpMode#MOD_LEDGER}. */
    public int defaultCost() {
        return defaultCost;
    }

    /** {@code CombatAssignmentType} constant name for ASSIGN and MARK shapes. */
    public String assignmentType(String arg) {
        if (this == ESCORT) {
            String size = arg == null ? "" : arg.trim().toUpperCase(Locale.ROOT);
            return switch (size) {
                case "LIGHT" -> "LIGHT_ESCORT";
                case "HEAVY" -> "HEAVY_ESCORT";
                default -> "MEDIUM_ESCORT";
            };
        }
        return assignmentType;
    }

    public static JointOrderType parse(String text) {
        if (text == null) {
            return null;
        }
        try {
            return valueOf(text.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
