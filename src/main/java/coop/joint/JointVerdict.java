package coop.joint;

import java.util.List;

/**
 * The authority's answer to an order. When accepted, {@code order} is the order to carry out, with
 * its subjects narrowed to the ships that can actually take it (piloted ships, the escort target
 * itself and so on removed), and {@code cost} points were already taken from the ledger.
 */
public record JointVerdict(boolean accepted, JointRejectReason reason, JointOrder order, int cost) {

    public static JointVerdict accept(JointOrder order, int cost) {
        return new JointVerdict(true, JointRejectReason.NONE, order, cost);
    }

    public static JointVerdict reject(JointOrder order, JointRejectReason reason) {
        return new JointVerdict(false, reason, order, 0);
    }

    public List<String> subjects() {
        return order == null ? List.of() : order.subjects();
    }
}
