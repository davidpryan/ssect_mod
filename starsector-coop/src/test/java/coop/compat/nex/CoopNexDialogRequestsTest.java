package coop.compat.nex;

import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.rules.MemKeys;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import coop.testing.ApiProxies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The guest's rules command: its condition, its refusals, and the flag that turns the rows on. */
class CoopNexDialogRequestsTest {

    @AfterEach
    void clean() {
        CoopNexActions.clearOutbox();
    }

    private static Map<String, MemoryAPI> withOption(String option) {
        Map<String, Object> local = new HashMap<>();
        if (option != null) {
            local.put("$option", option);
        }
        Map<String, MemoryAPI> map = new HashMap<>();
        map.put(MemKeys.LOCAL, ApiProxies.memory(local));
        return map;
    }

    @Test
    void startsWithMatchesNexerelinsPaginatedChoices() {
        assertTrue(CoopNexDialogRequests.optionStartsWith(withOption("nex_transferMarket_hegemony"),
                CoopNexDialogRequests.TRANSFER_PREFIX));
        assertFalse(CoopNexDialogRequests.optionStartsWith(withOption("nex_transferMarketAndGovern"),
                CoopNexDialogRequests.TRANSFER_PREFIX), "transfer-and-govern has its own row");
        assertFalse(CoopNexDialogRequests.optionStartsWith(withOption("nex_transferMarketList3"),
                CoopNexDialogRequests.TRANSFER_PREFIX), "the faction-group pages are not a choice");
        assertFalse(CoopNexDialogRequests.optionStartsWith(withOption(null), "x"));
        assertFalse(CoopNexDialogRequests.optionStartsWith(withOption("anything"), ""));
        assertFalse(CoopNexDialogRequests.optionStartsWith(null, "x"));
    }

    @Test
    void nothingIsQueuedWithoutADialogOrForAnUnknownAction() {
        assertFalse(CoopNexDialogRequests.request(CoopNexActions.ALLIANCE_JOIN, null, withOption("x")));
        assertFalse(CoopNexDialogRequests.request("alliance.teleport", null, withOption("x")));
        assertEquals(0, CoopNexActions.pending());
    }

    @Test
    void theFlagIsSetOnlyOnAGuestWithThePolicyOn() {
        Map<String, Object> values = new HashMap<>();
        SectorAPI sector = ApiProxies.sectorWithMemory(ApiProxies.memory(values));

        CoopNexCompat.publishForwardFlag(sector, true);
        assertEquals(Boolean.TRUE, values.get(CoopNexDialogRequests.FORWARD_FLAG));

        CoopNexCompat.publishForwardFlag(sector, false);
        assertFalse(values.containsKey(CoopNexDialogRequests.FORWARD_FLAG), "unset, not set to false");

        CoopNexCompat.publishForwardFlag(null, true);
        CoopNexCompat.publishForwardFlag(ApiProxies.sectorWithMemory(null), true);
    }

    /** Issue #116: a request made while the host is away says it waits, not "in a moment". */
    @Test
    void aRequestWhileTheHostIsAwaySaysItWaits() {
        assertEquals(CoopNexDialogRequests.SENT_LINE, CoopNexDialogRequests.queuedLine(true));
        assertEquals(CoopNexDialogRequests.HELD_LINE, CoopNexDialogRequests.queuedLine(false));
        assertFalse(CoopNexDialogRequests.HELD_LINE.contains("in a moment"));
    }
}
