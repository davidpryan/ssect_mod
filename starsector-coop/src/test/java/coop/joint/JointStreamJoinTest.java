package coop.joint;

import com.fs.starfarer.api.campaign.CustomVisualDialogDelegate;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.ui.CustomPanelAPI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.input.Keyboard;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Watch and fly" on the join prompt: main's join any battle puts {@link JoinBattleDialog} up first in
 * every battle (the joint map dialog waits for it), so the battle stream has to start from there too.
 */
class JointStreamJoinTest {

    @AfterEach
    void reset() {
        JointHooks.reset();
    }

    /** A campaign dialog that records its options and the custom views it was asked to show. */
    private static final class FakeDialog {
        final Map<String, Object> options = new LinkedHashMap<>();
        final List<CustomVisualDialogDelegate> views = new ArrayList<>();
        int dismissed;
        int viewsDismissed;

        InteractionDialogAPI dialog() {
            TextPanelAPI text = proxy(TextPanelAPI.class, (name, args) -> null);
            OptionPanelAPI panel = proxy(OptionPanelAPI.class, (name, args) -> {
                if (name.equals("clearOptions")) {
                    options.clear();
                } else if (name.equals("addOption") && args.length >= 2) {
                    options.put((String) args[0], args[1]);
                }
                return null;
            });
            return proxy(InteractionDialogAPI.class, (name, args) -> switch (name) {
                case "getTextPanel" -> text;
                case "getOptionPanel" -> panel;
                case "dismiss" -> {
                    dismissed++;
                    yield null;
                }
                case "showCustomVisualDialog" -> {
                    CustomVisualDialogDelegate view = (CustomVisualDialogDelegate) args[2];
                    views.add(view);
                    // the engine hands the view its callbacks; dismissing reports back, as it does in game
                    CustomVisualDialogDelegate.DialogCallbacks callbacks = proxy(
                            CustomVisualDialogDelegate.DialogCallbacks.class, (n, a) -> {
                                if (n.equals("dismissDialog")) {
                                    viewsDismissed++;
                                    view.reportDismissed(0);
                                }
                                return null;
                            });
                    view.init(proxy(CustomPanelAPI.class, (n, a) -> null), callbacks);
                    yield null;
                }
                default -> null;
            });
        }
    }

    private interface Answer {
        Object answer(String method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Answer answer) {
        return (T) Proxy.newProxyInstance(JointStreamJoinTest.class.getClassLoader(), new Class<?>[]{type},
                (self, method, args) -> {
                    Object[] a = args == null ? new Object[0] : args;
                    switch (method.getName()) {
                        case "hashCode":
                            return System.identityHashCode(self);
                        case "equals":
                            return self == a[0];
                        case "toString":
                            return type.getSimpleName();
                        default:
                            Object out = answer.answer(method.getName(), a);
                            if (out == null && method.getReturnType() == boolean.class) {
                                return false;
                            }
                            if (out == null && method.getReturnType() == float.class) {
                                return 0f;
                            }
                            if (out == null && method.getReturnType() == int.class) {
                                return 0;
                            }
                            return out;
                    }
                });
    }

    private static List<String> streamLines(List<JointHooks.Outbound> out) {
        List<String> lines = new ArrayList<>();
        for (JointHooks.Outbound o : out) {
            if (JointWire.JOINT_ORDER.equals(o.type()) && JointStreamWatch.isLine(o.body())) {
                lines.add(o.body().startsWith(JointStreamWatch.encodeClosed()) ? "closed" : "open");
            }
        }
        return lines;
    }

    @Test
    void theJoinPromptOffersTheStreamOnlyWithJointCommand() {
        FakeDialog fake = new FakeDialog();
        JoinBattleDialog off = new JoinBattleDialog(new JoinBattleController(() -> 0L), () -> 0L);
        off.init(fake.dialog());
        assertFalse(fake.options.containsKey(JoinBattleDialog.TEXT_STREAM), "joint command is off: Parsec only");
        assertFalse(off.howToFly("Sam").contains(JoinBattleDialog.TEXT_STREAM));

        JointHooks.setSettingsSource(() -> Map.of(JointCommandSettings.KEY_MODE, "CO_ADMIRALS"));
        FakeDialog on = new FakeDialog();
        JoinBattleDialog prompt = new JoinBattleDialog(new JoinBattleController(() -> 0L), () -> 0L);
        prompt.init(on.dialog());
        assertTrue(on.options.containsKey(JoinBattleDialog.TEXT_STREAM));
        String how = prompt.howToFly("Sam");
        assertTrue(how.contains("Watch and fly (beta)") && how.contains("Parsec"), how);
    }

    @Test
    void watchAndFlyOpensTheStreamAndEscBringsThePromptBack() {
        JointHooks.setSettingsSource(() -> Map.of(JointCommandSettings.KEY_MODE, "CO_ADMIRALS"));
        List<JointHooks.Outbound> out = new ArrayList<>();
        JointHooks.setOutboundSink(out::add);
        long[] now = {1_000L};
        FakeDialog fake = new FakeDialog();
        JoinBattleDialog prompt = new JoinBattleDialog(new JoinBattleController(() -> now[0]), () -> now[0]);
        prompt.init(fake.dialog());

        prompt.optionSelected(JoinBattleDialog.TEXT_STREAM, fake.options.get(JoinBattleDialog.TEXT_STREAM));
        assertEquals(1, fake.views.size(), "the stream window opened");
        JointStreamWindow window = prompt.stream();
        assertNotNull(window);
        assertTrue(window.isShowing());
        assertTrue(prompt.bridgeTitle().endsWith("(stream)"));
        assertEquals(List.of("open"), streamLines(out), "the fighting machine is asked for pictures");
        assertTrue(window.statusLine().contains("You fly no ship now"), window.statusLine());

        window.panel().processInput(List.of(JointFakeInput.keyDown(Keyboard.KEY_ESCAPE)));
        assertFalse(window.isShowing());
        assertEquals(1, fake.viewsDismissed);
        assertEquals(List.of("open", "closed"), streamLines(out), "Esc tells the fighting machine to stop");
        assertTrue(fake.options.containsKey(JoinBattleDialog.TEXT_STREAM), "the prompt is back with its options");
        assertEquals(0, fake.dismissed, "Esc closes the stream, not the prompt");

        prompt.optionSelected(JoinBattleDialog.TEXT_STREAM, fake.options.get(JoinBattleDialog.TEXT_STREAM));
        assertEquals(2, fake.views.size(), "it opens again");
        prompt.close();
        assertFalse(window.isShowing(), "the end of the battle takes the stream down with the prompt");
        assertEquals(List.of("open", "closed", "open", "closed"), streamLines(out));
        assertEquals(1, fake.dismissed);
    }
}
