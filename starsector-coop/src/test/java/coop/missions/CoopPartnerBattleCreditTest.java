package coop.missions;

import coop.combat.CoopBattleResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track, shared missions: the host credits the partner's battle to its missions in one fixed
 * order, at most once, and pays exactly once.
 */
class CoopPartnerBattleCreditTest {

    static CoopBattleResult result(String battleId, String outcome) {
        return new CoopBattleResult(battleId, "guest-1", outcome, 3, List.of("fleet_bounty"), List.of());
    }

    /** Records the order of the engine work; a listener "pays" {@code payout} when told. */
    static final class FakeField implements CoopPartnerBattleCredit.Battlefield {
        final List<String> calls = new ArrayList<>();
        long wallet = 10_000L;
        long payout;
        long basePayout;
        boolean prepared = true;
        boolean throwOnNotify;
        Boolean wonSeen;

        @Override
        public long credits() {
            calls.add("credits");
            return wallet;
        }

        @Override
        public boolean prepare(CoopBattleResult result) {
            calls.add("prepare");
            return prepared;
        }

        @Override
        public List<Object> notifyListeners(CoopBattleResult result, boolean partnerWon) {
            calls.add("notify");
            wonSeen = partnerWon;
            if (throwOnNotify) {
                throw new IllegalStateException("a listener blew up");
            }
            wallet += payout;
            return List.of("system bounty", "contact bounty");
        }

        @Override
        public int settle(List<Object> notified) {
            calls.add("settle " + notified.size());
            return 1;
        }

        @Override
        public int despawnDestroyed(CoopBattleResult result) {
            calls.add("despawn");
            // A base pays its bounty from the despawn.
            wallet += basePayout;
            return 1;
        }
    }

    static final class Forwarded implements CoopPartnerBattleCredit.Payout {
        final List<String> sent = new ArrayList<>();

        @Override
        public void forward(int amount, String reason) {
            sent.add(amount + " " + reason);
        }
    }

    @Test
    void snapshotThenNotifyThenSettleThenReadWhatWasPaid() {
        CoopPartnerBattleCredit credit = new CoopPartnerBattleCredit();
        FakeField field = new FakeField();
        field.payout = 45_000L;
        CoopPartnerBattleCredit.Outcome outcome = credit.credit(result("b-1", "WIN"), field, true, new Forwarded());
        assertEquals(List.of("credits", "prepare", "notify", "settle 2", "despawn", "credits"), field.calls,
                "the snapshot and early roster come before any listener hears; the stage check comes before the"
                        + " despawn, so a contact bounty completes rather than fails; the payout is read last");
        assertTrue(outcome.credited());
        assertEquals(2, outcome.listenersTold());
        assertEquals(1, outcome.stagesChanged());
        assertEquals(45_000L, outcome.paid());
        assertTrue(field.wonSeen);
    }

    @Test
    void aBaseBountyPaidFromTheDespawnIsPartOfThePayoutForwarded() {
        FakeField field = new FakeField();
        field.payout = 1_000L;
        field.basePayout = 80_000L;
        Forwarded payout = new Forwarded();
        CoopPartnerBattleCredit.Outcome outcome = new CoopPartnerBattleCredit().credit(result("b-9", "WIN"), field,
                false, payout);
        assertEquals(81_000L, outcome.paid());
        assertEquals(List.of("81000 mission:b-9"), payout.sent);
    }

    @Test
    void aBattleIsCreditedOnceEvenWhenItsResultComesBack() {
        CoopPartnerBattleCredit credit = new CoopPartnerBattleCredit();
        FakeField field = new FakeField();
        field.payout = 45_000L;
        Forwarded payout = new Forwarded();
        credit.credit(result("b-1", "WIN"), field, false, payout);
        CoopPartnerBattleCredit.Outcome again = credit.credit(result("b-1", "WIN"), field, false, payout);
        assertFalse(again.credited());
        assertEquals(55_000L, field.wallet, "paid once");
        assertEquals(1, payout.sent.size(), "forwarded once");
        assertTrue(credit.hasCredited("b-1"));
        assertEquals(1, credit.creditedCount());
    }

    @Test
    void separateWalletsForwardThePayoutAndASharedWalletKeepsIt() {
        FakeField field = new FakeField();
        field.payout = 12_500L;
        Forwarded payout = new Forwarded();
        CoopPartnerBattleCredit.Outcome separate = new CoopPartnerBattleCredit().credit(result("b-2", "WIN"), field,
                false, payout);
        assertTrue(separate.forwarded());
        assertEquals(List.of("12500 mission:b-2"), payout.sent);

        Forwarded none = new Forwarded();
        CoopPartnerBattleCredit.Outcome shared = new CoopPartnerBattleCredit().credit(result("b-3", "WIN"), field,
                true, none);
        assertFalse(shared.forwarded(), "the shared wallet already holds it");
        assertTrue(none.sent.isEmpty());

        FakeField unpaid = new FakeField();
        Forwarded nothing = new Forwarded();
        assertFalse(new CoopPartnerBattleCredit().credit(result("b-4", "LOSS"), unpaid, false, nothing).forwarded());
        assertTrue(nothing.sent.isEmpty(), "a battle that paid nothing forwards nothing");
        assertFalse(unpaid.wonSeen);
    }

    @Test
    void aResultNoneOfWhoseFleetsAreHereIsNotRememberedSoARetryCanCount() {
        CoopPartnerBattleCredit credit = new CoopPartnerBattleCredit();
        FakeField field = new FakeField();
        field.prepared = false;
        assertFalse(credit.credit(result("b-5", "WIN"), field, true, null).credited());
        assertFalse(credit.hasCredited("b-5"));
        assertEquals(List.of("credits", "prepare"), field.calls, "no listener heard about it");
        field.prepared = true;
        assertTrue(credit.credit(result("b-5", "WIN"), field, true, null).credited());
    }

    @Test
    void aListenerThatThrowsAfterTheRosterChangedIsNeverRetried() {
        CoopPartnerBattleCredit credit = new CoopPartnerBattleCredit();
        FakeField field = new FakeField();
        field.throwOnNotify = true;
        assertFalse(credit.credit(result("b-6", "WIN"), field, true, null).credited());
        assertTrue(credit.hasCredited("b-6"), "the ships are already gone; a second pass could pay twice");
    }

    @Test
    void anEmptyResultDoesNothingAndTheLedgerIsBounded() {
        CoopPartnerBattleCredit credit = new CoopPartnerBattleCredit();
        FakeField field = new FakeField();
        assertFalse(credit.credit(null, field, true, null).credited());
        assertFalse(credit.credit(result("b-7", "WIN"), null, true, null).credited());
        assertFalse(credit.credit(new CoopBattleResult("b-8", "guest-1", "WIN", 1, List.of(), List.of()), field, true, null).credited(), "no host fleet in it");
        assertTrue(field.calls.isEmpty());
        for (int i = 0; i < CoopPartnerBattleCredit.MAX_REMEMBERED + 40; i++) {
            credit.credit(result("b-" + (100 + i), "WIN"), field, true, null);
        }
        assertEquals(CoopPartnerBattleCredit.MAX_REMEMBERED, credit.creditedCount());
        assertFalse(credit.hasCredited("b-100"), "the oldest is dropped");
        credit.reset();
        assertEquals(0, credit.creditedCount());
    }
}
