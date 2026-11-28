package coop.fleet;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The Archon-track ancestry rule in {@link CoopNpcFleetSuppressor#suppressionName(Object, boolean)}. */
class CoopNpcFleetSuppressorNexTest {

    /** Same simple names as the real classes, which is all the rule reads. */
    static class PirateBaseManager {
    }

    static class Nex_PirateBaseManager extends PirateBaseManager {
    }

    static class InvasionFleetManager {
    }

    static class StatsTracker {
    }

    @Test
    void policyOffKeepsTheOldRuleExactly() {
        assertNull(CoopNpcFleetSuppressor.suppressionName(new Nex_PirateBaseManager(), false));
        assertEquals("PirateBaseManager",
                CoopNpcFleetSuppressor.suppressionName(new PirateBaseManager(), false));
        assertEquals("InvasionFleetManager",
                CoopNpcFleetSuppressor.suppressionName(new InvasionFleetManager(), false));
    }

    @Test
    void policyOnCatchesTheRenamedSubclassUnderTheVanillaName() {
        // The vanilla name is what the memory-handle policy is keyed on ($core_pirateBaseManager).
        assertEquals("PirateBaseManager",
                CoopNpcFleetSuppressor.suppressionName(new Nex_PirateBaseManager(), true));
        assertNotNull(CoopNpcFleetSuppressor.managerHandle("PirateBaseManager"));
    }

    @Test
    void policyOnStillKeepsUnrelatedScripts() {
        assertNull(CoopNpcFleetSuppressor.suppressionName(new StatsTracker(), true));
    }
}
