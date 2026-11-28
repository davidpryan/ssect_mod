package data.scripts.coopcombat;

import data.scripts.coopcombat.util.KeyGuard;
import data.scripts.coopcombat.util.MacKeys;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Which presses Cooperative Combat hides from the game, without the game. */
public class KeyGuardTest {

    private static final int ENTER = 28;
    private static final int RIGHT_CTRL = 157;
    private static final int RIGHT_OPTION = 184;

    @Test
    public void aFlyingPlayersKeysAreHiddenIncludingEnter() {
        Set<Integer> hidden = KeyGuard.keysToHide(
                Collections.singletonList(new ArrayList<>(MacKeys.P2_PC_DEFAULTS.values())), null);
        assertEquals(MacKeys.P2_PC_DEFAULTS.size(), hidden.size());
        assertTrue("Enter is player 1's retreat key", KeyGuard.hide(ENTER, hidden, false));
    }

    @Test
    public void theMacLettersThatAreMapShortcutsAreHidden() {
        Set<Integer> hidden = KeyGuard.keysToHide(
                Collections.singletonList(new ArrayList<>(MacKeys.P2_MAC_KEYS.values())), null);
        for (int letter : new int[] {49, 23, 50, 35, 38}) { // N I M H L
            assertTrue("key " + letter, KeyGuard.hide(letter, hidden, false));
        }
    }

    @Test
    public void nobodyFlyingHidesNothing() {
        Set<Integer> hidden = KeyGuard.keysToHide(Collections.<Collection<Integer>>emptyList(), null);
        assertTrue(hidden.isEmpty());
        assertFalse(KeyGuard.hide(ENTER, hidden, false));
        assertTrue(KeyGuard.keysToHide(null, null).isEmpty());
    }

    @Test
    public void unboundKeysAndEscapeAreNeverHidden() {
        Set<Integer> hidden = KeyGuard.keysToHide(
                Collections.singletonList(Arrays.asList(0, -1, null, KeyGuard.ESCAPE, ENTER)), null);
        assertEquals(Collections.singleton(ENTER), hidden);
    }

    @Test
    public void anOrderChordIsLeftForStarsectorCoop() {
        Set<Integer> hidden = KeyGuard.keysToHide(Collections.singletonList(Arrays.asList(ENTER, 82)), null);
        assertFalse("starsector-coop reads and hides modifier chords itself", KeyGuard.hide(ENTER, hidden, true));
        assertTrue(KeyGuard.hide(82, hidden, false));
    }

    @Test
    public void theModifiersThemselvesAreNeverHidden() {
        List<Integer> keys = Arrays.asList(ENTER, RIGHT_CTRL, RIGHT_OPTION);
        Set<Integer> hidden = KeyGuard.keysToHide(Collections.singletonList(keys), Arrays.asList(RIGHT_CTRL, RIGHT_OPTION));
        assertEquals(Collections.singleton(ENTER), hidden);
    }

    @Test
    public void twoFlyingPlayersHideBothSets() {
        Set<Integer> hidden = KeyGuard.keysToHide(Arrays.asList(Arrays.asList(ENTER), Arrays.asList(16, 17)), null);
        assertEquals(3, hidden.size());
    }
}
