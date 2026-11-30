package coop.compat.nex;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopNexGuestScriptsTest {

    /** Stand-ins with the real shape: Nexerelin subclasses a vanilla manager under another name. */
    static class PirateBaseManager {
    }

    static class Nex_PirateBaseManager extends PirateBaseManager {
    }

    static class Unrelated {
    }

    private static final Set<String> KNOWN = Set.of("PirateBaseManager", "HostileActivityManager");

    @Test
    void aListedNexerelinScriptMatchesByFullName() {
        assertEquals("DiplomacyManager", CoopNexGuestScripts.matchedName(
                List.of("exerelin.campaign.DiplomacyManager",
                        "com.fs.starfarer.api.campaign.BaseCampaignEventListener"), KNOWN::contains));
    }

    @Test
    void aSubclassOfAKnownVanillaManagerMatchesUnderTheVanillaName() {
        assertEquals("HostileActivityManager", CoopNexGuestScripts.matchedName(
                List.of("exerelin.campaign.intel.hostileactivity.NexHostileActivityManager",
                        "com.fs.starfarer.api.impl.campaign.intel.events.HostileActivityManager"),
                KNOWN::contains));
    }

    @Test
    void theRealClassChainIsWalked() {
        assertEquals("PirateBaseManager",
                CoopNexCompat.suppressionName(new Nex_PirateBaseManager(), KNOWN::contains));
        assertNull(CoopNexCompat.suppressionName(new Unrelated(), KNOWN::contains));
    }

    @Test
    void aListenerOnlyEntryDoesNotRemoveAFrameScriptOfThatName() {
        // RevengeanceManager has no frame script; if one ever appears it is kept unless the vanilla
        // rule says otherwise.
        assertNull(CoopNexGuestScripts.matchedName(List.of("exerelin.campaign.RevengeanceManager"),
                KNOWN::contains));
    }

    @Test
    void sectorManagerKeepsItsEventListener() {
        CoopNexGuestScripts.Removal removal = CoopNexGuestScripts.REMOVED.get("exerelin.campaign.SectorManager");
        assertTrue(removal.script());
        assertFalse(removal.listeners());
        assertFalse(removal.campaignEvents());
    }

    @Test
    void colonyManagerKeepsTheGuestsOwnMarketScreens() {
        CoopNexGuestScripts.Removal removal = CoopNexGuestScripts.REMOVED.get("exerelin.campaign.ColonyManager");
        assertTrue(removal.script());
        assertTrue(removal.listeners());
        assertFalse(removal.campaignEvents());
    }

    @Test
    void covertOpsManagerKeepsItsEventListenerForTheGuestsAgentSalaries() {
        // Its only campaign-event override is reportEconomyTick, which charges agent salaries.
        CoopNexGuestScripts.Removal removal = CoopNexGuestScripts.REMOVED.get("exerelin.campaign.CovertOpsManager");
        assertTrue(removal.script());
        assertFalse(removal.listeners());
        assertFalse(removal.campaignEvents());
        assertEquals("exerelin_covertWarfareManager",
                CoopNexGuestScripts.KEPT_LISTENERS.get("exerelin.campaign.CovertOpsManager"));
    }

    @Test
    void aKeptListenerAnEarlierBuildRemovedIsRegisteredAgainOnce() {
        com.fs.starfarer.api.campaign.CampaignEventListener manager =
                new com.fs.starfarer.api.campaign.BaseCampaignEventListener(false) {
                };
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        data.put("exerelin_covertWarfareManager", manager);
        java.util.List<com.fs.starfarer.api.campaign.CampaignEventListener> listeners = new java.util.ArrayList<>();

        assertEquals(1, CoopNexCompat.restoreKeptListeners(data, listeners, listeners::add));
        assertEquals(java.util.List.of(manager), listeners);
        assertEquals(0, CoopNexCompat.restoreKeptListeners(data, listeners, listeners::add), "never twice");
        assertEquals(0, CoopNexCompat.restoreKeptListeners(new java.util.HashMap<>(), listeners, listeners::add),
                "nothing without Nexerelin's manager");
    }

    @Test
    void simpleNameHandlesPackagesAndNestedClasses() {
        assertEquals("SectorManager", CoopNexGuestScripts.simpleName("exerelin.campaign.SectorManager"));
        assertEquals("Inner", CoopNexGuestScripts.simpleName("a.b.Outer$Inner"));
        assertEquals("Bare", CoopNexGuestScripts.simpleName("Bare"));
    }

    /** Pinned: these are Nexerelin 0.12.3's class names. A rename upstream must fail here, not in a game. */
    @Test
    void theRemovedSetIsPinned() {
        assertEquals(Set.of(
                "exerelin.campaign.SectorManager",
                "exerelin.campaign.DiplomacyManager",
                "exerelin.campaign.AllianceManager",
                "exerelin.campaign.CovertOpsManager",
                "exerelin.campaign.ColonyManager",
                "exerelin.campaign.RevengeanceManager",
                "exerelin.campaign.intel.specialforces.SpecialForcesManager",
                "exerelin.campaign.intel.rebellion.RebellionCreator",
                "exerelin.campaign.intel.rebellion.RebellionIntel",
                "exerelin.campaign.diplomacy.VassalManager",
                "exerelin.campaign.ai.StrategicAI"), CoopNexGuestScripts.REMOVED.keySet());
    }
}
