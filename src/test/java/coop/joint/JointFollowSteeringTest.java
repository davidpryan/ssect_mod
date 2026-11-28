package coop.joint;

import org.junit.jupiter.api.Test;

import static coop.joint.JointFollowSteering.Kind.COURSE_TO_PARTNER;
import static coop.joint.JointFollowSteering.Kind.MOVE;
import static coop.joint.JointFollowSteering.Kind.NONE;
import static coop.joint.JointFollowSteering.Kind.PAUSED_BY_PLAYER;
import static org.junit.jupiter.api.Assertions.assertEquals;

class JointFollowSteeringTest {

    private static JointFollowSteering.Input in(float ownX, float moveX, float partnerX, float vx, boolean same,
                                                boolean steering, float now) {
        return new JointFollowSteering.Input(ownX, 0f, moveX, 0f, partnerX, 0f, vx, 0f, same, steering, now);
    }

    @Test
    void idleUntilStarted() {
        JointFollowSteering f = JointFollowSteering.withDefaults();
        assertEquals(NONE, f.step(in(0f, 0f, 1000f, 0f, true, false, 0f)).kind());
    }

    @Test
    void stationIsBehindThePartnerAndNotReissuedForSmallMoves() {
        JointFollowSteering f = new JointFollowSteering(250f, 60f, 1f, 6f);
        f.start();
        JointFollowSteering.Command first = f.step(in(0f, 0f, 1000f, 100f, true, false, 0f));
        assertEquals(MOVE, first.kind());
        assertEquals(1000f - 250f + 100f, first.x(), 0.01f);
        assertEquals(NONE, f.step(in(100f, first.x(), 1030f, 100f, true, false, 0.1f)).kind());
        JointFollowSteering.Command again = f.step(in(200f, first.x(), 1200f, 100f, true, false, 0.2f));
        assertEquals(MOVE, again.kind());
    }

    @Test
    void alreadyOnStationDoesNothing() {
        JointFollowSteering f = new JointFollowSteering(250f, 60f, 0f, 6f);
        f.start();
        // partner stopped, heading defaults to +y, so station is 250 below them
        JointFollowSteering.Input input = new JointFollowSteering.Input(0f, -250f, 0f, -250f, 0f, 0f, 0f, 0f, true,
                false, 0f);
        assertEquals(NONE, f.step(input).kind());
    }

    @Test
    void thePlayerAlwaysWinsThenFollowingResumes() {
        JointFollowSteering f = new JointFollowSteering(250f, 60f, 1f, 6f);
        f.start();
        JointFollowSteering.Command first = f.step(in(0f, 0f, 1000f, 100f, true, false, 0f));
        assertEquals(PAUSED_BY_PLAYER, f.step(in(0f, -500f, 1000f, 100f, true, false, 1f)).kind());
        assertEquals(NONE, f.step(in(0f, -500f, 1500f, 100f, true, false, 3f)).kind());
        assertEquals(MOVE, f.step(in(0f, -500f, 1500f, 100f, true, false, 7.5f)).kind());
        assertEquals(PAUSED_BY_PLAYER, f.step(in(0f, -500f, 1500f, 100f, true, true, 8f)).kind());
        assertEquals(first.kind(), MOVE);
    }

    @Test
    void anotherLocationLaysInOneCourse() {
        JointFollowSteering f = JointFollowSteering.withDefaults();
        f.start();
        assertEquals(COURSE_TO_PARTNER, f.step(in(0f, 0f, 1000f, 0f, false, false, 0f)).kind());
        assertEquals(NONE, f.step(in(0f, 0f, 1000f, 0f, false, false, 1f)).kind());
        assertEquals(MOVE, f.step(in(0f, 0f, 1000f, 0f, true, false, 2f)).kind());
        f.stop();
        assertEquals(NONE, f.step(in(0f, 0f, 5000f, 0f, true, false, 3f)).kind());
    }
}
