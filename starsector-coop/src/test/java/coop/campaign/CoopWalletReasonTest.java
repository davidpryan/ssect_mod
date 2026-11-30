package coop.campaign;

import coop.campaign.CoopWalletReason.Cause;
import coop.campaign.CoopWalletReason.Code;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #85: the cause token on a treasury change, both ways, and the text it becomes. */
class CoopWalletReasonTest {

    private static Cause roundTrip(String base, Cause cause) {
        String reason = CoopWalletReason.withCause(base, cause);
        return CoopWalletReason.decodeBody(reason.substring(CoopSharedTreasury.REASON_PREFIX.length()));
    }

    @Test
    void aCauseSurvivesTheReasonUnchanged() {
        Cause buy = Cause.of(Code.BUY, "Onslaught at Jangala");
        assertEquals("treasury:out:51200:buy/Onslaught at Jangala",
                CoopWalletReason.withCause("treasury:out:51200", buy));
        assertEquals(buy, roundTrip("treasury:out:51200", buy));

        Cause bounty = new Cause(Code.BOUNTY, "Kato Ida", true);
        assertEquals("treasury:in:9:bounty*/Kato Ida", CoopWalletReason.withCause("treasury:in:9", bounty));
        assertEquals(bounty, roundTrip("treasury:in:9", bounty));

        Cause salary = Cause.of(Code.SALARY);
        assertEquals("treasury:out:9:salary", CoopWalletReason.withCause("treasury:out:9", salary));
        assertEquals(salary, roundTrip("treasury:out:9", salary));
    }

    @Test
    void aDetailMayHoldColonsAndSlashes() {
        Cause odd = Cause.of(Code.TALK, "Port: A/B");
        assertEquals(odd, roundTrip("treasury:in:1", odd));
    }

    @Test
    void anUnknownCauseSendsExactlyWhatOlderBuildsSent() {
        assertEquals("treasury:in:500", CoopWalletReason.withCause("treasury:in:500", null));
        assertEquals("treasury:in:500", CoopWalletReason.withCause("treasury:in:500", CoopWalletReason.UNKNOWN));
    }

    @Test
    void anOlderSendersReasonReadsAsUnknown() {
        assertEquals(CoopWalletReason.UNKNOWN, CoopWalletReason.decodeBody("in:500"));
        assertEquals(CoopWalletReason.UNKNOWN, CoopWalletReason.decodeBody("in"));
        assertEquals(CoopWalletReason.UNKNOWN, CoopWalletReason.decodeBody("out:"));
        assertEquals(CoopWalletReason.UNKNOWN, CoopWalletReason.decodeBody(null));
        assertEquals(CoopWalletReason.UNKNOWN, CoopWalletReason.decodeToken("  "));
    }

    @Test
    void aCodeFromANewerBuildKeepsItsDetail() {
        Cause cause = CoopWalletReason.decodeToken("tithe*/Luddic Church");
        assertEquals(Code.OTHER, cause.code());
        assertEquals("Luddic Church", cause.detail());
        assertTrue(cause.forPartner());
    }

    @Test
    void theReasonNeverPassesTheCapAndTheBalanceIsNeverCut() {
        String base = "treasury:out:-1999999999";
        Cause cause = Cause.of(Code.BUY, "x".repeat(200));
        String reason = CoopWalletReason.withCause(base, cause);
        assertEquals(CoopWalletReason.MAX_REASON_CHARS, reason.length());
        assertTrue(reason.startsWith(base + ":buy/"));
        assertEquals(Long.valueOf(-1999999999L), CoopWalletReason.balanceOf(reason.substring("treasury:".length())));

        // No room even for the code: the change goes without it rather than losing the balance.
        String full = "treasury:in:" + "9".repeat(CoopWalletReason.MAX_REASON_CHARS);
        assertEquals(full, CoopWalletReason.withCause(full, cause));
    }

    @Test
    void theBalanceStopsAtTheCause() {
        assertEquals(Long.valueOf(51200L), CoopWalletReason.balanceOf("out:51200:buy/Onslaught"));
        assertEquals(Long.valueOf(51200L), CoopWalletReason.balanceOf("out:51200"));
        assertEquals(Long.valueOf(-5L), CoopWalletReason.balanceOf("in:-5:salary"));
        assertNull(CoopWalletReason.balanceOf("out"));
        assertNull(CoopWalletReason.balanceOf("out:abc"));
    }

    @Test
    void anOlderReceiverStillReadsTheDirection() {
        // What a build without #85 does with the body: the sign from its start, nothing else.
        String body = CoopWalletReason.withCause("treasury:out:51200", Cause.of(Code.BUY, "Onslaught"))
                .substring("treasury:".length());
        assertTrue(body.startsWith("out"));
        assertFalse(CoopWalletReason.withCause("treasury:in:1", Cause.of(Code.SELL, "x"))
                .substring("treasury:".length()).startsWith("out"));
    }

    @Test
    void detailsAreCleaned() {
        assertEquals("Onslaught at Jangala", Cause.of(Code.BUY, "  Onslaught\n at\tJangala ").detail());
        assertEquals("", Cause.of(Code.BUY, null).detail());
        assertEquals(Code.UNKNOWN, new Cause(null, "x", false).code());
    }

    @Test
    void eachCauseReadsAsALine() {
        assertEquals("Bought Onslaught at Jangala", Cause.of(Code.BUY, "Onslaught at Jangala").describe());
        assertEquals("Sold 3 ships at Jangala", Cause.of(Code.SELL, "3 ships at Jangala").describe());
        assertEquals("Bought at a market", Cause.of(Code.BUY).describe());
        assertEquals("Trade at Jangala", Cause.of(Code.TRADE, "Jangala").describe());
        assertEquals("Bounty on Kato Ida", Cause.of(Code.BOUNTY, "Kato Ida").describe());
        assertEquals("Bounty", Cause.of(Code.BOUNTY).describe());
        assertEquals("Colony income", Cause.of(Code.COLONY).describe());
        assertEquals("Salaries and upkeep", Cause.of(Code.SALARY).describe());
        assertEquals("Month-end settlement (debt)", Cause.of(Code.MONTH, "debt").describe());
        assertEquals("Mission payout", Cause.of(Code.MISSION).describe());
        assertEquals("Battle payout", Cause.of(Code.BATTLE).describe());
        assertEquals("Conversation at Jangala", Cause.of(Code.TALK, "Jangala").describe());
        assertEquals("Wallet change", CoopWalletReason.UNKNOWN.describe());
        assertEquals("Wallet change", CoopWalletReason.describe(null));
    }

    @Test
    void aTradeSaysWhatChangedHandsAndWhere() {
        assertEquals("Onslaught at Jangala",
                CoopWalletReason.tradeDetail(List.of("Onslaught"), List.of("Supplies"), "Jangala"));
        assertEquals("2 ships at Jangala",
                CoopWalletReason.tradeDetail(List.of("Onslaught", "Lasher"), List.of(), "Jangala"));
        assertEquals("Supplies at Jangala", CoopWalletReason.tradeDetail(List.of(), List.of("Supplies"), "Jangala"));
        assertEquals("goods at Jangala",
                CoopWalletReason.tradeDetail(null, List.of("Supplies", "Fuel"), "Jangala"));
        assertEquals("at Jangala", CoopWalletReason.tradeDetail(null, null, "Jangala"));
        assertEquals("Onslaught", CoopWalletReason.tradeDetail(List.of("Onslaught"), null, null));
        assertEquals("", CoopWalletReason.tradeDetail(null, null, ""));
    }

    @Test
    void signedCreditsCarryTheirSignAndSeparators() {
        assertEquals("+12,500", CoopWalletReason.signedCredits(12_500));
        assertEquals("-40,000", CoopWalletReason.signedCredits(-40_000));
        assertEquals("+0", CoopWalletReason.signedCredits(0));
    }

    @Test
    void onlyMonthEndKindsAreSummed() {
        assertTrue(Code.COLONY.summedPerDay());
        assertTrue(Code.SALARY.summedPerDay());
        assertTrue(Code.MONTH.summedPerDay());
        assertFalse(Code.BUY.summedPerDay());
        assertFalse(Code.BOUNTY.summedPerDay());
    }
}
