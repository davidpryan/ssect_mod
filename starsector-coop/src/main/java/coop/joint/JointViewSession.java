package coop.joint;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The partner's side of the battle view, minus drawing: feeds the frames that arrived into the
 * {@link JointViewModel}, keeps the fighting machine told that the view is open
 * ({@link JointViewWatch}), and sends the partner's keys and mouse as pilot lines
 * ({@link JointPilotSender}), so Cooperative Combat flies the partner's ship from them.
 * {@code JointBattleViewPanel} calls {@link #tick} each frame. Testable with fakes.
 */
public final class JointViewSession {

    private final JointViewModel model = new JointViewModel();
    private final JointPilotCapture capture;
    private final JointPilotSender sender;
    private final LongSupplier clock;
    private final Supplier<List<String>> inbox;
    private final Consumer<String> toFighter;
    private boolean open;
    private long watchSentAt;
    private boolean releasedForFocus;

    /**
     * @param inbox     frame bodies that arrived since the last call ({@code JointHooks::drainViews})
     * @param toFighter sends one {@link JointWire#JOINT_ORDER} body
     */
    public JointViewSession(JointPilotKeys keys, JointPilotCapture.Source source, LongSupplier clock,
                            Supplier<List<String>> inbox, Consumer<String> toFighter) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.inbox = inbox == null ? List::of : inbox;
        this.toFighter = toFighter == null ? line -> { } : toFighter;
        this.capture = new JointPilotCapture(keys, source);
        this.sender = new JointPilotSender(this.clock, this.toFighter);
    }

    /** The live session: frames from {@link JointHooks}, keys from {@value JointPilotKeys#KEY}. */
    public static JointViewSession live() {
        JointPilotKeys keys = JointPilotKeys.parse(JointHooks.rawSettings().get(JointPilotKeys.KEY));
        return new JointViewSession(keys, JointPilotCapture.LWJGL, System::currentTimeMillis,
                JointHooks::drainViews, line -> JointHooks.send(JointWire.JOINT_ORDER, line));
    }

    public JointViewModel model() {
        return model;
    }

    public JointPilotKeys keys() {
        return capture.keys();
    }

    public JointPilotInput lastSent() {
        return sender.last();
    }

    public boolean isOpen() {
        return open;
    }

    /** The view is on screen: start the stream. */
    public void open() {
        open = true;
        watchSentAt = clock.getAsLong();
        toFighter.accept(JointViewWatch.encode(true));
    }

    /** The view is gone: let go of the ship and stop the stream. Idempotent. */
    public void close() {
        if (!open) {
            return;
        }
        open = false;
        sender.release();
        toFighter.accept(JointViewWatch.encode(false));
    }

    /**
     * One frame on the partner's machine.
     *
     * @param aimWorld  the world point under the mouse, or null when it is off the view
     * @param inputLive false while the game window is not in front: nothing is held then
     */
    public void tick(float[] aimWorld, boolean inputLive) {
        long now = clock.getAsLong();
        for (String body : inbox.get()) {
            model.offer(JointViewFrame.decode(body), now);
        }
        if (!open) {
            return;
        }
        if (JointViewWatch.heartbeatDue(watchSentAt, now)) {
            watchSentAt = now;
            toFighter.accept(JointViewWatch.encode(true));
        }
        if (!inputLive) {
            if (!releasedForFocus) {
                releasedForFocus = true;
                sender.release();
            }
            return;
        }
        releasedForFocus = false;
        Set<String> held = capture.held(null);
        boolean aim = aimWorld != null && aimWorld.length >= 2 && Float.isFinite(aimWorld[0])
                && Float.isFinite(aimWorld[1]);
        sender.tick(held, aim ? JointPilotInput.AIM_WORLD : JointPilotInput.AIM_NONE, aim ? aimWorld[0] : 0f,
                aim ? aimWorld[1] : 0f, model.lastSeq());
    }
}
