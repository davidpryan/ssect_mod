package coop.joint;

/** Whose ship a combat ship is, as far as joint command is concerned. */
public enum JointShipOwner {
    /** The fighting player's own fleet: vanilla's player-side task manager governs it. */
    FIGHTER_FLEET('F'),
    /** The partner's fleet mirror, joined as an ally: the ally task manager governs it. */
    PARTNER_FLEET('P'),
    /** Any other allied fleet on side 0 (an NPC that joined). Never ordered by joint command. */
    NPC_ALLY('N'),
    /** Side 1. */
    ENEMY('E');

    private final char code;

    JointShipOwner(char code) {
        this.code = code;
    }

    /** One-letter wire code. */
    public char code() {
        return code;
    }

    public boolean isPlayerFleet() {
        return this == FIGHTER_FLEET || this == PARTNER_FLEET;
    }

    public boolean isFriendly() {
        return this != ENEMY;
    }

    public static JointShipOwner fromCode(char code) {
        for (JointShipOwner owner : values()) {
            if (owner.code == code) {
                return owner;
            }
        }
        return null;
    }
}
