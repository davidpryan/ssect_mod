package coop.campaign;

import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.FakeCreditEngine;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #95 through the replicator: a guest's {@code WORLD_DELTA(BASE_DESTROYED)} reaches the base
 * authority's kill once however often it arrives, and with separate wallets the bounty the host's
 * game paid goes on to the guest once.
 */
class CoopCampaignReplicatorBaseKillTest {

    private final List<String> killed = new ArrayList<>();

    @AfterEach
    void clearHandle() {
        CoopCreditTransfer.uninstall();
    }

    private CoopCampaignReplicator host(RecordingNetService service, int bounty) {
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), () -> 1L);
        replicator.setBasePartnerKillHandler(marketId -> {
            boolean first = !killed.contains(marketId);
            killed.add(marketId);
            // The authority's own rule: a second report finds no live base.
            return first ? new CoopBaseAuthority.PartnerKill(true, bounty, "Kanta's Den")
                    : CoopBaseAuthority.PartnerKill.NOT_LIVE;
        });
        return replicator;
    }

    private static CoopMessages.Message kill(long seq) {
        return CoopMessages.worldDelta("session-a", seq, 0L, "market_HOST_P",
                CoopWorldDelta.Kind.BASE_DESTROYED.name(), false, "PIRATE:corvus", "guest-player");
    }

    @Test
    void theHostRunsTheGuestsBaseKillOnceHoweverOftenItArrives() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service, 0);

        replicator.handle(kill(1L));
        replicator.handle(kill(2L));

        assertEquals(List.of("market_HOST_P"), killed, "the ledger stops the duplicate before the kill");
    }

    @Test
    void withSeparateWalletsTheBountyGoesOnToTheGuestOnce() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service, 30_000);
        FakeCreditEngine engine = new FakeCreditEngine(30_000L); // the host's game just paid it
        replicator.replaceCreditTransferEngineForTest(engine);

        replicator.handle(kill(1L));
        replicator.handle(kill(2L));

        List<CoopMessages.Message> grants = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.CREDITS_GRANT) {
                grants.add(message);
            }
        }
        assertEquals(1, grants.size());
        CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(grants.get(0));
        assertEquals(30_000, grant.amount());
        assertTrue(grant.reason().startsWith("bounty:base:"), grant.reason());
        assertEquals(0L, engine.credits, "the host keeps none of it: the guest made the kill");
    }

    @Test
    void aKillWithNoBountyForwardsNothing() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service, 0);
        replicator.replaceCreditTransferEngineForTest(new FakeCreditEngine(5_000L));

        replicator.handle(kill(1L));

        assertTrue(service.sent.stream().noneMatch(m -> m.type() == CoopMessages.Type.CREDITS_GRANT));
    }

    @Test
    void theGuestNeverRunsAKillFromTheHostsEcho() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), () -> 1L);
        replicator.setBasePartnerKillHandler(marketId -> {
            killed.add(marketId);
            return CoopBaseAuthority.PartnerKill.NOT_LIVE;
        });

        replicator.handle(kill(1L));

        assertTrue(killed.isEmpty());
    }
}
