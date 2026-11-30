package coop.campaign;

import coop.campaign.CoopFollowJump.Command;
import coop.campaign.CoopFollowJump.Frame;
import coop.campaign.CoopFollowJump.Kind;
import coop.campaign.CoopFollowJump.Notice;
import coop.campaign.CoopFollowJump.Transit;
import coop.campaign.CoopFollowJump.Via;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Follow Partner through jump points and gates (issue #141): the decisions, without the engine. */
class CoopFollowJumpTest {

    private static final float DT = 1f / 60f;
    private static final Object SYSTEM = "system";
    private static final Object HYPER = "hyperspace";
    private static final Object OTHER = "other system";

    private static Transit jumpPoint(String label, float x, float y, boolean leads, boolean toHyper) {
        return new Transit(label, null, Via.JUMP_POINT, label, x, y, 200f, leads, toHyper, true, 5f);
    }

    /** The world one test runs in: where each fleet is, and the transits in the follower's location. */
    private static final class World {
        Object self = SYSTEM;
        float sx;
        float sy;
        Object partner = SYSTEM;
        float px = 100f;
        float py;
        boolean mouse;
        boolean busy;
        float fuel = 100f;
        List<Transit> transits = new ArrayList<>();
        int transitReads;

        Frame frame() {
            return new Frame(DT, self, sx, sy, partner, px, py, mouse, busy, self == HYPER, fuel, () -> {
                transitReads++;
                return transits;
            });
        }
    }

    private static CoopFollowJump together(World w) {
        CoopFollowJump jump = new CoopFollowJump();
        jump.reset(true);
        assertEquals(Kind.NONE, jump.step(w.frame()).kind()); // same location: the steering's job
        return jump;
    }

    @Test
    void inOneLocationItLeavesTheFleetToTheSteering() {
        World w = new World();
        CoopFollowJump jump = together(w);
        for (int i = 0; i < 100; i++) {
            Command c = jump.step(w.frame());
            assertEquals(Kind.NONE, c.kind());
            assertNull(c.notice());
        }
        assertEquals(0, w.transitReads);
    }

    @Test
    void thePartnerJumpingToHyperspaceSendsTheFollowerToTheJumpPointTheyUsed() {
        World w = new World();
        Transit near = jumpPoint("Inner jump-point", 4000f, 0f, true, true);
        Transit far = jumpPoint("Fringe jump-point", -9000f, 0f, true, true);
        w.transits.add(far);
        w.transits.add(near);
        w.px = 3950f; // the partner was last seen beside the inner jump point
        CoopFollowJump jump = together(w);

        w.partner = HYPER;
        Command c = jump.step(w.frame());
        assertEquals(Kind.STEER, c.kind());
        assertSame(near, c.transit(), "the one the partner used, not the one nearer the follower");
        assertEquals(Notice.HEADING, c.notice());

        c = jump.step(w.frame());
        assertEquals(Kind.STEER, c.kind());
        assertNull(c.notice(), "the heading notice is shown once");

        w.sx = 3900f; // in reach
        c = jump.step(w.frame());
        assertEquals(Kind.JUMP, c.kind());
        assertSame(near, c.transit());
        // Jumping: nothing more until the fleet has left.
        assertEquals(Kind.NONE, jump.step(w.frame()).kind());

        w.self = HYPER;
        assertEquals(Kind.NONE, jump.step(w.frame()).kind());
        assertFalse(jump.hopping());
    }

    @Test
    void thisPlayerJumpingAwayIsNotChasedBack() {
        World w = new World();
        w.transits.add(jumpPoint("Jump-point", 0f, 500f, true, true));
        CoopFollowJump jump = together(w);
        w.self = HYPER; // we jumped; the partner stayed
        for (int i = 0; i < 60; i++) {
            Command c = jump.step(w.frame());
            assertEquals(Kind.NONE, c.kind());
            assertNull(c.notice());
        }
        assertFalse(jump.hopping());
    }

    @Test
    void switchingOnWhileApartFollowsThePartnerButALoadDoesNot() {
        World w = new World();
        w.partner = HYPER;
        w.transits.add(jumpPoint("Jump-point", 0f, 500f, true, true));

        CoopFollowJump switchedOn = new CoopFollowJump();
        switchedOn.reset(true);
        assertEquals(Kind.STEER, switchedOn.step(w.frame()).kind());

        CoopFollowJump loaded = new CoopFollowJump(); // a fresh controller after a load
        for (int i = 0; i < 30; i++) {
            assertEquals(Kind.NONE, loaded.step(w.frame()).kind());
        }
    }

    @Test
    void theClickThatSwitchesItOnIsNotTakenAsTheHelm() {
        World w = new World();
        w.partner = HYPER;
        w.mouse = true;
        w.transits.add(jumpPoint("Jump-point", 0f, 500f, true, true));
        CoopFollowJump jump = new CoopFollowJump();
        jump.reset(true);
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
        w.mouse = false;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
        w.mouse = true; // a real click
        Command c = jump.step(w.frame());
        assertEquals(Kind.NONE, c.kind(), "the click owns the destination");
        assertEquals(Notice.CANCELLED_BY_CLICK, c.notice());
        w.mouse = false;
        for (int i = 0; i < 30; i++) {
            assertEquals(Kind.NONE, jump.step(w.frame()).kind());
        }
    }

    @Test
    void aClickCancelsTheHopUntilThePartnerJumpsAgain() {
        World w = new World();
        w.transits.add(jumpPoint("Jump-point", 0f, 2000f, true, true));
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
        w.mouse = true;
        assertEquals(Notice.CANCELLED_BY_CLICK, jump.step(w.frame()).notice());
        w.mouse = false;
        assertEquals(Kind.NONE, jump.step(w.frame()).kind());

        // The partner comes back and leaves again: followed again.
        w.partner = SYSTEM;
        assertEquals(Kind.NONE, jump.step(w.frame()).kind());
        w.partner = HYPER;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
    }

    @Test
    void notEnoughFuelWaitsWithANotice() {
        World w = new World();
        w.fuel = 2f;
        w.transits.add(jumpPoint("Jump-point", 0f, 2000f, true, true));
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        Command c = jump.step(w.frame());
        assertEquals(Kind.NONE, c.kind());
        assertEquals(Notice.NO_FUEL, c.notice());
        for (int i = 0; i < 30; i++) {
            c = jump.step(w.frame());
            assertEquals(Kind.NONE, c.kind());
            assertNull(c.notice(), "said once");
        }
    }

    @Test
    void fuelSpentOnTheWayStopsTheHopAtTheJumpPoint() {
        World w = new World();
        w.transits.add(jumpPoint("Jump-point", 0f, 2000f, true, true));
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
        w.fuel = 1f;
        w.sy = 1950f;
        Command c = jump.step(w.frame());
        assertEquals(Kind.RELEASE, c.kind());
        assertEquals(Notice.NO_FUEL, c.notice());
    }

    @Test
    void noWayThereIsANotice() {
        World w = new World();
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        Command c = jump.step(w.frame());
        assertEquals(Kind.NONE, c.kind());
        assertEquals(Notice.NO_ROUTE, c.notice());
    }

    @Test
    void anUnstableJumpPointIsPassedOverForAUsableOne() {
        World w = new World();
        Transit unstable = new Transit("u", null, Via.JUMP_POINT, "u", 100f, 0f, 200f, true, true, false, 5f);
        Transit usable = jumpPoint("ok", 5000f, 0f, true, true);
        w.transits.add(unstable);
        w.transits.add(usable);
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        assertSame(usable, jump.step(w.frame()).transit());
    }

    @Test
    void theLeaderJumpingAgainReplansToTheLatestLocation() {
        World w = new World();
        w.self = HYPER;
        w.partner = HYPER;
        Transit toSystem = jumpPoint("System jump-point", 1000f, 0f, true, false);
        w.transits.add(toSystem);
        CoopFollowJump jump = together(w);
        w.partner = SYSTEM;
        assertSame(toSystem, jump.step(w.frame()).transit());

        // Before we get there the partner moves on to another system: the hyperspace jump point
        // for that one now.
        Transit toOther = jumpPoint("Other jump-point", -800f, 0f, true, false);
        w.transits = new ArrayList<>(List.of(jumpPoint("System jump-point", 1000f, 0f, false, false), toOther));
        w.partner = OTHER;
        Command c = jump.step(w.frame());
        assertEquals(Kind.STEER, c.kind());
        assertSame(toOther, c.transit());
    }

    @Test
    void aSystemToSystemMoveGoesThroughHyperspaceAndCarriesOn() {
        World w = new World();
        Transit outward = jumpPoint("Jump-point", 0f, 1000f, false, true);
        w.transits.add(outward);
        CoopFollowJump jump = together(w);
        w.partner = OTHER; // they went on from hyperspace before we saw it
        Command c = jump.step(w.frame());
        assertSame(outward, c.transit());
        w.sy = 950f;
        assertEquals(Kind.JUMP, jump.step(w.frame()).kind());

        // In hyperspace: the partner is still in the other system, so the next leg follows.
        w.self = HYPER;
        w.sx = 0f;
        w.sy = 0f;
        Transit inward = jumpPoint("Other jump-point", 3000f, 0f, true, false);
        w.transits = new ArrayList<>(List.of(inward));
        c = jump.step(w.frame());
        assertEquals(Kind.STEER, c.kind());
        assertSame(inward, c.transit());
    }

    @Test
    void aGateThePartnerTookIsUsedWhenThisGameAllowsIt() {
        World w = new World();
        Transit gate = new Transit("gate", "far gate", Via.GATE, "Gate", 200f, 0f, 300f, true, false, true, 20f);
        w.transits.add(jumpPoint("Jump-point", 9000f, 0f, false, true));
        w.transits.add(gate);
        w.px = 210f;
        CoopFollowJump jump = together(w);
        w.partner = OTHER;
        assertSame(gate, jump.step(w.frame()).transit());
    }

    @Test
    void aLockedGateThePartnerWasSeenTakingIsANoticeNotADetour() {
        World w = new World();
        Transit gate = new Transit("gate", "far gate", Via.GATE, "Gate", 200f, 0f, 300f, true, false, false, 20f);
        w.transits.add(jumpPoint("Jump-point", 9000f, 0f, false, true));
        w.transits.add(gate);
        w.px = 210f;
        CoopFollowJump jump = together(w);
        w.partner = OTHER;
        Command c = jump.step(w.frame());
        assertEquals(Kind.NONE, c.kind());
        assertEquals(Notice.GATE_LOCKED, c.notice());
    }

    @Test
    void waitsWhileBusyAndGivesUpAJumpThatNeverHappens() {
        World w = new World();
        w.transits.add(jumpPoint("Jump-point", 0f, 100f, true, true));
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        w.busy = true;
        assertEquals(Kind.NONE, jump.step(w.frame()).kind());
        w.busy = false;
        assertEquals(Kind.JUMP, jump.step(w.frame()).kind());
        Command c = Command.NONE;
        for (int i = 0; i < (int) ((CoopFollowJump.JUMP_TIMEOUT_SECONDS + 1f) / DT) && c.notice() == null; i++) {
            c = jump.step(w.frame());
        }
        assertEquals(Notice.JUMP_FAILED, c.notice());
        for (int i = 0; i < 60; i++) {
            assertEquals(Kind.NONE, jump.step(w.frame()).kind(), "no second try at the same hop");
        }
    }

    @Test
    void thePartnerVanishingOrTheToggleGoingOffLetsGo() {
        World w = new World();
        w.transits.add(jumpPoint("Jump-point", 0f, 2000f, true, true));
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
        w.partner = null;
        assertEquals(Kind.RELEASE, jump.step(w.frame()).kind());
        assertFalse(jump.hopping());

        w.partner = OTHER;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind(), "somewhere new: followed");
        assertEquals(Kind.RELEASE, jump.stop().kind());
        assertEquals(Kind.NONE, jump.stop().kind());
    }

    @Test
    void movedAnotherWayMidHopDropsIt() {
        World w = new World();
        w.transits.add(jumpPoint("Jump-point", 0f, 2000f, true, true));
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
        w.self = OTHER; // a teleport, or the player's own jump
        assertEquals(Kind.RELEASE, jump.step(w.frame()).kind());
        assertFalse(jump.hopping());
    }

    @Test
    void togetherAgainEndsTheHop() {
        World w = new World();
        w.transits.add(jumpPoint("Jump-point", 0f, 2000f, true, true));
        CoopFollowJump jump = together(w);
        w.partner = HYPER;
        assertEquals(Kind.STEER, jump.step(w.frame()).kind());
        w.partner = SYSTEM; // they came back
        assertEquals(Kind.NONE, jump.step(w.frame()).kind());
        assertFalse(jump.hopping());
        assertTrue(w.transitReads >= 1);
    }
}
