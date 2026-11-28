package coop.ui;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.util.CoopLog;

/**
 * Tells the player once, in the campaign message feed, that a co-op ability landed on an ability bar
 * other than the first. A new character's first bar is already full of vanilla abilities by the time
 * the third co-op ability is added, so it goes to bar 2, where it is easy to miss.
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

    /** The feed line for an ability placed on {@code barNumber} (1-based). */
    public static String message(String abilityName, int barNumber) {
        return abilityName + " is on ability bar " + barNumber
                + ". Switch bars with the buttons at the left end of the ability bar.";
    }

    /** Queues the hint; nothing for bar 1 or a blank name. */
    public static void install(SectorAPI sector, String abilityName, int barNumber) {
        if (sector == null || abilityName == null || abilityName.isBlank() || barNumber <= 1) {
            return;
        }
        try {
            sector.addTransientScript(new CoopAbilityBarHint(message(abilityName, barNumber),
                    System.currentTimeMillis()));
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
