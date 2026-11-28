package coop.joint;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The partner's held piloting actions, read from the keyboard and mouse each frame while a battle
 * view has focus. It polls key state rather than following key events, so a release that happened
 * while the view was busy is never missed and a ship never keeps turning on its own.
 */
public final class JointPilotCapture {

    /** Where key and button state comes from; the real one is LWJGL, tests pass their own. */
    public interface Source {
        boolean keyDown(int code);

        /** @param button 0 left, 1 right, 2 middle */
        boolean mouseDown(int button);
    }

    /** LWJGL's global state, as Cooperative Combat itself reads keys. */
    public static final Source LWJGL = new Source() {
        @Override
        public boolean keyDown(int code) {
            try {
                return Keyboard.isKeyDown(code);
            } catch (RuntimeException | LinkageError ex) {
                return false;
            }
        }

        @Override
        public boolean mouseDown(int button) {
            try {
                return Mouse.isButtonDown(button);
            } catch (RuntimeException | LinkageError ex) {
                return false;
            }
        }
    };

    private final JointPilotKeys keys;
    private final Source source;

    public JointPilotCapture(JointPilotKeys keys, Source source) {
        this.keys = keys == null ? JointPilotKeys.defaults() : keys;
        this.source = source == null ? LWJGL : source;
    }

    public JointPilotKeys keys() {
        return keys;
    }

    /**
     * The actions held right now.
     *
     * @param suppressed key codes to ignore this frame (for example while a modifier for the view's
     *                   own shortcuts is down); may be null
     */
    public Set<String> held(Set<Integer> suppressed) {
        Set<String> out = new LinkedHashSet<>();
        for (Map.Entry<String, List<Integer>> e : keys.asMap().entrySet()) {
            for (int code : e.getValue()) {
                if (suppressed != null && suppressed.contains(code)) {
                    continue;
                }
                if (down(code)) {
                    out.add(e.getKey());
                    break;
                }
            }
        }
        return out;
    }

    private boolean down(int code) {
        if (code == JointPilotKeys.MOUSE_LEFT) {
            return source.mouseDown(0);
        }
        if (code == JointPilotKeys.MOUSE_RIGHT) {
            return source.mouseDown(1);
        }
        if (code == JointPilotKeys.MOUSE_MIDDLE) {
            return source.mouseDown(2);
        }
        return code > 0 && source.keyDown(code);
    }
}
