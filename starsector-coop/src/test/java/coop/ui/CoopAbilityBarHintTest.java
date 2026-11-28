package coop.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CoopAbilityBarHintTest {

    @Test
    void messageNamesTheAbilityAndTheBar() {
        assertEquals("Partner Exchange is on ability bar 2. Switch bars with the buttons at the left end"
                + " of the ability bar.", CoopAbilityBarHint.message("Partner Exchange", 2));
    }

    @Test
    void firstBarAndNullSectorInstallNothing() {
        // No sector: returns quietly rather than throwing, whatever the bar.
        CoopAbilityBarHint.install(null, "Partner Exchange", 2);
        CoopAbilityBarHint.install(null, "Partner Exchange", 1);
    }
}
