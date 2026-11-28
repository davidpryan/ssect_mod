package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** Ship motion on the partner's tactical map between the fighting machine's snapshots. */
class JointTacticalMotionTest {

    private static final float EPS = 1e-3f;

    private final JointTacticalMotion motion = new JointTacticalMotion();

    @Test
    void aShipSeenOnceIsDrawnWhereItWasReported() {
        JointRoster.Entry ship = ship("a", 100f, 200f, 90f);
        motion.accept(snapshot("b1", 1_000L, ship), 5f);

        assertArrayEquals(new float[]{100f, 200f, 90f}, motion.shown(ship, 5.1f), EPS);
    }

    @Test
    void aMovingShipKeepsMovingBetweenSnapshots() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        JointRoster.Entry later = ship("a", 30f, 15f, 6f);
        motion.accept(snapshot("b1", 1_150L, later), 5.15f);

        // 200 su/s across, 100 su/s up, 40 degrees a second, 75 ms on from the second report.
        float[] at = motion.shown(later, 5.15f + 0.075f + JointTacticalMotion.BLEND_SECONDS);
        float ahead = 0.075f + JointTacticalMotion.BLEND_SECONDS;
        assertEquals(30f + 200f * ahead, at[0], EPS);
        assertEquals(15f + 100f * ahead, at[1], EPS);
        assertEquals(6f + 40f * ahead, at[2], EPS);
    }

    @Test
    void extrapolationStopsAtTheCapWhenSnapshotsStopComing() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        JointRoster.Entry later = ship("a", 30f, 0f, 0f);
        motion.accept(snapshot("b1", 1_150L, later), 5.15f);

        float capped = 30f + 200f * JointTacticalMotion.EXTRAPOLATE_CAP_SECONDS;
        assertEquals(capped, motion.shown(later, 5.15f + 2f)[0], EPS);
        assertEquals(capped, motion.shown(later, 5.15f + 30f)[0], EPS);
    }

    @Test
    void aPausedBattleReportsNoSpeedAndNothingDrifts() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        motion.accept(snapshot("b1", 1_150L, ship("a", 30f, 0f, 0f)), 5.15f);
        // Combat paused: the battle clock stands still, the snapshots keep coming.
        JointRoster.Entry paused = ship("a", 30f, 0f, 0f);
        motion.accept(snapshot("b1", 1_150L, paused), 5.3f);

        assertEquals(30f, motion.shown(paused, 5.3f + 1f)[0], EPS);
    }

    @Test
    void aCorrectionIsBlendedInRatherThanJumpedTo() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        motion.accept(snapshot("b1", 1_150L, ship("a", 30f, 0f, 0f)), 5.15f);
        float drawnBefore = motion.shown(ship("a", 30f, 0f, 0f), 5.3f)[0];

        // The ship braked: the next report is behind where it was being drawn.
        JointRoster.Entry braked = ship("a", 40f, 0f, 0f);
        motion.accept(snapshot("b1", 1_300L, braked), 5.3f);

        assertEquals(drawnBefore, motion.shown(braked, 5.3f)[0], EPS, "no jump when the report lands");
        float settled = motion.shown(braked, 5.3f + JointTacticalMotion.BLEND_SECONDS)[0];
        assertEquals(40f + (10f / 0.15f) * JointTacticalMotion.BLEND_SECONDS, settled, EPS,
                "and on the new report's track once the blend is over");
    }

    @Test
    void aLongJumpIsDrawnAtOnce() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        JointRoster.Entry jumped = ship("a", 5_000f, 0f, 0f);
        motion.accept(snapshot("b1", 1_150L, jumped), 5.15f);

        assertEquals(5_000f, motion.shown(jumped, 5.15f)[0], EPS);
    }

    @Test
    void turningAcrossNorthTakesTheShortWay() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 175f)), 5f);
        JointRoster.Entry turned = ship("a", 0f, 0f, -175f);
        motion.accept(snapshot("b1", 1_100L, turned), 5.1f);

        float facing = motion.shown(turned, 5.1f + JointTacticalMotion.BLEND_SECONDS)[2];
        float expected = JointTacticalMotion.wrapDegrees(-175f + 100f * JointTacticalMotion.BLEND_SECONDS);
        assertEquals(expected, facing, EPS, "10 degrees in 0.1 s is 100 a second, not 3,500 the other way");
    }

    @Test
    void aSpedUpBattleIsDrawnAtItsOwnPace() {
        // Combat at double speed: 0.3 battle seconds between reports 0.15 s apart, 100 su a battle second.
        JointRoster.Entry last = null;
        for (int i = 0; i < 20; i++) {
            last = ship("a", 30f * i, 0f, 0f);
            motion.accept(snapshot("b1", 1_000L + 300L * i, last), 5f + 0.15f * i);
        }
        float lastAt = 5f + 0.15f * 19;

        assertEquals(2f, motion.battleRate(), 0.02f);
        assertEquals(30f * 19 + 200f * 0.2f, motion.shown(last, lastAt + 0.2f)[0], 0.5f);
    }

    @Test
    void aPauseKeepsThePaceItInterrupted() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        motion.accept(snapshot("b1", 1_150L, ship("a", 30f, 0f, 0f)), 5.15f);
        for (int i = 1; i <= 20; i++) {
            motion.accept(snapshot("b1", 1_150L, ship("a", 30f, 0f, 0f)), 5.15f + 0.15f * i);
        }
        // Unpaused: the first moving report is drawn at full speed straight away.
        JointRoster.Entry moving = ship("a", 60f, 0f, 0f);
        motion.accept(snapshot("b1", 1_300L, moving), 5.15f + 0.15f * 21);

        assertEquals(1f, motion.battleRate(), EPS);
        assertEquals(60f + 200f * 0.2f, motion.shown(moving, 5.15f + 0.15f * 21 + 0.2f)[0], 0.5f);
    }

    @Test
    void aBurstOfSnapshotsAfterAStallSaysNothingAboutPace() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        // Three reports held up by the link land in one frame.
        motion.accept(snapshot("b1", 1_150L, ship("a", 30f, 0f, 0f)), 5.45f);
        motion.accept(snapshot("b1", 1_300L, ship("a", 60f, 0f, 0f)), 5.45f);
        JointRoster.Entry last = ship("a", 90f, 0f, 0f);
        motion.accept(snapshot("b1", 1_450L, last), 5.45f);

        assertEquals(1f + (0.15f / 0.45f - 1f) * JointTacticalMotion.RATE_SMOOTHING, motion.battleRate(), EPS,
                "only the first, honest gap counts");
    }

    @Test
    void aNewBattleStartsEveryShipFromRest() {
        motion.accept(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        motion.accept(snapshot("b1", 1_150L, ship("a", 30f, 0f, 0f)), 5.15f);
        JointRoster.Entry fresh = ship("a", 500f, 0f, 0f);
        motion.accept(snapshot("b2", 200L, fresh), 5.3f);

        assertArrayEquals(new float[]{500f, 0f, 0f}, motion.shown(fresh, 6f), EPS);
    }

    @Test
    void theMapPicksAShipWhereItIsDrawn() {
        JointTacticalMapModel model = new JointTacticalMapModel(JointSeat.PARTNER, JointCommandMode.CO_ADMIRALS,
                () -> 1L);
        model.setViewport(1000f, 1000f);
        model.offerSnapshot(snapshot("b1", 1_000L, ship("a", 0f, 0f, 0f)), 5f);
        model.offerSnapshot(snapshot("b1", 1_150L, ship("a", 300f, 0f, 0f)), 5.15f);
        model.tick(5.15f + 0.3f);

        float[] drawn = model.shown(model.snapshot().ships().get(0));
        float[] onScreen = model.worldToScreen(drawn[0], drawn[1]);
        float[] reported = model.worldToScreen(300f, 0f);

        assertSame(model.snapshot().ships().get(0), model.pickShip(onScreen[0], onScreen[1]));
        assertEquals(300f + 2000f * JointTacticalMotion.EXTRAPOLATE_CAP_SECONDS, drawn[0], EPS);
        assertEquals(null, model.pickShip(reported[0], reported[1]),
                "the stale report is no longer where the ship is drawn");
    }

    private static JointRoster.Entry ship(String key, float x, float y, float facing) {
        return new JointRoster.Entry(key, JointShipOwner.PARTNER_FLEET, true, 2, false, true, false, false,
                x, y, facing, 1f, 0.7f, 0f, "Ship " + key, "");
    }

    private static JointTacticalSnapshot snapshot(String battleId, long elapsedMillis, JointRoster.Entry... ships) {
        return new JointTacticalSnapshot(battleId, elapsedMillis, elapsedMillis, 20_000f, 20_000f, 5, 5,
                List.of(ships), List.of());
    }
}
