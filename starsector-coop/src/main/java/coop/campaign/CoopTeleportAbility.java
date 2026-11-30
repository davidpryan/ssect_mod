package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.impl.campaign.abilities.BaseDurationAbility;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import coop.util.CoopGuard;
import coop.util.CoopLog;

/**
 * Archon track: "Teleport to Partner" on the ability bar. One press moves your fleet beside your
 * partner's, wherever they are; see {@link CoopTeleport} for who decides and where it lands.
 *
 * <p>A one-shot with no duration: the press runs {@link #activateImpl} and the ability turns itself
 * off in the same call, which starts the one-day cooldown from {@code abilities.csv}. A refused
 * press gives the cooldown back: at once when this machine refuses it, and through
 * {@link #refundCooldown} when the host's "no" (or no answer) comes later.
 *
 * <p>Local, like the other co-op buttons: listed in {@code CoopAbilityArbiter.LOCAL_ABILITIES},
 * because the host's say rides {@code TELEPORT_REQUEST} rather than {@code ABILITY_ACTIVATE}.
 * Saved with the fleet; its one field is transient, so a save never holds it.
 */
public class CoopTeleportAbility extends BaseDurationAbility {

    /** Matches the {@code abilities.csv} row. */
    public static final String ABILITY_ID = "coop_teleport";

    /** Set while a press is being refused: the cooldown is written after {@link #activateImpl}. */
    private transient boolean refundOnDeactivate;

    @Override
    protected void activateImpl() {
        refundOnDeactivate = true;
        try {
            CampaignFleetAPI fleet = getFleet();
            if (fleet == null || !fleet.isPlayerFleet()) {
                return;
            }
            CoopTeleport teleport = CoopTeleport.active();
            if (teleport == null) {
                return;
            }
            refundOnDeactivate = teleport.press() == CoopTeleport.Outcome.REFUSED;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopTeleportAbility.class, "Coop teleport press failed", ex);
        }
    }

    @Override
    protected void applyEffect(float amount, float level) {
    }

    @Override
    protected void deactivateImpl() {
        if (refundOnDeactivate) {
            refundOnDeactivate = false;
            cooldownLeft = 0f;
        }
    }

    @Override
    protected void cleanupImpl() {
    }

    /** A refusal that arrived after the press: the button is usable again at once. */
    public void refundCooldown() {
        cooldownLeft = 0f;
    }

    @Override
    public boolean isUsable() {
        // Issue #110: the ability bar asks this every frame. A teleport model that throws shows the
        // button as not usable for that frame (one rate-limited WARN) rather than ending the game.
        return super.isUsable() && CoopGuard.test(CoopTeleportAbility.class, "teleport usable check", () -> {
            CoopTeleport teleport = CoopTeleport.active();
            return teleport != null && teleport.canPress();
        }, false);
    }

    @Override
    public boolean hasTooltip() {
        return true;
    }

    @Override
    public void createTooltip(TooltipMakerAPI tooltip, boolean expanded) {
        tooltip.addTitle("Teleport to Partner");
        tooltip.addPara("Jump your fleet straight to your co-op partner's fleet, in this system, in"
                + " another one or out in hyperspace. Free: no fuel, supplies or combat readiness.", 10f);
        tooltip.addPara("Join partner at station: while your partner is docked at a market, it takes"
                + " you there and docks you too, so you can both use it. The shop serves one of you at a"
                + " time.", 10f);
        tooltip.addPara("Otherwise not while either of you is in a battle, a dialog or a menu. After a"
                + " jump it needs a day to recharge; a jump that does not happen costs nothing.", 10f);
        CoopGuard.run(CoopTeleportAbility.class, "teleport tooltip", () -> {
            CoopTeleport teleport = CoopTeleport.active();
            if (teleport != null && teleport.waiting()) {
                tooltip.addPara("Waiting for your partner's game to answer.", 10f);
            }
        });
    }
}
