package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetAssignment;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.ai.FleetAssignmentDataAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.fleets.RouteManager;
import com.fs.starfarer.api.impl.campaign.intel.misc.SupportFleetIntel;
import com.fs.starfarer.api.impl.campaign.missions.hub.HubMissionWithTriggers;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MiscCMD;
import com.fs.starfarer.api.util.Misc;
import coop.fleet.CoopGuestMirrorHandle;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

/**
 * The host's intel for a support fleet the guest can steer (Archon track,
 * {@code coop.guestSupportFleets}; {@link CoopSupportFleets}). Every support fleet the guest asked for
 * is one of these from the start; a fleet the host asked for becomes one ({@link #adopt}) the first
 * time the guest tells it to follow.
 *
 * <p>Vanilla {@link SupportFleetIntel} follows {@code Global.getSector().getPlayerFleet()}, which on
 * the host is always the host: every few hours its {@code advance} re-points a following fleet at the
 * host and, two days out of the host's sight, moves it up to the host. Here the fleet follows whoever
 * gave the last follow order. The guest's order ({@link #followPartner()}) points it at the guest's
 * mirror on the host; a follow from the host's own conversation goes through vanilla. While it follows
 * the guest, vanilla's out-of-sight counter is held at zero before each {@code advance} and the same
 * catch-up rule runs against the guest instead ({@link CoopSupportFleets#shouldCatchUp}). With the guest
 * gone (between sessions) it holds where it is and picks the guest up again when they are back.
 *
 * <p>Saved in the host's save like the vanilla intel it extends; everything it adds is a plain field.
 */
public class CoopPartnerSupportFleetIntel extends SupportFleetIntel {

    private String coopId;
    private boolean requestedByGuest;
    private boolean followsPartner;
    private float partnerDaysOutOfSight;
    private transient boolean inAdvance;

    public CoopPartnerSupportFleetIntel(RouteManager.RouteData route, StarSystemAPI dest,
                                        MiscCMD.SupportFleetType type, MiscCMD.SupportFleetSize size,
                                        String coopId, boolean requestedByGuest) {
        super(route, dest, type, size);
        this.coopId = coopId == null ? "" : coopId;
        this.requestedByGuest = requestedByGuest;
    }

    public String coopId() {
        return coopId == null ? "" : coopId;
    }

    public boolean requestedByGuest() {
        return requestedByGuest;
    }

    /** Whether the fleet is following the guest (else, when following, the host). */
    public boolean followsPartner() {
        return followsPartner && isFollowing();
    }

    float operationalDaysLeft() {
        return operationalTimeRemaining;
    }

    @Override
    public void advance(float amount) {
        boolean partner = followsPartner && isFollowing();
        if (partner) {
            // Vanilla's counter measures the host's own fleet; the guest's is kept below.
            daysOutOfSight = 0f;
        }
        inAdvance = true;
        try {
            super.advance(amount);
        } finally {
            inAdvance = false;
        }
        if (partner && !isEnded() && !isEnding()) {
            try {
                keepUpWithPartner(amount);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPartnerSupportFleetIntel.class, "Coop support fleet catch-up failed id=" + coopId, ex);
            }
        }
    }

    /**
     * Vanilla calls this from its own conversation (the host said follow) and from {@code advance}
     * when the fleet is not following the host's fleet. The second, while following the guest, keeps
     * it on the guest.
     */
    @Override
    public void giveFollowAssignment() {
        if (inAdvance && followsPartner) {
            pointAtPartner(false);
            return;
        }
        followsPartner = false;
        super.giveFollowAssignment();
    }

    @Override
    public void giveStayAssignment() {
        followsPartner = false;
        super.giveStayAssignment();
    }

    /** The guest's follow order: what vanilla's follow does, aimed at the guest's mirror. */
    public boolean followPartner() {
        CampaignFleetAPI fleet = getFleet();
        if (fleet == null) {
            return false;
        }
        followsPartner = true;
        partnerDaysOutOfSight = 0f;
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        memory.set(SUPPORT_FLEET_FOLLOW, true, 10000f);
        memory.unset(SUPPORT_FLEET_STAY);
        memory.unset(Misc.FLEET_RETURNING_TO_DESPAWN);
        cleanUpSupportFleetRoute(fleet);
        pointAtPartner(true);
        return true;
    }

    private void pointAtPartner(boolean force) {
        CampaignFleetAPI fleet = getFleet();
        if (fleet == null) {
            return;
        }
        CampaignFleetAPI partner = CoopGuestMirrorHandle.current();
        FleetAssignmentDataAPI current = fleet.getCurrentAssignment();
        if (partner == null) {
            if (current != null && current.getAssignment() == FleetAssignment.HOLD) {
                return;
            }
            LocationAPI here = fleet.getContainingLocation();
            if (here == null) {
                return;
            }
            SectorEntityToken spot = here.createToken(fleet.getLocation());
            fleet.clearAssignments();
            fleet.getAI().addAssignment(FleetAssignment.HOLD, spot, 100000f, "waiting for your partner", null);
            return;
        }
        if (!force && current != null && current.getAssignment() == FleetAssignment.FOLLOW
                && current.getTarget() == partner) {
            return;
        }
        fleet.clearAssignments();
        String name = partner.getName();
        fleet.getAI().addAssignment(FleetAssignment.FOLLOW, partner, 100000f,
                name == null || name.isBlank() ? "following your partner" : "following " + name, null);
    }

    /** Vanilla's two-days-out-of-sight catch-up, measured against the guest. */
    private void keepUpWithPartner(float amount) {
        CampaignFleetAPI fleet = getFleet();
        CampaignFleetAPI partner = CoopGuestMirrorHandle.current();
        SectorAPI sector = Global.getSector();
        if (fleet == null || partner == null || sector == null) {
            partnerDaysOutOfSight = 0f;
            return;
        }
        LocationAPI there = partner.getContainingLocation();
        LocationAPI here = fleet.getContainingLocation();
        if (there == null || here == null) {
            return;
        }
        boolean same = here == there;
        boolean seen = same && fleet.isVisibleToSensorsOf(partner);
        partnerDaysOutOfSight = seen ? 0f : partnerDaysOutOfSight + sector.getClock().convertToDays(amount);
        float distance = Misc.getDistance(fleet.getLocation(), partner.getLocation());
        float sensorRange = fleet.isInHyperspace() ? Global.getSettings().getMaxSensorRangeHyper()
                : Global.getSettings().getMaxSensorRange();
        boolean hidden = there.hasTag("system_abyssal") || there.hasTag("theme_hidden");
        if (!CoopSupportFleets.shouldCatchUp(partnerDaysOutOfSight, fleet.getBattle() != null, same, distance,
                sensorRange, hidden, fleet.isInHyperspace(), partner.isInHyperspace())) {
            return;
        }
        if (!same) {
            here.removeEntity(fleet);
            there.addEntity(fleet);
        }
        float angle = Misc.getAngleInDegrees(partner.getLocation(), fleet.getLocation());
        Vector2f spot = HubMissionWithTriggers.pickLocationWithinArc(Misc.random, partner, angle, 60f, 2000f,
                2500f, 3000f);
        fleet.setLocation(spot.x, spot.y);
        partnerDaysOutOfSight = 0f;
        CoopLog.info(CoopPartnerSupportFleetIntel.class, "Coop support fleet " + coopId
                + " caught up with the guest in " + there.getName());
    }

    /**
     * Takes over a vanilla support fleet intel the host asked for, so the guest's follow order can
     * aim it at the guest. The route, destination, type, size and days left carry over; the vanilla
     * entry ends without notice.
     */
    public static CoopPartnerSupportFleetIntel adopt(SupportFleetIntel vanilla, String coopId) {
        if (vanilla instanceof CoopPartnerSupportFleetIntel ours) {
            return ours;
        }
        RouteManager.RouteData route = CoopSupportFleetFields.route(vanilla);
        StarSystemAPI dest = CoopSupportFleetFields.dest(vanilla);
        if (route == null) {
            return null;
        }
        float days = CoopSupportFleetFields.operationalDays(vanilla);
        CoopPartnerSupportFleetIntel ours = new CoopPartnerSupportFleetIntel(route, dest, vanilla.getType(),
                vanilla.getSize(), coopId, false);
        if (days >= 0f) {
            ours.operationalTimeRemaining = days;
            ours.sentWarning = days < OP_TIME_WARNING_DAYS;
        }
        ours.sentArrival = !vanilla.isOrganizing() && !vanilla.isTraveling();
        vanilla.endImmediately();
        Global.getSector().getIntelManager().removeIntel(vanilla);
        Global.getSector().getIntelManager().addIntel(ours, true, null);
        CoopLog.info(CoopPartnerSupportFleetIntel.class, "Coop took over the host's support fleet " + coopId
                + " so it can follow the guest");
        return ours;
    }
}
