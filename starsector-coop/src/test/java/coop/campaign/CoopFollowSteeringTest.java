package coop.campaign;

import coop.campaign.CoopFollowSteering.Command;
import coop.campaign.CoopFollowSteering.Frame;
import coop.campaign.CoopFollowSteering.Kind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Follow Partner against a small fleet-motion model. The model fleet heads for the override point
 * when one is set this frame and for its own move destination otherwise, at a speed that falls off
 * as it nears the point (a fleet braking into its destination), with bounded acceleration. Two
 * braking curves stand in for the engine's real one, which the API does not document: {@code sqrt}
 * (constant deceleration) and {@code linear} (speed proportional to distance).
 */
class CoopFollowSteeringTest {

    private static final float DT = 1f / 60f;
    private static final Object HERE = new Object();
    private static final Object ELSEWHERE = new Object();
    private static final float RING = CoopFollowPartner.CLOSE_ENOUGH;
    private static final float TRAIL = CoopFollowSteering.trail(RING);

    /** The follower: a fleet heading for a point. */
    static final class ModelFleet {
        float x, y, vx, vy;
        float destX, destY; // its own move destination (the player's last click)
        final float maxSpeed;
        final float accel;
        final boolean linear;

        ModelFleet(float x, float y, float maxSpeed, float accel, boolean linear) {
            this.x = x;
            this.y = y;
            this.destX = x;
            this.destY = y;
            this.maxSpeed = maxSpeed;
            this.accel = accel;
            this.linear = linear;
        }

        void advance(Command command) {
            float tx = destX;
            float ty = destY;
            if (command.kind() == Kind.STEER) {
                tx = command.x();
                ty = command.y();
            } else if (command.kind() == Kind.RELEASE) {
                destX = command.x();
                destY = command.y();
                tx = destX;
                ty = destY;
            }
            float dx = tx - x;
            float dy = ty - y;
            float d = (float) Math.hypot(dx, dy);
            float want = d < 0.5f ? 0f
                    : Math.min(maxSpeed, linear ? 0.5f * d : (float) Math.sqrt(2f * accel * d));
            float wx = d < 0.5f ? 0f : dx / d * want;
            float wy = d < 0.5f ? 0f : dy / d * want;
            float ex = wx - vx;
            float ey = wy - vy;
            float e = (float) Math.hypot(ex, ey);
            float maxDv = accel * DT;
            if (e > maxDv) {
                ex *= maxDv / e;
                ey *= maxDv / e;
            }
            vx += ex;
            vy += ey;
            x += vx * DT;
            y += vy * DT;
        }

        float speed() {
            return (float) Math.hypot(vx, vy);
        }
    }

    /** What happened in one simulated run. */
    static final class Run {
        final List<Command> commands = new ArrayList<>();
        final List<Float> followerSpeed = new ArrayList<>();
        final List<Float> distance = new ArrayList<>();
        final List<Float> behind = new ArrayList<>();
        float px, py;

        /** Switches between steered and not steered. */
        int toggles(int from, int to) {
            int n = 0;
            for (int i = Math.max(1, from); i < to; i++) {
                boolean a = commands.get(i - 1).kind() == Kind.STEER;
                boolean b = commands.get(i).kind() == Kind.STEER;
                if (a != b) {
                    n++;
                }
            }
            return n;
        }

        float min(List<Float> list, int from, int to) {
            float m = Float.MAX_VALUE;
            for (int i = from; i < to; i++) {
                m = Math.min(m, list.get(i));
            }
            return m;
        }

        float max(List<Float> list, int from, int to) {
            float m = -Float.MAX_VALUE;
            for (int i = from; i < to; i++) {
                m = Math.max(m, list.get(i));
            }
            return m;
        }

        long count(Kind kind) {
            return commands.stream().filter(c -> c.kind() == kind).count();
        }
    }

    /** A partner path: velocity at time t. */
    interface Path {
        float[] velocity(float t);
    }

    interface Mouse {
        boolean down(float t);
    }

    /** Velocity the follower reads off the partner's mirror at time t (may differ from the true one). */
    interface Reading {
        float[] read(float t, float[] trueVelocity, int frame);
    }

    private static Run simulate(CoopFollowSteering steering, ModelFleet follower, float startPx,
                                float startPy, Path path, float seconds, Mouse mouse, Reading reading) {
        Run run = new Run();
        run.px = startPx;
        run.py = startPy;
        int frames = Math.round(seconds / DT);
        for (int i = 0; i < frames; i++) {
            float t = i * DT;
            float[] v = path.velocity(t);
            run.px += v[0] * DT;
            run.py += v[1] * DT;
            float[] seen = reading == null ? v : reading.read(t, v, i);
            Command c = steering.step(new Frame(DT, HERE, follower.x, follower.y, follower.vx, follower.vy,
                    follower.accel, run.px, run.py, seen[0], seen[1], RING, mouse != null && mouse.down(t)));
            run.commands.add(c);
            follower.advance(c);
            run.followerSpeed.add(follower.speed());
            float dx = run.px - follower.x;
            float dy = run.py - follower.y;
            run.distance.add((float) Math.hypot(dx, dy));
            float sp = (float) Math.hypot(v[0], v[1]);
            run.behind.add(sp > 1e-3f ? (dx * v[0] + dy * v[1]) / sp : (float) Math.hypot(dx, dy));
        }
        return run;
    }

    private static Path straight(float speed) {
        return t -> new float[] {speed, 0f};
    }

    private static int frame(float seconds) {
        return Math.round(seconds / DT);
    }

    // ---- a moving partner -------------------------------------------------------------------------

    @Test
    void behindAMovingPartnerItKeepsSteeringAndHoldsAnEvenPace() {
        for (boolean linear : new boolean[] {false, true}) {
            ModelFleet follower = new ModelFleet(-400f, 0f, 160f, 50f, linear);
            Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, straight(100f), 120f, null, null);
            int settled = frame(60f);
            int end = frame(120f);
            String model = linear ? "linear" : "sqrt";
            assertEquals(0, run.toggles(settled, end), model + ": never let go while the partner moves");
            assertTrue(run.max(run.followerSpeed, settled, end) - run.min(run.followerSpeed, settled, end) < 2f,
                    model + ": an even pace, no surging");
            assertTrue(Math.abs(run.min(run.behind, frame(110f), end) - TRAIL) < 0.15f * TRAIL
                            && Math.abs(run.max(run.behind, frame(110f), end) - TRAIL) < 0.15f * TRAIL,
                    model + ": settles about " + TRAIL + " behind, got "
                            + run.min(run.behind, frame(110f), end) + ".." + run.max(run.behind, frame(110f), end));
        }
    }

    @Test
    void theOldRingRuleSurgedInTheSameModel() {
        // The rule this class replaced, inline: steer at a point 120 short of the partner while farther
        // than the ring, let go inside it. Pins the diagnosis: in the same model it flips many times a
        // minute and the pace swings, which the test above rules out for the new controller.
        ModelFleet follower = new ModelFleet(-400f, 0f, 160f, 50f, false);
        float px = 0f;
        int flips = 0;
        boolean was = false;
        float lo = Float.MAX_VALUE;
        float hi = 0f;
        for (int i = 0; i < frame(120f); i++) {
            px += 100f * DT;
            float dx = px - follower.x;
            float dy = -follower.y;
            float d = (float) Math.hypot(dx, dy);
            boolean steer = d > RING;
            Command c = steer
                    ? new Command(Kind.STEER, follower.x + dx * (d - 120f) / d, follower.y + dy * (d - 120f) / d)
                    : Command.NONE;
            follower.advance(c);
            if (i >= frame(60f)) {
                if (steer != was) {
                    flips++;
                }
                lo = Math.min(lo, follower.speed());
                hi = Math.max(hi, follower.speed());
            }
            was = steer;
        }
        assertTrue(flips > 10, "old rule flips " + flips);
        assertTrue(hi - lo > 20f, "old rule pace swings " + lo + ".." + hi);
    }

    @Test
    void aFollowerThatCannotKeepUpStillTrailsSmoothly() {
        ModelFleet follower = new ModelFleet(-200f, 0f, 80f, 40f, false);
        Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, straight(100f), 60f, null, null);
        assertEquals(0, run.toggles(frame(5f), frame(60f)));
        assertEquals(80f, run.min(run.followerSpeed, frame(10f), frame(60f)), 0.5f);
    }

    @Test
    void aLateOrMissingPartnerSampleDoesNotDropTheFollow() {
        // A starved mirror holds its velocity briefly, decays it to zero and parks until samples come
        // back. Model the worst of that: the partner reads as stopped for 0.3 s every 3 s.
        Reading starved = (t, v, i) -> (i % 180) < 18 ? new float[] {0f, 0f} : v;
        ModelFleet follower = new ModelFleet(-400f, 0f, 160f, 50f, false);
        Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, straight(100f), 60f, null, starved);
        assertEquals(0, run.count(Kind.RELEASE));
        assertEquals(0, run.toggles(frame(1f), frame(60f)));
        assertTrue(worstAimStep(run, frame(30f), frame(60f)) < 8f,
                "the aim does not lurch with each late sample: " + worstAimStep(run, frame(30f), frame(60f)));
        assertTrue(run.min(run.followerSpeed, frame(30f), frame(60f)) > 70f,
                "and the follower eases off rather than stopping: "
                        + run.min(run.followerSpeed, frame(30f), frame(60f)));
    }

    /** The largest move of the aim point between two steered frames. */
    private static float worstAimStep(Run run, int from, int to) {
        float worst = 0f;
        for (int i = Math.max(1, from); i < to; i++) {
            Command a = run.commands.get(i - 1);
            Command b = run.commands.get(i);
            if (a.kind() == Kind.STEER && b.kind() == Kind.STEER) {
                worst = Math.max(worst, (float) Math.hypot(b.x() - a.x(), b.y() - a.y()));
            }
        }
        return worst;
    }

    @Test
    void aSlowingPartnerStaysMovingUntilBelowTheStopSpeed() {
        // 30 su/s, then 9 su/s: between the stop and start speeds, so still "moving".
        Path path = t -> new float[] {t < 20f ? 30f : 9f, 0f};
        CoopFollowSteering steering = new CoopFollowSteering();
        ModelFleet follower = new ModelFleet(-150f, 0f, 160f, 50f, false);
        Run run = simulate(steering, follower, 0f, 0f, path, 60f, null, null);
        assertTrue(steering.partnerMoving());
        assertEquals(0, run.count(Kind.RELEASE));
        assertEquals(0, run.toggles(frame(25f), frame(60f)));
    }

    @Test
    void theStationSwingsAroundAPartnerWhoTurnsBackInsteadOfJumping() {
        // The partner brakes and comes back at 50 su/s^2, as a fleet does (it cannot reverse instantly).
        Path path = t -> new float[] {t < 30f ? 100f : Math.max(-100f, 100f - 50f * (t - 30f)), 0f};
        ModelFleet follower = new ModelFleet(-400f, 0f, 160f, 50f, false);
        Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, path, 45f, null, null);
        float worst = worstAimStep(run, frame(25f), frame(45f));
        // Partner moves under 2 su a frame; a 90-degree-a-second swing of the station moves it a few
        // su a frame. A snap to the far side would be about 2 x trail.
        assertTrue(worst < 12f, "aim moved " + worst + " su in one frame");
        assertEquals(0, run.toggles(frame(25f), frame(45f)));
    }

    // ---- a stopped partner ------------------------------------------------------------------------

    @Test
    void whenThePartnerStopsTheFollowerComesToRestOnceAndIsLetGo() {
        Path path = t -> new float[] {t < 40f ? 100f : 0f, 0f};
        ModelFleet follower = new ModelFleet(-400f, 0f, 160f, 50f, false);
        CoopFollowSteering steering = new CoopFollowSteering();
        Run run = simulate(steering, follower, 0f, 0f, path, 70f, null, null);
        assertEquals(1, run.count(Kind.RELEASE), "let go exactly once");
        assertEquals(1, run.toggles(frame(30f), frame(70f)));
        assertFalse(steering.engaged());
        float rest = run.distance.get(frame(70f) - 1);
        assertTrue(rest > TRAIL * 0.6f && rest < RING, "rests " + rest + " from the partner");
        assertTrue(follower.speed() < 1f, "and has stopped");
        // The release hands the fleet its last aim point, not its old click at the start.
        assertTrue(follower.destX > 3000f, "own destination moved to the release point");
    }

    @Test
    void besideAStoppedPartnerInsideTheRingNothingIsSteered() {
        ModelFleet follower = new ModelFleet(-200f, 0f, 160f, 50f, false);
        Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, straight(0f), 10f, null, null);
        assertEquals(run.commands.size(), run.count(Kind.NONE));
    }

    @Test
    void aPartnerWhoSetsOffFromBesideYouIsFollowedFromYourSide() {
        // Parked 200 north of the partner (inside the ring), then the partner heads east.
        Path path = t -> new float[] {t < 5f ? 0f : 100f, 0f};
        ModelFleet follower = new ModelFleet(0f, 200f, 160f, 50f, false);
        Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, path, 8f, null, null);
        for (int i = 0; i < frame(5f); i++) {
            assertEquals(Kind.NONE, run.commands.get(i).kind(), "left alone while the partner is parked");
        }
        int first = -1;
        for (int i = frame(5f); i < run.commands.size(); i++) {
            if (run.commands.get(i).kind() == Kind.STEER) {
                first = i;
                break;
            }
        }
        assertTrue(first > 0 && first < frame(6f), "picks up within a second of the partner moving off");
        assertTrue(run.commands.get(first).y() > 0f,
                "the station starts on our side and swings round, not on the far side of the partner");
        assertEquals(0, run.toggles(first + 1, run.commands.size()));
    }

    @Test
    void outsideTheRingOfAStoppedPartnerItClosesInOnItsOwnSideAndLetsGo() {
        ModelFleet follower = new ModelFleet(0f, -1000f, 160f, 50f, false);
        Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, straight(0f), 30f, null, null);
        Command first = run.commands.get(0);
        assertEquals(Kind.STEER, first.kind());
        assertEquals(0f, first.x(), 0.01f);
        assertEquals(-TRAIL, first.y(), 0.01f); // on the line, short of the partner, on our side
        assertEquals(1, run.count(Kind.RELEASE));
        float rest = run.distance.get(run.distance.size() - 1);
        assertTrue(rest <= RING && rest > TRAIL * 0.6f, "rests " + rest + " away");
    }

    // ---- the player -------------------------------------------------------------------------------

    @Test
    void aClickInsideTheRingHandsOverTheHelmUntilThePlayerLeavesIt() {
        CoopFollowSteering steering = new CoopFollowSteering();
        ModelFleet follower = new ModelFleet(-400f, 0f, 160f, 50f, false);
        // Settle behind a moving partner, click once at 30 s, then the player stops their own fleet.
        Mouse click = t -> t >= 30f && t < 30.1f;
        Run run = simulate(steering, follower, 0f, 0f, straight(100f), 30.2f, click, null);
        assertEquals(Kind.NONE, run.commands.get(run.commands.size() - 1).kind());
        follower.destX = follower.x; // the click: "stop here"
        follower.destY = follower.y;
        float px = run.px;
        float firstSteerAt = -1f;
        for (int i = 0; i < frame(20f); i++) {
            px += 100f * DT;
            Command c = steering.step(new Frame(DT, HERE, follower.x, follower.y, follower.vx, follower.vy,
                    follower.accel, px, 0f, 100f, 0f, RING, false));
            if (c.kind() == Kind.STEER && firstSteerAt < 0f) {
                firstSteerAt = (float) Math.hypot(px - follower.x, follower.y);
            }
            follower.advance(c);
        }
        assertTrue(firstSteerAt > RING,
                "following picks up only once the partner has pulled out of the ring, at " + firstSteerAt);
    }

    @Test
    void aClickFarOutsideTheRingPausesForTheYieldOnly() {
        CoopFollowSteering steering = new CoopFollowSteering();
        Frame far = new Frame(DT, HERE, -2000f, 0f, 0f, 0f, 50f, 0f, 0f, 0f, 0f, RING, false);
        steering.step(far);
        Frame click = new Frame(DT, HERE, -2000f, 0f, 0f, 0f, 50f, 0f, 0f, 0f, 0f, RING, true);
        assertEquals(Kind.NONE, steering.step(click).kind());
        int quiet = 0;
        Command c;
        do {
            c = steering.step(far);
            quiet++;
        } while (c.kind() == Kind.NONE && quiet < 1000);
        assertEquals(Kind.STEER, c.kind());
        assertEquals(CoopFollowPartner.YIELD_AFTER_CLICK, quiet * DT, 2 * DT);
    }

    @Test
    void theClickThatSwitchesFollowOnIsNotTakenAsThePlayerSteering() {
        CoopFollowSteering steering = new CoopFollowSteering();
        steering.reset(); // the toggle's activation
        Frame held = new Frame(DT, HERE, -150f, 0f, 0f, 0f, 50f, 0f, 0f, 100f, 0f, RING, true);
        Command c = steering.step(held);
        assertEquals(Kind.STEER, c.kind(), "follows straight away behind a moving partner");
        Frame up = new Frame(DT, HERE, -150f, 0f, 0f, 0f, 50f, 0f, 0f, 100f, 0f, RING, false);
        steering.step(up);
        assertEquals(Kind.NONE, steering.step(held).kind(), "a later click does take the helm");
    }

    @Test
    void aClickNeverSetsTheFleetsDestination() {
        CoopFollowSteering steering = new CoopFollowSteering();
        steering.step(new Frame(DT, HERE, -400f, 0f, 0f, 0f, 50f, 0f, 0f, 100f, 0f, RING, false));
        assertTrue(steering.engaged());
        Command c = steering.step(new Frame(DT, HERE, -400f, 0f, 0f, 0f, 50f, 0f, 0f, 100f, 0f, RING, true));
        assertEquals(Kind.NONE, c.kind());
        assertFalse(steering.engaged());
        assertEquals(Kind.NONE, steering.stop(HERE).kind(), "and switching off afterwards leaves the click alone");
    }

    // ---- letting go -------------------------------------------------------------------------------

    @Test
    void switchingOffMidFollowLeavesTheFleetHeadingForItsLastAim() {
        CoopFollowSteering steering = new CoopFollowSteering();
        Command steer = steering.step(new Frame(DT, HERE, -400f, 0f, 0f, 0f, 50f, 0f, 0f, 100f, 0f, RING, false));
        assertEquals(Kind.STEER, steer.kind());
        Command off = steering.stop(HERE);
        assertEquals(Kind.RELEASE, off.kind());
        assertEquals(steer.x(), off.x(), 1e-3f);
        assertEquals(steer.y(), off.y(), 1e-3f);
        assertEquals(Kind.NONE, steering.stop(HERE).kind(), "only once");
    }

    @Test
    void losingThePartnerReleasesOnlyInTheSameLocation() {
        CoopFollowSteering steering = new CoopFollowSteering();
        steering.step(new Frame(DT, HERE, -400f, 0f, 0f, 0f, 50f, 0f, 0f, 100f, 0f, RING, false));
        assertEquals(Kind.RELEASE, steering.partnerLost(HERE).kind());

        CoopFollowSteering jumped = new CoopFollowSteering();
        jumped.step(new Frame(DT, HERE, -400f, 0f, 0f, 0f, 50f, 0f, 0f, 100f, 0f, RING, false));
        assertEquals(Kind.NONE, jumped.partnerLost(ELSEWHERE).kind(),
                "a point from the old system means nothing in the new one");
        assertFalse(jumped.engaged());
    }

    @Test
    void idleSwitchOffAndLossDoNothing() {
        CoopFollowSteering steering = new CoopFollowSteering();
        assertEquals(Kind.NONE, steering.stop(HERE).kind());
        assertEquals(Kind.NONE, steering.partnerLost(HERE).kind());
    }

    @Test
    void unusablePositionsSteerNowhere() {
        CoopFollowSteering steering = new CoopFollowSteering();
        assertEquals(Kind.NONE, steering.step(new Frame(DT, HERE, Float.NaN, 0f, 0f, 0f, 50f, 1000f, 0f,
                100f, 0f, RING, false)).kind());
        assertEquals(Kind.NONE, steering.step(new Frame(DT, HERE, 0f, 0f, 0f, 0f, 50f,
                Float.POSITIVE_INFINITY, 0f, 100f, 0f, RING, false)).kind());
        assertEquals(Kind.NONE, steering.step(null).kind());
        assertFalse(steering.engaged());
    }

    @Test
    void theAimStaysBehindOrJustAheadOfThePartnerNeverFarBeyond() {
        // A sluggish fleet (low acceleration) needs a big lead; it is capped.
        ModelFleet follower = new ModelFleet(-300f, 0f, 400f, 5f, false);
        Run run = simulate(new CoopFollowSteering(), follower, 0f, 0f, straight(150f), 30f, null, null);
        float px = 0f;
        for (int i = 0; i < run.commands.size(); i++) {
            px += 150f * DT;
            Command c = run.commands.get(i);
            if (c.kind() == Kind.STEER) {
                assertTrue(c.x() - px <= CoopFollowSteering.MAX_AHEAD_OF_PARTNER + 1f,
                        "aim " + (c.x() - px) + " ahead at frame " + i);
            }
        }
    }

    @Test
    void trailIsHalfTheRingWithinItsLimits() {
        assertEquals(125f, CoopFollowSteering.trail(250f), 1e-3f);
        assertEquals(80f, CoopFollowSteering.trail(100f), 1e-3f);
        assertEquals(1000f, CoopFollowSteering.trail(2000f), 1e-3f);
        assertEquals(125f, CoopFollowSteering.trail(Float.NaN), 1e-3f);
    }
}
