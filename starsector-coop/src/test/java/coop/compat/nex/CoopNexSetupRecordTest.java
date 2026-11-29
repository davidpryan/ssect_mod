package coop.compat.nex;

import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Nexerelin new-game record the seed lock compares. Nexerelin remembers each computer's last
 * new-game settings, so two players starting their first co-op game usually start from different
 * ones; the record is what turns "fingerprints differ" into "you picked a random sector, the host
 * did not".
 */
class CoopNexSetupRecordTest {

    private static Map<String, String> base() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("corvusMode", "true");
        m.put("numSystems", "16");
        m.put("startingFaction", "player");
        m.put("factionsOff", "");
        m.put("hardMode", "false");
        m.put("questSkips", "");
        return m;
    }

    @Test
    void encodeIsOrderedAndRoundTrips() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("questSkips", "galatia1,galatia2");
        m.put("corvusMode", "false");
        m.put("notASetting", "dropped");
        String record = CoopNexSetupRecord.encode(m);

        assertEquals("corvusMode=false;questSkips=galatia1,galatia2", record,
                "world settings first, unknown keys dropped");
        assertEquals(Map.of("corvusMode", "false", "questSkips", "galatia1,galatia2"),
                CoopNexSetupRecord.decode(record));
    }

    @Test
    void separatorsInValuesCannotBreakTheRecord() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("startScenario", "a;b=c");
        assertEquals("startScenario=a_b_c", CoopNexSetupRecord.encode(m));
        assertEquals(Map.of(), CoopNexSetupRecord.decode("garbage;=x;;"));
        assertEquals("", CoopNexSetupRecord.encode(null));
    }

    @Test
    void sameSettingsSayNothing() {
        String record = CoopNexSetupRecord.encode(base());
        assertEquals("", CoopNexSetupRecord.mismatchLine(record, record));
        assertEquals("", CoopNexSetupRecord.warningLine(record, record));
    }

    @Test
    void aMissingRecordOnEitherSideSaysNothing() {
        // Not a Nexerelin game, or a save from before the record: no guessing.
        String record = CoopNexSetupRecord.encode(base());
        assertEquals("", CoopNexSetupRecord.mismatchLine("", record));
        assertEquals("", CoopNexSetupRecord.mismatchLine(record, null));
        assertEquals("", CoopNexSetupRecord.warningLine(null, record));
    }

    @Test
    void aRandomSectorOnOneSideIsNamedOnTheMismatch() {
        Map<String, String> guest = base();
        guest.put("corvusMode", "false");
        guest.put("numSystems", "24");

        String line = CoopNexSetupRecord.mismatchLine(
                CoopNexSetupRecord.encode(base()), CoopNexSetupRecord.encode(guest));

        assertTrue(line.startsWith("Nexerelin new-game settings differ: "), line);
        assertTrue(line.contains("Corvus mode (off = random sector) host true, here false"), line);
        assertTrue(line.contains("number of systems host 16, here 24"), line);
        assertTrue(line.indexOf("Corvus") < line.indexOf("number of systems"), "world order");
    }

    @Test
    void aKeyOnlyOneSideKnowsIsNotADifference() {
        // An older build on the other computer simply did not record it.
        Map<String, String> guest = base();
        guest.put("spacerObligation", "true");
        assertEquals(List.of(), CoopNexSetupRecord.differences(
                CoopNexSetupRecord.encode(base()), CoopNexSetupRecord.encode(guest)));
    }

    @Test
    void rulesTheFingerprintCannotSeeAreWarnedEvenWhenSectorsMatch() {
        Map<String, String> guest = base();
        guest.put("hardMode", "true");
        guest.put("questSkips", "galatia");
        guest.put("numSystems", "24");

        String warning = CoopNexSetupRecord.warningLine(
                CoopNexSetupRecord.encode(base()), CoopNexSetupRecord.encode(guest));

        assertTrue(warning.contains("hard mode host false, here true"), warning);
        assertTrue(warning.contains("quest skips host none, here galatia"), warning);
        assertFalse(warning.contains("number of systems"),
                "a world key that differs while the fingerprints match generated nothing different");
    }

    @Test
    void aLongListIsCut() {
        Map<String, String> host = new LinkedHashMap<>();
        Map<String, String> guest = new LinkedHashMap<>();
        for (String key : CoopNexSetupRecord.WORLD) {
            host.put(key, "1");
            guest.put(key, "2");
        }
        String line = CoopNexSetupRecord.mismatchLine(
                CoopNexSetupRecord.encode(host), CoopNexSetupRecord.encode(guest));
        assertTrue(line.contains("and " + (CoopNexSetupRecord.WORLD.size() - 6) + " more"), line);
    }

    @Test
    void worldAndRulesKeysDoNotOverlap() {
        for (String key : CoopNexSetupRecord.RULES) {
            assertFalse(CoopNexSetupRecord.WORLD.contains(key), key);
        }
    }

    @Test
    void theSeedLockRequestCarriesTheRecordOnlyWhenThereIsOne() {
        String record = CoopNexSetupRecord.encode(base());
        CoopMessages.Message with = CoopMessages.seedLockRequest("s", 1L, 2L, 3L, "SEED", "fp", "cid",
                false, null, record);
        CoopMessages.Message without = CoopMessages.seedLockRequest("s", 1L, 2L, 3L, "SEED", "fp", "cid",
                false, null, "");
        CoopMessages.Message older = CoopMessages.seedLockRequest("s", 1L, 2L, 3L, "SEED", "fp", "cid",
                false, null);

        assertEquals(record, CoopMessages.nexSetup(with));
        assertEquals("", CoopMessages.nexSetup(without));
        assertFalse(without.payloadJson().contains(CoopMessages.NEX_SETUP_FIELD));
        assertEquals("", CoopMessages.nexSetup(older));
        assertEquals("fp", CoopMessages.payload(with).requiredString("sectorFingerprint"),
                "the existing fields are unchanged");
    }

    @Test
    void outsideAGameTheLiveSideIsQuiet() {
        assertEquals("", CoopNexSetupRecord.stored(null));
        CoopNexSetupRecord.captureIntoSector(null);
    }
}
