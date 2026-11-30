package coop.save;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The save pairing rules: which save each player loaded, and what each of them is told. Every case a
 * real pair of players hits on resume has a test here, because the words are the whole feature.
 */
class CoopSavePairingTest {

    private static final long DAY = CoopSavePairing.DAY_MILLIS;
    private static final CoopSavePairing.Dates DATES = timestamp -> "day " + (timestamp / DAY);

    private static CoopSavePairing.Stamp stamp(String tag, long tagDay, long nowDay) {
        return new CoopSavePairing.Stamp(tag, tagDay * DAY, nowDay * DAY);
    }

    // ---- the verdict -----------------------------------------------------------------------------

    @Test
    void theSameTagIsAPair() {
        assertEquals(CoopSavePairing.Verdict.MATCHED,
                CoopSavePairing.compare(stamp("a", 10, 10), stamp("a", 10, 10)));
        assertFalse(CoopSavePairing.Verdict.MATCHED.mismatched());
    }

    @Test
    void aSaveWithoutATagCanOnlyBeUnknown() {
        assertEquals(CoopSavePairing.Verdict.UNKNOWN,
                CoopSavePairing.compare(stamp("a", 10, 10), CoopSavePairing.Stamp.none(10 * DAY)));
        assertEquals(CoopSavePairing.Verdict.UNKNOWN,
                CoopSavePairing.compare(CoopSavePairing.Stamp.none(10 * DAY), stamp("a", 10, 10)));
        assertEquals(CoopSavePairing.Verdict.UNKNOWN, CoopSavePairing.compare(null, stamp("a", 10, 10)));
        assertFalse(CoopSavePairing.Verdict.UNKNOWN.mismatched());
    }

    @Test
    void theOlderTagSaysWhoLoadedTheOlderSave() {
        assertEquals(CoopSavePairing.Verdict.GUEST_OLDER,
                CoopSavePairing.compare(stamp("b", 20, 20), stamp("a", 10, 10)));
        assertEquals(CoopSavePairing.Verdict.HOST_OLDER,
                CoopSavePairing.compare(stamp("a", 10, 10), stamp("b", 20, 20)));
        assertEquals(CoopSavePairing.Verdict.DIFFERENT,
                CoopSavePairing.compare(stamp("a", 10, 10), stamp("b", 10, 10)));
        assertTrue(CoopSavePairing.Verdict.GUEST_OLDER.mismatched());
        assertTrue(CoopSavePairing.Verdict.HOST_OLDER.mismatched());
        assertTrue(CoopSavePairing.Verdict.DIFFERENT.mismatched());
    }

    @Test
    void aBlankTagIsNoTagAndCarriesNoClock() {
        CoopSavePairing.Stamp blank = new CoopSavePairing.Stamp("  ", 5 * DAY, 9 * DAY);
        assertFalse(blank.hasTag());
        assertEquals(0L, blank.tagClock());
        assertEquals(9 * DAY, blank.clockNow());
    }

    @Test
    void mintedTagsAreHexAndDifferByTheRandomPart() {
        String a = CoopSavePairing.mintTag(0x1234L, 1L);
        String b = CoopSavePairing.mintTag(0x1234L, 2L);
        assertEquals("1234-00000001", a);
        assertNotEquals(a, b);
        assertEquals("1234-ffffffff", CoopSavePairing.mintTag(0x1234L, -1L), "only 32 bits, never a sign");
    }

    @Test
    void aSecondSaveOfThePausedMomentKeepsItsTag() {
        assertEquals("a", CoopSavePairing.reusableTag(stamp("a", 10, 10)));
        assertEquals("", CoopSavePairing.reusableTag(stamp("a", 10, 11)), "the clock moved: a fresh tag");
        assertEquals("", CoopSavePairing.reusableTag(CoopSavePairing.Stamp.none(10 * DAY)));
        assertEquals("", CoopSavePairing.reusableTag(new CoopSavePairing.Stamp("a", 0L, 0L)),
                "no clock to compare is never a reuse");
        assertEquals("", CoopSavePairing.reusableTag(null));
    }

    // ---- the reject-reason line ------------------------------------------------------------------

    @Test
    void theReasonLineRoundTrips() {
        CoopSavePairing.Stamp host = stamp("b", 20, 21);
        CoopSavePairing.Stamp guest = stamp("a", 10, 12);
        String line = CoopSavePairing.reasonLine(host, guest);
        CoopSavePairing.Stamp[] parsed = CoopSavePairing.parseReasonLine(line);
        assertEquals(host, parsed[0]);
        assertEquals(guest, parsed[1]);
    }

    @Test
    void aMissingTagRoundTripsAsNoTag() {
        CoopSavePairing.Stamp host = stamp("b", 20, 21);
        CoopSavePairing.Stamp guest = CoopSavePairing.Stamp.none(12 * DAY);
        CoopSavePairing.Stamp[] parsed = CoopSavePairing.parseReasonLine(CoopSavePairing.reasonLine(host, guest));
        assertFalse(parsed[1].hasTag());
        assertEquals(12 * DAY, parsed[1].clockNow());
    }

    @Test
    void theReasonLineIsFoundInsideAMultiLineReason() {
        String reason = "Sector fingerprint mismatch: host=abc guest=def\n"
                + CoopSavePairing.reasonLine(stamp("b", 20, 20), stamp("a", 10, 10));
        String line = CoopSavePairing.findReasonLine(reason);
        assertTrue(line.startsWith(CoopSavePairing.REASON_PREFIX));
        assertEquals("b", CoopSavePairing.parseReasonLine(line)[0].tag());
        assertNull(CoopSavePairing.findReasonLine("Sector fingerprint mismatch"));
        assertNull(CoopSavePairing.findReasonLine(null));
    }

    @Test
    void garbageNeverParses() {
        assertNull(CoopSavePairing.parseReasonLine("savePairing: host=x guest=y"));
        assertNull(CoopSavePairing.parseReasonLine("savePairing: guest=a@1@2 host=b@1@2"));
        assertNull(CoopSavePairing.parseReasonLine("savePairing: host=a@x@2 guest=b@1@2"));
        assertNull(CoopSavePairing.parseReasonLine("something else"));
        assertNull(CoopSavePairing.parseReasonLine(null));
    }

    // ---- the words -------------------------------------------------------------------------------

    @Test
    void aGuestOnAnOlderSaveIsToldWhichSaveToLoad() {
        CoopSavePairing.Stamp host = stamp("b", 20, 20);
        CoopSavePairing.Stamp guest = stamp("a", 10, 10);
        String text = CoopSavePairing.notice(CoopSavePairing.Verdict.GUEST_OLDER, host, guest, false, "Host",
                DATES, "\"Kaz Alba\", level 12, day 20");
        assertTrue(text.contains("older than the host's"), text);
        assertTrue(text.contains("day 10") && text.contains("day 20"), text);
        assertTrue(text.contains("\"Kaz Alba\", level 12, day 20"), text);
        assertTrue(text.contains("before the host unpauses"), text);
        assertTrue(text.contains("played on without you, carry on"), text);
        assertFalse(text.contains("New Game"), text);
    }

    @Test
    void aGuestWithNoMatchingSaveOnRecordIsToldToLookForOne() {
        String text = CoopSavePairing.notice(CoopSavePairing.Verdict.GUEST_OLDER, stamp("b", 20, 20),
                stamp("a", 10, 10), false, "Host", DATES, "");
        assertTrue(text.contains("If you have a co-op save from day 20"), text);
    }

    @Test
    void theHostHearsTheGuestIsBehindAndThatPlayingOnIsFine() {
        String text = CoopSavePairing.notice(CoopSavePairing.Verdict.GUEST_OLDER, stamp("b", 20, 20),
                stamp("a", 10, 10), true, "Ana", DATES, "");
        assertTrue(text.startsWith("Co-op: Ana loaded an older save than yours."), text);
        assertTrue(text.contains("If you played on without them, carry on"), text);
    }

    @Test
    void aHostOnAnOlderSaveIsToldTheDaysAreLostAndHowToFixIt() {
        CoopSavePairing.Stamp host = stamp("a", 10, 10);
        CoopSavePairing.Stamp guest = stamp("b", 20, 20);
        String forHost = CoopSavePairing.notice(CoopSavePairing.Verdict.HOST_OLDER, host, guest, true, "Ana",
                DATES, "");
        String forGuest = CoopSavePairing.notice(CoopSavePairing.Verdict.HOST_OLDER, host, guest, false, "Host",
                DATES, "");
        assertTrue(forHost.contains("you loaded an older save than Ana"), forHost);
        assertTrue(forHost.contains("load your co-op save from day 20"), forHost);
        assertTrue(forGuest.contains("the host loaded an older save than yours"), forGuest);
        assertTrue(forGuest.contains("loads their co-op save from day 20"), forGuest);
    }

    @Test
    void twoSavesOfTheSameDayAreCalledThat() {
        String text = CoopSavePairing.notice(CoopSavePairing.Verdict.DIFFERENT, stamp("a", 10, 10),
                stamp("b", 10, 10), true, "Ana", DATES, "");
        assertTrue(text.contains("not a matching pair, although both are from day 10"), text);
    }

    @Test
    void aPairOrAnUnknownGetsNoNotice() {
        assertEquals("", CoopSavePairing.notice(CoopSavePairing.Verdict.MATCHED, stamp("a", 1, 1),
                stamp("a", 1, 1), true, "Ana", DATES, ""));
        assertEquals("", CoopSavePairing.notice(CoopSavePairing.Verdict.UNKNOWN, stamp("a", 1, 1),
                CoopSavePairing.Stamp.none(1L), true, "Ana", DATES, ""));
    }

    @Test
    void aDateTheGameCannotFormatFallsBackToACampaignDay() {
        CoopSavePairing.Dates broken = timestamp -> {
            throw new IllegalStateException("no sector");
        };
        String text = CoopSavePairing.notice(CoopSavePairing.Verdict.GUEST_OLDER, stamp("b", 20, 20),
                stamp("a", 10, 10), true, "Ana", broken, "");
        assertTrue(text.contains("campaign day 20") && text.contains("campaign day 10"), text);
    }

    @Test
    void aClockGapOfADayOrMoreIsOneFeedLine() {
        CoopSavePairing.Stamp hostAhead = stamp("a", 10, 15);
        CoopSavePairing.Stamp guest = stamp("a", 10, 10);
        assertEquals("Co-op: the host's game is 5 days ahead of your save; your clock jumps forward to the"
                        + " host's.",
                CoopSavePairing.clockLine(CoopSavePairing.Verdict.MATCHED, hostAhead, guest, false, "Host"));
        assertTrue(CoopSavePairing.clockLine(CoopSavePairing.Verdict.MATCHED, guest, stamp("a", 10, 11), true,
                "Ana").contains("Ana's save is 1 day ahead of your game"));
        assertEquals("", CoopSavePairing.clockLine(CoopSavePairing.Verdict.MATCHED,
                new CoopSavePairing.Stamp("a", 0L, DAY - 1L), new CoopSavePairing.Stamp("a", 0L, 0L), true, "Ana"),
                "under a day is the reconciler's job, not a message");
        assertEquals("", CoopSavePairing.clockLine(CoopSavePairing.Verdict.GUEST_OLDER, hostAhead, guest, true,
                "Ana"), "a mismatch already has its notice");
    }

    // ---- issue #112: the host restarted, the guest did not -----------------------------------------

    @Test
    void aMatchedPairWithTheGuestADayOrMoreAheadIsAHostRestart() {
        // Both last saved together on day 10; the host crashed and loaded it, the guest played on to 14.
        CoopSavePairing.Stamp host = stamp("a", 10, 10);
        CoopSavePairing.Stamp guest = stamp("a", 10, 14);
        assertTrue(CoopSavePairing.hostRestartedBehindGuest(CoopSavePairing.Verdict.MATCHED, host, guest));
        assertTrue(CoopSavePairing.hostRestartedBehindGuest(CoopSavePairing.Verdict.UNKNOWN,
                CoopSavePairing.Stamp.none(10 * DAY), CoopSavePairing.Stamp.none(11 * DAY)),
                "tagless saves can only be judged by their clocks, and these say the same thing");
    }

    @Test
    void aHostRestartNeedsTheGuestAheadByAtLeastNotableGap() {
        CoopSavePairing.Stamp host = new CoopSavePairing.Stamp("a", DAY, DAY);
        assertFalse(CoopSavePairing.hostRestartedBehindGuest(CoopSavePairing.Verdict.MATCHED, host,
                new CoopSavePairing.Stamp("a", DAY, DAY + CoopSavePairing.NOTABLE_GAP_MILLIS - 1L)),
                "under a day is the reconciler's slack");
        assertTrue(CoopSavePairing.hostRestartedBehindGuest(CoopSavePairing.Verdict.MATCHED, host,
                new CoopSavePairing.Stamp("a", DAY, DAY + CoopSavePairing.NOTABLE_GAP_MILLIS)));
        assertFalse(CoopSavePairing.hostRestartedBehindGuest(CoopSavePairing.Verdict.MATCHED,
                stamp("a", 10, 14), stamp("a", 10, 10)), "the host ahead is the ordinary clock line");
        assertFalse(CoopSavePairing.hostRestartedBehindGuest(CoopSavePairing.Verdict.HOST_OLDER,
                stamp("a", 10, 10), stamp("b", 14, 14)), "a mismatch already has its own notice");
        assertFalse(CoopSavePairing.hostRestartedBehindGuest(null, stamp("a", 10, 10), stamp("a", 10, 14)));
        assertFalse(CoopSavePairing.hostRestartedBehindGuest(CoopSavePairing.Verdict.MATCHED, null,
                stamp("a", 10, 14)));
    }

    @Test
    void theGuestIsToldTheHostRestartedAndWhichSaveToLoad() {
        CoopSavePairing.Stamp host = stamp("a", 10, 10);
        CoopSavePairing.Stamp guest = stamp("a", 10, 14);
        String named = CoopSavePairing.hostRestartedNotice(CoopSavePairing.Verdict.MATCHED, host, guest, false,
                "Ana", DATES, "\"Kaz Alba\", level 12, day 10 (folder saves\\paired)");
        assertTrue(named.startsWith("Co-op: Ana's game restarted from its save from day 10"), named);
        assertTrue(named.contains("this game is 4 days ahead"), named);
        assertTrue(named.contains("quit to the main menu and load your save \"Kaz Alba\""), named);
        assertTrue(named.contains("folder saves\\paired"), named);
        assertTrue(named.contains("If you carry on instead, the shared world, wallet and standings follow the"
                + " host's save, while your own fleet keeps the ships and goods it has now"), named);

        String unnamed = CoopSavePairing.hostRestartedNotice(CoopSavePairing.Verdict.MATCHED, host, guest,
                false, "", DATES, "");
        assertTrue(unnamed.startsWith("Co-op: The host's game restarted"), unnamed);
        assertTrue(unnamed.contains("load your co-op save from day 10"), unnamed);
    }

    @Test
    void theHostIsToldToAskThePartnerToLoadTheirSaveBeforeUnpausing() {
        String text = CoopSavePairing.hostRestartedNotice(CoopSavePairing.Verdict.MATCHED,
                stamp("a", 10, 10), stamp("a", 10, 11), true, "Ana", DATES, "ignored on the host");
        assertTrue(text.startsWith("Co-op: Ana's game is 1 day ahead of yours."), text);
        assertTrue(text.contains("Before you unpause, ask them to quit to the main menu and load their co-op"
                + " save from day 10"), text);
        assertFalse(text.contains("ignored on the host"), text);
        assertTrue(CoopSavePairing.hostRestartedNotice(CoopSavePairing.Verdict.MATCHED, stamp("a", 10, 10),
                stamp("a", 10, 11), true, null, DATES, "").startsWith("Co-op: your partner's game"));
    }

    @Test
    void noHostRestartMeansNoHostRestartNotice() {
        assertEquals("", CoopSavePairing.hostRestartedNotice(CoopSavePairing.Verdict.MATCHED,
                stamp("a", 10, 10), stamp("a", 10, 10), false, "Ana", DATES, ""));
        assertEquals("", CoopSavePairing.hostRestartedNotice(CoopSavePairing.Verdict.GUEST_OLDER,
                stamp("b", 20, 20), stamp("a", 10, 30), false, "Ana", DATES, ""));
    }

    // ---- the guest's paired save -----------------------------------------------------------------

    private static CoopSaveIndexSchema.Row row(String campaignId, String dir, long gameDay, long savedAt) {
        return new CoopSaveIndexSchema.Row(campaignId, dir, "Kaz Alba", 12, gameDay * DAY, "day " + gameDay,
                savedAt, Boolean.TRUE, "GUEST", "MN-42", "normal", "mixed");
    }

    @Test
    void thePairedSaveIsTheNewestOfThatCampaignWithinADayOfTheHostsTag() {
        List<CoopSaveIndexSchema.Row> rows = List.of(
                row("camp", "old", 10, 1_000L),
                row("camp", "paired", 20, 2_000L),
                row("other", "elsewhere", 20, 3_000L));
        CoopSaveIndexSchema.Row paired = CoopSavePairing.pairedSave(rows, "camp", 20 * DAY + DAY / 2);
        assertEquals("paired", paired.saveDirName());
        assertNull(CoopSavePairing.pairedSave(rows, "camp", 30 * DAY), "nothing near day 30");
        assertNull(CoopSavePairing.pairedSave(rows, "camp", 0L));
        assertNull(CoopSavePairing.pairedSave(null, "camp", 20 * DAY));
    }

    // ---- persistent data -------------------------------------------------------------------------

    @Test
    void theTagRoundTripsThroughPersistentData() {
        Map<String, Object> data = new HashMap<>();
        assertFalse(CoopSavePairing.fromPersistentData(data, 5L).hasTag());
        CoopSavePairing.writePersistentData(data, " abc-1 ", 42L);
        CoopSavePairing.Stamp stamp = CoopSavePairing.fromPersistentData(data, 50L);
        assertEquals("abc-1", stamp.tag());
        assertEquals(42L, stamp.tagClock());
        assertEquals(50L, stamp.clockNow());
    }

    @Test
    void aBlankTagWritesNothingAndAStringClockStillReads() {
        Map<String, Object> data = new HashMap<>();
        CoopSavePairing.writePersistentData(data, "  ", 42L);
        assertTrue(data.isEmpty());
        data.put(CoopSavePairing.PERSISTENT_PAIR_TAG, "t");
        data.put(CoopSavePairing.PERSISTENT_PAIR_TAG_CLOCK, "77");
        assertEquals(77L, CoopSavePairing.fromPersistentData(data, 0L).tagClock());
        data.put(CoopSavePairing.PERSISTENT_PAIR_TAG_CLOCK, "garbage");
        assertEquals(0L, CoopSavePairing.fromPersistentData(data, 0L).tagClock());
        assertFalse(CoopSavePairing.fromPersistentData(null, 3L).hasTag());
    }
}
