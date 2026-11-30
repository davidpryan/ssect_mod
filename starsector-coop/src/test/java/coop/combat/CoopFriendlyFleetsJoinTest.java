package coop.combat;

import coop.config.CoopOptionsRegistry;
import coop.fleet.CoopFleetSnapshot;
import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #51 ({@code coop.friendlyFleetsJoinGuestBattles}): the posture rule that decides which
 * friendly mirrors the guest's battle may pull in, the ally losses applied once on the host, and the
 * host's hold on the real fleets.
 */
class CoopFriendlyFleetsJoinTest {

    // ---- the option -----------------------------------------------------------------------------

    @Test
    void theOptionIsRegisteredAsAHostRuleThatDefaultsOff() {
        CoopOptionsRegistry.Option option =
                CoopOptionsRegistry.require(CoopOptionsRegistry.FRIENDLY_FLEETS_JOIN_GUEST_BATTLES);
        assertEquals("false", option.defaultValue(), "off until its in-game checks pass");
        assertEquals(CoopOptionsRegistry.Tier.POLICY, option.tier());
        assertFalse(coop.config.CoopArchonMode.COVERED_ORDER.contains(option.key()),
                "experimental: Archon mode must not switch it on");
    }

    // ---- guest posture ----------------------------------------------------------------------------

    private static CoopGuestBattleAllies.MirrorFacts friendlyInRange() {
        return new CoopGuestBattleAllies.MirrorFacts(true, 100f, 400f, false, false, 3, false, false);
    }

    @Test
    void aFriendlyMirrorInRangeMayJoinOnlyWithTheOptionOn() {
        assertTrue(CoopGuestBattleAllies.mayJoin(true, false, friendlyInRange()));
        assertFalse(CoopGuestBattleAllies.mayJoin(false, false, friendlyInRange()));
    }

    @Test
    void hostileStationEmptyFarOrBusyMirrorsStayShut() {
        assertFalse(CoopGuestBattleAllies.mayJoin(true, false,
                new CoopGuestBattleAllies.MirrorFacts(true, 100f, 400f, true, false, 3, false, false)),
                "hostile to the player");
        assertFalse(CoopGuestBattleAllies.mayJoin(true, false,
                new CoopGuestBattleAllies.MirrorFacts(true, 100f, 400f, false, true, 3, false, false)),
                "a station");
        assertFalse(CoopGuestBattleAllies.mayJoin(true, false,
                new CoopGuestBattleAllies.MirrorFacts(true, 100f, 400f, false, false, 0, false, false)),
                "no ships");
        assertFalse(CoopGuestBattleAllies.mayJoin(true, false,
                new CoopGuestBattleAllies.MirrorFacts(true, 401f, 400f, false, false, 3, false, false)),
                "out of range");
        assertFalse(CoopGuestBattleAllies.mayJoin(true, false,
                new CoopGuestBattleAllies.MirrorFacts(false, 100f, 400f, false, false, 3, false, false)),
                "another location");
        assertFalse(CoopGuestBattleAllies.mayJoin(true, false,
                new CoopGuestBattleAllies.MirrorFacts(true, 100f, 400f, false, false, 3, true, false)),
                "in a battle of its own");
    }

    @Test
    void inABattleOnlyTheMirrorsAlreadyOnThePlayersSideStayOpen() {
        assertTrue(CoopGuestBattleAllies.mayJoin(true, true,
                new CoopGuestBattleAllies.MirrorFacts(true, 100f, 400f, false, false, 3, true, true)));
        assertFalse(CoopGuestBattleAllies.mayJoin(true, true, friendlyInRange()),
                "nobody new is opened while the battle runs");
        assertFalse(CoopGuestBattleAllies.mayJoin(false, true,
                new CoopGuestBattleAllies.MirrorFacts(true, 100f, 400f, false, false, 3, true, true)));
    }

    @Test
    void theOptionOffClosesNothingWhenNothingWasOpened() {
        CoopGuestBattleAllies allies = new CoopGuestBattleAllies();
        allies.tick(null, false, 0L);
        assertEquals(0, allies.openCountForTest());
        assertTrue(allies.battleAllyIds().isEmpty());
    }

    // ---- battle bridge helpers --------------------------------------------------------------------

    @Test
    void allyLossesHaveTheirOwnLedgerIdAndTheFreezeCoversBothSides() {
        assertEquals("s-12#allies", CoopBattleBridge.allyLedgerId("s-12"));
        assertEquals(List.of("e1", "a1", "a2"),
                CoopBattleBridge.union(List.of("e1", "a1"), List.of("a1", "a2")));
        assertEquals(List.of("e1"), CoopBattleBridge.union(List.of("e1"), List.of()));
        assertTrue(CoopBattleBridge.allyIdsOf(null, List.of()).isEmpty());
    }

    // ---- wire fields ------------------------------------------------------------------------------

    @Test
    void battleBeginCarriesAlliesOnlyWhenThereAreAny() {
        CoopMessages.Message plain = CoopMessages.battleBegin("s", 1L, 0L, "b1", "p", "loc", "enemy",
                "e1", CoopMessages.BattleKind.PLAYER);
        assertFalse(plain.payloadJson().contains("allyFleetIds"), "no new field without allies");
        assertEquals("", CoopMessages.payload(plain).optionalString("allyFleetIds", ""));

        CoopMessages.Message withAllies = CoopMessages.battleBegin("s", 1L, 0L, "b1", "p", "loc",
                "enemy", "e1", CoopMessages.BattleKind.PLAYER, "a1,a2");
        assertEquals("a1,a2", CoopMessages.payload(withAllies).optionalString("allyFleetIds", ""));
        assertEquals(List.of("a1", "a2"), CoopBattleBridge.splitIds(
                CoopMessages.payload(withAllies).optionalString("allyFleetIds", "")));
        assertEquals("e1", CoopMessages.payload(withAllies).requiredString("npcFleetIds"));
    }

    @Test
    void battleResultCarriesAllyLossesApartFromTheEnemyBody() {
        CoopBattleResult enemies = result("b1", List.of("e1"), List.of());
        CoopBattleResult allies = result(CoopBattleBridge.allyLedgerId("b1"), List.of("a1"),
                List.of(survivor("a2", member("wolf", 0.5f, 0.4f))));
        CoopMessages.Message message = CoopMessages.battleResult("s", 1L, 0L, "b1", "p", "WIN", 4,
                enemies.encodeBody(), allies.encodeBody());
        CoopMessages.Payload payload = CoopMessages.payload(message);

        CoopBattleResult enemyBack = CoopBattleResult.decode("b1", "p", "WIN", 4,
                payload.requiredString("body"));
        CoopBattleResult allyBack = CoopBattleResult.decode(CoopBattleBridge.allyLedgerId("b1"), "p",
                "WIN", 4, payload.optionalString("allyBody", ""));

        assertEquals(List.of("e1"), enemyBack.involvedFleetIds(),
                "the bounty and mission credit read only this body: no friendly fleet in it");
        assertEquals(List.of("a1", "a2"), allyBack.involvedFleetIds());
        assertEquals(0.4f, allyBack.survivingFleets().get(0).members().get(0).hullFraction());

        CoopMessages.Message plain = CoopMessages.battleResult("s", 1L, 0L, "b1", "p", "WIN", 4,
                enemies.encodeBody());
        assertFalse(plain.payloadJson().contains("allyBody"));
    }

    // ---- host: ally losses apply once ------------------------------------------------------------

    @Test
    void allyLossesApplyOnceEvenWhenTheWholeResultIsResent() {
        RosterFleets fleets = new RosterFleets();
        fleets.roster("e1", "lasher");
        fleets.roster("a1", "hound");
        fleets.roster("a2", "wolf", "wolf", "lasher");
        CoopBattleResultReconciler reconciler = new CoopBattleResultReconciler(fleets);
        CoopBattleResult enemies = result("b1", List.of("e1"), List.of());
        CoopBattleResult allies = result(CoopBattleBridge.allyLedgerId("b1"), List.of("a1"),
                List.of(survivor("a2", member("wolf", 0.5f, 0.4f))));

        assertTrue(reconciler.apply(enemies));
        assertTrue(reconciler.apply(allies), "a separate ledger entry, not swallowed as the same battle");
        assertFalse(reconciler.apply(enemies), "resent");
        assertFalse(reconciler.apply(allies), "resent");

        assertEquals(List.of("e1", "a1"), fleets.despawned, "each destroyed fleet despawned once");
        assertEquals(List.of("wolf"), fleets.ships("a2"), "one wolf and the lasher lost, once");
        assertEquals(1, fleets.rosterWrites.get("a2"));
    }

    @Test
    void aRetryAfterARefusedAllyDespawnNeverRemovesAShipTwice() {
        RosterFleets fleets = new RosterFleets();
        fleets.roster("a1", "hound");
        fleets.roster("a2", "wolf", "wolf");
        fleets.failDespawnOnce.add("a1");
        CoopBattleResultReconciler reconciler = new CoopBattleResultReconciler(fleets);
        CoopBattleResult allies = result(CoopBattleBridge.allyLedgerId("b1"), List.of("a1"),
                List.of(survivor("a2", member("wolf", 1f, 1f))));

        assertFalse(reconciler.apply(allies), "the refused despawn fails the apply");
        assertTrue(reconciler.apply(allies), "the resend is let through");

        assertEquals(List.of("a1"), fleets.despawned);
        assertEquals(List.of("wolf"), fleets.ships("a2"),
                "the survivor list is applied against the current roster: still one wolf");
    }

    @Test
    void aShipTheHostAlreadyLostIsNotBroughtBackByTheGuestsSurvivorList() {
        RosterFleets fleets = new RosterFleets();
        fleets.roster("a2", "wolf");
        CoopBattleResultReconciler reconciler = new CoopBattleResultReconciler(fleets);

        reconciler.apply(result(CoopBattleBridge.allyLedgerId("b1"), List.of(),
                List.of(survivor("a2", member("wolf", 1f, 1f), member("lasher", 1f, 1f)))));

        assertEquals(List.of("wolf"), fleets.ships("a2"));
    }

    // ---- host: the hold ---------------------------------------------------------------------------

    @Test
    void theHoldCapturesOnceAtBeginPinsEveryFrameAndReleasesOnTheResult() {
        RecordingPinner pinner = new RecordingPinner();
        CoopPartnerBattleAllyHold hold = new CoopPartnerBattleAllyHold(pinner);

        hold.begin("b1", List.of("a1", "a2", "a1", ""), 0L);
        hold.begin("b1", List.of("a3"), 10L);
        hold.tick(20L);
        hold.tick(30L);

        assertEquals(List.of("capture a1", "capture a2", "pin a1", "pin a2", "pin a1", "pin a2"),
                pinner.calls, "a repeated BATTLE_BEGIN is ignored, blanks and duplicates dropped");

        pinner.calls.clear();
        assertEquals(List.of("a1", "a2"), hold.release("b1", "result"));
        assertEquals(List.of("release a1", "release a2"), pinner.calls);
        assertTrue(hold.heldIds().isEmpty());
        assertTrue(hold.release("b1", "result").isEmpty(), "released once");
        hold.tick(40L);
        assertEquals(2, pinner.calls.size(), "nothing pinned after release");
    }

    @Test
    void theHoldEndsOnItsOwnWhenNoResultComesAfterTheBattleEnded() {
        RecordingPinner pinner = new RecordingPinner();
        CoopPartnerBattleAllyHold hold = new CoopPartnerBattleAllyHold(pinner);
        hold.begin("b1", List.of("a1"), 0L);
        hold.tick(CoopPartnerBattleAllyHold.AFTER_END_CAP_MILLIS * 2);
        assertEquals(List.of("a1"), new ArrayList<>(hold.heldIds()),
                "a long battle is not capped by the after-end rule");

        hold.noteEnded("b1", 1_000L);
        hold.noteEnded("b1", 50_000L);
        hold.tick(1_000L + CoopPartnerBattleAllyHold.AFTER_END_CAP_MILLIS - 1);
        assertEquals(1, hold.heldIds().size());
        hold.tick(1_000L + CoopPartnerBattleAllyHold.AFTER_END_CAP_MILLIS);
        assertTrue(hold.heldIds().isEmpty(), "the first end starts the cap");
        assertTrue(pinner.calls.contains("release a1"));
    }

    @Test
    void theHoldHasATotalCapAndASessionEnd() {
        RecordingPinner pinner = new RecordingPinner();
        CoopPartnerBattleAllyHold hold = new CoopPartnerBattleAllyHold(pinner);
        hold.begin("b1", List.of("a1"), 0L);
        hold.tick(CoopPartnerBattleAllyHold.TOTAL_CAP_MILLIS);
        assertTrue(hold.heldIds().isEmpty());

        hold.begin("b2", List.of("a2"), 0L);
        hold.releaseAll("session ended");
        assertTrue(hold.heldIds().isEmpty());
        assertFalse(hold.holds("b2"));
        assertEquals("release a2", pinner.calls.get(pinner.calls.size() - 1));
    }

    @Test
    void aNewerBattleTakesAFleetOverAndTheOlderReleaseLeavesItHeld() {
        RecordingPinner pinner = new RecordingPinner();
        CoopPartnerBattleAllyHold hold = new CoopPartnerBattleAllyHold(pinner);
        hold.begin("b1", List.of("a1", "a2"), 0L);
        hold.begin("b2", List.of("a2"), 10L);

        assertEquals(List.of("a1"), hold.release("b1", "result"));
        assertEquals(List.of("a2"), new ArrayList<>(hold.heldIds()));
        assertFalse(pinner.calls.contains("release a2"));
        assertEquals(1, pinner.calls.stream().filter("capture a2"::equals).count(),
                "not captured again: its spot is where the first battle found it");

        assertEquals(List.of("a2"), hold.release("b2", "result"));
        assertTrue(hold.heldIds().isEmpty());
    }

    // ---- fixtures ---------------------------------------------------------------------------------

    private static CoopBattleResult result(String battleId, List<String> destroyed,
                                           List<CoopBattleResult.SurvivingFleet> survivors) {
        return new CoopBattleResult(battleId, "player-guest", "WIN", 4, destroyed, survivors);
    }

    private static CoopBattleResult.SurvivingFleet survivor(String id, CoopFleetSnapshot.Member... members) {
        return new CoopBattleResult.SurvivingFleet(id, List.of(members));
    }

    private static CoopFleetSnapshot.Member member(String hullId, float cr, float hull) {
        return new CoopFleetSnapshot.Member(hullId + "-id", hullId, hullId + "_v", "", "", cr, hull);
    }

    private static final class RecordingPinner implements CoopPartnerBattleAllyHold.Pinner {
        final List<String> calls = new ArrayList<>();

        @Override
        public void capture(String coopFleetId) {
            calls.add("capture " + coopFleetId);
        }

        @Override
        public void pin(String coopFleetId) {
            calls.add("pin " + coopFleetId);
        }

        @Override
        public void release(String coopFleetId) {
            calls.add("release " + coopFleetId);
        }
    }

    /**
     * The host's fleets with real rosters, reduced the way {@code EngineFleets.applySurvivingRoster}
     * reduces them: to the variant multiset the survivors name, never adding a ship.
     */
    private static final class RosterFleets implements CoopBattleResultReconciler.AuthoritativeFleets {
        private final Map<String, List<String>> rosters = new LinkedHashMap<>();
        final List<String> despawned = new ArrayList<>();
        final Map<String, Integer> rosterWrites = new LinkedHashMap<>();
        final java.util.Set<String> failDespawnOnce = new java.util.HashSet<>();

        void roster(String id, String... hulls) {
            rosters.put(id, new ArrayList<>(List.of(hulls)));
        }

        List<String> ships(String id) {
            return rosters.get(id);
        }

        @Override
        public boolean exists(String coopFleetId) {
            return rosters.containsKey(coopFleetId);
        }

        @Override
        public boolean despawn(String coopFleetId) {
            if (failDespawnOnce.remove(coopFleetId)) {
                return false;
            }
            rosters.remove(coopFleetId);
            despawned.add(coopFleetId);
            return true;
        }

        @Override
        public boolean applySurvivingRoster(String coopFleetId, List<CoopFleetSnapshot.Member> survivors) {
            List<String> wanted = new ArrayList<>();
            for (CoopFleetSnapshot.Member m : survivors) {
                wanted.add(m.hullId());
            }
            List<String> kept = new ArrayList<>();
            for (String hull : rosters.get(coopFleetId)) {
                if (wanted.remove(hull)) {
                    kept.add(hull);
                }
            }
            rosters.put(coopFleetId, kept);
            rosterWrites.merge(coopFleetId, 1, Integer::sum);
            return true;
        }

        @Override
        public void rebroadcastSet() {
        }

        @Override
        public void restartEngageCooldown(String coopFleetId) {
        }
    }
}
