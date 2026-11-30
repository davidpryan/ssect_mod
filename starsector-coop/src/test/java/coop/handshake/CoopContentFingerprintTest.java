package coop.handshake;

import org.json.JSONArray;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopContentFingerprintTest {

    private static Map<String, List<String>> content(List<String> hulls, List<String> weapons) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        out.put("hulls", hulls);
        out.put("weapons", weapons);
        return out;
    }

    @Test
    void orderWithinACategoryDoesNotMatter() {
        assertEquals(CoopContentFingerprint.compute(content(List.of("a:10:500", "b:5:300"), List.of("w:4"))),
                CoopContentFingerprint.compute(content(List.of("b:5:300", "a:10:500"), List.of("w:4"))));
    }

    @Test
    void aChangedStatNamesItsCategoryOnly() {
        String host = CoopContentFingerprint.compute(content(List.of("a:10:500"), List.of("w:4")));
        String guest = CoopContentFingerprint.compute(content(List.of("a:12:500"), List.of("w:4")));
        List<String> lines = CoopContentFingerprint.diff(host, guest);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).startsWith("content hulls:"), lines.get(0));
    }

    @Test
    void matchingContentHasNoDiff() {
        String fp = CoopContentFingerprint.compute(content(List.of("a"), List.of()));
        assertTrue(CoopContentFingerprint.diff(fp, fp).isEmpty());
    }

    @Test
    void nexerelinConfigIsItsOwnCategoryAndOnlyWhenPresent() {
        String base = CoopContentFingerprint.compute(content(List.of("a"), List.of("w")));
        assertEquals(base, CoopContentFingerprint.withNexConfig(base, List.of()));
        String host = CoopContentFingerprint.withNexConfig(base, List.of("maxAgents=2", "baseTariffMult=0.6"));
        String guest = CoopContentFingerprint.withNexConfig(base, List.of("maxAgents=3", "baseTariffMult=0.6"));
        assertTrue(CoopContentFingerprint.diff(host, host).isEmpty());
        List<String> lines = CoopContentFingerprint.diff(host, guest);
        assertEquals(1, lines.size());
        assertTrue(lines.get(0).startsWith("content " + CoopContentFingerprint.NEX_CONFIG_CATEGORY + ":"),
                lines.get(0));
        assertTrue(lines.get(0).contains("LunaLib"), lines.get(0));
    }

    @Test
    void anOlderPeerIsOneLine() {
        String fp = CoopContentFingerprint.compute(content(List.of("a"), List.of()));
        assertEquals(1, CoopContentFingerprint.diff(fp, CoopContentFingerprint.NOT_REPORTED).size());
    }

    @Test
    void theManifestCarriesItThroughJson() {
        CoopHandshakeManifest manifest = new CoopHandshakeManifest("0.98a-RC8", "1", "abc", "f1", List.of(),
                "hulls=0123456789ab/3");
        assertEquals("hulls=0123456789ab/3",
                CoopHandshakeManifest.fromJson(manifest.toJson()).contentFingerprint());
        CoopHandshakeManifest other = new CoopHandshakeManifest("0.98a-RC8", "1", "abc", "f1", List.of(),
                "hulls=ffffffffffff/3");
        assertEquals(1, CoopHandshakeDiff.compare(manifest, other).lines().size());
    }

    @Test
    void sharedRulesAreReadAsValuesWhicheverWayTheFileSpelledANumber() throws Exception {
        Map<String, Object> host = new HashMap<>();
        host.put("stabilityBaseValue", 5);
        host.put("maxIndustries", new JSONArray("[1,1,1,2,3,4,4,5,6,7,8]"));
        host.put("xpGainMult", 0.75);
        Map<String, Object> guest = new HashMap<>(host);
        guest.put("stabilityBaseValue", 5.0);
        guest.put("maxIndustries", new JSONArray("[1.0,1,1,2,3,4,4,5,6,7,8]"));

        List<String> rules = CoopContentFingerprint.rules(host::get);
        assertEquals(CoopContentFingerprint.SHARED_RULE_KEYS.size(), rules.size());
        assertTrue(rules.contains("stabilityBaseValue=5"), rules.toString());
        assertTrue(rules.contains("maxIndustries=[1,1,1,2,3,4,4,5,6,7,8]"), rules.toString());
        assertTrue(rules.contains("xpGainMult=0.75"), rules.toString());
        assertTrue(rules.contains("playerMaxLevel="), "a key the file lacks is empty on both sides");
        assertEquals(rules, CoopContentFingerprint.rules(guest::get));
    }

    @Test
    void aChangedSharedRuleRefusesAndSaysWhereToLook() {
        Map<String, Object> host = new HashMap<>(Map.of("playerMaxLevel", 15));
        Map<String, Object> guest = new HashMap<>(Map.of("playerMaxLevel", 20));
        Map<String, List<String>> h = content(List.of("a"), List.of());
        h.put("rules", CoopContentFingerprint.rules(host::get));
        Map<String, List<String>> g = content(List.of("a"), List.of());
        g.put("rules", CoopContentFingerprint.rules(guest::get));

        List<String> lines = CoopContentFingerprint.diff(CoopContentFingerprint.compute(h),
                CoopContentFingerprint.compute(g));
        assertEquals(1, lines.size(), lines.toString());
        assertTrue(lines.get(0).startsWith("content rules:"), lines.get(0));
        assertTrue(lines.get(0).contains("settings.json") && lines.get(0).contains("Coop shared rules"),
                lines.get(0));
    }

    @Test
    void aSettingThatCannotBeReadIsAMarkNotAFailure() {
        List<String> rules = CoopContentFingerprint.rules(key -> {
            throw new IllegalStateException("no settings");
        });
        assertEquals("stabilityBaseValue=?", rules.get(0));
    }
}
