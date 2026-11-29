package coop.colony;

import coop.testing.LogCapture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shared-faction core, as two games wired through a fake link: the host's baseline, the guest's
 * own sections, edits on both sides, crossing edits, an entry one side cannot take, a failed apply,
 * duplicates, the rule off, a late guest and a reconnect.
 */
class CoopFactionShareTest {

    private LogCapture log;
    private Side host;
    private Side guest;

    @BeforeEach
    void wire() {
        log = LogCapture.attach(CoopFactionShare.class);
        host = new Side(true, "p-host");
        guest = new Side(false, "p-guest");
    }

    @AfterEach
    void unwire() {
        log.detach();
    }

    // ---- Start and baseline --------------------------------------------------------------------

    @Test
    void theHostsCopyWinsAtStartAndTheGuestsOwnSectionsFollow() {
        host.source.state.put("a", "host-a");
        guest.source.state.put("a", "guest-a");
        guest.source.state.put("b", "guest-b");

        start();
        settle();

        assertEquals(Map.of("a", "host-a", "b", "guest-b"), host.source.state);
        assertEquals(host.source.state, guest.source.state);
        assertQuiet();
    }

    @Test
    void theGuestSendsNothingButARequestUntilTheHostsMarkerLands() {
        guest.source.state.put("a", "guest-a");
        start();

        guest.tick();

        assertEquals(2, guest.outbox.size(), "one request per source");
        for (String report : guest.outbox) {
            assertEquals(CoopFactionShare.Report.REQUEST, CoopFactionShare.Report.decode(report).kind());
        }
        assertTrue(guest.share.waitingForHost(LatestSource.ID));
    }

    @Test
    void aGuestWhoseRuleStartsLateAsksAndGetsAFreshBaseline() {
        host.source.state.put("a", "host-a");
        guest.source.on = false;
        start();
        settle();
        assertTrue(guest.source.state.isEmpty(), "a source that is off takes nothing");

        guest.source.on = true;
        settle();

        assertEquals(Map.of("a", "host-a"), guest.source.state);
        assertFalse(guest.share.waitingForHost(LatestSource.ID));
    }

    // ---- Edits ---------------------------------------------------------------------------------

    @Test
    void anEditOnEitherSideReachesTheOther() {
        start();
        settle();

        guest.source.state.put("hull_a", "guest design");
        settle();
        assertEquals("guest design", host.source.state.get("hull_a"));

        host.source.state.put("hull_a", "host design");
        settle();
        assertEquals("host design", guest.source.state.get("hull_a"));
        assertQuiet();
    }

    @Test
    void crossingEditsOfOneSectionEndOnOneCopy() {
        host.source.state.put("orders", "start");
        guest.source.state.put("orders", "start");
        start();
        settle();

        host.source.state.put("orders", "host order");
        guest.source.state.put("orders", "guest order");
        host.tick();
        guest.tick();
        settle();

        assertEquals(host.source.state.get("orders"), guest.source.state.get("orders"),
                "both games hold one copy after a crossing");
        assertQuiet();
    }

    @Test
    void theHostAnswersAGuestSectionWithWhatItHolds() {
        start();
        settle();

        guest.source.state.put("orders", "guest order");
        guest.tick();
        deliver(guest, host);

        assertEquals(1, host.outbox.size(), "the echo");
        CoopFactionShare.Report echo = CoopFactionShare.Report.decode(host.outbox.get(0));
        assertEquals("orders", echo.key());
        assertEquals("guest order", echo.body());
    }

    @Test
    void aGuestDoesNotEchoTheHost() {
        start();
        settle();

        host.source.state.put("orders", "host order");
        host.tick();
        deliver(host, guest);

        assertTrue(guest.outbox.isEmpty());
    }

    // ---- Merged sections -----------------------------------------------------------------------

    @Test
    void mergedSectionsEndOnTheUnion() {
        host.merged.lines.addAll(Set.of("s|onslaught", "w|hvd"));
        guest.merged.lines.addAll(Set.of("w|hvd", "f|broadsword"));
        start();
        settle();

        assertEquals(Set.of("s|onslaught", "w|hvd", "f|broadsword"), host.merged.lines);
        assertEquals(host.merged.lines, guest.merged.lines);

        guest.merged.lines.add("s|paragon");
        settle();
        assertTrue(host.merged.lines.contains("s|paragon"));
        assertQuiet();
    }

    @Test
    void anEntryOneGameCannotTakeDoesNotBounce() {
        host.merged.lines.addAll(Set.of("w|hvd", "w|modded_gun"));
        guest.merged.refused.add("w|modded_gun");
        start();
        settle();

        assertEquals(Set.of("w|hvd"), guest.merged.lines);
        assertEquals(Set.of("w|hvd", "w|modded_gun"), host.merged.lines);
        int sentBefore = host.sent + guest.sent;
        for (int i = 0; i < 20; i++) {
            round();
        }
        assertEquals(sentBefore, host.sent + guest.sent, "the union is not sent again and again");

        guest.merged.lines.add("f|wasp");
        settle();
        assertTrue(host.merged.lines.contains("f|wasp"), "a later real change still goes through");
    }

    @Test
    void aMergedSectionNeverRemovesWhatTheOtherSideHas() {
        host.merged.lines.addAll(Set.of("w|hvd", "w|gauss"));
        start();
        settle();

        guest.merged.lines.remove("w|gauss");
        settle();

        assertTrue(host.merged.lines.contains("w|gauss"));
    }

    // ---- Failures ------------------------------------------------------------------------------

    @Test
    void aFailedApplyIsRetriedAndTheStaleCopyIsNotSentMeanwhile() {
        guest.source.state.put("hull_a", "stale");
        host.source.state.put("hull_a", "stale");
        start();
        settle();

        guest.source.failApplies = 1;
        host.source.state.put("hull_a", "fresh");
        host.tick();
        deliver(host, guest);
        assertEquals("stale", guest.source.state.get("hull_a"));

        guest.tick();
        assertTrue(guest.outbox.stream().noneMatch(e -> e.contains("stale")),
                "the guest's old copy must not roll the host's edit back");
        assertEquals("fresh", guest.source.state.get("hull_a"), "retried on the next poll");
        settle();
        assertEquals("fresh", host.source.state.get("hull_a"));
        assertQuiet();
    }

    @Test
    void aHalfAppliedSectionIsNeverSentBackAndLaterEditsStillAre() {
        host.source.state.put("hull_a", "one");
        guest.source.state.put("hull_a", "one");
        start();
        settle();

        guest.source.failApplies = 100;
        guest.source.halfApply = true;
        host.source.state.put("hull_a", "two");
        settle();
        assertEquals("half:two", guest.source.state.get("hull_a"));
        assertEquals("two", host.source.state.get("hull_a"), "the guest's half-applied copy is never sent back");
        assertTrue(log.warnings().stream().anyMatch(w -> w.contains("gave up applying")));

        guest.source.failApplies = 0;
        guest.source.state.put("hull_a", "guest edit");
        settle();
        assertEquals("guest edit", host.source.state.get("hull_a"), "a later local edit goes out");

        host.source.state.put("hull_a", "three");
        settle();
        assertEquals("three", guest.source.state.get("hull_a"));
    }

    @Test
    void aDuplicateDeliveryAppliesOnce() {
        start();
        settle();

        host.source.state.put("hull_a", "x");
        host.tick();
        String report = host.outbox.get(0);
        guest.share.receive(report);
        guest.share.receive(report);

        assertEquals(1, guest.source.applies);
    }

    @Test
    void aMalformedReportIsDroppedWithAWarning() {
        start();
        guest.share.receive("not a report");
        guest.share.receive("FS1|S|nosuchsource|k|id-1|body");

        assertEquals(2, log.warnings().size());
    }

    @Test
    void aSectionThatKeepsChangingIsHeldBackAfterTenSendsAMinute() {
        start();
        settle();

        for (int i = 0; i < 30; i++) {
            host.source.state.put("hull_a", "v" + i);
            host.tick();
            host.now += 1_000L;
        }

        assertEquals(CoopFactionShare.MAX_SENDS_PER_MINUTE, host.outbox.size());
        assertTrue(log.warnings().stream().anyMatch(w -> w.contains("holding it back")));
    }

    @Test
    void aSourceThatThrowsIsSkippedNotFatal() {
        start();
        host.source.throwOnRead = true;

        host.tick();

        assertTrue(host.outbox.stream().noneMatch(e -> CoopFactionShare.Report.decode(e).source()
                .equals(LatestSource.ID)));
        assertTrue(log.warnings().stream().anyMatch(w -> w.contains("could not read")));
    }

    // ---- Rule and session edges ----------------------------------------------------------------

    @Test
    void withTheRuleOffNothingIsSentOrTaken() {
        host.source.on = false;
        guest.source.on = false;
        host.merged.on = false;
        guest.merged.on = false;
        host.source.state.put("a", "host-a");
        start();

        host.tick();
        guest.tick();

        assertTrue(host.outbox.isEmpty());
        assertTrue(guest.outbox.isEmpty());
        guest.share.receive(new CoopFactionShare.Report(CoopFactionShare.Report.SECTION, LatestSource.ID, "a",
                "p-host:x:1", "host-a").encode());
        assertTrue(guest.source.state.isEmpty());
    }

    @Test
    void switchingARuleOffResetsItsSource() {
        start();
        settle();
        host.source.on = false;

        host.tick();

        assertEquals(2, host.source.resets, "one reset at start, one when the rule went off");
    }

    @Test
    void aReconnectRebaselinesFromTheHost() {
        host.source.state.put("a", "one");
        guest.source.state.put("a", "one");
        start();
        settle();

        // Gap: both edit the same section, the guest adds one of its own.
        host.source.state.put("a", "host-during-gap");
        guest.source.state.put("a", "guest-during-gap");
        guest.source.state.put("b", "guest-only");
        start();
        settle();

        assertEquals("host-during-gap", guest.source.state.get("a"));
        assertEquals("guest-only", host.source.state.get("b"));
    }

    @Test
    void nothingIsSentWhileTheSessionIsDown() {
        host.source.state.put("a", "x");
        start();
        host.live = false;

        host.tick();

        assertTrue(host.outbox.isEmpty());
    }

    // ---- Codec ---------------------------------------------------------------------------------

    @Test
    void theReportCodecIsPinned() {
        CoopFactionShare.Report report = new CoopFactionShare.Report("S", "bp", "known", "p1:abc:7",
                "s|onslaught\nw|hvd");

        assertEquals("FS1|S|bp|known|p1:abc:7|s\\|onslaught\\nw\\|hvd", report.encode());
        assertEquals(report, CoopFactionShare.Report.decode(report.encode()));
        assertThrows(IllegalArgumentException.class, () -> CoopFactionShare.Report.decode("FS2|S|bp|k|i|b"));
    }

    @Test
    void theDigestIsOrderIndependentAndPinned() {
        Map<String, String> one = new LinkedHashMap<>();
        one.put("b", "2");
        one.put("a", "1");
        Map<String, String> two = new LinkedHashMap<>();
        two.put("a", "1");
        two.put("b", "2");

        assertEquals(CoopFactionShare.digest(one), CoopFactionShare.digest(two));
        assertEquals("cbf29ce484222325", CoopFactionShare.digest(Map.of()));
        assertFalse(CoopFactionShare.digest(one).equals(CoopFactionShare.digest(Map.of("a", "1"))));
    }

    @Test
    void theStateCheckDigestMatchesOnceSettledAndIsEmptyWhileWaiting() {
        host.source.state.put("a", "host-a");
        guest.source.state.put("b", "guest-b");
        start();
        guest.tick();
        assertEquals("", guest.share.checkDigest(), "waiting for the host's baseline: not compared");

        settle();
        assertFalse(host.share.checkDigest().isEmpty());
        assertEquals(host.share.checkDigest(), guest.share.checkDigest());

        guest.merged.refused.add("mod-only");
        host.merged.lines.add("mod-only");
        settle();
        assertFalse(host.share.checkDigest().equals(guest.share.checkDigest()),
                "an entry one game cannot take shows as a difference (logged only, never repaired)");

        host.source.on = false;
        host.merged.on = false;
        host.tick();
        assertEquals("", host.share.checkDigest(), "no source running: not compared");
    }

    @Test
    void bodyLinesSkipBlanksAndEscapeFields() {
        assertEquals(List.of("a", "b"), CoopFactionShare.lines("a\n\nb\n"));
        assertEquals(List.of(), CoopFactionShare.lines(null));
        assertEquals("x|a\\|b", CoopFactionShare.line("x", "a|b"));
    }

    // ---- Harness -------------------------------------------------------------------------------

    private void start() {
        host.share.start();
        guest.share.start();
    }

    private void round() {
        host.tick();
        guest.tick();
        deliver(host, guest);
        deliver(guest, host);
        host.now += CoopFactionShare.POLL_INTERVAL_MILLIS;
        guest.now += CoopFactionShare.POLL_INTERVAL_MILLIS;
    }

    private void settle() {
        for (int i = 0; i < 8; i++) {
            round();
        }
    }

    private void assertQuiet() {
        int before = host.sent + guest.sent;
        for (int i = 0; i < 5; i++) {
            round();
        }
        assertEquals(before, host.sent + guest.sent, "settled state sends nothing");
    }

    private static void deliver(Side from, Side to) {
        List<String> batch = new ArrayList<>(from.outbox);
        from.outbox.clear();
        for (String report : batch) {
            to.share.receive(report);
        }
    }

    private static final class Side implements CoopFactionShare.Link {
        final boolean isHost;
        final String player;
        final List<String> outbox = new ArrayList<>();
        final LatestSource source = new LatestSource();
        final MergedSource merged = new MergedSource();
        final CoopFactionShare share;
        long now = 1_000_000L;
        boolean live = true;
        int sent;

        Side(boolean isHost, String player) {
            this.isHost = isHost;
            this.player = player;
            this.share = new CoopFactionShare(this, List.of(source, merged));
        }

        void tick() {
            share.tick();
        }

        @Override
        public boolean canSend() {
            return live;
        }

        @Override
        public boolean isHost() {
            return isHost;
        }

        @Override
        public String localPlayerId() {
            return player;
        }

        @Override
        public void send(String encodedReport) {
            CoopFactionShare.Report report = CoopFactionShare.Report.decode(encodedReport);
            if (report.kind().equals(CoopFactionShare.Report.SECTION)) {
                sent++;
            }
            outbox.add(encodedReport);
        }

        @Override
        public long nowMillis() {
            return now;
        }
    }

    /** One section per key, taken as it is. */
    private static final class LatestSource implements CoopFactionShare.Source {
        static final String ID = "latest";
        final Map<String, String> state = new LinkedHashMap<>();
        boolean on = true;
        boolean throwOnRead;
        boolean halfApply;
        int failApplies;
        int applies;
        int resets;

        @Override
        public String id() {
            return ID;
        }

        @Override
        public boolean enabled() {
            return on;
        }

        @Override
        public CoopFactionShare.Merge merge(String key) {
            return CoopFactionShare.Merge.LATEST;
        }

        @Override
        public Map<String, String> read() {
            if (throwOnRead) {
                throw new IllegalStateException("engine gone");
            }
            return new LinkedHashMap<>(state);
        }

        @Override
        public String apply(String key, String body) {
            if (failApplies > 0) {
                failApplies--;
                if (halfApply) {
                    state.put(key, "half:" + body);
                }
                return null;
            }
            applies++;
            state.put(key, body);
            return body;
        }

        @Override
        public void reset() {
            resets++;
        }
    }

    /** One section, a union of lines, with lines this game refuses. */
    private static final class MergedSource implements CoopFactionShare.Source {
        final Set<String> lines = new TreeSet<>();
        final Set<String> refused = new LinkedHashSet<>();
        boolean on = true;

        @Override
        public String id() {
            return "merged";
        }

        @Override
        public boolean enabled() {
            return on;
        }

        @Override
        public CoopFactionShare.Merge merge(String key) {
            return CoopFactionShare.Merge.MERGE;
        }

        @Override
        public Map<String, String> read() {
            return Map.of("known", String.join("\n", lines));
        }

        @Override
        public String apply(String key, String body) {
            for (String line : CoopFactionShare.lines(body)) {
                if (!refused.contains(line)) {
                    lines.add(line);
                }
            }
            return String.join("\n", lines);
        }
    }
}
