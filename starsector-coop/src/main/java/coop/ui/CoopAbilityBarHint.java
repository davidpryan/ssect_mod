package coop.ui;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.util.CoopLog;

/**
 * Tells the player once, in the campaign message feed, that a vanilla ability moved off ability bar 1
 * to make room for a co-op one. A new character's first bar is already full of vanilla abilities by
 * the time the third co-op ability is added; the co-op ability goes on bar 1 regardless (see
 * {@code CoopModPlugin.ensureAbilitySlot}) and the player is told where the moved one went.
 *
 * <p>Same deferral as {@link CoopCampaignNotice}: {@code onGameLoad} runs before the campaign UI takes
 * messages, so it waits a few frames and gives up after {@link #GIVE_UP_MILLIS}. Transient, so it is
 * never written into a save. Every engine call is wrapped.
 */
public final class CoopAbilityBarHint implements EveryFrameScript {

    static final int FRAMES_BEFORE_FIRST_SHOW = 3;
    static final long GIVE_UP_MILLIS = 60_000L;

    private final String message;
    private final long startedAtMillis;
    private int ticks;
    private boolean done;

    CoopAbilityBarHint(String message, long startedAtMillis) {
        this.message = message;
        this.startedAtMillis = startedAtMillis;
    }

    /** The feed line when {@code abilityName} took a bar 1 slot and {@code movedName} moved. */
    public static String movedMessage(String abilityName, String movedName, int movedToBar) {
        return abilityName + " is on ability bar 1. To make room, " + movedName
                + " moved to ability bar " + movedToBar
                + " (switch bars with the buttons at the left end of the ability bar).";
    }

    /** Queues the moved-ability line; nothing for a blank name or no sector. */
    public static void installMoved(SectorAPI sector, String abilityName, String movedName, int movedToBar) {
        if (sector == null || abilityName == null || abilityName.isBlank() || movedName == null) {
            return;
        }
        try {
            sector.addTransientScript(new CoopAbilityBarHint(
                    movedMessage(abilityName, movedName, movedToBar), System.currentTimeMillis()));
        } catch (Exception | LinkageError ex) {
            CoopLog.warn(CoopAbilityBarHint.class, "Coop could not queue the ability bar hint", ex);
        }
    }

    @Override
    public boolean isDone() {
        return done;
    }

    @Override
    public boolean runWhilePaused() {
        return true;
    }

    @Override
    public void advance(float amount) {
        if (done) {
            return;
        }
        if (System.currentTimeMillis() - startedAtMillis > GIVE_UP_MILLIS) {
            done = true;
            return;
        }
        if (++ticks <= FRAMES_BEFORE_FIRST_SHOW) {
            return;
        }
        try {
            if (Global.getCurrentState() != GameState.CAMPAIGN) {
                return;
            }
            CampaignUIAPI ui = Global.getSector().getCampaignUI();
            if (ui == null) {
                return;
            }
            ui.addMessage(message);
            CoopLog.info(CoopAbilityBarHint.class, "Coop ability bar hint shown: " + message);
            done = true;
        } catch (Exception | LinkageError ex) {
            done = true;
            CoopLog.warn(CoopAbilityBarHint.class, "Coop could not show the ability bar hint", ex);
        }
    }
}
