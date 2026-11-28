package coop.joint;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The whole partner-to-fighter loop through the wire text, with the engine replaced by the fake port. */
class JointRemoteMapSessionTest {

    @AfterEach
    void reset() {
        JointHooks.reset();
    }

    @Test
    void partnerOrderTravelsAppliesAndIsAcknowledged() {
        List<JointHooks.Outbound> partnerWire = new ArrayList<>();
        JointHooks.setOutboundSink(partnerWire::add);

        // Fighting machine encodes a frame; it arrives on the partner's machine.
        JointRoster roster = JointTestShips.standard();
        JointTacticalSnapshot frame = new JointTacticalSnapshot("b", 1, 0, 10000f, 8000f, -1, -1, roster.entries(),
                List.of());
        JointHooks.offerTactical(frame.encode(0));

        JointRemoteMapSession session = new JointRemoteMapSession(JointCommandMode.OWN_SHIPS);
        session.model().setViewport(1000f, 800f);
        session.tick(0.1f);
        session.model().selectAll();
        assertEquals(3, session.model().selected().size());
        float[] enemy = session.model().worldToScreen(0f, 3000f);
        session.model().rightClick(enemy[0], enemy[1], session.clock());
        session.tick(0.1f);
        assertEquals(1, partnerWire.size());
        assertEquals(JointWire.JOINT_ORDER, partnerWire.get(0).type());

        // Fighting machine decodes, authorizes, plans and applies.
        JointOrder order = JointOrderCodec.decode(partnerWire.get(0).body());
        JointCommandSettings settings = JointTestShips.settings(JointCommandMode.OWN_SHIPS, JointCpMode.FREE);
        JointOrderAuthority authority = new JointOrderAuthority(settings, new JointCommandPoints(settings));
        JointVerdict verdict = authority.authorize(order, roster, JointTestShips.field(), 0f);
        assertTrue(verdict.accepted());
        JointOrderExecutorTest.FakePort port = new JointOrderExecutorTest.FakePort();
        JointOrderExecutor.Result result = JointOrderExecutor.run(
                JointOrderPlan.plan(verdict, roster, settings.cpMode()), port);
        assertEquals(3, result.applied());
        assertEquals(List.of("ASSIGN@ally[p:x, p:y, p:z]"), port.calls);

        // Ack goes back; the partner's status line shows it.
        JointHooks.offerOrderAck(JointOrderCodec.encodeAck(new JointOrderCodec.Ack(order.seq(), order.issuer(), true,
                JointRejectReason.NONE, result.applied(), -1)));
        session.tick(0.1f);
        assertTrue(session.model().pending().isEmpty());
        assertEquals("Engage: 3 ship(s)", session.model().lastFeedback().text());
    }
}
