package coop.joint;

import com.fs.starfarer.api.input.InputEventAPI;
import org.lwjgl.opengl.Display;

import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/**
 * Flying from the battle stream: the partner's held keys ({@link JointPilotCapture}, the
 * {@value JointPilotKeys#KEY} layout) and the mouse over the picture go to the fighting machine as
 * {@link JointPilotInput} lines ({@link JointPilotSender}), where Cooperative Combat's player 2 seat
 * flies the partner's ship. The mouse is a screen aim ({@code s}): 0..1 across the fighter's own
 * view, which is exactly what the picture shows. Each line also carries the last frame shown, as
 * the shared contract asks.
 *
 * <p>When this game window is not the active one (two windows on one Mac), every key is released:
 * LWJGL keeps reporting a key held if it was let go while another window had focus.
 */
public final class JointStreamPilot implements JointStreamPanel.Input {

    private final JointPilotCapture capture;
    private final JointPilotSender sender;
    private final JointStreamView view;
    private final BooleanSupplier focused;
    private boolean released = true;

    public JointStreamPilot(JointPilotCapture capture, JointPilotSender sender, JointStreamView view,
                            BooleanSupplier focused) {
        this.capture = capture;
        this.sender = sender;
        this.view = view;
        this.focused = focused == null ? () -> true : focused;
    }

    /** The real thing: keys from {@code coop.joint.pilotKeys}, LWJGL state, sent through {@link JointHooks}. */
    public static JointStreamPilot create(JointStreamView view, LongSupplier clock) {
        JointPilotKeys keys = JointPilotKeys.parse(JointHooks.rawSettings().get(JointPilotKeys.KEY));
        return new JointStreamPilot(new JointPilotCapture(keys, JointPilotCapture.LWJGL),
                JointPilotSender.toFighter(clock), view, JointStreamPilot::displayActive);
    }

    @Override
    public void onFrame(float amount, List<InputEventAPI> events, float aimX, float aimY) {
        boolean active;
        try {
            active = focused.getAsBoolean();
        } catch (RuntimeException | LinkageError ex) {
            active = true;
        }
        if (!active) {
            if (!released) {
                onHidden();
            }
            return;
        }
        Set<String> held = capture.held(null);
        boolean aiming = Float.isFinite(aimX) && Float.isFinite(aimY);
        sender.tick(held, aiming ? JointPilotInput.AIM_SCREEN : JointPilotInput.AIM_NONE,
                aiming ? aimX : 0f, aiming ? aimY : 0f, view == null ? 0L : view.shownSeq());
        released = false;
    }

    @Override
    public void onHidden() {
        sender.release();
        released = true;
    }

    /** Help text for the dialog: the flying keys in use. */
    public String describeKeys() {
        return capture.keys().describe();
    }

    private static boolean displayActive() {
        try {
            return Display.isActive();
        } catch (RuntimeException | LinkageError ex) {
            return true;
        }
    }
}
