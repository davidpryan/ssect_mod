package coop.debug;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.input.InputEventAPI;

import java.util.List;

/**
 * One battle screenshot for the test runner ({@link CoopTestScreenshot}), added by the
 * {@code screenshot} verb when a battle is on screen. Added at that moment, it is the engine's last
 * plugin, and the engine draws plugins in the order it holds them (RC9's plugin list, copied before
 * every pass, so adding or removing one mid-frame is safe), so the shot includes every other mod's
 * battle overlay, the coop battle HUD among them. It removes itself after one drawn frame, or after
 * a few seconds of none.
 */
final class CoopTestScreenshotCombatPlugin extends BaseEveryFrameCombatPlugin {

    private static final long GIVE_UP_MILLIS = 6000L;

    private final long addedAtMillis = System.currentTimeMillis();
    private CombatEngineAPI engine;
    private boolean drawn;

    /** Adds one to the battle on screen; false when there is none or the engine refused. */
    static boolean addToBattle() {
        try {
            CombatEngineAPI e = Global.getCombatEngine();
            if (e == null) {
                return false;
            }
            e.addPlugin(new CoopTestScreenshotCombatPlugin());
            return true;
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
    }

    @Override
    public void renderInUICoords(ViewportAPI viewport) {
        drawn = true;
        CoopTestScreenshot.captureIfArmed("battle", 0L);
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        // Wall clock, not the battle's: a paused battle still draws, and still needs its shot taken.
        if (drawn || System.currentTimeMillis() - addedAtMillis >= GIVE_UP_MILLIS) {
            CombatEngineAPI e = engine != null ? engine : Global.getCombatEngine();
            if (e != null) {
                e.removePlugin(this);
            }
        }
    }
}
