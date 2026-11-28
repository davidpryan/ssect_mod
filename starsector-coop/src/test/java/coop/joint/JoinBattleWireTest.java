package coop.joint;

import coop.combat.CoopBattleStatus;
import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.joint.JoinBattleWire.Owner.ALLY;
import static coop.joint.JoinBattleWire.Owner.FIGHTER;
import static coop.joint.JoinBattleWire.Owner.PARTNER;
import static coop.joint.JoinBattleWire.Pilot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JoinBattleWireTest {

    private static Pilot deployed(boolean playerShip, int ccPlayer, boolean flownByCc, JoinBattleWire.Owner owner,
                                  boolean station, boolean flagship, boolean retreating, boolean hasAi) {
        return JoinBattleWire.deployedPilot(true, playerShip, ccPlayer, flownByCc, owner, station, flagship,
                retreating, hasAi);
    }

    @Test
    void theFightersShipsAreOpenExceptTheOneTheyFlyAndTheirFlagship() {
        assertEquals(Pilot.OPEN, deployed(false, 0, false, FIGHTER, false, false, false, true));
        assertEquals(Pilot.FIGHTER, deployed(true, 0, false, FIGHTER, false, true, false, false));
        assertEquals(Pilot.FLAGSHIP, deployed(false, 0, false, FIGHTER, false, true, false, true));
    }

    @Test
    void theJoinersOwnShipsAreOpenFlagshipIncluded() {
        assertEquals(Pilot.OPEN, deployed(false, 0, false, PARTNER, false, false, false, true));
        assertEquals(Pilot.OPEN, deployed(false, 0, false, PARTNER, false, true, false, true),
                "the joiner's own flagship is theirs to fly");
    }

    @Test
    void otherPilotsAlliesStationsAndWrecksAreNotOpen() {
        assertEquals(Pilot.PLAYER_2, deployed(false, 2, true, FIGHTER, false, false, false, true));
        assertEquals(Pilot.PLAYER_3, deployed(false, 3, true, PARTNER, false, false, false, true));
        assertEquals(Pilot.PLAYER, deployed(false, 0, true, FIGHTER, false, false, false, true));
        assertEquals(Pilot.NONE, deployed(false, 0, false, ALLY, false, false, false, true));
        assertEquals(Pilot.NONE, deployed(false, 0, false, FIGHTER, true, false, false, true));
        assertEquals(Pilot.RETREATING, deployed(false, 0, false, FIGHTER, false, false, true, true));
        assertEquals(Pilot.NONE, deployed(false, 0, false, FIGHTER, false, false, false, false));
        assertEquals(Pilot.NONE, JoinBattleWire.deployedPilot(false, false, 0, false, FIGHTER, false, false, false, true));
    }

    @Test
    void reservesNeedReadinessAndDeploymentPoints() {
        assertEquals(Pilot.OPEN, JoinBattleWire.reservePilot(FIGHTER, false, false, 0.7f, false, 10f, 80f, 100f));
        assertEquals(Pilot.OPEN, JoinBattleWire.reservePilot(PARTNER, true, false, 0.7f, false, 10f, 90f, 100f),
                "exactly at the limit, and the joiner's flagship");
        assertEquals(Pilot.NO_POINTS, JoinBattleWire.reservePilot(FIGHTER, false, false, 0.7f, false, 11f, 90f, 100f));
        assertEquals(Pilot.OPEN, JoinBattleWire.reservePilot(FIGHTER, false, false, 0.7f, false, 500f, 90f, 0f),
                "no limit known: no check");
        assertEquals(Pilot.FLAGSHIP, JoinBattleWire.reservePilot(FIGHTER, true, false, 0.7f, false, 10f, 0f, 100f));
        assertEquals(Pilot.NOT_READY, JoinBattleWire.reservePilot(FIGHTER, false, true, 0.7f, false, 10f, 0f, 100f));
        assertEquals(Pilot.NOT_READY, JoinBattleWire.reservePilot(PARTNER, false, false, 0f, false, 10f, 0f, 100f));
        assertEquals(Pilot.RETREATING, JoinBattleWire.reservePilot(FIGHTER, false, false, 0.7f, true, 10f, 0f, 100f));
        assertEquals(Pilot.NONE, JoinBattleWire.reservePilot(ALLY, false, false, 0.7f, false, 10f, 0f, 100f));
    }

    @Test
    void statusLinesRoundTripAndTheStatusCodecSkipsThem() {
        CoopBattleStatus status = new CoopBattleStatus("b1", 3, 1000, List.of(
                new CoopBattleStatus.ShipRecord("s1", "eagle", "ISS Odd | Name", false, 0.8f, 0.1f,
                        CoopBattleStatus.ShipState.ALIVE)), List.of("Enemy Lasher destroyed"));
        String body = status.encodeBody() + "\n"
                + JoinBattleWire.encodeInfo(new JoinBattleWire.Info(JoinBattleWire.CcState.READY,
                "Fly with I, K, J and L, fire with ;", 42f, 100f)) + "\n"
                + JoinBattleWire.encodeShip(new JoinBattleWire.ShipSeat("s1", Pilot.OPEN, FIGHTER, "Eagle")) + "\n"
                + JoinBattleWire.encodeReserve(new JoinBattleWire.Reserve("m9", "ISS Pipe|Dream", "Hammerhead",
                PARTNER, Pilot.NO_POINTS, 10f)) + "\n"
                + JoinBattleWire.encodeResult(new JoinBattleWire.Result(4, JoinBattleWire.ResultState.OK, "s1",
                "ISS Odd | Name", "You fly ISS Odd | Name"));

        CoopBattleStatus decoded = CoopBattleStatus.decode("b1", 3, 1000, body);
        assertEquals(status.ships(), decoded.ships());
        assertEquals(status.killFeed(), decoded.killFeed());

        JoinBattleWire.View view = JoinBattleWire.decodeView(body);
        assertEquals(JoinBattleWire.CcState.READY, view.info().state());
        assertEquals("Fly with I, K, J and L, fire with ;", view.info().keys());
        assertEquals(42f, view.info().points());
        assertEquals(100f, view.info().maxPoints());
        assertEquals(List.of(new JoinBattleWire.ShipSeat("s1", Pilot.OPEN, FIGHTER, "Eagle")), view.ships());
        assertEquals(List.of(new JoinBattleWire.Reserve("m9", "ISS Pipe|Dream", "Hammerhead", PARTNER,
                Pilot.NO_POINTS, 10f)), view.reserves());
        assertEquals(4L, view.result().seq());
        assertEquals("ISS Odd | Name", view.result().name());
        assertEquals("s1", view.seat("s1").shipId());
        assertNull(view.seat("nope"));
    }

    @Test
    void anUnreadableLineCostsOnlyItself() {
        JoinBattleWire.View view = JoinBattleWire.decodeView("P|notanumber|OK|s|n|t\nF|s2|OPEN|FIGHTER|Wolf\nJ|1\n");
        assertNull(view.result());
        assertNull(view.info(), "a short info line is skipped");
        assertEquals(1, view.ships().size());
        assertEquals(Pilot.NONE, JoinBattleWire.decodeView("F|s|SOMETHING_NEW|FIGHTER|x").ships().get(0).pilot());
        assertTrue(JoinBattleWire.decodeView(null).ships().isEmpty());
    }

    @Test
    void requestsRoundTripAndAnythingElseIsNotOne() {
        JoinBattleWire.Request fly = new JoinBattleWire.Request("b1", 7, JoinBattleWire.Kind.SHIP, "s|1");
        String line = JoinBattleWire.encodeRequest(fly);
        assertTrue(line.startsWith("JP1|"));
        assertTrue(JoinBattleWire.isRequest(line));
        assertEquals(fly, JoinBattleWire.decodeRequest(line));
        JoinBattleWire.Request release = new JoinBattleWire.Request("b1", 8, JoinBattleWire.Kind.RELEASE, "");
        assertEquals(release, JoinBattleWire.decodeRequest(JoinBattleWire.encodeRequest(release)));

        assertNull(JoinBattleWire.decodeRequest("JP1|b1|9|SHIP|"), "a ship request needs a ship");
        assertNull(JoinBattleWire.decodeRequest("JP1|b1|x|SHIP|s1"));
        assertNull(JoinBattleWire.decodeRequest("JP1|b1|9|TELEPORT|s1"));
        assertNull(JoinBattleWire.decodeRequest(JointMapWatch.encode(true)));
        assertFalse(JoinBattleWire.isRequest(JointMapWatch.encode(true)));
        assertFalse(JoinBattleWire.isRequest(null));
    }

    @Test
    void engineStringsMatchTheFork() {
        assertEquals("7|ship_12", JoinBattleWire.engineRequest(7, "ship_12"));
        assertEquals("8|", JoinBattleWire.engineRequest(8, null));
        JoinBattleWire.EngineResult ok = JoinBattleWire.decodeEngineResult("7|OK|ship_12");
        assertEquals(7L, ok.seq());
        assertTrue(ok.ok());
        assertEquals("ship_12", ok.detail());
        JoinBattleWire.EngineResult no = JoinBattleWire.decodeEngineResult("7|REFUSED|player 3 is flying it");
        assertFalse(no.ok());
        assertEquals("player 3 is flying it", no.detail());
        assertNull(JoinBattleWire.decodeEngineResult("7|MAYBE|x"));
        assertNull(JoinBattleWire.decodeEngineResult("7"));
        assertNull(JoinBattleWire.decodeEngineResult(Boolean.TRUE));
        assertEquals(2, JoinBattleWire.ccPlayerOf("s1", "s1", "s2"));
        assertEquals(3, JoinBattleWire.ccPlayerOf("s2", "s1", "s2"));
        assertEquals(0, JoinBattleWire.ccPlayerOf("s3", "s1", null));
    }

    @Test
    void theFightingMachineSaysWhyItCannotHandAShipOver() {
        assertEquals(JoinBattleWire.CcState.OFF, JoinBattleWire.ccState(false, true, true));
        assertEquals(JoinBattleWire.CcState.OLD, JoinBattleWire.ccState(true, false, true));
        assertEquals(JoinBattleWire.CcState.NO_PLAYER, JoinBattleWire.ccState(true, true, false));
        assertEquals(JoinBattleWire.CcState.READY, JoinBattleWire.ccState(true, true, true));
        assertEquals("", JoinBattleWire.ccRefusal(JoinBattleWire.CcState.READY, "Sam"));
        assertEquals("Cooperative Combat is not running on Sam's game",
                JoinBattleWire.ccRefusal(JoinBattleWire.CcState.OFF, "Sam"));
        assertEquals("it is your partner's flagship", JoinBattleWire.refusal(Pilot.FLAGSHIP, null));
        assertEquals("your partner is flying it", JoinBattleWire.refusal(Pilot.FIGHTER, ""));
        for (Pilot pilot : Pilot.values()) {
            assertEquals(pilot == Pilot.OPEN, JoinBattleWire.refusal(pilot, "Sam").isEmpty(), pilot.name());
        }
    }
}
