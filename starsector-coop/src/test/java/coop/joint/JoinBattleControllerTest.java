package coop.joint;

import coop.ui.CoopLinkScreens;
import coop.combat.CoopBattleStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The prompt's lifecycle and what it sends, with no game: the dialog controller is a no-op without a sector. */
class JoinBattleControllerTest {

    private final List<JointHooks.Outbound> sent = new ArrayList<>();
    private long now;

    @BeforeEach
    void wire() {
        JointHooks.reset();
        JointHooks.setOutboundSink(sent::add);
        JointHooks.setPartnerName(() -> "Sam");
        JointHooks.setSettingsSource(Map::of);
    }

    @AfterEach
    void unwire() {
        JointHooks.reset();
    }

    private static CoopBattleStatus status(CoopBattleStatus.ShipState wolf) {
        return new CoopBattleStatus("b1", 1, 0, List.of(
                new CoopBattleStatus.ShipRecord("f1", "wolf", "ISS Wolfpack", false, 1f, 0f, wolf),
                new CoopBattleStatus.ShipRecord("f2", "lasher", "ISS Anvil", false, 1f, 0f,
                        CoopBattleStatus.ShipState.ALIVE)), List.of());
    }

    private static String body(boolean joinerFliesWolf) {
        return JoinBattleWire.encodeInfo(new JoinBattleWire.Info(JoinBattleWire.CcState.READY, "Fly with I", 0f, 0f))
                + "\n" + JoinBattleWire.encodeShip(new JoinBattleWire.ShipSeat("f1",
                joinerFliesWolf ? JoinBattleWire.Pilot.PLAYER_2 : JoinBattleWire.Pilot.OPEN,
                JoinBattleWire.Owner.FIGHTER, "Wolf"))
                + "\n" + JoinBattleWire.encodeShip(new JoinBattleWire.ShipSeat("f2", JoinBattleWire.Pilot.OPEN,
                JoinBattleWire.Owner.FIGHTER, "Lasher"));
    }

    @Test
    void offersTheBattleAndSendsThePickAsAJointOrder() {
        JoinBattleController controller = new JoinBattleController(() -> now);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(false), false);
        assertTrue(controller.isRequested());
        assertEquals(2, controller.choices().size());
        assertEquals("Sam", controller.fighterName());
        assertEquals("Fly with I", controller.keys());

        long seq = controller.pick(controller.choices().get(0));
        assertEquals(1, sent.size());
        assertEquals(JointWire.JOINT_ORDER, sent.get(0).type());
        JoinBattleWire.Request request = JoinBattleWire.decodeRequest(sent.get(0).body());
        assertEquals("b1", request.battleId());
        assertEquals(seq, request.seq());
        assertEquals(JoinBattleWire.Kind.SHIP, request.kind());

        controller.tick("", null, "", false);
        assertFalse(controller.isRequested(), "the battle ended");
    }

    @Test
    void declinedStaysDownUntilTheirShipIsLost() {
        JoinBattleController controller = new JoinBattleController(() -> now);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(true), false);
        assertEquals("ISS Wolfpack", controller.flying());
        controller.closedByPlayer();
        assertFalse(controller.isRequested());

        String flying = body(true);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), flying, false);
        assertFalse(controller.isRequested(), "still declined while their ship flies");

        controller.tick("b1", status(CoopBattleStatus.ShipState.DESTROYED), body(false), false);
        assertTrue(controller.isRequested(), "the ship they flew is gone: the list comes back");
        assertEquals("ISS Wolfpack", controller.takeLostShipName());
        assertEquals("", controller.takeLostShipName());
    }

    @Test
    void aShipThatRetreatedIsToldAsARetreatNotALoss() {
        // Issue #6: the fighting machine keeps a ship that left the map, marked RETREATED.
        JoinBattleController controller = new JoinBattleController(() -> now);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(true), false);
        controller.closedByPlayer();

        controller.tick("b1", status(CoopBattleStatus.ShipState.RETREATED), body(false), false);

        assertTrue(controller.isRequested(), "the list comes back after a retreat too");
        assertTrue(controller.lostShipRetreated());
        assertEquals("ISS Wolfpack retreated. Pick another ship to keep fighting.",
                JoinBattleDialog.lostNote(controller.takeLostShipName(), controller.lostShipRetreated()));
        assertEquals("ISS Wolfpack was lost. Pick another ship to keep fighting.",
                JoinBattleDialog.lostNote("ISS Wolfpack", false));
        assertEquals("ISS Wolfpack retreated. Esc goes back to the list to pick another ship.",
                JoinBattleDialog.viewLostLine("ISS Wolfpack", true));
    }

    private static String noKeysBody() {
        return JoinBattleWire.encodeInfo(new JoinBattleWire.Info(JoinBattleWire.CcState.NO_PLAYER, "", 0f, 0f));
    }

    @Test
    void theWaitingPlayerIsToldOnceWhyThereIsNoPrompt() {
        // Issue #47: the reason used to reach the log only.
        List<String> notices = new ArrayList<>();
        JoinBattleController controller = new JoinBattleController(() -> now);
        controller.setNotifier(notices::add);

        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), noKeysBody(), false);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), noKeysBody(), false);
        assertFalse(controller.isRequested());
        assertEquals(List.of("Coop: you can't fly a ship in Sam's battle: Sam's Cooperative Combat has no player 2 keys set."),
                notices);

        controller.tick("", null, "", false);
        controller.tick("b2", status(CoopBattleStatus.ShipState.ALIVE), noKeysBody(), false);
        assertEquals(1, notices.size(), "the same reason in the next battle stays quiet");

        String off = JoinBattleWire.encodeInfo(new JoinBattleWire.Info(JoinBattleWire.CcState.OFF, "", 0f, 0f));
        controller.tick("b3", status(CoopBattleStatus.ShipState.ALIVE), off, false);
        assertEquals("Coop: you can't fly a ship in Sam's battle: Cooperative Combat is not running on Sam's game.",
                notices.get(1));
    }

    @Test
    void noNoticeWhenThePlayerTurnedThePromptOffOrNoLineCame() {
        List<String> notices = new ArrayList<>();
        JointHooks.setSettingsSource(() -> Map.of(JoinBattleOffer.KEY_ENABLED, "false"));
        JoinBattleController off = new JoinBattleController(() -> now);
        off.setNotifier(notices::add);
        off.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), noKeysBody(), false);
        assertEquals(List.of(), notices);

        JointHooks.setSettingsSource(Map::of);
        JoinBattleController silent = new JoinBattleController(() -> now);
        silent.setNotifier(notices::add);
        silent.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), "", false);
        now += JoinBattleOffer.WAIT_FOR_INFO_MILLIS;
        silent.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), "", false);
        assertEquals(List.of(), notices, "no join line is not a reason to tell the player");
        assertEquals("Coop: you can't fly a ship in your partner's battle: Cooperative Combat is not running on your partner's game.",
                JoinBattleController.unavailableNotice(JoinBattleWire.CcState.OFF, ""));
        assertEquals("", JoinBattleController.unavailableNotice(JoinBattleWire.CcState.READY, "Sam"));
    }

    @Test
    void lettingGoIsNotLosingTheShip() {
        JoinBattleController controller = new JoinBattleController(() -> now);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(true), false);
        controller.release();
        controller.closedByPlayer();
        String released = body(false) + "\n" + JoinBattleWire.encodeResult(new JoinBattleWire.Result(1,
                JoinBattleWire.ResultState.RELEASED, "f1", "ISS Wolfpack", "The AI flies ISS Wolfpack again"));
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), released, false);
        String lost = released + "\n";
        controller.tick("b1", status(CoopBattleStatus.ShipState.DESTROYED), lost, false);
        assertFalse(controller.isRequested(), "the AI lost it after they let go");
    }

    @Test
    void turnedOffByTheOption() {
        JointHooks.setSettingsSource(() -> Map.of(JoinBattleOffer.KEY_ENABLED, "false"));
        JoinBattleController controller = new JoinBattleController(() -> now);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(false), false);
        assertFalse(controller.isRequested());
    }

    @Test
    void joinRequestsGoToTheirOwnQueue() {
        JointHooks.offerRemoteOrder(JoinBattleWire.encodeRequest(new JoinBattleWire.Request("b1", 1,
                JoinBattleWire.Kind.SHIP, "f1")));
        JointHooks.offerRemoteOrder(JointMapWatch.encode(true));
        assertEquals(1, JointHooks.drainPilotRequests().size());
        assertEquals(List.of(JointMapWatch.encode(true)), JointHooks.drainRemoteOrders());
    }

    @Test
    void howToFlyNamesTheKeys() {
        assertEquals("You fly it on Sam's screen, through Parsec or Steam Remote Play, or at their keyboard, as"
                + " Cooperative Combat's player 2. Fly with I. Both campaigns stay paused until the battle ends.",
                JoinBattleDialog.howToFly("Sam", "Fly with I"));
    }

    // ---- issue #116: the link to the fighting machine ---------------------------------------------

    private static CoopLinkScreens.Change change(CoopLinkScreens.State from, CoopLinkScreens.State to) {
        return new CoopLinkScreens.Change(from, to, "Sam");
    }

    @Test
    void aDropClosesThePromptKeepsItShutAndAResumeBringsItBack() {
        JoinBattleController controller = new JoinBattleController(() -> now);
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(false), false);
        assertTrue(controller.isRequested());

        String did = controller.linkScreen().onLinkChanged(
                change(CoopLinkScreens.State.LIVE, CoopLinkScreens.State.RECONNECTING));
        assertEquals("closed the join-battle list", did);
        assertFalse(controller.isRequested());
        // The fighting machine's battle stays "running" for a while after a drop (it is sticky across
        // the silence); the prompt must not come back on its own over a dead link.
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(false), false);
        assertFalse(controller.isRequested());

        assertEquals("", controller.linkScreen().onLinkChanged(
                change(CoopLinkScreens.State.RECONNECTING, CoopLinkScreens.State.LIVE)));
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(false), false);
        assertTrue(controller.isRequested(), "a pump close is not \"Not this battle\"");
    }

    @Test
    void aDropWhileNothingIsOpenSaysNothing() {
        JoinBattleController controller = new JoinBattleController(() -> now);
        assertEquals("", controller.linkScreen().onLinkChanged(
                change(CoopLinkScreens.State.LIVE, CoopLinkScreens.State.NONE)));
        controller.tick("b1", status(CoopBattleStatus.ShipState.ALIVE), body(false), false);
        assertFalse(controller.isRequested(), "no session, no prompt");
    }
}
