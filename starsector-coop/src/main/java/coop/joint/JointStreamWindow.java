package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.campaign.CustomVisualDialogDelegate;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import coop.util.CoopLog;

import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The battle stream as one full-screen window over a campaign dialog: the picture of the fighting
 * player's screen ({@link JointStreamPanel}), a status line above it, and the partner's flying keys
 * ({@link JointStreamPilot}). The join prompt ({@link JoinBattleDialog}) opens it from "Watch and
 * fly"; Esc closes it and the prompt comes back. The joint map dialog keeps its own copy of this,
 * because it also switches to the tactical map with Tab.
 *
 * <p>Every engine call is contained: a window that cannot open says so in the log and leaves the
 * prompt as it was.
 */
final class JointStreamWindow {

    private static final float STATUS_REFRESH_SECONDS = 0.25f;

    private final JointStreamView view;
    private final JointStreamPanel panel;
    private final JointStreamPilot pilot;
    private final Supplier<String> fighterName;
    private final Supplier<String> extraStatus;
    private final Runnable onClosed;

    private CustomVisualDialogDelegate.DialogCallbacks callbacks;
    private boolean showing;
    private boolean warned;

    /**
     * @param fighterName who is fighting, for the status line
     * @param extraStatus appended to the status line (for example "you fly nothing now"); "" for none
     * @param onClosed    called once each time the window goes away, by Esc or by the engine
     */
    JointStreamWindow(LongSupplier clock, Supplier<String> fighterName, Supplier<String> extraStatus,
                      Runnable onClosed) {
        LongSupplier wall = clock == null ? System::currentTimeMillis : clock;
        this.fighterName = fighterName == null ? () -> "" : fighterName;
        this.extraStatus = extraStatus == null ? () -> "" : extraStatus;
        this.onClosed = onClosed == null ? () -> { } : onClosed;
        this.view = new JointStreamView(wall, new JointJpeg()::decode);
        this.panel = new JointStreamPanel(view);
        this.panel.setOnEscape(this::close);
        JointStreamPilot made = null;
        try {
            made = JointStreamPilot.create(view, wall);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointStreamWindow.class, "Coop battle stream: flying is unavailable, watching only", ex);
        }
        this.pilot = made;
        this.panel.setInput(made);
    }

    boolean isShowing() {
        return showing;
    }

    /** The partner's flying keys, for the prompt's text; "" when flying is unavailable. */
    String describeKeys() {
        return pilot == null ? "" : pilot.describeKeys();
    }

    JointStreamView view() {
        return view;
    }

    JointStreamPanel panel() {
        return panel;
    }

    /** Opens the window over {@code dialog}; false when it was already up or the engine refused. */
    boolean open(InteractionDialogAPI dialog) {
        if (showing || dialog == null) {
            return false;
        }
        float[] size = JointMapDialog.streamSize(screenWidth(), screenHeight());
        try {
            dialog.showCustomVisualDialog(size[0], size[1], new Delegate());
            view.open();
            showing = true;
            CoopLog.info(JointStreamWindow.class, "Coop battle stream opened " + (int) size[0] + "x" + (int) size[1]);
            return true;
        } catch (Throwable ex) {
            warnOnce("could not open", ex);
            return false;
        }
    }

    /** Closes the window and tells the fighting machine to stop. Idempotent; never throws. */
    void close() {
        if (view.isOpen()) {
            view.close();
        }
        CustomVisualDialogDelegate.DialogCallbacks open = callbacks;
        callbacks = null;
        if (open != null) {
            try {
                open.dismissDialog();
            } catch (Throwable ex) {
                CoopLog.warn(JointStreamWindow.class, "Coop battle stream window could not be closed", ex);
            }
        }
        // the engine reports the dismissal too, but may not; this runs once either way
        gone();
    }

    private void gone() {
        if (view.isOpen()) {
            view.close();
        }
        if (!showing) {
            return;
        }
        showing = false;
        callbacks = null;
        try {
            panel.release();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointStreamWindow.class, "Coop battle stream could not let go of its picture", ex);
        }
        try {
            onClosed.run();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointStreamWindow.class, "Coop battle stream close callback failed", ex);
        }
    }

    /** The line above the picture; package-private for tests. */
    String statusLine() {
        String extra = extraStatus.get();
        return view.statusLine(fighterName.get()) + (extra == null || extra.isEmpty() ? "" : "   " + extra)
                + "   (Esc: close)";
    }

    private void warnOnce(String what, Throwable ex) {
        if (warned) {
            return;
        }
        warned = true;
        CoopLog.warn(JointStreamWindow.class, "Coop battle stream window " + what, ex);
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

    /** The picture panel and a status line above it. */
    private final class Delegate implements CustomVisualDialogDelegate {

        private LabelAPI status;
        private float refresh;

        @Override
        public void init(CustomPanelAPI custom, DialogCallbacks dialogCallbacks) {
            callbacks = dialogCallbacks;
            try {
                PositionAPI at = custom.getPosition();
                float width = at == null ? 600f : at.getWidth();
                TooltipMakerAPI line = custom.createUIElement(width - 16f, JointMapDialog.STATUS_HEIGHT, false);
                status = line.addPara(statusLine(), 0f);
                PositionAPI placed = custom.addUIElement(line);
                if (placed != null) {
                    placed.inTL(8f, 4f);
                }
            } catch (Throwable ex) {
                status = null;
                warnOnce("could not add its status line", ex);
            }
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
            refresh -= amount;
            if (refresh > 0f || status == null) {
                return;
            }
            refresh = STATUS_REFRESH_SECONDS;
            try {
                status.setText(statusLine());
            } catch (Throwable ex) {
                status = null;
                warnOnce("could not update its status line", ex);
            }
        }

        @Override
        public void reportDismissed(int option) {
            gone();
        }
    }
}
