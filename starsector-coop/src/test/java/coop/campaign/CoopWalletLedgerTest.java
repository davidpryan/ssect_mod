package coop.campaign;

import coop.campaign.CoopWalletReason.Cause;
import coop.campaign.CoopWalletReason.Code;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #85: the list of recent shared-wallet changes and the feed line for a large one. */
class CoopWalletLedgerTest {

    @Test
    void newestFirstAndCappedAtTwenty() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        for (int i = 1; i <= CoopWalletLedger.CAPACITY + 5; i++) {
            ledger.add("1 Jan", "Alice", -i, Cause.of(Code.BUY, "#" + i));
        }
        List<CoopWalletLedger.Entry> entries = ledger.entries();
        assertEquals(CoopWalletLedger.CAPACITY, entries.size());
        assertEquals(-(CoopWalletLedger.CAPACITY + 5), entries.get(0).amount());
        assertEquals(-6, entries.get(entries.size() - 1).amount());
    }

    @Test
    void aLineSaysWhoHowMuchAndWhatFor() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        ledger.add("12 Mar", "Alice", -40_000L, Cause.of(Code.BUY, "Onslaught at Jangala"));
        CoopWalletLedger.Entry entry = ledger.entries().get(0);
        assertEquals("12 Mar", entry.date());
        assertEquals("Alice  -40,000  Bought Onslaught at Jangala", entry.line());
    }

    @Test
    void aZeroChangeIsNotListedAndABlankNameIsMarked() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        ledger.add("1 Jan", "Alice", 0L, Cause.of(Code.BUY));
        assertTrue(ledger.entries().isEmpty());
        ledger.add(null, " ", 5L, null);
        CoopWalletLedger.Entry entry = ledger.entries().get(0);
        assertEquals("?  +5  Wallet change", entry.line());
        assertEquals("", entry.date());
    }

    @Test
    void aMonthEndIsOneIncomeLineAndOneSalaryLine() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        // Each engine banks its half of the colonies and pays its own fleet, frame by frame.
        ledger.add("1 Apr", "Host", 15_000L, Cause.of(Code.COLONY));
        ledger.add("1 Apr", "Host", -8_000L, Cause.of(Code.SALARY));
        ledger.add("1 Apr", "Guest", 15_000L, Cause.of(Code.COLONY));
        ledger.add("1 Apr", "Guest", -4_000L, Cause.of(Code.SALARY));
        ledger.add("1 Apr", "Host", -500L, Cause.of(Code.COLONY));
        List<CoopWalletLedger.Entry> entries = ledger.entries();
        assertEquals(2, entries.size());
        assertEquals(new CoopWalletLedger.Entry("1 Apr", CoopWalletLedger.BOTH, 29_500L, Cause.of(Code.COLONY)),
                entries.get(0));
        assertEquals(new CoopWalletLedger.Entry("1 Apr", CoopWalletLedger.BOTH, -12_000L, Cause.of(Code.SALARY)),
                entries.get(1));
    }

    @Test
    void oneSidesMonthEndKeepsItsName() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        ledger.add("1 Apr", "Host", -8_000L, Cause.of(Code.SALARY));
        ledger.add("1 Apr", "Host", -1_000L, Cause.of(Code.SALARY));
        ledger.add("1 May", "Host", -9_000L, Cause.of(Code.SALARY));
        List<CoopWalletLedger.Entry> entries = ledger.entries();
        assertEquals(2, entries.size(), "a new month is a new line");
        assertEquals("Host  -9,000  Salaries and upkeep", entries.get(0).line());
        assertEquals("Host  -9,000  Salaries and upkeep", entries.get(1).line());
        assertEquals("1 Apr", entries.get(1).date());
    }

    @Test
    void ordinaryChangesAreNeverSummed() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        ledger.add("1 Apr", "Host", -100L, Cause.of(Code.BUY, "Supplies at Jangala"));
        ledger.add("1 Apr", "Host", -100L, Cause.of(Code.BUY, "Supplies at Jangala"));
        assertEquals(2, ledger.entries().size());
    }

    @Test
    void summedLinesThatCancelDisappear() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        ledger.add("1 Apr", "Host", 500L, Cause.of(Code.MONTH));
        ledger.add("1 Apr", "Host", -500L, Cause.of(Code.MONTH));
        assertTrue(ledger.entries().isEmpty());
    }

    @Test
    void theFeedLineHonoursThePlayersThreshold() {
        Cause buy = Cause.of(Code.BUY, "Onslaught at Jangala");
        assertEquals("Shared wallet: Alice -40,000 credits (Bought Onslaught at Jangala).",
                CoopWalletLedger.feedLine("Alice", -40_000L, buy, 10_000L));
        assertEquals("Shared wallet: Alice +10,000 credits (Bought Onslaught at Jangala).",
                CoopWalletLedger.feedLine("Alice", 10_000L, buy, 10_000L), "the threshold itself counts");
        assertEquals("", CoopWalletLedger.feedLine("Alice", -9_999L, buy, 10_000L));
        assertEquals("", CoopWalletLedger.feedLine("Alice", -40_000L, buy, 0L), "0 turns the lines off");
        assertEquals("Shared wallet: Your partner +1 credits (Wallet change).",
                CoopWalletLedger.feedLine("", 1L, null, 1L));
    }

    @Test
    void clearEmptiesTheList() {
        CoopWalletLedger ledger = new CoopWalletLedger();
        ledger.add("1 Apr", "Host", 1L, null);
        ledger.clear();
        assertTrue(ledger.entries().isEmpty());
    }
}
