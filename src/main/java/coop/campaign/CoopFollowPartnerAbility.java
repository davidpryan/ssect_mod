package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.impl.campaign.abilities.BaseToggleAbility;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;

/**
 * Archon track: "Follow Partner". While on, the player's fleet keeps itself within
 * {@link CoopFollowPartner#CLOSE_ENOUGH} of the partner's fleet in the same star system or in
 * hyperspace, so the partner's fights pull it in (with Fight Alongside on) without anyone having to
 * fly in formation by hand.
 *
 * <p>Local only, like {@code coop_ally}: listed in {@code CoopAbilityArbiter.LOCAL_ABILITIES}, so
 * turning it on never toggles the partner's copy. It steers through
 * {@code setMoveDestinationOverride}, only while the fleet is farther than the follow ring, and
 * not for two seconds after any mouse click, so the player can always take the helm. It does not follow
 * through a jump point; the follower waits until both fleets are in one location again.
 */
public class CoopFollowPartnerAbility extends BaseToggleAbility {

    /** Matches the {@code abilities.csv} row. A compile-time constant so readers inline it. */
    public static final String ABILITY_ID = "coop_follow";

    private boolean warned;
    private float yield;
    private float distance = CoopFollowPartner.CLOSE_ENOUGH;
    private float sinceDistanceRead = Float.MAX_VALUE;

    @Override
    protected void activateImpl() {
        warned = false;
        sinceDistanceRead = Float.MAX_VALUE;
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
            yield = CoopFollowPartner.yieldLeft(yield, amount, mouseDown());
            if (yield > 0f) {
                return; // the player is steering
            }
            SectorEntityToken partner = findPartner(self.getContainingLocation());
            if (partner == null) {
                return;
            }
            float[] to = CoopFollowPartner.steerTarget(self.getLocation().x, self.getLocation().y,
                    partner.getLocation().x, partner.getLocation().y, distance);
            if (to != null) {
                // Not setMoveDestination: the fleet controller rewrites that every frame
                // (CampaignFleetAPI javadoc). The override beats AI and player input, which is why
                // a click pauses following above.
                self.setMoveDestinationOverride(to[0], to[1]);
            }
        } catch (RuntimeException | LinkageError ex) {
            if (!warned) {
                warned = true;
                CoopLog.warn(CoopFollowPartnerAbility.class, "Coop follow-partner frame failed", ex);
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
        // Nothing held: the fleet keeps whatever destination it last had, as after any click.
    }

    @Override
    protected void cleanupImpl() {
        // As above.
    }

    @Override
    public boolean hasTooltip() {
        return true;
    }

    @Override
    public void createTooltip(TooltipMakerAPI tooltip, boolean expanded) {
        tooltip.addTitle("Follow Partner");
        tooltip.addPara("While this is on, your fleet stays close to your co-op partner's fleet in the"
                + " same system or in hyperspace. Inside that range you steer as usual.", 10f);
        tooltip.addPara("Pair it with Fight Alongside so your partner's battles pull your fleet in.",
                10f);
        tooltip.addPara("It does not follow through jump points. Your fleet waits until you are both"
                + " in the same place again.", 10f);
    }
}
