package coop.net;

import coop.session.CoopSessionState;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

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

    @Test
    void theJointBattleReadsThePartnersSilenceFromTheSameLinkClock() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), now::get);

        now.set(30_000L);
        service.inbound.add(CoopMessages.bodyMessage(CoopMessages.Type.JOINT_ORDER,
                "session-a", 1L, 30_000L, "pilot line"));
        pump.drainJointOrdersMidCombat();
        assertEquals(0L, pump.partnerSilenceMillisForJoint());

        now.set(37_000L);
        assertEquals(7_000L, pump.partnerSilenceMillisForJoint(),
                "seven seconds with nothing read: the joint battle sees the drop");
    }

    @Test
    void withNoSessionThePartnersSilenceIsUnknownNotADrop() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(90_000L);
        CoopNetPump pump = new CoopNetPump(service, new CoopSessionState(), now::get);
        assertEquals(-1L, pump.partnerSilenceMillisForJoint());
    }

    private static CoopSessionState activeHost() {
        CoopSessionState session = TestSessions.activeHostSession();
        session.releaseLobby();
        return session;
    }

    @Test
    void eitherRoleResumesDuringAThreeMinuteBattleWithoutApplyingCampaignActions() {
        for (CoopConnectionRole role : new CoopConnectionRole[]{CoopConnectionRole.HOST,
                CoopConnectionRole.GUEST}) {
            RecordingNetService service = new RecordingNetService(role);
            AtomicLong now = new AtomicLong(1_000L);
            CoopSessionState session = role == CoopConnectionRole.HOST
                    ? TestSessions.activeHostSession() : TestSessions.activeGuestSession();
            session.releaseLobby();
            CoopNetPump pump = new CoopNetPump(service, session, now::get);
            coop.testing.FakeCreditEngine wallet = new coop.testing.FakeCreditEngine(1000L);
            coop.campaign.CoopCreditTransferTestSupport.installEngine(
                    pump.campaignReplicatorForBridge(), wallet);
            pump.drainJointOrdersMidCombat();

            service.connected = false;
            now.addAndGet(1000L);
            pump.drainJointOrdersMidCombat();
            assertTrue(pump.reconnectCoordinatorForTest().active(), role.toString());
            now.addAndGet(20_000L);
            service.connected = true;
            service.connectionGeneration++;
            service.inbound.add(CoopMessages.creditsGrant("session-a", 80L, now.get(),
                    "combat-gift", 500, "gift").withSenderId("partner"));
            service.inbound.add(role == CoopConnectionRole.HOST
                    ? CoopMessages.sessionResumeRequest("session-a", 81L, now.get(), "guest-player")
                    : CoopMessages.sessionResumeAccept("session-a", 81L, now.get()));
            pump.drainJointOrdersMidCombat();

            assertFalse(pump.reconnectCoordinatorForTest().active(), role.toString());
            assertEquals("session-a", session.sessionId());
            if (role == CoopConnectionRole.HOST) {
                assertTrue(service.flushed.stream().anyMatch(m ->
                        m.type() == CoopMessages.Type.SESSION_RESUME_ACCEPT));
            } else {
                assertTrue(service.flushed.stream().anyMatch(m ->
                        m.type() == CoopMessages.Type.SESSION_RESUME_REQUEST));
            }
            for (int second = 0; second < 180; second++) {
                now.addAndGet(1000L);
                service.inbound.add(CoopMessages.ping("session-a", 100L + second, now.get()));
                pump.drainJointOrdersMidCombat();
                assertEquals(1000L, wallet.credits, "campaign traffic waits for the campaign");
            }
            assertEquals("session-a", session.sessionId());
            pump.advance(0f);
            assertEquals(1500L, wallet.credits, "the held gift is applied once after combat");
            pump.advance(0f);
            assertEquals(1500L, wallet.credits);
        }
    }

    @Test
    void aReplacementSocketOpensTheWindowBeforeItsResumeRequestIsAnswered() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), () -> 1000L);
        pump.drainJointOrdersMidCombat();
        service.connectionGeneration++;
        service.inbound.add(CoopMessages.sessionResumeRequest("session-a", 9, 1000, "guest-player"));
        pump.drainJointOrdersMidCombat();
        assertTrue(service.flushed.stream().anyMatch(m ->
                m.type() == CoopMessages.Type.SESSION_RESUME_ACCEPT));
        assertFalse(service.sent.stream().anyMatch(m ->
                m.type() == CoopMessages.Type.SESSION_RESUME_REJECT));
    }

    @Test
    void aForeignConnectionsBufferedGiftIsNotReleasedByThePartnersResume() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), () -> 1000L);
        pump.drainJointOrdersMidCombat();
        service.connected = false;
        pump.drainJointOrdersMidCombat();
        service.connected = true;
        service.connectionGeneration = 1;
        service.inbound.add(CoopMessages.creditsGrant("session-a", 8, 1000, "foreign", 500, "gift"));
        pump.drainJointOrdersMidCombat();
        assertEquals(1, pump.graceBufferedPendingForTest());
        service.connectionGeneration = 2;
        service.inbound.add(CoopMessages.sessionResumeRequest("session-a", 9, 1000, "guest-player"));
        pump.drainJointOrdersMidCombat();
        assertFalse(pump.reconnectCoordinatorForTest().active());
        assertEquals(1, pump.graceBufferedDiscardedForTest());
        assertTrue(pump.deferredInboundForTest().isEmpty());
    }

    @Test
    void simulatorKeepsPingsCurrentAndSendsThrottledNoticesWithoutACampaignBattle() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1000L);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), now::get);
        for (int second = 0; second <= 60; second++) {
            service.inbound.add(CoopMessages.ping("session-a", 100L + second, now.get()));
            pump.pumpSimulatorNetwork();
            now.addAndGet(1000L);
        }
        assertEquals(13, service.sent.stream().filter(m ->
                m.type() == CoopMessages.Type.STALL_NOTICE).count());
        assertEquals(61, service.flushed.stream().filter(m ->
                m.type() == CoopMessages.Type.PONG).count());
        assertTrue(service.sent.stream().filter(m -> m.type() == CoopMessages.Type.STALL_NOTICE)
                .allMatch(m -> CoopStallNotice.REASON_SIMULATOR.equals(CoopMessages.parseStallReason(m))));
        assertFalse(service.sent.stream().anyMatch(m -> m.type() == CoopMessages.Type.BATTLE_BEGIN
                || m.type() == CoopMessages.Type.BATTLE_RESULT));
        assertTrue(pump.deferredInboundForTest().isEmpty(), "heartbeats never fill the campaign park");
    }

    @Test
    void reconnectContextNamesOnlyTheLastKnownActivity() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1000L);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), now::get);
        assertTrue(pump.reconnectContextText().contains("cause is not known"));
        service.inbound.add(CoopMessages.stallNotice("session-a", 1, now.get(),
                CoopStallNotice.REASON_LOCAL_SAVE, 15000));
        pump.drainJointOrdersMidCombat();
        assertTrue(pump.reconnectContextText().contains("saving or loading"));
        now.addAndGet(CoopLinkQuality.DEATH_SAVE_EXEMPT_MILLIS);
        assertTrue(pump.reconnectContextText().contains("cause is not known"));
    }

    @Test
    void aGrantReleasedByResumeKeepsItsPlaceAheadOfLaterCampaignMessages() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), () -> 1000L);
        pump.drainJointOrdersMidCombat();
        service.connected = false;
        pump.drainJointOrdersMidCombat();
        service.connected = true;
        service.connectionGeneration++;
        service.inbound.add(CoopMessages.creditsGrant("session-a", 8, 1000, "early", 500, "gift"));
        service.inbound.add(CoopMessages.sessionResumeRequest("session-a", 9, 1000, "guest-player"));
        service.inbound.add(CoopMessages.creditsGrant("session-a", 10, 1000, "late", 500, "gift"));
        pump.drainJointOrdersMidCombat();
        pump.drainJointOrdersMidCombat();
        assertEquals(java.util.List.of(8L, 10L), pump.deferredInboundForTest().stream()
                .map(CoopMessages.Message::seq).toList());
    }

    @Test
    void twoCombatPumpsExchangeTheActualResumeMessagesAfterATwentySecondOutage() {
        AtomicLong now = new AtomicLong(1000L);
        PairedService host = new PairedService(CoopConnectionRole.HOST);
        PairedService guest = new PairedService(CoopConnectionRole.GUEST);
        host.peer = guest;
        guest.peer = host;
        CoopSessionState hostSession = activeHost();
        CoopSessionState guestSession = TestSessions.activeGuestSession();
        guestSession.releaseLobby();
        CoopNetPump hostPump = new CoopNetPump(host, hostSession, now::get);
        CoopNetPump guestPump = new CoopNetPump(guest, guestSession, now::get);
        hostPump.drainJointOrdersMidCombat();
        guestPump.drainJointOrdersMidCombat();
        host.connected = false;
        guest.connected = false;
        hostPump.drainJointOrdersMidCombat();
        guestPump.drainJointOrdersMidCombat();
        now.addAndGet(20_000L);
        host.connected = true;
        guest.connected = true;
        host.connectionGeneration++;
        guest.connectionGeneration++;
        for (int second = 0; second < 180; second++) {
            hostPump.drainJointOrdersMidCombat();
            guestPump.drainJointOrdersMidCombat();
            now.addAndGet(1000L);
        }
        assertEquals("session-a", hostSession.sessionId());
        assertEquals("session-a", guestSession.sessionId());
        assertFalse(hostPump.reconnectCoordinatorForTest().active());
        assertFalse(guestPump.reconnectCoordinatorForTest().active());
        assertEquals(1, host.flushed.stream().filter(m ->
                m.type() == CoopMessages.Type.SESSION_RESUME_ACCEPT).count());
        assertEquals(1, guest.flushed.stream().filter(m ->
                m.type() == CoopMessages.Type.SESSION_RESUME_REQUEST).count());
    }

    private static final class PairedService extends RecordingNetService {
        PairedService peer;
        int delivered;

        PairedService(CoopConnectionRole role) { super(role); }

        @Override
        public void flushOutbound() {
            super.flushOutbound();
            while (delivered < flushed.size()) {
                CoopMessages.Message message = flushed.get(delivered++);
                if (connected && peer != null && peer.connected) {
                    peer.inbound.add(message.withSenderId(role() == CoopConnectionRole.HOST
                            ? "host-player" : "guest-player"));
                }
            }
        }
    }
}
