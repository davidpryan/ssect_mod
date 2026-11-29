package coop.convo;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.function.ToIntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CoopConvoKeyTest {

    /** A few LWJGL key indexes; anything else is KEY_NONE, as {@code Keyboard.getKeyIndex} answers. */
    private static final Map<String, Integer> KEYS = Map.of("L", 38, "F9", 67, "HOME", 199);
    private static final ToIntFunction<String> LOOKUP = name -> KEYS.getOrDefault(name, CoopConvoKey.KEY_NONE);

    @Test
    void theDefaultIsL() {
        CoopConvoKey key = CoopConvoKey.resolve(null, LOOKUP);
        assertEquals("L", key.name());
        assertEquals(38, key.code());
        assertEquals("L", CoopConvoKey.resolve("   ", LOOKUP).name());
    }

    @Test
    void aConfiguredNameIsReadInAnyCase() {
        CoopConvoKey key = CoopConvoKey.resolve(" f9 ", LOOKUP);
        assertEquals("F9", key.name());
        assertEquals(67, key.code());
    }

    @Test
    void anUnknownNameFallsBackToL() {
        CoopConvoKey key = CoopConvoKey.resolve("NOT_A_KEY", LOOKUP);
        assertEquals("L", key.name());
        assertEquals(38, key.code());
    }

    @Test
    void aLookupThatThrowsLeavesTheKeyUnbound() {
        CoopConvoKey key = CoopConvoKey.resolve("L", name -> {
            throw new IllegalStateException("no keyboard");
        });
        assertEquals(CoopConvoKey.KEY_NONE, key.code());
    }
}
