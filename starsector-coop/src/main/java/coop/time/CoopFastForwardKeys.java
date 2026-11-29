package coop.time;

/**
 * Archon track: what this player's fast-forward key asks for, in the way this player is used to.
 *
 * <p>A co-op session runs vanilla's toggle fast-forward mode on both games ({@link CoopFastForwardLock}
 * explains why: hold mode polls the key itself every frame and cannot be shared). Before this class
 * that meant two things for players. Shift became a tap for anyone who had it as a hold (the vanilla
 * default), and the guest's key did nothing at all: {@code CoopCampaignInputBlocker} swallowed it and
 * only the host could speed time up. Both go here.
 *
 * <ul>
 *   <li><b>Tap</b> (the player ticked vanilla's "speed up time is a toggle"): a press asks for the
 *       opposite of what this game shows.</li>
 *   <li><b>Hold</b> (vanilla's default): a press asks for fast-forward on, and letting go of the same
 *       key asks for it off. The release is read by polling the key the press came from, so a key-up
 *       event that never reached the campaign (a screen had the keyboard, the window lost focus) cannot
 *       leave time running fast.</li>
 * </ul>
 *
 * <p>The answer is a request on the shared speed: the host applies its own request to its game and the
 * guest's request when it arrives, and the host's {@code TIME_SNAPSHOT} carries the result to both. The
 * last request wins, so either player can start or stop fast-forward for both.
 *
 * <p>Pure state, no engine calls: the key polling and the engine writes are the pump's.
 */
public final class CoopFastForwardKeys {

    /** How this player works the fast-forward key. */
    public enum Mode {
        TAP,
        HOLD
    }

    private boolean pendingPress;
    private boolean held;
    private int heldKeyCode = -1;

    /**
     * The fast-forward key went down. Called from a campaign input listener on the press edge.
     *
     * @param keyCode the LWJGL key code the press came from, polled for the release in hold mode
     */
    public synchronized void recordPress(int keyCode) {
        pendingPress = true;
        held = true;
        heldKeyCode = keyCode;
    }

    /** The key code of the press being held, or -1 when nothing is held. */
    public synchronized int heldKeyCode() {
        return held ? heldKeyCode : -1;
    }

    /**
     * One frame. Returns the fast-forward state to ask for, or {@code null} when this frame asks for
     * nothing.
     *
     * @param mode                how this player works the key
     * @param observedFastForward whether this game is fast-forwarding now
     * @param keyStillDown        whether the held key is still down (and the window still has it)
     */
    public synchronized Boolean tick(Mode mode, boolean observedFastForward, boolean keyStillDown) {
        if (pendingPress) {
            pendingPress = false;
            if (mode == Mode.HOLD) {
                return Boolean.TRUE;
            }
            held = false;
            heldKeyCode = -1;
            return !observedFastForward;
        }
        if (held && !keyStillDown) {
            held = false;
            heldKeyCode = -1;
            return mode == Mode.HOLD ? Boolean.FALSE : null;
        }
        return null;
    }

    /** Session edges: a press from the last session asks for nothing in the next one. */
    public synchronized void reset() {
        pendingPress = false;
        held = false;
        heldKeyCode = -1;
    }
}
