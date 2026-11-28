package coop.joint;

/** Why the fighting machine refused a joint order. Wire text is the constant name. */
public enum JointRejectReason {
    NONE("ok"),
    DISABLED("joint command is off"),
    MALFORMED("the order could not be read"),
    DUPLICATE("already applied"),
    RATE_LIMITED("too many orders, wait a moment"),
    NO_SUBJECTS("no ships selected"),
    UNKNOWN_SHIP("that ship is not in this battle"),
    SHIP_LOST("that ship is no longer fighting"),
    STATION("stations cannot take orders"),
    NOT_YOURS("you cannot command that ship"),
    PILOTED_ONLY("those ships are flown by a player"),
    BAD_TARGET("that target does not fit this order"),
    OUT_OF_BOUNDS("that point is off the map"),
    NO_COMMAND_POINTS("not enough command points"),
    ENGINE_REFUSED("the battle did not take the order"),
    BATTLE_OVER("the battle is over");

    private final String text;

    JointRejectReason(String text) {
        this.text = text;
    }

    /** Short player-facing wording. */
    public String text() {
        return text;
    }

    public static JointRejectReason parse(String name) {
        if (name == null) {
            return MALFORMED;
        }
        try {
            return valueOf(name.trim());
        } catch (IllegalArgumentException ex) {
            return MALFORMED;
        }
    }
}
