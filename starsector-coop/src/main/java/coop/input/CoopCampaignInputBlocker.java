package coop.input;

import com.fs.starfarer.api.campaign.listeners.CampaignInputListener;
import com.fs.starfarer.api.input.InputEventAPI;
import coop.time.CoopFastForwardKeys;
import coop.time.CoopSharedPauseCoordinator;
import coop.util.CoopGuard;

import java.util.List;
import java.util.Set;

public class CoopCampaignInputBlocker implements CampaignInputListener {
    private static final int INPUT_PRIORITY = Integer.MAX_VALUE;
    // Control enum-constant names passed to InputEventAPI.isControlActivated/Down/Up(String).
    // The engine resolves these via Enum.valueOf on the obfuscated control enum in
    // starfarer_obf.jar. An unknown name throws IllegalArgumentException.
    private static final String GENERAL_PAUSE = "GENERAL_PAUSE";
    private static final String FAST_FORWARD = "FAST_FORWARD";
    private static final Set<String> LOCKED_CONTROLS = Set.of(
            GENERAL_PAUSE,
            FAST_FORWARD);

    // Phase 11 shared pause: instead of unconditionally swallowing GENERAL_PAUSE, a guest pause-key
    // press flips the shared-pause intent here; the host folds it into effectivePaused and the
    // guest's clock follows the host snapshot (the guest never setPaused locally). The event is
    // still consumed so vanilla never pauses the guest's clock directly. Null in legacy/unit paths.
    private final CoopSharedPauseCoordinator pauseCoordinator;

    // Archon track: the guest's fast-forward key is a request on the shared speed, the same way its
    // pause key is a request on the shared pause. The press edge is recorded here and the pump sends
    // it to the host; the event is still consumed, so vanilla never changes the guest's speed locally.
    // Null in legacy/unit paths, which keeps the old "the guest cannot fast-forward" behaviour.
    private final CoopFastForwardKeys fastForwardKeys;

    public CoopCampaignInputBlocker() {
        this(null);
    }

    public CoopCampaignInputBlocker(CoopSharedPauseCoordinator pauseCoordinator) {
        this(pauseCoordinator, null);
    }

    public CoopCampaignInputBlocker(CoopSharedPauseCoordinator pauseCoordinator,
                                    CoopFastForwardKeys fastForwardKeys) {
        this.pauseCoordinator = pauseCoordinator;
        this.fastForwardKeys = fastForwardKeys;
    }

    // Phase 9 interaction gate: while the remote player holds an interaction claim, the local player
    // may not give its fleet orders on the map (COOP_MP_DESIGN.md 8.5). Only map clicks are taken, and
    // only after the core UI has had its turn (processCampaignInputPreFleetControl), so the waiting
    // player keeps every own screen: the fleet, cargo, character, intel and map tabs, the ability bar
    // (Teleport to Partner) and the hotkeys that open them. The shared clock is paused anyway, so a
    // screen opened here changes nothing in the world. Toggled per-frame by CoopNetPump.
    private volatile boolean interactionBlocked;

    // While a vanilla blocking screen (interaction dialog / in-game menu / core tab) owns the
    // keyboard, the guest blocker must NOT consume input: spacebar advances a station dialog to its
    // options and ESC dismisses it, so consuming GENERAL_PAUSE/keys here traps the guest in its own
    // dialog (observed: "You decide to..." with no options, ESC dead). Those screens already stop
    // both clocks via the shared screen-pause, and the guest re-applies the host TIME_SNAPSHOT every
    // frame, so suspending consumption here cannot let the guest independently pause/fast-forward.
    private volatile boolean suspended;

    public void setInteractionBlocked(boolean blocked) {
        this.interactionBlocked = blocked;
    }

    public void setSuspended(boolean suspended) {
        this.suspended = suspended;
    }

    public boolean isSuspended() {
        return suspended;
    }

    public boolean isInteractionBlocked() {
        return interactionBlocked;
    }

    @Override
    public int getListenerInputPriority() {
        return INPUT_PRIORITY;
    }

    @Override
    public void processCampaignInputPreCore(List<InputEventAPI> events) {
        if (suspended) {
            // A blocking screen owns the keyboard; leave every event for the dialog/menu so the guest
            // can navigate and dismiss it (otherwise spacebar/ESC/number keys are eaten).
            return;
        }
        if (events == null) {
            return;
        }
        for (InputEventAPI event : events) {
            CoopGuard.run(CoopCampaignInputBlocker.class, "guest pause/fast-forward key capture",
                    () -> handlePreCore(event));
        }
    }

    /**
     * Issue #110: one event, behind {@link CoopGuard} in the caller.
     *
     * <p><b>On a failure the key is still swallowed.</b> A locked control is consumed in a
     * {@code finally}, so a coordinator or fast-forward record that throws costs the guest that one
     * press (it never reaches the host) but never lets vanilla pause or speed up the guest's own
     * clock, which would put it out of step with the host's. The guest presses again.
     */
    private void handlePreCore(InputEventAPI event) {
        if (event == null || event.isConsumed() || !shouldConsume(event)) {
            return;
        }
        try {
            // On the press edge of GENERAL_PAUSE, record a guest pause-key press; the pump forwards it
            // to the host next frame (resolved against the observed pause state). Consume on all edges
            // so vanilla never pauses the guest's clock locally.
            if (pauseCoordinator != null && matchesControlDown(event, GENERAL_PAUSE)) {
                pauseCoordinator.recordGuestPauseKeyPress();
            } else if (fastForwardKeys != null && matchesControlDown(event, FAST_FORWARD)) {
                fastForwardKeys.recordPress(event.getEventValue());
            }
        } finally {
            event.consume();
        }
    }

    private boolean shouldConsume(InputEventAPI event) {
        return isLockedControl(event);
    }

    /**
     * Mouse clicks that reach fleet control. By this point the core UI (tab buttons, ability bar,
     * hotkeys) has already taken what it handles, so what is left is a map order: a move or a click on
     * an entity. Camera movement stays free: edge-scroll panning (mouse move), zoom (scroll wheel) and
     * the keyboard camera keys are never taken.
     */
    private static boolean isMapClick(InputEventAPI event) {
        if (event.isMouseMoveEvent() || event.isMouseScrollEvent()) {
            return false;
        }
        return event.isMouseEvent();
    }

    @Override
    public void processCampaignInputPreFleetControl(List<InputEventAPI> events) {
        if (suspended || !interactionBlocked || events == null) {
            return;
        }
        for (InputEventAPI event : events) {
            // Issue #110: per event behind CoopGuard. An event that cannot be read is left alone, not
            // swallowed: with no telling what it is, it may not be a map click at all, and this gate
            // only ever takes map clicks. The worst case is one map order the gate did not hold back
            // while the partner holds an interaction; the clock is paused then anyway.
            CoopGuard.run(CoopCampaignInputBlocker.class, "interaction map-click gate", () -> {
                if (event != null && !event.isConsumed() && isMapClick(event)) {
                    event.consume();
                }
            });
        }
    }

    @Override
    public void processCampaignInputPostCore(List<InputEventAPI> events) {
    }

    private boolean isLockedControl(InputEventAPI event) {
        for (String control : LOCKED_CONTROLS) {
            if (matchesControl(event, control)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesControl(InputEventAPI event, String control) {
        try {
            return event.isControlActivated(control)
                    || event.isControlDownEvent(control)
                    || event.isControlUpEvent(control);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private boolean matchesControlDown(InputEventAPI event, String control) {
        try {
            return event.isControlDownEvent(control);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
