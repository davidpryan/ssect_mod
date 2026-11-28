package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.joint.JointShipOwner.ENEMY;
import static coop.joint.JointShipOwner.FIGHTER_FLEET;
import static coop.joint.JointShipOwner.PARTNER_FLEET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointWingmanTest {

    private static JointRoster roster() {
        return JointRoster.of(List.of(
                JointTestShips.piloted("p:me", PARTNER_FLEET, 0f, 0f),
                JointTestShips.ship("p:near", PARTNER_FLEET, 50f, 0f),
                JointTestShips.ship("p:mid", PARTNER_FLEET, 300f, 0f),
                JointTestShips.ship("p:far", PARTNER_FLEET, 900f, 0f),
                JointTestShips.hurt("p:hurt", PARTNER_FLEET, 0.3f, 0.6f),
                JointTestShips.ship("f:host", FIGHTER_FLEET, 10f, 10f),
                JointTestShips.ship("e:1", ENEMY, 0f, 2000f)));
    }

    private static JointWingman.Context ctx(String target) {
        return new JointWingman.Context(JointSeat.PARTNER, roster(), "p:me", target,
                List.of(new float[]{5000f, 0f}, new float[]{100f, 100f}), JointDoctrine.NONE, "");
    }

    @Test
    void escortTakesTheNearestThreeOwnWingmen() {
        JointOrder o = JointWingman.build(JointWingman.Action.ESCORT_ME, ctx(null), -1).order();
        assertEquals(JointOrderType.ESCORT, o.type());
        assertEquals("p:me", o.targetRef());
        assertEquals("HEAVY", o.arg());
        assertEquals(3, o.subjects().size());
        assertTrue(o.subjects().containsAll(List.of("p:near", "p:hurt", "p:mid")));
    }

    @Test
    void engageNeedsAnEnemyTarget() {
        assertNull(JointWingman.build(JointWingman.Action.ENGAGE_MY_TARGET, ctx(null), -1).order());
        assertNull(JointWingman.build(JointWingman.Action.ENGAGE_MY_TARGET, ctx("f:host"), -1).order());
        JointOrder o = JointWingman.build(JointWingman.Action.ENGAGE_MY_TARGET, ctx("e:1"), -1).order();
        assertEquals("e:1", o.targetRef());
        assertEquals(4, o.subjects().size());
        assertTrue(o.subjects().stream().allMatch(k -> k.startsWith("p:")));
    }

    @Test
    void rallyAndDefendUseMyPosition() {
        JointOrder rally = JointWingman.build(JointWingman.Action.RALLY_ON_ME, ctx(null), -1).order();
        assertEquals(JointTargetKind.POINT, rally.targetKind());
        assertEquals(0f, rally.x());
        JointOrder defend = JointWingman.build(JointWingman.Action.DEFEND_NEAREST_OBJECTIVE, ctx(null), -1).order();
        assertEquals(1, defend.objectiveIndex());
    }

    @Test
    void retreatDamagedUsesTheDoctrineLineOrHalfHull() {
        JointOrder o = JointWingman.build(JointWingman.Action.RETREAT_DAMAGED, ctx(null), -1).order();
        assertEquals(List.of("p:hurt"), o.subjects());
        JointWingman.Context strict = new JointWingman.Context(JointSeat.PARTNER, roster(), "p:me", null, List.of(),
                new JointDoctrine(0.2f, 0f, "", true, true), "");
        assertNull(JointWingman.build(JointWingman.Action.RETREAT_DAMAGED, strict, -1).order());
    }

    @Test
    void stanceCycles() {
        JointOrder o = JointWingman.build(JointWingman.Action.CYCLE_STANCE, ctx(null), -1).order();
        assertEquals("steady", o.arg());
        JointWingman.Context aggressive = new JointWingman.Context(JointSeat.PARTNER, roster(), "p:me", null,
                List.of(), JointDoctrine.NONE, "cautious");
        assertEquals("", JointWingman.build(JointWingman.Action.CYCLE_STANCE, aggressive, -1).order().arg());
    }

    @Test
    void noWingmenNoOrder() {
        JointRoster alone = JointRoster.of(List.of(JointTestShips.piloted("p:me", PARTNER_FLEET, 0f, 0f)));
        JointWingman.Outcome out = JointWingman.build(JointWingman.Action.ESCORT_ME,
                new JointWingman.Context(JointSeat.PARTNER, alone, "p:me", null, List.of(), null, ""), -1);
        assertNull(out.order());
        assertEquals("No wingmen to command", out.message());
    }

    @Test
    void flyingNothingMeansNoEscort() {
        JointWingman.Context none = new JointWingman.Context(JointSeat.PARTNER, roster(), null, null, List.of(),
                JointDoctrine.NONE, "");
        assertNull(JointWingman.build(JointWingman.Action.ESCORT_ME, none, -1).order());
        assertEquals(4, JointWingman.build(JointWingman.Action.CANCEL_ALL, none, -1).order().subjects().size());
    }

    @Test
    void theFightersHotkeysOrderThePartnersShipsNotTheirOwn() {
        JointRoster withOwn = JointRoster.of(List.of(
                JointTestShips.piloted("f:host", FIGHTER_FLEET, 10f, 10f),
                JointTestShips.ship("f:own", FIGHTER_FLEET, 20f, 20f),
                JointTestShips.piloted("p:me", PARTNER_FLEET, 0f, 0f),
                JointTestShips.ship("p:near", PARTNER_FLEET, 50f, 0f),
                JointTestShips.ship("p:mid", PARTNER_FLEET, 300f, 0f),
                JointTestShips.ship("p:far", PARTNER_FLEET, 900f, 0f)));
        assertEquals(List.of("p:near", "p:mid", "p:far"),
                withOwn.wingmenOf(JointSeat.FIGHTER).stream().map(JointRoster.Entry::key).toList(),
                "the fighter's own ships are in the war room already");
        JointOrder o = JointWingman.build(JointWingman.Action.ESCORT_ME, new JointWingman.Context(JointSeat.FIGHTER,
                withOwn, "f:host", null, List.of(), JointDoctrine.NONE, ""), -1).order();
        assertEquals("f:host", o.targetRef());
        assertEquals(3, o.subjects().size());
        assertTrue(o.subjects().containsAll(List.of("p:near", "p:mid", "p:far")), "no fighter ship: " + o.subjects());
        assertEquals(List.of("p:near", "p:mid", "p:far"),
                withOwn.wingmenOf(JointSeat.PARTNER).stream().map(JointRoster.Entry::key).toList(),
                "the partner still orders only their own fleet");
    }
}
