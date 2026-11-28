package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static coop.campaign.CoopHostBountyTest.bounty;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared host bounties: the guest's entry. No sector: the constructor tolerates none. */
class CoopPersonBountyIntelTest {

    @Test
    void theEntryHoldsExactlyTheHostsRecord() {
        CoopHostBounty record = bounty("p1", "fleet-1", CoopHostBounty.Stage.ACTIVE);
        CoopPersonBountyIntel entry = new CoopPersonBountyIntel(record, "guest-1");
        assertEquals(record, entry.toRecord());
        CoopHostBounty paid = bounty("p1", "", CoopHostBounty.Stage.COMPLETED);
        entry.update(paid);
        assertEquals(paid, entry.toRecord());
        assertTrue(entry.collectedHere(), "the record says guest-1 collected it, and this is guest-1");
        assertFalse(new CoopPersonBountyIntel(paid, "host-1").collectedHere());
    }

    @Test
    void theTitlesAreVanillas() {
        assertEquals("Personal Bounty - Jaen Vorhees",
                CoopPersonBountyIntel.titleFor(CoopHostBounty.Stage.ACTIVE, "Jaen Vorhees"));
        assertEquals("Bounty Completed - Jaen Vorhees",
                CoopPersonBountyIntel.titleFor(CoopHostBounty.Stage.COMPLETED, "Jaen Vorhees"));
        assertEquals("Bounty Ended - Jaen Vorhees",
                CoopPersonBountyIntel.titleFor(CoopHostBounty.Stage.ENDED, "Jaen Vorhees"));
        assertEquals("Bounty Ended - Jaen Vorhees",
                CoopPersonBountyIntel.titleFor(CoopHostBounty.Stage.EXPIRED, "Jaen Vorhees"));
    }

    @Test
    void onlyTheEndOfALiveBountyIsAnnounced() {
        assertTrue(CoopPersonBountyIntel.announcesResult(CoopHostBounty.Stage.ACTIVE, CoopHostBounty.Stage.COMPLETED));
        assertTrue(CoopPersonBountyIntel.announcesResult(CoopHostBounty.Stage.ACTIVE, CoopHostBounty.Stage.EXPIRED));
        assertFalse(CoopPersonBountyIntel.announcesResult(CoopHostBounty.Stage.ACTIVE, CoopHostBounty.Stage.ACTIVE));
        assertFalse(CoopPersonBountyIntel.announcesResult(CoopHostBounty.Stage.COMPLETED, CoopHostBounty.Stage.COMPLETED),
                "an update to a finished bounty is not news again");
    }

    @Test
    void theLastDayReadsAsOneDayLikeVanilla() {
        assertEquals(1, CoopPersonBountyIntel.shownDays(0));
        assertEquals("day", CoopPersonBountyIntel.dayWord(0));
        assertEquals("days", CoopPersonBountyIntel.dayWord(12));
    }

    @Test
    void theHideoutLineUsesWhateverNamesTheHostSent() {
        CoopHostBounty full = bounty("p1", "f", CoopHostBounty.Stage.ACTIVE);
        assertEquals("The target is rumored to be hiding out near Kazeron's moon in the Askonia star system.",
                new CoopPersonBountyIntel(full, "g").hideoutLine());
        CoopHostBounty none = new CoopHostBounty("p2", "", "X", "", "", "", 1, 1, 1, "", "", "", "",
                CoopHostBounty.Stage.ACTIVE, 0, "");
        assertEquals("", new CoopPersonBountyIntel(none, "g").hideoutLine());
    }

    @Test
    void theBridgeSeesTheNumbersThePageShows() {
        Map<String, Object> facts = new CoopPersonBountyIntel(bounty("p1", "fleet-1", CoopHostBounty.Stage.ACTIVE),
                "g").intelFacts();
        assertEquals("p1", facts.get("bountyId"));
        assertEquals("fleet-1", facts.get("coopFleetId"));
        assertEquals(120_000, facts.get("credits"));
        assertEquals("ACTIVE", facts.get("stage"));
    }

    @Test
    void anEntryNobodyRefreshesForTenDaysEndsItself() {
        assertFalse(CoopPersonBountyIntel.shouldSelfExpire(9.9f));
        assertTrue(CoopPersonBountyIntel.shouldSelfExpire(CoopPersonBountyIntel.STALE_DAYS));
    }
}
