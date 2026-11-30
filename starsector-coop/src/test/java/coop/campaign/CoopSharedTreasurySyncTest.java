package coop.campaign;

import com.fs.starfarer.api.campaign.econ.MonthlyReport;
import coop.campaign.CoopSharedTreasuryTest.Grant;
import coop.campaign.CoopSharedTreasuryTest.Pair;
import coop.campaign.CoopSharedTreasuryTest.Wallet;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: the host-written whole balance, month-end debt on the host, storage fee once. */
class CoopSharedTreasurySyncTest {

    @Test
    void aSyncWritesTheHostBalanceToTheGuestAndIsNotEchoed() {
        Pair pair = new Pair(20_000_000, 20_000_000, true);
        pair.settle();
        pair.guestWallet.credits -= 3; // a rounding loss the treasury could not see as a change
        pair.guest.reset();            // ...so pretend it slipped past the baseline
        pair.settle();
        pair.passTime();
        assertTrue(pair.host.sendSync());
        pair.deliver();
        pair.settle();
        assertEquals(pair.hostWallet.credits, pair.guestWallet.credits);
        assertEquals(20_000_000, pair.hostWallet.credits, "the guest's resync must not reach the host");
    }

    @Test
    void aSyncThatCrossesAnInFlightSpendStillConverges() {
        Pair pair = new Pair(10_000, 10_000, true);
        pair.settle();
        pair.passTime();
        assertTrue(pair.host.sendSync());     // host says 10,000 ...
        pair.guestWallet.credits -= 500;      // ... while the guest spends 500
        pair.guest.tick();                    // and sends it
        pair.deliver();                       // both cross
        pair.settle();
        assertEquals(9_500, pair.guestWallet.credits,
                "the crossing sync must not undo a spend the host had not seen");
        pair.passTime();
        assertTrue(pair.host.sendSync());
        pair.deliver();
        pair.settle();
        assertEquals(9_500, pair.hostWallet.credits);
        assertEquals(9_500, pair.guestWallet.credits);
    }

    @Test
    void aSyncThatArrivesAfterTheSpendWasSentButBeforeTheHostSawItIsSkipped() {
        // The guest's spend left, the frame went quiet, and the host's older number lands within
        // the quiet window: writing it would show the 500 back on screen for 15 s.
        Pair pair = new Pair(10_000, 10_000, true);
        pair.settle();
        pair.passTime();
        assertTrue(pair.host.sendSync());     // 10,000, sent before the spend arrived
        pair.guestWallet.credits -= 500;
        pair.guest.tick();                    // spend sent; guest is quiet from here on
        Grant sync = pair.hostWire.queue.remove(0);
        assertFalse(pair.guest.receive(sync.ledgerId(), sync.amount(), sync.reason()));
        assertEquals(9_500, pair.guestWallet.credits);
        assertTrue(pair.guest.hasSettled(sync.ledgerId()), "skipped, but final: acknowledged");
        pair.settle();
        assertEquals(9_500, pair.hostWallet.credits);
    }

    @Test
    void theHostDoesNotSyncWhileItsOwnChangeIsUnsent() {
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.hostWallet.credits += 5; // not ticked yet
        assertFalse(pair.host.sendSync());
    }

    @Test
    void anAdjustmentMovesThePartnerOnly() {
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.guest.addAdjustment(-400); // the guest's clamped-away month-end debt
        pair.settle();
        assertEquals(600, pair.hostWallet.credits);
        assertEquals(1_000, pair.guestWallet.credits, "until the next sync");
        pair.hostSync();
        assertEquals(600, pair.guestWallet.credits);
    }

    @Test
    void guestDebtAlgebraChargesTheSharedPotExactlyTheGuestsMonth() {
        // Shared balance 300; the guest's month costs 1,000. Vanilla on the guest clamps 300 -> 0
        // (observed -300) and records 700 debt; the adjustment sends the missing -700.
        Pair pair = new Pair(300, 300, true);
        pair.settle();
        pair.guestWallet.credits = 0;   // vanilla's clamp
        pair.guest.addAdjustment(-700); // report.getDebt()
        pair.settle();
        assertEquals(-700, pair.hostWallet.credits, "the pot paid the full 1,000 once");
    }

    @Test
    void storageFeeReadsTheSubtreeWithoutCreatingNodes() {
        assertEquals(0L, CoopSharedTreasury.storageFee(null));
        MonthlyReport.FDNode storage = new MonthlyReport.FDNode();
        storage.totalUpkeep = 1234.7f;
        assertEquals(1234L, CoopSharedTreasury.storageFee(storage));
        MonthlyReport.FDNode empty = new MonthlyReport.FDNode();
        assertEquals(0L, CoopSharedTreasury.storageFee(empty));
    }

    @Test
    void stipendReadsTheFleetSubtreeWithoutCreatingNodes() {
        assertEquals(0L, CoopSharedTreasury.stipendIncome(null));
        MonthlyReport report = new MonthlyReport();
        MonthlyReport.FDNode fleet = report.getNode(MonthlyReport.FLEET);
        report.getNode(fleet, "crew").upkeep = 900f;
        assertEquals(0L, CoopSharedTreasury.stipendIncome(fleet));
        assertFalse(fleet.getChildren().containsKey(CoopSharedTreasury.STIPEND_NODE),
                "reading must not add the node");
        report.getNode(fleet, CoopSharedTreasury.STIPEND_NODE).income = 15_000f;
        assertEquals(15_000L, CoopSharedTreasury.stipendIncome(fleet));
    }

    @Test
    void theStipendLandsInThePotOnceWhenTheGuestReturnsItsCopy() {
        // Both games pay the Galatia Academy stipend at month end; the guest gives its copy back.
        Pair pair = new Pair(1_000, 1_000, true);
        pair.settle();
        pair.hostWallet.credits += 15_000;
        pair.guestWallet.credits += 15_000;
        pair.settle();
        pair.guestWallet.credits -= 15_000; // settleGuestMonthEnd's return
        pair.settle();
        assertEquals(16_000, pair.hostWallet.credits);
        assertEquals(16_000, pair.guestWallet.credits);
    }

    @Test
    void aSyncBeforeTheFirstBaselineIsIgnored() {
        Wallet w = new Wallet(5, false);
        CoopSharedTreasury t = new CoopSharedTreasury(w, new CoopSharedTreasuryTest.Wire("g"));
        assertFalse(t.receive("x-1", 1, "treasury:sync:999"));
        assertEquals(5, w.credits);
    }
}
