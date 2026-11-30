package coop.campaign;

import coop.campaign.CoopWalletReason.Cause;
import coop.campaign.CoopWalletReason.Code;
import coop.campaign.CoopWalletReason.Part;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** #85: which event a wallet change the treasury noticed is labelled with. */
class CoopWalletCausesTest {

    private static final Cause BUY = Cause.of(Code.BUY, "Onslaught at Jangala");
    private static final Cause SELL = Cause.of(Code.SELL, "Supplies at Jangala");
    private static final Cause TRADE = Cause.of(Code.TRADE, "Jangala");

    private static long sum(List<Part> parts) {
        return parts.stream().mapToLong(Part::amount).sum();
    }

    @Test
    void aHintWithTheExactAmountTakesTheChange() {
        CoopWalletCauses causes = new CoopWalletCauses();
        causes.note(Cause.of(Code.BATTLE), 0L, 1_000L);
        causes.note(BUY, -40_000L, 1_000L);
        List<Part> parts = causes.attribute(-40_000L, 1_010L, TRADE);
        assertEquals(List.of(new Part(-40_000L, BUY)), parts);
        assertEquals(1, causes.pendingHints(), "the exact hint is used once; the other waits");
    }

    @Test
    void hintsThatAddUpTakeOnePartEach() {
        CoopWalletCauses causes = new CoopWalletCauses();
        causes.note(BUY, -40_000L, 1_000L);
        causes.note(SELL, 5_000L, 1_000L);
        List<Part> parts = causes.attribute(-35_000L, 1_000L, null);
        assertEquals(List.of(new Part(-40_000L, BUY), new Part(5_000L, SELL)), parts);
        assertEquals(0, causes.pendingHints());
    }

    @Test
    void otherwiseTheNewestHintTakesTheWholeChange() {
        CoopWalletCauses causes = new CoopWalletCauses();
        causes.note(SELL, 5_000L, 1_000L);
        causes.note(BUY, -40_000L, 1_000L);
        // A tariff rounded differently from the transaction's own figure.
        assertEquals(List.of(new Part(-40_012L, BUY)), causes.attribute(-40_012L, 1_000L, null));
    }

    @Test
    void withNoHintTheContextOrNothingLabelsIt() {
        CoopWalletCauses causes = new CoopWalletCauses();
        assertEquals(List.of(new Part(-300L, TRADE)), causes.attribute(-300L, 1_000L, TRADE));
        assertEquals(List.of(new Part(-300L, CoopWalletReason.UNKNOWN)), causes.attribute(-300L, 1_000L, null));
        assertEquals(List.of(), causes.attribute(0L, 1_000L, TRADE));
    }

    @Test
    void anOldHintLabelsNothing() {
        CoopWalletCauses causes = new CoopWalletCauses();
        causes.note(BUY, -40_000L, 1_000L);
        long later = 1_000L + CoopWalletCauses.HINT_TTL_MILLIS + 1;
        assertEquals(List.of(new Part(-40_000L, CoopWalletReason.UNKNOWN)), causes.attribute(-40_000L, later, null));
        assertEquals(0, causes.pendingHints());
    }

    @Test
    void aMonthEndIsOneSalaryPartAndOneColonyPart() {
        CoopWalletCauses causes = new CoopWalletCauses();
        causes.noteMonthEnd(12_000L, true, 1_000L);
        // Vanilla paid +30,000 net of 12,000 salaries; the colony split took 9,000 back.
        List<Part> parts = causes.attribute(21_000L - 12_000L, 1_000L, TRADE);
        assertEquals(List.of(new Part(-12_000L, Cause.of(Code.SALARY)), new Part(21_000L, Cause.of(Code.COLONY))),
                parts);
        assertEquals(9_000L, sum(parts));
        // A write that lands a frame late in the same month end is colony income, not salaries again.
        assertEquals(List.of(new Part(-500L, Cause.of(Code.COLONY))), causes.attribute(-500L, 1_016L, null));
        // And after the month end, the context again.
        long later = 1_000L + CoopWalletCauses.MONTH_TTL_MILLIS + 1;
        assertEquals(List.of(new Part(-1L, TRADE)), causes.attribute(-1L, later, TRADE));
    }

    @Test
    void aMonthEndWithoutColoniesIsSalariesAndTheRest() {
        CoopWalletCauses causes = new CoopWalletCauses();
        causes.noteMonthEnd(4_000L, false, 1_000L);
        assertEquals(List.of(new Part(-4_000L, Cause.of(Code.SALARY))), causes.attribute(-4_000L, 1_000L, null));

        causes.noteMonthEnd(4_000L, false, 2_000_000L);
        List<Part> clamped = causes.attribute(-1_000L, 2_000_000L, null); // vanilla clamped at zero
        assertEquals(List.of(new Part(-4_000L, Cause.of(Code.SALARY)), new Part(3_000L, Cause.of(Code.MONTH))),
                clamped);
        assertEquals(-1_000L, sum(clamped));
    }

    @Test
    void clearForgetsEverything() {
        CoopWalletCauses causes = new CoopWalletCauses();
        causes.note(BUY, -1L, 1_000L);
        causes.noteMonthEnd(5L, true, 1_000L);
        causes.clear();
        assertEquals(List.of(new Part(-1L, CoopWalletReason.UNKNOWN)), causes.attribute(-1L, 1_000L, null));
    }

    @Test
    void aBurstOfHintsKeepsTheNewest() {
        CoopWalletCauses causes = new CoopWalletCauses();
        for (int i = 0; i < CoopWalletCauses.MAX_HINTS + 5; i++) {
            causes.note(Cause.of(Code.BUY, "#" + i), -(i + 1), 1_000L);
        }
        assertEquals(CoopWalletCauses.MAX_HINTS, causes.pendingHints());
        Cause newest = Cause.of(Code.BUY, "#" + (CoopWalletCauses.MAX_HINTS + 4));
        assertEquals(List.of(new Part(-1L, newest)), causes.attribute(-1L, 1_000L, null),
                "the oldest hint (amount -1) was dropped, so the newest takes the change");
    }
}
