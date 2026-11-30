package coop.joint;

/**
 * When the joining player's machine should put the "join this battle" prompt up, and when it should
 * take it down. Pure, so the whole lifecycle is unit-tested without the game;
 * {@link JoinBattleController} drives it from the campaign pump.
 *
 * <p>The rules:
 * <ul>
 *   <li>Offered once for every battle the other player fights, whether or not this player's fleet
 *       is in it, while the option {@link #KEY_ENABLED} is on (it is by default).</li>
 *   <li>Waits for the first status that says whether the fighting machine can hand a ship over.
 *       When it cannot (no Cooperative Combat, an old one, no player 2 keys) there is no prompt;
 *       the controller says why once. A battle whose join line is later than
 *       {@link #WAIT_FOR_INFO_MILLIS} is offered as soon as the line arrives (issue #47).</li>
 *   <li>Yields to every other coop dialog except the tactical map, which waits for it, and comes
 *       back when they are gone.</li>
 *   <li>"Not this battle" or Close puts it away until the next battle, unless the ship this player
 *       flies is lost: then it comes back so they can pick another.</li>
 *   <li>Comes down by itself when the battle ends.</li>
 * </ul>
 */
public final class JoinBattleOffer {

    /** Client option: {@code -Dcoop.joint.joinBattles=false} turns the prompt off. */
    public static final String KEY_ENABLED = "coop.joint.joinBattles";
    /** How long a new battle waits for its first status with the join line. */
    public static final long WAIT_FOR_INFO_MILLIS = 10_000L;

    public enum Action { NONE, REQUEST, CLOSE }

    enum State { IDLE, WAITING, TIMED_OUT, WANTED, DECLINED, UNAVAILABLE }

    private State state = State.IDLE;
    private String battleId = "";
    private long seenAtMillis;
    private int battles;

    /**
     * One campaign frame.
     *
     * @param battleId          the other player's running battle, "" when none
     * @param info              the join line of its newest status, null until one arrives
     * @param enabled           the option is on
     * @param otherDialogWanted a higher coop dialog wants the slot
     * @param showing           this dialog is requested or on screen
     * @param shipLost          the ship this player flew in this battle is gone and they fly nothing
     */
    public Action tick(String battleId, JoinBattleWire.Info info, boolean enabled, boolean otherDialogWanted,
                       boolean showing, boolean shipLost, long nowMillis) {
        String id = battleId == null ? "" : battleId;
        if (id.isEmpty()) {
            state = State.IDLE;
            this.battleId = "";
            return showing ? Action.CLOSE : Action.NONE;
        }
        if (!id.equals(this.battleId)) {
            this.battleId = id;
            state = enabled ? State.WAITING : State.UNAVAILABLE;
            seenAtMillis = nowMillis;
            if (enabled) {
                battles++;
            }
        }
        switch (state) {
            case WAITING -> {
                if (info != null) {
                    state = info.state() == JoinBattleWire.CcState.READY ? State.WANTED : State.UNAVAILABLE;
                } else if (nowMillis - seenAtMillis >= WAIT_FOR_INFO_MILLIS || nowMillis < seenAtMillis) {
                    state = State.TIMED_OUT;
                }
            }
            case TIMED_OUT -> {
                // Issue #47: a slow link or a spread-out inbound burst can bring the first join line
                // late; it still decides the battle.
                if (info != null) {
                    state = info.state() == JoinBattleWire.CcState.READY ? State.WANTED : State.UNAVAILABLE;
                }
            }
            case DECLINED -> {
                if (shipLost) {
                    state = State.WANTED;
                }
            }
            default -> {
                // IDLE, WANTED and UNAVAILABLE carry on below
            }
        }
        if (state != State.WANTED || !enabled) {
            return showing ? Action.CLOSE : Action.NONE;
        }
        if (otherDialogWanted) {
            return showing ? Action.CLOSE : Action.NONE;
        }
        return showing ? Action.NONE : Action.REQUEST;
    }

    /** The player put the prompt away for this battle. */
    public void onClosedByPlayer() {
        if (state == State.WANTED) {
            state = State.DECLINED;
        }
    }

    /** True while the prompt is wanted for the current battle. */
    public boolean wanted() {
        return state == State.WANTED;
    }

    /** True when the fighting machine cannot hand a ship over in this battle. */
    public boolean unavailable() {
        return state == State.UNAVAILABLE || state == State.TIMED_OUT;
    }

    /** Battles offered since start, for the log. */
    public int battles() {
        return battles;
    }

    State state() {
        return state;
    }
}
