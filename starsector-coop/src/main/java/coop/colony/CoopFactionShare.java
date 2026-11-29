package coop.colony;

import coop.campaign.CoopDelimited;
import coop.util.CoopLog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

import static coop.util.CoopText.requireText;

/**
 * Archon track: the player faction's own state that lives outside the colony screen, shared so both
 * players run one faction. Blueprints, saved ship designs, custom production orders and colony
 * administrators each plug in as a {@link Source}; this class only moves their state.
 *
 * <h2>Model: poll for changes, ship absolute sections</h2>
 *
 * <p>A source reads its state as a few <em>sections</em>, each a key and a canonical text body (one
 * section per hull for saved designs, one for the order book for production). Every {@link #tick}
 * reads them, and a section whose body differs from the last one both games held is sent whole. The
 * receiver hands it to the source, which either takes it as it is ({@link Merge#LATEST}) or merges it
 * with its own ({@link Merge#MERGE}: learned blueprints are a union, the admin roster a set with
 * removals). Same model as {@link CoopColonyManagement.Poll}: the comparison decides whether to send,
 * the payload is absolute, so a duplicate or a late delivery is harmless.
 *
 * <h2>Two edits at once</h2>
 *
 * <p>A {@link Merge#MERGE} section converges by itself: each side merges the other's and sends the
 * union back. A union is never sent twice in one session, so an entry one game cannot take (a
 * blueprint from a mod only the other runs) stays on the side that has it instead of bouncing. A {@link Merge#LATEST} section is answered by the host with the body it holds after
 * taking a guest's section, so when both players changed it inside one poll the guest ends on the
 * host's final copy instead of the two games swapping.
 *
 * <h2>Who wins on a reconnect</h2>
 *
 * <p>When a source starts (a new session, or its rule switched on) the host sends every section and
 * then a {@link Report#DONE} marker; the guest sends nothing for that source until the marker lands.
 * So the host's copy wins for any section both have, and the guest's own sections (a hull only the
 * guest has designs for, blueprints only the guest learned) follow straight after, because a merged or
 * unknown section differs from what the guest now holds. A guest whose source starts later than the
 * host's asks with {@link Report#REQUEST}, and the host answers with a fresh baseline.
 *
 * <h2>Transport</h2>
 *
 * <p>A report rides the reliable {@code COLONY_MGMT} message under its own {@code share} field (see
 * {@code CoopMessages.factionShare}), so it gets acks, resend across a reconnect and the
 * reconnect-grace hold with no new message type. Reports are deduplicated by id here.
 *
 * <p>Pure: the engine is behind {@link Source}, the wire behind {@link Link}.
 */
public final class CoopFactionShare {

    /** How a source takes a peer's section. */
    public enum Merge {
        /** The peer's body replaces the local one; what both hold afterwards is the local re-read. */
        LATEST,
        /**
         * The source merges the body into its own state; the local state can end up a superset, and
         * then it is sent back so the peer gets the merged result too.
         */
        MERGE
    }

    /** One kind of shared state. Every method may be called every poll and must not throw. */
    public interface Source {
        /** Short wire id, unique per source. */
        String id();

        /** True while the host policy for this source is in force. */
        boolean enabled();

        Merge merge(String key);

        /**
         * Every section this engine has now, key to canonical body, in a stable order. A body must be
         * the same text whenever the state is the same. Null when the engine could not be read.
         */
        Map<String, String> read();

        /**
         * Applies the peer's body for {@code key}. Returns the local body after the apply, or null
         * when the engine could not take it (the report is retried up to {@link #APPLY_ATTEMPTS}
         * times, and the section is not sent meanwhile, so a half-applied state never rolls the peer's
         * edit back).
         */
        String apply(String key, String body);

        /** Session edge, or the rule switched off: forget anything kept about the last session. */
        default void reset() {
        }
    }

    /** Everything that touches the wire. */
    public interface Link {
        /** True while a session is live. */
        boolean canSend();

        boolean isHost();

        String localPlayerId();

        /** Sends one encoded {@link Report}. */
        void send(String encodedReport);

        default long nowMillis() {
            return System.currentTimeMillis();
        }
    }

    /**
     * One message.
     *
     * @param kind     {@link #SECTION}, {@link #DONE} or {@link #REQUEST}
     * @param reportId dedup key, unique per sender and session
     */
    public record Report(String kind, String source, String key, String reportId, String body) {
        public static final String SECTION = "S";
        public static final String DONE = "D";
        public static final String REQUEST = "R";
        private static final String TAG = "FS1";

        public Report {
            kind = requireText(kind, "kind");
            source = requireText(source, "source");
            key = CoopDelimited.normalize(key);
            reportId = requireText(reportId, "reportId");
            body = CoopDelimited.normalize(body);
        }

        public String encode() {
            return TAG + '|' + CoopDelimited.field(kind) + '|' + CoopDelimited.field(source) + '|'
                    + CoopDelimited.field(key) + '|' + CoopDelimited.field(reportId) + '|'
                    + CoopDelimited.field(body);
        }

        public static Report decode(String encoded) {
            List<String> fields = CoopDelimited.split(Objects.requireNonNull(encoded, "encoded"));
            if (fields.size() != 6 || !TAG.equals(fields.get(0))) {
                throw new IllegalArgumentException("Malformed faction share report");
            }
            return new Report(fields.get(1), fields.get(2), fields.get(3), fields.get(4), fields.get(5));
        }
    }

    /** How often the replicator ticks this; also the guest's REQUEST resend spacing, times 15. */
    public static final long POLL_INTERVAL_MILLIS = 2000L;
    /** A guest still waiting for the host's baseline asks again this often. */
    static final long REQUEST_RESEND_MILLIS = 30_000L;
    /** Bound on sends of one section per minute; a section bouncing faster is a bug, not play. */
    static final int MAX_SENDS_PER_MINUTE = 10;
    /** Reports bigger than this are refused at the sender (the TCP frame cap is 1 MB). */
    static final int MAX_REPORT_CHARS = 600_000;
    /** How many times a failed apply is tried, the delivery included. */
    static final int APPLY_ATTEMPTS = 3;
    /** Bound on the dedup ledger. */
    static final int LEDGER_CAPACITY = 4096;

    private final Link link;
    private final Map<String, Source> sources = new LinkedHashMap<>();
    private final Map<String, SourceState> states = new LinkedHashMap<>();
    private final Set<String> applied = new LinkedHashSet<>();
    private long counter;
    private String epoch = "0";

    public CoopFactionShare(Link link, List<Source> sourceList) {
        this.link = Objects.requireNonNull(link, "link");
        for (Source source : Objects.requireNonNull(sourceList, "sourceList")) {
            sources.put(source.id(), source);
            states.put(source.id(), new SourceState());
        }
    }

    /** Session (re)start: everything known about the peer is forgotten and every source re-arms. */
    public void start() {
        for (SourceState state : states.values()) {
            state.clear();
        }
        for (Source source : sources.values()) {
            resetSource(source);
        }
        applied.clear();
        counter = 0;
        epoch = Long.toString(link.nowMillis(), 36);
    }

    /** Session teardown. */
    public void reset() {
        start();
    }

    /** One poll. Sends what changed; never throws. */
    public void tick() {
        if (!link.canSend()) {
            return;
        }
        long now = link.nowMillis();
        for (Source source : sources.values()) {
            SourceState state = states.get(source.id());
            if (!enabled(source)) {
                if (state.running) {
                    state.clear();
                    resetSource(source);
                    CoopLog.info(CoopFactionShare.class, "Coop faction share stopped: " + source.id());
                }
                continue;
            }
            if (!state.running) {
                state.running = true;
                state.baselineToSend = link.isHost();
                state.waitingForHost = !link.isHost();
                CoopLog.info(CoopFactionShare.class, "Coop faction share started: " + source.id()
                        + (link.isHost() ? " (sending the baseline)" : " (waiting for the host's baseline)"));
            }
            if (state.waitingForHost) {
                if (now - state.lastRequestMillis >= REQUEST_RESEND_MILLIS) {
                    state.lastRequestMillis = now;
                    sendRaw(new Report(Report.REQUEST, source.id(), "", nextId(), ""));
                }
                continue;
            }
            retryPending(source, state);
            Map<String, String> current = read(source);
            if (current == null) {
                continue;
            }
            boolean baseline = state.baselineToSend;
            state.baselineToSend = false;
            for (Map.Entry<String, String> section : current.entrySet()) {
                String key = section.getKey();
                String body = section.getValue() == null ? "" : section.getValue();
                if (state.pending.containsKey(key)) {
                    PendingApply pending = state.pending.get(key);
                    if (pending.gaveUp || body.equals(pending.body)) {
                        // Applied after all, or given up on: what this game holds now is the
                        // baseline, so only a later local change goes out.
                        state.pending.remove(key);
                        state.synced.put(key, body);
                    }
                    continue;
                }
                if (baseline) {
                    sendSection(source, state, key, body, now);
                } else if (!body.equals(state.synced.get(key))) {
                    if (source.merge(key) == Merge.MERGE && body.equals(state.lastSent.get(key))) {
                        // The partner already has this exact union (delivery is reliable) and answered
                        // with less: what is missing there is what its game cannot take, such as a
                        // blueprint from a mod only this side runs. Sending it again would loop.
                        state.synced.put(key, body);
                        continue;
                    }
                    sendSection(source, state, key, body, now);
                }
            }
            if (baseline) {
                sendRaw(new Report(Report.DONE, source.id(), "", nextId(), ""));
            }
        }
    }

    /** One inbound report. Never throws for a malformed body; logs and drops it. */
    public void receive(String encoded) {
        Report report;
        try {
            report = Report.decode(encoded);
        } catch (RuntimeException ex) {
            CoopLog.warn(CoopFactionShare.class, "Coop faction share dropped a malformed report", ex);
            return;
        }
        Source source = sources.get(report.source());
        if (source == null) {
            CoopLog.warn(CoopFactionShare.class, "Coop faction share: unknown source " + report.source());
            return;
        }
        if (!enabled(source)) {
            return;
        }
        SourceState state = states.get(source.id());
        switch (report.kind()) {
            case Report.REQUEST -> {
                if (link.isHost()) {
                    state.running = true;
                    state.waitingForHost = false;
                    state.baselineToSend = true;
                }
            }
            case Report.DONE -> {
                if (!link.isHost() && state.waitingForHost) {
                    state.waitingForHost = false;
                    CoopLog.info(CoopFactionShare.class, "Coop faction share: host baseline in for "
                            + source.id());
                }
            }
            case Report.SECTION -> receiveSection(source, state, report);
            default -> CoopLog.warn(CoopFactionShare.class, "Coop faction share: unknown kind " + report.kind());
        }
    }

    private void receiveSection(Source source, SourceState state, Report report) {
        if (!applied.add(report.reportId())) {
            return;
        }
        while (applied.size() > LEDGER_CAPACITY) {
            applied.remove(applied.iterator().next());
        }
        // A section the host sent before this guest's source started is part of the host's baseline:
        // take it, and keep waiting for the marker.
        if (!state.running) {
            state.running = true;
            state.waitingForHost = !link.isHost();
        }
        String after = apply(source, report.key(), report.body());
        if (after == null) {
            state.pending.put(report.key(), new PendingApply(report.body()));
            CoopLog.warn(CoopFactionShare.class, "Coop faction share: " + source.id() + "/" + report.key()
                    + " did not apply; holding this section until it does");
            return;
        }
        state.pending.remove(report.key());
        if (source.merge(report.key()) == Merge.MERGE) {
            state.synced.put(report.key(), report.body());
            return;
        }
        state.synced.put(report.key(), after);
        // LATEST crossing: both players changed the same section inside one poll, so each game is
        // about to take the other's. The host answers every guest section with what it now holds,
        // which the guest takes last, so both end on one copy. Without a crossing the echo is the
        // guest's own body and changes nothing there.
        if (link.isHost() && !state.waitingForHost) {
            sendSection(source, state, report.key(), after, link.nowMillis());
        }
    }

    private void retryPending(Source source, SourceState state) {
        for (Map.Entry<String, PendingApply> entry : new ArrayList<>(state.pending.entrySet())) {
            PendingApply pending = entry.getValue();
            if (pending.attempts >= APPLY_ATTEMPTS) {
                continue;
            }
            pending.attempts++;
            String after = apply(source, entry.getKey(), pending.body);
            if (after != null) {
                state.pending.remove(entry.getKey());
                state.synced.put(entry.getKey(),
                        source.merge(entry.getKey()) == Merge.MERGE ? pending.body : after);
            } else if (pending.attempts >= APPLY_ATTEMPTS) {
                // The half-applied local copy must not go back out as a change: the next poll takes
                // it as the baseline, and only a later local edit (or the partner's) moves it again.
                pending.gaveUp = true;
                CoopLog.warn(CoopFactionShare.class, "Coop faction share: gave up applying " + source.id()
                        + "/" + entry.getKey() + "; keeping the local copy until either player changes it");
            }
        }
    }

    private void sendSection(Source source, SourceState state, String key, String body, long now) {
        Deque<Long> times = state.sendTimes.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() > 60_000L) {
            times.pollFirst();
        }
        if (times.size() >= MAX_SENDS_PER_MINUTE) {
            if (state.stormWarned.add(key)) {
                CoopLog.warn(CoopFactionShare.class, "Coop faction share: " + source.id() + "/" + key
                        + " changed " + times.size() + " times in a minute; holding it back");
            }
            return;
        }
        state.stormWarned.remove(key);
        Report report = new Report(Report.SECTION, source.id(), key, nextId(), body);
        String encoded = report.encode();
        if (encoded.length() > MAX_REPORT_CHARS) {
            state.synced.put(key, body);
            CoopLog.warn(CoopFactionShare.class, "Coop faction share: " + source.id() + "/" + key + " is "
                    + encoded.length() + " characters, over the " + MAX_REPORT_CHARS + " cap; not sent");
            return;
        }
        times.addLast(now);
        state.synced.put(key, body);
        state.lastSent.put(key, body);
        link.send(encoded);
    }

    private void sendRaw(Report report) {
        link.send(report.encode());
    }

    private String nextId() {
        String player = link.localPlayerId();
        return (player == null || player.isBlank() ? "local" : player) + ":" + epoch + ":" + (++counter);
    }

    private static boolean enabled(Source source) {
        try {
            return source.enabled();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFactionShare.class, "Coop faction share: could not read the rule for "
                    + source.id(), ex);
            return false;
        }
    }

    private static void resetSource(Source source) {
        try {
            source.reset();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFactionShare.class, "Coop faction share: could not reset " + source.id(), ex);
        }
    }

    private static Map<String, String> read(Source source) {
        try {
            return source.read();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFactionShare.class, "Coop faction share: could not read " + source.id(), ex);
            return null;
        }
    }

    private static String apply(Source source, String key, String body) {
        try {
            return source.apply(key, body);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopFactionShare.class, "Coop faction share: applying " + source.id() + "/" + key
                    + " failed", ex);
            return null;
        }
    }

    // ---- Diagnostics -----------------------------------------------------------------------------

    /** Per source: whether it runs, how many sections it has, and a digest of them (bridge verb). */
    public Map<String, Summary> summary() {
        Map<String, Summary> out = new LinkedHashMap<>();
        for (Source source : sources.values()) {
            SourceState state = states.get(source.id());
            Map<String, String> current = enabled(source) ? read(source) : null;
            out.put(source.id(), new Summary(enabled(source), state.running, state.waitingForHost,
                    current == null ? 0 : current.size(), current == null ? "" : digest(current),
                    state.pending.size()));
        }
        return out;
    }

    /**
     * This side's value for the periodic state check ({@code CoopStateDigest.Domain.FACTION}): one
     * {@link #digest} per running source, hashed together. Empty when no source runs, or when any
     * running source is not settled this poll (still waiting for the host's baseline, an apply held
     * for a retry, or a read that failed), since a half-taken state would only read as a mismatch.
     */
    public String checkDigest() {
        Map<String, String> lines = new TreeMap<>();
        for (Source source : sources.values()) {
            SourceState state = states.get(source.id());
            if (!enabled(source) || state == null || !state.running) {
                continue;
            }
            if (state.waitingForHost || !state.pending.isEmpty()) {
                return "";
            }
            Map<String, String> current = read(source);
            if (current == null) {
                return "";
            }
            lines.put(source.id(), digest(current));
        }
        if (lines.isEmpty()) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, String> entry : lines.entrySet()) {
            text.append(entry.getKey()).append('=').append(entry.getValue()).append('\n');
        }
        return digest(Map.of("fs", text.toString()));
    }

    /** What {@link #summary} says about one source. */
    public record Summary(boolean enabled, boolean running, boolean waitingForHost, int sections,
                          String digest, int pendingApplies) {
    }

    /**
     * A stable 64-bit FNV-1a digest over the sections in key order, so two games can compare their
     * state without shipping it.
     */
    public static String digest(Map<String, String> sections) {
        long hash = 0xcbf29ce484222325L;
        for (Map.Entry<String, String> entry : new TreeMap<>(sections).entrySet()) {
            String line = entry.getKey() + '\u0001' + (entry.getValue() == null ? "" : entry.getValue()) + '\u0002';
            for (int i = 0; i < line.length(); i++) {
                hash ^= line.charAt(i);
                hash *= 0x100000001b3L;
            }
        }
        return Long.toHexString(hash);
    }

    /** Test seam: whether a source is waiting for the host's baseline. */
    boolean waitingForHost(String sourceId) {
        SourceState state = states.get(sourceId);
        return state != null && state.waitingForHost;
    }

    /** Test seam: the body last known to be held by both games. */
    String synced(String sourceId, String key) {
        SourceState state = states.get(sourceId);
        return state == null ? null : state.synced.get(key);
    }

    private static final class SourceState {
        boolean running;
        boolean baselineToSend;
        boolean waitingForHost;
        long lastRequestMillis = Long.MIN_VALUE / 2;
        final Map<String, String> synced = new LinkedHashMap<>();
        /** The body last sent per key this session. */
        final Map<String, String> lastSent = new LinkedHashMap<>();
        final Map<String, PendingApply> pending = new LinkedHashMap<>();
        final Map<String, Deque<Long>> sendTimes = new LinkedHashMap<>();
        final Set<String> stormWarned = new LinkedHashSet<>();

        void clear() {
            running = false;
            baselineToSend = false;
            waitingForHost = false;
            lastRequestMillis = Long.MIN_VALUE / 2;
            synced.clear();
            lastSent.clear();
            pending.clear();
            sendTimes.clear();
            stormWarned.clear();
        }
    }

    private static final class PendingApply {
        final String body;
        int attempts = 1;
        boolean gaveUp;

        PendingApply(String body) {
            this.body = body;
        }
    }

    // ---- Shared body helpers ---------------------------------------------------------------------

    /** Lines of a body, ignoring blank ones. */
    public static List<String> lines(String body) {
        List<String> out = new ArrayList<>();
        if (body == null || body.isEmpty()) {
            return out;
        }
        for (String line : body.split("\n", -1)) {
            if (!line.isEmpty()) {
                out.add(line);
            }
        }
        return out;
    }

    /** One body line from fields, each escaped. */
    public static String line(String... fields) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                out.append('|');
            }
            out.append(CoopDelimited.field(fields[i]));
        }
        return out.toString();
    }
}
