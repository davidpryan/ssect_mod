package coop.campaign;

import coop.campaign.CoopWalletReason.Cause;
import coop.campaign.CoopWalletReason.Code;
import coop.campaign.CoopWalletReason.Part;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * #85: says what a wallet change the shared treasury just noticed was for.
 *
 * <p>The treasury does not intercept the game's payments; it sees the wallet differ from one frame
 * to the next ({@link CoopSharedTreasury#tick}). So the code that knows why money moved (a market
 * transaction, a bounty paid for the partner's kill, the month end) leaves a <em>hint</em> here at
 * the moment it happens, and the next difference the treasury sees takes it. In the game both happen
 * inside the same frame: vanilla writes the wallet and calls its listeners in one call, and the
 * treasury ticks once a frame from the pump.
 *
 * <p>The rules, in order:
 * <ol>
 *   <li>A month end splits the difference: the salaries and upkeep the settled report shows are one
 *       part, everything else that moved at the month end (colony income, the colony split, debt)
 *       the other.</li>
 *   <li>A hint whose amount is exactly the difference takes it.</li>
 *   <li>Several hints whose amounts add up to the difference take one part each.</li>
 *   <li>Otherwise the newest hint takes it all: the amount a listener reports can differ from the
 *       wallet's change (tariffs, rounding).</li>
 *   <li>Otherwise the context: docked at a market, in a conversation.</li>
 *   <li>Otherwise {@link CoopWalletReason#UNKNOWN}.</li>
 * </ol>
 * A hint lives {@link #HINT_TTL_MILLIS} and is used once, so a hint with no wallet change behind it
 * (a free trade, a replayed transaction) cannot label a later, unrelated one.
 *
 * <p>Pure: the clock is passed in.
 */
public final class CoopWalletCauses {

    /** How long a hint waits for its wallet change. Far longer than a frame; far shorter than a trip. */
    static final long HINT_TTL_MILLIS = 4_000L;
    /** How long a month end keeps labelling changes, for a write that lands a frame late. */
    static final long MONTH_TTL_MILLIS = 2_000L;
    /** Bound on queued hints; a burst past it drops the oldest. */
    static final int MAX_HINTS = 16;

    private record Hint(Cause cause, long amount, long atMillis) {
    }

    private final List<Hint> hints = new ArrayList<>();
    private boolean monthArmed;
    private long monthAtMillis;
    private long monthSalaries;
    private boolean monthColonies;

    /**
     * Something is about to move, or just moved, the wallet.
     *
     * @param expected the signed change it should make, or {@code 0} when it is not known
     */
    public synchronized void note(Cause cause, long expected, long nowMillis) {
        if (cause == null) {
            return;
        }
        hints.add(new Hint(cause, expected, nowMillis));
        while (hints.size() > MAX_HINTS) {
            hints.remove(0);
        }
    }

    /**
     * The month just settled.
     *
     * @param salaries the settled report's costs outside the colonies (crew, officers, admins,
     *                 storage, production), as a positive cost
     * @param colonies whether the report had colonies, so the rest is labelled colony income
     */
    public synchronized void noteMonthEnd(long salaries, boolean colonies, long nowMillis) {
        monthArmed = true;
        monthAtMillis = nowMillis;
        monthSalaries = salaries;
        monthColonies = colonies;
    }

    /** Forget every hint (session end, policy off). */
    public synchronized void clear() {
        hints.clear();
        monthArmed = false;
    }

    /** Hints still waiting; tests and the bridge. */
    public synchronized int pendingHints() {
        return hints.size();
    }

    /**
     * Splits one wallet change into labelled parts that add up to it exactly.
     *
     * @param context what the player is doing right now (at a market, in a conversation), or null
     */
    public synchronized List<Part> attribute(long diff, long nowMillis, Cause context) {
        List<Part> parts = new ArrayList<>();
        if (diff == 0L) {
            return parts;
        }
        expire(nowMillis);
        if (monthArmed) {
            long rest = diff;
            if (monthSalaries != 0L) {
                parts.add(new Part(-monthSalaries, Cause.of(Code.SALARY)));
                rest += monthSalaries;
                monthSalaries = 0L; // once; a late write in the same month end is the other part
            }
            if (rest != 0L) {
                parts.add(new Part(rest, Cause.of(monthColonies ? Code.COLONY : Code.MONTH)));
            }
            return parts;
        }
        for (Iterator<Hint> it = hints.iterator(); it.hasNext(); ) {
            Hint hint = it.next();
            if (hint.amount() == diff) {
                it.remove();
                parts.add(new Part(diff, hint.cause()));
                return parts;
            }
        }
        long sum = 0L;
        int counted = 0;
        for (Hint hint : hints) {
            if (hint.amount() != 0L) {
                sum += hint.amount();
                counted++;
            }
        }
        if (counted > 1 && sum == diff) {
            for (Iterator<Hint> it = hints.iterator(); it.hasNext(); ) {
                Hint hint = it.next();
                if (hint.amount() != 0L) {
                    parts.add(new Part(hint.amount(), hint.cause()));
                    it.remove();
                }
            }
            return parts;
        }
        if (!hints.isEmpty()) {
            Hint newest = hints.remove(hints.size() - 1);
            parts.add(new Part(diff, newest.cause()));
            return parts;
        }
        parts.add(new Part(diff, context == null ? CoopWalletReason.UNKNOWN : context));
        return parts;
    }

    private void expire(long nowMillis) {
        hints.removeIf(hint -> nowMillis - hint.atMillis() > HINT_TTL_MILLIS || nowMillis < hint.atMillis());
        if (monthArmed && (nowMillis - monthAtMillis > MONTH_TTL_MILLIS || nowMillis < monthAtMillis)) {
            monthArmed = false;
        }
    }
}
