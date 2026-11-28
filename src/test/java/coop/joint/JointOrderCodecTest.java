package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointOrderCodecTest {

    @Test
    void orderRoundTripsWithAwkwardIds() {
        JointOrder order = JointOrder.atShip(42L, JointSeat.PARTNER, JointOrderType.ESCORT,
                List.of("p:a|b", "p:new\nline", "p:back\\slash"), "f:flag,ship", "HEAVY");
        JointOrder back = JointOrderCodec.decode(JointOrderCodec.encode(order));
        assertEquals(order, back);
    }

    @Test
    void pointsKeepOneDecimal() {
        JointOrder order = JointOrder.atPoint(7L, JointSeat.PARTNER, JointOrderType.RALLY, List.of("p:x"), -1234.56f,
                800f);
        JointOrder back = JointOrderCodec.decode(JointOrderCodec.encode(order));
        assertEquals(-1234.6f, back.x(), 0.01f);
        assertEquals(800f, back.y());
        assertTrue(JointOrderCodec.encode(order).contains("|800|"));
    }

    @Test
    void ackRoundTrips() {
        JointOrderCodec.Ack ack = new JointOrderCodec.Ack(9L, JointSeat.PARTNER, false,
                JointRejectReason.NO_COMMAND_POINTS, 0, 3);
        assertEquals(ack, JointOrderCodec.decodeAck(JointOrderCodec.encodeAck(ack)));
    }

    @Test
    void garbageDecodesToNull() {
        assertNull(JointOrderCodec.decode(null));
        assertNull(JointOrderCodec.decode("hello"));
        assertNull(JointOrderCodec.decode("JO1|x|PARTNER|ENGAGE|SHIP|e:1|0|0|"));
        assertNull(JointOrderCodec.decode("JO1|1|NOBODY|ENGAGE|SHIP|e:1|0|0|"));
        assertNull(JointOrderCodec.decode("JO1|1|PARTNER|IGNORE|SHIP|e:1|0|0|"));
        assertNull(JointOrderCodec.decodeAck("JA1|1"));
        assertFalse(JointOrderCodec.decodeAck("JA1|1|PARTNER|0|WHAT|0|0").accepted());
        assertEquals(JointRejectReason.MALFORMED, JointOrderCodec.decodeAck("JA1|1|PARTNER|0|WHAT|0|0").reason());
    }
}
