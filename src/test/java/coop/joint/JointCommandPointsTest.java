package coop.joint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointCommandPointsTest {

    private static JointCommandPoints ledger(boolean shared) {
        JointCommandSettings d = JointCommandSettings.DEFAULTS;
        return new JointCommandPoints(new JointCommandSettings(JointCommandMode.OWN_SHIPS, JointCpMode.MOD_LEDGER,
                2, 10f, shared, 4, d.transferRule(), false, false, false));
    }

    @Test
    void unmeteredAlwaysPays() {
        JointCommandPoints free = new JointCommandPoints(JointTestShips.settings(JointCommandMode.OWN_SHIPS,
                JointCpMode.FREE));
        assertFalse(free.metered());
        for (int i = 0; i < 100; i++) {
            assertTrue(free.trySpend(JointSeat.PARTNER, 1));
        }
        assertEquals(-1, free.left(JointSeat.PARTNER));
    }

    @Test
    void sharedPoolIsOnePot() {
        JointCommandPoints p = ledger(true);
        assertTrue(p.trySpend(JointSeat.PARTNER, 1));
        assertTrue(p.trySpend(JointSeat.FIGHTER, 1));
        assertFalse(p.trySpend(JointSeat.PARTNER, 1));
        assertEquals(0, p.left(JointSeat.FIGHTER));
    }

    @Test
    void separatePoolsDoNotTouch() {
        JointCommandPoints p = ledger(false);
        assertTrue(p.trySpend(JointSeat.PARTNER, 2));
        assertFalse(p.trySpend(JointSeat.PARTNER, 1));
        assertEquals(2, p.left(JointSeat.FIGHTER));
    }

    @Test
    void regeneratesOnePointPerIntervalUpToMax() {
        JointCommandPoints p = ledger(true);
        p.trySpend(JointSeat.PARTNER, 2);
        p.advance(9f);
        assertEquals(0, p.left(JointSeat.PARTNER));
        assertEquals(1f, p.secondsToNext(JointSeat.PARTNER), 1e-4);
        p.advance(1f);
        assertEquals(1, p.left(JointSeat.PARTNER));
        p.advance(100f);
        assertEquals(2, p.left(JointSeat.PARTNER));
        assertEquals(0f, p.secondsToNext(JointSeat.PARTNER));
    }

    @Test
    void refundNeverExceedsMaxAndDoctrineIsFree() {
        JointCommandPoints p = ledger(true);
        p.refund(JointSeat.PARTNER, 5);
        assertEquals(2, p.left(JointSeat.PARTNER));
        assertTrue(p.trySpend(JointSeat.DOCTRINE, 50));
        assertEquals(2, p.left(JointSeat.PARTNER));
    }
}
