package coop.fleet;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.characters.AbilityPlugin;
import com.fs.starfarer.api.fleet.FleetMemberViewAPI;
import com.fs.starfarer.api.loading.AbilitySpecAPI;
import com.fs.starfarer.api.util.Misc;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Engine half of fork issue #8: reads which travel abilities are visibly running on the local
 * player's fleet, and draws the partner's on their mirror the way vanilla draws them on a real fleet.
 * The rules are in {@link CoopPartnerTravel}.
 *
 * <p>The view shifts copy the values in vanilla's {@code SustainedBurnAbility}, {@code EmergencyBurnAbility}
 * and {@code GoDarkAbility}. A shifter holds a source only while it is shifted every frame and fades
 * it out on its own afterwards, which is why {@link #draw} runs from the mirror's per-frame motion
 * pass and nothing has to be undone when an ability stops. Sensor Burst has no view shift; it only
 * gets its floating label.
 *
 * <p>Cosmetic: every engine read is guarded, and a failure draws nothing.
 */
public final class CoopTravelVisuals {

    private static final String SOURCE = "coop_partner_travel_";
    private static final Color EMERGENCY_CONTRAIL = new Color(250, 150, 100, 255);
    private static final Color DARK = new Color(0, 0, 0, 0);

    private CoopTravelVisuals() {
    }

    /** The tick's travel field for this fleet's running abilities, or "" for none. */
    public static String capture(CampaignFleetAPI fleet) {
        if (fleet == null) {
            return "";
        }
        List<String> on = new ArrayList<>(CoopPartnerTravel.IDS.size());
        for (String id : CoopPartnerTravel.IDS) {
            try {
                AbilityPlugin ability = fleet.getAbility(id);
                if (ability != null && CoopPartnerTravel.shows(id, ability.isActive(), ability.getLevel())) {
                    on.add(id);
                }
            } catch (RuntimeException | LinkageError ignored) {
                // One unreadable ability never hides the others.
            }
        }
        return CoopPartnerTravel.encode(on);
    }

    /** Re-applies the running abilities' view shifts to the mirror; call every frame. */
    public static void draw(CampaignFleetAPI mirror, Set<String> running) {
        if (mirror == null || running == null || running.isEmpty()) {
            return;
        }
        try {
            List<FleetMemberViewAPI> views = mirror.getViews();
            if (views == null) {
                return;
            }
            for (FleetMemberViewAPI view : views) {
                if (view == null) {
                    continue;
                }
                if (running.contains(CoopPartnerTravel.SUSTAINED_BURN)) {
                    String id = SOURCE + CoopPartnerTravel.SUSTAINED_BURN;
                    view.getContrailColor().shift(id, view.getEngineColor().getBase(), 1f, 1f, 0.5f);
                    view.getEngineGlowSizeMult().shift(id, 1.5f, 1f, 1f, 1f);
                    view.getEngineHeightMult().shift(id, 3f, 1f, 1f, 1f);
                    view.getEngineWidthMult().shift(id, 2f, 1f, 1f, 1f);
                }
                if (running.contains(CoopPartnerTravel.EMERGENCY_BURN)) {
                    String id = SOURCE + CoopPartnerTravel.EMERGENCY_BURN;
                    view.getContrailColor().shift(id, EMERGENCY_CONTRAIL, 1f, 1f, 0.75f);
                    view.getEngineGlowSizeMult().shift(id, 2f, 1f, 1f, 1f);
                    view.getEngineHeightMult().shift(id, 5f, 1f, 1f, 1f);
                    view.getEngineWidthMult().shift(id, 3f, 1f, 1f, 1f);
                }
                if (running.contains(CoopPartnerTravel.GO_DARK)) {
                    String id = SOURCE + CoopPartnerTravel.GO_DARK;
                    view.getContrailColor().shift(id, DARK, 1f, 1f, 1f);
                    view.getContrailDurMult().shift(id, 0f, 1f, 1f, 1f);
                    view.getEngineGlowSizeMult().shift(id, 0.5f, 1f, 1f, 1f);
                    view.getEngineHeightMult().shift(id, 0.5f, 1f, 1f, 1f);
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Cosmetic, on a per-frame path.
        }
    }

    /**
     * The label and sound vanilla shows over a fleet whose ability switches on, for each id that just
     * did, when the mirror is in view.
     */
    public static void announce(CampaignFleetAPI mirror, Set<String> switchedOn) {
        if (mirror == null || switchedOn == null || switchedOn.isEmpty()) {
            return;
        }
        try {
            if (!mirror.isInCurrentLocation() || !mirror.isVisibleToPlayerFleet()) {
                return;
            }
            for (String id : switchedOn) {
                AbilitySpecAPI spec = Global.getSettings().getAbilitySpec(id);
                if (spec == null) {
                    continue;
                }
                String label = CoopPartnerTravel.label(id, spec.getName());
                if (!label.isEmpty()) {
                    mirror.addFloatingText(label, Misc.setAlpha(mirror.getIndicatorColor(), 255), 0.5f);
                }
                String sound = spec.getWorldOn();
                if (sound != null && !sound.isEmpty()) {
                    Global.getSoundPlayer().playSound(sound, 1f, 1f, mirror.getLocation(), mirror.getVelocity());
                }
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Cosmetic.
        }
    }
}
