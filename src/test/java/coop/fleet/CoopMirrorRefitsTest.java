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
}
