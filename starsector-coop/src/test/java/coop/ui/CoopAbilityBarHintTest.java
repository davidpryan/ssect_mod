package coop.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CoopAbilityBarHintTest {

    @Test
    void movedMessageNamesBothAbilitiesAndTheBar() {
        assertEquals("Partner Exchange is on ability bar 1. To make room, Scavenge moved to ability bar 2"
                + " (switch bars with the buttons at the left end of the ability bar).",
                CoopAbilityBarHint.movedMessage("Partner Exchange", "Scavenge", 2));
    }

    @Test
    void noSectorInstallsNothing() {
        CoopAbilityBarHint.installMoved(null, "Partner Exchange", "Scavenge", 2);
    }
}
