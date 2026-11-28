package coop.campaign;

/**
 * Archon track: the Follow Partner controller. Pure and stateful: {@link CoopFollowPartnerAbility}
 * feeds it both fleets once a frame and carries out the {@link Command} it returns.
 *
 * <p>Why it is stateful: the first version steered only while the follower was outside the follow
 * ring and let go the moment it was back inside. Behind a moving partner the follower sat on the
 * ring's edge and flipped between steered (accelerate toward the partner) and released (brake, or
 * turn back to whatever it was told to do before), many times a second. That was the jerk.
 *
 * <ul>
 *   <li><b>Partner moving:</b> the follower is steered every frame to a station {@link #trail} behind
 *       the partner along their heading, led forward so it settles at the partner's pace instead of
 *       arriving and stopping. The lead is the distance the engine's own steering lags a moving
 *       point ({@link #engineLag}) plus a slow trim that holds the trailing distance where a speed
 *       modifier or a mod changes that. When the partner slows, the follower glides to a halt
 *       rather than overshooting its station and backing up.</li>
 *   <li><b>Partner stopped:</b> the ring rule is kept. Inside the ring nothing is steered. Outside it
 *       the follower is steered to a point {@link #trail} short of the partner and released once it
 *       gets there, with its own move destination set to that point so it stops there.</li>
 *   <li><b>Moving or stopped</b> is read from a smoothed partner velocity with hysteresis (starts
 *       above {@link #START_SPEED}, stops below {@link #STOP_SPEED}), so one late network sample
 *       cannot flip it, and the heading turns at most {@link #TURN_RATE} so the station never
 *       jumps around the partner.</li>
 *   <li><b>The player wins:</b> a click or held mouse button hands over the helm for
 *       {@link CoopFollowPartner#YIELD_AFTER_CLICK} seconds, and for as long as the player then
 *       stays inside the ring. Steering resumes once they are outside it.</li>
 * </ul>
 */
public final class CoopFollowSteering {

    /** What the ability does this frame. */
    public enum Kind {
        /** Nothing: the player (or the vanilla controller) has the fleet. */
        NONE,
        /** {@code setMoveDestinationOverride(x, y)}. */
        STEER,
        /** Stop steering, and {@code setMoveDestination(x, y)} so the fleet stops there. */
        RELEASE
    }

    public record Command(Kind kind, float x, float y) {
        static final Command NONE = new Command(Kind.NONE, 0f, 0f);
    }

    /**
     * One frame.
     *
     * @param where            the follower's location, compared by identity so a release never
     *                         sends the fleet to a point from another location
     * @param selfAcceleration {@code CampaignFleetAPI.getAcceleration()}, su per second squared
     * @param ring             the follow distance ({@code coop.followDistance})
     * @param mouseDown        a mouse button is held this frame
     */
    public record Frame(float amount, Object where, float selfX, float selfY, float selfVx, float selfVy,
                        float selfAcceleration, float partnerX, float partnerY, float partnerVx,
                        float partnerVy, float ring, boolean mouseDown) {
    }

    /** The partner counts as moving once their smoothed speed passes this (su/s). */
    public static final float START_SPEED = 12f;
    /** ...and as stopped once it falls below this. */
    public static final float STOP_SPEED = 6f;
    /** Time constant of the partner-velocity smoothing behind "moving or stopped" (seconds). */
    static final float VELOCITY_SMOOTHING_SECONDS = 0.4f;
    /** The partner counts as slowing down while their speed this frame is this far under the smoothed one (su/s). */
    static final float SLOWING_MARGIN = 3f;
    /** While slowing, the aim may come no closer to the partner than this fraction of the trail. */
    static final float MIN_GAP_FRACTION = 0.3f;
    /** Fastest the station may swing around the partner (radians per second). */
    static final float TURN_RATE = (float) (Math.PI / 2.0);
    /** The station sits this fraction of the ring behind the partner... */
    static final float TRAIL_FRACTION = 0.5f;
    /** ...but never closer than this (su), and never past 80% of the ring. */
    static final float MIN_TRAIL = 80f;
    /** With the partner stopped, the follower is released this close to its station (fraction of trail, su floor). */
    static final float ARRIVE_FRACTION = 0.25f;
    static final float MIN_ARRIVE = 30f;
    /** The trim learns only while the follower's pace is within this fraction of the partner's. */
    static final float TRIM_PACE_FRACTION = 0.15f;
    /** How fast the trim corrects the trailing distance (per second). */
    static final float TRIM_GAIN = 0.15f;
    /** The trim never asks for more than this much lag compensation (seconds of partner speed). */
    static final float MAX_TRIM_SECONDS = 3f;
    /** The aim point may sit at most this far ahead of the partner (su). */
    static final float MAX_AHEAD_OF_PARTNER = 250f;
    /** Feed-forward lead when the follower reports no usable acceleration (seconds of partner speed). */
    static final float FALLBACK_LEAD_SECONDS = 0.5f;

    /**
     * How far behind a point moving at {@code speed} the engine's fleet steering settles, in su.
     *
     * <p>From the RC9 bytecode of {@code SmoothMovementModule.advance}: the fleet accelerates (at up
     * to {@code getAcceleration()}) along {@code 3 d - v (|v| / a + 0.75)}, where {@code d} is the
     * offset to its move destination and {@code v} its velocity, and the destination's own velocity
     * is passed as zero. That vector is zero, so the fleet holds its speed, when
     * {@code |d| = v^2 / 3a + 0.25 v}.
     */
    static float engineLag(float speed, float acceleration) {
        if (!finite(acceleration) || acceleration <= 1e-3f) {
            return speed * FALLBACK_LEAD_SECONDS;
        }
        return speed * speed / (3f * acceleration) + 0.25f * speed;
    }
    /** With the partner stopped, a follower inside the ring that has itself stopped is released after this long (s). */
    static final float SETTLED_SECONDS = 0.5f;
    /** The partner must have been stopped this long before the follower is let go (s): a turn-about is not a stop. */
    static final float STOPPED_HOLD_SECONDS = 0.75f;

    private boolean haveVelocity;
    private float smoothVx;
    private float smoothVy;
    private float rawSpeed;
    private boolean glideFrozen;
    private float glideX;
    private float glideY;
    private boolean partnerMoving;
    private boolean haveHeading;
    private float headingX;
    private float headingY = 1f;
    private boolean engaged;
    private boolean manual;
    private boolean ignoreHeldMouse;
    private float yield;
    private float trimSeconds;
    private float settled;
    private float stoppedFor;
    private boolean haveAim;
    private float aimX;
    private float aimY;
    private Object aimWhere;

    /**
     * Starts over (the toggle was switched on). A mouse button already held then is the click that
     * switched it on, not the player taking the helm, so it is ignored until released.
     */
    public void reset() {
        haveVelocity = false;
        smoothVx = 0f;
        smoothVy = 0f;
        rawSpeed = 0f;
        glideFrozen = false;
        partnerMoving = false;
        haveHeading = false;
        engaged = false;
        manual = false;
        ignoreHeldMouse = true;
        yield = 0f;
        trimSeconds = 0f;
        settled = 0f;
        stoppedFor = 0f;
        haveAim = false;
        aimWhere = null;
    }

    public CoopFollowSteering() {
        reset();
    }

    /** The fleet is being steered (the last command was {@link Kind#STEER}). */
    public boolean engaged() {
        return engaged;
    }

    /** The partner is treated as moving. Visible for tests. */
    boolean partnerMoving() {
        return partnerMoving;
    }

    /** The current trail distance behind the partner for this ring. */
    public static float trail(float ring) {
        float r = usableRing(ring);
        return Math.min(r * 0.8f, Math.max(MIN_TRAIL, r * TRAIL_FRACTION));
    }

    /** The toggle was switched off: let go, leaving the fleet heading for its last aim point. */
    public Command stop(Object where) {
        Command out = release(where);
        reset();
        return out;
    }

    /** No partner in this location (they jumped, or the mirror is gone). */
    public Command partnerLost(Object where) {
        Command out = release(where);
        haveVelocity = false;
        glideFrozen = false;
        partnerMoving = false;
        settled = 0f;
        stoppedFor = 0f;
        return out;
    }

    public Command step(Frame f) {
        if (f == null || !finite(f.selfX()) || !finite(f.selfY()) || !finite(f.partnerX())
                || !finite(f.partnerY())) {
            return Command.NONE;
        }
        float dt = finite(f.amount()) ? Math.max(0f, f.amount()) : 0f;
        float ring = usableRing(f.ring());
        float trail = trail(ring);
        float toPx = f.partnerX() - f.selfX();
        float toPy = f.partnerY() - f.selfY();
        float dist = (float) Math.sqrt(toPx * toPx + toPy * toPy);

        float speed = smoothPartnerVelocity(f, dt);

        // ---- the player ----------------------------------------------------------------------
        boolean mouse = f.mouseDown();
        if (ignoreHeldMouse) {
            if (mouse) {
                mouse = false;
            } else {
                ignoreHeldMouse = false;
            }
        }
        if (mouse) {
            // The click owns the fleet's destination: drop steering without touching it.
            yield = CoopFollowPartner.YIELD_AFTER_CLICK;
            manual = true;
            engaged = false;
            settled = 0f;
            return Command.NONE;
        }
        if (yield > 0f) {
            yield = Math.max(0f, yield - dt);
            if (yield > 0f) {
                return Command.NONE;
            }
        }
        if (manual) {
            if (dist <= ring) {
                return Command.NONE; // free steering inside the ring, as before
            }
            manual = false;
        }

        // ---- heading --------------------------------------------------------------------------
        if (partnerMoving && speed > 1e-3f) {
            turnHeadingToward(smoothVx / speed, smoothVy / speed, dt);
        } else if (!engaged && dist > 1e-3f) {
            // Idle by a stopped partner: the station is on the follower's own side.
            headingX = toPx / dist;
            headingY = toPy / dist;
            haveHeading = true;
        }
        if (!haveHeading) {
            return Command.NONE; // partner on top of us and never moved: nowhere sensible to go
        }

        // ---- engage ---------------------------------------------------------------------------
        if (!engaged) {
            if (!partnerMoving && dist <= ring) {
                return Command.NONE;
            }
            engaged = true;
            settled = 0f;
            glideFrozen = false;
        }

        // ---- aim ------------------------------------------------------------------------------
        // The lead is a function of the partner's smoothed speed in both states, so it fades out as
        // they slow down and the aim never jumps when "moving" flips to "stopped".
        float accel = f.selfAcceleration();
        boolean slowing = !partnerMoving || rawSpeed < speed - SLOWING_MARGIN;
        float feedForward = engineLag(speed, accel);
        if (partnerMoving && !slowing) {
            float along = toPx * headingX + toPy * headingY; // how far behind, along the heading
            float error = along - trail;
            float forward = finite(f.selfVx()) && finite(f.selfVy())
                    ? f.selfVx() * headingX + f.selfVy() * headingY : 0f;
            // Only once the follower has settled at the partner's pace: not while it is catching up
            // from far behind, which would wind the trim up.
            if (Math.abs(forward - speed) < TRIM_PACE_FRACTION * speed + STOP_SPEED) {
                trimSeconds += error / Math.max(speed, START_SPEED) * TRIM_GAIN * dt;
            }
            trimSeconds = clamp(trimSeconds, -MAX_TRIM_SECONDS, MAX_TRIM_SECONDS);
        }
        if (partnerMoving) {
            settled = 0f;
        }
        float lead = clamp(feedForward + trimSeconds * speed, 0f, trail + MAX_AHEAD_OF_PARTNER);
        if (partnerMoving && !slowing && speed > 1e-3f) {
            trimSeconds = clamp((lead - feedForward) / speed, -MAX_TRIM_SECONDS, MAX_TRIM_SECONDS);
        }
        float behind = trail - lead;
        behind = glideFloor(f, slowing, behind, trail, accel);
        float ax = f.partnerX() - headingX * behind;
        float ay = f.partnerY() - headingY * behind;

        if (!partnerMoving) {
            float toAim = (float) Math.hypot(ax - f.selfX(), ay - f.selfY());
            float selfSpeed = finite(f.selfVx()) && finite(f.selfVy())
                    ? (float) Math.hypot(f.selfVx(), f.selfVy()) : 0f;
            settled = dist <= ring && selfSpeed < STOP_SPEED ? settled + dt : 0f;
            boolean arrived = toAim <= Math.max(MIN_ARRIVE, trail * ARRIVE_FRACTION) || settled >= SETTLED_SECONDS;
            if (arrived && stoppedFor >= STOPPED_HOLD_SECONDS) {
                remember(ax, ay, f.where());
                engaged = false;
                settled = 0f;
                return new Command(Kind.RELEASE, ax, ay);
            }
        }
        remember(ax, ay, f.where());
        return new Command(Kind.STEER, ax, ay);
    }

    /**
     * While the partner slows down, the aim is not pulled back behind the point the follower would
     * glide to a stop at (frozen when the slow-down starts), so it eases to a halt instead of
     * overshooting the station and backing up. It never comes closer than {@link #MIN_GAP_FRACTION}
     * of the trail to the partner. Returns the new distance behind the partner.
     */
    private float glideFloor(Frame f, boolean slowing, float behind, float trail, float accel) {
        if (!slowing) {
            glideFrozen = false;
            return behind;
        }
        float forward = finite(f.selfVx()) && finite(f.selfVy())
                ? f.selfVx() * headingX + f.selfVy() * headingY : 0f;
        if (!glideFrozen) {
            if (forward <= 1f) {
                return behind;
            }
            float glide = engineLag(forward, accel);
            glideX = f.selfX() + headingX * glide;
            glideY = f.selfY() + headingY * glide;
            glideFrozen = true;
        }
        float glideBehind = (f.partnerX() - glideX) * headingX + (f.partnerY() - glideY) * headingY;
        if (glideBehind >= behind) {
            return behind; // the station is already as far forward as the glide
        }
        return Math.max(glideBehind, Math.min(behind, trail * MIN_GAP_FRACTION));
    }

    private float smoothPartnerVelocity(Frame f, float dt) {
        float vx = finite(f.partnerVx()) ? f.partnerVx() : 0f;
        float vy = finite(f.partnerVy()) ? f.partnerVy() : 0f;
        rawSpeed = (float) Math.hypot(vx, vy);
        if (!haveVelocity) {
            smoothVx = vx;
            smoothVy = vy;
            haveVelocity = true;
        } else if (dt > 0f) {
            float a = 1f - (float) Math.exp(-dt / VELOCITY_SMOOTHING_SECONDS);
            smoothVx += (vx - smoothVx) * a;
            smoothVy += (vy - smoothVy) * a;
        }
        float speed = (float) Math.hypot(smoothVx, smoothVy);
        partnerMoving = partnerMoving ? speed > STOP_SPEED : speed > START_SPEED;
        stoppedFor = partnerMoving ? 0f : stoppedFor + dt;
        return speed;
    }

    private void turnHeadingToward(float tx, float ty, float dt) {
        if (!haveHeading) {
            headingX = tx;
            headingY = ty;
            haveHeading = true;
            return;
        }
        float cross = headingX * ty - headingY * tx;
        float dot = headingX * tx + headingY * ty;
        float angle = (float) Math.atan2(cross, dot);
        float max = TURN_RATE * dt;
        if (Math.abs(angle) <= max) {
            headingX = tx;
            headingY = ty;
            return;
        }
        float turn = Math.copySign(max, angle);
        float c = (float) Math.cos(turn);
        float s = (float) Math.sin(turn);
        float nx = headingX * c - headingY * s;
        float ny = headingX * s + headingY * c;
        float len = (float) Math.hypot(nx, ny);
        headingX = nx / len;
        headingY = ny / len;
    }

    private Command release(Object where) {
        boolean was = engaged;
        engaged = false;
        settled = 0f;
        if (!was || !haveAim || where == null || where != aimWhere) {
            return Command.NONE;
        }
        return new Command(Kind.RELEASE, aimX, aimY);
    }

    private void remember(float x, float y, Object where) {
        haveAim = true;
        aimX = x;
        aimY = y;
        aimWhere = where;
    }

    private static float usableRing(float ring) {
        return Float.isNaN(ring) || ring < CoopFollowPartner.MIN_DISTANCE ? CoopFollowPartner.CLOSE_ENOUGH
                : Math.min(ring, 2000f);
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private static boolean finite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }
}
