package coop.campaign;

import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.FakeCreditEngine;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 32 addition B, end to end through the replicator: the real session id, the real sequence
 * counter and the real ledger-id minting on the way out, and the real message switch on the way in.
 * Only the wallet and the feed are faked.
 */
class CoopCampaignReplicatorCreditsTest {

    @AfterEach
    void clearHandle() {
        CoopCreditTransfer.uninstall();
    }

    @Test
    void aGuestSendsAGrantWithASessionUniqueLedgerId() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeGuestSession(), () -> 4242L);
        FakeCreditEngine engine = new FakeCreditEngine(60_000L);
        CoopCreditTransfer transfer = replicator.replaceCreditTransferEngineForTest(engine);

        assertEquals(CoopCreditTransfer.Result.SENT, transfer.send(50_000));

        assertEquals(10_000L, engine.credits);
        CoopMessages.Message message = service.lastOfType(CoopMessages.Type.CREDITS_GRANT);
        assertEquals("session-a", message.sessionId());
        assertEquals(4242L, message.sentAtMillis());
        CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(message);
        assertEquals(50_000, grant.amount());
        assertEquals("gift", grant.reason());
        // Credit red-team P1-3: the session id has to be in the prefix. nextSeq restarts at 1 with a
        // new CoopNetService (loading a save builds one), so a bare <playerId>-<seq> can reuse an id
        // the peer's still-live applied-ledger has already paid, and the peer would discard the new
        // grant as a duplicate while this side showed a "Sent" line.
        assertTrue(grant.ledgerId().startsWith("session-a-guest-player-"), grant.ledgerId());
    }

    @Test
    void aHostAppliesAnInboundGrantOnceHoweverOftenItArrives() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeHostSession(), () -> 1L);
        FakeCreditEngine engine = new FakeCreditEngine(1_000L);
        replicator.replaceCreditTransferEngineForTest(engine);

        CoopMessages.Message grant = CoopMessages.creditsGrant("session-a", 9L, 100L,
                "guest-player-9", 25_000, "gift");

        assertTrue(replicator.handle(grant), "CREDITS_GRANT is a campaign-replication message type");
        replicator.handle(grant);

        assertEquals(26_000L, engine.credits, "the ledger makes the redelivery free");
        assertEquals(1, engine.feed.size());
    }

    @Test
    void aMalformedGrantIsDroppedRatherThanCrediting() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeHostSession(), () -> 1L);
        FakeCreditEngine engine = new FakeCreditEngine(1_000L);
        replicator.replaceCreditTransferEngineForTest(engine);

        assertTrue(replicator.handle(new CoopMessages.Message(CoopMessages.Type.CREDITS_GRANT,
                "session-a", 9L, 100L, "{\"ledgerId\":\"x\",\"reason\":\"gift\"}")));

        assertEquals(1_000L, engine.credits);
    }

    @Test
    void teardownDropsTheGrantLedgerWithTheSession() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeHostSession(), () -> 1L);
        FakeCreditEngine engine = new FakeCreditEngine(0L);
        CoopCreditTransfer transfer = replicator.replaceCreditTransferEngineForTest(engine);

        replicator.handle(CoopMessages.creditsGrant("session-a", 9L, 100L, "g-1", 500, "gift"));
        assertTrue(transfer.hasApplied("g-1"));

        replicator.dispose(null);

        org.junit.jupiter.api.Assertions.assertFalse(transfer.hasApplied("g-1"));
    }

    /**
     * Credit red-team P1-1/P1-2: the replicator is where the transport's discard reports are wired to
     * the refund, and {@code replaceCreditTransferEngineForTest} swaps the transfer instance, so the
     * registration has to follow the swap rather than pin the instance that existed at construction.
     */
    @Test
    void aDiscardedGrantIsRefundedThroughTheReplicatorsRegistration() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeGuestSession(), () -> 1L);
        FakeCreditEngine engine = new FakeCreditEngine(60_000L);
        CoopCreditTransfer transfer = replicator.replaceCreditTransferEngineForTest(engine);

        assertEquals(CoopCreditTransfer.Result.SENT, transfer.send(50_000));
        assertEquals(10_000L, engine.credits);
        CoopMessages.Message grant = service.lastOfType(CoopMessages.Type.CREDITS_GRANT);

        service.reportOutboundDiscardForTest(grant, "session-end");

        assertEquals(60_000L, engine.credits, "an undelivered grant comes back to the sender");
        assertTrue(engine.feed.stream().anyMatch(line -> line.contains("were returned")),
                engine.feed.toString());
    }

    /**
     * #120: at a session end the replicator's discard listener settles each grant by its kind. The
     * gift is returned to the sender, the shared-wallet change is kept for the next session rather
     * than "returned to the sender" (nobody was debited for it), and the player reads one line.
     */
    @Test
    void aSessionEndSettlesEachGrantByItsKindWithOneFeedLine() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeHostSession(), () -> 1L);
        FakeCreditEngine engine = new FakeCreditEngine(60_000L);
        CoopCreditTransfer transfer = replicator.replaceCreditTransferEngineForTest(engine);
        CoopSharedTreasuryTest.Wallet pot = new CoopSharedTreasuryTest.Wallet(5_000L, true);
        CoopSharedTreasury treasury = replicator.replaceTreasuryEngineForTest(pot);
        treasury.tick(); // baseline
        assertEquals(CoopCreditTransfer.Result.SENT, transfer.send(50_000));
        pot.credits += 1_000L;
        treasury.tick();
        java.util.List<CoopMessages.Message> grants = service.sent.stream()
                .filter(message -> message.type() == CoopMessages.Type.CREDITS_GRANT).toList();
        assertEquals(2, grants.size());
        engine.feed.clear();

        replicator.beginGrantSettlement();
        for (CoopMessages.Message grant : grants) {
            service.reportOutboundDiscardForTest(grant, "session-end");
        }
        CoopGrantSettlement settled = replicator.finishGrantSettlement("Guest");

        assertEquals(2, settled.total());
        assertEquals(60_000L, engine.credits, "the gift came back");
        assertEquals(6_000L, pot.credits, "the wallet change is not undone");
        assertEquals(1, settled.walletChangesKept());
        assertEquals(1, engine.feed.size(), engine.feed.toString());
        assertTrue(engine.feed.get(0).contains("50,000 credits went back to your wallet"), engine.feed.toString());
        assertTrue(engine.feed.get(0).contains("A shared-wallet change (+1,000 credits)"), engine.feed.toString());

        // Outside a settlement the listener is what it always was: one refund line per grant.
        assertEquals(CoopCreditTransfer.Result.SENT, transfer.send(1_000));
        service.reportOutboundDiscardForTest(service.lastOfType(CoopMessages.Type.CREDITS_GRANT), "queue-cap");
        assertTrue(engine.feed.get(engine.feed.size() - 1).contains("were returned"), engine.feed.toString());
    }

    /**
     * #120: while a reconnect grace holds credit grants, the shared wallet keeps its change instead of
     * queueing a grant behind the gate, and sends it once the gate opens.
     */
    @Test
    void theSharedWalletQueuesNothingWhileAReconnectGraceHoldsGrants() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeHostSession(), () -> 1L);
        CoopSharedTreasuryTest.Wallet pot = new CoopSharedTreasuryTest.Wallet(5_000L, true);
        CoopSharedTreasury treasury = replicator.replaceTreasuryEngineForTest(pot);
        treasury.tick();
        service.setOutboundWriteGate(type -> type == CoopMessages.Type.SESSION_RESUME_REQUEST);

        org.junit.jupiter.api.Assertions.assertFalse(treasury.sendSync(),
                "no balance sync queued to arrive stale after the resume");
        pot.credits += 1_000L;
        treasury.tick();
        // lastOfType throws when nothing of the type was sent, so "nothing queued" reads the list.
        assertTrue(service.sent.stream().noneMatch(m -> m.type() == CoopMessages.Type.CREDITS_GRANT),
                "the held change is kept, not queued behind the gate: " + service.sent);

        service.setOutboundWriteGate(null);
        treasury.tick();
        CoopMessages.CreditsGrant sent =
                CoopMessages.parseCreditsGrant(service.lastOfType(CoopMessages.Type.CREDITS_GRANT));
        assertEquals(1_000, sent.amount());
        assertTrue(sent.reason().startsWith("treasury:in"), sent.reason());
    }

    /** Credit red-team P2-3: an arrival is on the intel page too, not only the campaign feed. */
    @Test
    void anAppliedGrantIsRecordedOnTheSessionIntelFeed() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeHostSession(), () -> 1L);
        FakeCreditEngine engine = new FakeCreditEngine(0L);
        replicator.replaceCreditTransferEngineForTest(engine);

        replicator.handle(CoopMessages.creditsGrant("session-a", 9L, 100L, "g-1", 500, "gift"));

        assertEquals(1, engine.intel.size(), engine.intel.toString());
        assertTrue(engine.intel.get(0).contains("500 credits"), engine.intel.toString());
    }
    @Test
    void anUndeliveredGiftReachesTheGiftExchangeAndComesBack() {
        // Archon review: the discard listener only knew credit grants, so a ship gift the
        // transport threw away at session end was simply gone.
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator =
                new CoopCampaignReplicator(service, activeGuestSession(), () -> 4242L);
        CoopGiftTest.Fleet fleet = new CoopGiftTest.Fleet();
        CoopGift gift = replicator.replaceGiftEngineForTest(fleet);
        assertTrue(gift.giveShip("ship-a", () -> { }));
        CoopMessages.Message sent = service.lastOfType(CoopMessages.Type.COOP_GIFT);

        service.reportOutboundDiscardForTest(sent, "session-end");

        assertEquals(java.util.List.of("ship-a"), fleet.ships);
    }

    @Test
    void aTeleportRequestAndItsAnswerTravelAsTheirOwnMessageTypes() {
        // Archon track: Teleport to Partner, through both replicators' real wire.
        RecordingNetService guestService = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator guestSide =
                new CoopCampaignReplicator(guestService, activeGuestSession(), () -> 10L);
        CoopTeleportTest.Game guest = new CoopTeleportTest.Game();
        guest.self = CoopTeleportTest.fleet("hyperspace", -5_000f, 0f);
        CoopTeleport guestTeleport = guestSide.replaceTeleportEngineForTest(guest);
        RecordingNetService hostService = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator hostSide =
                new CoopCampaignReplicator(hostService, activeHostSession(), () -> 10L);
        CoopTeleportTest.Game host = new CoopTeleportTest.Game();
        host.self = CoopTeleportTest.fleet("corvus", 2_000f, 0f);
        hostSide.replaceTeleportEngineForTest(host);

        assertEquals(CoopTeleport.Outcome.ASKED, guestTeleport.press());
        CoopMessages.Message request = guestService.lastOfType(CoopMessages.Type.TELEPORT_REQUEST);
        hostSide.handleTeleport(request);
        CoopMessages.Message answer = hostService.lastOfType(CoopMessages.Type.TELEPORT_RESULT);
        guestSide.handleTeleport(answer);

        assertEquals(1, guest.jumps.size());
        assertEquals("corvus", guest.jumps.get(0).locationKey());
        assertTrue(host.jumps.isEmpty());
    }
}
