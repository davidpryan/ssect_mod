package coop.joint;

import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.PositionAPI;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

/** Test stand-ins for the engine's input events and panel positions, built as proxies. */
final class JointFakeInput {

    private JointFakeInput() {
    }

    static InputEventAPI keyDown(int key) {
        return event(Map.of("isKeyboardEvent", true, "isKeyDownEvent", true, "getEventValue", key));
    }

    static InputEventAPI mouseMove(int x, int y) {
        return event(Map.of("isMouseEvent", true, "isMouseMoveEvent", true, "getX", x, "getY", y));
    }

    static InputEventAPI mouseDown(int x, int y) {
        return event(Map.of("isMouseEvent", true, "isMouseDownEvent", true, "isLMBDownEvent", true,
                "getX", x, "getY", y));
    }

    static InputEventAPI event(Map<String, Object> answers) {
        Map<String, Object> state = new HashMap<>(answers);
        state.put("isConsumed", false);
        return (InputEventAPI) Proxy.newProxyInstance(JointFakeInput.class.getClassLoader(),
                new Class<?>[]{InputEventAPI.class}, (proxy, method, args) -> {
                    String name = method.getName();
                    if (name.equals("consume")) {
                        state.put("isConsumed", true);
                        return null;
                    }
                    if (name.equals("toString")) {
                        return "fake " + answers;
                    }
                    Object v = state.get(name);
                    if (v != null) {
                        return v;
                    }
                    Class<?> r = method.getReturnType();
                    if (r == boolean.class) {
                        return false;
                    }
                    if (r == int.class) {
                        return 0;
                    }
                    if (r == float.class) {
                        return 0f;
                    }
                    if (r == char.class) {
                        return '\0';
                    }
                    return null;
                });
    }

    static PositionAPI position(float x, float y, float w, float h) {
        Map<String, Object> answers = Map.of("getX", x, "getY", y, "getWidth", w, "getHeight", h);
        return (PositionAPI) Proxy.newProxyInstance(JointFakeInput.class.getClassLoader(),
                new Class<?>[]{PositionAPI.class}, (proxy, method, args) -> {
                    Object v = answers.get(method.getName());
                    if (v != null) {
                        return v;
                    }
                    Class<?> r = method.getReturnType();
                    if (r == float.class) {
                        return 0f;
                    }
                    if (r == boolean.class) {
                        return false;
                    }
                    if (r == int.class) {
                        return 0;
                    }
                    return r.isInstance(proxy) ? proxy : null;
                });
    }
}
