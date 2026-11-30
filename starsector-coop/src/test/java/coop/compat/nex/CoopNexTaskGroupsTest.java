package coop.compat.nex;

import coop.compat.nex.CoopNexTaskGroups.Decision;
import coop.compat.nex.CoopNexTaskGroups.Effect;
import coop.compat.nex.CoopNexTaskGroups.Group;
import coop.compat.nex.CoopNexTaskGroups.Officer;
import coop.compat.nex.CoopNexTaskGroups.Payload;
import coop.compat.nex.CoopNexTaskGroups.Ship;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #82: the guest creates, orders and disbands Nexerelin task groups, and the host's game runs
 * each request once. The forwarded request's encoding, the host's once-only handling (in a session
 * and across a host reload), and what the guest does with each answer.
 */
class CoopNexTaskGroupsTest {

    private final FakeHost hostGame = new FakeHost();
    private final FakeGuest guestGame = new FakeGuest();
    private final List<String> toHost = new ArrayList<>();
    private final List<String> toGuest = new ArrayList<>();
    private CoopNexActions host;
    private CoopNexActions guest;

    @BeforeEach
    void wire() {
        CoopNexActions.clearOutbox();
        CoopNexTaskGroups.clearPending();
        host = new CoopNexActions(hostGame, new FakeGuest(), toGuest::add);
        guest = new CoopNexActions(new FakeHost(), guestGame, toHost::add);
    }

    @AfterEach
    void clean() {
        CoopNexActions.clearOutbox();
        CoopNexTaskGroups.clearPending();
    }

    private static Payload fleet() {
        // Escapes on purpose: a ship detail is itself | separated and a name may hold anything.
        return new Payload("", List.of(
                new Ship("onslaught_Elite|m1|name with | pipe\\and\nnewline", "o:off-1"),
                new Ship("lasher_CS|m2|Lasher", ""),
                new Ship("rampart_Standard|m3|Drone", "ai:alpha_core")),
                List.of(new Officer("off-1", "off-1|Ann|Smith|FEMALE|portrait.png|steady"),
                        new Officer("off-2", "off-2|Bo|Li|MALE|p2.png|aggressive")),
                "off-1", 0, Map.of());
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

    private String queueCreate(Payload payload) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(CoopNexActions.F_MARKET, "jangala");
        fields.put(CoopNexTaskGroups.F_PAYLOAD, payload.encode());
        String id = CoopNexActions.queue(CoopNexActions.TASKGROUP_CREATE, fields);
        CoopNexTaskGroups.remember(id, payload);
        return id;
    }

    // ---- The forwarded request's encoding -----------------------------------------------------

    @Test
    void aFleetRoundTripsExactlyThroughTheRequestRecord() {
        Payload sent = fleet();
        String id = queueCreate(sent);
        guest.tick(false, 0L);

        assertEquals(1, toHost.size());
        CoopNexActionRecord onTheWire = CoopNexActionRecord.decode(toHost.get(0));
        assertNotNull(onTheWire);
        assertEquals(CoopNexActionRecord.REQUEST, onTheWire.kind());
        assertEquals(id, onTheWire.id());
        assertEquals(CoopNexActions.TASKGROUP_CREATE, onTheWire.action());
        assertEquals("jangala", onTheWire.get(CoopNexActions.F_MARKET));
        Payload got = Payload.decode(onTheWire.get(CoopNexTaskGroups.F_PAYLOAD));
        assertEquals(sent, got);
        assertEquals("o:off-1", got.ships().get(0).captain());
        assertEquals("off-1", got.ships().get(0).officerId());
        assertEquals("alpha_core", got.ships().get(2).aiCoreId());
        assertEquals("", got.ships().get(1).officerId());
    }

    @Test
    void cargoAndNameRoundTripAndUnknownLinesAreSkipped() {
        Payload back = new Payload("Hammer | Group", List.of(new Ship("x", "")), List.of(), "", -1,
                Map.of("supplies", 120, "fuel", 40));
        Payload got = Payload.decode(back.encode() + "\nzz|from a newer build");
        assertEquals(back, got);
        assertEquals(Payload.decode(""), Payload.decode(null));
        assertTrue(Payload.decode("").ships().isEmpty());
    }

    @Test
    void theHostRefusesAFleetItCannotBuildAGroupFrom() {
        assertNull(fleet().problemForCreate(30));
        assertNotNull(new Payload("", List.of(), List.of(), "", -1, Map.of()).problemForCreate(30), "no ships");
        Payload f = fleet();
        assertNotNull(new Payload("", f.ships(), f.officers(), "off-1", 3, Map.of()).problemForCreate(30), "flagship");
        assertNotNull(new Payload("", f.ships(), f.officers(), "", 0, Map.of()).problemForCreate(30), "commander");
        assertNotNull(new Payload("", f.ships(), f.officers(), "nobody", 0, Map.of()).problemForCreate(30));
        assertNotNull(f.problemForCreate(2), "more ships than a fleet holds");
        assertNotNull(new Payload("", List.of(new Ship("a", "o:ghost")), f.officers(), "off-1", 0, Map.of())
                .problemForCreate(30), "captain not listed");
        assertNotNull(new Payload("", List.of(new Ship("a", "o:off-1"), new Ship("b", "o:off-1")), f.officers(),
                "off-1", 0, Map.of()).problemForCreate(30), "one officer, two ships");
        assertNotNull(new Payload("", List.of(new Ship("", "")), f.officers(), "off-1", 0, Map.of())
                .problemForCreate(30), "unreadable ship");
    }

    // ---- Host: carried out once -----------------------------------------------------------------

    @Test
    void aCreateIsRunOnceOnTheHostWhateverTheWireDoes() {
        queueCreate(fleet());
        guest.tick(false, 0L);
        String request = toHost.get(0);
        deliver();
        // A reconnect resend and a duplicate delivery.
        host.receive(request, true);
        host.receive(request, true);
        deliver();

        assertEquals(1, hostGame.executed.size(), "one group on the host");
        assertEquals(fleet(), Payload.decode(hostGame.executed.get(0).get(CoopNexTaskGroups.F_PAYLOAD)));
        assertEquals(1, guestGame.answers.size(), "the guest acts on the first answer only");
        assertTrue(guestGame.answers.get(0).getBool(CoopNexActions.F_OK));
        assertEquals(0, CoopNexTaskGroups.pendingCreates(), "settled");
    }

    @Test
    void aResendAfterTheHostReloadedIsNotRunAgain() {
        // The host's in-session memory is gone after a reload; its save keeps the ledger.
        List<String> savedLedger = new ArrayList<>();
        hostGame.ledger = savedLedger;
        queueCreate(fleet());
        guest.tick(false, 0L);
        String request = toHost.get(0);
        deliver();

        FakeHost reloaded = new FakeHost();
        reloaded.ledger = savedLedger;
        List<String> answers = new ArrayList<>();
        new CoopNexActions(reloaded, new FakeGuest(), answers::add).receive(request, true);

        assertEquals(1, hostGame.made);
        assertEquals(0, reloaded.made, "no second group");
        assertTrue(CoopNexActionRecord.decode(answers.get(0)).getBool(CoopNexActions.F_OK), "still answered ok");
    }

    @Test
    void theLedgerKeepsTheNewestIdsOnly() {
        List<String> ledger = new ArrayList<>();
        assertTrue(CoopNexTaskGroups.firstTime(ledger, "a", 2));
        assertFalse(CoopNexTaskGroups.firstTime(ledger, "a", 2));
        assertTrue(CoopNexTaskGroups.firstTime(ledger, "b", 2));
        assertTrue(CoopNexTaskGroups.firstTime(ledger, "c", 2));
        assertEquals(List.of("b", "c"), ledger);
        assertTrue(CoopNexTaskGroups.firstTime(null, "x", 2), "no save: never blocks");
    }

    // ---- Guest: what each answer means for its ships ---------------------------------------------

    @Test
    void aRefusedCreateGivesTheShipsBackOnce() {
        hostGame.failNext = true;
        String id = queueCreate(fleet());
        guest.tick(false, 0L);
        String request = toHost.get(0);
        deliver();
        host.receive(request, true);
        deliver();

        assertEquals(1, guestGame.answers.size());
        CoopNexActionRecord answer = guestGame.answers.get(0);
        assertFalse(answer.getBool(CoopNexActions.F_OK));
        assertEquals(id, answer.id());
        // CoopNexLive.answered hands it to onAnswer; the fake guest recorded what that decided.
        assertEquals(List.of(Effect.RESTORE), guestGame.effects);
        assertEquals(fleet(), guestGame.restored.get(0));
        assertEquals(Effect.NONE, CoopNexTaskGroups.onAnswer(answer).effect(), "nothing is given back twice");
    }

    @Test
    void aMadeGroupGivesNothingBack() {
        queueCreate(fleet());
        guest.tick(false, 0L);
        deliver();
        assertEquals(List.of(Effect.NONE), guestGame.effects);
    }

    @Test
    void aDisbandBringsTheGroupsShipsToTheGuest() {
        Payload back = new Payload("Hammer", List.of(new Ship("lasher_CS|m2|Lasher", "")), List.of(), "", -1,
                Map.of("supplies", 50));
        hostGame.disbandPayload = back;
        CoopNexActions.queue(CoopNexActions.TASKGROUP_DISBAND, Map.of(CoopNexTaskGroups.F_GROUP, "psf-1"));
        guest.tick(false, 0L);
        String request = toHost.get(0);
        deliver();
        host.receive(request, true);
        deliver();

        assertEquals(1, hostGame.executed.size(), "disbanded once");
        assertEquals("psf-1", hostGame.executed.get(0).get(CoopNexTaskGroups.F_GROUP));
        assertEquals(List.of(Effect.RECEIVE), guestGame.effects, "and the ships added once");
        assertEquals(back, guestGame.restored.get(0));
    }

    @Test
    void aFailedDisbandAndAnOrderAddNothing() {
        CoopNexActionRecord failed = new CoopNexActionRecord(CoopNexActionRecord.DONE, "g-1",
                CoopNexActions.TASKGROUP_DISBAND, Map.of(CoopNexActions.F_OK, "false",
                        CoopNexTaskGroups.F_PAYLOAD, fleet().encode()));
        assertEquals(Effect.NONE, CoopNexTaskGroups.onAnswer(failed).effect());
        CoopNexActionRecord order = new CoopNexActionRecord(CoopNexActionRecord.DONE, "g-2",
                CoopNexActions.TASKGROUP_ORDER, Map.of(CoopNexActions.F_OK, "true"));
        assertEquals(Effect.NONE, CoopNexTaskGroups.onAnswer(order).effect());
        assertEquals(Effect.NONE, CoopNexTaskGroups.onAnswer(null).effect());
    }

    @Test
    void anOrderReachesTheHostWithItsTarget() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put(CoopNexTaskGroups.F_GROUP, "psf-1");
        fields.put(CoopNexTaskGroups.F_ORDER, CoopNexTaskGroups.ORDER_WAIT);
        fields.put(CoopNexTaskGroups.F_LOCATION, "hyperspace");
        fields.put(CoopNexTaskGroups.F_X, "-1200.5");
        fields.put(CoopNexTaskGroups.F_Y, "300");
        CoopNexActions.queue(CoopNexActions.TASKGROUP_ORDER, fields);
        guest.tick(false, 0L);
        deliver();

        CoopNexActionRecord got = hostGame.executed.get(0);
        assertEquals(CoopNexTaskGroups.ORDER_WAIT, got.get(CoopNexTaskGroups.F_ORDER));
        assertEquals(-1200.5f, got.getFloat(CoopNexTaskGroups.F_X, 0f));
        assertTrue(CoopNexTaskGroups.ORDERS.contains(got.get(CoopNexTaskGroups.F_ORDER)));
        assertTrue(CoopNexTaskGroups.needsSystem(CoopNexTaskGroups.ORDER_PATROL));
        assertTrue(CoopNexTaskGroups.needsMarket(CoopNexTaskGroups.ORDER_DESPAWN));
        assertFalse(CoopNexTaskGroups.needsMarket(CoopNexTaskGroups.ORDER_FOLLOW));
    }

    @Test
    void everyTaskGroupActionIsOneTheHostKnowsAndNoneRunsOnTheGuest() {
        assertTrue(CoopNexActions.ACTIONS.containsAll(List.of(CoopNexActions.TASKGROUP_CREATE,
                CoopNexActions.TASKGROUP_ORDER, CoopNexActions.TASKGROUP_DISBAND)));
        assertFalse(CoopNexActions.RUN_ON_BOTH.contains(CoopNexActions.TASKGROUP_CREATE));
    }

    // ---- The host's groups on the guest ---------------------------------------------------------

    @Test
    void theHostSendsItsGroupsWhenTheyChangeEvenWhenThereAreNone() {
        hostGame.groups = "";
        host.tick(true, 0L);
        deliver();
        assertEquals(List.of(""), guestGame.groupBodies, "an empty list ends stale stand-ins");

        Group one = new Group("psf-1", "Hammer", "Ann Smith", 5, 120, "Patrolling Corvus", "Corvus", "fleet_9");
        hostGame.groups = CoopNexTaskGroups.encodeGroups(List.of(one));
        host.tick(true, 1000L);
        deliver();
        assertEquals(1, guestGame.groupBodies.size(), "not before two seconds");
        host.tick(true, 2500L);
        deliver();
        host.tick(true, 5000L);
        deliver();
        assertEquals(2, guestGame.groupBodies.size(), "once per change");
        assertEquals(List.of(one), CoopNexTaskGroups.decodeGroups(guestGame.groupBodies.get(1)));
    }

    @Test
    void theSameGroupsAreTheSameTextAndThePlanSaysWhatToAddUpdateAndEnd() {
        Group a = new Group("a", "A|1", "", 1, 0, "", "", "");
        Group b = new Group("b", "B", "Bo", 2, 3, "task\nline", "Askonia", "f");
        assertEquals(CoopNexTaskGroups.encodeGroups(List.of(a, b)), CoopNexTaskGroups.encodeGroups(List.of(b, a)));
        assertEquals(List.of(a, b), CoopNexTaskGroups.decodeGroups(CoopNexTaskGroups.encodeGroups(List.of(b, a))));

        CoopNexTaskGroups.Plan plan = CoopNexTaskGroups.plan(Set.of("a", "gone"), List.of(a, b));
        assertEquals(List.of(b), plan.add());
        assertEquals(List.of(a), plan.update());
        assertEquals(List.of("gone"), plan.end());
        assertEquals("Task group", new Group("x", "", "", 0, 0, "", "", "").title());
        assertTrue(b.describe().contains("Location: Askonia"));
    }

    // ---- Fakes ------------------------------------------------------------------------------------

    private static final class FakeHost implements CoopNexActions.HostEngine {
        final List<CoopNexActionRecord> executed = new ArrayList<>();
        boolean failNext;
        Payload disbandPayload;
        String groups;
        List<String> ledger;
        int made;

        @Override
        public CoopNexActions.Outcome execute(CoopNexActionRecord request) {
            executed.add(request);
            if (failNext) {
                failNext = false;
                return CoopNexActions.Outcome.failed("a ship could not be built on the host's game");
            }
            if (CoopNexActions.TASKGROUP_CREATE.equals(request.action())) {
                // As CoopNexTaskGroupsLive.hostCreate: the saved ledger first, recorded after success.
                if (ledger != null && ledger.contains(request.id())) {
                    return CoopNexActions.Outcome.done("already made");
                }
                made++;
                CoopNexTaskGroups.firstTime(ledger, request.id(), CoopNexTaskGroups.LEDGER_CAPACITY);
            }
            if (CoopNexActions.TASKGROUP_DISBAND.equals(request.action()) && disbandPayload != null) {
                return new CoopNexActions.Outcome(true, "disbanded",
                        Map.of(CoopNexTaskGroups.F_PAYLOAD, disbandPayload.encode()));
            }
            return CoopNexActions.Outcome.done("done " + request.action());
        }

        @Override
        public boolean treasuryShared() {
            return true;
        }

        @Override
        public int credits() {
            return 100_000;
        }

        @Override
        public void addCredits(int amount) {
        }

        @Override
        public String stateBody() {
            return null;
        }

        @Override
        public String taskGroupsBody() {
            return groups;
        }
    }

    private static final class FakeGuest implements CoopNexActions.GuestEngine {
        final List<CoopNexActionRecord> answers = new ArrayList<>();
        final List<Effect> effects = new ArrayList<>();
        final List<Payload> restored = new ArrayList<>();
        final List<String> groupBodies = new ArrayList<>();

        @Override
        public void notice(String text, boolean ok) {
        }

        @Override
        public void pay(int credits) {
        }

        @Override
        public void applyState(String body) {
        }

        @Override
        public void applyTaskGroups(String body) {
            groupBodies.add(body);
        }

        @Override
        public void answered(CoopNexActionRecord answer) {
            answers.add(answer);
            // What CoopNexLive does, minus the fleet.
            Decision decision = CoopNexTaskGroups.onAnswer(answer);
            effects.add(decision.effect());
            if (decision.payload() != null) {
                restored.add(decision.payload());
            }
        }
    }
}
