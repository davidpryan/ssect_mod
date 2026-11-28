package coop.joint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One joint order. {@code seq} is per issuing seat and strictly increasing within a battle; the
 * fighting machine drops anything at or below the last seq it saw from that seat, so a resent or
 * reordered order is applied once.
 *
 * @param subjects roster keys of the ships to order; ignored by fleet-wide types
 * @param targetRef roster key (SHIP) or objective index (OBJECTIVE); empty otherwise
 * @param arg       escort size for ESCORT, personality id for STANCE; empty otherwise
 */
public record JointOrder(long seq, JointSeat issuer, JointOrderType type, List<String> subjects,
                         JointTargetKind targetKind, String targetRef, float x, float y, String arg) {

    public JointOrder {
        subjects = subjects == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(subjects));
        targetKind = targetKind == null ? JointTargetKind.NONE : targetKind;
        targetRef = targetRef == null ? "" : targetRef;
        arg = arg == null ? "" : arg;
        x = Float.isFinite(x) ? x : 0f;
        y = Float.isFinite(y) ? y : 0f;
    }

    public static JointOrder atShip(long seq, JointSeat issuer, JointOrderType type, List<String> subjects,
                                    String targetKey, String arg) {
        return new JointOrder(seq, issuer, type, subjects, JointTargetKind.SHIP, targetKey, 0f, 0f, arg);
    }

    public static JointOrder atObjective(long seq, JointSeat issuer, JointOrderType type,
                                         List<String> subjects, int objectiveIndex) {
        return new JointOrder(seq, issuer, type, subjects, JointTargetKind.OBJECTIVE,
                Integer.toString(objectiveIndex), 0f, 0f, "");
    }

    public static JointOrder atPoint(long seq, JointSeat issuer, JointOrderType type, List<String> subjects,
                                     float x, float y) {
        return new JointOrder(seq, issuer, type, subjects, JointTargetKind.POINT, "", x, y, "");
    }

    public static JointOrder untargeted(long seq, JointSeat issuer, JointOrderType type,
                                        List<String> subjects, String arg) {
        return new JointOrder(seq, issuer, type, subjects, JointTargetKind.NONE, "", 0f, 0f, arg);
    }

    /** Objective index for OBJECTIVE targets, or -1. */
    public int objectiveIndex() {
        if (targetKind != JointTargetKind.OBJECTIVE) {
            return -1;
        }
        try {
            return Integer.parseInt(targetRef.trim());
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    /** Same order with different subjects (the authority narrows a selection). */
    public JointOrder withSubjects(List<String> narrowed) {
        return new JointOrder(seq, issuer, type, narrowed, targetKind, targetRef, x, y, arg);
    }
}
