package data.scripts.coopcombat.util;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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

    /**
     * Engine custom data written by starsector-coop while its partner order keys are live: the LWJGL
     * key code of the order modifier (an {@code Integer}). While that key is held, every player's
     * Cooperative Combat keys are ignored, because the same keys then give fleet orders. Absent in
     * any battle without starsector-coop, so nothing changes there.
     */
    public static final String ORDER_MODIFIER_KEY = "coop.orderModifierKey";

    /**
     * Engine custom data written by starsector-coop beside {@link #ORDER_MODIFIER_KEY}: every key that
     * counts as the order modifier (a {@code List<Integer>}, Right Ctrl and Right Option by default,
     * because a Mac keyboard has no Right Ctrl). While any of them is held this mod's keys pause.
     */
    public static final String ORDER_MODIFIER_KEYS = "coop.orderModifierKeys";

    /**
     * Engine custom data this mod writes at combat start, one per configured player:
     * {@code "coop.ccKeys.p2"} is a {@code Map<String, Integer>} of action name to key code. Lets
     * starsector-coop put its order keys on whatever keys the player chose here.
     */
    public static final String KEYS_PREFIX = "coop.ccKeys.p";

    /**
     * Whether the order modifier is held this frame. {@code published} is the engine custom data
     * value under {@link #ORDER_MODIFIER_KEY}; anything that is not a positive key code means no.
     */
    public static boolean orderModifierHeld(Object published, KeyState keys) {
        if (!(published instanceof Integer) || keys == null) {
            return false;
        }
        int code = (Integer) published;
        return code > 0 && keys.isDown(code);
    }

    /**
     * Whether any order modifier is held this frame: one of {@code publishedList} (the value under
     * {@link #ORDER_MODIFIER_KEYS}), or {@code publishedSingle} (under {@link #ORDER_MODIFIER_KEY},
     * which an older starsector-coop writes alone).
     */
    public static boolean orderModifierHeld(Object publishedList, Object publishedSingle, KeyState keys) {
        if (keys == null) {
            return false;
        }
        if (publishedList instanceof Collection) {
            for (Object code : (Collection<?>) publishedList) {
                if (orderModifierHeld(code, keys)) {
                    return true;
                }
            }
        }
        return orderModifierHeld(publishedSingle, keys);
    }

    /** Key state without LWJGL, for tests. */
    public interface KeyState {
        boolean isDown(int keyCode);
    }

    /** A copy of one player's bindings in the shape {@link #KEYS_PREFIX} publishes. */
    public static Map<String, Integer> publishedKeys(Map<String, Integer> actionToKey) {
        Map<String, Integer> out = new HashMap<>();
        if (actionToKey != null) {
            for (Map.Entry<String, Integer> e : actionToKey.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && e.getValue() > 0) {
                    out.put(e.getKey(), e.getValue());
                }
            }
        }
        return out;
    }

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

    /**
     * Whether the shipped "give them back the ship they flew last battle" restore (1 to 2 s in) may
     * run. Not while the flagship hand-off is still to come in a starsector-coop battle: starsector-coop
     * deploys a held-back flagship only 4 to 15 s in, and the restore would get there first and keep
     * the player on whatever ship had their last ship's name. Battles without partner ships restore
     * as shipped.
     */
    public static boolean mayRestoreLastShip(boolean autoPilotOn, boolean autoPilotDone, boolean partnerShipsPresent) {
        return !(autoPilotOn && !autoPilotDone && partnerShipsPresent);
    }

    /** Whether this frame may hand a ship-less player the partner's flagship. */
    public static boolean inAutoPilotWindow(float elapsedSeconds, boolean enabled, boolean alreadyTried,
                                            boolean hasShip) {
        return enabled && !alreadyTried && !hasShip
                && elapsedSeconds >= AUTO_PILOT_FROM_SECONDS && elapsedSeconds <= AUTO_PILOT_UNTIL_SECONDS;
    }
}
