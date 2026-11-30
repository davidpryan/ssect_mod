package coop.missions;

import coop.campaign.CoopDelimited;
import coop.handshake.CoopChecksum;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Archon track, shared missions: one mission, bounty or story quest that one player's game holds,
 * as carried to the other player by the whole-set {@code MISSION_SET} message.
 *
 * <p><b>The mission itself stays on its owner's game.</b> A vanilla mission is a live object graph
 * (stages, triggers, memory flags on markets and people, listeners on fleets) that cannot be copied
 * to a second engine. So exactly one copy runs, on the game of the player who accepted it, and it
 * pays once, into the shared wallet when the treasury is shared. The partner sees this record as a
 * read-only intel entry ({@link CoopSharedMissionIntel}) that ends when the owner's ends.
 *
 * <p><b>Identity</b> is {@link #id()}: the owner's intel class plus the moment the owner's player
 * first saw it ({@code IntelInfoPlugin.getPlayerVisibleTimestamp}), which vanilla saves with the
 * intel, so the same mission keeps the same id across a save and reload and the partner's entry is
 * updated rather than recreated.
 *
 * <p>{@link #targetFleetIds()} are the owner's fleets the mission listens to. On the partner's game
 * they are the owner's fleets' mirrors: {@link #hostileFleetIds()} are made hostile there so the
 * partner can engage them, and {@link #lockedFleetIds()} carry vanilla defeat triggers (story fights
 * whose next step is a rules dialog only the owner's game can run), so only the owner may start that
 * battle; the partner joins it. {@link #lowRepFleetIds()} carry vanilla's {@code $lowRepImpact}, so a
 * partner's attack costs the standing the owner's would.
 *
 * <p>Record and lines are capped ({@link #MAX_MISSIONS}, {@link #MAX_LINES}, {@link #fitToBudget}) so a
 * whole set stays far under the 1 MB frame cap.
 *
 * <p>Wire shape is {@code CoopHostBounty}'s: records newline separated, fields {@code |} separated,
 * each through {@link CoopDelimited#field}. Lists and text lines nest one level down (see
 * {@link #list}). A record with more fields than this build knows is read and the extras ignored.
 *
 * <p>{@link #subject()} (the 26th field, optional on the wire) is what a shared intel entry is
 * about ({@link CoopIntelShareRules#subjectKey}), so a game that holds the same entry itself shows
 * its own and not the partner's. Empty for missions, and for a record from a build before it.
 */
public record CoopSharedMission(String id, String ownerId, Kind kind, Stage stage, String className,
                                String missionSpec, String giverId, String giverName, String title,
                                String icon, String factionId, boolean important, String mapEntityId,
                                String mapLocationId, int daysLeft, int timeLeftPercent, int reward,
                                List<String> tags, List<CoopMissionLine> bullets,
                                List<CoopMissionLine> description, List<String> targetFleetIds,
                                List<String> hostileFleetIds, List<String> lockedFleetIds,
                                List<String> lowRepFleetIds, long acceptedAt, String subject) {

    /** Which intel tab it belongs on, for the partner's filters and the bridge. */
    public enum Kind {
        MISSION,
        BOUNTY,
        STORY,
        COMMISSION,
        /**
         * Shared intel ({@code coop.sharedIntel}, {@link CoopIntelShareRules}): a report, event,
         * discovery or other entry that is not a job. Travels in {@code MISSION_SET}'s {@code intel}
         * field, never in its {@code missions} field.
         */
        INTEL;

        static Kind parse(String raw) {
            try {
                return Kind.valueOf(raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return MISSION;
            }
        }
    }

    /** Where the owner's copy is. Every ending vanilla has collapses onto the four over-stages. */
    public enum Stage {
        ACTIVE,
        COMPLETED,
        FAILED,
        EXPIRED,
        ENDED;

        public boolean isOver() {
            return this != ACTIVE;
        }

        /** An unknown stage from a newer build reads as over rather than as a live mission. */
        static Stage parse(String raw) {
            try {
                return Stage.valueOf(raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ex) {
                return ENDED;
            }
        }
    }

    /** Fields every record carries; {@link #subject()} is one more, optional. */
    static final int FIELDS = 25;
    /** Characters one side's encoded set may use; a normal set is a few kilobytes. */
    public static final int MAX_SET_CHARS = 400_000;
    /** Lines of description kept per mission; vanilla's longest are about twenty. */
    public static final int MAX_LINES = 40;
    /** Missions one side sends; a normal campaign holds a handful. */
    public static final int MAX_MISSIONS = 64;
    /** Fleet ids kept per list. */
    static final int MAX_FLEETS = 16;

    public CoopSharedMission {
        id = coop.util.CoopText.requireText(CoopDelimited.normalize(id), "id");
        ownerId = CoopDelimited.normalize(ownerId);
        kind = kind == null ? Kind.MISSION : kind;
        stage = stage == null ? Stage.ACTIVE : stage;
        className = CoopDelimited.normalize(className);
        missionSpec = CoopDelimited.normalize(missionSpec);
        giverId = CoopDelimited.normalize(giverId);
        giverName = CoopDelimited.normalize(giverName);
        title = CoopMissionLine.clip(CoopDelimited.normalize(title), 200);
        icon = CoopDelimited.normalize(icon);
        factionId = CoopDelimited.normalize(factionId);
        mapEntityId = CoopDelimited.normalize(mapEntityId);
        mapLocationId = CoopDelimited.normalize(mapLocationId);
        daysLeft = Math.max(-1, daysLeft);
        timeLeftPercent = Math.max(-1, Math.min(100, timeLeftPercent));
        reward = Math.max(0, reward);
        tags = cleanList(tags, 24);
        bullets = cleanLines(bullets);
        description = cleanLines(description);
        targetFleetIds = cleanList(targetFleetIds, MAX_FLEETS);
        hostileFleetIds = cleanList(hostileFleetIds, MAX_FLEETS);
        lockedFleetIds = cleanList(lockedFleetIds, MAX_FLEETS);
        lowRepFleetIds = cleanList(lowRepFleetIds, MAX_FLEETS);
        acceptedAt = Math.max(0L, acceptedAt);
        subject = CoopDelimited.normalize(subject);
    }

    /** A record with no {@link #subject()}: every mission, and every record built before it existed. */
    public CoopSharedMission(String id, String ownerId, Kind kind, Stage stage, String className,
                             String missionSpec, String giverId, String giverName, String title,
                             String icon, String factionId, boolean important, String mapEntityId,
                             String mapLocationId, int daysLeft, int timeLeftPercent, int reward,
                             List<String> tags, List<CoopMissionLine> bullets,
                             List<CoopMissionLine> description, List<String> targetFleetIds,
                             List<String> hostileFleetIds, List<String> lockedFleetIds,
                             List<String> lowRepFleetIds, long acceptedAt) {
        this(id, ownerId, kind, stage, className, missionSpec, giverId, giverName, title, icon, factionId,
                important, mapEntityId, mapLocationId, daysLeft, timeLeftPercent, reward, tags, bullets,
                description, targetFleetIds, hostileFleetIds, lockedFleetIds, lowRepFleetIds, acceptedAt, "");
    }

    public boolean isActive() {
        return stage == Stage.ACTIVE;
    }

    /** The same record at another stage. */
    public CoopSharedMission withStage(Stage next) {
        return new CoopSharedMission(id, ownerId, kind, next, className, missionSpec, giverId, giverName,
                title, icon, factionId, important, mapEntityId, mapLocationId, daysLeft, timeLeftPercent,
                reward, tags, bullets, description, targetFleetIds, hostileFleetIds, lockedFleetIds,
                lowRepFleetIds, acceptedAt, subject);
    }

    /** The same record without its long description, for {@link #fitToBudget}. */
    public CoopSharedMission withoutDescription() {
        return new CoopSharedMission(id, ownerId, kind, stage, className, missionSpec, giverId, giverName,
                title, icon, factionId, important, mapEntityId, mapLocationId, daysLeft, timeLeftPercent,
                reward, tags, bullets, List.of(), targetFleetIds, hostileFleetIds, lockedFleetIds,
                lowRepFleetIds, acceptedAt, subject);
    }

    private static List<String> cleanList(List<String> values, int max) {
        List<String> out = new ArrayList<>();
        if (values != null) {
            for (String v : values) {
                if (v != null && !v.isEmpty() && !out.contains(v) && out.size() < max) {
                    out.add(v);
                }
            }
        }
        return List.copyOf(out);
    }

    private static List<CoopMissionLine> cleanLines(List<CoopMissionLine> lines) {
        List<CoopMissionLine> out = new ArrayList<>();
        if (lines != null) {
            for (CoopMissionLine line : lines) {
                if (line != null && out.size() < MAX_LINES) {
                    out.add(line);
                }
            }
        }
        return List.copyOf(out);
    }

    // ---- Codec ---------------------------------------------------------------------------------

    /** A list as one field: items newline-joined (the field escape protects the newlines). */
    static String list(List<String> items) {
        return items == null || items.isEmpty() ? "" : String.join("\n", items);
    }

    static List<String> unlist(String field) {
        List<String> out = new ArrayList<>();
        if (field == null || field.isEmpty()) {
            return out;
        }
        for (String item : field.split("\n", -1)) {
            if (!item.isEmpty()) {
                out.add(item);
            }
        }
        return out;
    }

    public String encode() {
        return String.join("|",
                CoopDelimited.field(id),
                CoopDelimited.field(ownerId),
                kind.name(),
                stage.name(),
                CoopDelimited.field(className),
                CoopDelimited.field(missionSpec),
                CoopDelimited.field(giverId),
                CoopDelimited.field(giverName),
                CoopDelimited.field(title),
                CoopDelimited.field(icon),
                CoopDelimited.field(factionId),
                important ? "1" : "0",
                CoopDelimited.field(mapEntityId),
                CoopDelimited.field(mapLocationId),
                Integer.toString(daysLeft),
                Integer.toString(timeLeftPercent),
                Integer.toString(reward),
                CoopDelimited.field(list(tags)),
                CoopDelimited.field(CoopMissionLine.encodeAll(bullets)),
                CoopDelimited.field(CoopMissionLine.encodeAll(description)),
                CoopDelimited.field(list(targetFleetIds)),
                CoopDelimited.field(list(hostileFleetIds)),
                CoopDelimited.field(list(lockedFleetIds)),
                CoopDelimited.field(list(lowRepFleetIds)),
                Long.toString(acceptedAt),
                CoopDelimited.field(subject));
    }

    public static CoopSharedMission decode(String line) {
        Objects.requireNonNull(line, "line");
        List<String> f = CoopDelimited.split(line);
        if (f.size() < FIELDS) {
            throw new IllegalArgumentException("Expected " + FIELDS + " mission fields, got " + f.size());
        }
        return new CoopSharedMission(f.get(0), f.get(1), Kind.parse(f.get(2)), Stage.parse(f.get(3)),
                f.get(4), f.get(5), f.get(6), f.get(7), f.get(8), f.get(9), f.get(10), "1".equals(f.get(11)),
                f.get(12), f.get(13), parseInt(f.get(14), "daysLeft"), parseInt(f.get(15), "timeLeftPercent"),
                parseInt(f.get(16), "reward"), unlist(f.get(17)), CoopMissionLine.decodeAll(f.get(18)),
                CoopMissionLine.decodeAll(f.get(19)), unlist(f.get(20)), unlist(f.get(21)), unlist(f.get(22)),
                unlist(f.get(23)), parseLong(f.get(24), "acceptedAt"), f.size() > FIELDS ? f.get(FIELDS) : "");
    }

    private static int parseInt(String raw, String what) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Malformed mission " + what + ": " + raw, ex);
        }
    }

    private static long parseLong(String raw, String what) {
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Malformed mission " + what + ": " + raw, ex);
        }
    }

    /** The whole set as one blob, sorted so a given set is byte-stable. */
    public static String encodeSet(Collection<CoopSharedMission> records) {
        return String.join("\n", encodedLines(records));
    }

    /** The empty string is the empty set: it clears every entry the partner shows. */
    public static List<CoopSharedMission> decodeSet(String encoded) {
        Objects.requireNonNull(encoded, "encoded");
        List<CoopSharedMission> records = new ArrayList<>();
        if (encoded.isEmpty()) {
            return records;
        }
        for (String line : encoded.split("\n", -1)) {
            if (!line.isEmpty()) {
                records.add(decode(line));
            }
        }
        return records;
    }

    /**
     * The set cut to fit: at most {@link #MAX_MISSIONS} records (live ones first, then the most
     * recently accepted), and when the encoding is still over {@code maxChars}, descriptions dropped
     * from the last record backwards, then (only if that is not enough) the last records themselves.
     * A record that travels always carries its title, bullets and fleet ids.
     */
    public static List<CoopSharedMission> fitToBudget(Collection<CoopSharedMission> records, int maxChars) {
        return fitToBudget(records, maxChars, MAX_MISSIONS);
    }

    /** {@link #fitToBudget(Collection, int)} with its own record cap (the intel set's is larger). */
    public static List<CoopSharedMission> fitToBudget(Collection<CoopSharedMission> records, int maxChars,
                                                      int maxRecords) {
        List<CoopSharedMission> kept = new ArrayList<>();
        if (records != null) {
            for (CoopSharedMission r : records) {
                if (r != null) {
                    kept.add(r);
                }
            }
        }
        kept.sort((a, b) -> {
            if (a.isActive() != b.isActive()) {
                return a.isActive() ? -1 : 1;
            }
            return Long.compare(b.acceptedAt(), a.acceptedAt());
        });
        if (kept.size() > Math.max(0, maxRecords)) {
            kept = new ArrayList<>(kept.subList(0, Math.max(0, maxRecords)));
        }
        int size = encodeSet(kept).length();
        for (int i = kept.size() - 1; i >= 0 && size > maxChars; i--) {
            CoopSharedMission cut = kept.get(i).withoutDescription();
            size -= kept.get(i).encode().length() - cut.encode().length();
            kept.set(i, cut);
        }
        // Still over with every description gone (bullets at their cap on every record): the oldest
        // records go, so what travels always fits one frame.
        while (size > maxChars && !kept.isEmpty()) {
            CoopSharedMission dropped = kept.remove(kept.size() - 1);
            size -= dropped.encode().length() + (kept.isEmpty() ? 0 : 1);
        }
        return kept;
    }

    /** Order-independent hash; a side resends only when it changes. */
    public static String setHash(Collection<CoopSharedMission> records) {
        return CoopChecksum.sha256Text(String.join("\n", encodedLines(records)));
    }

    private static List<String> encodedLines(Collection<CoopSharedMission> records) {
        List<String> lines = new ArrayList<>();
        if (records != null) {
            for (CoopSharedMission record : records) {
                if (record != null) {
                    lines.add(record.encode());
                }
            }
        }
        lines.sort(null);
        return lines;
    }

    /** Whole days left, rounded up (half a day still shows as a day); -1 for no deadline. */
    public static int bucketDays(float days) {
        if (Float.isNaN(days) || Float.isInfinite(days) || days < 0f) {
            return -1;
        }
        return (int) Math.ceil(days);
    }

    /** The intel's timer ring in 5% steps, so it does not resend the set every frame; -1 for none. */
    public static int bucketFraction(float fraction) {
        if (Float.isNaN(fraction) || fraction < 0f || fraction > 1.0001f) {
            return -1;
        }
        return Math.min(100, Math.round(fraction * 20f) * 5);
    }
}
