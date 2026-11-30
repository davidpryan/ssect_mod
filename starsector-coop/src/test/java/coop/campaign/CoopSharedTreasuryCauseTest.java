package coop.campaign;

import coop.campaign.CoopWalletReason.Cause;
import coop.campaign.CoopWalletReason.Code;
import coop.campaign.CoopWalletReason.Part;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #85: the treasury carries what each change was for, end to end over the fake wire of
 * {@link CoopSharedTreasuryTest}, and labelling never changes the money.
 */
class CoopSharedTreasuryCauseTest {

    /** A journal over a real {@link CoopWalletCauses}, recording what it was told. */
    static final class Journal implements CoopSharedTreasury.Journal {
        final CoopWalletCauses causes = new CoopWalletCauses();
        final List<Part> local = new ArrayList<>();
        final List<Part> partner = new ArrayList<>();
        Cause context;

        @Override public List<Part> attribute(long signed) {
            return causes.attribute(signed, 1_000L, context);
        }

        @Override public void recordLocal(long signed, Cause cause) {
            local.add(new Part(signed, cause));
        }

        @Override public void recordPartner(long signed, Cause cause) {
            partner.add(new Part(signed, cause));
        }
    }

    private static final Cause BUY = Cause.of(Code.BUY, "Onslaught at Jangala");

    private static CoopSharedTreasuryTest.Pair pair(Journal host, Journal guest) {
        CoopSharedTreasuryTest.Pair pair = new CoopSharedTreasuryTest.Pair(100_000, 100_000, true);
        pair.host.setJournal(host);
        pair.guest.setJournal(guest);
        pair.tickBoth(); // baselines
        return pair;
    }

    @Test
    void theHostsPurchaseReachesTheGuestWithItsCause() {
        Journal hostJournal = new Journal();
        Journal guestJournal = new Journal();
        CoopSharedTreasuryTest.Pair pair = pair(hostJournal, guestJournal);

        hostJournal.causes.note(BUY, -40_000L, 1_000L);
        pair.hostWallet.credits -= 40_000;
        pair.tickBoth();
        assertEquals(1, pair.hostWire.queue.size());
        assertEquals("treasury:out:60000:buy/Onslaught at Jangala", pair.hostWire.queue.get(0).reason());
        pair.settle();

        assertEquals(60_000, pair.hostWallet.credits);
        assertEquals(60_000, pair.guestWallet.credits);
        assertEquals(List.of(new Part(-40_000L, BUY)), hostJournal.local);
        assertEquals(List.of(new Part(-40_000L, BUY)), guestJournal.partner);
        assertTrue(guestJournal.local.isEmpty(), "the guest's own write is never listed as its own change");
        assertTrue(hostJournal.partner.isEmpty());
    }

    @Test
    void aMonthEndGoesAsTwoLabelledGrantsThatSumToTheChange() {
        Journal hostJournal = new Journal();
        Journal guestJournal = new Journal();
        CoopSharedTreasuryTest.Pair pair = pair(hostJournal, guestJournal);

        hostJournal.causes.noteMonthEnd(12_000L, true, 1_000L);
        pair.hostWallet.credits += 9_000; // colony +21,000, salaries -12,000
        pair.tickBoth();
        List<String> reasons = new ArrayList<>();
        pair.hostWire.queue.forEach(g -> reasons.add(g.reason()));
        assertEquals(List.of("treasury:out:109000:salary", "treasury:in:109000:colony"), reasons);
        pair.settle();

        assertEquals(109_000, pair.guestWallet.credits);
        assertEquals(List.of(new Part(-12_000L, Cause.of(Code.SALARY)), new Part(21_000L, Cause.of(Code.COLONY))),
                guestJournal.partner);
    }

    @Test
    void aDroppedGrantIsResentWithTheSameCause() {
        Journal hostJournal = new Journal();
        CoopSharedTreasuryTest.Pair pair = pair(hostJournal, new Journal());

        hostJournal.causes.note(BUY, -40_000L, 1_000L);
        pair.hostWallet.credits -= 40_000;
        pair.tickBoth();
        CoopSharedTreasuryTest.Grant lost = pair.hostWire.queue.remove(0);
        pair.host.onDiscarded(lost.ledgerId(), "test");
        pair.tickBoth();
        assertEquals(1, pair.hostWire.queue.size());
        assertEquals(lost.ledgerId(), pair.hostWire.queue.get(0).ledgerId());
        assertTrue(pair.hostWire.queue.get(0).reason().endsWith(":buy/Onslaught at Jangala"),
                pair.hostWire.queue.get(0).reason());
        assertEquals(1, hostJournal.local.size(), "a re-send is not a second change");
    }

    @Test
    void changesWhileTheLinkIsDownKeepTheirOwnLabels() {
        Journal hostJournal = new Journal();
        Journal guestJournal = new Journal();
        CoopSharedTreasuryTest.Pair pair = pair(hostJournal, guestJournal);
        pair.hostWire.connected = false;

        hostJournal.causes.note(BUY, -40_000L, 1_000L);
        pair.hostWallet.credits -= 40_000;
        pair.tickBoth();
        hostJournal.context = Cause.of(Code.TRADE, "Jangala");
        pair.hostWallet.credits += 1_500;
        pair.tickBoth();
        assertTrue(pair.hostWire.queue.isEmpty());

        pair.hostWire.connected = true;
        pair.settle();
        assertEquals(61_500, pair.guestWallet.credits);
        assertEquals(List.of(new Part(-40_000L, BUY), new Part(1_500L, Cause.of(Code.TRADE, "Jangala"))),
                guestJournal.partner);
    }

    @Test
    void anUnlabelledChangeGoesAsOlderBuildsSentIt() {
        Journal hostJournal = new Journal();
        Journal guestJournal = new Journal();
        CoopSharedTreasuryTest.Pair pair = pair(hostJournal, guestJournal);

        pair.hostWallet.credits += 700;
        pair.tickBoth();
        assertEquals("treasury:in:100700", pair.hostWire.queue.get(0).reason());
        pair.settle();
        assertEquals(List.of(new Part(700L, CoopWalletReason.UNKNOWN)), guestJournal.partner);
    }

    @Test
    void withoutAJournalNothingChangesOnTheWire() {
        CoopSharedTreasuryTest.Pair pair = new CoopSharedTreasuryTest.Pair(100_000, 100_000, true);
        pair.tickBoth();
        pair.hostWallet.credits -= 40_000;
        pair.tickBoth();
        assertEquals("treasury:out:60000", pair.hostWire.queue.get(0).reason());
        pair.settle();
        assertEquals(60_000, pair.guestWallet.credits);
    }

    @Test
    void aNewerSendersCauseIsReadByAnyReceiverAndTheMoneyStillLands() {
        Journal guestJournal = new Journal();
        CoopSharedTreasuryTest.Pair pair = pair(new Journal(), guestJournal);
        // The receiver without a journal (an older build's behaviour) applies it all the same.
        CoopSharedTreasuryTest.Pair plain = new CoopSharedTreasuryTest.Pair(100_000, 100_000, true);
        plain.tickBoth();
        assertTrue(plain.guest.receive("s1-host-9", 500, "treasury:out:99500:buy/Onslaught at Jangala"));
        assertEquals(99_500, plain.guestWallet.credits);

        assertTrue(pair.guest.receive("s1-host-9", 500, "treasury:in:100500:bounty*/Kato Ida"));
        assertEquals(List.of(new Part(500L, new Cause(Code.BOUNTY, "Kato Ida", true))), guestJournal.partner);
        assertTrue(!pair.guest.receive("s1-host-9", 500, "treasury:in:100500:bounty*/Kato Ida"));
        assertEquals(1, guestJournal.partner.size(), "a duplicate is listed once");
    }

    @Test
    void aLabelledAdjustmentIsSentWithItsCause() {
        Journal guestJournal = new Journal();
        Journal hostJournal = new Journal();
        CoopSharedTreasuryTest.Pair pair = pair(hostJournal, guestJournal);
        pair.guest.addAdjustment(-2_000L, Cause.of(Code.MONTH, "debt"));
        pair.tickBoth();
        assertEquals("treasury:out:100000:month/debt", pair.guestWire.queue.get(0).reason());
        pair.settle();
        assertEquals(98_000, pair.hostWallet.credits);
        assertEquals(List.of(new Part(-2_000L, Cause.of(Code.MONTH, "debt"))), hostJournal.partner);
    }
}
