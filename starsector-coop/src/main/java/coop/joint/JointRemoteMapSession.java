package coop.joint;

/**
 * The partner's side of the remote tactical map, minus drawing: pulls the latest snapshot and acks
 * from {@link JointHooks}, feeds the {@link JointTacticalMapModel}, and sends composed orders. Pure,
 * so the full partner-side loop is unit-tested; {@code JointTacticalMapPanel} calls {@link #tick}.
 */
public final class JointRemoteMapSession {

    private final JointTacticalMapModel model;
    private float clock;

    public JointRemoteMapSession(JointCommandMode mode) {
        this.model = new JointTacticalMapModel(JointSeat.PARTNER, mode);
    }

    public JointTacticalMapModel model() {
        return model;
    }

    public float clock() {
        return clock;
    }

    /** One frame on the partner's machine. {@code amount} is real seconds (the campaign is paused). */
    public void tick(float amount) {
        clock += Math.max(0f, amount);
        String body = JointHooks.takeTactical();
        if (body != null) {
            model.offerSnapshot(JointTacticalSnapshot.decode(body), clock);
        }
        for (String ack : JointHooks.drainOrderAcks()) {
            model.onAck(JointOrderCodec.decodeAck(ack), clock);
        }
        for (JointOrder order : model.drainOutbox()) {
            JointHooks.send(JointWire.JOINT_ORDER, JointOrderCodec.encode(order));
        }
        model.tick(clock);
    }
}
