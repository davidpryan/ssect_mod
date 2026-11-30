package coop.campaign;

import java.util.List;
import java.util.function.Supplier;

/**
 * Archon track: Follow Partner through jump points and gates (issue #141). Pure and stateful, like
 * {@link CoopFollowSteering}: {@link CoopFollowPartnerAbility} feeds it one {@link Frame} a frame
 * while the toggle is on and carries out the {@link Command} it returns. It only acts while the two
 * fleets are in different locations; in one location {@link CoopFollowSteering} steers as before.
 *
 * <ul>
 *   <li><b>Only the partner's move is followed.</b> A hop is planned when the partner's location
 *       changes to one that is not ours. When this player jumps away by themselves, the partner has
 *       not moved, so nothing chases them back (and two players who both have Follow on do not swap
 *       places for ever). The one exception: switching the toggle on while apart follows the partner
 *       to wherever they are.</li>
 *   <li><b>The same transit.</b> Of the jump points and gates here that lead to the partner's new
 *       location, the one nearest where the partner was last seen in this location is taken, which
 *       is the one they used (never seen here: the one nearest the follower). From a system with none
 *       leading there directly (they went on from hyperspace into another system), a jump point to
 *       hyperspace is taken and the route continues from there. A gate is taken only if this player's
 *       own game allows the transit (gates usable, both gates scanned); a locked gate the partner was
 *       seen taking is a notice, not a detour.</li>
 *   <li><b>Vanilla's jump.</b> The fleet is flown to the transit and {@link Kind#JUMP} is returned once
 *       it is in reach; the ability then runs the same calls vanilla's jump-point dialog or gate makes
 *       ({@code doHyperspaceTransition} and the fuel cost). Not enough fuel, a gate this player cannot
 *       use, or no way there: a notice, and the fleet waits. A click hands over the helm and cancels
 *       the hop. Both hold until the partner moves again or the toggle is switched on again.</li>
 *   <li><b>The leader jumps again</b> before the follower arrives: the hop is planned again toward
 *       the partner's latest location.</li>
 * </ul>
 */
public final class CoopFollowJump {

    /** How a transit takes a fleet to another location. */
    public enum Via {
        JUMP_POINT,
        GATE
    }

    /**
     * One jump point or gate in the follower's location.
     *
     * @param entity          the engine entity; opaque here, handed back in the command
     * @param target          what the ability jumps to (a {@code JumpDestination} or the far gate); opaque
     * @param reach           how close the fleet must be to use it (su)
     * @param leadsToPartner  it goes straight to the partner's location
     * @param toHyperspace    it goes to hyperspace
     * @param usable          this player's game allows the transit (not unstable; a gate is scanned)
     * @param fuelCost        fuel the transit costs this fleet
     */
    public record Transit(Object entity, Object target, Via via, String label, float x, float y, float reach,
                          boolean leadsToPartner, boolean toHyperspace, boolean usable, float fuelCost) {
    }

    /**
     * One frame.
     *
     * @param selfWhere     the follower's location, compared by identity
     * @param partnerWhere  the partner's location, or null when their fleet is nowhere to be found
     * @param partnerX      the partner's position in their location
     * @param busy          the fleet cannot act now (mid-jump, in a battle or a dialog)
     * @param inHyperspace  the follower is in hyperspace
     * @param transits      the jump points and gates in the follower's location; read only when needed
     */
    public record Frame(float amount, Object selfWhere, float selfX, float selfY, Object partnerWhere,
                        float partnerX, float partnerY, boolean mouseDown, boolean busy, boolean inHyperspace,
                        float fuel, Supplier<List<Transit>> transits) {
    }

    /** What the ability does this frame. */
    public enum Kind {
        /** Nothing from here: same location (the steering has it), or waiting. */
        NONE,
        /** {@code setMoveDestinationOverride} to the transit. */
        STEER,
        /** Carry out the transit now. */
        JUMP,
        /** The hop ended without a jump: let the fleet stop where it is heading. */
        RELEASE
    }

    /** Why a notice is shown. */
    public enum Notice {
        /** A hop was planned toward the transit. */
        HEADING,
        /** The transit costs more fuel than the fleet has. */
        NO_FUEL,
        /** The partner went through a gate this player's game cannot use. */
        GATE_LOCKED,
        /** No jump point or gate here leads toward the partner. */
        NO_ROUTE,
        /** The player clicked: this hop is off. */
        CANCELLED_BY_CLICK,
        /** The jump was ordered but the fleet never left. */
        JUMP_FAILED
    }

    public record Command(Kind kind, Transit transit, Notice notice) {
        static final Command NONE = new Command(Kind.NONE, null, null);
    }

    /** Extra reach around the transit and the fleet (su), so the fleet need not touch the centre. */
    public static final float REACH_MARGIN = 60f;
    /** A jump that has not moved the fleet after this long (s) is given up. */
    static final float JUMP_TIMEOUT_SECONDS = 20f;

    private Object lastPartnerWhere;
    private Object lastSeenWhere;
    private float lastSeenX;
    private float lastSeenY;
    /** Switched on by the player: follow to wherever the partner already is. */
    private boolean armed;
    private boolean ignoreHeldMouse;
    private Transit pending;
    private Object pendingFrom;
    private boolean steering;
    private boolean jumped;
    private Object jumpFrom;
    private float jumpTimer;
    /** After a hop of ours lands with the partner still elsewhere: plan the next leg. */
    private boolean continueRoute;

    public CoopFollowJump() {
        reset(false);
    }

    /**
     * Starts over. {@code switchedOn}: the player just turned the toggle on, so a partner who is
     * already somewhere else is followed there; false after a load, where nothing is chased until the
     * partner next moves. A mouse button held now is the click on the toggle and is ignored until let go.
     */
    public void reset(boolean switchedOn) {
        lastPartnerWhere = null;
        lastSeenWhere = null;
        armed = switchedOn;
        ignoreHeldMouse = true;
        clearHop();
    }

    /** A hop is planned or under way. Visible for tests and the burst trace. */
    public boolean hopping() {
        return pending != null || jumped;
    }

    /** The toggle was switched off: let go of a hop in progress. */
    public Command stop() {
        boolean was = steering;
        reset(false);
        return was ? new Command(Kind.RELEASE, null, null) : Command.NONE;
    }

    public Command step(Frame f) {
        if (f == null || f.selfWhere() == null) {
            return Command.NONE;
        }
        float dt = finite(f.amount()) ? Math.max(0f, f.amount()) : 0f;
        boolean mouse = f.mouseDown();
        if (ignoreHeldMouse) {
            if (mouse) {
                mouse = false;
            } else {
                ignoreHeldMouse = false;
            }
        }
        Object partnerWhere = f.partnerWhere();
        if (partnerWhere == null) {
            // Partner gone (offline, mirror rebuilding): no hop toward nowhere. Their next sighting
            // counts as a move only if it is somewhere new.
            return endHop(null);
        }
        if (partnerWhere == f.selfWhere()) {
            if (finite(f.partnerX()) && finite(f.partnerY())) {
                lastSeenWhere = f.selfWhere();
                lastSeenX = f.partnerX();
                lastSeenY = f.partnerY();
            }
            lastPartnerWhere = partnerWhere;
            armed = false;
            clearHop();
            return Command.NONE; // together again: the steering takes over this frame
        }

        // ---- apart ------------------------------------------------------------------------------
        boolean partnerMoved = partnerWhere != lastPartnerWhere && (lastPartnerWhere != null || armed);
        lastPartnerWhere = partnerWhere;
        armed = false;

        if (jumped) {
            if (f.selfWhere() == jumpFrom) {
                jumpTimer += dt;
                if (jumpTimer < JUMP_TIMEOUT_SECONDS || f.busy()) {
                    return Command.NONE; // the jump is under way
                }
                clearHop();
                return new Command(Kind.NONE, null, Notice.JUMP_FAILED);
            }
            // Landed somewhere the partner is not: carry on toward them.
            clearHop();
            continueRoute = true;
        }
        if (partnerMoved || continueRoute) {
            boolean seenLeavingHere = lastSeenWhere == f.selfWhere();
            continueRoute = false;
            Command wasSteering = steering ? new Command(Kind.RELEASE, null, null) : null;
            clearHop();
            Plan plan = plan(f, seenLeavingHere);
            if (plan.transit == null) {
                return new Command(wasSteering == null ? Kind.NONE : Kind.RELEASE, null, plan.notice);
            }
            pending = plan.transit;
            pendingFrom = f.selfWhere();
            return carryOn(f, mouse, Notice.HEADING);
        }
        if (pending == null) {
            return Command.NONE;
        }
        if (pendingFrom != f.selfWhere()) {
            // We were moved some other way (the player's own jump, a teleport): this hop is moot.
            return endHop(null);
        }
        return carryOn(f, mouse, null);
    }

    private Command carryOn(Frame f, boolean mouse, Notice notice) {
        if (mouse) {
            // The click owns the fleet's destination: drop the hop without touching it.
            clearHop();
            return new Command(Kind.NONE, null, Notice.CANCELLED_BY_CLICK);
        }
        if (f.busy()) {
            return new Command(Kind.NONE, null, notice);
        }
        Transit t = pending;
        float dist = (float) Math.hypot(t.x() - f.selfX(), t.y() - f.selfY());
        if (dist <= t.reach()) {
            if (t.fuelCost() > f.fuel()) {
                return endHop(Notice.NO_FUEL); // fuel spent on the way there
            }
            jumped = true;
            jumpFrom = f.selfWhere();
            jumpTimer = 0f;
            steering = false;
            return new Command(Kind.JUMP, t, notice);
        }
        steering = true;
        return new Command(Kind.STEER, t, notice);
    }

    private record Plan(Transit transit, Notice notice) {
    }

    /** Picks the transit toward the partner's location, or says why there is none. */
    private Plan plan(Frame f, boolean seenLeavingHere) {
        List<Transit> all = f.transits() == null ? null : f.transits().get();
        if (all == null || all.isEmpty()) {
            return new Plan(null, Notice.NO_ROUTE);
        }
        float ax = seenLeavingHere ? lastSeenX : f.selfX();
        float ay = seenLeavingHere ? lastSeenY : f.selfY();
        Transit best = nearest(all, ax, ay, true);
        boolean lockedGateUnseen = best != null && best.via() == Via.GATE && !best.usable() && !seenLeavingHere;
        if ((best == null || lockedGateUnseen) && !f.inHyperspace()) {
            // They are in a system nothing here goes to (or only a gate we cannot use, and we did not
            // see them take it): through hyperspace, which leads everywhere.
            Transit viaHyper = nearest(all, ax, ay, false);
            if (viaHyper != null) {
                best = viaHyper;
            }
        }
        if (best == null) {
            return new Plan(null, Notice.NO_ROUTE);
        }
        if (!best.usable()) {
            return new Plan(null, best.via() == Via.GATE ? Notice.GATE_LOCKED : Notice.NO_ROUTE);
        }
        if (best.fuelCost() > f.fuel()) {
            return new Plan(null, Notice.NO_FUEL);
        }
        return new Plan(best, null);
    }

    /**
     * The transit nearest (ax, ay): {@code direct} ones lead to the partner's location (jump points
     * and gates, a usable one before an unusable one); otherwise usable jump points to hyperspace.
     */
    static Transit nearest(List<Transit> all, float ax, float ay, boolean direct) {
        Transit best = null;
        float bestD = Float.MAX_VALUE;
        for (Transit t : all) {
            if (t == null || !finite(t.x()) || !finite(t.y())) {
                continue;
            }
            if (direct ? !t.leadsToPartner() : (t.via() != Via.JUMP_POINT || !t.toHyperspace() || !t.usable())) {
                continue;
            }
            float d = (float) Math.hypot(t.x() - ax, t.y() - ay);
            // A usable one beats an unusable one, then the nearest. In the game the two kinds never
            // compete: a gate leads to another system, a system's jump points only to hyperspace.
            boolean better;
            if (best == null) {
                better = true;
            } else if (t.usable() != best.usable()) {
                better = t.usable();
            } else {
                better = d < bestD;
            }
            if (better) {
                best = t;
                bestD = d;
            }
        }
        return best;
    }

    private Command endHop(Notice notice) {
        boolean was = steering;
        clearHop();
        return new Command(was ? Kind.RELEASE : Kind.NONE, null, notice);
    }

    private void clearHop() {
        pending = null;
        pendingFrom = null;
        steering = false;
        jumped = false;
        jumpFrom = null;
        jumpTimer = 0f;
        continueRoute = false;
    }

    private static boolean finite(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }
}
