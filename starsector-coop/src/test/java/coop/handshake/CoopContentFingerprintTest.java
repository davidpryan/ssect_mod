package coop.handshake;

import org.junit.jupiter.api.Test;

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
}
