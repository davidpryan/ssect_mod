package coop.net;

import coop.session.CoopSessionState;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the fighting machine parks while the campaign pump is stopped for a battle, and how the first
 * campaign frames after it replay that park.
 *
 * <p>The first live session (2026-11-28) replayed an 80 s battle's park in a single 330 ms frame:
 * every TIME_SNAPSHOT and NPC_FLEET_SET the paused partner sent, applied one after another. Whole
 * state now coalesces while it is parked, and the replay is spread over frames without reordering
 * anything.
 */
class CoopMidCombatParkTest {

    @Test
    void parkedSnapshotsCoalesceToTheNewestInTheOldestPlace() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        service.inbound.add(time(10L, 1L));
        service.inbound.add(mark(11L));
        service.inbound.add(time(12L, 2L));
        service.inbound.add(mark(13L));
        service.inbound.add(time(14L, 3L));

        pump.drainJointOrdersMidCombat();

        List<CoopMessages.Message> parked = pump.deferredInboundForTest();
        assertEquals(List.of(14L, 11L, 13L), seqs(parked),
                "the newest snapshot takes the first one's place; campaign actions keep their order");
        assertEquals(2L, pump.parkedSupersededForTest());
    }

    @Test
    void reliableMessagesAreNeverCoalesced() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        service.inbound.add(CoopMessages.mark("session-a", 20L, 1000L, "m-1", 1f, "loc", 1L, "a"));
        service.inbound.add(CoopMessages.mark("session-a", 21L, 1000L, "m-2", 1f, "loc", 2L, "b"));

        pump.drainJointOrdersMidCombat();

        assertEquals(List.of(20L, 21L), seqs(pump.deferredInboundForTest()));
        assertEquals(0L, pump.parkedSupersededForTest());
    }

    @Test
    void differentSendersAreNotMerged() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        service.inbound.add(time(30L, 1L).withSenderId("guest-a"));
        service.inbound.add(time(31L, 2L).withSenderId("guest-b"));
        service.inbound.add(time(32L, 3L).withSenderId("guest-a"));

        pump.drainJointOrdersMidCombat();

        assertEquals(List.of(32L, 31L), seqs(pump.deferredInboundForTest()));
    }

    @Test
    void aDifferentConnectionGenerationIsNotMerged() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        service.inbound.add(time(40L, 1L));
        service.inboundGenerations.add(1L);
        service.inbound.add(time(41L, 2L));
        service.inboundGenerations.add(2L);
        service.inbound.add(time(42L, 3L));
        service.inboundGenerations.add(2L);

        pump.drainJointOrdersMidCombat();

        assertEquals(List.of(40L, 42L), seqs(pump.deferredInboundForTest()),
                "only copies off the same socket may replace each other");
    }

    @Test
    void aSnapshotParkedAfterItsCopyWasDispatchedQueuesAfresh() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        service.inbound.add(time(50L, 1L));
        pump.drainJointOrdersMidCombat();
        pump.advance(0f);
        assertTrue(pump.deferredInboundForTest().isEmpty());

        service.inbound.add(time(51L, 2L));
        pump.drainJointOrdersMidCombat();

        assertEquals(List.of(51L), seqs(pump.deferredInboundForTest()),
                "a copy that was already applied must not swallow the next one");
        assertEquals(0L, pump.parkedSupersededForTest());
    }

    @Test
    void theReplayIsSpreadOverFramesInOrder() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        pump.parkedReplayNanoClock = () -> 0L;
        int parked = CoopNetPump.PARKED_REPLAY_MAX_PER_FRAME * 2 + 44;
        for (int i = 1; i <= parked; i++) {
            service.inbound.add(mark(i));
        }
        pump.drainJointOrdersMidCombat();
        // Arrives after the battle, while the park is still replaying.
        CoopMessages.Message fresh = CoopMessages.mark("session-a", 20_000L, 1000L, "m-1", 1f, "loc", 1L, "x");
        service.inbound.add(fresh);

        pump.advance(0f);
        assertEquals(CoopNetPump.PARKED_REPLAY_MAX_PER_FRAME, pump.parkedReplayedForTest());
        assertTrue(service.inbound.isEmpty(), "the socket keeps draining during the replay");
        List<CoopMessages.Message> waiting = pump.deferredInboundForTest();
        assertEquals(parked - CoopNetPump.PARKED_REPLAY_MAX_PER_FRAME + 1, waiting.size());
        assertEquals(CoopNetPump.PARKED_REPLAY_MAX_PER_FRAME + 1L, waiting.get(0).seq());
        assertEquals(20_000L, waiting.get(waiting.size() - 1).seq(), "fresh traffic queues behind the park");

        pump.advance(0f);
        assertEquals(CoopNetPump.PARKED_REPLAY_MAX_PER_FRAME * 2, pump.parkedReplayedForTest());
        assertEquals(CoopNetPump.PARKED_REPLAY_MAX_PER_FRAME * 2 + 1L,
                pump.deferredInboundForTest().get(0).seq());

        pump.advance(0f);
        assertEquals(parked + 1L, pump.parkedReplayedForTest());
        assertTrue(pump.deferredInboundForTest().isEmpty());
    }

    @Test
    void aKeepaliveArrivingDuringTheReplayIsAnsweredAtOnce() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        pump.parkedReplayNanoClock = () -> 0L;
        int parked = CoopNetPump.PARKED_REPLAY_MAX_PER_FRAME + 10;
        for (int i = 1; i <= parked; i++) {
            service.inbound.add(mark(i));
        }
        pump.drainJointOrdersMidCombat();
        service.inbound.add(CoopMessages.ping("session-a", 10_000L, 1000L));

        pump.advance(0f);

        List<Long> answered = pongSeqs(service);
        assertEquals(List.of(10_000L), answered,
                "held behind the replay, the partner would time it as link latency");
    }

    @Test
    void theTimeBudgetEndsAReplayFrameAfterTheMinimum() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        AtomicLong nanos = new AtomicLong();
        // Every read of the clock is a millisecond later than the one before.
        pump.parkedReplayNanoClock = () -> nanos.getAndAdd(1_000_000L);
        for (int i = 1; i <= 100; i++) {
            service.inbound.add(mark(i));
        }
        pump.drainJointOrdersMidCombat();

        pump.advance(0f);

        // Start stamp at 0 ms; the clock is next read once the minimum is done (1 ms), then once per
        // entry: 2 ms, 3 ms, 4 ms. The 4 ms read meets the 4 ms budget and ends the frame.
        assertEquals(CoopNetPump.PARKED_REPLAY_MIN_PER_FRAME + 3, pump.parkedReplayedForTest());
    }

    @Test
    void aSmallParkStillDrainsInOneFrame() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        for (int i = 1; i <= 10; i++) {
            service.inbound.add(mark(i));
        }
        pump.drainJointOrdersMidCombat();

        pump.advance(0f);

        assertEquals(10, pump.parkedReplayedForTest());
        assertTrue(pump.deferredInboundForTest().isEmpty());
    }

    @Test
    void aBigLiveBurstIsSpreadOverFramesInOrderOnceItsBudgetIsSpent() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        AtomicLong nanos = new AtomicLong();
        // Every read of the clock is a millisecond later than the one before.
        pump.liveDrainNanoClock = () -> nanos.getAndAdd(1_000_000L);
        int burst = 200;
        for (int i = 1; i <= burst; i++) {
            service.inbound.add(mark(i));
        }

        pump.advance(0f);
        // Start stamp at 0 ms; after the minimum the clock is read once per entry (1 ms, 2 ms, ...),
        // and the 8 ms read ends the frame.
        int firstFrame = CoopNetPump.LIVE_DRAIN_MIN_PER_FRAME + 7;
        assertEquals(burst - firstFrame, service.inbound.size(), "the rest waits in the transport's queue");
        assertEquals(firstFrame + 1L, service.inbound.peek().seq(), "in order");

        pump.advance(0f);
        assertEquals(burst - 2 * firstFrame, service.inbound.size());

        pump.advance(0f);
        assertTrue(service.inbound.isEmpty());
        assertEquals(2L, pump.liveDrainSpreadFramesForTest());
    }

    @Test
    void anOrdinaryBusyFrameIsNeverSplit() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        AtomicLong nanos = new AtomicLong();
        pump.liveDrainNanoClock = () -> nanos.getAndAdd(1_000_000_000L);
        for (int i = 1; i <= CoopNetPump.LIVE_DRAIN_MIN_PER_FRAME; i++) {
            service.inbound.add(mark(i));
        }

        pump.advance(0f);

        assertTrue(service.inbound.isEmpty(), "the minimum always drains, however slow the handlers");
        assertEquals(0L, pump.liveDrainSpreadFramesForTest());
    }

    @Test
    void aFastBurstStillDrainsInOneFrame() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopNetPump pump = activeHostPump(service);
        pump.liveDrainNanoClock = () -> 0L;
        for (int i = 1; i <= 500; i++) {
            service.inbound.add(mark(i));
        }

        pump.advance(0f);

        assertTrue(service.inbound.isEmpty());
        assertEquals(0L, pump.liveDrainSpreadFramesForTest());
    }

    private static CoopNetPump activeHostPump(RecordingNetService service) {
        CoopSessionState session = TestSessions.activeHostSession();
        session.releaseLobby();
        return new CoopNetPump(service, session, () -> 1000L);
    }

    private static CoopMessages.Message time(long seq, long campaignDay) {
        return CoopMessages.timeSnapshot("session-a", seq, false, false, 1000L * campaignDay,
                campaignDay, 1000L, "");
    }

    private static CoopMessages.Message mark(long seq) {
        return CoopMessages.mark("session-a", seq, 1000L, "m-" + seq, 1f, "loc", seq, "x");
    }

    private static List<Long> seqs(List<CoopMessages.Message> messages) {
        List<Long> out = new ArrayList<>();
        for (CoopMessages.Message message : messages) {
            out.add(message.seq());
        }
        return out;
    }

    private static List<Long> pongSeqs(RecordingNetService service) {
        List<Long> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.PONG) {
                String json = message.payloadJson();
                out.add(Long.parseLong(json.substring(json.indexOf(':') + 1, json.indexOf('}'))));
            }
        }
        return out;
    }
}
