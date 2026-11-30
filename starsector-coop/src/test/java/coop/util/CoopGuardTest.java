package coop.util;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopGuardTest {
    private final AtomicLong now = new AtomicLong(1_000L);

    @BeforeEach
    void fakeClock() {
        CoopGuard.resetForTest();
        CoopGuard.setClockForTest(now::get);
    }

    @AfterEach
    void reset() {
        CoopGuard.resetForTest();
    }

    @Test
    void aBodyThatFinishesRunsOnceAndCountsNothing() {
        int[] ran = {0};
        assertTrue(CoopGuard.run(CoopGuardTest.class, "ok step", () -> ran[0]++));
        assertNull(CoopGuard.attempt(CoopGuardTest.class, "ok step", () -> ran[0]++));
        assertEquals(2, ran[0]);
        assertEquals(0L, CoopGuard.failureCount(CoopGuardTest.class, "ok step"));
    }

    @Test
    void aRuntimeExceptionOrLinkageErrorIsSwallowedAndHandedBack() {
        IllegalStateException failure = new IllegalStateException("test");
        assertSame(failure, CoopGuard.attempt(CoopGuardTest.class, "bad step", () -> {
            throw failure;
        }));
        assertFalse(CoopGuard.run(CoopGuardTest.class, "bad step", () -> {
            throw new NoClassDefFoundError("test");
        }));
        assertEquals("fallback", CoopGuard.call(CoopGuardTest.class, "bad step", () -> {
            throw new IllegalArgumentException("test");
        }, "fallback"));
        assertFalse(CoopGuard.test(CoopGuardTest.class, "bad step", () -> {
            throw new IllegalArgumentException("test");
        }, false));
        assertEquals(4L, CoopGuard.failureCount(CoopGuardTest.class, "bad step"));
    }

    @Test
    void anErrorThatIsNotALinkageErrorIsNotTheGuardsToSwallow() {
        // Out of memory and friends: the guard is for co-op bugs, not for the JVM falling over.
        assertThrows(AssertionError.class, () -> CoopGuard.run(CoopGuardTest.class, "jvm", () -> {
            throw new AssertionError("test");
        }));
    }

    @Test
    void theLogIsRateLimitedPerStepButEveryFailureIsCounted() {
        RuntimeException failure = new RuntimeException("test");
        assertTrue(CoopGuard.note(CoopGuardTest.class, "frame", failure), "the first failure is logged at once");
        assertFalse(CoopGuard.note(CoopGuardTest.class, "frame", failure));
        assertTrue(CoopGuard.note(CoopGuardTest.class, "other step", failure), "each step has its own limit");

        now.addAndGet(CoopGuard.LOG_INTERVAL_MILLIS - 1L);
        assertFalse(CoopGuard.note(CoopGuardTest.class, "frame", failure));
        now.addAndGet(1L);
        assertTrue(CoopGuard.note(CoopGuardTest.class, "frame", failure));

        assertEquals(4L, CoopGuard.failureCount(CoopGuardTest.class, "frame"));
        assertEquals(5L, CoopGuard.failureCount(CoopGuardTest.class));
    }

    @Test
    void noteNeverThrowsOnNullInput() {
        assertTrue(CoopGuard.note(null, null, null));
        assertEquals(1L, CoopGuard.failureCount(null, null));
    }
}
