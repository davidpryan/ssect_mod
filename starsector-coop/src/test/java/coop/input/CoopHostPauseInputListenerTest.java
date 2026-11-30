package coop.input;

import com.fs.starfarer.api.input.InputEventAPI;
import coop.time.CoopFastForwardKeys;
import coop.time.CoopSharedPauseCoordinator;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopHostPauseInputListenerTest {

    @Test
    void pauseKeyPressSetsHostIntentFromObservedStateAndConsumes() {
        CoopSharedPauseCoordinator coordinator = new CoopSharedPauseCoordinator();
        coordinator.setObservedPaused(false); // running
        CoopHostPauseInputListener listener = new CoopHostPauseInputListener(coordinator);
        RecordingPauseEvent press = new RecordingPauseEvent(true, false);

        listener.processCampaignInputPreCore(List.of(press.proxy()));

        // Running + press -> host wants pause; event consumed so vanilla never flips the clock itself.
        assertTrue(coordinator.hostPauseIntent());
        assertTrue(press.consumed);

        // Paused + press -> host wants to run again.
        coordinator.setObservedPaused(true);
        RecordingPauseEvent pressAgain = new RecordingPauseEvent(true, false);
        listener.processCampaignInputPreCore(List.of(pressAgain.proxy()));
        assertFalse(coordinator.hostPauseIntent());
    }

    @Test
    void nonDownEdgeAndConsumedEventsAreIgnored() {
        CoopSharedPauseCoordinator coordinator = new CoopSharedPauseCoordinator();
        coordinator.setObservedPaused(false);
        CoopHostPauseInputListener listener = new CoopHostPauseInputListener(coordinator);
        RecordingPauseEvent notDown = new RecordingPauseEvent(false, false);
        RecordingPauseEvent alreadyConsumed = new RecordingPauseEvent(true, true);

        listener.processCampaignInputPreCore(List.of(notDown.proxy(), alreadyConsumed.proxy()));

        assertFalse(coordinator.hostPauseIntent());
        assertFalse(notDown.consumed);
    }

    @Test
    void aHoldModeHostFastForwardPressIsTakenFromVanillaAndRecorded() {
        CoopSharedPauseCoordinator coordinator = new CoopSharedPauseCoordinator();
        CoopFastForwardKeys keys = new CoopFastForwardKeys();
        CoopHostPauseInputListener listener = new CoopHostPauseInputListener(coordinator, keys, () -> true);
        RecordingPauseEvent press = new RecordingPauseEvent("FAST_FORWARD", true, false);

        listener.processCampaignInputPreCore(List.of(press.proxy()));

        // Consumed, so vanilla's forced toggle mode does not flip the speed; the pump holds it instead.
        assertTrue(press.consumed);
        assertEquals(54, keys.heldKeyCode());
        assertEquals(Boolean.TRUE, keys.tick(CoopFastForwardKeys.Mode.HOLD, false, true));
        assertFalse(coordinator.hostPauseIntent(), "a speed press is not a pause press");
    }

    @Test
    void aTapModeHostFastForwardPressIsLeftToVanilla() {
        CoopSharedPauseCoordinator coordinator = new CoopSharedPauseCoordinator();
        CoopFastForwardKeys keys = new CoopFastForwardKeys();
        CoopHostPauseInputListener listener = new CoopHostPauseInputListener(coordinator, keys, () -> false);
        RecordingPauseEvent press = new RecordingPauseEvent("FAST_FORWARD", true, false);

        listener.processCampaignInputPreCore(List.of(press.proxy()));

        assertFalse(press.consumed, "vanilla's own toggle handles a tap, as before");
        assertNull(keys.tick(CoopFastForwardKeys.Mode.TAP, false, false));
    }

    // ---- Issue #110: a co-op failure never leaves the engine callback --------------------------

    @Test
    void aThrowingCoordinatorLeavesThatPressToVanillaAndTheNextPressStillWorks() {
        ThrowingOnceCoordinator coordinator = new ThrowingOnceCoordinator();
        coordinator.setObservedPaused(false);
        CoopHostPauseInputListener listener = new CoopHostPauseInputListener(coordinator);
        RecordingPauseEvent first = new RecordingPauseEvent(true, false);
        RecordingPauseEvent second = new RecordingPauseEvent(true, false);
        coop.util.CoopGuard.resetForTest();

        // Pre-fix the IllegalStateException went straight out of processCampaignInputPreCore into the
        // engine's input dispatch, which ends the game.
        listener.processCampaignInputPreCore(List.of(first.proxy(), second.proxy()));

        // The failed press is left unconsumed, so vanilla's own pause still reaches the host clock
        // (the documented fallback); the next event in the same list is handled as normal.
        assertFalse(first.consumed, "a press the co-op side could not take is left to vanilla");
        assertTrue(second.consumed);
        assertTrue(coordinator.hostPauseIntent());
        assertEquals(1L, coop.util.CoopGuard.failureCount(CoopHostPauseInputListener.class));
        coop.util.CoopGuard.resetForTest();
    }

    /** Throws on the first host pause key, then behaves. */
    private static final class ThrowingOnceCoordinator extends CoopSharedPauseCoordinator {
        private boolean thrown;

        @Override
        public synchronized void onHostPauseKey() {
            if (!thrown) {
                thrown = true;
                throw new IllegalStateException("test: coordinator failure");
            }
            super.onHostPauseKey();
        }
    }

    private static final class RecordingPauseEvent {
        private final String control;
        private final boolean down;
        private boolean consumed;

        private RecordingPauseEvent(boolean down, boolean consumed) {
            this("GENERAL_PAUSE", down, consumed);
        }

        private RecordingPauseEvent(String control, boolean down, boolean consumed) {
            this.control = control;
            this.down = down;
            this.consumed = consumed;
        }

        private InputEventAPI proxy() {
            return (InputEventAPI) Proxy.newProxyInstance(
                    InputEventAPI.class.getClassLoader(),
                    new Class<?>[]{InputEventAPI.class},
                    (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "isConsumed" -> {
                                return consumed;
                            }
                            case "consume" -> {
                                consumed = true;
                                return null;
                            }
                            case "isControlDownEvent" -> {
                                return down && control.equals(args[0]);
                            }
                            case "getEventValue" -> {
                                return 54;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        }
                    });
        }
    }
}
