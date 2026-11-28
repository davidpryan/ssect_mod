package coop.combat;

/**
 * Keeps a combat plugin's network work going if the engine stops calling {@code advance} while
 * combat is paused.
 *
 * <p>Vanilla's own combat plugins return early on {@code engine.isPaused()} inside {@code advance}
 * ({@code CommRelayScript}, {@code NeuralLinkScript}), which says the engine does call it while
 * paused. Nobody has seen that live, though, and if it is wrong the partner's side declares a
 * paused battle over after 30 s of silence ({@code CoopBattleBridge.maybeExpireRemoteBattle}) and
 * the partner's tactical map freezes. {@code renderInUICoords} runs on every drawn frame, paused or
 * not, so a plugin records each {@code advance} here and lets its render pass stand in once
 * {@code advance} has gone quiet for {@link #STALL_MILLIS}.
 *
 * <p>Pure and wall-clock driven, so it is unit-tested without the game.
 */
public final class CoopStalledAdvance {

    /** Gap after the last {@code advance} before the render pass stands in. */
    public static final long STALL_MILLIS = 250L;

    private long lastAdvanceMillis = Long.MIN_VALUE;
    private boolean reported;

    /** Call at the top of every {@code advance}. */
    public void onAdvance(long nowMillis) {
        lastAdvanceMillis = nowMillis;
    }

    /**
     * Whether the render pass should do {@code advance}'s network work this frame: {@code advance}
     * has run at least once (so the battle has started) and not for {@link #STALL_MILLIS}.
     */
    public boolean renderShouldStandIn(long nowMillis) {
        return lastAdvanceMillis != Long.MIN_VALUE && nowMillis - lastAdvanceMillis >= STALL_MILLIS;
    }

    /** Wall-clock millis since the last {@code advance}; 0 before the first. */
    public long sinceAdvanceMillis(long nowMillis) {
        return lastAdvanceMillis == Long.MIN_VALUE ? 0L : Math.max(0L, nowMillis - lastAdvanceMillis);
    }

    /** True the first time it is called after a stand-in, so the caller logs the finding once. */
    public boolean firstStandIn() {
        if (reported) {
            return false;
        }
        reported = true;
        return true;
    }
}
