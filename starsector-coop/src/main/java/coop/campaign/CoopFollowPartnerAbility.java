package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.JumpPointAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.listeners.ListenerUtil;
import com.fs.starfarer.api.impl.campaign.GateEntityPlugin;
import com.fs.starfarer.api.impl.campaign.JumpPointInteractionDialogPluginImpl;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.rulecmd.missions.GateCMD;
import com.fs.starfarer.api.util.Misc;
import com.fs.starfarer.api.impl.campaign.abilities.BaseToggleAbility;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopMirrorTags;
import coop.ui.CoopFeed;
import coop.ui.CoopPartnerWatch;
import coop.util.CoopLog;
import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.util.vector.Vector2f;

/**
 * Archon track: "Follow Partner". While on, the player's fleet keeps station behind the partner's
 * fleet in the same star system or in hyperspace, so the partner's fights pull it in (with Fight
 * Alongside on) without anyone having to fly in formation by hand.
 *
 * <p>Local only, like {@code coop_ally}: listed in {@code CoopAbilityArbiter.LOCAL_ABILITIES}, so
 * turning it on never toggles the partner's copy. {@link CoopFollowSteering} decides each frame; this
 * class only reads the two fleets and carries out its command. It steers through
 * {@code setMoveDestinationOverride} (on an AI fleet {@code setMoveDestination} is rewritten every
 * frame, per the CampaignFleetAPI javadoc, and the override also beats player input), continuously while the partner is moving and only from
 * outside the follow ring while they are stopped. The override writes the fleet's own move
 * destination, which persists once steering stops, so on letting go the fleet coasts to a stop at the
 * last aim point; the release still sets it explicitly. Any click hands over the helm (see
 * {@link CoopFollowSteering}).
 *
 * <p>When the partner leaves this location, {@link CoopFollowJump} flies the fleet to the jump point
 * or gate they took and jumps with vanilla's own calls (issue #141), only while the toggle is on.
 */
public class CoopFollowPartnerAbility extends BaseToggleAbility {

    /** Matches the {@code abilities.csv} row. A compile-time constant so readers inline it. */
    public static final String ABILITY_ID = "coop_follow";

    private boolean warned;
    /**
     * Unused since the steering moved into {@link CoopFollowSteering}. Kept because this ability is
     * saved with the fleet, and a save that has the field must still load.
     */
    @SuppressWarnings("unused")
    private float yield;
    private float distance = CoopFollowPartner.CLOSE_ENOUGH;
    private float sinceDistanceRead = Float.MAX_VALUE;
    /** Not saved: a loaded game starts a fresh controller. */
    private transient CoopFollowSteering steering;
    /** Not saved either: after a load nothing is chased until the partner next changes location. */
    private transient CoopFollowJump jump;

    private static final Color NOTICE_COLOR = new Color(150, 200, 255);

    private CoopFollowSteering steering() {
        if (steering == null) {
            steering = new CoopFollowSteering();
        }
        return steering;
    }

    private CoopFollowJump jump() {
        if (jump == null) {
            jump = new CoopFollowJump();
        }
        return jump;
    }

    @Override
    protected void activateImpl() {
        warned = false;
        sinceDistanceRead = Float.MAX_VALUE;
        steering().reset();
        jump().reset(true);
    }

    @Override
    protected void applyEffect(float amount, float level) {
        try {
            CampaignFleetAPI self = getFleet();
            if (self == null || !self.isPlayerFleet() || level <= 0f) {
                return;
            }
            sinceDistanceRead += amount;
            if (sinceDistanceRead > 5f) { // a change on the options page applies within a few seconds
                sinceDistanceRead = 0f;
                distance = CoopFollowPartner.parseDistance(
                        coop.config.CoopOptionsStore.system().raw(coop.config.CoopOptionsRegistry.FOLLOW_DISTANCE));
            }
            LocationAPI where = self.getContainingLocation();
            CampaignFleetAPI partner = findPartner(self);
            LocationAPI partnerWhere = partner == null ? null : partner.getContainingLocation();
            boolean mouse = mouseDown();
            CoopFollowJump.Command hop = jump().step(jumpFrame(amount, self, where, partner, partnerWhere, mouse));
            if (partner == null || partnerWhere != where) {
                CoopFollowSteering.Command lost = steering().partnerLost(where);
                if (hop.kind() == CoopFollowJump.Kind.NONE) {
                    carryOut(self, lost);
                }
                carryOutHop(self, hop, partnerWhere);
                return;
            }
            Vector2f own = self.getVelocity();
            Vector2f theirs = partner.getVelocity();
            carryOut(self, steering().step(new CoopFollowSteering.Frame(amount, where,
                    self.getLocation().x, self.getLocation().y,
                    own == null ? 0f : own.x, own == null ? 0f : own.y, self.getAcceleration(),
                    partner.getLocation().x, partner.getLocation().y,
                    theirs == null ? 0f : theirs.x, theirs == null ? 0f : theirs.y,
                    distance, mouse)));
        } catch (RuntimeException | LinkageError ex) {
            if (!warned) {
                warned = true;
                CoopLog.warn(CoopFollowPartnerAbility.class, "Coop follow-partner frame failed", ex);
            }
        }
    }

    private static void carryOut(CampaignFleetAPI self, CoopFollowSteering.Command command) {
        if (coop.debug.CoopTestBurst.recording()) {
            coop.debug.CoopTestBurst.note("follow.cmd", command.kind().ordinal());
            coop.debug.CoopTestBurst.note("follow.x", command.x());
            coop.debug.CoopTestBurst.note("follow.y", command.y());
        }
        switch (command.kind()) {
            case STEER -> self.setMoveDestinationOverride(command.x(), command.y());
            case RELEASE -> self.setMoveDestination(command.x(), command.y());
            default -> {
            }
        }
    }

    private static boolean mouseDown() {
        try {
            return org.lwjgl.input.Mouse.isButtonDown(0) || org.lwjgl.input.Mouse.isButtonDown(1);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /**
     * The partner's mirror fleet wherever it is, or null: the one {@link CoopPartnerWatch} and the
     * mirror handle track (so a stale copy in this location cannot stand in for the live one), else
     * a live tagged fleet in this location.
     */
    static CampaignFleetAPI findPartner(CampaignFleetAPI self) {
        CampaignFleetAPI watched = CoopPartnerWatch.currentFleet();
        if (isLivePartner(watched, self)) {
            return watched;
        }
        CampaignFleetAPI published = CoopGuestMirrorHandle.current();
        if (isLivePartner(published, self)) {
            return published;
        }
        return findPartner(self == null ? null : self.getContainingLocation(), self);
    }

    /** A live partner mirror fleet in this location, or null. */
    static CampaignFleetAPI findPartner(LocationAPI where, CampaignFleetAPI self) {
        if (where == null) {
            return null;
        }
        for (CampaignFleetAPI fleet : where.getFleets()) {
            if (isLivePartner(fleet, self)) {
                return fleet;
            }
        }
        return null;
    }

    private static boolean isLivePartner(CampaignFleetAPI fleet, CampaignFleetAPI self) {
        return fleet != null && fleet != self && fleet.isAlive() && fleet.getContainingLocation() != null
                && fleet.getMemoryWithoutUpdate() != null
                && fleet.getMemoryWithoutUpdate().getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG);
    }

    // ---- following through jump points and gates (issue #141) --------------------------------------

    private static CoopFollowJump.Frame jumpFrame(float amount, CampaignFleetAPI self, LocationAPI where,
                                                  CampaignFleetAPI partner, LocationAPI partnerWhere,
                                                  boolean mouse) {
        CampaignUIAPI ui = Global.getSector() == null ? null : Global.getSector().getCampaignUI();
        boolean busy = self.isInHyperspaceTransition() || self.getBattle() != null
                || (ui != null && ui.isShowingDialog());
        float fuel = self.getCargo() == null ? 0f : self.getCargo().getFuel();
        float px = partner == null ? Float.NaN : partner.getLocation().x;
        float py = partner == null ? Float.NaN : partner.getLocation().y;
        return new CoopFollowJump.Frame(amount, where, self.getLocation().x, self.getLocation().y, partnerWhere,
                px, py, mouse, busy, where != null && where.isHyperspace(), fuel,
                () -> transits(self, where, partnerWhere));
    }

    /** Every jump point and gate in {@code where}, read the way vanilla's dialog and gate read them. */
    static List<CoopFollowJump.Transit> transits(CampaignFleetAPI self, LocationAPI where, LocationAPI partnerWhere) {
        List<CoopFollowJump.Transit> out = new ArrayList<>();
        if (where == null || partnerWhere == null) {
            return out;
        }
        float reachExtra = self.getRadius() + CoopFollowJump.REACH_MARGIN;
        for (SectorEntityToken entity : where.getJumpPoints()) {
            if (!(entity instanceof JumpPointAPI jp) || jp.isWormhole() || jp.getDestinations() == null) {
                continue; // a wormhole needs its scanner and its own dialog
            }
            JumpPointAPI.JumpDestination direct = null;
            JumpPointAPI.JumpDestination hyper = null;
            for (JumpPointAPI.JumpDestination dest : jp.getDestinations()) {
                SectorEntityToken to = dest == null ? null : dest.getDestination();
                LocationAPI toWhere = to == null ? null : to.getContainingLocation();
                if (toWhere == null) {
                    continue;
                }
                if (toWhere == partnerWhere && direct == null) {
                    direct = dest;
                }
                if (toWhere.isHyperspace() && hyper == null) {
                    hyper = dest;
                }
            }
            if (direct == null && hyper == null) {
                continue;
            }
            boolean unstable = jp.getMemoryWithoutUpdate() != null
                    && jp.getMemoryWithoutUpdate().getBoolean(JumpPointInteractionDialogPluginImpl.UNSTABLE_KEY);
            out.add(new CoopFollowJump.Transit(jp, direct != null ? direct : hyper, CoopFollowJump.Via.JUMP_POINT,
                    jp.getName(), jp.getLocation().x, jp.getLocation().y, jp.getRadius() + reachExtra,
                    direct != null, hyper != null, !unstable, jumpPointFuelCost(self, jp)));
        }
        SectorEntityToken farGate = firstGate(partnerWhere);
        if (farGate != null && !where.isHyperspace()) {
            boolean canUse = GateEntityPlugin.canUseGates();
            for (SectorEntityToken gate : where.getEntitiesWithTag(Tags.GATE)) {
                if (gate == null || gate == farGate) {
                    continue;
                }
                boolean usable = canUse && GateEntityPlugin.isScanned(gate) && GateEntityPlugin.isScanned(farGate);
                out.add(new CoopFollowJump.Transit(gate, farGate, CoopFollowJump.Via.GATE, gate.getName(),
                        gate.getLocation().x, gate.getLocation().y, gate.getRadius() + reachExtra,
                        true, false, usable, GateCMD.computeFuelCost(farGate)));
            }
        }
        return out;
    }

    private static SectorEntityToken firstGate(LocationAPI where) {
        if (where == null || where.isHyperspace()) {
            return null;
        }
        List<SectorEntityToken> gates = where.getEntitiesWithTag(Tags.GATE);
        return gates == null || gates.isEmpty() ? null : gates.get(0);
    }

    /** {@code JumpPointInteractionDialogPluginImpl.init}: a light-year's fuel, at least 1; free from hyperspace. */
    static float jumpPointFuelCost(CampaignFleetAPI self, JumpPointAPI jp) {
        if (jp.isInHyperspace()) {
            return 0f;
        }
        float cost = self.getLogistics() == null ? 0f : self.getLogistics().getFuelCostPerLightYear();
        float rounded = Math.round(cost);
        if (cost > 0 && rounded <= 0) {
            rounded = 1;
        }
        return rounded;
    }

    private static void carryOutHop(CampaignFleetAPI self, CoopFollowJump.Command hop, LocationAPI partnerWhere) {
        if (coop.debug.CoopTestBurst.recording() && hop.kind() != CoopFollowJump.Kind.NONE) {
            coop.debug.CoopTestBurst.note("follow.hop", hop.kind().ordinal());
        }
        CoopFollowJump.Transit t = hop.transit();
        switch (hop.kind()) {
            case STEER -> self.setMoveDestinationOverride(t.x(), t.y());
            case RELEASE -> self.setMoveDestination(self.getLocation().x, self.getLocation().y);
            case JUMP -> transit(self, t);
            default -> {
            }
        }
        if (hop.notice() != null) {
            notice(hop.notice(), t, partnerWhere);
        }
    }

    /**
     * The same calls vanilla makes: the jump-point dialog's "Order a jump" and the gate's "Initiate
     * transit" ({@code JumpPointInteractionDialogPluginImpl.optionSelected}, {@code GateCMD}).
     */
    private static void transit(CampaignFleetAPI self, CoopFollowJump.Transit t) {
        SectorAPI sector = Global.getSector();
        SectorEntityToken from = (SectorEntityToken) t.entity();
        if (t.via() == CoopFollowJump.Via.JUMP_POINT) {
            if (sector.getUIData() != null && sector.getUIData().getCourseTarget() == from) {
                sector.getCampaignUI().clearLaidInCourse();
            }
            sector.doHyperspaceTransition(self, from, (JumpPointAPI.JumpDestination) t.target());
            self.getCargo().removeFuel(t.fuelCost());
        } else {
            SectorEntityToken to = (SectorEntityToken) t.target();
            self.getCargo().removeFuel(t.fuelCost());
            sector.doHyperspaceTransition(self, from, new JumpPointAPI.JumpDestination(to, null), 2f);
            float distLY = Misc.getDistanceLY(to, from);
            if (to.getCustomPlugin() instanceof GateEntityPlugin plugin) {
                plugin.showBeingUsed(distLY);
            }
            if (from.getCustomPlugin() instanceof GateEntityPlugin plugin) {
                plugin.showBeingUsed(distLY);
            }
            ListenerUtil.reportFleetTransitingGate(self, from, to);
        }
        CoopLog.info(CoopFollowPartnerAbility.class, "Coop Follow Partner jumped after the partner via "
                + t.via() + " " + t.label());
    }

    private static void notice(CoopFollowJump.Notice notice, CoopFollowJump.Transit t, LocationAPI partnerWhere) {
        String there = partnerWhere == null ? "your partner" : partnerWhere.getName();
        String text = switch (notice) {
            case HEADING -> "Follow Partner: following your partner to " + there
                    + (t == null || t.label() == null ? "." : " through " + t.label() + ".");
            case NO_FUEL -> "Follow Partner: not enough fuel to follow your partner to " + there + ".";
            case GATE_LOCKED -> "Follow Partner: your partner went through a gate your fleet cannot use.";
            case NO_ROUTE -> "Follow Partner: no jump point here leads to " + there
                    + ". Your fleet waits until you are together again.";
            case CANCELLED_BY_CLICK -> "Follow Partner: you took the helm, so your fleet will not follow"
                    + " this jump. It follows your partner's next one.";
            case JUMP_FAILED -> "Follow Partner: the jump after your partner did not happen.";
        };
        CoopFeed.post(text, NOTICE_COLOR);
        CoopLog.info(CoopFollowPartnerAbility.class, "Coop Follow Partner " + notice + " toward " + there);
    }

    @Override
    protected void deactivateImpl() {
        // Switched off mid-follow: the fleet carries on to its last aim point and stops there.
        try {
            CampaignFleetAPI self = getFleet();
            if (self != null && self.isPlayerFleet()) {
                carryOut(self, steering().stop(self.getContainingLocation()));
                carryOutHop(self, jump().stop(), null);
            } else {
                steering().reset();
                jump().reset(false);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFollowPartnerAbility.class, "Coop follow-partner stop failed", ex);
        }
    }

    @Override
    protected void cleanupImpl() {
        steering().reset(); // the ability is being removed: nothing to hand back
        jump().reset(false);
    }

    @Override
    public boolean hasTooltip() {
        return true;
    }

    @Override
    public void createTooltip(TooltipMakerAPI tooltip, boolean expanded) {
        tooltip.addTitle("Follow Partner");
        tooltip.addPara("While this is on, your fleet keeps pace behind your co-op partner's fleet in the"
                + " same system or in hyperspace. Click anywhere to steer yourself: following waits while"
                + " you stay within range and picks up again once you leave it.", 10f);
        tooltip.addPara("Pair it with Fight Alongside so your partner's battles pull your fleet in.",
                10f);
        tooltip.addPara("When your partner jumps, your fleet flies to the same jump point or gate and"
                + " jumps after them, paying its own fuel. A click cancels that jump. Without the fuel, or"
                + " at a gate your fleet cannot use, it waits and tells you why.", 10f);
    }
}
