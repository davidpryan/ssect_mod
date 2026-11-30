package coop.ui;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Archon track: the partner's recent moves - jumps, battles, docking - as the "Coop Partner" intel
 * entry lists them, plus the rule for which of those also become a feed notice.
 *
 * <p>Pure and engine-free: {@link #diff} compares two {@link CoopPartnerStatus} readings and says what
 * changed; {@link CoopPartnerWatch} stamps the lines with the campaign date and keeps the last
 * {@link #CAPACITY} here. The log lives for one game load (it is UI, not save state).
 *
 * <p>Only two events reach the message feed, and only when the shared place is a star system: the
 * partner arriving in your system and leaving it. Battles already have their own banners
 * ({@code CoopBattleBridge}), gifts theirs ({@code CoopCreditTransfer}), and a jump between two
 * systems neither of you is in is not news worth a line. Each line goes out at most once per
 * {@link #FEED_REPEAT_MILLIS} ({@link #allowFeed}).
 */
public final class CoopPartnerLog {

    /** How many entries the intel page shows. */
    public static final int CAPACITY = 12;

    /** One change worth noting. */
    public enum Kind {
        ARRIVED_HERE,
        LEFT_HERE,
        MOVED,
        BATTLE_STARTED,
        BATTLE_ENDED,
        VISITED
    }

    /**
     * One change.
     *
     * @param kind     what happened
     * @param line     the intel page's line, without the date
     * @param feedLine the message-feed line, or "" when this change is not announced
     */
    public record Event(Kind kind, String line, String feedLine) {
        public Event {
            line = line == null ? "" : line;
            feedLine = feedLine == null ? "" : feedLine;
        }
    }

    /**
     * A dated log entry.
     *
     * @param base  the line as first logged
     * @param count how many times in a row it was logged, at least 1
     */
    public record Entry(String date, String base, int count) {
        public Entry {
            date = date == null ? "" : date;
            base = base == null ? "" : base;
            count = Math.max(1, count);
        }

        public Entry(String date, String line) {
            this(date, line, 1);
        }

        /** The line as the page shows it: {@code Visited Jangala}, or {@code Visited Jangala (x3)}. */
        public String line() {
            return count <= 1 ? base : base + " (x" + count + ")";
        }
    }

    /**
     * The same feed line (same partner, same kind, same system) is posted at most once in this long,
     * wall clock, so a partner hopping in and out at a jump point does not repeat it. The Recent list
     * still records every move, and the HUD partner line stays live.
     */
    public static final long FEED_REPEAT_MILLIS = 120_000L;

    private final Deque<Entry> entries = new ArrayDeque<>();
    /** Feed line to the wall clock it was last posted at. */
    private final Map<String, Long> feedPostedAt = new HashMap<>();

    /**
     * Adds one entry at the front, dropping the oldest past {@link #CAPACITY}. A line identical to the
     * newest entry's is merged into it instead, as {@code Visited Jangala (x3)} with the newer date,
     * so a partner docking at one market again and again does not push everything else out.
     */
    public synchronized void add(String date, String line) {
        if (line == null || line.isEmpty()) {
            return;
        }
        Entry newest = entries.peekFirst();
        if (newest != null && newest.base().equals(line)) {
            entries.removeFirst();
            entries.addFirst(new Entry(date, line, newest.count() + 1));
            return;
        }
        entries.addFirst(new Entry(date, line));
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
        feedPostedAt.clear();
    }

    /**
     * Whether {@code feedLine} may go to the message feed now: not posted within
     * {@link #FEED_REPEAT_MILLIS}. A yes counts as posted.
     */
    public synchronized boolean allowFeed(String feedLine, long nowMillis) {
        if (feedLine == null || feedLine.isEmpty()) {
            return false;
        }
        Long last = feedPostedAt.get(feedLine);
        if (last != null && nowMillis - last < FEED_REPEAT_MILLIS && nowMillis >= last) {
            return false;
        }
        feedPostedAt.put(feedLine, nowMillis);
        return true;
    }

    /**
     * What changed between two readings of the partner.
     *
     * @param before       the last reading that located the partner (for the place), or null
     * @param after        this reading, or null
     * @param lastActivity the activity of the reading just before this one (located or not)
     * @param myLocationId the engine id of this player's location now
     * @param myInSystem   this player is in a star system (not hyperspace), so arrivals are news
     */
    public static List<Event> diff(CoopPartnerStatus before, CoopPartnerStatus after,
                                   CoopPartnerStatus.Activity lastActivity, String myLocationId,
                                   boolean myInSystem) {
        return diff(before, after, lastActivity, "", "", myLocationId, myInSystem);
    }

    /**
     * {@link #diff(CoopPartnerStatus, CoopPartnerStatus, CoopPartnerStatus.Activity, String, boolean)}
     * with what a battle that just ended was against and how it went, for its log line.
     *
     * @param lastBattleEnemy the enemy the partner was fighting while the battle ran, or ""
     * @param battleOutcome   the bridge's worded outcome ("won the battle"), or "" when unknown
     */
    public static List<Event> diff(CoopPartnerStatus before, CoopPartnerStatus after,
                                   CoopPartnerStatus.Activity lastActivity, String lastBattleEnemy,
                                   String battleOutcome, String myLocationId, boolean myInSystem) {
        List<Event> out = new ArrayList<>();
        if (after == null) {
            return out;
        }
        String who = after.name();
        if (before != null && before.located() && after.located()
                && !before.locationId().isEmpty() && !after.locationId().isEmpty()
                && !before.locationId().equals(after.locationId())) {
            String mine = myLocationId == null ? "" : myLocationId;
            String place = placeWord(after);
            if (myInSystem && after.locationId().equals(mine)) {
                out.add(new Event(Kind.ARRIVED_HERE, "Arrived in " + place + ", where you are",
                        "Coop: " + who + " arrived in " + place + "."));
            } else if (myInSystem && before.locationId().equals(mine)) {
                out.add(new Event(Kind.LEFT_HERE, "Left " + placeWord(before) + " for " + place,
                        "Coop: " + who + " left " + placeWord(before) + "."));
            } else {
                out.add(new Event(Kind.MOVED, after.inHyperspace() ? "Entered hyperspace"
                        : "Jumped to " + place, ""));
            }
        }
        CoopPartnerStatus.Activity was = lastActivity == null ? CoopPartnerStatus.Activity.NONE : lastActivity;
        CoopPartnerStatus.Activity now = after.activity();
        if (was != CoopPartnerStatus.Activity.IN_BATTLE && now == CoopPartnerStatus.Activity.IN_BATTLE) {
            out.add(new Event(Kind.BATTLE_STARTED, after.activityDetail().isEmpty()
                    ? "Started a battle" : "Started a battle with " + after.activityDetail(), ""));
        } else if (was == CoopPartnerStatus.Activity.IN_BATTLE && now != CoopPartnerStatus.Activity.IN_BATTLE) {
            out.add(new Event(Kind.BATTLE_ENDED, battleEndedLine(lastBattleEnemy, battleOutcome), ""));
        }
        // The dock, its shop and its hire desk are one visit; colony management is no place.
        if (now.atPlace() && !was.atPlace() && !after.activityDetail().isEmpty()) {
            out.add(new Event(Kind.VISITED, "Visited " + after.activityDetail(), ""));
        }
        return out;
    }

    /**
     * "Won the battle with Pirate Raiders", "Lost the battle with ..", "Disengaged from ..",
     * "Battle with Pirate Raiders over", or "Battle over" when neither is known.
     */
    static String battleEndedLine(String enemy, String outcome) {
        String foe = enemy == null ? "" : enemy.trim();
        String how = outcome == null ? "" : outcome.trim();
        if (how.isEmpty()) {
            return foe.isEmpty() ? "Battle over" : "Battle with " + foe + " over";
        }
        String phrase = Character.toUpperCase(how.charAt(0)) + how.substring(1);
        if (foe.isEmpty()) {
            return phrase;
        }
        return phrase + ("disengaged".equals(how) ? " from " : " with ") + foe;
    }

    private static String placeWord(CoopPartnerStatus status) {
        if (status.inHyperspace()) {
            return "hyperspace";
        }
        return status.locationName().isEmpty() ? "another system" : status.locationName();
    }
}
