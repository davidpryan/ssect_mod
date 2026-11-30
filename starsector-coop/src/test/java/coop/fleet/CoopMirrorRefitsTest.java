package coop.fleet;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopMirrorRefitsTest {

    private static Map<String, String> fleet(String... pairs) {
        Map<String, String> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put(pairs[i], pairs[i + 1]);
        }
        return out;
    }

    @Test
    void detailsWithEveryDelimiterRoundTrip() {
        Map<String, String> in = fleet("m1", "eagle|a\\b|c\nd", "m2", "", "m|3", "x");
        assertEquals(in, CoopMirrorRefits.decode(CoopMirrorRefits.encode(in)));
    }

    @Test
    void anEmptyFleetIsAnEmptyBody() {
        assertEquals("", CoopMirrorRefits.encode(Map.of()));
        assertTrue(CoopMirrorRefits.decode("").isEmpty());
    }

    @Test
    void malformedBodiesThrow() {
        assertThrows(IllegalArgumentException.class, () -> CoopMirrorRefits.decode("onlyone"));
        assertThrows(IllegalArgumentException.class, () -> CoopMirrorRefits.decode("|x"));
    }

    @Test
    void sendsOnChangeAndResendsEveryMinute() {
        CoopMirrorRefits refits = new CoopMirrorRefits();
        Map<String, String> a = fleet("m1", "x");
        assertNotNull(refits.bodyToSend(a, 0L));
        assertNull(refits.bodyToSend(a, 5_000L));
        assertNotNull(refits.bodyToSend(fleet("m1", "y"), 10_000L));
        assertNull(refits.bodyToSend(fleet("m1", "y"), 30_000L));
        assertNotNull(refits.bodyToSend(fleet("m1", "y"), 10_000L + CoopMirrorRefits.RESEND_MILLIS));
    }

    @Test
    void checksAreThrottledAndResetSendsAgain() {
        CoopMirrorRefits refits = new CoopMirrorRefits();
        assertTrue(refits.dueForCheck(0L));
        assertFalse(refits.dueForCheck(1_000L));
        assertTrue(refits.dueForCheck(CoopMirrorRefits.CHECK_MILLIS));
        Map<String, String> a = fleet("m1", "x");
        refits.bodyToSend(a, 0L);
        refits.reset();
        assertNotNull(refits.bodyToSend(a, 1L));
    }

    @Test
    void aNewSessionSendsTheUnchangedSetAtOnce() {
        CoopMirrorRefits refits = new CoopMirrorRefits();
        Map<String, String> a = fleet("m1", "x");
        assertTrue(refits.noteSession("session-a"));
        assertTrue(refits.dueForCheck(0L));
        assertNotNull(refits.bodyToSend(a, "m1", 0L));
        assertFalse(refits.noteSession("session-a"), "the same session changes nothing");
        assertNull(refits.bodyToSend(a, "m1", 1_000L));

        assertTrue(refits.noteSession("session-b"));
        assertTrue(refits.dueForCheck(1_500L), "the next frame checks, not five seconds later");
        assertNotNull(refits.bodyToSend(a, "m1", 1_500L),
                "the new session's partner holds none of the loadouts, so the same set goes out");
    }

    @Test
    void aResumeResetSendsTheUnchangedSetOnTheNextFrame() {
        CoopMirrorRefits refits = new CoopMirrorRefits();
        refits.noteSession("session-a");
        Map<String, String> a = fleet("m1", "x");
        assertTrue(refits.dueForCheck(0L));
        assertNotNull(refits.bodyToSend(a, "m1", 0L));
        assertFalse(refits.dueForCheck(1_000L));

        refits.reset();

        assertFalse(refits.noteSession("session-a"), "a resume keeps its session id");
        assertTrue(refits.dueForCheck(1_000L));
        String body = refits.bodyToSend(a, "m1", 1_000L);
        assertNotNull(body);
        assertEquals("m1", CoopMirrorRefits.flagshipOf(body), "the flagship line rides along again");
    }

    @Test
    void theFlagshipRidesAlongAndStaysOutOfTheLoadouts() {
        Map<String, String> in = fleet("m1", "x", "m2", "y");
        String body = CoopMirrorRefits.encode(in, "m2");
        assertEquals("m2", CoopMirrorRefits.flagshipOf(body));
        assertEquals(in, CoopMirrorRefits.decode(body));
        assertNull(CoopMirrorRefits.flagshipOf(CoopMirrorRefits.encode(in)));
        assertNull(CoopMirrorRefits.flagshipOf(""));
        assertNull(CoopMirrorRefits.flagshipOf(null));
    }

    @Test
    void aFleetOfOneFlagshipWithNoLoadoutsStillNamesIt() {
        String body = CoopMirrorRefits.encode(Map.of(), "m9");
        assertEquals("m9", CoopMirrorRefits.flagshipOf(body));
        assertTrue(CoopMirrorRefits.decode(body).isEmpty());
    }

    /** A receiver from before the flagship line reads it as a refit for a member no ship has. */
    @Test
    void anOlderReceiverSeesOnlyAnUnknownMember() {
        String body = CoopMirrorRefits.encode(fleet("m1", "x"), "m1");
        String[] lines = body.split("\n", -1);
        assertEquals(2, lines.length);
        assertTrue(lines[0].startsWith(CoopMirrorRefits.FLAGSHIP_LINE + "|"));
    }

    @Test
    void aChangedFlagshipIsSentAtOnce() {
        CoopMirrorRefits refits = new CoopMirrorRefits();
        Map<String, String> a = fleet("m1", "x", "m2", "y");
        assertNotNull(refits.bodyToSend(a, "m1", 0L));
        assertNull(refits.bodyToSend(a, "m1", 5_000L));
        assertNotNull(refits.bodyToSend(a, "m2", 10_000L));
    }
}
