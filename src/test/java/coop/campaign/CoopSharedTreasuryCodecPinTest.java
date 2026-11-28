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
}
