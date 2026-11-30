package coop.input;

import com.fs.starfarer.api.campaign.listeners.CampaignInputListener;
import com.fs.starfarer.api.input.InputEventAPI;
import coop.time.CoopFastForwardKeys;
import coop.time.CoopSharedPauseCoordinator;
import coop.util.CoopGuard;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Phase 11 host-side pause capture. The host is authoritative over the shared clock, so it must not
 * let vanilla toggle its own clock directly off the pause key: when another intent (guest pause, or
 * Phase 14 combat) is forcing the world paused and the host taps pause, a raw vanilla toggle would
 * unpause the clock for a single frame before {@code CoopNetPump.syncHostSharedPause} re-applies the
 * OR-of-intents — a visible flicker.
 *
 * <p>This listener intercepts the {@code GENERAL_PAUSE} press edge, flips {@code hostPauseIntent} on
 * the shared {@link CoopSharedPauseCoordinator}, and consumes the event so vanilla never flips the
 * clock. The host clock is then driven solely by {@code setPaused(effectivePaused)}. Vanilla
 * <i>auto</i>-pause (combat warnings, messages, etc.) does not come through this control, so it still
 * reaches the clock and is picked up as host intent by the pump's edge detection.
 *
 * <p>Unlike {@link CoopCampaignInputBlocker} (guest) this does not block world input or fast-forward;
 * the host plays normally apart from the pause-key capture.
 *
 * <p><b>Archon track: a hold-mode fast-forward key.</b> The session forces vanilla's toggle mode, so a
 * host whose own setting is hold mode would get a tap. While {@code holdMode} answers true, the
 * {@code FAST_FORWARD} press edge is consumed here (so vanilla does not flip the field) and recorded on
 * {@link CoopFastForwardKeys}; the pump turns fast-forward on, and off again when the key is let go.
 * In tap mode the press is left to vanilla's own toggle, as before.
 */
public final class CoopHostPauseInputListener implements CampaignInputListener {
    private static final int INPUT_PRIORITY = Integer.MAX_VALUE;
    private static final String GENERAL_PAUSE = "GENERAL_PAUSE";
    private static final String FAST_FORWARD = "FAST_FORWARD";

    private final CoopSharedPauseCoordinator pauseCoordinator;
    private final CoopFastForwardKeys fastForwardKeys;
    private final BooleanSupplier holdMode;

    public CoopHostPauseInputListener(CoopSharedPauseCoordinator pauseCoordinator) {
        this(pauseCoordinator, null, () -> false);
    }

    /**
     * @param fastForwardKeys where a hold-mode fast-forward press goes; null leaves the key to vanilla
     * @param holdMode        whether this player works the fast-forward key as a hold
     */
    public CoopHostPauseInputListener(CoopSharedPauseCoordinator pauseCoordinator,
                                      CoopFastForwardKeys fastForwardKeys, BooleanSupplier holdMode) {
        this.pauseCoordinator = Objects.requireNonNull(pauseCoordinator, "pauseCoordinator");
        this.fastForwardKeys = fastForwardKeys;
        this.holdMode = holdMode == null ? () -> false : holdMode;
    }

    @Override
    public int getListenerInputPriority() {
        return INPUT_PRIORITY;
    }

    /**
     * Issue #110: this is a bare engine callback, so nothing may leave it. Each event is handled on
     * its own behind {@link CoopGuard}, so one bad event cannot stop the rest of the list.
     *
     * <p><b>On a failure the key is left to vanilla, not swallowed.</b> The event is consumed only
     * after the co-op side has taken the press. If the coordinator (or the fast-forward record)
     * throws, the press stays unconsumed and vanilla handles it: the host's pause key still pauses,
     * and the pump's edge detection picks the clock change up as host intent, the same way it picks
     * up vanilla's auto-pause; a hold-mode fast-forward press falls back to vanilla's toggle. The
     * cost is the one-frame flicker described above, never a dead key on the host.
     */
    @Override
    public void processCampaignInputPreCore(List<InputEventAPI> events) {
        if (events == null) {
            return;
        }
        for (InputEventAPI event : events) {
            CoopGuard.run(CoopHostPauseInputListener.class, "host pause/fast-forward key capture",
                    () -> handle(event));
        }
    }

    private void handle(InputEventAPI event) {
        if (event == null || event.isConsumed()) {
            return;
        }
        if (isPauseDownEdge(event)) {
            pauseCoordinator.onHostPauseKey();
            event.consume();
        } else if (fastForwardKeys != null && isFastForwardDownEdge(event) && holdMode.getAsBoolean()) {
            fastForwardKeys.recordPress(event.getEventValue());
            event.consume();
        }
    }

    @Override
    public void processCampaignInputPreFleetControl(List<InputEventAPI> events) {
    }

    @Override
    public void processCampaignInputPostCore(List<InputEventAPI> events) {
    }

    private boolean isPauseDownEdge(InputEventAPI event) {
        try {
            return event.isControlDownEvent(GENERAL_PAUSE);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean isFastForwardDownEdge(InputEventAPI event) {
        try {
            return event.isControlDownEvent(FAST_FORWARD);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
