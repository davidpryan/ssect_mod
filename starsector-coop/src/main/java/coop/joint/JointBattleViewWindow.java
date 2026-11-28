package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.campaign.CustomVisualDialogDelegate;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import coop.util.CoopLog;

/**
 * The battle view as vanilla's large custom visual dialog over a small interaction dialog, the way
 * the tactical map opens. {@link JointMapDialog} and {@link JoinBattleDialog} each hold one, so the
 * view opens the same way from either.
 *
 * <p>Closing it always lets go of the ship and tells the fighting machine to stop the stream
 * ({@link JointViewSession#close}), whether the player pressed Esc, the owner closed it, or the engine
 * dismissed it. The owner hears about every close through {@code onDismissed}, once.
 */
final class JointBattleViewWindow {

    /** Margin around the battle view: it fills nearly the whole screen. */
    static final float VIEW_MARGIN = 16f;

    private final String owner;
    private CustomVisualDialogDelegate.DialogCallbacks callbacks;
    private JointViewSession session;
    private JointBattleViewPanel panel;
    private Runnable onDismissed;
    private boolean open;
    /** Asked the engine to dismiss the view and not yet told it has gone. */
    private boolean dismissAsked;

    /** @param owner the dialog that holds it, for log lines */
    JointBattleViewWindow(String owner) {
        this.owner = owner == null || owner.isBlank() ? "coop" : owner;
    }

    boolean isOpen() {
        return open;
    }

    /**
     * True between asking the engine to dismiss the view and its report that it has gone, so an owner
     * can wait before opening another large dialog in its place.
     */
    boolean awaitingDismiss() {
        return dismissAsked;
    }

    /** The open view's panel, or null. */
    JointBattleViewPanel panel() {
        return panel;
    }

    /**
     * Opens the view over {@code dialog}.
     *
     * @param onTab       run when the player presses Tab in the view, which then closes; null and Tab
     *                    does nothing
     * @param noShipHint  the view's line when the player flies nothing; null for the default
     * @param onDismissed run once each time the view closes, however it closes
     * @return false if it could not open (logged); nothing is left open then
     */
    boolean open(InteractionDialogAPI dialog, Runnable onTab, String noShipHint, Runnable onDismissed) {
        if (open || dialog == null) {
            return false;
        }
        float[] size = viewSize(screenWidth(), screenHeight());
        try {
            session = JointViewSession.live();
            panel = new JointBattleViewPanel(session);
            panel.setOnEscape(this::close);
            if (onTab != null) {
                panel.setOnTab(() -> {
                    onTab.run();
                    close();
                });
            }
            if (noShipHint != null) {
                panel.setNoShipHint(noShipHint);
            }
            this.onDismissed = onDismissed;
            dialog.showCustomVisualDialog(size[0], size[1], new Delegate());
            open = true;
            session.open();
            CoopLog.info(JointBattleViewWindow.class, "Coop battle view opened from the " + owner + " "
                    + (int) size[0] + "x" + (int) size[1] + "; keys: " + session.keys().describe());
            return true;
        } catch (Throwable ex) {
            open = false;
            this.onDismissed = null;
            if (session != null) {
                session.close();
            }
            CoopLog.warn(JointBattleViewWindow.class, "Coop battle view could not open from the " + owner, ex);
            return false;
        }
    }

    /** Closes the view if it is open. Idempotent and never throws. */
    void close() {
        JointViewSession current = session;
        if (current != null) {
            current.close(); // lets go of the ship and stops the stream, even if the dismiss is never reported
        }
        boolean wasOpen = open;
        open = false;
        CustomVisualDialogDelegate.DialogCallbacks dismiss = callbacks;
        callbacks = null;
        if (dismiss != null) {
            dismissAsked = true;
            try {
                dismiss.dismissDialog();
            } catch (Throwable ex) {
                dismissAsked = false;
                CoopLog.warn(JointBattleViewWindow.class, "Coop battle view could not be closed", ex);
            }
        }
        if (wasOpen) {
            dismissed();
        }
    }

    private void dismissed() {
        Runnable then = onDismissed;
        onDismissed = null;
        if (then == null) {
            return;
        }
        try {
            then.run();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointBattleViewWindow.class, "Coop battle view close callback failed", ex);
        }
    }

    /** The battle view's size: the whole screen less a thin margin. Package-private for tests. */
    static float[] viewSize(float screenWidth, float screenHeight) {
        float w = Float.isFinite(screenWidth) && screenWidth > 0f ? screenWidth - VIEW_MARGIN * 2f : 1024f;
        float h = Float.isFinite(screenHeight) && screenHeight > 0f ? screenHeight - VIEW_MARGIN * 2f : 700f;
        return new float[]{Math.max(400f, w), Math.max(300f, h)};
    }

    private static float screenWidth() {
        try {
            return Global.getSettings().getScreenWidth();
        } catch (Throwable ex) {
            return 0f;
        }
    }

    private static float screenHeight() {
        try {
            return Global.getSettings().getScreenHeight();
        } catch (Throwable ex) {
            return 0f;
        }
    }

    /** Vanilla's custom visual dialog holding {@link JointBattleViewPanel}. */
    private final class Delegate implements CustomVisualDialogDelegate {

        @Override
        public void init(CustomPanelAPI panelApi, DialogCallbacks dialogCallbacks) {
            callbacks = dialogCallbacks;
        }

        @Override
        public CustomUIPanelPlugin getCustomPanelPlugin() {
            return panel;
        }

        @Override
        public float getNoiseAlpha() {
            return 0f;
        }

        @Override
        public void advance(float amount) {
        }

        @Override
        public void reportDismissed(int option) {
            callbacks = null;
            dismissAsked = false;
            if (session != null) {
                session.close();
            }
            boolean wasOpen = open;
            open = false;
            if (wasOpen) {
                dismissed();
            }
        }
    }
}
