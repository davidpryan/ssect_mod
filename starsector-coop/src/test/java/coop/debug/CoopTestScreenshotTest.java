package coop.debug;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The runner's screenshot slot without a GL context: arm, take, fetch, miss, and what it may load. */
class CoopTestScreenshotTest {

    @AfterEach
    void reset() {
        CoopTestScreenshot.reset();
    }

    @Test
    void anArmedShotIsPendingUntilAFrameTakesIt() {
        CoopTestScreenshot.Request r = CoopTestScreenshot.arm("teleport-before", 1280, 0.8f, 1_000L);
        assertTrue(CoopTestScreenshot.isArmed());
        assertEquals("pending", CoopTestScreenshot.fetch(r.id(), 1_100L).state());
        assertEquals(r, CoopTestScreenshot.take(1_100L, 0L));
        assertFalse(CoopTestScreenshot.isArmed());
        assertNull(CoopTestScreenshot.take(1_200L, 0L), "one frame takes it, not two");
        CoopTestScreenshot.finish(r, "campaign", 1280, 800, 2560, 1600, "AAAA", 1_120L);
        CoopTestScreenshot.Shot shot = CoopTestScreenshot.fetch(r.id(), 1_200L);
        assertEquals("ready", shot.state());
        assertEquals("teleport-before", shot.label());
        assertEquals(2560, shot.sourceWidth());
        assertEquals("AAAA", shot.jpegBase64());
        assertEquals("ready", CoopTestScreenshot.fetch(r.id(), 1_300L).state(), "a retried fetch still answers");
    }

    @Test
    void theEarlyBattleLayerWaitsItsGraceBeforeTakingTheShot() {
        CoopTestScreenshot.arm("battle", 1280, 0.8f, 1_000L);
        assertNull(CoopTestScreenshot.take(1_000L + CoopTestScreenshot.LATE_GRACE_MILLIS - 1, CoopTestScreenshot.LATE_GRACE_MILLIS));
        assertTrue(CoopTestScreenshot.take(1_000L + CoopTestScreenshot.LATE_GRACE_MILLIS, CoopTestScreenshot.LATE_GRACE_MILLIS) != null);
    }

    @Test
    void aShotNoFrameDrewIsReportedMissedNotLeftPending() {
        CoopTestScreenshot.Request r = CoopTestScreenshot.arm("title", 1280, 0.8f, 0L);
        CoopTestScreenshot.Shot shot = CoopTestScreenshot.fetch(r.id(), CoopTestScreenshot.MISS_AFTER_MILLIS);
        assertEquals("missed", shot.state());
        assertTrue(shot.error().contains("no frame drew it"), shot.error());
        assertFalse(CoopTestScreenshot.isArmed());
    }

    @Test
    void aNewArmReplacesAnUntakenOneAndOnlyTheNewestFewAreKept() {
        CoopTestScreenshot.Request first = CoopTestScreenshot.arm("a", 1280, 0.8f, 0L);
        CoopTestScreenshot.Request second = CoopTestScreenshot.arm("b", 1280, 0.8f, 10L);
        assertEquals("missed", CoopTestScreenshot.fetch(first.id(), 20L).state());
        assertEquals("pending", CoopTestScreenshot.fetch(second.id(), 20L).state());
        for (int i = 0; i < CoopTestScreenshot.KEEP_SHOTS + 1; i++) {
            CoopTestScreenshot.Request r = CoopTestScreenshot.arm("n" + i, 1280, 0.8f, 30L);
            CoopTestScreenshot.fail(CoopTestScreenshot.take(30L, 0L), "campaign", "no framebuffer blit", 31L);
        }
        assertEquals("unknown", CoopTestScreenshot.fetch(first.id(), 40L).state());
    }

    @Test
    void widthQualityAndLabelAreKeptInRange() {
        assertEquals(CoopTestScreenshot.MIN_WIDTH, CoopTestScreenshot.clampWidth(10));
        assertEquals(CoopTestScreenshot.MAX_WIDTH, CoopTestScreenshot.clampWidth(100_000));
        assertEquals(1280, CoopTestScreenshot.clampWidth(1281));
        assertEquals(CoopTestScreenshot.DEFAULT_QUALITY, CoopTestScreenshot.clampQuality(Float.NaN));
        assertEquals(CoopTestScreenshot.MAX_QUALITY, CoopTestScreenshot.clampQuality(5f));
        assertEquals("03-teleport-before", CoopTestScreenshot.cleanLabel("03 teleport/before"));
        assertEquals("a-b", CoopTestScreenshot.cleanLabel("a / b"));
        assertEquals("etc", CoopTestScreenshot.cleanLabel("../etc"));
        assertEquals(CoopTestScreenshot.MAX_LABEL_CHARS, CoopTestScreenshot.cleanLabel("x".repeat(200)).length());
    }

    @Test
    void theVerbsArmAndAnswerAndRefuseOutOfRangeAsks() throws JSONException {
        JSONObject armed = CoopTestDrive.screenshot(new JSONObject().put("label", "join prompt"), null);
        assertEquals("join-prompt", armed.getString("label"));
        assertFalse(armed.getBoolean("battleLayer"), "no battle on screen in a unit test");
        JSONObject got = CoopTestDrive.screenshotget(new JSONObject().put("id", armed.getInt("id")), null);
        assertEquals("pending", got.getString("state"));
        assertFalse(got.has("jpegBase64"));
        assertThrows(IllegalArgumentException.class, () -> CoopTestDrive.screenshot(new JSONObject().put("width", 50), null));
        assertThrows(IllegalArgumentException.class, () -> CoopTestDrive.screenshot(new JSONObject().put("quality", 2.0), null));
        assertThrows(IllegalArgumentException.class, () -> CoopTestDrive.screenshotget(new JSONObject(), null));
    }

    @Test
    void theVerbsAnswerToTheRunnerAndDuringABattle() {
        for (String verb : new String[]{"screenshot", "screenshotget", "notice", "burst", "burstget"}) {
            assertTrue(CoopBridgeAccess.TEST_VERBS.contains(verb), verb);
            assertTrue(CoopBridgeAccess.COMBAT_VERBS.contains(verb), verb);
        }
    }

    /** The RC9 script classloader's java.io allow-list (see docs/starsector-runtime-limitations.md). */
    private static final Set<String> ALLOWED_JAVA_IO = Set.of("BufferedInputStream", "BufferedReader",
            "FilterInputStream", "InputStreamReader", "Reader", "Serializable", "InvalidClassException",
            "ObjectStreamException", "InputStream", "IOException", "PrintStream", "PrintWriter",
            "ByteArrayInputStream", "FilterOutputStream", "OutputStream", "Closeable", "Flushable",
            "StringReader", "FileReader");

    @Test
    void theScreenshotSourcesUseOnlyWhatTheGameLetsAModLoad() throws IOException {
        Pattern javaIo = Pattern.compile("java\\.io\\.([A-Za-z]+)");
        List<String> offenders = new ArrayList<>();
        for (String name : List.of("CoopTestScreenshot", "CoopTestScreenshotHook", "CoopTestScreenshotCombatPlugin",
                "CoopTestBurst", "CoopTestBurstFrame", "CoopTestCampaign")) {
            Path p = Path.of("src/main/java/coop/debug/" + name + ".java");
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Matcher m = javaIo.matcher(text);
            while (m.find()) {
                if (!ALLOWED_JAVA_IO.contains(m.group(1))) {
                    offenders.add(name + ": java.io." + m.group(1));
                }
            }
            for (String banned : List.of("ByteArrayOutputStream", "java.lang.reflect", "java.nio.file", "ImageIO.write(",
                    "Thread(", "java.awt.Robot", "Toolkit")) {
                if (text.contains(banned)) {
                    offenders.add(name + ": " + banned);
                }
            }
        }
        assertEquals(List.of(), offenders, "the game's script classloader refuses these, or they reach past the game");
    }
}
