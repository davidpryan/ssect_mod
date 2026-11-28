package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.campaign.CustomVisualDialogDelegate;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.combat.EngagementResultAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import coop.ui.CoopDismissableDialog;
import coop.util.CoopLog;

import java.util.Map;
import java.util.function.LongSupplier;

/**
 * The partner's way into the other player's battle while their fleet fights in it. A small
 * interaction dialog ("Fly your ship (battle view)" / "Watch and fly" / "Open tactical map" /
 * "Close") that opens one of three large custom visual dialogs, the way vanilla shows its duel panel
 * ({@code DuelDialogDelegate}): the battle view ({@link JointBattleViewWindow}, the battle drawn here
 * from the fighter's streamed state, with the partner's own camera), the battle stream
 * ({@link JointStreamPanel}, a live picture of the fighter's screen), or the tactical map
 * ({@link JointTacticalMapPanel}). The partner flies their ship in either of the first two. Tab
 * switches between the map and the flying view used last (the battle view until one is used); the
 * switch closes one and opens the other on the next frame.
 *
 * <p>Driven by {@link JointMapController} through the main mod's {@code CoopDialogController}, so it
 * never steals the slot from another dialog and every other coop dialog outranks it. Esc in the map
 * (with no order armed) closes the map and returns here; Esc or Close here ends it for this battle.
 * The controller takes it down when the battle ends.
 *
 * <p>Opening an interaction dialog pauses the campaign by itself, and the partner's campaign is
 * already held by the shared combat pause, so nothing here touches the clock.
 */
public final class JointMapDialog implements InteractionDialogPlugin, CoopDismissableDialog {

    private static final Object OPTION_OPEN = new Object();
    private static final Object OPTION_STREAM = new Object();
    private static final Object OPTION_VIEW = new Object();
    private static final Object OPTION_CLOSE = new Object();

    static final String TEXT_OPEN = "Open tactical map";
    static final String TEXT_REOPEN = "Reopen tactical map";
    static final String TEXT_STREAM = "Watch and fly";
    static final String TEXT_VIEW = "Fly your ship (battle view)";
    static final String TEXT_CLOSE = "Close";

    /** Which large view is up: the tactical map, the battle stream, or the battle view. */
    enum View { NONE, MAP, STREAM, BATTLE }

    /** Margin kept around the map so the dialog never covers the whole screen. */
    static final float SCREEN_MARGIN = 80f;
    static final float MAX_WIDTH = 1600f;
    static final float MAX_HEIGHT = 1000f;
    static final float STATUS_HEIGHT = 26f;
    /** Margin kept around the battle stream, which otherwise takes the whole screen. */
    static final float STREAM_MARGIN = 24f;
    private static final float STATUS_REFRESH_SECONDS = 0.25f;

    private final String pilotName;
    private final Runnable onClosedByPlayer;
    private final JointTacticalMapPanel mapPanel;
    private final JointStreamView streamView;
    private final JointStreamPanel streamPanel;
    private final LongSupplier clock;
    private long watchSentAt;

    private InteractionDialogAPI dialog;
    /** What is on screen, by text, for the agent bridge's press verb (archon-coop/test-bot). */
    private final coop.ui.CoopBridgeOptions bridgeOptions = new coop.ui.CoopBridgeOptions();
    private CustomVisualDialogDelegate.DialogCallbacks viewCallbacks;
    private View showing = View.NONE;
    /** A view to open on the next frame (Tab closed the other one). */
    private View pending = View.NONE;
    /** Wall clock when a view was asked to go away and has not said it went; 0 when none. */
    private long dismissAskedAt;
    /** How long a switch waits for the old view's dismissal before opening the new one anyway. */
    static final long SWITCH_WAIT_MILLIS = 500L;
    private boolean mapOpen;
    private boolean closed;
    private boolean warned;
    private final JointBattleViewWindow battleView = new JointBattleViewWindow("tactical map dialog");
    /** The flying view the map's Tab goes to: the one used last, the battle view at first. */
    private View lastFly = View.BATTLE;
    /** The battle view closed for a switch and its window has not heard the engine dismiss it yet. */
    private boolean battleLeaving;

    /**
     * @param pilotName        who is fighting the battle, for the text
     * @param mode             the joint-command mode, from {@code JointHooks.settings()}
     * @param onClosedByPlayer called once when the player ends the dialog (not when the pump does)
     */
    public JointMapDialog(String pilotName, JointCommandMode mode, Runnable onClosedByPlayer) {
        this(pilotName, mode, onClosedByPlayer, System::currentTimeMillis);
    }

    /** @param clock wall clock for the map-open heartbeat ({@link JointMapWatch}) */
    public JointMapDialog(String pilotName, JointCommandMode mode, Runnable onClosedByPlayer, LongSupplier clock) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.pilotName = pilotName == null || pilotName.isBlank() ? "your partner" : pilotName.trim();
        this.onClosedByPlayer = onClosedByPlayer == null ? () -> { } : onClosedByPlayer;
        this.mapPanel = new JointTacticalMapPanel(new JointRemoteMapSession(mode));
        this.mapPanel.setOnEscape(this::closeView);
        this.mapPanel.setOnTab(() -> switchTo(lastFly));
        this.streamView = new JointStreamView(this.clock, new JointJpeg()::decode);
        this.streamPanel = new JointStreamPanel(streamView);
        this.streamPanel.setOnEscape(this::closeView);
        this.streamPanel.setOnTab(() -> switchTo(View.MAP));
        JointStreamPilot pilot = null;
        try {
            pilot = JointStreamPilot.create(streamView, this.clock);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointMapDialog.class, "Coop battle stream: flying is unavailable, watching only", ex);
        }
        this.streamPilot = pilot;
        this.streamPanel.setInput(pilot);
    }

    private final JointStreamPilot streamPilot;

    /** The battle stream panel, for tests and the agent bridge. */
    public JointStreamPanel streamPanel() {
        return streamPanel;
    }

    /** Which large view is up. */
    public View showing() {
        return showing;
    }

    /** The map panel, for tests and the agent bridge. */
    public JointTacticalMapPanel mapPanel() {
        return mapPanel;
    }

    public boolean isMapOpen() {
        return mapOpen;
    }

    public boolean isViewOpen() {
        return battleView.isOpen();
    }

    /** The open battle view's panel, or null; for tests and the agent bridge. */
    public JointBattleViewPanel viewPanel() {
        return battleView.isOpen() ? battleView.panel() : null;
    }

    /**
     * One campaign frame: open a view Tab asked for; while the map is open, repeat {@code open} to the
     * fighting machine every few seconds, so it keeps the snapshot fast ({@link JointMapWatch}); while
     * the stream is open, keep its acks and heartbeat going ({@link JointStreamView#tick}).
     */
    public void tickWatch() {
        if (closed) {
            return;
        }
        openPending();
        if (mapOpen && JointMapWatch.heartbeatDue(watchSentAt, clock.getAsLong())) {
            sendWatch(true);
        }
        if (showing == View.STREAM) {
            try {
                streamView.tick();
            } catch (RuntimeException | LinkageError ex) {
                warnOnce("could not update the battle stream", ex);
            }
        }
    }

    private void sendWatch(boolean open) {
        watchSentAt = clock.getAsLong();
        JointHooks.send(JointWire.JOINT_ORDER, JointMapWatch.encode(open));
    }

    @Override
    public String bridgeTitle() {
        return "Joint tactical map" + (showing == View.MAP ? " (open)" : showing == View.STREAM ? " (stream)"
                : showing == View.BATTLE ? " (battle view open)" : "");
    }

    @Override
    public void init(InteractionDialogAPI dialog) {
        this.dialog = dialog;
        try {
            dialog.getTextPanel().addParagraph("Your fleet is fighting alongside " + pilotName + ". The"
                    + " battle runs on " + pilotName + "'s machine. Two ways to fly your own ship in it from"
                    + " here, both beta: " + TEXT_VIEW + " draws the battle on your screen with your own"
                    + " camera and zoom (take a ship with N if none comes to you), and " + TEXT_STREAM + " shows "
                    + pilotName + "'s screen as video. The tactical map lets you give your ships orders. Tab"
                    + " switches between the map and the view you fly in, Esc closes any of them.");
            String keys = streamPilot == null ? "" : streamPilot.describeKeys();
            dialog.getTextPanel().addParagraph("Flying (beta): your ship is Cooperative Combat's second"
                    + " pilot on " + pilotName + "'s machine. The mouse over the picture aims."
                    + (keys.isEmpty() ? "" : " Keys: " + keys + "."));
            dialog.getTextPanel().addParagraph("In the map: select ships with the left mouse button,"
                    + " right-click to give the obvious order, and use E, S, D, C, G, R, X, A and F to"
                    + " choose an order first.");
        } catch (Throwable ex) {
            warnOnce("could not write its text", ex);
        }
        try {
            dialog.hideVisualPanel();
        } catch (Throwable ignored) {
            // Cosmetic.
        }
        renderOptions(TEXT_OPEN);
        try {
            dialog.setOptionOnEscape(TEXT_CLOSE, OPTION_CLOSE);
        } catch (Throwable ex) {
            warnOnce("could not bind Esc to Close", ex);
        }
    }

    @Override
    public java.util.List<String> bridgeOptions() {
        return bridgeOptions.texts();
    }

    @Override
    public boolean bridgePress(String text) {
        coop.ui.CoopBridgeOptions.Entry entry = bridgeOptions.find(text);
        if (entry == null) {
            return false;
        }
        optionSelected(entry.text(), entry.data());
        return true;
    }

    @Override
    public void optionSelected(String optionText, Object optionData) {
        if (optionData == OPTION_OPEN) {
            show(View.MAP);
            return;
        }
        if (optionData == OPTION_STREAM) {
            show(View.STREAM);
            return;
        }
        if (optionData == OPTION_VIEW) {
            show(View.BATTLE);
            return;
        }
        if (optionData == OPTION_CLOSE) {
            closeByPlayer();
            return;
        }
        renderOptions(TEXT_OPEN);
    }

    @Override
    public void optionMousedOver(String optionText, Object optionData) {
    }

    @Override
    public void advance(float amount) {
        if (!closed) {
            openPending();
        }
    }

    @Override
    public void backFromEngagement(EngagementResultAPI battleResult) {
    }

    @Override
    public Object getContext() {
        return null;
    }

    @Override
    public Map<String, MemoryAPI> getMemoryMap() {
        return null;
    }

    /** Takes the whole dialog down; called by the pump. Idempotent and never throws. */
    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        pending = View.NONE;
        closeView();
        InteractionDialogAPI open = dialog;
        dialog = null;
        if (open == null) {
            return;
        }
        try {
            open.dismiss();
        } catch (Throwable ex) {
            CoopLog.warn(JointMapDialog.class, "Coop joint map dialog could not be dismissed", ex);
        }
    }

    private void closeByPlayer() {
        if (closed) {
            return;
        }
        try {
            onClosedByPlayer.run();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointMapDialog.class, "Coop joint map close callback failed", ex);
        }
        close();
    }

    /** Tab: close the view that is up and open {@code next} on the next frame. */
    private void switchTo(View next) {
        if (closed) {
            return;
        }
        pending = next;
        closeView();
    }

    private void openPending() {
        if (pending == View.NONE || showing != View.NONE || dialog == null) {
            return;
        }
        boolean leaving = dismissAskedAt != 0L && (!battleLeaving || battleView.awaitingDismiss());
        if (leaving && clock.getAsLong() - dismissAskedAt < SWITCH_WAIT_MILLIS
                && clock.getAsLong() >= dismissAskedAt) {
            return; // the old view is still on its way out
        }
        dismissAskedAt = 0L;
        battleLeaving = false;
        View next = pending;
        pending = View.NONE;
        show(next);
    }

    private void show(View view) {
        if (showing != View.NONE || dialog == null || view == View.NONE) {
            return;
        }
        if (view == View.BATTLE) {
            showBattleView();
            return;
        }
        float[] size = view == View.MAP ? mapSize(screenWidth(), screenHeight())
                : streamSize(screenWidth(), screenHeight());
        try {
            if (view == View.MAP) {
                dialog.showCustomVisualDialog(size[0], size[1], new MapDelegate());
                mapOpen = true;
                sendWatch(true);
            } else {
                dialog.showCustomVisualDialog(size[0], size[1], new StreamDelegate());
                streamView.open();
            }
            showing = view;
            if (view == View.STREAM) {
                lastFly = View.STREAM;
            }
            CoopLog.info(JointMapDialog.class, "Coop joint " + (view == View.MAP ? "map" : "battle stream")
                    + " opened " + (int) size[0] + "x" + (int) size[1]);
        } catch (Throwable ex) {
            warnOnce("could not open the " + (view == View.MAP ? "map" : "battle stream"), ex);
            renderOptions(TEXT_OPEN);
        }
    }

    /** The battle view, in its own window; Tab there goes to the map. */
    private void showBattleView() {
        boolean opened = battleView.open(dialog, () -> {
            pending = View.MAP;
            leaveBattleView();
        }, null, () -> viewDismissed(View.BATTLE));
        if (opened) {
            showing = View.BATTLE;
            lastFly = View.BATTLE;
        } else {
            renderOptions(TEXT_OPEN);
        }
    }

    /** The battle view is closing for a switch: the next view waits for its dismissal, as for the others. */
    private void leaveBattleView() {
        battleLeaving = true;
        dismissAskedAt = Math.max(1L, clock.getAsLong());
    }

    /** Closes whichever large view is up and tells the fighting machine. */
    private void closeView() {
        if (battleView.isOpen()) {
            leaveBattleView();
            battleView.close(); // reports back through viewDismissed(View.BATTLE)
        }
        if (mapOpen) {
            // Said here as well as in reportDismissed, in case the engine does not report a dismiss
            // it was asked for.
            sendWatch(false);
            mapOpen = false;
        }
        if (streamView.isOpen()) {
            streamView.close();
        }
        if (showing == View.STREAM) {
            releaseStream();
        }
        showing = View.NONE;
        CustomVisualDialogDelegate.DialogCallbacks callbacks = viewCallbacks;
        viewCallbacks = null;
        if (callbacks == null) {
            return;
        }
        dismissAskedAt = Math.max(1L, clock.getAsLong());
        try {
            callbacks.dismissDialog();
        } catch (Throwable ex) {
            dismissAskedAt = 0L;
            CoopLog.warn(JointMapDialog.class, "Coop joint view could not be closed", ex);
        }
    }

    private void releaseStream() {
        try {
            streamPanel.release();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(JointMapDialog.class, "Coop battle stream could not let go of its picture", ex);
        }
    }

    /** One of the large views went away (by us or by the engine). */
    private void viewDismissed(View view) {
        if (view != View.BATTLE) {
            dismissAskedAt = 0L; // the battle view's window says when its dismissal lands (awaitingDismiss)
        }
        if (view == View.MAP && mapOpen) {
            sendWatch(false);
            mapOpen = false;
        }
        if (view == View.STREAM) {
            if (streamView.isOpen()) {
                streamView.close();
            }
            releaseStream();
        }
        if (showing == view) {
            showing = View.NONE;
            viewCallbacks = null;
        }
        if (!closed && pending == View.NONE) {
            renderOptions(TEXT_REOPEN);
        }
    }

    /** Width and height for the stream: nearly the whole screen. Package-private for tests. */
    static float[] streamSize(float screenWidth, float screenHeight) {
        float w = Float.isFinite(screenWidth) && screenWidth > 0f ? screenWidth - STREAM_MARGIN * 2f : 1024f;
        float h = Float.isFinite(screenHeight) && screenHeight > 0f ? screenHeight - STREAM_MARGIN * 2f : 700f;
        return new float[]{Math.max(400f, w), Math.max(300f, h)};
    }

    /** Width and height for the map: the screen less a margin, capped. Package-private for tests. */
    static float[] mapSize(float screenWidth, float screenHeight) {
        float w = Float.isFinite(screenWidth) && screenWidth > 0f ? screenWidth - SCREEN_MARGIN : 1024f;
        float h = Float.isFinite(screenHeight) && screenHeight > 0f ? screenHeight - SCREEN_MARGIN : 700f;
        return new float[]{Math.max(400f, Math.min(MAX_WIDTH, w)), Math.max(300f, Math.min(MAX_HEIGHT, h))};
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

    private void renderOptions(String openText) {
        if (dialog == null) {
            return;
        }
        try {
            dialog.getOptionPanel().clearOptions();
            bridgeOptions.clear();
            dialog.getOptionPanel().addOption(TEXT_VIEW, OPTION_VIEW);
            bridgeOptions.add(TEXT_VIEW, OPTION_VIEW);
            dialog.getOptionPanel().addOption(TEXT_STREAM, OPTION_STREAM);
            bridgeOptions.add(TEXT_STREAM, OPTION_STREAM);
            dialog.getOptionPanel().addOption(openText, OPTION_OPEN);
            bridgeOptions.add(openText, OPTION_OPEN);
            dialog.getOptionPanel().addOption(TEXT_CLOSE, OPTION_CLOSE);
            bridgeOptions.add(TEXT_CLOSE, OPTION_CLOSE);
        } catch (Throwable ex) {
            warnOnce("could not build its options", ex);
        }
    }

    private void warnOnce(String what, Throwable ex) {
        if (warned) {
            return;
        }
        warned = true;
        CoopLog.warn(JointMapDialog.class, "Coop joint map dialog " + what, ex);
    }

    /** The large map itself: vanilla's custom visual dialog with the panel and a status line. */
    private final class MapDelegate implements CustomVisualDialogDelegate {

        private LabelAPI status;
        private float refresh;

        @Override
        public void init(CustomPanelAPI panel, DialogCallbacks callbacks) {
            viewCallbacks = callbacks;
            try {
                PositionAPI at = panel.getPosition();
                float width = at == null ? 600f : at.getWidth();
                TooltipMakerAPI line = panel.createUIElement(width - 16f, STATUS_HEIGHT, false);
                status = line.addPara(mapPanel.statusLine(), 0f);
                PositionAPI placed = panel.addUIElement(line);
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
            return mapPanel;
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
                status.setText(mapPanel.statusLine() + "   (Tab: " + (lastFly == View.STREAM ? "watch and fly"
                        : "battle view") + ", Esc: close)");
            } catch (Throwable ex) {
                status = null;
                warnOnce("could not update its status line", ex);
            }
        }

        @Override
        public void reportDismissed(int option) {
            viewDismissed(View.MAP);
        }
    }

    /** The battle stream: the picture panel and a status line above it. */
    private final class StreamDelegate implements CustomVisualDialogDelegate {

        private LabelAPI status;
        private float refresh;

        @Override
        public void init(CustomPanelAPI panel, DialogCallbacks callbacks) {
            viewCallbacks = callbacks;
            try {
                PositionAPI at = panel.getPosition();
                float width = at == null ? 600f : at.getWidth();
                TooltipMakerAPI line = panel.createUIElement(width - 16f, STATUS_HEIGHT, false);
                status = line.addPara(streamLine(), 0f);
                PositionAPI placed = panel.addUIElement(line);
                if (placed != null) {
                    placed.inTL(8f, 4f);
                }
            } catch (Throwable ex) {
                status = null;
                warnOnce("could not add the stream's status line", ex);
            }
        }

        private String streamLine() {
            return streamView.statusLine(pilotName) + "   (Tab: tactical map, Esc: close)";
        }

        @Override
        public CustomUIPanelPlugin getCustomPanelPlugin() {
            return streamPanel;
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
                status.setText(streamLine());
            } catch (Throwable ex) {
                status = null;
                warnOnce("could not update the stream's status line", ex);
            }
        }

        @Override
        public void reportDismissed(int option) {
            viewDismissed(View.STREAM);
        }
    }
}
