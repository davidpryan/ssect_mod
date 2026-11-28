package coop.joint;

import java.util.Locale;

/**
 * Who may order which ships in a joint battle. Host policy {@code coop.joint.mode}.
 *
 * <p>NPC allies and enemies are never orderable. The fighting player's own ships also stay
 * orderable through vanilla's war room in every mode; this enum governs only orders issued through
 * joint command (partner hotkeys, the partner's remote tactical map, the doctrine).
 */
public enum JointCommandMode {
    /** No joint orders at all; the allied admiral runs the partner's ships, as shipped. */
    OFF,
    /** Each player orders only their own fleet. The default once joint command is on. */
    OWN_SHIPS,
    /** Both players may order every ship of both fleets. */
    CO_ADMIRALS,
    /** The fighting player commands both fleets; the partner only flies. */
    FIGHTER_ADMIRAL,
    /** The partner commands both fleets (the "captain and admiral" split); the fighter flies. */
    PARTNER_ADMIRAL;

    /** Whether {@code seat} may order a ship owned by {@code owner} under this mode. */
    public boolean canCommand(JointSeat seat, JointShipOwner owner) {
        if (seat == null || owner == null || !owner.isPlayerFleet() || this == OFF) {
            return false;
        }
        if (seat == JointSeat.DOCTRINE) {
            return true;
        }
        return switch (this) {
            case OFF -> false;
            case OWN_SHIPS -> owner == seat.ownFleet();
            case CO_ADMIRALS -> true;
            case FIGHTER_ADMIRAL -> seat == JointSeat.FIGHTER;
            case PARTNER_ADMIRAL -> seat == JointSeat.PARTNER || owner == JointShipOwner.FIGHTER_FLEET;
        };
    }

    /** Lenient parse; anything unrecognised is {@code fallback}. */
    public static JointCommandMode parse(String text, JointCommandMode fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        String normal = text.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (normal.equals("TRUE") || normal.equals("ON")) {
            return OWN_SHIPS;
        }
        if (normal.equals("FALSE")) {
            return OFF;
        }
        try {
            return valueOf(normal);
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }
}
