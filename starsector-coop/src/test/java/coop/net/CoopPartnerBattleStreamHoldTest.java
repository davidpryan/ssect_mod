package coop.net;

import coop.session.CoopSessionState;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #87: while the partner is in a battle of its own, its campaign pump is stopped and ours sits in
 * the shared combat pause, so the UDP state streams would only repeat one frozen sample into a
 * socket nobody reads. They are held from {@code BATTLE_BEGIN} to {@code BATTLE_END}.
 */
class CoopPartnerBattleStreamHoldTest {

    @Test
    void theStreamsAreHeldOnlyWhileThePartnersBattleRuns() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, activeHost(), now::get);
        assertFalse(pump.holdStateStreamsForPartnerBattle(), "no battle, no hold");

        pump.battleBridgeForTest().handle(CoopMessages.battleBegin("session-a", 1L, now.get(), "battle-1",
                "guest-player", "Corvus", "a pirate armada", "", CoopMessages.BattleKind.PLAYER));
        assertTrue(pump.holdStateStreamsForPartnerBattle(), "the partner is fighting");

        pump.battleBridgeForTest().handle(CoopMessages.battleEnd("session-a", 2L, now.get(), "battle-1",
                "guest-player", "WIN"));
        assertFalse(pump.holdStateStreamsForPartnerBattle(), "the streams resume at BATTLE_END");
    }

    private static CoopSessionState activeHost() {
        CoopSessionState session = TestSessions.activeHostSession();
        session.releaseLobby();
        return session;
    }
}
