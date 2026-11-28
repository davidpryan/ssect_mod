package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.joint.JointShipOwner.ENEMY;
import static coop.joint.JointShipOwner.FIGHTER_FLEET;
import static coop.joint.JointShipOwner.PARTNER_FLEET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointTacticalMapModelTest {

    private static JointTacticalSnapshot snap(String battle, long seq) {
        return new JointTacticalSnapshot(battle, seq, 0L, 10000f, 10000f, -1, -1, List.of(
                JointTestShips.ship("p:x", PARTNER_FLEET, -1000f, 0f),
                JointTestShips.ship("p:y", PARTNER_FLEET, -1000f, 1000f),
                JointTestShips.piloted("p:me", PARTNER_FLEET, 0f, -2000f),
                JointTestShips.ship("f:a", FIGHTER_FLEET, 1000f, 0f),
                JointTestShips.ship("e:1", ENEMY, 0f, 3000f)),
                List.of(new JointTacticalSnapshot.Objective(0, 3000f, -3000f, 100, "comm_relay"),
                        new JointTacticalSnapshot.Objective(1, -3000f, -3000f, 0, "sensor_array")));
    }

    private static JointTacticalMapModel model() {
        JointTacticalMapModel m = new JointTacticalMapModel(JointSeat.PARTNER, JointCommandMode.OWN_SHIPS,
                JointOrderSeq.counterFrom(1));
        m.setViewport(1000f, 1000f);
        m.offerSnapshot(snap("b", 1));
        return m;
    }

    private static float[] at(JointTacticalMapModel m, float wx, float wy) {
        return m.worldToScreen(wx, wy);
    }

    @Test
    void cameraFitsAndTransformsRoundTrip() {
        JointTacticalMapModel m = model();
        assertEquals(0.095f, m.zoom(), 1e-4);
        float[] s = at(m, 1234f, -567f);
        float[] w = m.screenToWorld(s[0], s[1]);
        assertEquals(1234f, w[0], 0.01f);
        assertEquals(-567f, w[1], 0.01f);
        float[] before = m.screenToWorld(700f, 300f);
        m.zoomAt(700f, 300f, 2f);
        float[] after = m.screenToWorld(700f, 300f);
        assertEquals(before[0], after[0], 0.01f);
        assertEquals(before[1], after[1], 0.01f);
        m.pan(100f, 0f);
        assertEquals(before[0] - 100f / m.zoom(), m.screenToWorld(700f, 300f)[0], 0.01f);
    }

    @Test
    void selectsOnlyShipsThisSeatCommands() {
        JointTacticalMapModel m = model();
        float[] host = at(m, 1000f, 0f);
        m.leftClick(host[0], host[1], false, 0f);
        assertTrue(m.selected().isEmpty());
        float[] mine = at(m, 0f, -2000f);
        m.leftClick(mine[0], mine[1], false, 0f);
        assertTrue(m.selected().isEmpty(), "a ship the partner flies is not selectable");
        float[] x = at(m, -1000f, 0f);
        m.leftClick(x[0], x[1], false, 0f);
        float[] y = at(m, -1000f, 1000f);
        m.leftClick(y[0], y[1], true, 0f);
        assertEquals(List.of("p:x", "p:y"), List.copyOf(m.selected()));
        m.selectBox(0f, 0f, 1000f, 1000f, false);
        assertEquals(2, m.selected().size());
        m.selectAll();
        assertEquals(2, m.selected().size());
    }

    @Test
    void rightClickGivesTheObviousOrder() {
        JointTacticalMapModel m = model();
        m.selectAll();
        float[] enemy = at(m, 0f, 3000f);
        assertTrue(m.rightClick(enemy[0], enemy[1], 0f));
        float[] obj = at(m, 3000f, -3000f);
        m.rightClick(obj[0], obj[1], 0f);
        float[] ours = at(m, -3000f, -3000f);
        m.rightClick(ours[0], ours[1], 0f);
        float[] friend = at(m, 1000f, 0f);
        m.rightClick(friend[0], friend[1], 0f);
        float[] empty = at(m, 2000f, 2000f);
        m.rightClick(empty[0], empty[1], 0f);
        List<JointOrder> sent = m.drainOutbox();
        assertEquals(5, sent.size());
        assertEquals(JointOrderType.ENGAGE, sent.get(0).type());
        assertEquals("e:1", sent.get(0).targetRef());
        assertEquals(JointOrderType.CAPTURE, sent.get(1).type());
        assertEquals(0, sent.get(1).objectiveIndex());
        assertEquals(JointOrderType.DEFEND, sent.get(2).type());
        assertEquals(JointOrderType.ESCORT, sent.get(3).type());
        assertEquals("MEDIUM", sent.get(3).arg());
        assertEquals(JointOrderType.RALLY, sent.get(4).type());
        assertEquals(2000f, sent.get(4).x(), 15f);
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), sent.stream().map(JointOrder::seq).toList());
        assertTrue(m.drainOutbox().isEmpty());
    }

    @Test
    void armedOrdersWaitForTheRightTarget() {
        JointTacticalMapModel m = model();
        assertFalse(m.arm(JointOrderType.CAPTURE, "", 0f), "needs a selection");
        m.selectAll();
        assertTrue(m.arm(JointOrderType.CAPTURE, "", 0f));
        assertEquals(JointTacticalMapModel.State.AWAITING_TARGET, m.state());
        float[] empty = at(m, 2000f, 2000f);
        m.leftClick(empty[0], empty[1], false, 0f);
        assertEquals(JointTacticalMapModel.State.AWAITING_TARGET, m.state());
        assertFalse(m.lastFeedback().accepted());
        float[] obj = at(m, 3000f, -3000f);
        m.leftClick(obj[0], obj[1], false, 0f);
        assertEquals(JointTacticalMapModel.State.IDLE, m.state());
        assertEquals(JointOrderType.CAPTURE, m.drainOutbox().get(0).type());
        assertTrue(m.arm(JointOrderType.RETREAT, "", 0f));
        assertEquals(JointOrderType.RETREAT, m.drainOutbox().get(0).type());
        assertTrue(m.arm(JointOrderType.FULL_RETREAT, "", 0f));
        m.arm(JointOrderType.ENGAGE, "", 0f);
        m.rightClick(0f, 0f, 0f);
        assertEquals(JointTacticalMapModel.State.IDLE, m.state());
    }

    @Test
    void acksAndTimeoutsReachTheStatusLine() {
        JointTacticalMapModel m = model();
        m.selectAll();
        m.arm(JointOrderType.RETREAT, "", 1f);
        m.arm(JointOrderType.CANCEL, "", 1f);
        assertEquals(2, m.pending().size());
        m.onAck(new JointOrderCodec.Ack(1L, JointSeat.PARTNER, true, JointRejectReason.NONE, 2, -1), 1.2f);
        assertTrue(m.lastFeedback().accepted());
        assertEquals("Retreat: 2 ship(s)", m.lastFeedback().text());
        m.onAck(new JointOrderCodec.Ack(9L, JointSeat.FIGHTER, false, JointRejectReason.NOT_YOURS, 0, -1), 1.3f);
        assertEquals(1, m.pending().size());
        m.tick(5f);
        assertTrue(m.pending().isEmpty());
        assertFalse(m.lastFeedback().accepted());
    }

    @Test
    void aNewBattleResetsAndStaleFramesAreIgnored() {
        JointTacticalMapModel m = model();
        m.selectAll();
        assertFalse(m.offerSnapshot(snap("b", 1)));
        assertTrue(m.offerSnapshot(snap("b", 2)));
        assertEquals(2, m.selected().size());
        assertTrue(m.offerSnapshot(snap("other", 1)));
        assertTrue(m.selected().isEmpty());
        assertNull(m.armed());
    }
}
