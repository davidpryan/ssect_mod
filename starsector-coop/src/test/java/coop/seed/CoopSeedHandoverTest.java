package coop.seed;

import coop.net.CoopMessages;
import coop.ui.CoopDesyncReason;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issue #138: the guest takes the host's seed from the seed lock instead of a command line. */
class CoopSeedHandoverTest {

    private static final String HOST = "MN-4242424242";
    private static final String GUEST = "MN-1111";

    @Test
    void aNewHostCampaignBuiltFromItsConfiguredSeedHandsThatSeedOver() {
        assertEquals(HOST, CoopSeedHandover.seedToAdopt(HOST, HOST, GUEST, true));
        assertEquals(HOST, CoopSeedHandover.seedToAdopt(" " + HOST + " ", HOST + " ", GUEST, true));
    }

    @Test
    void nothingIsHandedOverWhenTheHostsSectorIsNotFromItsConfiguredSeed() {
        // A host that loaded an older campaign: its configured seed is for its next New Game.
        assertEquals("", CoopSeedHandover.seedToAdopt("MN-77", HOST, GUEST, true));
        // A host started without a seed.
        assertEquals("", CoopSeedHandover.seedToAdopt(HOST, "", GUEST, true));
        assertEquals("", CoopSeedHandover.seedToAdopt(HOST, null, GUEST, true));
    }

    @Test
    void nothingIsHandedOverToAHostCampaignThatAlreadyHadASession() {
        assertEquals("", CoopSeedHandover.seedToAdopt(HOST, HOST, GUEST, false));
    }

    @Test
    void aSeedTheGameCouldNotUseIsNeverHandedOver() {
        String tooBig = "MN-9999999999999999999";
        assertEquals("", CoopSeedHandover.seedToAdopt(tooBig, tooBig, GUEST, true));
        assertEquals("", CoopSeedHandover.seedToAdopt("coop-00ff", "coop-00ff", GUEST, true));
    }

    @Test
    void aGuestThatAlreadyHasTheSeedTakesNothing() {
        assertEquals("", CoopSeedHandover.seedToAdopt(HOST, HOST, HOST, true));
    }

    @Test
    void theReasonLineRoundTripsAndIgnoresAnythingElse() {
        String raw = CoopSeedSync.seedStringMismatch(HOST, GUEST) + "\n" + CoopSeedHandover.reasonLine(HOST);
        assertEquals(HOST, CoopSeedHandover.adoptedSeedIn(raw));
        assertEquals("", CoopSeedHandover.adoptedSeedIn(CoopSeedSync.seedStringMismatch(HOST, GUEST)));
        assertEquals("", CoopSeedHandover.adoptedSeedIn("seedAdopted: not-a-seed"));
        assertEquals("", CoopSeedHandover.adoptedSeedIn(null));
    }

    @Test
    void theRefusalNamesTheAdoptedSeedAndStaysASeedReason() {
        String raw = CoopSeedSync.seedStringMismatch(HOST, GUEST) + "\n" + CoopSeedHandover.reasonLine(HOST);

        CoopDesyncReason reason = CoopDesyncReason.classify(raw, CoopDesyncReason.Source.SEED_LOCK);

        assertEquals(CoopDesyncReason.Kind.SEED, reason.kind());
        assertEquals(HOST, reason.hostSeed());
        assertEquals(GUEST, reason.guestSeed());
        assertEquals(HOST, reason.adoptedSeed());
        assertEquals("", CoopDesyncReason.classify(CoopSeedSync.seedStringMismatch(HOST, GUEST),
                CoopDesyncReason.Source.SEED_LOCK).adoptedSeed());
    }

    @Test
    void theAdviceTellsTheGuestToRestartAndTheHostToWait() {
        String guest = CoopSeedHandover.advice(false, HOST);
        assertTrue(guest.contains(HOST));
        assertTrue(guest.contains("start it again"));
        assertTrue(guest.contains("New Game"));
        String host = CoopSeedHandover.advice(true, HOST);
        assertTrue(host.contains(HOST));
        assertTrue(host.contains("Keep your game running"));
    }

    @Test
    void theSeedLockRequestCarriesTheHostSeedOnlyWhenThereIsOne() {
        CoopMessages.Message with = CoopMessages.seedLockRequest("s", 1L, 2L, 3L, HOST, "fp", "cid",
                true, null, null, HOST);
        CoopMessages.Message blank = CoopMessages.seedLockRequest("s", 1L, 2L, 3L, HOST, "fp", "cid",
                true, null, null, "  ");
        CoopMessages.Message older = CoopMessages.seedLockRequest("s", 1L, 2L, 3L, HOST, "fp", "cid",
                true, null, null);

        assertEquals(HOST, CoopMessages.hostNewGameSeed(with));
        assertEquals("", CoopMessages.hostNewGameSeed(blank));
        assertEquals("", CoopMessages.hostNewGameSeed(older));
        // A build from before the field sends exactly what it sent before.
        assertFalse(older.payloadJson().contains(CoopSeedHandover.REQUEST_FIELD));
        assertEquals(older.payloadJson(), blank.payloadJson());
    }
}
