package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static coop.joint.JointTestShips.field;
import static coop.joint.JointTestShips.settings;
import static coop.joint.JointTestShips.standard;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointOrderAuthorityTest {

    private static JointOrderAuthority authority(JointCommandMode mode, JointCpMode cp) {
        JointCommandSettings s = settings(mode, cp);
        return new JointOrderAuthority(s, new JointCommandPoints(s));
    }

    private static JointOrder engage(long seq, JointSeat seat, String... subjects) {
        return JointOrder.atShip(seq, seat, JointOrderType.ENGAGE, List.of(subjects), "e:1", "");
    }

    @Test
    void offRefusesEverything() {
        JointVerdict v = authority(JointCommandMode.OFF, JointCpMode.FREE)
                .authorize(engage(1, JointSeat.PARTNER, "p:x"), standard(), field(), 0f);
        assertFalse(v.accepted());
        assertEquals(JointRejectReason.DISABLED, v.reason());
    }

    @Test
    void partnerOrdersOwnShips() {
        JointVerdict v = authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE)
                .authorize(engage(1, JointSeat.PARTNER, "p:x", "p:y"), standard(), field(), 0f);
        assertTrue(v.accepted());
        assertEquals(List.of("p:x", "p:y"), v.subjects());
    }

    @Test
    void ownShipsModeRefusesTheOtherFleetButKeepsTheRest() {
        JointOrderAuthority a = authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE);
        JointVerdict only = a.authorize(engage(1, JointSeat.PARTNER, "f:a"), standard(), field(), 0f);
        assertEquals(JointRejectReason.NOT_YOURS, only.reason());
        JointVerdict mixed = a.authorize(engage(2, JointSeat.PARTNER, "f:a", "p:x"), standard(), field(), 0f);
        assertTrue(mixed.accepted());
        assertEquals(List.of("p:x"), mixed.subjects());
    }

    @Test
    void coAdmiralsMayOrderEitherFleetButNeverNpcAllies() {
        JointOrderAuthority a = authority(JointCommandMode.CO_ADMIRALS, JointCpMode.FREE);
        assertTrue(a.authorize(engage(1, JointSeat.PARTNER, "f:a"), standard(), field(), 0f).accepted());
        assertEquals(JointRejectReason.NOT_YOURS,
                a.authorize(engage(2, JointSeat.PARTNER, "n:npc"), standard(), field(), 0f).reason());
    }

    @Test
    void replaysAreDroppedButLocalOrdersAreNot() {
        JointOrderAuthority a = authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE);
        assertTrue(a.authorize(engage(5, JointSeat.PARTNER, "p:x"), standard(), field(), 0f).accepted());
        assertEquals(JointRejectReason.DUPLICATE,
                a.authorize(engage(5, JointSeat.PARTNER, "p:x"), standard(), field(), 2f).reason());
        assertEquals(JointRejectReason.DUPLICATE,
                a.authorize(engage(3, JointSeat.PARTNER, "p:x"), standard(), field(), 2f).reason());
        assertTrue(a.authorize(engage(-1, JointSeat.PARTNER, "p:x"), standard(), field(), 2f).accepted());
        assertTrue(a.authorize(engage(-1, JointSeat.PARTNER, "p:x"), standard(), field(), 2f).accepted());
        assertTrue(a.authorize(engage(6, JointSeat.PARTNER, "p:x"), standard(), field(), 2f).accepted());
    }

    @Test
    void rateLimitIsPerSeatPerSecond() {
        JointOrderAuthority a = authority(JointCommandMode.CO_ADMIRALS, JointCpMode.FREE);
        for (int i = 1; i <= 4; i++) {
            assertTrue(a.authorize(engage(i, JointSeat.PARTNER, "p:x"), standard(), field(), 0.1f).accepted());
        }
        assertEquals(JointRejectReason.RATE_LIMITED,
                a.authorize(engage(5, JointSeat.PARTNER, "p:x"), standard(), field(), 0.5f).reason());
        assertTrue(a.authorize(engage(1, JointSeat.FIGHTER, "f:a"), standard(), field(), 0.5f).accepted());
        assertTrue(a.authorize(engage(6, JointSeat.PARTNER, "p:x"), standard(), field(), 1.2f).accepted());
    }

    @Test
    void pilotedShipsAreSkippedAndAloneAreRefused() {
        List<JointRoster.Entry> list = new ArrayList<>(standard().entries());
        list.add(JointTestShips.piloted("p:flag", JointShipOwner.PARTNER_FLEET, 0f, 0f));
        JointRoster roster = JointRoster.of(list);
        JointOrderAuthority a = authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE);
        JointVerdict mixed = a.authorize(engage(1, JointSeat.PARTNER, "p:flag", "p:x"), roster, field(), 0f);
        assertEquals(List.of("p:x"), mixed.subjects());
        assertEquals(JointRejectReason.PILOTED_ONLY,
                a.authorize(engage(2, JointSeat.PARTNER, "p:flag"), roster, field(), 0f).reason());
    }

    @Test
    void lostUnknownAndStationShipsAreNamed() {
        List<JointRoster.Entry> list = new ArrayList<>(standard().entries());
        list.add(JointTestShips.dead("p:gone", JointShipOwner.PARTNER_FLEET));
        list.add(JointTestShips.station("p:base", JointShipOwner.PARTNER_FLEET));
        JointRoster roster = JointRoster.of(list);
        JointOrderAuthority a = authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE);
        assertEquals(JointRejectReason.SHIP_LOST, a.authorize(engage(1, JointSeat.PARTNER, "p:gone"), roster,
                field(), 0f).reason());
        assertEquals(JointRejectReason.UNKNOWN_SHIP, a.authorize(engage(2, JointSeat.PARTNER, "p:who"), roster,
                field(), 0f).reason());
        assertEquals(JointRejectReason.STATION, a.authorize(engage(3, JointSeat.PARTNER, "p:base"), roster,
                field(), 0f).reason());
        assertEquals(JointRejectReason.NO_SUBJECTS, a.authorize(engage(4, JointSeat.PARTNER), roster,
                field(), 0f).reason());
    }

    @Test
    void targetsMustFitTheOrder() {
        JointOrderAuthority a = authority(JointCommandMode.CO_ADMIRALS, JointCpMode.FREE);
        JointRoster r = standard();
        assertEquals(JointRejectReason.BAD_TARGET, a.authorize(JointOrder.atShip(1, JointSeat.PARTNER,
                JointOrderType.ENGAGE, List.of("p:x"), "f:a", ""), r, field(), 2).reason());
        assertEquals(JointRejectReason.BAD_TARGET, a.authorize(JointOrder.atShip(2, JointSeat.PARTNER,
                JointOrderType.ESCORT, List.of("p:x"), "e:1", ""), r, field(), 4).reason());
        assertEquals(JointRejectReason.BAD_TARGET, a.authorize(JointOrder.atObjective(3, JointSeat.PARTNER,
                JointOrderType.CAPTURE, List.of("p:x"), 3), r, field(), 6).reason());
        assertEquals(JointRejectReason.OUT_OF_BOUNDS, a.authorize(JointOrder.atPoint(4, JointSeat.PARTNER,
                JointOrderType.RALLY, List.of("p:x"), 6000f, 0f), r, field(), 8).reason());
        assertEquals(JointRejectReason.BAD_TARGET, a.authorize(JointOrder.atPoint(5, JointSeat.PARTNER,
                JointOrderType.CAPTURE, List.of("p:x"), 0f, 0f), r, field(), 10).reason());
        assertTrue(a.authorize(JointOrder.atPoint(6, JointSeat.PARTNER, JointOrderType.DEFEND, List.of("p:x"), 10f,
                10f), r, field(), 12).accepted());
        assertTrue(a.authorize(JointOrder.atObjective(7, JointSeat.PARTNER, JointOrderType.DEFEND, List.of("p:x"),
                2), r, field(), 14).accepted());
    }

    @Test
    void escortTargetIsNotItsOwnEscort() {
        JointVerdict v = authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE).authorize(JointOrder.atShip(1,
                JointSeat.PARTNER, JointOrderType.ESCORT, List.of("p:x", "p:y"), "p:x", "LIGHT"), standard(), field(), 0f);
        assertTrue(v.accepted());
        assertEquals(List.of("p:y"), v.subjects());
    }

    @Test
    void ledgerChargesRefundsAndRefuses() {
        JointOrderAuthority a = authority(JointCommandMode.OWN_SHIPS, JointCpMode.MOD_LEDGER);
        JointVerdict first = a.authorize(engage(1, JointSeat.PARTNER, "p:x"), standard(), field(), 0f);
        assertEquals(1, first.cost());
        a.authorize(engage(2, JointSeat.PARTNER, "p:x"), standard(), field(), 0f);
        a.authorize(engage(3, JointSeat.PARTNER, "p:x"), standard(), field(), 0f);
        assertEquals(JointRejectReason.NO_COMMAND_POINTS,
                a.authorize(engage(4, JointSeat.PARTNER, "p:x"), standard(), field(), 2f).reason());
        a.refund(first);
        assertTrue(a.authorize(engage(5, JointSeat.PARTNER, "p:x"), standard(), field(), 2f).accepted());
        JointVerdict cancel = a.authorize(JointOrder.untargeted(6, JointSeat.PARTNER, JointOrderType.CANCEL,
                List.of("p:x"), ""), standard(), field(), 2f);
        assertTrue(cancel.accepted());
        assertEquals(0, cancel.cost());
    }

    @Test
    void fleetWideOrdersExpandToEverythingTheSeatCommands() {
        JointVerdict v = authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE).authorize(JointOrder.untargeted(1,
                JointSeat.PARTNER, JointOrderType.FULL_RETREAT, List.of(), ""), standard(), field(), 0f);
        assertTrue(v.accepted());
        assertEquals(List.of("p:x", "p:y", "p:z"), v.subjects());
    }

    @Test
    void doctrineIsNeverLimitedOrCharged() {
        JointOrderAuthority a = authority(JointCommandMode.OWN_SHIPS, JointCpMode.MOD_LEDGER);
        for (int i = 0; i < 20; i++) {
            JointVerdict v = a.authorize(JointOrder.untargeted(-1, JointSeat.DOCTRINE, JointOrderType.RETREAT,
                    List.of("f:a", "p:x"), ""), standard(), field(), 0f);
            assertTrue(v.accepted());
            assertEquals(0, v.cost());
        }
    }

    @Test
    void battleOverRefuses() {
        assertEquals(JointRejectReason.BATTLE_OVER, authority(JointCommandMode.OWN_SHIPS, JointCpMode.FREE)
                .authorize(engage(1, JointSeat.PARTNER, "p:x"), standard(),
                        new JointBattlefield(100f, 100f, 0, true), 0f).reason());
    }
}
