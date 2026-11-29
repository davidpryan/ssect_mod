package coop.compat.nex;

import coop.config.CoopOptionsPolicy;
import coop.config.CoopOptionsRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopNexCompatPolicyTest {

    @AfterEach
    void uninstall() {
        CoopOptionsPolicy.uninstall();
    }

    /** Pinned: the key players type, the default, and the mod id the bridge asks about. */
    @Test
    void theLiteralsArePinned() {
        assertEquals("coop.nexerelinCompat", CoopNexCompat.KEY);
        assertEquals("coop.nexerelinCompat", CoopOptionsRegistry.NEXERELIN_COMPAT);
        assertEquals("nexerelin", CoopNexBridge.MOD_ID);
        assertEquals("exerelin.campaign.SectorManager", CoopNexBridge.SECTOR_MANAGER);
    }

    @Test
    void offWithNoPolicy() {
        CoopOptionsPolicy.uninstall();
        assertFalse(CoopNexCompat.enabled());
    }

    @Test
    void onByDefaultThroughArchonMode() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        CoopOptionsPolicy.install(policy);
        assertTrue(CoopNexCompat.enabled(), "Archon mode is on by default and covers it");
    }

    @Test
    void offWhenArchonModeIsOffEvenWithItsOwnSwitchOn() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "false");
        policy.set(CoopNexCompat.KEY, "true");
        CoopOptionsPolicy.install(policy);
        assertFalse(CoopNexCompat.enabled());
    }

    @Test
    void offWhenTheHostTurnsJustThisRuleOff() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(CoopNexCompat.KEY, "false");
        CoopOptionsPolicy.install(policy);
        assertFalse(CoopNexCompat.enabled());
    }

    /** Archon mode covers it: without Nexerelin the market sync is harmless and the removal finds nothing. */
    @Test
    void archonModeCoversIt() {
        assertTrue(coop.config.CoopArchonMode.COVERED.contains(CoopNexCompat.KEY));
    }
}
