package coop.debug;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The semi-automated test run's verbs: registered, allowed by the test preset, and the connect stages. */
class CoopTestDriveTest {

    private static Map<String, Object> link(boolean listening, boolean tcp) {
        Map<String, Object> link = new HashMap<>();
        link.put("listening", listening);
        link.put("tcpConnected", tcp);
        return link;
    }

    @Test
    void theDriveVerbsAreRegisteredAndInTheTestPreset() {
        Set<String> verbs = new CoopAgentCommands(CoopAgentCommands.liveHandlers(), CoopBridgeAccess.open()).verbs();
        for (String verb : new String[]{"hello", "connect", "press", "combat", "notice", "moveaway", "screenshot",
                "screenshotget", "burst", "burstget"}) {
            assertTrue(verbs.contains(verb), verb);
            assertTrue(CoopBridgeAccess.TEST_VERBS.contains(verb), verb);
        }
    }

    @Test
    void moveawayGoesStraightAwayFromThePartner() {
        float[] to = CoopTestDrive.awayPoint(100f, 100f, 100d, -900d, 3000d);
        assertEquals(100f, to[0], 0.01f);
        assertEquals(3100f, to[1], 0.01f);
        float[] diagonal = CoopTestDrive.awayPoint(0f, 0f, -3d, -4d, 500d);
        assertEquals(300f, diagonal[0], 0.01f);
        assertEquals(400f, diagonal[1], 0.01f);
    }

    @Test
    void moveawayOnTopOfThePartnerOrWithoutOneGoesPlusX() {
        // A new game starts both fleets on one spot (the first Mac run: 0 units apart).
        float[] same = CoopTestDrive.awayPoint(50f, 60f, 50d, 60d, 3000d);
        assertEquals(3050f, same[0], 0.01f);
        assertEquals(60f, same[1], 0.01f);
        float[] none = CoopTestDrive.awayPoint(50f, 60f, Double.NaN, Double.NaN, 3000d);
        assertEquals(3050f, none[0], 0.01f);
    }

    @Test
    void aLiveSessionWinsOverEverythingElse() {
        assertEquals(CoopTestDrive.Stage.SESSION_LIVE,
                CoopTestDrive.stageOf("CAMPAIGN", "HOST", true, false, link(true, true)));
    }

    @Test
    void anOpenLobbyIsNeverALiveSession() {
        // William's first bridge run (2026-11-28): the handshake was done, the lobby still waited for
        // Ready and Start, and the old stage said session_live, so the runner never pressed them.
        assertEquals(CoopTestDrive.Stage.LOBBY,
                CoopTestDrive.stageOf("CAMPAIGN", "HOST", true, true, link(true, true)));
        assertEquals(CoopTestDrive.Stage.LOBBY,
                CoopTestDrive.stageOf("CAMPAIGN", "GUEST", true, true, link(false, true)));
    }

    @Test
    void outsideTheCampaignTheAnswerIsLoadTheSave() {
        assertEquals(CoopTestDrive.Stage.NOT_IN_CAMPAIGN,
                CoopTestDrive.stageOf("TITLE", "GUEST", false, false, null));
        assertEquals(CoopTestDrive.Stage.NOT_IN_CAMPAIGN,
                CoopTestDrive.stageOf("", "HOST", false, false, null));
    }

    @Test
    void noRoleAndNoPumpAreNamedApart() {
        assertEquals(CoopTestDrive.Stage.NO_ROLE, CoopTestDrive.stageOf("CAMPAIGN", "NONE", false, false, null));
        assertEquals(CoopTestDrive.Stage.NO_PUMP, CoopTestDrive.stageOf("CAMPAIGN", "HOST", false, false, null));
    }

    @Test
    void theHostIsNotListeningThenWaitingThenInTheLobby() {
        assertEquals(CoopTestDrive.Stage.HOST_NOT_LISTENING,
                CoopTestDrive.stageOf("CAMPAIGN", "HOST", false, true, link(false, false)));
        assertEquals(CoopTestDrive.Stage.HOST_WAITING,
                CoopTestDrive.stageOf("CAMPAIGN", "HOST", false, true, link(true, false)));
        assertEquals(CoopTestDrive.Stage.LOBBY,
                CoopTestDrive.stageOf("CAMPAIGN", "HOST", false, true, link(true, true)));
        assertEquals(CoopTestDrive.Stage.HANDSHAKE,
                CoopTestDrive.stageOf("CAMPAIGN", "HOST", false, false, link(true, true)));
    }

    @Test
    void theGuestConnectsThenReachesTheLobby() {
        assertEquals(CoopTestDrive.Stage.GUEST_CONNECTING,
                CoopTestDrive.stageOf("CAMPAIGN", "GUEST", false, true, link(false, false)));
        assertEquals(CoopTestDrive.Stage.LOBBY,
                CoopTestDrive.stageOf("CAMPAIGN", "GUEST", false, true, link(false, true)));
    }

    @Test
    void everyStageCarriesAHint() {
        for (CoopTestDrive.Stage stage : CoopTestDrive.Stage.values()) {
            assertFalse(stage.hint.isBlank(), stage.name());
        }
    }
}
