package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.econ.RecentUnrest;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCells;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel.IncidentType;
import com.fs.starfarer.api.util.Misc;
import coop.campaign.CoopDelimited;
import coop.handshake.CoopChecksum;
import coop.time.CoopClockReconciler;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Luddic Path cells on the guest's game, copied from the host's, incidents included.
 *
 * <p><b>Why.</b> Vanilla's {@code LuddicPathBaseManager} plants Pather cells on markets with Pather
 * interest (heavy industry, AI cores and the like), player colonies included. Each is a market
 * condition ({@code pather_cells}, "Active Luddic Path cells", -1 stability while active) and an
 * intel entry. The guest's copy of the manager is on the suppressor's list, so the guest's game had
 * no cells at all: its colonies read one stability point higher than the host's, its colony income
 * half was worked out from that, and it never heard that cells had been found on its own colony.
 *
 * <p><b>How.</b> The host's one-second warning poll reads every market's cells into {@link Cell}
 * records, and {@code EXPEDITION_WARNING} carries the set under {@code cells} whenever its hash
 * changes. The guest's five-second pass adds, updates or ends cells to match, with
 * {@link CoopMirroredCellsIntel}: vanilla's own cells class, so the condition, the stability penalty,
 * the intel entry and the Pather base's list all work as vanilla's, minus the incident rolls, which
 * stay the host's.
 *
 * <p><b>Incidents.</b> Vanilla's cells roll their own incidents: low-level attacks ({@code
 * REDUCED_STABILITY}, three points of recent unrest) or sabotage ({@code INDUSTRY_SABOTAGE}, an
 * industry disrupted for a few months), each one a success or averted by local security. A cell keeps
 * its last incident for 180 days and rolls no new one meanwhile. The host's record of it rides the
 * cell as an {@link Incident}, stamped with the host's clock (the two clocks are reconciled), and the
 * guest's copy takes it once: the entry's "Recent events", the disruption until the host's ends, and,
 * while the incident is {@linkplain Incident#freshAt fresh}, the unrest and vanilla's "Incident" feed
 * line. An older incident (a guest that missed it) is recorded and its disruption put right, with no
 * unrest added late and no feed line.
 */
public final class CoopPatherCells {

    /** Campaign-calendar milliseconds in one game day. */
    static final long DAY_MILLIS = CoopClockReconciler.MILLIS_PER_GAME_DAY;
    /** Two readings of one incident's time this close are the same incident. */
    static final long SAME_INCIDENT_MILLIS = 2 * DAY_MILLIS;
    /** An incident this recent is news: its unrest lands and its feed line shows. */
    static final long FRESH_MILLIS = 3 * DAY_MILLIS;
    /** Vanilla forgets an incident after 180 days ({@code LuddicPathCellsIntel.advanceImpl}). */
    static final long INCIDENT_MEMORY_MILLIS = 180 * DAY_MILLIS;
    /** Vanilla's unrest for a successful {@code REDUCED_STABILITY} incident. */
    static final int INCIDENT_UNREST = 3;

    private CoopPatherCells() {
    }

    /**
     * The host's last incident at one market's cells.
     *
     * @param type           {@code LuddicPathCellsIntel.IncidentType} name
     * @param industryId     the industry a sabotage aimed at, empty otherwise
     * @param at             the host's clock when it happened
     * @param disruptedUntil the host's clock when the sabotaged industry's disruption ends, 0 for none
     * @param unrest         the host's recent unrest right after a successful low-level attack, 0
     *                       otherwise; absolute, so the guest lands on it from wherever it stood
     */
    public record Incident(String type, boolean succeeded, String industryId, long at, long disruptedUntil,
                           int unrest) {
        public Incident {
            type = CoopDelimited.normalize(type);
            industryId = CoopDelimited.normalize(industryId);
        }

        /** The same incident as {@code other}, read at another moment or on the other game. */
        public boolean sameAs(Incident other) {
            return other != null && type.equals(other.type) && Math.abs(at - other.at) < SAME_INCIDENT_MILLIS;
        }

        public boolean freshAt(long now) {
            return now - at <= FRESH_MILLIS;
        }

        boolean forgottenAt(long now) {
            return now - at >= INCIDENT_MEMORY_MILLIS;
        }
    }

    /** One market's cells; {@code sleeper} cells cost no stability; {@code incident} may be null. */
    public record Cell(String marketId, boolean sleeper, Incident incident) {
        public Cell {
            marketId = CoopDelimited.normalize(marketId);
        }

        public Cell(String marketId, boolean sleeper) {
            this(marketId, sleeper, null);
        }

        String encode() {
            String base = CoopDelimited.field(marketId) + "|" + (sleeper ? "1" : "0");
            if (incident == null) {
                return base;
            }
            return base + "|" + CoopDelimited.field(incident.type()) + "|" + (incident.succeeded() ? "1" : "0")
                    + "|" + CoopDelimited.field(incident.industryId()) + "|" + incident.at()
                    + "|" + incident.disruptedUntil() + "|" + incident.unrest();
        }

        /** Two fields (no incident, and every older host) or eight. */
        static Cell decode(String line) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() != 2 && fields.size() != 8) {
                throw new IllegalArgumentException("Expected 2 or 8 Pather cell fields, got " + fields.size());
            }
            boolean sleeper = "1".equals(fields.get(1).trim());
            if (fields.size() == 2) {
                return new Cell(fields.get(0), sleeper);
            }
            try {
                return new Cell(fields.get(0), sleeper, new Incident(fields.get(2), "1".equals(fields.get(3).trim()),
                        fields.get(4), Long.parseLong(fields.get(5).trim()), Long.parseLong(fields.get(6).trim()),
                        Integer.parseInt(fields.get(7).trim())));
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("Malformed Pather cell incident: " + line, ex);
            }
        }
    }

    // ---- Codec ---------------------------------------------------------------------------------

    public static String encodeSet(Collection<Cell> records) {
        List<String> lines = new ArrayList<>();
        if (records != null) {
            for (Cell record : records) {
                if (record != null) {
                    lines.add(record.encode());
                }
            }
        }
        lines.sort(null);
        return String.join("\n", lines);
    }

    public static List<Cell> decodeSet(String encoded) {
        List<Cell> records = new ArrayList<>();
        if (encoded == null || encoded.isEmpty()) {
            return records;
        }
        for (String line : encoded.split("\n", -1)) {
            records.add(Cell.decode(line));
        }
        return records;
    }

    public static String setHash(Collection<Cell> records) {
        return CoopChecksum.sha256Text(encodeSet(records));
    }

    // ---- Host capture --------------------------------------------------------------------------

    /** One market's incident as the host last read it, and the cell's day count at that read. */
    record Seen(Incident incident, float since) {
    }

    /**
     * The host's incident from this poll's reading of a cell. The stamp is fixed the first time an
     * incident is seen, so the set's hash does not move as days pass: the same type, outcome and
     * industry with a day count that has not gone back is the same incident. Vanilla resets the day
     * count to zero at each new incident, and pauses it while the cells sleep, which is why the time
     * is not worked out afresh each poll.
     */
    static Seen track(Seen previous, String type, boolean succeeded, String industryId, float since, long now,
                      float disruptedDays, int unrest) {
        String industry = CoopDelimited.normalize(industryId);
        if (previous != null && previous.incident().type().equals(CoopDelimited.normalize(type))
                && previous.incident().succeeded() == succeeded
                && previous.incident().industryId().equals(industry)
                && since + 0.01f >= previous.since()) {
            return new Seen(previous.incident(), since);
        }
        long at = now - Math.round((double) Math.max(0f, since) * DAY_MILLIS);
        long until = succeeded && disruptedDays > 0f ? now + Math.round((double) disruptedDays * DAY_MILLIS) : 0L;
        return new Seen(new Incident(type, succeeded, industry, at, until, succeeded ? Math.max(0, unrest) : 0),
                since);
    }

    /**
     * The host's poll. Holds each market's incident stamp between polls; a market without a live
     * incident drops out.
     */
    public static final class HostCapture implements Supplier<List<Cell>> {
        private final Map<String, Seen> seen = new HashMap<>();
        private boolean warnedIncidents;

        /** The host's cells, or {@code null} when this poll could not read the economy. */
        @Override
        public List<Cell> get() {
            try {
                SectorAPI sector = Global.getSector();
                EconomyAPI economy = sector == null ? null : sector.getEconomy();
                if (economy == null) {
                    return null;
                }
                long now = sector.getClock() == null ? 0L : sector.getClock().getTimestamp();
                Map<String, Seen> live = new HashMap<>();
                List<Cell> cells = new ArrayList<>();
                for (MarketAPI market : economy.getMarketsCopy()) {
                    LuddicPathCellsIntel intel = cellsOf(market);
                    if (intel == null || intel.isEnding() || intel.isEnded()) {
                        continue;
                    }
                    Seen incident = readIncident(intel, market, seen.get(market.getId()), now);
                    if (incident != null) {
                        live.put(market.getId(), incident);
                    }
                    cells.add(new Cell(market.getId(), intel.isSleeper(),
                            incident == null ? null : incident.incident()));
                }
                seen.clear();
                seen.putAll(live);
                return cells;
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPatherCells.class, "Failed to read the host's Pather cells", ex);
                return null;
            }
        }

        private Seen readIncident(LuddicPathCellsIntel intel, MarketAPI market, Seen previous, long now) {
            try {
                if (!IncidentFields.available()) {
                    return null;
                }
                Object prev = IncidentFields.prevIncident(intel);
                if (!(prev instanceof IncidentType type)) {
                    return null;
                }
                boolean succeeded = IncidentFields.succeeded(intel);
                Object data = IncidentFields.data(intel);
                Industry industry = data instanceof Industry ind ? ind : null;
                float disrupted = succeeded && industry != null ? industry.getDisruptedDays() : 0f;
                int unrest = succeeded && type == IncidentType.REDUCED_STABILITY ? RecentUnrest.getPenalty(market) : 0;
                return track(previous, type.name(), succeeded, industry == null ? "" : industry.getId(),
                        IncidentFields.since(intel), now, disrupted, unrest);
            } catch (Throwable t) {
                if (!warnedIncidents) {
                    warnedIncidents = true;
                    CoopLog.warn(CoopPatherCells.class, "Failed to read a Pather cell incident; cells still copy", t);
                }
                return null;
            }
        }
    }

    /**
     * Vanilla keeps the last incident in protected fields with no getters. The script classloader
     * refuses {@code java.lang.reflect}, so they are read through {@code java.lang.invoke}, the
     * {@code CoopBaseAuthority} pattern; a failure leaves incidents uncopied and the cells as they are.
     */
    private static final class IncidentFields {
        private static boolean resolved;
        private static MethodHandle prevIncident;
        private static MethodHandle succeeded;
        private static MethodHandle data;
        private static MethodHandle since;

        static synchronized boolean available() {
            if (!resolved) {
                resolved = true;
                try {
                    MethodHandles.Lookup lookup =
                            MethodHandles.privateLookupIn(LuddicPathCellsIntel.class, MethodHandles.lookup());
                    prevIncident = lookup.findGetter(LuddicPathCellsIntel.class, "prevIncident", IncidentType.class);
                    succeeded = lookup.findGetter(LuddicPathCellsIntel.class, "prevIncidentSucceeded", boolean.class);
                    data = lookup.findGetter(LuddicPathCellsIntel.class, "prevIncidentData", Object.class);
                    since = lookup.findGetter(LuddicPathCellsIntel.class, "sincePrevIncident", float.class);
                } catch (Throwable t) {
                    prevIncident = null;
                    CoopLog.warn(CoopPatherCells.class, "Pather cell incidents cannot be read on this game", t);
                }
            }
            return prevIncident != null;
        }

        static Object prevIncident(LuddicPathCellsIntel intel) throws Throwable {
            return prevIncident.invoke(intel);
        }

        static boolean succeeded(LuddicPathCellsIntel intel) throws Throwable {
            return (boolean) succeeded.invoke(intel);
        }

        static Object data(LuddicPathCellsIntel intel) throws Throwable {
            return data.invoke(intel);
        }

        static float since(LuddicPathCellsIntel intel) throws Throwable {
            return (float) since.invoke(intel);
        }
    }

    /** The cells intel behind a market's {@code pather_cells} condition, or null. */
    static LuddicPathCellsIntel cellsOf(MarketAPI market) {
        if (market == null || market.getId() == null) {
            return null;
        }
        MarketConditionAPI condition = market.getCondition(Conditions.PATHER_CELLS);
        if (condition == null || !(condition.getPlugin() instanceof LuddicPathCells cells)) {
            return null;
        }
        return cells.getIntel();
    }

    // ---- Guest reconcile -----------------------------------------------------------------------

    public enum ActionType {
        REMOVE,
        /** Cells this game has, sleeping where the host's are active or the other way round. */
        UPDATE,
        ADD,
        /** The host's cells had an incident this game's copy has not taken yet. */
        INCIDENT
    }

    /** {@code fresh} only matters for {@link ActionType#INCIDENT}: see {@link Incident#freshAt}. */
    public record Action(ActionType type, Cell record, boolean fresh) {
        public Action {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(record, "record");
        }

        public Action(ActionType type, Cell record) {
            this(type, record, false);
        }
    }

    /** Removes, then updates, then adds, then incidents (a new copy takes its incident after it exists). */
    public static List<Action> plan(Collection<Cell> desired, Collection<Cell> local, long now) {
        Map<String, Cell> want = byMarket(desired);
        Map<String, Cell> have = byMarket(local);
        List<Action> removes = new ArrayList<>();
        List<Action> updates = new ArrayList<>();
        List<Action> adds = new ArrayList<>();
        List<Action> incidents = new ArrayList<>();
        for (Map.Entry<String, Cell> entry : have.entrySet()) {
            if (!want.containsKey(entry.getKey())) {
                removes.add(new Action(ActionType.REMOVE, entry.getValue()));
            }
        }
        for (Map.Entry<String, Cell> entry : want.entrySet()) {
            Cell wanted = entry.getValue();
            Cell mine = have.get(entry.getKey());
            if (mine == null) {
                adds.add(new Action(ActionType.ADD, wanted));
            } else if (mine.sleeper() != wanted.sleeper()) {
                updates.add(new Action(ActionType.UPDATE, wanted));
            }
            Incident incident = wanted.incident();
            if (incident != null && !incident.forgottenAt(now)
                    && (mine == null || !incident.sameAs(mine.incident()))) {
                incidents.add(new Action(ActionType.INCIDENT, wanted, incident.freshAt(now)));
            }
        }
        List<Action> plan = new ArrayList<>(removes);
        plan.addAll(updates);
        plan.addAll(adds);
        plan.addAll(incidents);
        return plan;
    }

    private static Map<String, Cell> byMarket(Collection<Cell> records) {
        Map<String, Cell> out = new LinkedHashMap<>();
        if (records != null) {
            for (Cell record : records) {
                if (record != null && !record.marketId().isEmpty()) {
                    out.put(record.marketId(), record);
                }
            }
        }
        return out;
    }

    /** What the guest's reconcile touches. */
    public interface World {
        /** This game's copies, each with the incident it holds. */
        List<Cell> local();

        void add(Cell record);

        void update(Cell record);

        void remove(Cell record);

        /** The host's incident onto this game's copy; {@code fresh} also lands its unrest and feed line. */
        void incident(Cell record, boolean fresh);

        /**
         * Ends this game's own vanilla cells, which the copies then replace; returns how many. They
         * come from before the guest's manager was held back (a new game's opening days) and roll
         * incidents of their own.
         */
        int endLocalVanilla();
    }

    /** Applies the plan; returns how many steps it took, this game's own cells ended included. */
    public static int apply(World world, Collection<Cell> desired, long now) {
        int ended = 0;
        try {
            ended = world.endLocalVanilla();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPatherCells.class, "Failed to end this game's own Pather cells", ex);
        }
        List<Action> plan = plan(desired, world.local(), now);
        for (Action action : plan) {
            try {
                switch (action.type()) {
                    case REMOVE -> world.remove(action.record());
                    case UPDATE -> world.update(action.record());
                    case ADD -> world.add(action.record());
                    case INCIDENT -> world.incident(action.record(), action.fresh());
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPatherCells.class, "Failed to " + action.type() + " Pather cells at "
                        + action.record().marketId(), ex);
            }
        }
        return ended + plan.size();
    }

    static IncidentType incidentType(String name) {
        try {
            return name == null || name.isEmpty() ? null : IncidentType.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    /** The engine-backed world: this game's markets. */
    public static final class SectorWorld implements World {
        private final EconomyAPI economy;
        private final LongSupplier clock;

        public SectorWorld(EconomyAPI economy, LongSupplier clock) {
            this.economy = Objects.requireNonNull(economy, "economy");
            this.clock = Objects.requireNonNull(clock, "clock");
        }

        @Override
        public List<Cell> local() {
            long now = clock.getAsLong();
            List<Cell> out = new ArrayList<>();
            for (MarketAPI market : economy.getMarketsCopy()) {
                if (cellsOf(market) instanceof CoopMirroredCellsIntel mirror && !mirror.isEnding() && !mirror.isEnded()) {
                    out.add(new Cell(market.getId(), mirror.isSleeper(), mirror.incidentRecord(now)));
                }
            }
            return out;
        }

        @Override
        public int endLocalVanilla() {
            int ended = 0;
            for (MarketAPI market : economy.getMarketsCopy()) {
                LuddicPathCellsIntel intel = cellsOf(market);
                if (intel == null || intel instanceof CoopMirroredCellsIntel || intel.isEnded()) {
                    continue;
                }
                // Vanilla's own way out: the condition goes with the ending, the script with the end.
                intel.abortIncident();
                intel.endImmediately();
                market.reapplyConditions();
                ended++;
            }
            return ended;
        }

        @Override
        public void add(Cell record) {
            MarketAPI market = economy.getMarket(record.marketId());
            if (market == null || market.hasCondition(Conditions.PATHER_CELLS)) {
                return;
            }
            // The constructor adds the condition, the intel entry (a message for a player colony, as
            // vanilla's does) and its script.
            new CoopMirroredCellsIntel(market, record.sleeper());
            market.reapplyConditions();
        }

        @Override
        public void update(Cell record) {
            MarketAPI market = economy.getMarket(record.marketId());
            LuddicPathCellsIntel intel = cellsOf(market);
            if (intel == null) {
                return;
            }
            if (record.sleeper()) {
                intel.makeSleeper();
            } else {
                // A disruption timeout this game set (its copy of the Pather base going down) is the
                // host's to run out, so it is cleared before waking the cells.
                intel.makeSleeper(0f);
                intel.makeActiveIfPossible();
            }
            market.reapplyConditions();
        }

        @Override
        public void remove(Cell record) {
            MarketAPI market = economy.getMarket(record.marketId());
            LuddicPathCellsIntel intel = cellsOf(market);
            if (intel == null) {
                return;
            }
            // Vanilla's own way out: the condition goes at once, the entry after its ended days.
            intel.endAfterDelay();
            market.reapplyConditions();
        }

        @Override
        public void incident(Cell record, boolean fresh) {
            Incident incident = record.incident();
            MarketAPI market = economy.getMarket(record.marketId());
            if (incident == null || !(cellsOf(market) instanceof CoopMirroredCellsIntel mirror)) {
                return;
            }
            IncidentType type = incidentType(incident.type());
            if (type == null) {
                return;
            }
            long now = clock.getAsLong();
            Industry industry = incident.industryId().isEmpty() ? null : market.getIndustry(incident.industryId());
            mirror.recordHostIncident(type, incident.succeeded(), industry,
                    Math.max(0f, (now - incident.at()) / (float) DAY_MILLIS));
            if (incident.succeeded()) {
                if (industry != null && incident.disruptedUntil() > now) {
                    // Absolute, so a late copy still ends when the host's does; vanilla's useMax keeps
                    // a longer disruption from elsewhere.
                    float remaining = (incident.disruptedUntil() - now) / (float) DAY_MILLIS;
                    if (industry.getDisruptedDays() < remaining - 0.5f) {
                        industry.setDisrupted(remaining, true);
                    }
                }
                if (fresh && type == IncidentType.REDUCED_STABILITY) {
                    String reason = sabotageReason();
                    if (incident.unrest() > 0) {
                        CoopRaidOutcomeSync.applyUnrest(market, incident.unrest(), reason);
                    } else {
                        RecentUnrest.get(market).add(INCIDENT_UNREST, reason);
                    }
                }
            }
            if (fresh) {
                mirror.announceIncident();
            }
        }

        /** Vanilla's reason line: "Pather sabotage". */
        private static String sabotageReason() {
            try {
                return Misc.ucFirst(Global.getSector().getFaction(Factions.LUDDIC_PATH).getPersonNamePrefix())
                        + " sabotage";
            } catch (RuntimeException | LinkageError ex) {
                return "Pather sabotage";
            }
        }
    }
}
