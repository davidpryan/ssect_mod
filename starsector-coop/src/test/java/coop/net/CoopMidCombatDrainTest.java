package coop.net;

import coop.session.CoopSessionState;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mid-combat inbound drain (the campaign pump is stopped in combat). Every message it reads
 * proves the peer is alive, the same as the campaign drain, so the link clock must see it.
 */
class CoopMidCombatDrainTest {

    @Test
    void anOrderReadMidCombatCountsAsInboundTcp() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), now::get);
        long before = pump.tcpSilenceMillisForTest(60_000L);

        now.set(60_000L);
        service.inbound.add(CoopMessages.bodyMessage(CoopMessages.Type.JOINT_ORDER,
                "session-a", 1L, 60_000L, "not-an-order"));
        pump.drainJointOrdersMidCombat();

        assertTrue(service.inbound.isEmpty(), "the drain read the order");
        assertTrue(before > 0L, "nothing had arrived before the order");
        assertEquals(0L, pump.tcpSilenceMillisForTest(60_000L),
                "an order consumed mid-combat is TCP traffic from a live peer");
    }

    @Test
    void aParkedMessageCountsWhenItIsRead() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), now::get);

        now.set(45_000L);
        service.inbound.add(CoopMessages.bodyMessage(CoopMessages.Type.JOINT_TACTICAL,
                "session-a", 2L, 45_000L, "tactical"));
        pump.drainJointOrdersMidCombat();

        assertEquals(0L, pump.tcpSilenceMillisForTest(45_000L),
                "parked for the campaign drain, but it still arrived now");
    }

    private static CoopSessionState activeHost() {
        CoopSessionState session = TestSessions.activeHostSession();
        session.releaseLobby();
        return session;
    }
}
