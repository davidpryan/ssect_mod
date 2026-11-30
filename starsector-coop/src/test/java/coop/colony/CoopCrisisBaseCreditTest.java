package coop.colony;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopCrisisBaseCreditTest {

    private static final int[] TABLE = {50, 75, 100, 150, 200};

    @Test
    void eachPirateTierTakesItsOwnPoints() {
        for (int tier = 0; tier < TABLE.length; tier++) {
            assertEquals(-TABLE[tier], CoopCrisisBaseCredit.pirateBasePoints(tier, true, TABLE));
        }
    }

    @Test
    void pirateTiersOutsideTheTableAreClampedAsVanillaDoes() {
        assertEquals(-50, CoopCrisisBaseCredit.pirateBasePoints(-1, true, TABLE));
        assertEquals(-200, CoopCrisisBaseCredit.pirateBasePoints(9, true, TABLE));
    }

    @Test
    void aPirateBaseNotBehindTheCrisisIsWorthNothing() {
        assertEquals(0, CoopCrisisBaseCredit.pirateBasePoints(3, false, TABLE));
        assertFalse(new CoopCrisisBaseCredit.Credit(0, false).any());
    }

    @Test
    void thePatherFormulaIsFlatPlusPerCellCapped() {
        assertEquals(-(100 + 25 * 2), CoopCrisisBaseCredit.patherBasePoints(3f, 2.2f, 100, 25, 300));
        assertEquals(-300, CoopCrisisBaseCredit.patherBasePoints(3f, 40f, 100, 25, 300));
        assertEquals(-100, CoopCrisisBaseCredit.patherBasePoints(0.5f, 0f, 100, 25, 300));
        assertTrue(new CoopCrisisBaseCredit.Credit(-100, true).any());
    }

    @Test
    void noPatherInterestNoPoints() {
        assertEquals(0, CoopCrisisBaseCredit.patherBasePoints(0f, 5f, 100, 25, 300));
    }

    @Test
    void applyingNothingAddsNothing() {
        assertFalse(CoopCrisisBaseCredit.apply(CoopCrisisBaseCredit.Credit.NONE, "base"));
        assertFalse(CoopCrisisBaseCredit.apply(null, "base"));
    }
}
