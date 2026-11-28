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
    void offByDefault() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        CoopOptionsPolicy.install(policy);
        assertFalse(CoopNexCompat.enabled());
    }

    @Test
    void onWhenTheHostTurnsItOn() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(CoopNexCompat.KEY, "true");
        CoopOptionsPolicy.install(policy);
        assertTrue(CoopNexCompat.enabled());
    }

    /** Archon mode turns on shared-faction rules; this is a mod-support switch and stays separate. */
    @Test
    void archonModeDoesNotCoverIt() {
        assertFalse(coop.config.CoopArchonMode.COVERED.contains(CoopNexCompat.KEY));
    }
}
