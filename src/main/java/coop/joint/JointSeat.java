package coop.joint;

/**
 * Who issued an order in a joint battle.
 *
 * <p>Seats are relative to the battle, not to the session: the {@link #FIGHTER} is whichever player's
 * machine runs this battle (host or guest), the {@link #PARTNER} is the other player, whose fleet
 * joined as the Phase 33 ally. {@link #DOCTRINE} is the shared doctrine acting on its own (for
 * example an automatic retreat), so it never pays command points and is never rate limited.
 */
public enum JointSeat {
    FIGHTER,
    PARTNER,
    DOCTRINE;

    /** The fleet a player seat owns; {@code null} for {@link #DOCTRINE}. */
    public JointShipOwner ownFleet() {
        return switch (this) {
            case FIGHTER -> JointShipOwner.FIGHTER_FLEET;
            case PARTNER -> JointShipOwner.PARTNER_FLEET;
            case DOCTRINE -> null;
        };
    }

    /** Lenient parse for wire text; unknown or blank text is {@code null}. */
    public static JointSeat parse(String text) {
        if (text == null) {
            return null;
        }
        try {
            return valueOf(text.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
