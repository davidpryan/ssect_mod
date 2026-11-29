package coop.campaign;

import coop.net.CoopMessages;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static coop.campaign.CoopSupportFleetEntry.Phase.FOLLOWING;
import static coop.campaign.CoopSupportFleetEntry.Phase.IDLE;
import static coop.campaign.CoopSupportFleetEntry.Phase.ORGANIZING;
import static coop.campaign.CoopSupportFleetEntry.Phase.RETURNING;
import static coop.campaign.CoopSupportFleetEntry.Phase.STAYING;
import static coop.campaign.CoopSupportFleetEntry.Phase.TRAVELING;
import static coop.campaign.CoopSupportFleetEntry.Phase.WAITING;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #50: a guest's support fleet request spawned nothing. Here the guest's request runs once on
 * the host, the host's set comes back to the guest, and either player's orders reach the host's fleet.
 */
class CoopSupportFleetsTest {

    // ---- Fakes ---------------------------------------------------------------------------------

    static final class FakeHost implements CoopSupportFleets.HostEngine {
        final List<CoopSupportFleets.Request> launched = new ArrayList<>();
        final List<String> orders = new ArrayList<>();
        final Set<String> saved = new HashSet<>();
        final List<CoopSupportFleetEntry> entries = new ArrayList<>();
        CoopSupportFleets.Outcome launchOutcome = CoopSupportFleets.Outcome.done("");
        CoopSupportFleets.Outcome orderOutcome = CoopSupportFleets.Outcome.done("");

        @Override
        public CoopSupportFleets.Outcome launch(CoopSupportFleets.Request request) {
            launched.add(request);
            if (launchOutcome.ok()) {
                entries.add(entry(request.id(), true, ORGANIZING, ""));
            }
            return launchOutcome;
        }

        @Override
        public CoopSupportFleets.Outcome order(String entryId, CoopSupportFleets.Order order) {
            orders.add(order.wire() + ":" + entryId);
            return orderOutcome;
        }

        @Override
        public List<CoopSupportFleetEntry> entries() {
            return new ArrayList<>(entries);
        }

        @Override
        public boolean handledBefore(String requestId) {
            return saved.contains(requestId);
        }

        @Override
        public void markHandled(String requestId) {
            saved.add(requestId);
        }
    }

    static final class FakeGuest implements CoopSupportFleets.GuestEngine {
        final Deque<CoopSupportFleets.Request> newRequests = new ArrayDeque<>();
        final List<String> returns = new ArrayList<>();
        final List<List<CoopSupportFleetEntry>> applied = new ArrayList<>();
        final List<String> notices = new ArrayList<>();
        int takes;
        int refreshes;

        @Override
        public List<CoopSupportFleets.Request> takeNewRequests() {
            takes++;
            List<CoopSupportFleets.Request> out = new ArrayList<>(newRequests);
            newRequests.clear();
            return out;
        }

        @Override
        public List<String> takeReturnsSeen() {
            List<String> out = new ArrayList<>(returns);
            returns.clear();
            return out;
        }

        @Override
        public void apply(List<CoopSupportFleetEntry> entries) {
            applied.add(entries);
        }

        @Override
        public void refresh() {
            refreshes++;
        }

        @Override
        public void notice(String text, boolean ok) {
            notices.add((ok ? "ok:" : "no:") + text);
        }
    }

    static final class Link implements CoopSupportFleets.Wire {
        final List<String> sent = new ArrayList<>();

        @Override
        public void send(String encodedRecord) {
            sent.add(encodedRecord);
        }

        List<String> take() {
            List<String> out = new ArrayList<>(sent);
            sent.clear();
            return out;
        }

        CoopSupportFleetRecord last() {
            return CoopSupportFleetRecord.decode(sent.get(sent.size() - 1));
        }
    }

    static CoopSupportFleetEntry entry(String id, boolean guestOwned, CoopSupportFleetEntry.Phase phase,
                                       String fleetId) {
        Map<String, String> memory = new LinkedHashMap<>();
        if (!fleetId.isEmpty()) {
            memory.put("$supportFleet", "b:true");
            memory.put("$supportFleetType", "s:TASK_FORCE");
            memory.put("$supportFleetSpawnFP", "i:120");
            memory.put("$sourceMarket", "s:my_colony");
        }
        return new CoopSupportFleetEntry(id, guestOwned, "TASK_FORCE", "MEDIUM", phase, fleetId, 12f, 0f, 90f,
                "system_a", "Askonia", "my_colony", "New Home", false, memory);
    }

    static CoopSupportFleets.Request request(String id) {
        return new CoopSupportFleets.Request(id, "RESUPPLY", "SMALL", "jp_a", "system_a", "my_colony", false);
    }

    @BeforeEach
    @AfterEach
    void clearOutbox() {
        CoopSupportFleets.clearOutbox();
    }

    // ---- Codecs --------------------------------------------------------------------------------

    @Test
    void anEntryRoundTripsWithItsTypedMemoryAndAwkwardText() {
        Map<String, String> memory = new LinkedHashMap<>();
        memory.put("$supportFleet", "b:true");
        memory.put("$fleetBuysStuffRate", "f:1.5");
        memory.put("$sourceMarket", "s:col|ony\nwith \\ odd text");
        CoopSupportFleetEntry original = new CoopSupportFleetEntry("g123", true, "RESUPPLY", "LARGE", WAITING,
                "fleet_9", 0f, 3f, 0f, "sys|1", "Name, with | bar", "m1", "Src\nline", true, memory);

        CoopSupportFleetEntry back = CoopSupportFleetEntry.decode(original.encode());

        assertEquals(original, back);
    }

    @Test
    void aShortOrUnknownLineIsSkippedAndAnUnknownPhaseReadsAsIdle() {
        assertNull(CoopSupportFleetEntry.decode("g1|guest|RESUPPLY"));
        assertNull(CoopSupportFleetEntry.decode(""));
        String line = entry("g1", true, WAITING, "").encode().replace("|WAITING|", "|SOMETHING_NEW|");
        assertEquals(IDLE, CoopSupportFleetEntry.decode(line).phase());
        assertEquals(1, CoopSupportFleetEntry.decodeAll(line + "\nnot an entry").size());
    }

    @Test
    void theSetReadsTheSameWhateverOrderTheHostListedItIn() {
        CoopSupportFleetEntry a = entry("a", false, WAITING, "");
        CoopSupportFleetEntry b = entry("b", true, FOLLOWING, "f2");
        assertEquals(CoopSupportFleetEntry.encodeAll(List.of(a, b)), CoopSupportFleetEntry.encodeAll(List.of(b, a)));
        assertEquals(List.of(a, b), CoopSupportFleetEntry.decodeAll(CoopSupportFleetEntry.encodeAll(List.of(b, a))));
    }

    @Test
    void memoryValuesKeepTheirTypeAndGameObjectsAreNotCopied() {
        assertEquals(Boolean.TRUE, CoopSupportFleetEntry.memoryObject(CoopSupportFleetEntry.memoryValue(true)));
        assertEquals(120, CoopSupportFleetEntry.memoryObject(CoopSupportFleetEntry.memoryValue(120)));
        assertEquals(1.25f, CoopSupportFleetEntry.memoryObject(CoopSupportFleetEntry.memoryValue(1.25f)));
        assertEquals(1.25f, CoopSupportFleetEntry.memoryObject(CoopSupportFleetEntry.memoryValue(1.25d)));
        assertEquals("x:y", CoopSupportFleetEntry.memoryObject(CoopSupportFleetEntry.memoryValue("x:y")));
        assertNull(CoopSupportFleetEntry.memoryValue(new Object()));
        assertNull(CoopSupportFleetEntry.memoryValue(Float.NaN));
        assertNull(CoopSupportFleetEntry.memoryObject("i:not a number"));
        assertNull(CoopSupportFleetEntry.memoryObject("plain"));
    }

    @Test
    void theMemoryKeysAreTheOnesTheGamesSupportFleetCodeReads() {
        // SupportFleetSpawner.spawnFleet, SupportFleetIntel's follow and stay, MiscCMD's resupply.
        for (String key : List.of("$supportFleet", "$supportFleetType", "$supportFleetSize", "$supportFleetSpawnFP",
                "$sourceMarket", "$fleetBuysStuff", "$fleetBuysStuffRate", "$supportFleetFollow",
                "$supportFleetStay")) {
            assertTrue(CoopSupportFleetEntry.MEMORY_KEYS.contains(key), key);
        }
        assertFalse(CoopSupportFleetEntry.MEMORY_KEYS.contains("$core_fleetReturningToDespawn"),
                "going home is the guest's own action on its mirror, never copied onto it");
    }

    @Test
    void aRecordRoundTripsAndTextThatIsNotOneIsDropped() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(CoopSupportFleetRecord.F_ENTRIES, "line one|x\nline two");
        CoopSupportFleetRecord record = new CoopSupportFleetRecord(CoopSupportFleetRecord.STATE, "id|1", fields);

        assertEquals(record, CoopSupportFleetRecord.decode(record.encode()));
        assertNull(CoopSupportFleetRecord.decode(""));
        assertNull(CoopSupportFleetRecord.decode("onlyone"));
    }

    @Test
    void theRecordRidesColonyManagementUnderItsOwnField() {
        String record = request("g-1").toRecord().encode();

        CoopMessages.Message message = CoopMessages.supportFleet("s1", 4L, 0L, record);

        assertEquals(CoopMessages.Type.COLONY_MGMT, message.type());
        assertEquals("sfleet", CoopMessages.SUPPORT_FLEET_FIELD);
        assertEquals(record, CoopMessages.optionalPayloadString(message, CoopMessages.SUPPORT_FLEET_FIELD, null));
        assertNull(CoopMessages.optionalPayloadString(message, CoopMessages.NEX_ACTION_FIELD, null));
        assertNull(CoopMessages.optionalPayloadString(message, "mgmt", null), "never read as a colony edit");
    }

    // ---- Guest ---------------------------------------------------------------------------------

    @Test
    void theGuestsOwnRequestIsSentToTheHostOnce() {
        FakeGuest guest = new FakeGuest();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), guest, link);
        guest.newRequests.add(request("g42"));

        fleets.tick(true, false, 0L);
        fleets.tick(true, false, 16L);

        assertEquals(1, link.sent.size());
        CoopSupportFleetRecord sent = link.last();
        assertEquals(CoopSupportFleetRecord.REQUEST, sent.kind());
        assertEquals("g42", sent.id());
        assertEquals(request("g42"), CoopSupportFleets.Request.fromRecord(sent));
        assertEquals(1, fleets.sentRequests());
    }

    @Test
    void withTheRuleOffNothingIsReadSentOrChanged() {
        FakeHost host = new FakeHost();
        FakeGuest guest = new FakeGuest();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, guest, link);
        guest.newRequests.add(request("g1"));
        guest.returns.add("g1");
        CoopSupportFleets.queueOrder("g1", CoopSupportFleets.Order.FOLLOW);
        host.entries.add(entry("h1", false, WAITING, ""));

        fleets.tick(false, false, 0L);
        fleets.tick(false, true, 0L);

        assertTrue(link.sent.isEmpty());
        assertEquals(0, guest.takes, "the guest's vanilla request is left alone");
        assertEquals(1, CoopSupportFleets.pendingOrders());
        assertEquals(0, guest.refreshes);
    }

    @Test
    void theHostsSetIsAppliedOncePerChangeAndNotWithTheRuleOff() {
        FakeGuest guest = new FakeGuest();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), guest, new Link());
        String state = state(List.of(entry("g1", true, TRAVELING, "")));

        fleets.receive(state, false, false);
        assertTrue(guest.applied.isEmpty());

        fleets.receive(state, true, false);
        fleets.receive(state, true, false);
        assertEquals(1, guest.applied.size());

        fleets.rearm();
        fleets.receive(state, true, false);
        assertEquals(2, guest.applied.size(), "a resumed session applies the host's set again");
    }

    @Test
    void anEmptySetEndsEveryStandIn() {
        FakeGuest guest = new FakeGuest();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), guest, new Link());
        fleets.receive(state(List.of(entry("g1", true, TRAVELING, ""))), true, false);

        fleets.receive(state(List.of()), true, false);

        assertEquals(2, guest.applied.size());
        assertTrue(guest.applied.get(1).isEmpty());
    }

    @Test
    void anOrderFromTheGuestsConversationGoesToTheHost() {
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), new FakeGuest(), link);
        CoopSupportFleets.queueOrder("h7", CoopSupportFleets.Order.FOLLOW);
        CoopSupportFleets.queueOrder("h7", CoopSupportFleets.Order.EXTEND);
        CoopSupportFleets.queueOrder("", CoopSupportFleets.Order.STAY);
        CoopSupportFleets.queueOrder("h7", null);

        fleets.tick(true, false, 0L);

        assertEquals(2, link.sent.size());
        CoopSupportFleetRecord first = CoopSupportFleetRecord.decode(link.sent.get(0));
        assertEquals(CoopSupportFleetRecord.ORDER, first.kind());
        assertEquals("h7", first.id());
        assertEquals("follow", first.get(CoopSupportFleetRecord.F_ORDER));
        assertEquals("extend", CoopSupportFleetRecord.decode(link.sent.get(1)).get(CoopSupportFleetRecord.F_ORDER));
        assertEquals(0, CoopSupportFleets.pendingOrders());
    }

    @Test
    void aResupplyOnTheMirrorSendsTheHostsFleetHomeOnce() {
        FakeGuest guest = new FakeGuest();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), guest, link);
        fleets.receive(state(List.of(entry("g1", true, FOLLOWING, "f1"))), true, false);

        guest.returns.add("g1");
        fleets.tick(true, false, 0L);
        guest.returns.add("g1");
        fleets.tick(true, false, 16L);

        assertEquals(1, link.sent.size(), "one return, however often the mirror is marked");
        assertEquals("return", link.last().get(CoopSupportFleetRecord.F_ORDER));

        // The host's set shows it going home: a later mark sends nothing.
        fleets.receive(state(List.of(entry("g1", true, RETURNING, "f1"))), true, false);
        guest.returns.add("g1");
        fleets.tick(true, false, 32L);
        assertEquals(1, link.sent.size());
    }

    @Test
    void aFleetSentBackOutCanBeSentHomeAgain() {
        FakeGuest guest = new FakeGuest();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), guest, link);
        fleets.receive(state(List.of(entry("g1", true, FOLLOWING, "f1"))), true, false);
        guest.returns.add("g1");
        fleets.tick(true, false, 0L);
        fleets.receive(state(List.of(entry("g1", true, RETURNING, "f1"))), true, false);
        // Either player told it to follow again (vanilla clears the going-home flag on follow).
        fleets.receive(state(List.of(entry("g1", true, FOLLOWING, "f1"))), true, false);

        guest.returns.add("g1");
        fleets.tick(true, false, 16L);

        assertEquals(2, link.sent.size());
    }

    @Test
    void theHostsAnswerIsShownOnlyWhenItSaysSomething() {
        FakeGuest guest = new FakeGuest();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), guest, new Link());
        Map<String, String> quiet = Map.of(CoopSupportFleetRecord.F_OK, "true", CoopSupportFleetRecord.F_TEXT, "");
        Map<String, String> failed = Map.of(CoopSupportFleetRecord.F_OK, "false", CoopSupportFleetRecord.F_TEXT,
                "No route.");

        fleets.receive(new CoopSupportFleetRecord(CoopSupportFleetRecord.RESULT, "g1", quiet).encode(), true, false);
        fleets.receive(new CoopSupportFleetRecord(CoopSupportFleetRecord.RESULT, "g2", failed).encode(), true, false);

        assertEquals(List.of("no:No route."), guest.notices);
    }

    @Test
    void theGuestRefreshesItsMirrorsOnceASecond() {
        FakeGuest guest = new FakeGuest();
        CoopSupportFleets fleets = new CoopSupportFleets(new FakeHost(), guest, new Link());
        for (long t = 0; t <= 2500L; t += 16L) {
            fleets.tick(true, false, t);
        }
        assertEquals(3, guest.refreshes);
    }

    // ---- Host ----------------------------------------------------------------------------------

    @Test
    void theHostCarriesARequestOutOnceAndAnswersAReplayTheSame() {
        FakeHost host = new FakeHost();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, new FakeGuest(), link);
        String encoded = request("g5").toRecord().encode();

        fleets.receive(encoded, true, true);
        fleets.receive(encoded, true, true);

        assertEquals(1, host.launched.size());
        assertEquals(request("g5"), host.launched.get(0));
        assertTrue(host.saved.contains("g5"));
        assertEquals(2, link.sent.size());
        assertEquals(link.sent.get(0), link.sent.get(1));
        assertEquals(CoopSupportFleetRecord.RESULT, link.last().kind());
        assertTrue(link.last().getBool(CoopSupportFleetRecord.F_OK));
        assertEquals(1, fleets.launched());
    }

    @Test
    void aRequestCarriedOutBeforeASaveIsNotCarriedOutAgain() {
        FakeHost host = new FakeHost();
        host.saved.add("g5");
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, new FakeGuest(), link);

        fleets.receive(request("g5").toRecord().encode(), true, true);

        assertTrue(host.launched.isEmpty());
        assertTrue(link.last().getBool(CoopSupportFleetRecord.F_OK));
    }

    @Test
    void aFailedLaunchIsReportedAndNotRememberedAsDone() {
        FakeHost host = new FakeHost();
        host.launchOutcome = CoopSupportFleets.Outcome.failed("No route.");
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, new FakeGuest(), link);

        fleets.receive(request("g6").toRecord().encode(), true, true);

        assertFalse(host.saved.contains("g6"));
        assertFalse(link.last().getBool(CoopSupportFleetRecord.F_OK));
        assertEquals("No route.", link.last().get(CoopSupportFleetRecord.F_TEXT));
    }

    @Test
    void withTheRuleOffTheHostRefusesARequest() {
        FakeHost host = new FakeHost();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, new FakeGuest(), link);

        fleets.receive(request("g7").toRecord().encode(), false, true);

        assertTrue(host.launched.isEmpty());
        assertFalse(link.last().getBool(CoopSupportFleetRecord.F_OK));
        assertTrue(link.last().get(CoopSupportFleetRecord.F_TEXT).contains("coop.guestSupportFleets"));
    }

    @Test
    void theHostCarriesOrdersOutAndAnswersOnlyAFailure() {
        FakeHost host = new FakeHost();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, new FakeGuest(), link);

        fleets.receive(order("h1", "follow"), true, true);
        fleets.receive(order("h1", "stay"), true, true);
        assertEquals(List.of("follow:h1", "stay:h1"), host.orders);
        assertTrue(link.sent.isEmpty());

        host.orderOutcome = CoopSupportFleets.Outcome.failed("Not yet.");
        fleets.receive(order("h1", "return"), true, true);
        assertFalse(link.last().getBool(CoopSupportFleetRecord.F_OK));

        fleets.receive(order("h1", "dance"), true, true);
        assertEquals(3, host.orders.size(), "an unknown order reaches no fleet");
        assertFalse(link.last().getBool(CoopSupportFleetRecord.F_OK));

        fleets.receive(order("h1", "follow"), false, true);
        assertEquals(3, host.orders.size(), "nor does any order with the rule off");
    }

    @Test
    void theHostSendsItsSetWhenItChangesAndAgainAfterAResume() {
        FakeHost host = new FakeHost();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, new FakeGuest(), link);
        host.entries.add(entry("h1", false, WAITING, "f1"));

        fleets.tick(true, true, 0L);
        fleets.tick(true, true, 500L);
        fleets.tick(true, true, 1000L);
        assertEquals(1, link.sent.size(), "unchanged set, nothing more");
        CoopSupportFleetRecord state = link.last();
        assertEquals(CoopSupportFleetRecord.STATE, state.kind());
        assertEquals(host.entries, CoopSupportFleetEntry.decodeAll(state.get(CoopSupportFleetRecord.F_ENTRIES)));

        host.entries.set(0, entry("h1", false, FOLLOWING, "f1"));
        fleets.tick(true, true, 1500L);
        assertEquals(1, link.sent.size(), "polled once a second");
        fleets.tick(true, true, 2000L);
        assertEquals(2, link.sent.size());

        fleets.rearm();
        fleets.tick(true, true, 2016L);
        assertEquals(3, link.sent.size());
    }

    @Test
    void anEmptySetIsSentOnceSoTheGuestEndsItsLastStandIn() {
        FakeHost host = new FakeHost();
        Link link = new Link();
        CoopSupportFleets fleets = new CoopSupportFleets(host, new FakeGuest(), link);
        host.entries.add(entry("h1", false, RETURNING, ""));
        fleets.tick(true, true, 0L);

        host.entries.clear();
        fleets.tick(true, true, 1000L);
        fleets.tick(true, true, 2000L);

        assertEquals(2, link.sent.size());
        assertEquals("", link.last().get(CoopSupportFleetRecord.F_ENTRIES));
    }

    // ---- Both sides through one link -------------------------------------------------------------

    @Test
    void aGuestsRequestBecomesTheHostsFleetAndComesBackAsTheGuestsCopy() {
        FakeHost hostGame = new FakeHost();
        FakeGuest guestGame = new FakeGuest();
        Link toHost = new Link();
        Link toGuest = new Link();
        CoopSupportFleets host = new CoopSupportFleets(hostGame, new FakeGuest(), toGuest);
        CoopSupportFleets guest = new CoopSupportFleets(new FakeHost(), guestGame, toHost);

        guestGame.newRequests.add(request("g9"));
        guest.tick(true, false, 0L);
        // The first send is lost to a dropped link; the reliable channel replays it after the resume.
        List<String> outbound = toHost.take();
        for (String record : outbound) {
            host.receive(record, true, true);
        }
        for (String record : outbound) {
            host.receive(record, true, true);
        }
        host.tick(true, true, 0L);
        for (String record : toGuest.take()) {
            guest.receive(record, true, false);
        }

        assertEquals(1, hostGame.launched.size(), "one fleet, though the request came twice");
        assertTrue(guestGame.notices.isEmpty(), "a quiet answer");
        assertEquals(1, guestGame.applied.size());
        assertEquals("g9", guestGame.applied.get(0).get(0).id());
        assertTrue(guestGame.applied.get(0).get(0).guestOwned());

        // The guest tells it to follow from the fleet's own conversation.
        CoopSupportFleets.queueOrder("g9", CoopSupportFleets.Order.FOLLOW);
        guest.tick(true, false, 1000L);
        for (String record : toHost.take()) {
            host.receive(record, true, true);
        }
        assertEquals(List.of("follow:g9"), hostGame.orders);
    }

    // ---- Rules shared with the live classes ------------------------------------------------------

    @Test
    void catchUpFollowsVanillasRuleForThePlayersOwnFleet() {
        // Two days out of sight, in hyperspace behind a partner who jumped out of a system.
        assertTrue(CoopSupportFleets.shouldCatchUp(2.1f, false, false, 3000f, 2000f, false, true, false));
        assertFalse(CoopSupportFleets.shouldCatchUp(2.0f, false, false, 3000f, 2000f, false, true, false),
                "not before two days");
        assertFalse(CoopSupportFleets.shouldCatchUp(5f, true, false, 3000f, 2000f, false, true, false),
                "never in a battle");
        assertFalse(CoopSupportFleets.shouldCatchUp(5f, false, true, 1000f, 2000f, false, true, true),
                "same location, within sensor range");
        assertTrue(CoopSupportFleets.shouldCatchUp(5f, false, true, 3000f, 2000f, false, true, true),
                "same location, past sensor range");
        assertFalse(CoopSupportFleets.shouldCatchUp(5f, false, false, 3000f, 2000f, true, true, false),
                "never into an abyssal or hidden system");
        assertFalse(CoopSupportFleets.shouldCatchUp(5f, false, false, 3000f, 2000f, false, false, false),
                "never between two star systems");
        assertFalse(CoopSupportFleets.shouldCatchUp(5f, false, false, 7000f, 2000f, false, true, false),
                "not from more than 6,000 units in hyperspace");
        assertTrue(CoopSupportFleets.shouldCatchUp(5f, false, false, 7000f, 2000f, false, false, true),
                "a fleet in a system may be up to 10,000 units off");
        assertFalse(CoopSupportFleets.shouldCatchUp(5f, false, false, 11000f, 2000f, false, false, true));
        assertFalse(CoopSupportFleets.shouldCatchUp(Float.NaN, false, false, 3000f, 2000f, false, true, false));
    }

    @Test
    void thePhaseAsksVanillasQuestionsInTheOrderItsTitleDoes() {
        assertEquals(RETURNING, CoopSupportFleets.phaseOf(true, true, true, true, true, true));
        assertEquals(FOLLOWING, CoopSupportFleets.phaseOf(false, true, true, true, true, true));
        assertEquals(STAYING, CoopSupportFleets.phaseOf(false, false, true, true, true, true));
        assertEquals(ORGANIZING, CoopSupportFleets.phaseOf(false, false, false, true, true, true));
        assertEquals(TRAVELING, CoopSupportFleets.phaseOf(false, false, false, false, true, true));
        assertEquals(WAITING, CoopSupportFleets.phaseOf(false, false, false, false, false, true));
        assertEquals(IDLE, CoopSupportFleets.phaseOf(false, false, false, false, false, false));
        assertTrue(FOLLOWING.inControl() && STAYING.inControl() && IDLE.inControl());
        assertFalse(WAITING.inControl() || TRAVELING.inControl() || RETURNING.inControl());
    }

    @Test
    void theGuestsIntelSaysWhereItIsWhoAskedAndWhoItFollows() {
        CoopSupportFleetEntry traveling = entry("g1", true, TRAVELING, "");
        assertEquals(List.of("Travelling to Askonia, arriving in 12 days.", "You requested it from New Home."),
                CoopSupportFleets.describe(traveling));

        CoopSupportFleetEntry following = new CoopSupportFleetEntry("h1", false, "TASK_FORCE", "MEDIUM", FOLLOWING,
                "f1", 0f, 0f, 0.5f, "", "", "", "", true, null);
        assertEquals(List.of("Following you.", "Your partner requested it from its colony.",
                "Operational for 1 day more."), CoopSupportFleets.describe(following));
        assertEquals("Following your partner.", CoopSupportFleets.describe(new CoopSupportFleetEntry("h1", false,
                "TASK_FORCE", "MEDIUM", FOLLOWING, "f1", 0f, 0f, 0f, "", "", "", "", false, null)).get(0));
        assertTrue(CoopSupportFleets.describe(null).isEmpty());
    }

    @Test
    void idsSayWhoAskedAndNeverClash() {
        assertEquals("g123", CoopSupportFleets.guestRequestId(123L));
        assertEquals("h123", CoopSupportFleets.hostEntryId(123L));
        assertEquals("g0", CoopSupportFleets.guestRequestId(null));
        assertNotNull(CoopSupportFleets.Order.parse("FOLLOW"));
        assertNull(CoopSupportFleets.Order.parse(null));
    }

    @Test
    void theHostRoundsDaysUpSoItsSetChangesOnceADay() {
        assertEquals(3f, CoopSupportFleetHostLive.wholeDays(2.01f));
        assertEquals(0f, CoopSupportFleetHostLive.wholeDays(-1f));
        assertEquals(0f, CoopSupportFleetHostLive.wholeDays(Float.POSITIVE_INFINITY));
    }

    private static String state(List<CoopSupportFleetEntry> entries) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(CoopSupportFleetRecord.F_ENTRIES, CoopSupportFleetEntry.encodeAll(entries));
        return new CoopSupportFleetRecord(CoopSupportFleetRecord.STATE, "x", fields).encode();
    }

    private static String order(String id, String order) {
        return new CoopSupportFleetRecord(CoopSupportFleetRecord.ORDER, id,
                Map.of(CoopSupportFleetRecord.F_ORDER, order)).encode();
    }
}
