package coop.joint;

import java.util.function.LongSupplier;

/**
 * Sequence numbers for the partner's map orders.
 *
 * <p>The fighting machine's {@link JointOrderAuthority} refuses, as a replay, any remote order whose
 * seq is not above the highest it has seen this battle. The partner's map, though, is rebuilt from
 * scratch whenever its dialog is requested again: every other coop dialog (reconnect, desync, the
 * marker key) outranks it, closes it and hands the slot back, and each new dialog used to start
 * counting at 1. Every order after that came back "duplicate" until the count caught up.
 *
 * <p>So the numbers come from here instead: one source for the whole game process, never lower
 * than the wall clock in milliseconds, so they also keep rising across a restart of the partner's
 * game in the middle of a battle. Pure apart from the clock it is given.
 */
public final class JointOrderSeq implements LongSupplier {

    /** The source every map in this game process shares. */
    public static final JointOrderSeq SHARED = new JointOrderSeq(System::currentTimeMillis);

    private final LongSupplier clockMillis;
    private long last;

    public JointOrderSeq(LongSupplier clockMillis) {
        this.clockMillis = clockMillis == null ? () -> 0L : clockMillis;
    }

    /** The next seq: above every seq this source has handed out, and at least the clock. */
    @Override
    public synchronized long getAsLong() {
        long clock;
        try {
            clock = clockMillis.getAsLong();
        } catch (RuntimeException ex) {
            clock = 0L;
        }
        long next = Math.max(last + 1L, clock);
        last = Math.max(1L, next);
        return last;
    }

    /** A plain counter from {@code first}, for tests that want readable seqs. */
    public static LongSupplier counterFrom(long first) {
        long[] next = {Math.max(1L, first)};
        return () -> next[0]++;
    }
}
