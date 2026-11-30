package coop.joint;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Campaign side of joint command on each player's own client: carries out the partner's fleet
 * requests under this player's {@link JointSteeringConsent}, and runs "follow my partner".
 * Install as a transient script ({@code sector.addTransientScript}) on every game load; it does
 * nothing until a request arrives or {@link #setFollowing} is called.
 *
 * <p>Movement uses {@code setMoveDestination}, never the override, so a click by the player always
 * wins; {@link JointFollowSteering} notices and pauses. The partner's fleet on this client is the
 * Phase 33 mirror, found by its {@code $coopMirrorFleet} memory flag.
 *
 * <p>Requests in {@code ASKING} wait for {@link #answer}; the main mod's options or intel page calls
 * it (see HOOKS.md). Unanswered asks lapse after {@link #ASK_TIMEOUT_DAYS} days.
 */
public final class JointCampaignSteeringScript implements EveryFrameScript {

    public static final float ASK_TIMEOUT_DAYS = 2f;
    public static final float ARRIVE_DISTANCE = 150f;

    private static JointCampaignSteeringScript current;

    private final JointFollowSteering follow = JointFollowSteering.withDefaults();
    private final Map<Long, JointFleetRequest> asking = new LinkedHashMap<>();
    private final Map<Long, Float> askedAt = new LinkedHashMap<>();
    private final List<JointFleetRequest> deferred = new ArrayList<>();
    private JointFleetRequest trip;
    private float clockDays;
    private float realSeconds;

    public JointCampaignSteeringScript() {
        current = this;
    }

    /** The installed instance, for the main mod's UI. May be null before the first load. */
    public static JointCampaignSteeringScript current() {
        return current;
    }

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        return true;
    }

    @Override
    public void advance(float amount) {
        try {
            SectorAPI sector = Global.getSector();
            CampaignFleetAPI fleet = sector == null ? null : sector.getPlayerFleet();
            if (fleet == null) {
                return;
            }
            clockDays += sector.getClock() == null ? 0f : sector.getClock().convertToDays(amount);
            for (String body : JointHooks.drainFleetRequests()) {
                JointFleetRequest request = JointFleetRequest.decode(body);
                if (request != null) {
                    handle(request, fleet);
                }
            }
            retryDeferred(fleet);
            expireAsks();
            if (sector.isPaused()) {
                return;
            }
            realSeconds += amount;
            tickFollow(fleet);
            tickTrip(fleet);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointCampaignSteeringScript.class, "Coop joint steering frame failed", ex);
        }
    }

    // ---- requests --------------------------------------------------------------------------------

    private void handle(JointFleetRequest request, CampaignFleetAPI fleet) {
        JointFleetRequestGate.Decision decision = JointFleetRequestGate.decide(request,
                JointHooks.steeringConsent(), situation(fleet));
        switch (decision.outcome()) {
            case APPLIED -> apply(request, fleet);
            case ASKING -> {
                asking.put(request.seq(), request);
                askedAt.put(request.seq(), clockDays);
                say(request.describe(JointHooks.partnerName()) + " Answer on the Coop Options page.");
            }
            case DEFERRED -> deferred.add(request);
            default -> { }
        }
        reply(request.seq(), decision.outcome(), decision.reason());
    }

    /** The player's yes or no to an {@code ASKING} request. */
    public void answer(long seq, boolean yes) {
        JointFleetRequest request = asking.remove(seq);
        askedAt.remove(seq);
        if (request == null) {
            return;
        }
        CampaignFleetAPI fleet = Global.getSector() == null ? null : Global.getSector().getPlayerFleet();
        if (yes && fleet != null) {
            apply(request, fleet);
            reply(seq, JointFleetRequest.Outcome.APPLIED, "");
        } else {
            reply(seq, JointFleetRequest.Outcome.REFUSED, "declined");
        }
    }

    public List<JointFleetRequest> pendingAsks() {
        return Collections.unmodifiableList(new ArrayList<>(asking.values()));
    }

    /**
     * Follow on or off. Drives the main mod's {@code coop_follow} toggle when one is wired
     * ({@link JointHooks#setFollowToggle}); otherwise the built-in {@link JointFollowSteering}.
     */
    public void setFollowing(boolean on) {
        if (on) {
            trip = null;
        }
        if (JointHooks.switchFollow(on)) {
            follow.stop();
            return;
        }
        if (on) {
            follow.start();
        } else {
            follow.stop();
        }
    }

    public boolean following() {
        return JointHooks.hasFollowToggle() ? JointHooks.followOn() : follow.active();
    }

    private void retryDeferred(CampaignFleetAPI fleet) {
        if (deferred.isEmpty() || situation(fleet).busy()) {
            return;
        }
        List<JointFleetRequest> again = new ArrayList<>(deferred);
        deferred.clear();
        for (JointFleetRequest request : again) {
            handle(request, fleet);
        }
    }

    private void expireAsks() {
        Iterator<Map.Entry<Long, Float>> it = askedAt.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Float> entry = it.next();
            if (clockDays - entry.getValue() >= ASK_TIMEOUT_DAYS) {
                it.remove();
                asking.remove(entry.getKey());
                reply(entry.getKey(), JointFleetRequest.Outcome.CANCELLED, "no answer");
            }
        }
    }

    private void apply(JointFleetRequest request, CampaignFleetAPI fleet) {
        if (request.type().alwaysSafe() && following()) {
            // Always honoured, so say so: otherwise Follow Partner just goes quiet (issue #141).
            say(JointHooks.partnerName() + " asked you to "
                    + (request.type() == JointFleetRequest.Type.HOLD ? "hold" : "stop following")
                    + ", so Follow Partner is off.");
        }
        switch (request.type()) {
            case FOLLOW_ME -> setFollowing(true);
            case STOP_FOLLOWING -> setFollowing(false);
            case HOLD -> {
                setFollowing(false);
                trip = null;
                fleet.setMoveDestination(fleet.getLocation().x, fleet.getLocation().y);
            }
            case RALLY_TO_ME -> {
                SectorEntityToken partner = partnerFleet();
                if (partner != null && partner.getContainingLocation() == fleet.getContainingLocation()) {
                    fleet.setMoveDestination(partner.getLocation().x, partner.getLocation().y);
                    trip = request;
                } else if (partner != null) {
                    Global.getSector().layInCourseFor(partner);
                    trip = request;
                }
            }
            case MOVE_TO -> {
                fleet.setMoveDestination(request.x(), request.y());
                trip = request;
            }
            case GO_TO_ENTITY, INTERCEPT -> {
                SectorEntityToken target = Global.getSector().getEntityById(request.entityId());
                if (target != null) {
                    Global.getSector().layInCourseFor(target);
                    if (target.getContainingLocation() == fleet.getContainingLocation()) {
                        fleet.setMoveDestination(target.getLocation().x, target.getLocation().y);
                    }
                    trip = request;
                }
            }
        }
        CoopLog.info(JointCampaignSteeringScript.class, "Coop joint steering applied " + request.type()
                + " seq " + request.seq());
    }

    private JointFleetRequestGate.Situation situation(CampaignFleetAPI fleet) {
        CampaignUIAPI ui = Global.getSector().getCampaignUI();
        boolean busy = (ui != null && ui.isShowingDialog()) || fleet.getBattle() != null
                || fleet.isInHyperspaceTransition();
        SectorEntityToken partner = partnerFleet();
        boolean same = partner != null && partner.getContainingLocation() == fleet.getContainingLocation();
        return new JointFleetRequestGate.Situation(busy, same);
    }

    // ---- movement --------------------------------------------------------------------------------

    private void tickFollow(CampaignFleetAPI fleet) {
        if (!follow.active()) {
            return;
        }
        SectorEntityToken partner = partnerFleet();
        if (partner == null) {
            return;
        }
        Vector2f dest = fleet.getMoveDestination();
        CampaignUIAPI ui = Global.getSector().getCampaignUI();
        Vector2f pv = partner.getVelocity();
        JointFollowSteering.Command command = follow.step(new JointFollowSteering.Input(fleet.getLocation().x,
                fleet.getLocation().y, dest == null ? fleet.getLocation().x : dest.x,
                dest == null ? fleet.getLocation().y : dest.y, partner.getLocation().x, partner.getLocation().y,
                pv == null ? 0f : pv.x, pv == null ? 0f : pv.y,
                partner.getContainingLocation() == fleet.getContainingLocation(),
                ui != null && ui.isPlayerFleetFollowingMouse(), realSeconds));
        switch (command.kind()) {
            case MOVE -> fleet.setMoveDestination(command.x(), command.y());
            case COURSE_TO_PARTNER -> Global.getSector().layInCourseFor(partner);
            case PAUSED_BY_PLAYER -> say("Following paused while you steer");
            default -> { }
        }
    }

    private void tickTrip(CampaignFleetAPI fleet) {
        if (trip == null) {
            return;
        }
        float tx = trip.x();
        float ty = trip.y();
        if (trip.type() == JointFleetRequest.Type.RALLY_TO_ME) {
            SectorEntityToken partner = partnerFleet();
            if (partner == null) {
                return;
            }
            tx = partner.getLocation().x;
            ty = partner.getLocation().y;
        } else if (trip.type() != JointFleetRequest.Type.MOVE_TO) {
            return; // course-based trips finish when vanilla's course does
        }
        if (Math.hypot(fleet.getLocation().x - tx, fleet.getLocation().y - ty) <= ARRIVE_DISTANCE) {
            reply(trip.seq(), JointFleetRequest.Outcome.DONE, "");
            trip = null;
        }
    }

    /** The partner's fleet as this client sees it: the Phase 33 mirror, searched here then in hyperspace. */
    static SectorEntityToken partnerFleet() {
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return null;
        }
        LocationAPI here = sector.getPlayerFleet() == null ? null : sector.getPlayerFleet().getContainingLocation();
        SectorEntityToken found = findMirror(here);
        return found != null ? found : findMirror(sector.getHyperspace());
    }

    private static SectorEntityToken findMirror(LocationAPI location) {
        if (location == null) {
            return null;
        }
        for (CampaignFleetAPI fleet : location.getFleets()) {
            if (JointRosterReader.isPartnerMirror(fleet)) {
                return fleet;
            }
        }
        return null;
    }

    private static void reply(long seq, JointFleetRequest.Outcome outcome, String reason) {
        JointHooks.send(JointWire.JOINT_FLEET_REPLY,
                JointFleetRequest.encodeReply(new JointFleetRequest.Reply(seq, outcome, reason)));
    }

    private static void say(String text) {
        CampaignUIAPI ui = Global.getSector() == null ? null : Global.getSector().getCampaignUI();
        if (ui != null) {
            ui.addMessage(text);
        }
    }
}
