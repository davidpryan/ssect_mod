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
 * The partner's way into the live tactical map while their fleet fights in the other player's
 * battle. A small interaction dialog ("Open tactical map" / "Close") that opens the map as a large
 * custom visual dialog, the way vanilla shows its duel panel ({@code DuelDialogDelegate}).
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
    private static final Object OPTION_VIEW = new Object();
    private static final Object OPTION_CLOSE = new Object();

    static final String TEXT_OPEN = "Open tactical map";
    static final String TEXT_REOPEN = "Reopen tactical map";
    static final String TEXT_VIEW = "Fly your ship (battle view)";
    static final String TEXT_CLOSE = "Close";
    /** Margin around the battle view: it fills nearly the whole screen. */
    static final float VIEW_MARGIN = 16f;

    /** Margin kept around the map so the dialog never covers the whole screen. */
    static final float SCREEN_MARGIN = 80f;
    static final float MAX_WIDTH = 1600f;
    static final float MAX_HEIGHT = 1000f;
    static final float STATUS_HEIGHT = 26f;
    private static final float STATUS_REFRESH_SECONDS = 0.25f;

    private final String pilotName;
    private final Runnable onClosedByPlayer;
    private final JointTacticalMapPanel mapPanel;
    private final LongSupplier clock;
    private long watchSentAt;

    private InteractionDialogAPI dialog;
    private CustomVisualDialogDelegate.DialogCallbacks mapCallbacks;
    private boolean mapOpen;
    private boolean closed;
    private boolean warned;
    private CustomVisualDialogDelegate.DialogCallbacks viewCallbacks;
    private JointViewSession viewSession;
    private JointBattleViewPanel viewPanel;
    private boolean viewOpen;
    private boolean mapAfterView;
    private boolean viewAfterMap;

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
        this.mapPanel.setOnEscape(this::closeMap);
        this.mapPanel.setOnTab(() -> {
            viewAfterMap = true;
            closeMap();
        });
    }

    /** The map panel, for tests and the agent bridge. */
    public JointTacticalMapPanel mapPanel() {
        return mapPanel;
    }

    public boolean isMapOpen() {
        return mapOpen;
    }

    public boolean isViewOpen() {
        return viewOpen;
    }

    /** The open battle view's panel, or null; for tests and the agent bridge. */
    public JointBattleViewPanel viewPanel() {
        return viewPanel;
    }

    /**
     * One campaign frame: while the map is open, repeat {@code open} to the fighting machine every
     * few seconds, so it keeps the snapshot fast ({@link JointMapWatch}).
     */
    public void tickWatch() {
        if (mapOpen && !closed && JointMapWatch.heartbeatDue(watchSentAt, clock.getAsLong())) {
            sendWatch(true);
        }
        // Tab switches between the view and the map: the one closing must be gone before the other opens.
        if (mapAfterView && !viewOpen && !closed) {
            mapAfterView = false;
            openMap();
        }
        if (viewAfterMap && !mapOpen && !closed) {
            viewAfterMap = false;
            openView();
        }
    }

    private void sendWatch(boolean open) {
        watchSentAt = clock.getAsLong();
        JointHooks.send(JointWire.JOINT_ORDER, JointMapWatch.encode(open));
    }

    @Override
    public String bridgeTitle() {
        return "Joint tactical map" + (mapOpen ? " (open)" : viewOpen ? " (battle view open)" : "");
    }

    @Override
    public void init(InteractionDialogAPI dialog) {
        this.dialog = dialog;
        try {
            dialog.getTextPanel().addParagraph("Your fleet is fighting alongside " + pilotName + ". The"
                    + " battle runs on " + pilotName + "'s machine. Open the tactical map to watch it and"
                    + " give your ships orders.");
            dialog.getTextPanel().addParagraph("In the map: select ships with the left mouse button,"
                    + " right-click to give the obvious order, and use E, S, D, C, G, R, X, A and F to"
                    + " choose an order first. Esc closes the map.");
            dialog.getTextPanel().addParagraph("Fly your ship shows the battle on your own screen and lets you"
                    + " fly one of your ships in it with your own keyboard and mouse (W, A, S, D, the mouse to aim"
                    + " and fire, N to take a ship). " + pilotName + "'s game needs Cooperative Combat for this."
                    + " Tab switches to the map, Esc closes the view.");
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
    public void optionSelected(String optionText, Object optionData) {
        if (optionData == OPTION_OPEN) {
            openMap();
            return;
        }
        if (optionData == OPTION_VIEW) {
            openView();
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
        closeMap();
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

    private void openMap() {
        if (mapOpen || viewOpen || dialog == null) {
            return;
        }
        float[] size = mapSize(screenWidth(), screenHeight());
        try {
            dialog.showCustomVisualDialog(size[0], size[1], new MapDelegate());
            mapOpen = true;
            sendWatch(true);
            CoopLog.info(JointMapDialog.class, "Coop joint map opened " + (int) size[0] + "x" + (int) size[1]);
        } catch (Throwable ex) {
            warnOnce("could not open the map", ex);
            renderOptions(TEXT_OPEN);
        }
    }

    private void closeMap() {
        if (mapOpen) {
            // Said here as well as in reportDismissed, in case the engine does not report a dismiss
            // it was asked for.
            sendWatch(false);
            mapOpen = false;
        }
        CustomVisualDialogDelegate.DialogCallbacks callbacks = mapCallbacks;
        mapCallbacks = null;
        if (callbacks == null) {
            return;
        }
        try {
            callbacks.dismissDialog();
        } catch (Throwable ex) {
            CoopLog.warn(JointMapDialog.class, "Coop joint map could not be closed", ex);
        }
    }

    private void openView() {
        if (viewOpen || mapOpen || dialog == null || closed) {
            return;
        }
        float w = screenWidth();
        float h = screenHeight();
        float[] size = viewSize(w, h);
        try {
            viewSession = JointViewSession.live();
            viewPanel = new JointBattleViewPanel(viewSession);
            viewPanel.setOnEscape(this::closeView);
            viewPanel.setOnTab(() -> {
                mapAfterView = true;
                closeView();
            });
            dialog.showCustomVisualDialog(size[0], size[1], new ViewDelegate());
            viewOpen = true;
            viewSession.open();
            CoopLog.info(JointMapDialog.class, "Coop battle view opened " + (int) size[0] + "x" + (int) size[1]
                    + "; keys: " + viewSession.keys().describe());
        } catch (Throwable ex) {
            viewOpen = false;
            if (viewSession != null) {
                viewSession.close();
            }
            warnOnce("could not open the battle view", ex);
            renderOptions(TEXT_OPEN);
        }
    }

    private void closeView() {
        JointViewSession session = viewSession;
        if (session != null) {
            session.close(); // lets go of the ship and stops the stream, even if the dismiss is never reported
        }
        viewOpen = false;
        CustomVisualDialogDelegate.DialogCallbacks callbacks = viewCallbacks;
        viewCallbacks = null;
        if (callbacks == null) {
            return;
        }
        try {
            callbacks.dismissDialog();
        } catch (Throwable ex) {
            CoopLog.warn(JointMapDialog.class, "Coop battle view could not be closed", ex);
        }
    }

    /** The battle view's size: the whole screen less a thin margin. Package-private for tests. */
    static float[] viewSize(float screenWidth, float screenHeight) {
        float w = Float.isFinite(screenWidth) && screenWidth > 0f ? screenWidth - VIEW_MARGIN * 2f : 1024f;
        float h = Float.isFinite(screenHeight) && screenHeight > 0f ? screenHeight - VIEW_MARGIN * 2f : 700f;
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
            dialog.getOptionPanel().addOption(TEXT_VIEW, OPTION_VIEW);
            dialog.getOptionPanel().addOption(openText, OPTION_OPEN);
            dialog.getOptionPanel().addOption(TEXT_CLOSE, OPTION_CLOSE);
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
            mapCallbacks = callbacks;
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
                status.setText(mapPanel.statusLine() + "   (Esc closes the map)");
            } catch (Throwable ex) {
                status = null;
                warnOnce("could not update its status line", ex);
            }
        }

        @Override
        public void reportDismissed(int option) {
            if (mapOpen) {
                sendWatch(false);
            }
            mapOpen = false;
            mapCallbacks = null;
            if (!closed) {
                renderOptions(TEXT_REOPEN);
            }
        }
    }

    /** The battle view: vanilla's custom visual dialog holding {@link JointBattleViewPanel}. */
    private final class ViewDelegate implements CustomVisualDialogDelegate {

        @Override
        public void init(CustomPanelAPI panel, DialogCallbacks callbacks) {
            viewCallbacks = callbacks;
        }

        @Override
        public CustomUIPanelPlugin getCustomPanelPlugin() {
            return viewPanel;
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
            if (viewSession != null) {
                viewSession.close();
            }
            viewOpen = false;
            viewCallbacks = null;
            if (!closed) {
                renderOptions(TEXT_OPEN);
            }
        }
    }
}
