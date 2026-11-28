package data.scripts.coopcombat.util;

import java.util.ArrayList;
import java.util.List;

/**
 * Pairing with the starsector-coop mod (https://github.com/AyoKeito/starsector-coop).
 *
 * <p>In a two-machine co-op campaign, starsector-coop runs each battle on the fighting player's PC
 * and brings the partner's fleet in as AI allies. It writes {@link #PARTNER_SHIP_KEY} into the custom
 * data of every partner ship, and {@link #PARTNER_FLAGSHIP_KEY} on the partner's flagship. A player
 * watching that PC over a stream (Parsec, Steam Remote Play) can then fly their own ships with a
 * Cooperative Combat player slot.
 *
 * <p>Both behaviours are off by default per player, and each falls back to the normal behaviour
 * when no ship carries the keys, so a battle without starsector-coop is unchanged.
 */
public final class PartnerShips {

    private PartnerShips() {
    }

    /** Written by starsector-coop's CoopPartnerPilot; keep the literals in step. */
    public static final String PARTNER_SHIP_KEY = "coop.partnerShip";
    public static final String PARTNER_FLAGSHIP_KEY = "coop.partnerFlagship";

    /** Combat seconds during which a player with no ship is handed the partner's flagship. */
    public static final float AUTO_PILOT_FROM_SECONDS = 1f;
    public static final float AUTO_PILOT_UNTIL_SECONDS = 20f;

    /** Answers "is this ship tagged as the partner's?" without the game API, for tests. */
    public interface Tagged<T> {
        boolean isPartner(T ship);
    }

    /**
     * The ships a player may cycle through. With {@code partnerOnly} on, only tagged ships; when
     * nothing is tagged (not a starsector-coop battle) the full list, so the option never strands a
     * player with nothing to fly.
     */
    public static <T> List<T> selectable(List<T> ships, Tagged<T> tagged, boolean partnerOnly) {
        if (!partnerOnly) {
            return ships;
        }
        List<T> partner = new ArrayList<>(ships.size());
        for (T ship : ships) {
            if (tagged.isPartner(ship)) {
                partner.add(ship);
            }
        }
        return partner.isEmpty() ? ships : partner;
    }

    /** Whether this frame may hand a ship-less player the partner's flagship. */
    public static boolean inAutoPilotWindow(float elapsedSeconds, boolean enabled, boolean alreadyTried,
                                            boolean hasShip) {
        return enabled && !alreadyTried && !hasShip
                && elapsedSeconds >= AUTO_PILOT_FROM_SECONDS && elapsedSeconds <= AUTO_PILOT_UNTIL_SECONDS;
    }
}
