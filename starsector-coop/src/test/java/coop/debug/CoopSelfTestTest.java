package coop.debug;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The self-test's mode switch, schedule and fit extraction, without a game. */
class CoopSelfTestTest {

    @Test
    void onlyKnownWordsTurnItOn() {
        assertEquals(CoopSelfTestPlan.Mode.OFF, CoopSelfTestPlan.parse(null));
        assertEquals(CoopSelfTestPlan.Mode.OFF, CoopSelfTestPlan.parse(""));
        assertEquals(CoopSelfTestPlan.Mode.OFF, CoopSelfTestPlan.parse("scirpt"));
        assertEquals(CoopSelfTestPlan.Mode.OFF, CoopSelfTestPlan.parse("off"));
        assertEquals(CoopSelfTestPlan.Mode.RECORD, CoopSelfTestPlan.parse(" Record "));
        assertEquals(CoopSelfTestPlan.Mode.RECORD, CoopSelfTestPlan.parse("true"));
        assertEquals(CoopSelfTestPlan.Mode.SCRIPT, CoopSelfTestPlan.parse("SCRIPT"));
    }

    @Test
    void installIsSilentWithoutTheProperty() {
        System.clearProperty(CoopSelfTestPlan.PROPERTY);
        CoopSelfTest.install(null);   // would throw on the null sector if it tried to install
        assertFalse(CoopSelfTest.recording());
    }

    @Test
    void stepsAreSpacedWiderThanOneTreasurySyncAndUndoWhatTheyChange() throws Exception {
        List<CoopSelfTestPlan.Step> steps = CoopSelfTestPlan.script();
        Set<String> names = new HashSet<>();
        int previous = -1;
        CoopSelfTestPlan.Step last = null;
        for (CoopSelfTestPlan.Step step : steps) {
            assertTrue(names.add(step.name()), "unique: " + step.name());
            assertTrue(step.at() >= previous, "in time order: " + step.name());
            if (last != null && !"mark".equals(step.verb()) && !"mark".equals(last.verb())
                    && step.at() != last.at()) {
                assertTrue(step.at() - last.at() >= 10, "room for a sync before " + step.name());
            }
            previous = step.at();
            last = step;
            new JSONObject(step.argsJson());   // every args string parses
        }
        assertTrue(names.containsAll(List.of("wallet-restore", "archon-restore", "host-done", "guest-done")));
        int restore = indexOf(steps, "wallet-restore");
        for (String changer : new String[]{"host-credits", "guest-credits"}) {
            assertTrue(indexOf(steps, changer) < restore, changer + " is undone afterwards");
        }
        assertTrue(CoopSelfTestPlan.length() < 7 * 60, "the script is a few minutes, not an evening");
    }

    @Test
    void onlyTheHostChangesTheRules() {
        for (CoopSelfTestPlan.Step step : CoopSelfTestPlan.script(CoopSelfTestPlan.Side.GUEST)) {
            assertFalse(step.verb().startsWith("option"), step.name());
        }
    }

    @Test
    void dueRunsEachStepOnceEvenAfterALongFrame() {
        List<CoopSelfTestPlan.Step> host = CoopSelfTestPlan.script(CoopSelfTestPlan.Side.HOST);
        List<CoopSelfTestPlan.Step> ran = new ArrayList<>();
        int next = CoopSelfTestPlan.due(host, 0, CoopSelfTestPlan.SETTLE_SECONDS - 1f, ran);
        assertEquals(0, next, "nothing during the settle time");
        next = CoopSelfTestPlan.due(host, next, CoopSelfTestPlan.SETTLE_SECONDS, ran);
        assertEquals(List.of("archon-on"), names(ran));
        next = CoopSelfTestPlan.due(host, next, CoopSelfTestPlan.SETTLE_SECONDS, ran);
        assertEquals(1, ran.size(), "not twice");
        next = CoopSelfTestPlan.due(host, next, 10_000f, ran);
        assertEquals(host.size(), next);
        assertEquals(host.size(), ran.size(), "a stall runs the rest once each, in order");
        assertEquals(names(host), names(ran));
    }

    @Test
    void fitsKeepWhatTheAnalyzerComparesAndNothingElse() throws Exception {
        JSONObject ship = new JSONObject().put("memberId", "m1").put("hullId", "wolf").put("flagship", false)
                .put("hullmods", new JSONArray().put("reinforcedhull")).put("dmods", new JSONArray())
                .put("weapons", new JSONObject().put("WS0001", "lightmg")).put("wings", new JSONArray())
                .put("hullFraction", 0.75).put("officer", false).put("cr", 0.7).put("shipName", "ISS Wolf");
        JSONArray fits = CoopSelfTest.fits(new JSONObject().put("ships", new JSONArray().put(ship)));
        JSONObject row = fits.getJSONObject(0);
        assertEquals("wolf", row.getString("hullId"));
        assertEquals("reinforcedhull", row.getJSONArray("hullmods").getString(0));
        assertFalse(row.has("cr"));
        assertFalse(row.has("shipName"));
        assertEquals(0, CoopSelfTest.fits(null).length());
    }

    @Test
    void recordModeKeepsEachFileSmallSoAFlushStaysCheap() {
        assertEquals(CoopSelfTestPlan.SAMPLES_PER_CHUNK, CoopSelfTestPlan.samplesPerChunk(false));
        assertEquals(CoopSelfTestPlan.CHUNK_CHARS, CoopSelfTestPlan.chunkChars(false));
        assertTrue(CoopSelfTestPlan.samplesPerChunk(true) * CoopSelfTestPlan.SAMPLE_SECONDS <= 120f,
                "at most two minutes of samples per file");
        assertTrue(CoopSelfTestPlan.chunkChars(true) <= CoopSelfTestPlan.CHUNK_CHARS / 4);
    }

    @Test
    void fileNamesMatchWhatTheAnalyzerGlobs() {
        assertEquals("coop_selftest_123_0.json", CoopSelfTestPlan.fileName("123", 0));
        assertEquals("coop_selftest_123_markets.json", CoopSelfTestPlan.marketsFileName("123"));
    }

    @Test
    void theLoggedPathIsWhereTheGameWrites() {
        // william's Mac: the game runs in Contents/Resources/Java with saves=../../../saves.
        assertEquals("/Applications/Starsector.app/Contents/Resources/Java/../../../saves/common/x.json.data",
                CoopSelfTestPlan.commonPath("/Applications/Starsector.app/Contents/Resources/Java", "../../../saves", "x.json"));
        assertEquals("/abs/saves/common/x.json.data", CoopSelfTestPlan.commonPath("/game", "/abs/saves", "x.json"));
        assertEquals("C:/Games/saves/common/x.json.data", CoopSelfTestPlan.commonPath("K:/x", "C:\\Games\\saves", "x.json"));
        assertEquals("/game/saves/common/x.json.data", CoopSelfTestPlan.commonPath("/game/", null, "x.json"));
        assertEquals("saves/common/x.json.data", CoopSelfTestPlan.commonPath(null, null, "x.json"));
    }

    @Test
    void aBattleRowWithoutARecorderIsSafe() throws Exception {
        System.clearProperty(CoopSelfTestPlan.PROPERTY);
        CoopSelfTest.install(null);
        CoopSelfTest.battleRow(new JSONObject().put("elapsed", 0));
        assertFalse(CoopSelfTest.recording());
    }

    @Test
    void theRecorderAvoidsWhatTheScriptClassloaderRefuses() throws Exception {
        for (String name : new String[]{"CoopSelfTest", "CoopSelfTestPlan"}) {
            String source = Files.readString(Path.of("src/main/java/coop/debug/" + name + ".java"));
            assertFalse(source.contains("import java.io"), name);
            assertFalse(source.contains("java.lang.reflect"), name);
            assertFalse(source.contains("java.nio"), name);
            assertFalse(source.contains("new Thread"), name);
        }
    }

    private static int indexOf(List<CoopSelfTestPlan.Step> steps, String name) {
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).name().equals(name)) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> names(List<CoopSelfTestPlan.Step> steps) {
        List<String> out = new ArrayList<>();
        for (CoopSelfTestPlan.Step step : steps) {
            out.add(step.name());
        }
        return out;
    }
}
