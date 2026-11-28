package coop.joint;

/**
 * Keeps this player's fleet on station behind the partner's fleet on the campaign map. Pure; the
 * adapter feeds it positions each frame and carries out the command it returns.
 *
 * <p>Station is {@code followDistance} behind the partner along their heading (their velocity, or
 * the last known one when they stop), led a little by their velocity so the follower does not
 * trail. A new move is issued only when the station point moved more than {@code reissueDistance},
 * so the fleet is not micro-steered every frame.
 *
 * <p>The player always wins: if the fleet's move destination is not the one this controller last
 * set, or the player is steering with the mouse, following pauses for {@code manualPauseSeconds}
 * and then resumes. {@link #stop} ends it.
 */
public final class JointFollowSteering {

    public enum Kind {
        /** Nothing to do this frame. */
        NONE,
        /** {@code setMoveDestination(x, y)}. */
        MOVE,
        /** Partner is in another location: lay in a course to them ({@code layInCourseFor}). */
        COURSE_TO_PARTNER,
        /** The player took the helm; following resumes later. */
        PAUSED_BY_PLAYER
    }

    public record Command(Kind kind, float x, float y) {
        static final Command NONE = new Command(Kind.NONE, 0f, 0f);
    }

    /**
     * @param ownMoveX           the fleet's current move destination ({@code getMoveDestination()})
     * @param playerSteering     the player is steering ({@code CampaignUIAPI.isPlayerFleetFollowingMouse()})
     * @param sameLocation       both fleets in one location
     */
    public record Input(float ownX, float ownY, float ownMoveX, float ownMoveY, float partnerX, float partnerY,
                        float partnerVx, float partnerVy, boolean sameLocation, boolean playerSteering,
                        float now) {
    }

    private final float followDistance;
    private final float reissueDistance;
    private final float leadSeconds;
    private final float manualPauseSeconds;

    private boolean active;
    private boolean issued;
    private float lastX;
    private float lastY;
    private float headingX = 0f;
    private float headingY = 1f;
    private float pausedUntil = -1f;
    private boolean coursedToPartner;

    public JointFollowSteering(float followDistance, float reissueDistance, float leadSeconds,
                               float manualPauseSeconds) {
        this.followDistance = Math.max(0f, followDistance);
        this.reissueDistance = Math.max(1f, reissueDistance);
        this.leadSeconds = Math.max(0f, leadSeconds);
        this.manualPauseSeconds = Math.max(0f, manualPauseSeconds);
    }

    /** Defaults tuned for campaign scale: 250 su behind, re-steer past 60 su, 1 s lead, 6 s pause. */
    public static JointFollowSteering withDefaults() {
        return new JointFollowSteering(250f, 60f, 1f, 6f);
    }

    public void start() {
        active = true;
        issued = false;
        pausedUntil = -1f;
        coursedToPartner = false;
    }

    public void stop() {
        active = false;
        issued = false;
    }

    public boolean active() {
        return active;
    }

    public Command step(Input in) {
        if (!active || in == null) {
            return Command.NONE;
        }
        if (in.now() < pausedUntil) {
            return Command.NONE;
        }
        boolean playerMoved = issued && (Math.abs(in.ownMoveX() - lastX) > 1f || Math.abs(in.ownMoveY() - lastY) > 1f);
        if (in.playerSteering() || playerMoved) {
            pausedUntil = in.now() + manualPauseSeconds;
            issued = false;
            return new Command(Kind.PAUSED_BY_PLAYER, 0f, 0f);
        }
        if (!in.sameLocation()) {
            issued = false;
            if (coursedToPartner) {
                return Command.NONE;
            }
            coursedToPartner = true;
            return new Command(Kind.COURSE_TO_PARTNER, in.partnerX(), in.partnerY());
        }
        coursedToPartner = false;
        float speed = (float) Math.hypot(in.partnerVx(), in.partnerVy());
        if (speed > 1f) {
            headingX = in.partnerVx() / speed;
            headingY = in.partnerVy() / speed;
        }
        float stationX = in.partnerX() - headingX * followDistance + in.partnerVx() * leadSeconds;
        float stationY = in.partnerY() - headingY * followDistance + in.partnerVy() * leadSeconds;
        float toStation = (float) Math.hypot(stationX - in.ownX(), stationY - in.ownY());
        if (!issued && toStation <= reissueDistance) {
            return Command.NONE; // already on station
        }
        if (issued && Math.hypot(stationX - lastX, stationY - lastY) <= reissueDistance) {
            return Command.NONE;
        }
        issued = true;
        lastX = stationX;
        lastY = stationY;
        return new Command(Kind.MOVE, stationX, stationY);
    }
}
