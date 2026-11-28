package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.impl.campaign.abilities.BaseToggleAbility;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;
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
 * {@link CoopFollowSteering}). It does not follow
 * through a jump point; the follower waits until both fleets are in one location again.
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

    private CoopFollowSteering steering() {
        if (steering == null) {
            steering = new CoopFollowSteering();
        }
        return steering;
    }

    @Override
    protected void activateImpl() {
        warned = false;
        sinceDistanceRead = Float.MAX_VALUE;
        steering().reset();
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
            CampaignFleetAPI partner = findPartner(where);
            if (partner == null) {
                carryOut(self, steering().partnerLost(where));
                return;
            }
            Vector2f own = self.getVelocity();
            Vector2f theirs = partner.getVelocity();
            carryOut(self, steering().step(new CoopFollowSteering.Frame(amount, where,
                    self.getLocation().x, self.getLocation().y,
                    own == null ? 0f : own.x, own == null ? 0f : own.y, self.getAcceleration(),
                    partner.getLocation().x, partner.getLocation().y,
                    theirs == null ? 0f : theirs.x, theirs == null ? 0f : theirs.y,
                    distance, mouseDown())));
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

    /** The partner's mirror fleet in this location, or null. */
    static CampaignFleetAPI findPartner(LocationAPI where) {
        if (where == null) {
            return null;
        }
        for (CampaignFleetAPI fleet : where.getFleets()) {
            if (fleet != null && fleet.getMemoryWithoutUpdate() != null
                    && fleet.getMemoryWithoutUpdate().getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG)) {
                return fleet;
            }
        }
        return null;
    }

    @Override
    protected void deactivateImpl() {
        // Switched off mid-follow: the fleet carries on to its last aim point and stops there.
        try {
            CampaignFleetAPI self = getFleet();
            if (self != null && self.isPlayerFleet()) {
                carryOut(self, steering().stop(self.getContainingLocation()));
            } else {
                steering().reset();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFollowPartnerAbility.class, "Coop follow-partner stop failed", ex);
        }
    }

    @Override
    protected void cleanupImpl() {
        steering().reset(); // the ability is being removed: nothing to hand back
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
        tooltip.addPara("It does not follow through jump points. Your fleet waits until you are both"
                + " in the same place again.", 10f);
    }
}
