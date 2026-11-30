package coop.compat.nex;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Both players can do every Nexerelin action, and each one happens once: the guest's request is
 * carried out on the host's game exactly once, whatever the wire does to it, and the result comes
 * back. Two instances wired through a fake link, as {@code CoopSharedTreasuryTest} does.
 */
class CoopNexActionsTest {

    private final FakeHost hostGame = new FakeHost();
    private final FakeGuest guestGame = new FakeGuest();
    private final List<String> toHost = new ArrayList<>();
    private final List<String> toGuest = new ArrayList<>();
    private CoopNexActions host;
    private CoopNexActions guest;

    @BeforeEach
    void wire() {
        CoopNexActions.clearOutbox();
        host = new CoopNexActions(hostGame, new FakeGuest(), toGuest::add);
        guest = new CoopNexActions(new FakeHost(), guestGame, toHost::add);
    }

    @AfterEach
    void clean() {
        CoopNexActions.clearOutbox();
    }

    private void deliver() {
        for (String r : drain(toHost)) {
            host.receive(r, true);
        }
        for (String r : drain(toGuest)) {
            guest.receive(r, false);
        }
    }

    private static List<String> drain(List<String> queue) {
        List<String> out = new ArrayList<>(queue);
        queue.clear();
        return out;
    }

    @Test
    void aGuestChoiceIsCarriedOutOnTheHostOnceAndTheAnswerComesBack() {
        String id = CoopNexActions.queue(CoopNexActions.ALLIANCE_JOIN, Map.of(CoopNexActions.F_FACTION, "hegemony"));
        assertEquals(1, CoopNexActions.pending());

        guest.tick(false, 0L);
        assertEquals(0, CoopNexActions.pending(), "sent on the guest's next tick");
        assertEquals(1, toHost.size());
        deliver();

        assertEquals(1, hostGame.executed.size());
        assertEquals("hegemony", hostGame.executed.get(0).get(CoopNexActions.F_FACTION));
        assertEquals(id, hostGame.executed.get(0).id());
        assertEquals(List.of("done alliance.join"), guestGame.notices);
        assertEquals(List.of(true), guestGame.oks);
    }

    @Test
    void aReplayedRequestIsAnsweredAgainButNotRunAgain() {
        CoopNexActions.queue(CoopNexActions.COLONY_BUY, Map.of(CoopNexActions.F_MARKET, "jangala"));
        guest.tick(false, 0L);
        String request = toHost.get(0);
        deliver();
        // A reconnect resend, or a duplicate delivery.
        host.receive(request, true);
        host.receive(request, true);

        assertEquals(1, hostGame.executed.size(), "carried out once");
        assertEquals(2, toGuest.size(), "each copy is still answered");
        assertEquals(toGuest.get(0), toGuest.get(1), "with the same answer");
    }

    @Test
    void anActionThisBuildDoesNotKnowIsRefusedNotRun() {
        CoopNexActionRecord unknown = CoopNexActionRecord.request("g-x", "alliance.teleport", Map.of());
        host.receive(unknown.encode(), true);
        deliver();

        assertTrue(hostGame.executed.isEmpty());
        assertEquals(List.of(false), guestGame.oks);
        assertTrue(guestGame.notices.get(0).contains("alliance.teleport"));
    }

    @Test
    void withTheTreasurySharedTheHostPaysAndTheWalletCopyCarriesIt() {
        hostGame.shared = true;
        hostGame.costOfNext = 5000;
        CoopNexActions.queue(CoopNexActions.FLEET_REQUEST, Map.of());
        guest.tick(false, 0L);
        deliver();

        assertEquals(95_000, hostGame.credits, "the host's wallet paid; the treasury copies it");
        assertEquals(0, guestGame.paid, "the guest pays nothing on top");
    }

    @Test
    void withoutTheSharedTreasuryTheHostIsRefundedAndTheGuestPays() {
        hostGame.shared = false;
        hostGame.costOfNext = 5000;
        CoopNexActions.queue(CoopNexActions.COLONY_BUY, Map.of(CoopNexActions.F_MARKET, "m"));
        guest.tick(false, 0L);
        deliver();

        assertEquals(100_000, hostGame.credits, "given back");
        assertEquals(5000, guestGame.paid, "the player who chose it pays");
    }

    @Test
    void aRepeatedAnswerChargesTheGuestOnce() {
        hostGame.shared = false;
        hostGame.costOfNext = 5000;
        CoopNexActions.queue(CoopNexActions.COLONY_BUY, Map.of(CoopNexActions.F_MARKET, "m"));
        guest.tick(false, 0L);
        String request = toHost.get(0);
        deliver();
        host.receive(request, true); // a reconnect resend: answered again
        deliver();

        assertEquals(5000, guestGame.paid, "paid once");
        assertEquals(1, guestGame.notices.size(), "one feed line");
    }

    @Test
    void aFailedActionStillAnswersAndChargesNothing() {
        hostGame.failNext = true;
        CoopNexActions.queue(CoopNexActions.ALLIANCE_LEAVE, Map.of());
        guest.tick(false, 0L);
        deliver();

        assertEquals(List.of(false), guestGame.oks);
        assertEquals(0, guestGame.paid);
    }

    @Test
    void theHostSendsItsStateWhenItChangesAndAtMostEveryTwoSeconds() {
        hostGame.state = "a|One|CORPORATE|hegemony,player|";
        host.tick(true, 0L);
        host.tick(true, 500L);
        host.tick(true, 1999L);
        assertEquals(1, toGuest.size(), "first poll sends; the next two are inside the interval");

        host.tick(true, 2000L);
        assertEquals(1, toGuest.size(), "unchanged: nothing sent");

        hostGame.state = "u|jangala";
        host.tick(true, 4000L);
        assertEquals(2, toGuest.size());
        deliver();
        assertEquals(List.of("a|One|CORPORATE|hegemony,player|", "u|jangala"), guestGame.states);
    }

    @Test
    void theGuestAppliesEachStateOnceAndAResumeSendsItAgain() {
        hostGame.state = "g|jangala";
        host.tick(true, 0L);
        String sent = toGuest.get(0);
        deliver();
        guest.receive(sent, false);
        assertEquals(1, guestGame.states.size(), "the same state twice is applied once");

        host.rearm();
        guest.rearm();
        host.tick(true, 100L);
        assertEquals(1, toGuest.size(), "a resume sends the state whether or not it changed");
        deliver();
        assertEquals(2, guestGame.states.size(), "and a rearmed guest applies it again");
    }

    @Test
    void theHostIgnoresAnswersAndTheGuestIgnoresRequests() {
        CoopNexActionRecord request = CoopNexActionRecord.request("g-1", CoopNexActions.STABILIZE, Map.of());
        guest.receive(request.encode(), false);
        assertTrue(toHost.isEmpty() && toGuest.isEmpty());

        host.receive(new CoopNexActionRecord(CoopNexActionRecord.DONE, "g-1", "x", Map.of()).encode(), true);
        host.receive("not a record", true);
        host.receive(null, true);
        assertTrue(hostGame.executed.isEmpty());
    }

    @Test
    void whatTheGuestsAgentsFinishIsQueuedOnce() {
        Object action = new Object();
        List<CoopNexAgentWatcher.Seen> scan = new ArrayList<>();
        guest.watchAgents(() -> scan);
        scan.add(new CoopNexAgentWatcher.Seen(action, CoopNexActions.AGENT_SABOTAGE, false, false, Map.of()));
        guest.tick(false, 0L);
        assertTrue(toHost.isEmpty(), "still running");

        scan.clear();
        scan.add(new CoopNexAgentWatcher.Seen(action, CoopNexActions.AGENT_SABOTAGE, true, true,
                Map.of(CoopNexActions.F_INDUSTRY, "heavyindustry", CoopNexActions.F_DAYS, "45.0")));
        guest.tick(false, 500L);
        assertTrue(toHost.isEmpty(), "not scanned again inside the second");
        guest.tick(false, 1000L);
        guest.tick(false, 2000L);
        assertEquals(1, toHost.size(), "sent once");
        deliver();

        assertEquals(CoopNexActions.AGENT_SABOTAGE, hostGame.executed.get(0).action());
        assertEquals(45f, hostGame.executed.get(0).getFloat(CoopNexActions.F_DAYS, 0f));
    }

    @Test
    void theActionListAndTheRunOnBothSetAgree() {
        assertTrue(CoopNexActions.ACTIONS.containsAll(CoopNexActions.RUN_ON_BOTH));
        assertEquals(CoopNexActions.ACTIONS.size(), new java.util.HashSet<>(CoopNexActions.ACTIONS).size());
        for (String action : CoopNexActions.ACTIONS) {
            assertTrue(action.matches("[a-z]+(\\.[a-zA-Z]+)?"), action);
        }
    }

    @Test
    void aNewGameForgetsEverything() {
        CoopNexActions.queue(CoopNexActions.STABILIZE, Map.of());
        host.resetForNewGame();
        assertEquals(0, CoopNexActions.pending());
    }

    // ---- Record codec ---------------------------------------------------------------------------

    @Test
    void aRecordRoundTripsWithAwkwardText() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("text", "line one\nline | two \\ back");
        fields.put("body", "a|N|X|p,q|\ng|m1");
        fields.put("", "dropped: no key");
        CoopNexActionRecord record = new CoopNexActionRecord("done", "g-1|2", "alliance.join", fields);

        CoopNexActionRecord back = CoopNexActionRecord.decode(record.encode());

        assertNotNull(back);
        assertEquals("done", back.kind());
        assertEquals("g-1|2", back.id());
        assertEquals("line one\nline | two \\ back", back.get("text"));
        assertEquals("a|N|X|p,q|\ng|m1", back.get("body"));
        assertFalse(back.fields().containsKey(""));
    }

    @Test
    void aRecordReadsNumbersLeniently() {
        CoopNexActionRecord record = CoopNexActionRecord.request("g", "x",
                Map.of("fp", "400.0", "bad", "lots", "inf", "Infinity", "ok", "TRUE"));
        assertEquals(400, record.getInt("fp", -1));
        assertEquals(-1, record.getInt("bad", -1));
        assertEquals(7f, record.getFloat("inf", 7f), "not finite: the fallback");
        assertTrue(record.getBool("ok"));
        assertEquals("", record.get("missing"));
    }

    @Test
    void textThatIsNotARecordDecodesToNull() {
        assertNull(CoopNexActionRecord.decode(null));
        assertNull(CoopNexActionRecord.decode(""));
        assertNull(CoopNexActionRecord.decode("just one field"));
        assertNull(CoopNexActionRecord.decode("|id|action"));
        assertNotNull(CoopNexActionRecord.decode("future|id|action"), "an unknown kind still decodes");
    }

    // ---- Fakes ------------------------------------------------------------------------------------

    private static final class FakeHost implements CoopNexActions.HostEngine {
        final List<CoopNexActionRecord> executed = new ArrayList<>();
        int credits = 100_000;
        int costOfNext;
        boolean shared = true;
        boolean failNext;
        String state;

        @Override
        public CoopNexActions.Outcome execute(CoopNexActionRecord request) {
            executed.add(request);
            if (failNext) {
                failNext = false;
                return CoopNexActions.Outcome.failed("no");
            }
            credits -= costOfNext;
            costOfNext = 0;
            return CoopNexActions.Outcome.done("done " + request.action());
        }

        @Override
        public boolean treasuryShared() {
            return shared;
        }

        @Override
        public int credits() {
            return credits;
        }

        @Override
        public void addCredits(int amount) {
            credits += amount;
        }

        @Override
        public String stateBody() {
            return state;
        }
    }

    private static final class FakeGuest implements CoopNexActions.GuestEngine {
        final List<String> notices = new ArrayList<>();
        final List<Boolean> oks = new ArrayList<>();
        final List<String> states = new ArrayList<>();
        int paid;

        @Override
        public void notice(String text, boolean ok) {
            notices.add(text);
            oks.add(ok);
        }

        @Override
        public void pay(int credits) {
            paid += credits;
        }

        @Override
        public void applyState(String body) {
            states.add(body);
        }
    }
}
