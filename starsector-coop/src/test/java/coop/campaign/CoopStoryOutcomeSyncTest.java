package coop.campaign;

import coop.campaign.CoopStoryOutcomeSync.Decision;
import coop.campaign.CoopStoryOutcomeSync.Send;
import coop.campaign.CoopStoryOutcomes.Change;
import coop.campaign.CoopStoryOutcomes.Scope;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #81: the story-outcome poll and the host-authoritative, apply-once receive. The last group runs a
 * host and a guest against each other through the same ledger and host decision the replicator uses.
 */
class CoopStoryOutcomeSyncTest {

    private static final long T0 = 1_000_000L;
    private static final long STEP = CoopStoryOutcomeSync.POLL_INTERVAL_MILLIS;

    // ---- Poll ----------------------------------------------------------------------------------

    @Test
    void theFirstPollIsABaselineOfEverySharedValueAndNothingElse() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.PLAYER, "$kantaProtection", true, 0f);
        memory.put(Scope.PLAYER, "$metKanta", true, 0f);
        memory.put(Scope.GLOBAL, "$sdtu_completed", true, 0f);
        memory.put(Scope.GLOBAL, "$somethingElse", true, 0f);
        memory.put(Scope.GLOBAL, "$gaFC_ref", new Object(), 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);

        List<Send> sends = sync.poll(T0, true);

        assertEquals(2, sends.size(), sends.toString());
        assertTrue(sends.stream().allMatch(Send::force), "a baseline goes past the ledger");
        assertTrue(sends.stream().allMatch(s -> CoopStoryOutcomes.ABSENT.equals(s.change().prev())));
        assertTrue(sync.poll(T0 + STEP, true).isEmpty(), "nothing changed since");
    }

    @Test
    void theBaselineIsSpreadOverPolls() {
        FakeMemory memory = new FakeMemory();
        for (int i = 0; i < CoopStoryOutcomeSync.BASELINE_PER_POLL + 5; i++) {
            memory.put(Scope.GLOBAL, "$sdtu_flag" + i, true, 0f);
        }
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        assertEquals(CoopStoryOutcomeSync.BASELINE_PER_POLL, sync.poll(T0, true).size());
        assertTrue(sync.baselinePending());
        assertEquals(5, sync.poll(T0 + STEP, true).size());
        assertFalse(sync.baselinePending());
    }

    @Test
    void aChangeIsReportedOnceWithTheValueItReplaced() {
        FakeMemory memory = new FakeMemory();
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, false);
        memory.put(Scope.PLAYER, "$numTimesLeftLeague", 1, 0f);

        assertTrue(sync.poll(T0 + 1, false).isEmpty(), "throttled");
        List<Send> sends = sync.poll(T0 + STEP, false);
        assertEquals(1, sends.size());
        assertFalse(sends.get(0).force());
        assertEquals(new Change(Scope.PLAYER, "$numTimesLeftLeague", "-", "i:1", 0f),
                sends.get(0).change());

        memory.put(Scope.PLAYER, "$numTimesLeftLeague", 2, 0f);
        assertEquals("i:1", sync.poll(T0 + 2 * STEP, false).get(0).change().prev());
        assertTrue(sync.poll(T0 + 3 * STEP, false).isEmpty());
    }

    @Test
    void anUnsetIsReportedToo() {
        // KantaCMD.loseProtection unsets the key; the partner must lose it as well.
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.PLAYER, "$kantaProtection", true, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, true);
        memory.remove(Scope.PLAYER, "$kantaProtection");

        List<Send> sends = sync.poll(T0 + STEP, true);
        assertEquals(new Change(Scope.PLAYER, "$kantaProtection", "b:true", "-", 0f),
                sends.get(0).change());
    }

    @Test
    void anExpiringOutcomeCarriesItsExpiry() {
        FakeMemory memory = new FakeMemory();
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, true);
        memory.put(Scope.PLAYER, "$patherAgreement", true, 365f);
        assertEquals(365f, sync.poll(T0 + STEP, true).get(0).change().expireDays());
    }

    @Test
    void aRunningMissionsKeysAreHeldUntilItEnds() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.GLOBAL, "$bfin_saidNotNow", true, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        assertEquals(1, sync.poll(T0, true).size(), "a choice made before the mission is shared");

        // The mission starts: its working state appears under the prefix.
        memory.put(Scope.GLOBAL, "$bffi_ref", new Object(), 0f);
        memory.put(Scope.GLOBAL, "$bffi_inProgress", true, 0f);
        memory.put(Scope.GLOBAL, "$bffi_intendToRaid", true, 0f);
        memory.put(Scope.GLOBAL, "$bffi_tempStep", true, 0f);
        memory.remove(Scope.GLOBAL, "$bfin_saidNotNow");
        assertTrue(sync.poll(T0 + STEP, true).isEmpty(),
                "nothing of a running mission is sent, and nothing is taken back");

        // It ends: vanilla rolls back its working state; the outcome stays.
        memory.remove(Scope.GLOBAL, "$bffi_ref");
        memory.remove(Scope.GLOBAL, "$bffi_inProgress");
        memory.remove(Scope.GLOBAL, "$bffi_tempStep");
        memory.put(Scope.GLOBAL, "$bffi_completed", true, 0f);
        List<Send> sends = sync.poll(T0 + 2 * STEP, true);
        Map<String, String> sent = new HashMap<>();
        for (Send send : sends) {
            sent.put(send.change().key(), send.change().next());
        }
        assertEquals(Map.of("$bffi_intendToRaid", "b:true", "$bffi_completed", "b:true",
                "$bfin_saidNotNow", "-"), sent);
    }

    // ---- Receive -------------------------------------------------------------------------------

    @Test
    void theGuestAppliesEveryHostValueOnce() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.PLAYER, "$isLeagueMember", false, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, false);
        Change join = new Change(Scope.PLAYER, "$isLeagueMember", "-", "b:true", 0f);

        assertEquals(Decision.APPLIED, sync.receive(join, false), "the host decides, whatever prev says");
        assertEquals(true, memory.get(Scope.PLAYER, "$isLeagueMember"));
        assertEquals(1, memory.writes);
        assertEquals(Decision.ALREADY, sync.receive(join, false));
        assertEquals(1, memory.writes, "a repeat writes nothing");
        assertTrue(sync.poll(T0 + STEP, false).isEmpty(), "and the partner's value is not sent back");
    }

    @Test
    void theHostTakesAGuestChangeOnlyFromTheValueItHolds() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.PLAYER, "$kantaBluffs", 1, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);

        assertEquals(Decision.APPLIED, sync.receive(
                new Change(Scope.PLAYER, "$kantaBluffs", "i:1", "i:2", 0f), true));
        assertEquals(2, memory.get(Scope.PLAYER, "$kantaBluffs"));

        Change stale = new Change(Scope.PLAYER, "$kantaBluffs", "i:0", "i:1", 0f);
        assertEquals(Decision.CONFLICT, sync.receive(stale, true));
        assertEquals(2, memory.get(Scope.PLAYER, "$kantaBluffs"), "the host's value stands");
        Change answer = sync.answer(stale);
        assertEquals("i:2", answer.next());
        assertEquals("i:1", answer.prev());
    }

    @Test
    void aGuestBaselineFillsWhatTheHostLacksAndNeverOverwritesWhatItHas() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.GLOBAL, "$gaveHamatsuToKanta", true, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        assertEquals(Decision.APPLIED, sync.receive(
                new Change(Scope.GLOBAL, "$didKantasDenIntro", "-", "b:true", 0f), true));
        assertEquals(Decision.ALREADY, sync.receive(
                new Change(Scope.GLOBAL, "$gaveHamatsuToKanta", "-", "b:true", 0f), true));
        assertEquals(Decision.CONFLICT, sync.receive(
                new Change(Scope.GLOBAL, "$gaveHamatsuToKanta", "-", "b:false", 0f), true));
    }

    @Test
    void notAllowedKeysAreRefusedOnEitherSide() {
        FakeMemory memory = new FakeMemory();
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        for (boolean host : new boolean[]{true, false}) {
            assertEquals(Decision.REFUSED, sync.receive(
                    new Change(Scope.PLAYER, "$metKanta", "-", "b:true", 0f), host));
            assertEquals(Decision.REFUSED, sync.receive(
                    new Change(Scope.GLOBAL, "$pk_ref", "-", "s:x", 0f), host));
            assertEquals(Decision.REFUSED, sync.receive(null, host));
        }
        assertEquals(0, memory.writes);
    }

    @Test
    void aPartnersOutcomeWaitsWhileTheSameMissionRunsHere() {
        // Writing a finished partner's $pk_completed into a running copy would complete it again and
        // pay twice.
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.GLOBAL, "$pk_ref", new Object(), 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, false);
        Change done = new Change(Scope.GLOBAL, "$pk_completed", "-", "b:true", 0f);

        assertEquals(Decision.PARKED, sync.receive(done, false));
        assertNull(memory.get(Scope.GLOBAL, "$pk_completed"));
        assertEquals(1, sync.parkedCount());
        assertTrue(sync.poll(T0 + STEP, false).isEmpty());
        assertNull(memory.get(Scope.GLOBAL, "$pk_completed"), "still running");

        memory.remove(Scope.GLOBAL, "$pk_ref");
        assertTrue(sync.poll(T0 + 2 * STEP, false).isEmpty(), "applied, and not echoed");
        assertEquals(true, memory.get(Scope.GLOBAL, "$pk_completed"));
        assertEquals(0, sync.parkedCount());
    }

    @Test
    void aParkedGuestValueTheHostNoLongerMatchesIsAnsweredWhenTheMissionEnds() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.GLOBAL, "$sdtu_ref", new Object(), 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, true);
        assertEquals(Decision.PARKED, sync.receive(
                new Change(Scope.GLOBAL, "$sdtu_enragedCaden", "-", "b:true", 0f), true));

        // The host's own run ends with the other answer.
        memory.remove(Scope.GLOBAL, "$sdtu_ref");
        memory.put(Scope.GLOBAL, "$sdtu_enragedCaden", false, 0f);
        List<Send> sends = sync.poll(T0 + STEP, true);
        assertEquals(1, sends.size(), sends.toString());
        assertTrue(sends.get(0).force(), "the host's answer");
        assertEquals("b:false", sends.get(0).change().next());
        assertEquals(false, memory.get(Scope.GLOBAL, "$sdtu_enragedCaden"));
    }

    @Test
    void aHostValueThatCrossesAnUnreportedGuestChangeDoesNotUndoIt() {
        // #20: the host's baseline still carries the value the guest changed from.
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.PLAYER, "$kantaProtection", false, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, false);
        memory.put(Scope.PLAYER, "$kantaProtection", true, 0f);

        assertEquals(Decision.LOCAL_PENDING, sync.receive(
                new Change(Scope.PLAYER, "$kantaProtection", "-", "b:false", 0f), false));
        assertEquals(true, memory.get(Scope.PLAYER, "$kantaProtection"), "the guest's change stands");
        assertEquals(0, memory.writes);
        List<Send> sends = sync.poll(T0 + STEP, false);
        assertEquals(List.of(new Send(new Change(Scope.PLAYER, "$kantaProtection", "b:false", "b:true", 0f),
                false)), sends, "and is reported for the host to decide");
    }

    @Test
    void aHostValueThatDiffersFromBothStillWinsOverAnUnreportedGuestChange() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.PLAYER, "$kantaBluffs", 1, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, false);
        memory.put(Scope.PLAYER, "$kantaBluffs", 2, 0f);

        assertEquals(Decision.APPLIED, sync.receive(
                new Change(Scope.PLAYER, "$kantaBluffs", "i:1", "i:3", 0f), false));
        assertEquals(3, memory.get(Scope.PLAYER, "$kantaBluffs"));
        assertTrue(sync.poll(T0 + STEP, false).isEmpty());
    }

    @Test
    void aGuestChoiceMadeWhileTheLinkWasDownSurvivesTheHostsResume() {
        // #20: neither side polls while the link is down (the replicator's guard); on the resume the
        // host resets and its baseline reaches the guest before the guest's next poll.
        Pair pair = new Pair();
        pair.hostMemory.put(Scope.PLAYER, "$kantaProtection", false, 0f);
        pair.guestMemory.put(Scope.PLAYER, "$kantaProtection", false, 0f);
        pair.run(3);
        // The guest gains and loses it once while connected, so its ledger's last word on the key
        // is its own change and the host's baseline below is not absorbed there.
        pair.guestMemory.put(Scope.PLAYER, "$kantaProtection", true, 0f);
        pair.run(3);
        pair.guestMemory.put(Scope.PLAYER, "$kantaProtection", false, 0f);
        pair.run(3);
        assertEquals(false, pair.hostMemory.get(Scope.PLAYER, "$kantaProtection"));

        pair.guestMemory.put(Scope.PLAYER, "$kantaProtection", true, 0f);
        pair.now += 10 * STEP;
        pair.host.reset();
        pair.emit(pair.host.poll(pair.now, true), pair.hostLedger, pair.toGuest, "host");
        pair.deliver();
        pair.run(3);

        assertEquals(true, pair.guestMemory.get(Scope.PLAYER, "$kantaProtection"));
        assertEquals(true, pair.hostMemory.get(Scope.PLAYER, "$kantaProtection"));
    }

    @Test
    void aParkedGuestValueOutlivesTheHostsResumeRearm() {
        // #62: the guest's sync is not reset on a resume and never reports the value again.
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.GLOBAL, "$pk_ref", new Object(), 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, true);
        assertEquals(Decision.PARKED, sync.receive(
                new Change(Scope.GLOBAL, "$pk_completed", "-", "b:true", 0f), true));

        sync.rearm();
        assertEquals(1, sync.parkedCount());
        memory.remove(Scope.GLOBAL, "$pk_ref");
        sync.poll(T0 + STEP, true);
        assertEquals(true, memory.get(Scope.GLOBAL, "$pk_completed"), "applied once the mission ends here");
        assertEquals(1, memory.writes);
        assertEquals(0, sync.parkedCount());
    }

    @Test
    void aSessionResetStillDropsParkedValues() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.GLOBAL, "$pk_ref", new Object(), 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, true);
        sync.receive(new Change(Scope.GLOBAL, "$pk_completed", "-", "b:true", 0f), true);
        sync.reset();
        assertEquals(0, sync.parkedCount());
    }

    @Test
    void resetSendsAFreshBaseline() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.PLAYER, "$isLeagueMember", true, 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        assertEquals(1, sync.poll(T0, true).size());
        sync.reset();
        assertEquals(1, sync.poll(T0 + 1, true).size(), "not throttled after a reset");
    }

    // ---- Host and guest together ---------------------------------------------------------------

    @Test
    void aGuestsQuestOutcomeReachesTheHostAndIsWrittenOnceOnEach() {
        Pair pair = new Pair();
        pair.guestMemory.put(Scope.GLOBAL, "$lpp_completed", true, 0f);
        pair.guestMemory.put(Scope.PLAYER, "$kantaProtection", true, 0f);
        pair.run(3);

        assertEquals(true, pair.hostMemory.get(Scope.GLOBAL, "$lpp_completed"));
        assertEquals(true, pair.hostMemory.get(Scope.PLAYER, "$kantaProtection"));
        assertEquals(2, pair.hostMemory.writes);
        assertEquals(0, pair.guestMemory.writes, "the host's echo writes nothing on the guest");

        // Later the host loses the protection; the guest follows, once.
        pair.hostMemory.remove(Scope.PLAYER, "$kantaProtection");
        pair.run(3);
        assertNull(pair.guestMemory.get(Scope.PLAYER, "$kantaProtection"));
        assertEquals(1, pair.guestMemory.writes);
        assertEquals(pair.hostMemory.shared(), pair.guestMemory.shared());
    }

    @Test
    void whenBothGamesHoldDifferentValuesTheHostsWins() {
        Pair pair = new Pair();
        pair.hostMemory.put(Scope.GLOBAL, "$jethroName", "Jethro", 0f);
        pair.guestMemory.put(Scope.GLOBAL, "$jethroName", "Jeff", 0f);
        pair.hostMemory.put(Scope.GLOBAL, "$sdtu_completed", true, 0f);
        pair.guestMemory.put(Scope.GLOBAL, "$gaFC_completed", true, 0f);
        pair.run(4);

        assertEquals("Jethro", pair.guestMemory.get(Scope.GLOBAL, "$jethroName"));
        assertEquals("Jethro", pair.hostMemory.get(Scope.GLOBAL, "$jethroName"));
        assertEquals(pair.hostMemory.shared(), pair.guestMemory.shared(), "the union, settled");
        int hostWrites = pair.hostMemory.writes;
        int guestWrites = pair.guestMemory.writes;
        pair.run(4);
        assertEquals(hostWrites, pair.hostMemory.writes, "settled: no further writes");
        assertEquals(guestWrites, pair.guestMemory.writes);
    }

    @Test
    void personalRecordsStayApart() {
        Pair pair = new Pair();
        pair.guestMemory.put(Scope.PLAYER, "$metKanta", true, 0f);
        pair.guestMemory.put(Scope.PLAYER, "$ethosCynical", true, 0f);
        pair.run(3);
        assertNull(pair.hostMemory.get(Scope.PLAYER, "$metKanta"));
        assertNull(pair.hostMemory.get(Scope.PLAYER, "$ethosCynical"));
    }

    // ---- #43: market and person memory ------------------------------------------------------

    @Test
    void aMarketsAndAPersonsStoryKeysArePolledLikeSectorKeys() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.MARKET, "chicomoztoc:$affk_bombardedColony", true, 180f);
        memory.put(Scope.MARKET, "chicomoztoc:$tradeDisrupted", true, 0f);
        memory.put(Scope.PERSON, "baird:$gaKA_toldAboutGargoyle", true, 0f);
        memory.put(Scope.PERSON, "baird:$affk_ref", new Object(), 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);

        List<Send> sends = sync.poll(T0, true);

        assertEquals(2, sends.size(), sends.toString());
        assertTrue(sends.stream().anyMatch(s -> s.change().entityId()
                .equals("coop:story:m:chicomoztoc:$affk_bombardedColony")
                && s.change().expireDays() == 180f));
        assertTrue(sends.stream().anyMatch(s -> s.change().entityId()
                .equals("coop:story:q:baird:$gaKA_toldAboutGargoyle")));
    }

    @Test
    void aRunningMissionFreezesItsMarketKeysToo() {
        FakeMemory memory = new FakeMemory();
        memory.put(Scope.GLOBAL, "$affk_ref", new Object(), 0f);
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, true);
        memory.put(Scope.MARKET, "chicomoztoc:$affk_target", true, 0f);
        assertTrue(sync.poll(T0 + STEP, true).isEmpty(), "running here: not sent");

        Change partner = new Change(Scope.MARKET, "chicomoztoc:$affk_completed", "-", "b:true", 0f);
        assertEquals(Decision.PARKED, sync.receive(partner, true));
        memory.remove(Scope.GLOBAL, "$affk_ref");
        memory.remove(Scope.MARKET, "chicomoztoc:$affk_target");
        sync.poll(T0 + 2 * STEP, true);
        assertEquals(true, memory.get(Scope.MARKET, "chicomoztoc:$affk_completed"), "applied once it ended");
    }

    @Test
    void aChangeForAMarketThisGameLacksIsRefusedAndNeverAnsweredAbsent() {
        FakeMemory memory = new FakeMemory();
        memory.missingHolders.add("guest_colony");
        CoopStoryOutcomeSync sync = new CoopStoryOutcomeSync(memory);
        sync.poll(T0, true);

        assertEquals(Decision.REFUSED, sync.receive(
                new Change(Scope.MARKET, "guest_colony:$affk_completed", "b:false", "b:true", 0f), true));
        assertEquals(0, memory.writes);
        assertTrue(sync.poll(T0 + STEP, true).isEmpty(), "nothing recorded, so no 'gone' is sent back");
    }

    @Test
    void aMarketOutcomeReachesThePartnerOnce() {
        Pair pair = new Pair();
        pair.run(1);
        pair.guestMemory.put(Scope.MARKET, "chicomoztoc:$affk_bombardedColony", true, 180f);
        pair.run(3);

        assertEquals(true, pair.hostMemory.get(Scope.MARKET, "chicomoztoc:$affk_bombardedColony"));
        assertEquals(1, pair.hostMemory.writes);
        assertEquals(0, pair.guestMemory.writes, "no echo back to the guest");
        assertEquals(pair.hostMemory.shared(), pair.guestMemory.shared());
    }

    /**
     * Two games wired the way the replicator wires them: each poll's sends go through the sender's
     * ledger (forced ones past it), the host decides a guest change before its ledger and answers a
     * conflict, and an applied guest change is rebroadcast.
     */
    private static final class Pair {
        final FakeMemory hostMemory = new FakeMemory();
        final FakeMemory guestMemory = new FakeMemory();
        final CoopStoryOutcomeSync host = new CoopStoryOutcomeSync(hostMemory);
        final CoopStoryOutcomeSync guest = new CoopStoryOutcomeSync(guestMemory);
        final CoopWorldDelta.Ledger hostLedger = new CoopWorldDelta.Ledger();
        final CoopWorldDelta.Ledger guestLedger = new CoopWorldDelta.Ledger();
        final List<CoopWorldDelta> toHost = new ArrayList<>();
        final List<CoopWorldDelta> toGuest = new ArrayList<>();
        long now = T0;

        void run(int rounds) {
            for (int i = 0; i < rounds; i++) {
                emit(host.poll(now, true), hostLedger, toGuest, "host");
                emit(guest.poll(now, false), guestLedger, toHost, "guest");
                deliver();
                now += STEP;
            }
        }

        void emit(List<Send> sends, CoopWorldDelta.Ledger ledger, List<CoopWorldDelta> out,
                          String who) {
            for (Send send : sends) {
                CoopWorldDelta delta = delta(send.change(), who);
                if (ledger.apply(delta) || send.force()) {
                    out.add(delta);
                }
            }
        }

        void deliver() {
            while (!toHost.isEmpty() || !toGuest.isEmpty()) {
                List<CoopWorldDelta> hostInbox = new ArrayList<>(toHost);
                toHost.clear();
                for (CoopWorldDelta delta : hostInbox) {
                    Change change = Change.decode(delta.entityId(), delta.newStateJson());
                    Decision decision = host.receive(change, true);
                    if (decision == Decision.CONFLICT) {
                        CoopWorldDelta answer = delta(host.answer(change), "host");
                        hostLedger.apply(answer);
                        toGuest.add(answer);
                        continue;
                    }
                    if (decision != Decision.APPLIED && decision != Decision.ALREADY) {
                        continue;
                    }
                    if (hostLedger.apply(delta) && decision == Decision.APPLIED) {
                        toGuest.add(delta);
                    }
                }
                List<CoopWorldDelta> guestInbox = new ArrayList<>(toGuest);
                toGuest.clear();
                for (CoopWorldDelta delta : guestInbox) {
                    if (guestLedger.apply(delta)) {
                        guest.receive(Change.decode(delta.entityId(), delta.newStateJson()), false);
                    }
                }
            }
        }

        private static CoopWorldDelta delta(Change change, String who) {
            return new CoopWorldDelta(change.entityId(), CoopWorldDelta.Kind.STORY_FLAG, false,
                    change.payload(), who);
        }
    }

    /** Two memories with expiries. The sync's writes go through the engine and are counted. */
    static final class FakeMemory implements CoopStoryOutcomeSync.Engine {
        final Map<Scope, Map<String, Object>> values = new EnumMap<>(Scope.class);
        final Map<String, Float> expiries = new HashMap<>();
        /** Market and person ids this game does not have (#43). */
        final java.util.Set<String> missingHolders = new java.util.HashSet<>();
        int writes;

        FakeMemory() {
            for (Scope scope : Scope.values()) {
                values.put(scope, new LinkedHashMap<>());
            }
        }

        /** The game's own write (a rule or a quest script), not counted. */
        void put(Scope scope, String key, Object value, float expireDays) {
            values.get(scope).put(key, value);
            if (expireDays > 0f) {
                expiries.put(scope + key, expireDays);
            }
        }

        /** The game's own unset, not counted. */
        void remove(Scope scope, String key) {
            values.get(scope).remove(key);
            expiries.remove(scope + key);
        }

        /** Every shared value, for comparing two games. */
        Map<String, Object> shared() {
            Map<String, Object> out = new HashMap<>();
            for (Scope scope : Scope.values()) {
                values.get(scope).forEach((key, value) -> {
                    if (CoopStoryOutcomes.allowed(scope, key)) {
                        out.put(scope + key, value);
                    }
                });
            }
            return out;
        }

        @Override
        public Collection<String> keys(Scope scope) {
            return values.get(scope).keySet();
        }

        @Override
        public Object get(Scope scope, String key) {
            return values.get(scope).get(key);
        }

        @Override
        public float expire(Scope scope, String key) {
            return expiries.getOrDefault(scope + key, -1f);
        }

        @Override
        public void set(Scope scope, String key, Object value, float expireDays) {
            put(scope, key, value, expireDays);
            writes++;
        }

        @Override
        public void unset(Scope scope, String key) {
            remove(scope, key);
            writes++;
        }

        @Override
        public boolean holds(Scope scope, String key) {
            return !scope.held() || !missingHolders.contains(CoopStoryOutcomes.holderId(key));
        }
    }
}
