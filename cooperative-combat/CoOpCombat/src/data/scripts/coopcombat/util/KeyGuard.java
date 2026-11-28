package data.scripts.coopcombat.util;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Which key presses Cooperative Combat hides from the game (starsector-coop pairing, but it helps any
 * shared keyboard).
 *
 * <p>Players 2 and 3 are read with {@code Keyboard.isKeyDown}, so the game still receives their
 * presses as player 1's. In 0.98.5a-RC9 Enter is player 1's retreat key when their flagship is in
 * its retreat zone, and on the Mac layout N, I, M, H and L are tactical map shortcuts. The combat
 * plugin therefore consumes the key events of every key bound by a player who is flying a ship, in
 * {@code processInputPreCoreControls}, which runs before the game's own controls and the tactical
 * map. Polling is unaffected, so the ship still flies.
 *
 * <p>Never hidden: Escape (the game menu must always open), the order modifiers themselves, and any
 * press while an order modifier is held, because starsector-coop reads those chords as fleet orders
 * and hides them itself.
 *
 * <p>Held-key controls the game polls directly (the tactical map's panning) cannot be hidden this way.
 */
public final class KeyGuard {

    private KeyGuard() {
    }

    /** LWJGL {@code KEY_ESCAPE}. */
    public static final int ESCAPE = 1;

    /**
     * The keys to hide this frame.
     *
     * @param flyingPlayersKeys the bound key codes of each player who is flying a ship now
     * @param modifiers         the order modifier keys starsector-coop published, or null
     */
    public static Set<Integer> keysToHide(Collection<? extends Collection<Integer>> flyingPlayersKeys,
                                          Collection<?> modifiers) {
        Set<Integer> out = new HashSet<>();
        if (flyingPlayersKeys == null) {
            return out;
        }
        for (Collection<Integer> keys : flyingPlayersKeys) {
            if (keys == null) {
                continue;
            }
            for (Integer code : keys) {
                if (code != null && code > 0 && code != ESCAPE) {
                    out.add(code);
                }
            }
        }
        if (modifiers != null) {
            for (Object code : modifiers) {
                out.remove(code);
            }
        }
        return out;
    }

    /** Whether one keyboard event is hidden from the game. */
    public static boolean hide(int keyCode, Set<Integer> hidden, boolean orderModifierHeld) {
        return !orderModifierHeld && hidden != null && hidden.contains(keyCode);
    }
}
