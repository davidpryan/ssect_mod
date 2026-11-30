package coop.campaign;

import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link CoopSharedTreasury#MAX_CHUNK} copies the codec's cap by value; this keeps them equal. */
class CoopSharedTreasuryCodecPinTest {

    @Test
    void chunkCapMatchesTheGrantCodec() {
        assertEquals(CoopMessages.MAX_CREDITS_GRANT, CoopSharedTreasury.MAX_CHUNK);
    }

    @Test
    void theCodecCarriesATreasuryReason() {
        CoopMessages.Message message = CoopMessages.creditsGrant("s1", 1L, 0L, "s1-p-1", 250,
                CoopSharedTreasury.REASON_OUT + ":123456");
        CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(message);
        assertEquals(250, grant.amount());
        assertEquals("treasury:out:123456", grant.reason());
    }

    @Test
    void theCauseFitsTheCodecsReasonCap() {
        assertEquals(CoopMessages.MAX_CREDITS_REASON_CHARS, CoopWalletReason.MAX_REASON_CHARS);
        // #85: the longest balance plus a long detail survives the codec whole, cause included.
        String reason = CoopWalletReason.withCause(CoopSharedTreasury.REASON_OUT + ":-9223372036854775808",
                CoopWalletReason.Cause.of(CoopWalletReason.Code.BUY,
                        "Onslaught (XIV) at a market with a very long name indeed, Jangala"));
        CoopMessages.CreditsGrant grant = CoopMessages.parseCreditsGrant(
                CoopMessages.creditsGrant("s1", 1L, 0L, "s1-p-1", 250, reason));
        assertEquals(reason, grant.reason());
        assertEquals(CoopWalletReason.Code.BUY, CoopWalletReason.decodeBody(
                grant.reason().substring(CoopSharedTreasury.REASON_PREFIX.length())).code());
    }
}
