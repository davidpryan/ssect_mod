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

    /** Nexerelin's mining fleets: the own name ends in V2, the vanilla parent in FleetManager. */
    static class DisposableFleetManager {
    }

    static class MiningFleetManagerV2 extends DisposableFleetManager {
    }

    /** Nexerelin's mission offers extend a base that is not a spawner, and stay on the guest. */
    static class BaseEventManager {
    }

    static class ConquestMissionManager extends BaseEventManager {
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
    void policyOnCatchesASpawnerSubclassWhoseOwnNameMissesTheSuffix() {
        assertNull(CoopNpcFleetSuppressor.suppressionName(new MiningFleetManagerV2(), false));
        assertEquals("DisposableFleetManager",
                CoopNpcFleetSuppressor.suppressionName(new MiningFleetManagerV2(), true));
    }

    @Test
    void policyOnStillKeepsUnrelatedScripts() {
        assertNull(CoopNpcFleetSuppressor.suppressionName(new StatsTracker(), true));
        assertNull(CoopNpcFleetSuppressor.suppressionName(new ConquestMissionManager(), true));
    }
}
