package coop.debug;

import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.listeners.CampaignUIRenderingListener;
import com.fs.starfarer.api.combat.ViewportAPI;
import coop.util.CoopLog;

/**
 * Takes the test runner's armed campaign screenshot ({@link CoopTestScreenshot}) from the topmost
 * campaign layer, above the UI and its tooltips, so the shot shows everything the person sees: the
 * map, dialogs, the join prompt, the battle view and the coop HUD.
 *
 * <p>Also closes each frame's row of a running burst ({@link CoopTestBurst}), the battle view
 * included (it is drawn inside the campaign UI).
 *
 * <p>Registered only with the bridge ({@link CoopAgentBridge#install}), transient, and free on every
 * frame nothing is armed and no burst runs.
 */
public final class CoopTestScreenshotHook implements CampaignUIRenderingListener {

    static void install(SectorAPI sector) {
        try {
            sector.getListenerManager().removeListenerOfClass(CoopTestScreenshotHook.class);
            sector.getListenerManager().addListener(new CoopTestScreenshotHook(), true);
        } catch (Throwable ex) {
            CoopLog.warn(CoopTestScreenshotHook.class, "Coop test screenshots could not hook the campaign; "
                    + "campaign shots will be reported missed", ex);
        }
    }

    @Override
    public void renderInUICoordsBelowUI(ViewportAPI viewport) {
        // The shot is taken last, above everything.
    }

    @Override
    public void renderInUICoordsAboveUIBelowTooltips(ViewportAPI viewport) {
        // As above.
    }

    @Override
    public void renderInUICoordsAboveUIAndTooltips(ViewportAPI viewport) {
        if (CoopTestBurst.recording()) {
            CoopTestBurstFrame.campaign(viewport);
        }
        CoopTestScreenshot.captureIfArmed("campaign", 0L);
    }
}
