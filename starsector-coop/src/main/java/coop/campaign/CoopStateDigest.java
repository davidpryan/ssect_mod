package coop.campaign;

import coop.util.CoopLog;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The periodic state check: does the guest's game still hold the same shared state as the host's?
 *
 * <p><b>Why it exists.</b> Most shared state already heals itself on a timer (the wallet every 15 s,
 * standings every 30 s), or is sent again in full on every session edge. Some of it is not: faction
 * to faction relations travel only as changes, so one lost change, or a guest that loaded a save the
 * host had moved on from, left two different wars for the rest of the campaign. Nothing checked, so
 * nobody knew. Over hours and many sessions, "nobody knew" is the whole problem.
 *
 * <p><b>How it works.</b> Every {@link #HOST_INTERVAL_MILLIS} the host sends one short
 * {@code STATE_DIGEST}: a fingerprint per {@link Domain} of what its game holds. The guest computes
 * the same fingerprints from its own game and compares. TCP keeps order, so every change the host sent
 * before the digest has already been applied when the digest is read; a mismatch is either real or a
 * change still in flight from the guest's side. That is why one mismatch is never acted on: the guest
 * asks the host for a repair ({@code STATE_REPAIR}) only after {@link #REPAIR_AFTER} digests in a row
 * disagree, and the host answers with that domain's whole state (its usual periodic message, pulled
 * forward; for relations, a {@code FACTION_REL_SET}). A repair that does not take is retried, and after
 * {@link #WARN_AFTER_REPAIRS} of them both players are told, once, which part of the game disagrees.
 *
 * <p><b>Cheap on purpose.</b> A digest is a handful of 16-character hashes, once a minute; the guest's
 * side costs one pass over factions and markets per minute. A domain a side cannot read this time
 * (a counter with a change in flight, a feature turned off) is simply left out and not compared.
 *
 * <p>Pure: hashing, the codec and the streak rules are plain values, unit-tested without a game.
 */
public final class CoopStateDigest {

    /** How often the host sends a digest. */
    public static final long HOST_INTERVAL_MILLIS = 60_000L;

    /** Digests in a row that must disagree on a domain before the guest asks for a repair. */
    public static final int REPAIR_AFTER = 2;

    /** Repairs in a row that may fail on one domain before the players are told. */
    public static final int WARN_AFTER_REPAIRS = 3;

    /** Relations are compared to three decimals: the game shows them as whole numbers out of 100. */
    static final float RELATION_QUANTUM = 1000f;

    /** The parts of the game a digest covers. The code is the wire name; never rename one. */
    public enum Domain {
        /** Every faction-to-faction relation, player faction aside. Repaired by FACTION_REL_SET. */
        RELATIONS("rel", "relations between factions"),
        /** The player faction's standing with every faction. Repaired by PLAYER_REP_SNAPSHOT. */
        STANDINGS("rep", "your faction standings"),
        /** The shared wallet, while coop.sharedTreasury runs. Repaired by the host's balance sync. */
        TREASURY("cr", "the shared wallet"),
        /** Shared experience, while coop.sharedXp runs. Repaired by a raise from whoever is ahead. */
        XP("xp", "shared experience"),
        /** Shared story points, while coop.sharedStoryPoints runs. Repaired by the host's sync. */
        STORY_POINTS("sp", "shared story points"),
        /**
         * Every market's owner and size: the reconnect fingerprint itself. A mismatch here means the
         * next reconnect would be refused. Repaired by the market baselines with Nexerelin support on;
         * otherwise reported only.
         */
        MARKETS("mkt", "planet owners and colony sizes"),
        /**
         * Archon track shared knowledge, the parts that end the same on both games: learned
         * abilities, entered star systems, the faction's look and its doctrine. Repaired by both
         * sides sending their whole {@code KNOWLEDGE_SET} again. Log only: discoveries, contacts and
         * the topography bar are left out because they may rightly differ, and a temporary system
         * one game lacks could keep this from ever matching, so nobody is warned about it.
         */
        KNOWLEDGE("kn", "shared knowledge", Check.LOG_AND_REPAIR),
        /**
         * Archon track shared faction: blueprints, saved designs, custom production and
         * administrators, one digest per running source. Log only, and never repaired: a forced
         * baseline would silently pick a winner between two edits of one design or order book.
         */
        FACTION("fs", "the shared faction", Check.LOG_ONLY),
        /**
         * Archon track shared missions: each side's own missions as it last sent them, against the
         * set the other side last received. Repaired by both sides sending their set again. Log
         * only until a live run shows it settles.
         */
        MISSIONS("ms", "shared missions", Check.LOG_AND_REPAIR),
        /**
         * Fork issue #45: the faction commission ({@code $fcm_faction}, or none). Repaired by the
         * host sending its commission baseline again ({@code CoopCommissionSync.reset()}).
         */
        COMMISSION("cm", "the faction commission"),
        /**
         * Fork issue #45: every economy market's conditions and disrupted industries. Log only and
         * never repaired: no one message carries that whole state, so a mismatch here names a
         * channel that is missing, which is what the log line is for.
         */
        MARKET_CONDITIONS("mc", "market conditions and disruptions", Check.LOG_ONLY);

        private final String code;
        private final String label;
        private final Check check;

        Domain(String code, String label) {
            this(code, label, Check.REPAIR_AND_WARN);
        }

        Domain(String code, String label, Check check) {
            this.code = code;
            this.label = label;
            this.check = check;
        }

        public String code() {
            return code;
        }

        /** Whether a mismatch that will not heal is told to the players (otherwise only logged). */
        public boolean warns() {
            return check == Check.REPAIR_AND_WARN;
        }

        /** Whether two misses in a row ask the host for a repair. */
        public boolean repairs() {
            return check != Check.LOG_ONLY;
        }

        /** Player-facing name, for the warning. */
        public String label() {
            return label;
        }

        /** The domain with this wire code, or null. */
        public static Domain byCode(String code) {
            if (code == null) {
                return null;
            }
            String wanted = code.trim();
            for (Domain domain : values()) {
                if (domain.code.equals(wanted)) {
                    return domain;
                }
            }
            return null;
        }
    }

    /** What a domain's mismatch leads to. */
    public enum Check {
        /** Repaired after {@link #REPAIR_AFTER} misses; the players are told when repairs do not take. */
        REPAIR_AND_WARN,
        /** Repaired the same way, but a mismatch that stays is only logged, once per streak. */
        LOG_AND_REPAIR,
        /** Never repaired; a mismatch that stays is logged once per streak. */
        LOG_ONLY
    }

    private CoopStateDigest() {
    }

    // ---------------------------------------------------------------- codec

    /** {@code rel=<hash>;rep=<hash>;...} in domain order. Values hold no {@code ;} or {@code =}. */
    public static String encode(Map<Domain, String> digests) {
        StringBuilder out = new StringBuilder();
        if (digests == null) {
            return "";
        }
        for (Domain domain : Domain.values()) {
            String value = digests.get(domain);
            if (value == null || value.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(';');
            }
            out.append(domain.code()).append('=').append(clean(value));
        }
        return out.toString();
    }

    /** The reverse of {@link #encode}. Unknown codes (a newer partner) are skipped. Never throws. */
    public static Map<Domain, String> decode(String text) {
        Map<Domain, String> out = new EnumMap<>(Domain.class);
        if (text == null || text.trim().isEmpty()) {
            return out;
        }
        for (String part : text.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            Domain domain = Domain.byCode(part.substring(0, eq));
            String value = part.substring(eq + 1).trim();
            if (domain != null && !value.isEmpty()) {
                out.put(domain, value);
            }
        }
        return out;
    }

    /** {@code rel,rep}: a comma list of codes. */
    public static String encodeDomains(Iterable<Domain> domains) {
        StringBuilder out = new StringBuilder();
        if (domains == null) {
            return "";
        }
        for (Domain domain : domains) {
            if (domain == null) {
                continue;
            }
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(domain.code());
        }
        return out.toString();
    }

    /** The reverse of {@link #encodeDomains}; unknown codes are skipped. Never throws. */
    public static Set<Domain> decodeDomains(String text) {
        Set<Domain> out = EnumSet.noneOf(Domain.class);
        if (text == null) {
            return out;
        }
        for (String part : text.split(",")) {
            Domain domain = Domain.byCode(part);
            if (domain != null) {
                out.add(domain);
            }
        }
        return out;
    }

    private static String clean(String value) {
        return value.replace(';', '_').replace('=', '_').trim();
    }

    // ---------------------------------------------------------------- hashing

    /**
     * A 64-bit FNV-1a hash of {@code key=value} lines in key order, as 16 hex characters. Not a
     * security hash: it only has to make two different tables disagree, and it costs one pass.
     */
    public static String hashLines(Map<String, String> values) {
        long hash = 0xcbf29ce484222325L;
        Map<String, String> sorted = values instanceof TreeMap ? values : new TreeMap<>(values == null
                ? Collections.emptyMap() : values);
        for (Map.Entry<String, String> entry : sorted.entrySet()) {
            hash = fnv(hash, entry.getKey());
            hash = fnv(hash, "=");
            hash = fnv(hash, entry.getValue() == null ? "" : entry.getValue());
            hash = fnv(hash, "\n");
        }
        return String.format(java.util.Locale.ROOT, "%016x", hash);
    }

    /** {@link #hashLines} over relation values, each rounded to {@link #RELATION_QUANTUM}. */
    public static String hashRelations(Map<String, Float> values) {
        Map<String, String> lines = new TreeMap<>();
        if (values != null) {
            for (Map.Entry<String, Float> entry : values.entrySet()) {
                Float value = entry.getValue();
                lines.put(entry.getKey(), value == null || value.isNaN() ? "nan"
                        : Long.toString(Math.round(value * (double) RELATION_QUANTUM)));
            }
        }
        return hashLines(lines);
    }

    /** The {@link Domain#COMMISSION} value: the faction id, or {@code none}. */
    public static String commissionValue(String factionId) {
        return factionId == null || factionId.trim().isEmpty() ? "none" : factionId.trim();
    }

    /**
     * The {@link Domain#MARKET_CONDITIONS} digest: per market, its condition ids and its disrupted
     * industries, each sorted, so the order an engine happens to keep them in does not count.
     *
     * @param conditions market id to condition ids
     * @param disrupted  market id to the ids of its disrupted industries (absent means none)
     */
    public static String hashMarketConditions(Map<String, ? extends Iterable<String>> conditions,
                                              Map<String, ? extends Iterable<String>> disrupted) {
        Map<String, String> lines = new TreeMap<>();
        if (conditions != null) {
            for (Map.Entry<String, ? extends Iterable<String>> entry : conditions.entrySet()) {
                lines.put(entry.getKey(), sortedJoin(entry.getValue()) + "|"
                        + sortedJoin(disrupted == null ? null : disrupted.get(entry.getKey())));
            }
        }
        return hashLines(lines);
    }

    private static String sortedJoin(Iterable<String> values) {
        List<String> sorted = new ArrayList<>();
        if (values != null) {
            for (String value : values) {
                if (value != null) {
                    sorted.add(value);
                }
            }
        }
        Collections.sort(sorted);
        return String.join(",", sorted);
    }

    private static long fnv(long hash, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        for (byte b : bytes) {
            hash ^= (b & 0xff);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    // ---------------------------------------------------------------- faction relation sets

    /**
     * Encodes every faction-to-faction relation for {@code FACTION_REL_SET}: a count line, then one
     * {@code factionA|factionB|value} record per pair, through {@link CoopDelimited} so an id can hold
     * any character.
     */
    public static String encodeRelations(Map<String, Float> pairs) {
        StringBuilder out = new StringBuilder(16 + (pairs == null ? 0 : pairs.size() * 32));
        if (pairs == null) {
            return "0";
        }
        List<String[]> records = new ArrayList<>();
        for (Map.Entry<String, Float> entry : pairs.entrySet()) {
            int bar = entry.getKey().indexOf('|');
            // A faction id holding a bar would make the key ambiguous; such a pair is not sent.
            if (bar <= 0 || bar != entry.getKey().lastIndexOf('|') || bar == entry.getKey().length() - 1
                    || entry.getValue() == null) {
                continue;
            }
            records.add(new String[] {entry.getKey().substring(0, bar), entry.getKey().substring(bar + 1),
                    Float.toString(entry.getValue())});
        }
        out.append(records.size());
        for (String[] record : records) {
            out.append('\n').append(CoopDelimited.field(record[0])).append('|')
                    .append(CoopDelimited.field(record[1])).append('|').append(record[2]);
        }
        return out.toString();
    }

    /** The reverse of {@link #encodeRelations}: pair key ({@link CoopFactionRelations#pairKey}) to value. */
    public static Map<String, Float> decodeRelations(String encoded) {
        Map<String, Float> out = new LinkedHashMap<>();
        if (encoded == null || encoded.isEmpty()) {
            return out;
        }
        String[] lines = encoded.split("\n", -1);
        int count = Integer.parseInt(lines[0].trim());
        if (lines.length - 1 < count) {
            throw new IllegalArgumentException("Declared " + count + " relations but only "
                    + (lines.length - 1) + " record lines present");
        }
        for (int i = 0; i < count; i++) {
            List<String> fields = CoopDelimited.split(lines[i + 1]);
            if (fields.size() != 3) {
                throw new IllegalArgumentException("Expected 3 relation fields, got " + fields.size());
            }
            out.put(CoopFactionRelations.pairKey(fields.get(0), fields.get(1)),
                    Float.parseFloat(fields.get(2).trim()));
        }
        return out;
    }

    // ---------------------------------------------------------------- the guest's tracker

    /**
     * What the guest should do after one comparison. {@code healed}: a repaired domain now matches
     * (log only; one repair taking is the normal case). {@code recovered}: a domain the players were
     * warned about now matches, so they are told that too. {@code stuck}: a domain that does not warn
     * ({@link Domain#warns()}) and still differs after its repairs (or, never repaired, after
     * {@link #REPAIR_AFTER} misses); logged once per streak, and not repaired again until it matches.
     */
    public record Outcome(Set<Domain> repair, Set<Domain> warn, Set<Domain> healed, Set<Domain> recovered,
                          Set<Domain> differing, Set<Domain> stuck) {
        public Outcome(Set<Domain> repair, Set<Domain> warn, Set<Domain> healed, Set<Domain> recovered,
                       Set<Domain> differing) {
            this(repair, warn, healed, recovered, differing, EnumSet.noneOf(Domain.class));
        }

        public boolean quiet() {
            return repair.isEmpty() && warn.isEmpty() && healed.isEmpty() && recovered.isEmpty()
                    && stuck.isEmpty();
        }
    }

    /**
     * The guest's per-domain streaks. One instance per session; {@link #reset} on every session edge,
     * so a mismatch from before a drop is never counted against the state after it.
     */
    public static final class Tracker {
        private final Map<Domain, Integer> mismatchStreak = new EnumMap<>(Domain.class);
        private final Map<Domain, Integer> repairsInARow = new EnumMap<>(Domain.class);
        private final Set<Domain> warned = EnumSet.noneOf(Domain.class);
        /** Log-only domains reported as stuck; left alone until they match again. */
        private final Set<Domain> givenUp = EnumSet.noneOf(Domain.class);
        private long compared;
        private long mismatches;
        private long repairsRequested;

        /**
         * Compares the host's digest with the guest's. Only domains both sides could read count; a
         * domain missing on either side is left exactly as it was.
         */
        public Outcome compare(Map<Domain, String> host, Map<Domain, String> local) {
            Set<Domain> repair = EnumSet.noneOf(Domain.class);
            Set<Domain> warn = EnumSet.noneOf(Domain.class);
            Set<Domain> healed = EnumSet.noneOf(Domain.class);
            Set<Domain> recovered = EnumSet.noneOf(Domain.class);
            Set<Domain> differing = EnumSet.noneOf(Domain.class);
            Set<Domain> stuck = EnumSet.noneOf(Domain.class);
            if (host == null || local == null) {
                return new Outcome(repair, warn, healed, recovered, differing, stuck);
            }
            for (Domain domain : Domain.values()) {
                String hostValue = host.get(domain);
                String localValue = local.get(domain);
                if (hostValue == null || localValue == null) {
                    continue;
                }
                compared++;
                if (hostValue.equals(localValue)) {
                    mismatchStreak.remove(domain);
                    boolean wasRepaired = repairsInARow.remove(domain) != null;
                    boolean wasStuck = givenUp.remove(domain);
                    if (wasRepaired || wasStuck) {
                        healed.add(domain);
                    }
                    if (warned.remove(domain)) {
                        recovered.add(domain);
                    }
                    continue;
                }
                mismatches++;
                if (givenUp.contains(domain)) {
                    // Already logged as stuck: counted, but neither repaired nor logged again.
                    continue;
                }
                differing.add(domain);
                int streak = mismatchStreak.getOrDefault(domain, 0) + 1;
                if (streak < REPAIR_AFTER) {
                    mismatchStreak.put(domain, streak);
                    continue;
                }
                mismatchStreak.remove(domain);
                if (!domain.repairs()) {
                    givenUp.add(domain);
                    stuck.add(domain);
                    continue;
                }
                int repairs = repairsInARow.getOrDefault(domain, 0) + 1;
                repairsInARow.put(domain, repairs);
                repair.add(domain);
                repairsRequested++;
                if (repairs >= WARN_AFTER_REPAIRS) {
                    if (!domain.warns()) {
                        givenUp.add(domain);
                        stuck.add(domain);
                    } else if (warned.add(domain)) {
                        warn.add(domain);
                    }
                }
            }
            return new Outcome(repair, warn, healed, recovered, differing, stuck);
        }

        public void reset() {
            mismatchStreak.clear();
            repairsInARow.clear();
            warned.clear();
            givenUp.clear();
        }

        /** Log-only domains reported as stuck and not matching since. */
        public Set<Domain> stuck() {
            return Collections.unmodifiableSet(givenUp.isEmpty() ? EnumSet.noneOf(Domain.class)
                    : EnumSet.copyOf(givenUp));
        }

        /** Domains the players have been told about and that have not healed since. */
        public Set<Domain> warned() {
            return Collections.unmodifiableSet(EnumSet.copyOf(warned.isEmpty()
                    ? EnumSet.noneOf(Domain.class) : warned));
        }

        public long comparedCount() {
            return compared;
        }

        public long mismatchCount() {
            return mismatches;
        }

        public long repairsRequested() {
            return repairsRequested;
        }
    }

    /** Player-facing names, joined: "relations between factions and the shared wallet". */
    public static String labels(Set<Domain> domains) {
        List<String> labels = new ArrayList<>();
        if (domains != null) {
            for (Domain domain : Domain.values()) {
                if (domains.contains(domain)) {
                    labels.add(domain.label());
                }
            }
        }
        if (labels.size() <= 1) {
            return labels.isEmpty() ? "" : labels.get(0);
        }
        return String.join(", ", labels.subList(0, labels.size() - 1)) + " and " + labels.get(labels.size() - 1);
    }

    private static String partnerName(boolean forHost, String partner) {
        return partner == null || partner.trim().isEmpty() ? (forHost ? "your partner" : "the host")
                : partner.trim();
    }

    /**
     * The warning both players see when a domain will not come back into step. Reloading the save
     * pair would not help: the guest's own save holds the very state that drifted. A reconnect does
     * for everything but markets, because every connect sends the host's values over in full.
     */
    public static String warning(Set<Domain> domains, boolean forHost, String partner) {
        if (domains == null || domains.isEmpty()) {
            return "";
        }
        String head = "Co-op: your game and " + partnerName(forHost, partner) + "'s still disagree on "
                + labels(domains) + " after " + WARN_AFTER_REPAIRS + " repairs.";
        if (domains.contains(Domain.MARKETS)) {
            return head + " A reconnect would be refused while planets differ, so keep this session"
                    + " going and keep both logs: each lists its planets, to compare.";
        }
        return head + " Co-op keeps trying; if it stays, reconnect, which copies the host's values over"
                + " in full.";
    }

    /** The line after a warned domain comes back into step. */
    public static String recoveredNotice(Set<Domain> domains, boolean forHost, String partner) {
        if (domains == null || domains.isEmpty()) {
            return "";
        }
        return "Co-op: " + labels(domains) + " back in step with " + partnerName(forHost, partner) + ".";
    }

    /** One log line for an outcome that did something. */
    public static String logLine(Outcome outcome) {
        StringBuilder line = new StringBuilder("Coop state check:");
        if (!outcome.repair().isEmpty()) {
            line.append(" repair requested for ").append(encodeDomains(outcome.repair()));
        }
        if (!outcome.healed().isEmpty()) {
            line.append(" back in step: ").append(encodeDomains(outcome.healed()));
        }
        if (!outcome.recovered().isEmpty()) {
            line.append(" warning cleared: ").append(encodeDomains(outcome.recovered()));
        }
        if (!outcome.warn().isEmpty()) {
            line.append(" still differing after ").append(WARN_AFTER_REPAIRS).append(" repairs: ")
                    .append(encodeDomains(outcome.warn()));
        }
        if (!outcome.stuck().isEmpty()) {
            line.append(" left alone, log only (no warning, no more repairs until it matches): ")
                    .append(encodeDomains(outcome.stuck()));
        }
        return line.toString();
    }

    /** Logs and swallows; the check is bookkeeping and must never take a frame down. */
    static void warnFailure(String what, Throwable ex) {
        CoopLog.warn(CoopStateDigest.class, "Coop state check: " + what, ex);
    }
}
