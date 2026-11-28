package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static coop.joint.JointShipOwner.ENEMY;
import static coop.joint.JointShipOwner.PARTNER_FLEET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointTacticalSnapshotTest {

    private static JointTacticalSnapshot snapshot(List<JointRoster.Entry> ships) {
        return new JointTacticalSnapshot("b1", 3L, 12_500L, 12000f, 9000f, 5, -1, ships,
                List.of(new JointTacticalSnapshot.Objective(0, -100f, 200f, 0, "nav_buoy")));
    }

    @Test
    void roundTripsShipsAndObjectives() {
        JointRoster.Entry ship = new JointRoster.Entry("p:a|1", PARTNER_FLEET, true, JointRoster.DESTROYER, false,
                true, true, true, 101.4f, -55.6f, 270.2f, 0.42f, 0.66f, 0.13f, "ISS Name|With Pipe", "ENGAGE");
        JointTacticalSnapshot back = JointTacticalSnapshot.decode(snapshot(List.of(ship)).encode(0));
        assertEquals("b1", back.battleId());
        assertEquals(3L, back.seq());
        assertEquals(5, back.cpFighter());
        assertEquals(-1, back.cpPartner());
        JointRoster.Entry got = back.ships().get(0);
        assertEquals("p:a|1", got.key());
        assertEquals(PARTNER_FLEET, got.owner());
        assertTrue(got.allyManager() && got.retreating() && got.piloted() && got.alive() && !got.station());
        assertEquals(101f, got.x());
        assertEquals(-56f, got.y());
        assertEquals(0.42f, got.hullLevel(), 0.001f);
        assertEquals(0.66f, got.cr(), 0.001f);
        assertEquals(0.13f, got.flux(), 0.001f);
        assertEquals("ISS Name|With Pipe", got.name());
        assertEquals("ENGAGE", got.assignment());
        assertEquals("nav_buoy", back.objectives().get(0).type());
    }

    @Test
    void budgetDropsEnemyNamesThenSmallestEnemiesButNeverFriendlies() {
        List<JointRoster.Entry> ships = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            ships.add(JointTestShips.sized("p:" + i, PARTNER_FLEET, 2, "Partner ship number " + i));
        }
        for (int i = 0; i < 60; i++) {
            ships.add(JointTestShips.sized("e:" + i, ENEMY, i < 10 ? 4 : 1, "A long enemy ship name " + i));
        }
        String full = snapshot(ships).encode(1_000_000);
        String tight = snapshot(ships).encode(full.length() - 200);
        JointTacticalSnapshot back = JointTacticalSnapshot.decode(tight);
        assertEquals(90, back.ships().size());
        assertTrue(back.ships().stream().filter(e -> e.owner() == ENEMY).allMatch(e -> e.name().isEmpty()));
        String tiny = snapshot(ships).encode(3000);
        JointTacticalSnapshot small = JointTacticalSnapshot.decode(tiny);
        assertTrue(tiny.length() <= 3000);
        assertEquals(30, small.ships().stream().filter(e -> e.owner() == PARTNER_FLEET).count());
        long capitals = small.ships().stream().filter(e -> e.owner() == ENEMY && e.hullSize() == 4).count();
        long frigates = small.ships().stream().filter(e -> e.owner() == ENEMY && e.hullSize() == 1).count();
        assertTrue(frigates < 50, "some small enemies dropped");
        assertTrue(frigates == 0 || capitals == 10, "capitals go before frigates");
    }

    @Test
    void foggedKeepsEveryFriendlyAndOnlyVisibleEnemies() {
        List<JointRoster.Entry> all = List.of(
                JointTestShips.ship("f:a", JointShipOwner.FIGHTER_FLEET),
                JointTestShips.ship("p:x", JointShipOwner.PARTNER_FLEET),
                JointTestShips.ship("n:npc", JointShipOwner.NPC_ALLY),
                JointTestShips.ship("e:seen", JointShipOwner.ENEMY),
                JointTestShips.ship("e:hidden", JointShipOwner.ENEMY));
        List<JointRoster.Entry> shown = JointTacticalSnapshot.fogged(all, e -> e.key().equals("e:seen"));
        assertEquals(List.of("f:a", "p:x", "n:npc", "e:seen"), shown.stream().map(JointRoster.Entry::key).toList());
        assertEquals(5, JointTacticalSnapshot.fogged(all, null).size());
        assertTrue(JointTacticalSnapshot.fogged(null, e -> true).isEmpty());
    }

    @Test
    void latestWins() {
        JointTacticalSnapshot current = snapshot(List.of());
        assertTrue(JointTacticalSnapshot.isNewer("b1", 4L, current));
        assertFalse(JointTacticalSnapshot.isNewer("b1", 3L, current));
        assertTrue(JointTacticalSnapshot.isNewer("b2", 1L, current));
        assertTrue(JointTacticalSnapshot.isNewer("b1", 0L, null));
    }

    @Test
    void badInputIsNullOrSkipped() {
        assertNull(JointTacticalSnapshot.decode(null));
        assertNull(JointTacticalSnapshot.decode("S|x"));
        JointTacticalSnapshot partial = JointTacticalSnapshot.decode("H|b|1|0|100|100|0|0\nS|bad\nQ|unknown|token");
        assertEquals(0, partial.ships().size());
    }
}
