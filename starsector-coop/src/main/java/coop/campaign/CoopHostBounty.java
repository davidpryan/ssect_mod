package coop.campaign;

import coop.handshake.CoopChecksum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * One vanilla person bounty the host posted (Archon track, the Phase 34 design), as carried by the
 * reliable TCP {@code BOUNTY_SET} message.
 *
 * <p><b>Identity is {@link #bountyId()}</b>, the bounty target's person id. It is minted once by the
 * host's {@code PersonBountyIntel} and outlives the target fleet, which vanilla nulls out of the intel
 * the moment the bounty ends, so it is the one id that names the same bounty from posting to the last
 * day of its "completed" entry.
 *
 * <p>Everything else is an attribute. {@link #daysLeft()} is bucketed to whole days on capture for
 * the same reason {@code CoopExpeditionWarning} buckets its ETA: the underlying value moves every
 * frame, and an unbucketed hash would resend the set at frame rate.
 *
 * <p>Same wire shape as {@code CoopExpeditionWarning}: records newline separated, fields {@code |}
 * separated, each through {@link CoopDelimited#field(String)}. A record with more fields than this
 * build knows is read and the extras ignored, so a later build can add one without breaking this one.
 */
public record CoopHostBounty(String bountyId, String coopFleetId, String personName, String portrait,
                             String factionId, String bountyType, int credits, int level, int daysLeft,
                             String hideoutEntityId, String hideoutName, String systemName,
                             String flagshipHull, Stage stage, int payment, String collectedBy) {

    /** Where the bounty is. Vanilla's own result types collapse onto these four. */
    public enum Stage {
        /** Posted and the target is alive. */
        ACTIVE,
        /** Paid: {@code END_PLAYER_BOUNTY}, {@code END_PLAYER_NO_BOUNTY}, {@code END_PLAYER_NO_REWARD}. */
        COMPLETED,
        /** Someone else got the target, or its fleet went away: {@code END_OTHER}. */
        ENDED,
        /** Ran out of time: {@code END_TIME}. */
        EXPIRED;

        public boolean isOver() {
            return this != ACTIVE;
        }
    }

    private static final char FIELD_SEPARATOR = '|';
    private static final char RECORD_SEPARATOR = '\n';
    static final int FIELDS = 16;

    public CoopHostBounty {
        bountyId = coop.util.CoopText.requireText(CoopDelimited.normalize(bountyId), "bountyId");
        coopFleetId = CoopDelimited.normalize(coopFleetId);
        personName = CoopDelimited.normalize(personName).trim();
        portrait = CoopDelimited.normalize(portrait);
        factionId = CoopDelimited.normalize(factionId);
        bountyType = CoopDelimited.normalize(bountyType);
        hideoutEntityId = CoopDelimited.normalize(hideoutEntityId);
        hideoutName = CoopDelimited.normalize(hideoutName);
        systemName = CoopDelimited.normalize(systemName);
        flagshipHull = CoopDelimited.normalize(flagshipHull);
        collectedBy = CoopDelimited.normalize(collectedBy);
        stage = stage == null ? Stage.ACTIVE : stage;
        credits = Math.max(0, credits);
        level = Math.max(0, level);
        daysLeft = Math.max(0, daysLeft);
        payment = Math.max(0, payment);
    }

    public boolean isActive() {
        return stage == Stage.ACTIVE;
    }

    public String encode() {
        return CoopDelimited.field(bountyId)
                + FIELD_SEPARATOR + CoopDelimited.field(coopFleetId)
                + FIELD_SEPARATOR + CoopDelimited.field(personName)
                + FIELD_SEPARATOR + CoopDelimited.field(portrait)
                + FIELD_SEPARATOR + CoopDelimited.field(factionId)
                + FIELD_SEPARATOR + CoopDelimited.field(bountyType)
                + FIELD_SEPARATOR + credits
                + FIELD_SEPARATOR + level
                + FIELD_SEPARATOR + daysLeft
                + FIELD_SEPARATOR + CoopDelimited.field(hideoutEntityId)
                + FIELD_SEPARATOR + CoopDelimited.field(hideoutName)
                + FIELD_SEPARATOR + CoopDelimited.field(systemName)
                + FIELD_SEPARATOR + CoopDelimited.field(flagshipHull)
                + FIELD_SEPARATOR + CoopDelimited.field(stage.name())
                + FIELD_SEPARATOR + payment
                + FIELD_SEPARATOR + CoopDelimited.field(collectedBy);
    }

    public static CoopHostBounty decode(String line) {
        Objects.requireNonNull(line, "line");
        List<String> f = CoopDelimited.split(line);
        if (f.size() < FIELDS) {
            throw new IllegalArgumentException("Expected " + FIELDS + " bounty fields, got " + f.size());
        }
        return new CoopHostBounty(f.get(0), f.get(1), f.get(2), f.get(3), f.get(4), f.get(5),
                parseInt(f.get(6), "credits"), parseInt(f.get(7), "level"), parseInt(f.get(8), "daysLeft"),
                f.get(9), f.get(10), f.get(11), f.get(12), parseStage(f.get(13)),
                parseInt(f.get(14), "payment"), f.get(15));
    }

    /** An unknown stage from a newer build reads as over rather than as a live bounty. */
    static Stage parseStage(String raw) {
        if (raw == null) {
            return Stage.ENDED;
        }
        try {
            return Stage.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return Stage.ENDED;
        }
    }

    private static int parseInt(String raw, String what) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Malformed bounty " + what + ": " + raw, ex);
        }
    }

    /** Whole days left, rounded up: a bounty with half a day to run still has a day. */
    public static int bucketDays(float days) {
        if (!(days > 0f) || Float.isInfinite(days)) {
            return 0;
        }
        return (int) Math.ceil(days);
    }

    /** The whole set as one newline-joined blob, in sorted order so a given set is byte-stable. */
    public static String encodeSet(Collection<CoopHostBounty> records) {
        return String.join(String.valueOf(RECORD_SEPARATOR), encodedLines(records));
    }

    public static List<CoopHostBounty> decodeSet(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        List<CoopHostBounty> records = new ArrayList<>();
        if (encoded.isEmpty()) {
            // The empty set is a value: it clears every bounty the guest shows.
            return records;
        }
        for (String line : encoded.split(String.valueOf(RECORD_SEPARATOR), -1)) {
            records.add(decode(line));
        }
        return records;
    }

    /** Order-independent hash; the host resends only when it changes. */
    public static String setHash(Collection<CoopHostBounty> records) {
        return CoopChecksum.sha256Text(String.join("\n", encodedLines(records)));
    }

    private static List<String> encodedLines(Collection<CoopHostBounty> records) {
        List<String> lines = new ArrayList<>();
        if (records != null) {
            for (CoopHostBounty record : records) {
                if (record != null) {
                    lines.add(record.encode());
                }
            }
        }
        lines.sort(null);
        return lines;
    }
}
