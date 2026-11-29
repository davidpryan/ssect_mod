package coop.time;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * What a player's fast-forward key asks for: a tap flips what the game shows, a hold asks for on at
 * the press and off at the release, and the release is read by polling the key.
 */
class CoopFastForwardKeysTest {

    private static final int SHIFT = 42;

    @Test
    void nothingPressedAsksForNothing() {
        CoopFastForwardKeys keys = new CoopFastForwardKeys();

        assertNull(keys.tick(CoopFastForwardKeys.Mode.TAP, false, false));
        assertNull(keys.tick(CoopFastForwardKeys.Mode.HOLD, true, false));
        assertEquals(-1, keys.heldKeyCode());
    }

    @Test
    void aTapAsksForTheOppositeOfWhatThisGameShows() {
        CoopFastForwardKeys keys = new CoopFastForwardKeys();

        keys.recordPress(SHIFT);
        assertEquals(Boolean.TRUE, keys.tick(CoopFastForwardKeys.Mode.TAP, false, true));

        keys.recordPress(SHIFT);
        assertEquals(Boolean.FALSE, keys.tick(CoopFastForwardKeys.Mode.TAP, true, true));
    }

    @Test
    void aTapAsksNothingWhenTheKeyIsLetGo() {
        CoopFastForwardKeys keys = new CoopFastForwardKeys();
        keys.recordPress(SHIFT);
        keys.tick(CoopFastForwardKeys.Mode.TAP, false, true);

        assertEquals(-1, keys.heldKeyCode(), "a tap is not held");
        assertNull(keys.tick(CoopFastForwardKeys.Mode.TAP, true, false));
    }

    @Test
    void aHoldAsksForOnAtThePressAndOffAtTheRelease() {
        CoopFastForwardKeys keys = new CoopFastForwardKeys();

        keys.recordPress(SHIFT);
        assertEquals(SHIFT, keys.heldKeyCode(), "the key the press came from is polled");
        assertEquals(Boolean.TRUE, keys.tick(CoopFastForwardKeys.Mode.HOLD, false, true));

        assertNull(keys.tick(CoopFastForwardKeys.Mode.HOLD, true, true), "still held");
        assertNull(keys.tick(CoopFastForwardKeys.Mode.HOLD, true, true), "still held");

        assertEquals(Boolean.FALSE, keys.tick(CoopFastForwardKeys.Mode.HOLD, true, false));
        assertEquals(-1, keys.heldKeyCode());
        assertNull(keys.tick(CoopFastForwardKeys.Mode.HOLD, false, false), "the release asks once");
    }

    @Test
    void aHoldAsksForOnEvenWhenItIsAlreadyOn() {
        CoopFastForwardKeys keys = new CoopFastForwardKeys();

        keys.recordPress(SHIFT);

        assertEquals(Boolean.TRUE, keys.tick(CoopFastForwardKeys.Mode.HOLD, true, true),
                "hold is on while held, whatever the partner did before");
    }

    @Test
    void aQuickTapInHoldModeTurnsItOffTheNextFrame() {
        CoopFastForwardKeys keys = new CoopFastForwardKeys();

        // Down and up between two frames: the press still asks for on, the poll then sees it up.
        keys.recordPress(SHIFT);
        assertEquals(Boolean.TRUE, keys.tick(CoopFastForwardKeys.Mode.HOLD, false, false));
        assertEquals(Boolean.FALSE, keys.tick(CoopFastForwardKeys.Mode.HOLD, true, false));
    }

    @Test
    void resetForgetsAPressAndAHold() {
        CoopFastForwardKeys keys = new CoopFastForwardKeys();
        keys.recordPress(SHIFT);

        keys.reset();

        assertEquals(-1, keys.heldKeyCode());
        assertNull(keys.tick(CoopFastForwardKeys.Mode.HOLD, false, true));
        assertNull(keys.tick(CoopFastForwardKeys.Mode.HOLD, false, false));
    }
}
