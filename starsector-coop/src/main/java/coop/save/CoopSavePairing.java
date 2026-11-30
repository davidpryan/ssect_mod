package coop.save;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Which save did each of you load? The check that the two games resume from the same point.
 *
 * <p><b>The gap it closes.</b> The seed lock proves the two saves are the same campaign (campaign id,
 * seed, structural fingerprint), but every save of one campaign passes those three alike. A guest
 * who loaded last week's save, or a host who loaded an older slot than the guest, connected with no
 * word about it: the shared world and wallet followed the host, the guest's own fleet kept whatever
 * its save had, and anything handed across in between (a gift, salvage) existed twice or not at all.
 * When the difference reached a market's owner or size, the seed lock refused with two hashes and
 * advice to start a new game, which is the wrong advice for a campaign in progress.
 *
 * <p><b>The tag.</b> Every host save mints a fresh tag and writes it into the save itself (in
 * {@code beforeGameSave}, so it is in the file). The coordinated-save order carries that tag, and the
 * guest writes it into its own save just before its coordinated autosave. Two saves that carry the
 * same tag are a pair: they were written at the same moment of the campaign. The tag's clock is the
 * host's campaign date when it was minted, which is what lets the check say which side is older and
 * by how much, in the game's own dates.
 *
 * <p><b>Warn, never block.</b> Like {@link CoopCampaignGuard}: the host may well have played on alone
 * since the last shared save, and that is a legitimate way to resume. So a mismatch produces a notice
 * on both screens, with which save to load, and nothing else. The seed lock's fingerprint is still the
 * hard gate, and when it refuses, the reason now carries a {@link #REASON_PREFIX} line so the dialog
 * can say "your saves are from different days" instead of showing hashes.
 *
 * <p>Pure: the stamps, the verdict and every sentence are plain values, so each branch is unit-tested
 * with no game. {@code CoopSavePairingStore} is the engine side.
 */
public final class CoopSavePairing {

    /** Sector persistent data: the pair tag of the save this sector was last written as. */
    public static final String PERSISTENT_PAIR_TAG = "coop.pairTag";
    /** Sector persistent data: the host's campaign clock (timestamp) when that tag was minted. */
    public static final String PERSISTENT_PAIR_TAG_CLOCK = "coop.pairTagClock";

    /** Wire field names, on SAVE_CHECKPOINT, SEED_LOCK_REQUEST and SEED_LOCK_ACK. */
    public static final String FIELD_TAG = "pairTag";
    public static final String FIELD_TAG_CLOCK = "pairTagClock";
    public static final String FIELD_CLOCK_NOW = "clockNow";

    /** The line a seed-lock reject carries so the dialog can explain a fingerprint difference. */
    public static final String REASON_PREFIX = "savePairing:";

    /** One game day of campaign clock. */
    public static final long DAY_MILLIS = 86_400_000L;

    /**
     * A clock gap at connect that is worth a line in the feed. Below a day it is the ordinary slack of
     * a host that unpaused before the guest arrived, which the clock reconciler absorbs unseen.
     */
    public static final long NOTABLE_GAP_MILLIS = DAY_MILLIS;

    private CoopSavePairing() {
    }

    /**
     * What one side brings to the comparison.
     *
     * @param tag      the pair tag in the loaded game, or {@code ""} for a save from before tags existed
     * @param tagClock the host's campaign clock when that tag was minted; 0 without a tag
     * @param clockNow this game's campaign clock right now
     */
    public record Stamp(String tag, long tagClock, long clockNow) {
        public Stamp {
            tag = tag == null ? "" : tag.trim();
            if (tag.isEmpty()) {
                tagClock = 0L;
            }
        }

        public static Stamp none(long clockNow) {
            return new Stamp("", 0L, clockNow);
        }

        public boolean hasTag() {
            return !tag.isEmpty();
        }
    }

    /** How two loaded games relate. */
    public enum Verdict {
        /** Same tag: both loaded the two halves of one coordinated save. */
        MATCHED,
        /** One side has no tag (a save from before this check); only the clocks can be compared. */
        UNKNOWN,
        /** The host has saved since the save the guest loaded. */
        GUEST_OLDER,
        /** The guest's save pairs with a later host save than the one the host loaded. */
        HOST_OLDER,
        /** Different tags from the same moment: two different saves of the same day. */
        DIFFERENT;

        /** Whether the two games start from different points and the players should hear why. */
        public boolean mismatched() {
            return this == GUEST_OLDER || this == HOST_OLDER || this == DIFFERENT;
        }
    }

    /** A pair tag: the minting clock and 32 random bits, both in hex. Unique enough by far. */
    public static String mintTag(long clockTimestamp, long randomBits) {
        return Long.toHexString(clockTimestamp) + "-" + String.format(Locale.ROOT, "%08x", randomBits & 0xffffffffL);
    }

    /**
     * The tag a save written now should keep, or {@code ""} to mint a fresh one. A second save of the
     * same paused moment (a manual save and the autosave behind it, or a save right after a load)
     * keeps the tag it already has: the two files hold the same point of the campaign, and a fresh
     * tag would only make the guest autosave twice and the next connect call a true pair different.
     */
    public static String reusableTag(Stamp current) {
        if (current == null || !current.hasTag() || current.clockNow() <= 0L
                || current.tagClock() != current.clockNow()) {
            return "";
        }
        return current.tag();
    }

    public static Verdict compare(Stamp host, Stamp guest) {
        if (host == null || guest == null || !host.hasTag() || !guest.hasTag()) {
            return Verdict.UNKNOWN;
        }
        if (host.tag().equals(guest.tag())) {
            return Verdict.MATCHED;
        }
        if (guest.tagClock() < host.tagClock()) {
            return Verdict.GUEST_OLDER;
        }
        if (guest.tagClock() > host.tagClock()) {
            return Verdict.HOST_OLDER;
        }
        return Verdict.DIFFERENT;
    }

    /** {@code host clock - guest clock} right now: positive when the host's game is ahead. */
    public static long clockGapMillis(Stamp host, Stamp guest) {
        if (host == null || guest == null) {
            return 0L;
        }
        return host.clockNow() - guest.clockNow();
    }

    /** Whole game days in a gap, rounded to the nearest day, never negative. */
    public static long days(long gapMillis) {
        return Math.round(Math.abs(gapMillis) / (double) DAY_MILLIS);
    }

    // ---------------------------------------------------------------- the reject-reason line

    /** {@code savePairing: host=<tag>@<tagClock>@<clockNow> guest=...}; an absent tag is {@code -}. */
    public static String reasonLine(Stamp host, Stamp guest) {
        return REASON_PREFIX + " host=" + encode(host) + " guest=" + encode(guest);
    }

    private static String encode(Stamp stamp) {
        if (stamp == null) {
            return "-@0@0";
        }
        return (stamp.hasTag() ? stamp.tag() : "-") + "@" + stamp.tagClock() + "@" + stamp.clockNow();
    }

    /** Both stamps from a {@link #reasonLine}, or null when the line is not one. Never throws. */
    public static Stamp[] parseReasonLine(String line) {
        if (line == null) {
            return null;
        }
        String text = line.trim();
        if (!text.startsWith(REASON_PREFIX)) {
            return null;
        }
        String rest = text.substring(REASON_PREFIX.length()).trim();
        int hostAt = rest.indexOf("host=");
        int guestAt = rest.indexOf(" guest=");
        if (hostAt != 0 || guestAt < 0) {
            return null;
        }
        Stamp host = decode(rest.substring("host=".length(), guestAt).trim());
        Stamp guest = decode(rest.substring(guestAt + " guest=".length()).trim());
        return host == null || guest == null ? null : new Stamp[] {host, guest};
    }

    private static Stamp decode(String value) {
        String[] parts = value.split("@", -1);
        if (parts.length != 3) {
            return null;
        }
        try {
            String tag = "-".equals(parts[0].trim()) ? "" : parts[0].trim();
            return new Stamp(tag, Long.parseLong(parts[1].trim()), Long.parseLong(parts[2].trim()));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** The {@link #reasonLine} inside a multi-line reason, or null. */
    public static String findReasonLine(String reason) {
        if (reason == null) {
            return null;
        }
        for (String line : reason.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith(REASON_PREFIX)) {
                return trimmed;
            }
            int at = trimmed.indexOf(REASON_PREFIX);
            if (at > 0) {
                return trimmed.substring(at);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- the words

    /** Turns a campaign timestamp into the game's own date text. */
    public interface Dates {
        String format(long timestamp);
    }

    /**
     * The guest's paired save for the host's tag, from this machine's save index: a save of this
     * campaign written within a day of the host's tag. Null when there is none, or no index.
     */
    public static CoopSaveIndexSchema.Row pairedSave(List<CoopSaveIndexSchema.Row> rows, String campaignId,
                                                     long hostTagClock) {
        if (rows == null || hostTagClock <= 0L) {
            return null;
        }
        for (CoopSaveIndexSchema.Row row : CoopSaveIndex.forCampaign(rows, campaignId)) {
            if (Math.abs(row.gameDateTimestamp() - hostTagClock) <= DAY_MILLIS) {
                return row; // newest first, so the first close one is the latest copy of that moment
            }
        }
        return null;
    }

    /**
     * The notice for one side, or {@code ""} when there is nothing worth a dialog.
     *
     * @param forHost    whose screen this is for
     * @param partner    the other player's display name
     * @param pairedSave on the guest, a description of its save that pairs with the host's (see
     *                   {@link #pairedSave} and {@link CoopCampaignGuard#describe}); else {@code ""}
     */
    public static String notice(Verdict verdict, Stamp host, Stamp guest, boolean forHost, String partner,
                                Dates dates, String pairedSave) {
        if (verdict == null || !verdict.mismatched()) {
            return "";
        }
        String other = partner == null || partner.trim().isEmpty() ? (forHost ? "your partner" : "the host")
                : partner.trim();
        String hostDate = date(dates, host.tagClock());
        String guestDate = date(dates, guest.tagClock());
        String paired = pairedSave == null ? "" : pairedSave.trim();
        switch (verdict) {
            case GUEST_OLDER -> {
                if (forHost) {
                    return "Co-op: " + other + " loaded an older save than yours. Their save pairs with"
                            + " your save from " + guestDate + ", and your last save is from " + hostDate
                            + ". If they have a co-op save from " + hostDate + ", they should quit to the"
                            + " main menu and load it before you unpause. If you played on without them,"
                            + " carry on: their clock jumps forward to yours, and the shared world, wallet"
                            + " and standings follow your game.";
                }
                return "Co-op: your save is older than the host's. It pairs with the host's save from "
                        + guestDate + ", and the host's last save is from " + hostDate + ". "
                        + (paired.isEmpty()
                                ? "If you have a co-op save from " + hostDate + ", quit to the main menu and"
                                        + " load it before the host unpauses."
                                : "Your save that matches the host's is " + paired + ". Quit to the main"
                                        + " menu and load it before the host unpauses.")
                        + " If the host played on without you, carry on: your clock jumps forward to the"
                        + " host's, and the shared world, wallet and standings follow the host's game.";
            }
            case HOST_OLDER -> {
                if (forHost) {
                    return "Co-op: you loaded an older save than " + other + ". Your save is from "
                            + hostDate + ", and theirs pairs with your later save from " + guestDate + "."
                            + " The shared world and wallet follow your game, so the days since " + hostDate
                            + " are lost for both of you, while their own fleet keeps what it had. Best fix:"
                            + " quit to the main menu and load your co-op save from " + guestDate + ".";
                }
                return "Co-op: the host loaded an older save than yours. The host's save is from "
                        + hostDate + ", and yours pairs with the host's later save from " + guestDate + "."
                        + " The shared world and wallet follow the host, so the days since " + hostDate
                        + " are lost for both of you, while your own fleet keeps what it had, and your clock"
                        + " runs slow until the host's catches up. Best fix: the host quits to the main menu"
                        + " and loads their co-op save from " + guestDate + ".";
            }
            default -> {
                return "Co-op: your save and " + other + "'s are not a matching pair, although both are from "
                        + hostDate + ". One of you probably reloaded that day and saved again. If you want"
                        + " the same starting point, both quit to the main menu and load the last save you"
                        + " made together in a session.";
            }
        }
    }

    /**
     * Issue #112: the host's game restarted (a crash, a force quit) and loaded its last save, while
     * the guest's game kept running. The tags still match, because both games last saved together, so
     * {@link #compare} says {@link Verdict#MATCHED} (or {@link Verdict#UNKNOWN} for tagless saves); the
     * only sign is that the guest's clock now leads the host's by a day or more. Without this the
     * two games sat at different points with nothing but a feed line about it.
     */
    public static boolean hostRestartedBehindGuest(Verdict verdict, Stamp host, Stamp guest) {
        if (verdict == null || verdict.mismatched() || host == null || guest == null) {
            return false;
        }
        return -clockGapMillis(host, guest) >= NOTABLE_GAP_MILLIS;
    }

    /**
     * The notice for {@link #hostRestartedBehindGuest}, or {@code ""} when that is not the case. Warns,
     * never blocks, like {@link #notice}.
     *
     * @param pairedSave on the guest, a description of its save from the host's date (see
     *                   {@link #pairedSave} with the host's current clock); else {@code ""}
     */
    public static String hostRestartedNotice(Verdict verdict, Stamp host, Stamp guest, boolean forHost,
                                             String partner, Dates dates, String pairedSave) {
        if (!hostRestartedBehindGuest(verdict, host, guest)) {
            return "";
        }
        long days = days(clockGapMillis(host, guest));
        String ahead = days + (days == 1L ? " day" : " days") + " ahead";
        String hostDate = date(dates, host.clockNow());
        String paired = pairedSave == null ? "" : pairedSave.trim();
        if (forHost) {
            String other = partner == null || partner.trim().isEmpty() ? "your partner" : partner.trim();
            return "Co-op: " + other + "'s game is " + ahead + " of yours. Your game is at its save from "
                    + hostDate + " (it probably restarted after a crash), while theirs kept running. Before"
                    + " you unpause, ask them to quit to the main menu and load their co-op save from "
                    + hostDate + ", so both games start from the same point. If they carry on instead,"
                    + " the shared world, wallet and standings follow your save, while their own fleet"
                    + " keeps what it has now.";
        }
        String other = partner == null || partner.trim().isEmpty() ? "The host" : partner.trim();
        return "Co-op: " + other + "'s game restarted from its save from " + hostDate + " (probably"
                + " after a crash), and this game is " + ahead + ". To match the host, quit to the main"
                + " menu and load "
                + (paired.isEmpty() ? "your co-op save from " + hostDate : "your save " + paired)
                + "; co-op connects again once it has loaded. If you carry on instead, the shared"
                + " world, wallet and standings follow the host's save, while your own fleet keeps the"
                + " ships and goods it has now, and your clock runs slow until the host's catches up.";
    }

    /**
     * One feed line about the clock gap at connect, or {@code ""}. For a matched or unknown pair
     * only; a mismatch has its own notice, which already says where the clock goes.
     */
    public static String clockLine(Verdict verdict, Stamp host, Stamp guest, boolean forHost, String partner) {
        if (verdict != null && verdict.mismatched()) {
            return "";
        }
        long gap = clockGapMillis(host, guest);
        if (Math.abs(gap) < NOTABLE_GAP_MILLIS) {
            return "";
        }
        long days = days(gap);
        String unit = days == 1L ? " day" : " days";
        String other = partner == null || partner.trim().isEmpty() ? (forHost ? "your partner" : "the host")
                : partner.trim();
        if (gap > 0L) {
            return forHost
                    ? "Co-op: your game is " + days + unit + " ahead of " + other + "'s save; their clock"
                            + " jumps forward to yours."
                    : "Co-op: the host's game is " + days + unit + " ahead of your save; your clock jumps"
                            + " forward to the host's.";
        }
        return forHost
                ? "Co-op: " + other + "'s save is " + days + unit + " ahead of your game; their clock runs"
                        + " slow until yours catches up."
                : "Co-op: your save is " + days + unit + " ahead of the host's game; your clock runs slow"
                        + " until the host's catches up.";
    }

    /** The one-line log record of a comparison. */
    public static String logLine(Verdict verdict, Stamp host, Stamp guest) {
        return "Coop save pairing " + verdict + ": host tag=" + (host.hasTag() ? host.tag() : "<none>")
                + " tagClock=" + host.tagClock() + " clock=" + host.clockNow()
                + "; guest tag=" + (guest.hasTag() ? guest.tag() : "<none>")
                + " tagClock=" + guest.tagClock() + " clock=" + guest.clockNow()
                + "; clock gap " + clockGapMillis(host, guest) + " ms";
    }

    private static String date(Dates dates, long timestamp) {
        if (timestamp <= 0L) {
            return "an unknown date";
        }
        if (dates != null) {
            try {
                String text = dates.format(timestamp);
                if (text != null && !text.trim().isEmpty()) {
                    return text.trim();
                }
            } catch (RuntimeException | LinkageError ignored) {
                // fall through to the plain form
            }
        }
        return "campaign day " + (timestamp / DAY_MILLIS);
    }

    // ---------------------------------------------------------------- persistent data

    /** The stamp stored in a sector's persistent data, with the given current clock. */
    public static Stamp fromPersistentData(Map<String, Object> data, long clockNow) {
        if (data == null) {
            return Stamp.none(clockNow);
        }
        Object tag = data.get(PERSISTENT_PAIR_TAG);
        Object clock = data.get(PERSISTENT_PAIR_TAG_CLOCK);
        long tagClock = 0L;
        if (clock instanceof Number number) {
            tagClock = number.longValue();
        } else if (clock != null) {
            try {
                tagClock = Long.parseLong(String.valueOf(clock).trim());
            } catch (NumberFormatException ignored) {
                tagClock = 0L;
            }
        }
        return new Stamp(tag == null ? "" : String.valueOf(tag), tagClock, clockNow);
    }

    /** Writes a tag into persistent data; a blank tag writes nothing. */
    public static void writePersistentData(Map<String, Object> data, String tag, long tagClock) {
        if (data == null || tag == null || tag.trim().isEmpty()) {
            return;
        }
        data.put(PERSISTENT_PAIR_TAG, tag.trim());
        data.put(PERSISTENT_PAIR_TAG_CLOCK, tagClock);
    }
}
