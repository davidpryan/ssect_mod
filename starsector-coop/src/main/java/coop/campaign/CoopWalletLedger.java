package coop.campaign;

import coop.campaign.CoopWalletReason.Cause;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;

/**
 * #85: the last {@link #CAPACITY} changes of the shared wallet, as the "Coop Partner" intel entry
 * lists them: date, player, amount and cause. Both players' changes go in, each under the name of
 * the player who made it, so both lists read the same.
 *
 * <p>Month-end lines ({@link CoopWalletReason.Code#summedPerDay}) are summed into one line per kind
 * and day, across both players: each engine banks its own share of the shared colonies and pays its
 * own fleet, and the wallet's story is one colony income and one salary bill. A line summed from
 * both players is named {@link #BOTH}.
 *
 * <p>The list lives for one game load (it is UI, not save state), like {@code CoopPartnerLog}.
 * Pure: names and dates are passed in.
 */
public final class CoopWalletLedger {

    /** How many changes the list keeps. */
    public static final int CAPACITY = 20;

    /** The player of a line summed from both players' changes. */
    public static final String BOTH = "Both";

    /** One line. */
    public record Entry(String date, String player, long amount, Cause cause) {
        public Entry {
            date = date == null ? "" : date;
            player = player == null || player.isBlank() ? "?" : player.trim();
            cause = cause == null ? CoopWalletReason.UNKNOWN : cause;
        }

        /** "Alice  -40,000  Bought Onslaught at Jangala", without the date. */
        public String line() {
            return player + "  " + CoopWalletReason.signedCredits(amount) + "  " + cause.describe();
        }
    }

    private static final CoopWalletLedger LIVE = new CoopWalletLedger();

    /** The list the game shows. */
    public static CoopWalletLedger live() {
        return LIVE;
    }

    private final LinkedList<Entry> entries = new LinkedList<>();

    /** Adds one change at the front (or into today's line of the same month-end kind). */
    public synchronized void add(String date, String player, long amount, Cause cause) {
        if (amount == 0L) {
            return;
        }
        Entry entry = new Entry(date, player, amount, cause);
        if (entry.cause().code().summedPerDay()) {
            for (Iterator<Entry> it = entries.iterator(); it.hasNext(); ) {
                Entry old = it.next();
                if (old.cause().code() == entry.cause().code() && old.date().equals(entry.date())) {
                    it.remove();
                    String who = old.player().equals(entry.player()) ? old.player() : BOTH;
                    entry = new Entry(entry.date(), who, old.amount() + entry.amount(), entry.cause());
                    break;
                }
            }
            if (entry.amount() == 0L) {
                return;
            }
        }
        entries.addFirst(entry);
        while (entries.size() > CAPACITY) {
            entries.removeLast();
        }
    }

    /** Newest first. */
    public synchronized List<Entry> entries() {
        return new ArrayList<>(entries);
    }

    public synchronized void clear() {
        entries.clear();
    }

    /**
     * The feed line for a partner's change, or {@code ""} when it is under the player's threshold
     * ({@code coop.wallet.feedThreshold}; zero or less turns the lines off).
     */
    public static String feedLine(String player, long amount, Cause cause, long threshold) {
        if (threshold <= 0L || amount == 0L || Math.abs(amount) < threshold) {
            return "";
        }
        String who = player == null || player.isBlank() ? "Your partner" : player.trim();
        Cause why = cause == null ? CoopWalletReason.UNKNOWN : cause;
        return "Shared wallet: " + who + " " + CoopWalletReason.signedCredits(amount) + " credits ("
                + why.describe() + ").";
    }
}
