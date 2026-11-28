package coop.joint;

/**
 * When the partner's machine should put the "Open tactical map" dialog up, and when it should take
 * it down. Pure, so the whole lifecycle is unit-tested without the game; {@link JointMapController}
 * drives it from the campaign pump.
 *
 * <p>The rules:
 * <ul>
 *   <li>Offered once per battle the partner's own fleet joins ({@code ALLY_BATTLE_JOIN}), and only
 *       while joint command is on.</li>
 *   <li>Waits for the battle to show as running ({@code BATTLE_BEGIN} may land after the join), for
 *       at most {@link #WAIT_FOR_BATTLE_MILLIS}.</li>
 *   <li>Yields to every other coop dialog (reconnect, desync, lobby, connecting, marker) and comes
 *       back when they are gone, unless the player already closed it for this battle.</li>
 *   <li>Comes down by itself when the battle ends.</li>
 * </ul>
 */
public final class JointMapOffer {

    /** How long a join waits for the battle itself to be reported before the offer is dropped. */
    public static final long WAIT_FOR_BATTLE_MILLIS = 15_000L;

    /** What the controller should do this frame. */
    public enum Action { NONE, REQUEST, CLOSE }

    private enum State { IDLE, WAITING, WANTED, DECLINED }

    private State state = State.IDLE;
    private long joinedAtMillis;
    private boolean sawBattle;
    private int battles;

    /** The partner's fleet joined the other player's battle. */
    public void onPartnerBattleJoined(boolean jointCommandOn, long nowMillis) {
        if (!jointCommandOn) {
            return;
        }
        state = State.WAITING;
        joinedAtMillis = nowMillis;
        sawBattle = false;
        battles++;
    }

    /** The player closed the dialog. No second offer until the next battle. */
    public void onClosedByPlayer() {
        if (state != State.IDLE) {
            state = State.DECLINED;
        }
    }

    /**
     * One campaign frame.
     *
     * @param battleRunning   the other player's battle is reported as running
     * @param otherDialogWanted another coop dialog wants the slot (it outranks this one)
     * @param showing          this dialog is currently requested or on screen
     */
    public Action tick(boolean battleRunning, boolean otherDialogWanted, boolean showing, long nowMillis) {
        if (battleRunning) {
            sawBattle = true;
        }
        switch (state) {
            case IDLE -> {
                return showing ? Action.CLOSE : Action.NONE;
            }
            case DECLINED -> {
                if (sawBattle && !battleRunning) {
                    state = State.IDLE;
                }
                return showing ? Action.CLOSE : Action.NONE;
            }
            case WAITING -> {
                if (battleRunning) {
                    state = State.WANTED;
                } else if (nowMillis - joinedAtMillis >= WAIT_FOR_BATTLE_MILLIS) {
                    state = State.IDLE;
                    return showing ? Action.CLOSE : Action.NONE;
                } else {
                    return Action.NONE;
                }
            }
            default -> {
                // WANTED, handled below
            }
        }
        if (!battleRunning) {
            state = State.IDLE;
            return showing ? Action.CLOSE : Action.NONE;
        }
        if (otherDialogWanted) {
            return showing ? Action.CLOSE : Action.NONE;
        }
        return showing ? Action.NONE : Action.REQUEST;
    }

    /** Battles offered since start, for the log. */
    public int battles() {
        return battles;
    }

    /** True while the dialog is wanted for the current battle. */
    public boolean wanted() {
        return state == State.WANTED;
    }
}
