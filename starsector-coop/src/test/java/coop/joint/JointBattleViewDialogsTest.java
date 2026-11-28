package coop.joint;

import com.fs.starfarer.api.campaign.CustomVisualDialogDelegate;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import coop.combat.CoopBattleStatus;
import coop.combat.CoopStalledAdvance;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.input.Keyboard;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where the battle view opens from and what keeps it streaming: the shared window, the join any
 * battle prompt, and a battle the partner joined without their fleet. No game: the dialogs are
 * recording proxies.
 */
class JointBattleViewDialogsTest {

    private final List<JointHooks.Outbound> sent = new ArrayList<>();

    @BeforeEach
    void wire() {
        JointHooks.reset();
        JointHooks.setOutboundSink(sent::add);
        JointHooks.setPartnerName(() -> "Sam");
        JointHooks.setSettingsSource(() -> Map.of(JointCommandSettings.KEY_MODE, "CO_ADMIRALS"));
    }

    @AfterEach
    void unwire() {
        JointHooks.reset();
    }

    /** A recording interaction dialog: options by text, paragraphs, the custom dialogs it showed. */
    private static final class FakeDialog {
        final Map<String, Object> options = new LinkedHashMap<>();
        final List<String> paragraphs = new ArrayList<>();
        final List<CustomVisualDialogDelegate> shown = new ArrayList<>();
        boolean dismissed;
        boolean failShow;

        final InteractionDialogAPI api = proxy(InteractionDialogAPI.class, (m, a) -> switch (m.getName()) {
            case "getTextPanel" -> text();
            case "getOptionPanel" -> optionPanel();
            case "showCustomVisualDialog" -> {
                if (failShow) {
                    throw new IllegalStateException("no screen");
                }
                CustomVisualDialogDelegate delegate = (CustomVisualDialogDelegate) a[2];
                shown.add(delegate);
                delegate.init(null, proxy(CustomVisualDialogDelegate.DialogCallbacks.class, (m2, a2) -> {
                    if (m2.getName().equals("dismissDialog")) {
                        delegate.reportDismissed(0);
                    }
                    return null;
                }));
                yield null;
            }
            case "dismiss" -> {
                dismissed = true;
                yield null;
            }
            default -> null;
        });

        private TextPanelAPI text() {
            return proxy(TextPanelAPI.class, (m, a) -> {
                if (m.getName().equals("addParagraph") && a != null && a.length > 0) {
                    paragraphs.add(String.valueOf(a[0]));
                } else if (m.getName().equals("clear")) {
                    paragraphs.clear();
                }
                return null;
            });
        }

        private OptionPanelAPI optionPanel() {
            return proxy(OptionPanelAPI.class, (m, a) -> {
                if (m.getName().equals("addOption") && a != null && a.length >= 2) {
                    options.put(String.valueOf(a[0]), a[1]);
                } else if (m.getName().equals("clearOptions")) {
                    options.clear();
                }
                return null;
            });
        }
    }

    private interface Handler {
        Object call(Method method, Object[] args);
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Handler handler) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            switch (m.getName()) {
                case "hashCode":
                    return System.identityHashCode(p);
                case "equals":
                    return p == a[0];
                case "toString":
                    return "fake " + type.getSimpleName();
                default:
                    break;
            }
            Object out = handler.call(m, a);
            if (out != null) {
                return out;
            }
            Class<?> r = m.getReturnType();
            if (r == boolean.class) {
                return false;
            }
            if (r == float.class) {
                return 0f;
            }
            if (r == int.class) {
                return 0;
            }
            if (r == long.class) {
                return 0L;
            }
            if (List.class.isAssignableFrom(r)) {
                return new ArrayList<>();
            }
            return null;
        });
    }

    private List<Boolean> viewSignals() {
        List<Boolean> out = new ArrayList<>();
        for (JointHooks.Outbound o : sent) {
            Boolean open = JointWire.JOINT_ORDER.equals(o.type()) ? JointViewWatch.decode(o.body()) : null;
            if (open != null) {
                out.add(open);
            }
        }
        return out;
    }

    @Test
    void theWindowStreamsWhileOpenAndReportsEachCloseOnce() {
        FakeDialog dialog = new FakeDialog();
        JointBattleViewWindow window = new JointBattleViewWindow("test");
        int[] closes = {0};
        int[] tabs = {0};
        assertTrue(window.open(dialog.api, () -> tabs[0]++, "hint", () -> closes[0]++));
        assertTrue(window.isOpen());
        assertNotNull(window.panel());
        assertEquals(List.of(true), viewSignals(), "opening asks the fighting machine for the stream");
        assertFalse(window.open(dialog.api, null, null, null), "one view at a time");

        window.close();
        assertFalse(window.isOpen());
        assertEquals(1, closes[0]);
        assertEquals(Boolean.FALSE, viewSignals().get(viewSignals().size() - 1), "closing stops the stream");
        window.close();
        dialog.shown.get(0).reportDismissed(0);
        assertEquals(1, closes[0], "a second close or a late dismiss report is not another close");
        assertEquals(0, tabs[0]);
    }

    @Test
    void aWindowThatCannotOpenLeavesNothingOpen() {
        FakeDialog dialog = new FakeDialog();
        dialog.failShow = true;
        JointBattleViewWindow window = new JointBattleViewWindow("test");
        int[] closes = {0};
        assertFalse(window.open(dialog.api, null, null, () -> closes[0]++));
        assertFalse(window.isOpen());
        assertEquals(0, closes[0]);
        assertFalse(viewSignals().contains(true), "no stream is asked for");
        float[] size = JointBattleViewWindow.viewSize(1920f, 1080f);
        assertEquals(1920f - 2 * JointBattleViewWindow.VIEW_MARGIN, size[0], 0.001f);
    }

    @Test
    void theJoinPromptOffersTheViewOnceTheyFlyAShip() {
        JoinBattleController controller = new JoinBattleController(() -> 0L);
        CoopBattleStatus status = new CoopBattleStatus("b1", 1, 0, List.of(
                new CoopBattleStatus.ShipRecord("f1", "wolf", "ISS Wolfpack", false, 1f, 0f,
                        CoopBattleStatus.ShipState.ALIVE)), List.of());
        String body = JoinBattleWire.encodeInfo(new JoinBattleWire.Info(JoinBattleWire.CcState.READY, "Fly with I", 0f, 0f))
                + "\n" + JoinBattleWire.encodeShip(new JoinBattleWire.ShipSeat("f1", JoinBattleWire.Pilot.PLAYER_2,
                JoinBattleWire.Owner.FIGHTER, "Wolf"));
        controller.tick("b1", status, body, false);
        assertEquals("ISS Wolfpack", controller.flying());

        FakeDialog dialog = new FakeDialog();
        JoinBattleDialog join = new JoinBattleDialog(controller, () -> 0L);
        join.init(dialog.api);
        assertEquals(JoinBattleDialog.Page.FLYING, join.page());
        assertTrue(dialog.paragraphs.contains(JoinBattleDialog.VIEW_FLYING));
        Object view = dialog.options.get(JoinBattleDialog.TEXT_VIEW);
        assertNotNull(view, "the flying page offers the battle view");

        join.optionSelected(JoinBattleDialog.TEXT_VIEW, view);
        assertTrue(join.isViewOpen());
        assertTrue(join.bridgeTitle().endsWith("(battle view open)"));
        assertEquals(List.of(true), viewSignals());

        join.close();
        assertFalse(join.isViewOpen(), "the prompt going away closes the view");
        assertEquals(Boolean.FALSE, viewSignals().get(viewSignals().size() - 1));
        assertTrue(dialog.dismissed);
    }

    @Test
    void theJoinPromptLeavesTheViewOutWithoutJointCommand() {
        JointHooks.setSettingsSource(Map::of); // joint command off: the fighter would send no picture
        JoinBattleController controller = new JoinBattleController(() -> 0L);
        CoopBattleStatus status = new CoopBattleStatus("b1", 1, 0, List.of(
                new CoopBattleStatus.ShipRecord("f1", "wolf", "ISS Wolfpack", false, 1f, 0f,
                        CoopBattleStatus.ShipState.ALIVE)), List.of());
        controller.tick("b1", status, JoinBattleWire.encodeShip(new JoinBattleWire.ShipSeat("f1",
                JoinBattleWire.Pilot.PLAYER_2, JoinBattleWire.Owner.FIGHTER, "Wolf")), false);
        FakeDialog dialog = new FakeDialog();
        JoinBattleDialog join = new JoinBattleDialog(controller, () -> 0L);
        join.init(dialog.api);
        assertEquals(JoinBattleDialog.Page.FLYING, join.page());
        assertNull(dialog.options.get(JoinBattleDialog.TEXT_VIEW));
        assertFalse(dialog.paragraphs.contains(JoinBattleDialog.VIEW_FLYING));
        assertNotNull(dialog.options.get(JoinBattleDialog.TEXT_ANOTHER));
    }

    @Test
    void theJoinPromptSaysSoWhenTheViewCannotOpen() {
        JoinBattleController controller = new JoinBattleController(() -> 0L);
        CoopBattleStatus status = new CoopBattleStatus("b1", 1, 0, List.of(
                new CoopBattleStatus.ShipRecord("f1", "wolf", "ISS Wolfpack", false, 1f, 0f,
                        CoopBattleStatus.ShipState.ALIVE)), List.of());
        controller.tick("b1", status, JoinBattleWire.encodeShip(new JoinBattleWire.ShipSeat("f1",
                JoinBattleWire.Pilot.PLAYER_2, JoinBattleWire.Owner.FIGHTER, "Wolf")), false);
        FakeDialog dialog = new FakeDialog();
        dialog.failShow = true;
        JoinBattleDialog join = new JoinBattleDialog(controller, () -> 0L);
        join.init(dialog.api);
        join.optionSelected(JoinBattleDialog.TEXT_VIEW, dialog.options.get(JoinBattleDialog.TEXT_VIEW));
        assertFalse(join.isViewOpen());
        assertTrue(dialog.paragraphs.stream().anyMatch(p -> p.startsWith("The battle view could not open")));
        assertNotNull(dialog.options.get(JoinBattleDialog.TEXT_VIEW), "still offered, to try again");
    }

    @Test
    void theMapDialogOpensTheSameWindow() {
        FakeDialog dialog = new FakeDialog();
        JointMapDialog map = new JointMapDialog("Sam", JointCommandMode.CO_ADMIRALS, null, () -> 0L);
        map.init(dialog.api);
        map.optionSelected(JointMapDialog.TEXT_VIEW, dialog.options.get(JointMapDialog.TEXT_VIEW));
        assertTrue(map.isViewOpen());
        assertNotNull(map.viewPanel());
        map.close();
        assertFalse(map.isViewOpen());
        assertNull(map.viewPanel());
        assertEquals(Boolean.FALSE, viewSignals().get(viewSignals().size() - 1));
    }

    private static InputEventAPI keyDown(int key) {
        boolean[] consumed = {false};
        return proxy(InputEventAPI.class, (m, a) -> switch (m.getName()) {
            case "isKeyDownEvent", "isKeyboardEvent" -> true;
            case "getEventValue" -> key;
            case "isConsumed" -> consumed[0];
            case "consume" -> {
                consumed[0] = true;
                yield null;
            }
            default -> null;
        });
    }

    private static PositionAPI box() {
        return proxy(PositionAPI.class, (m, a) -> switch (m.getName()) {
            case "getWidth" -> 800f;
            case "getHeight" -> 600f;
            default -> null;
        });
    }

    @Test
    void tabGoesBetweenTheMapAndTheViewYouFlyIn() {
        long[] now = {1_000L};
        FakeDialog dialog = new FakeDialog();
        JointMapDialog map = new JointMapDialog("Sam", JointCommandMode.CO_ADMIRALS, null, () -> now[0]);
        map.init(dialog.api);
        assertNotNull(dialog.options.get(JointMapDialog.TEXT_VIEW), "the battle view is offered");
        assertNotNull(dialog.options.get(JointMapDialog.TEXT_STREAM), "and so is the stream");

        map.optionSelected(JointMapDialog.TEXT_OPEN, dialog.options.get(JointMapDialog.TEXT_OPEN));
        assertEquals(JointMapDialog.View.MAP, map.showing());
        map.mapPanel().positionChanged(box());
        map.mapPanel().processInput(List.of(keyDown(Keyboard.KEY_TAB)));
        now[0] += 10L;
        map.tickWatch();
        assertEquals(JointMapDialog.View.BATTLE, map.showing(), "Tab from the map opens the battle view first");
        assertTrue(map.isViewOpen());

        map.viewPanel().positionChanged(box());
        map.viewPanel().processInput(List.of(keyDown(Keyboard.KEY_TAB)));
        assertFalse(map.isViewOpen());
        now[0] += 10L;
        map.tickWatch();
        assertEquals(JointMapDialog.View.MAP, map.showing(), "and Tab there comes back to the map");
        assertTrue(map.bridgeTitle().endsWith("(open)"));
        assertEquals(Boolean.FALSE, viewSignals().get(viewSignals().size() - 1), "the view's stream stopped");

        map.close();
        assertEquals(JointMapDialog.View.NONE, map.showing());
    }

    @Test
    void mOpensTheBattleMapAndEscClosesItBeforeTheView() {
        FakeDialog dialog = new FakeDialog();
        JointBattleViewWindow window = new JointBattleViewWindow("test");
        int[] closes = {0};
        assertTrue(window.open(dialog.api, null, null, () -> closes[0]++));
        JointBattleViewPanel panel = window.panel();
        panel.positionChanged(box());
        panel.processInput(List.of(keyDown(Keyboard.KEY_M)));
        assertTrue(panel.battleMapOpen(), "M opens the battle map");
        panel.processInput(List.of(keyDown(Keyboard.KEY_ESCAPE)));
        assertFalse(panel.battleMapOpen(), "the first Esc closes the map");
        assertTrue(window.isOpen(), "and leaves the view open");
        panel.processInput(List.of(keyDown(Keyboard.KEY_M)));
        panel.processInput(List.of(keyDown(Keyboard.KEY_M)));
        assertFalse(panel.battleMapOpen(), "M again closes it too");
        panel.processInput(List.of(keyDown(Keyboard.KEY_ESCAPE)));
        assertFalse(window.isOpen(), "with no map open Esc closes the view");
        assertEquals(1, closes[0]);
    }

    /** A campaign battle with no partner fleet in it (no sector here, so no mirror is found). */
    private static CombatEngineAPI engine(Map<String, Object> data, boolean[] paused) {
        return proxy(CombatEngineAPI.class, (m, a) -> switch (m.getName()) {
            case "getCustomData" -> data;
            case "isInCampaign" -> true;
            case "isPaused" -> paused[0];
            default -> null;
        });
    }

    private long viewFrames() {
        return sent.stream().filter(o -> JointWire.JOINT_VIEW.equals(o.type())).count();
    }

    @Test
    void aPartnerWhoJoinedWithoutTheirFleetStillGetsTheView() throws Exception {
        Map<String, Object> data = new HashMap<>();
        boolean[] paused = {false};
        JointCommandCombatPlugin plugin = new JointCommandCombatPlugin();
        plugin.init(engine(data, paused));

        JointHooks.offerRemoteOrder(JointViewWatch.encode(true));
        plugin.advance(0.016f, List.of());
        assertEquals(1, viewFrames(), "joint command is idle, but the view streams");
        JointViewFrame frame = JointViewFrame.decode(sent.get(sent.size() - 1).body());
        assertNotNull(frame, "the frame decodes");

        // Paused, the engine may stop calling advance; the render pass stands in and keeps the view going.
        paused[0] = true;
        Thread.sleep(CoopStalledAdvance.STALL_MILLIS + 100L);
        plugin.renderInUICoords(null);
        assertEquals(2, viewFrames(), "the paused render pass streams too");

        JointHooks.offerRemoteOrder(JointViewWatch.encode(false));
        plugin.renderInUICoords(null);
        assertEquals(2, viewFrames(), "closed: no more frames");
    }
}
