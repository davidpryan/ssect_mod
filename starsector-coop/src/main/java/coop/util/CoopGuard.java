package coop.util;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * The one guard for code the engine calls directly: listener callbacks, input listeners, bare
 * {@code advance()} methods and the mod plugin's load and save hooks (issue #110).
 *
 * <p>An exception that leaves such a callback reaches the engine, and the engine answers it by
 * taking the whole game down. Through here a co-op bug costs one log line and the step it happened
 * in, never the game: the body runs, a {@code RuntimeException} or {@code LinkageError} out of it is
 * caught, and a WARN names the step. The same shape {@code CoopNetPump.advance} has always had.
 *
 * <p>The log is rate-limited per step (owner class plus step name), because a failure that reaches
 * here is by definition one nobody anticipated, and one that repeats every frame would otherwise
 * write a stack trace sixty times a second. The first failure is logged at once; after that at most
 * one line per {@link #LOG_INTERVAL_MILLIS}, carrying the running count.
 *
 * <p>Pass a lambda, not a method reference to another class ({@code X::y}): a method reference is
 * linked where it is written, outside the guard, so a class that will not load (a missing or stale
 * {@code coop-forks.jar}) would throw straight past it. A lambda defers that to its body.
 *
 * <p>Step names must be fixed strings, not built from data: they are the rate limiter's keys.
 * Every line reads {@code "Coop <step> failed ..."}, which is what the owed in-game check CG1 looks
 * for in {@code starsector.log}.
 */
public final class CoopGuard {
    /** Minimum gap between two log lines for the same step. */
    public static final long LOG_INTERVAL_MILLIS = 30_000L;

    /** A bound on the key table, in case a caller ever does build names from data. */
    static final int MAX_TRACKED_STEPS = 512;

    private static final Map<String, long[]> STEPS = new HashMap<>();
    private static LongSupplier clock = System::currentTimeMillis;

    private CoopGuard() {
    }

    /**
     * Runs {@code body}; a failure out of it is logged and swallowed.
     *
     * @return true when the body finished normally
     */
    public static boolean run(Class<?> owner, String step, Runnable body) {
        return attempt(owner, step, body) == null;
    }

    /**
     * {@link #run} that hands the failure back, for a caller whose next move depends on what it was
     * (the load hook's "co-op could not start" notice).
     *
     * @return null when the body finished normally, otherwise what it threw (already logged)
     */
    public static Throwable attempt(Class<?> owner, String step, Runnable body) {
        try {
            body.run();
            return null;
        } catch (RuntimeException | LinkageError ex) {
            note(owner, step, ex);
            return ex;
        }
    }

    /** Runs {@code body} and returns its value, or {@code fallback} when it threw (logged). */
    public static <T> T call(Class<?> owner, String step, Supplier<T> body, T fallback) {
        try {
            return body.get();
        } catch (RuntimeException | LinkageError ex) {
            note(owner, step, ex);
            return fallback;
        }
    }

    /** Boolean form of {@link #call} without boxing at the call site. */
    public static boolean test(Class<?> owner, String step, java.util.function.BooleanSupplier body,
                               boolean fallback) {
        try {
            return body.getAsBoolean();
        } catch (RuntimeException | LinkageError ex) {
            note(owner, step, ex);
            return fallback;
        }
    }

    /**
     * Records one failure of {@code step} and logs it unless the same step was logged less than
     * {@link #LOG_INTERVAL_MILLIS} ago. Never throws: this is the code that runs when something has
     * already gone wrong.
     *
     * @return true when this call wrote a log line
     */
    public static boolean note(Class<?> owner, String step, Throwable failure) {
        Class<?> source = owner == null ? CoopGuard.class : owner;
        String name = step == null ? "step" : step;
        long count;
        synchronized (CoopGuard.class) {
            String key = source.getName() + '|' + name;
            long[] entry = STEPS.get(key);
            if (entry == null) {
                if (STEPS.size() >= MAX_TRACKED_STEPS) {
                    STEPS.clear();
                }
                // [0] failures so far, [1] earliest time the next line may be written
                entry = new long[]{0L, Long.MIN_VALUE};
                STEPS.put(key, entry);
            }
            entry[0]++;
            long now = clock.getAsLong();
            if (now < entry[1]) {
                return false;
            }
            entry[1] = now + LOG_INTERVAL_MILLIS;
            count = entry[0];
        }
        try {
            CoopLog.warn(source, "Coop " + name + " failed (" + count + (count == 1L ? " time" : " times")
                    + " so far); skipped it, the game carries on", failure);
        } catch (RuntimeException | LinkageError ignored) {
            // No logger: there is nothing left to tell, and the caller must still get control back.
        }
        return true;
    }

    /** How often {@code step} has failed since the last reset; diagnostics and tests. */
    public static synchronized long failureCount(Class<?> owner, String step) {
        long[] entry = STEPS.get((owner == null ? CoopGuard.class : owner).getName() + '|'
                + (step == null ? "step" : step));
        return entry == null ? 0L : entry[0];
    }

    /** Total failures recorded for every step of {@code owner}; tests. */
    public static synchronized long failureCount(Class<?> owner) {
        String prefix = (owner == null ? CoopGuard.class : owner).getName() + '|';
        long total = 0L;
        for (Map.Entry<String, long[]> e : STEPS.entrySet()) {
            if (e.getKey().startsWith(prefix)) {
                total += e.getValue()[0];
            }
        }
        return total;
    }

    /** Test seam: forget every count and every log time. */
    public static synchronized void resetForTest() {
        STEPS.clear();
        clock = System::currentTimeMillis;
    }

    /** Test seam: a fake clock for the rate limiter. */
    public static synchronized void setClockForTest(LongSupplier testClock) {
        clock = testClock == null ? System::currentTimeMillis : testClock;
    }
}
