package coop.joint;

import org.junit.jupiter.api.Test;

import static coop.joint.JointFleetRequest.Outcome.APPLIED;
import static coop.joint.JointFleetRequest.Outcome.ASKING;
import static coop.joint.JointFleetRequest.Outcome.DEFERRED;
import static coop.joint.JointFleetRequest.Outcome.REFUSED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointFleetRequestTest {

    private static JointFleetRequest req(JointFleetRequest.Type type) {
        return new JointFleetRequest(4L, type, "corvus", 120.5f, -40f, "jump_point|alpha", "Corvus jump point");
    }

    @Test
    void roundTrips() {
        JointFleetRequest r = req(JointFleetRequest.Type.GO_TO_ENTITY);
        JointFleetRequest back = JointFleetRequest.decode(r.encode());
        assertEquals(r.type(), back.type());
        assertEquals("jump_point|alpha", back.entityId());
        assertEquals(120.5f, back.x(), 0.01f);
        JointFleetRequest.Reply reply = new JointFleetRequest.Reply(4L, REFUSED, "busy|now");
        assertEquals(reply, JointFleetRequest.decodeReply(JointFleetRequest.encodeReply(reply)));
        assertNull(JointFleetRequest.decode("JF1|x"));
        assertNull(JointFleetRequest.decodeReply("nope"));
    }

    @Test
    void stopAndHoldAlwaysApply() {
        JointFleetRequestGate.Situation busy = new JointFleetRequestGate.Situation(true, false);
        assertEquals(APPLIED, JointFleetRequestGate.decide(req(JointFleetRequest.Type.STOP_FOLLOWING),
                JointSteeringConsent.NEVER, busy).outcome());
        assertEquals(APPLIED, JointFleetRequestGate.decide(req(JointFleetRequest.Type.HOLD),
                JointSteeringConsent.NEVER, busy).outcome());
    }

    @Test
    void consentDecidesTheRest() {
        JointFleetRequestGate.Situation free = new JointFleetRequestGate.Situation(false, true);
        assertEquals(REFUSED, JointFleetRequestGate.decide(req(JointFleetRequest.Type.FOLLOW_ME),
                JointSteeringConsent.NEVER, free).outcome());
        assertEquals(ASKING, JointFleetRequestGate.decide(req(JointFleetRequest.Type.FOLLOW_ME),
                JointSteeringConsent.ASK, free).outcome());
        assertEquals(APPLIED, JointFleetRequestGate.decide(req(JointFleetRequest.Type.FOLLOW_ME),
                JointSteeringConsent.ALWAYS, free).outcome());
    }

    @Test
    void busyFleetsWaitAndForeignPointsAreRefused() {
        assertEquals(DEFERRED, JointFleetRequestGate.decide(req(JointFleetRequest.Type.RALLY_TO_ME),
                JointSteeringConsent.ALWAYS, new JointFleetRequestGate.Situation(true, true)).outcome());
        assertEquals(REFUSED, JointFleetRequestGate.decide(req(JointFleetRequest.Type.MOVE_TO),
                JointSteeringConsent.ALWAYS, new JointFleetRequestGate.Situation(false, false)).outcome());
        assertEquals(APPLIED, JointFleetRequestGate.decide(req(JointFleetRequest.Type.GO_TO_ENTITY),
                JointSteeringConsent.ALWAYS, new JointFleetRequestGate.Situation(false, false)).outcome());
    }

    @Test
    void describesInPlainWords() {
        assertTrue(req(JointFleetRequest.Type.GO_TO_ENTITY).describe("Ayo").startsWith("Ayo asks you to head for Corvus"));
        assertTrue(req(JointFleetRequest.Type.FOLLOW_ME).describe("").startsWith("Your partner asks"));
    }
}
