package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.impl.campaign.ids.Conditions;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCells;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel;
import coop.campaign.CoopDelimited;
import coop.handshake.CoopChecksum;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Luddic Path cells on the guest's game, copied from the host's.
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
 * <p>What still differs: an incident the host's cells cause (sabotage disrupting an industry, the
 * stability hit after it) happens on the host's game only.
 */
public final class CoopPatherCells {

    private CoopPatherCells() {
    }

    /** One market's cells; {@code sleeper} cells cost no stability. */
    public record Cell(String marketId, boolean sleeper) {
        public Cell {
            marketId = CoopDelimited.normalize(marketId);
        }

        String encode() {
            return CoopDelimited.field(marketId) + "|" + (sleeper ? "1" : "0");
        }

        static Cell decode(String line) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() != 2) {
                throw new IllegalArgumentException("Expected 2 Pather cell fields, got " + fields.size());
            }
            return new Cell(fields.get(0), "1".equals(fields.get(1).trim()));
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

    /** The host's cells, or {@code null} when this poll could not read the economy. */
    public static List<Cell> captureHost() {
        try {
            SectorAPI sector = Global.getSector();
            EconomyAPI economy = sector == null ? null : sector.getEconomy();
            if (economy == null) {
                return null;
            }
            List<Cell> cells = new ArrayList<>();
            for (MarketAPI market : economy.getMarketsCopy()) {
                LuddicPathCellsIntel intel = cellsOf(market);
                if (intel != null && !intel.isEnding() && !intel.isEnded()) {
                    cells.add(new Cell(market.getId(), intel.isSleeper()));
                }
            }
            return cells;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPatherCells.class, "Failed to read the host's Pather cells", ex);
            return null;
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
        ADD
    }

    public record Action(ActionType type, Cell record) {
        public Action {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(record, "record");
        }
    }

    public static List<Action> plan(Collection<Cell> desired, Collection<Cell> local) {
        Map<String, Cell> want = byMarket(desired);
        Map<String, Cell> have = byMarket(local);
        List<Action> removes = new ArrayList<>();
        List<Action> updates = new ArrayList<>();
        List<Action> adds = new ArrayList<>();
        for (Map.Entry<String, Cell> entry : have.entrySet()) {
            if (!want.containsKey(entry.getKey())) {
                removes.add(new Action(ActionType.REMOVE, entry.getValue()));
            }
        }
        for (Map.Entry<String, Cell> entry : want.entrySet()) {
            Cell mine = have.get(entry.getKey());
            if (mine == null) {
                adds.add(new Action(ActionType.ADD, entry.getValue()));
            } else if (mine.sleeper() != entry.getValue().sleeper()) {
                updates.add(new Action(ActionType.UPDATE, entry.getValue()));
            }
        }
        List<Action> plan = new ArrayList<>(removes);
        plan.addAll(updates);
        plan.addAll(adds);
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
        List<Cell> local();

        void add(Cell record);

        void update(Cell record);

        void remove(Cell record);
    }

    /** Applies the plan; returns how many steps it took. */
    public static int apply(World world, Collection<Cell> desired) {
        List<Action> plan = plan(desired, world.local());
        for (Action action : plan) {
            try {
                switch (action.type()) {
                    case REMOVE -> world.remove(action.record());
                    case UPDATE -> world.update(action.record());
                    case ADD -> world.add(action.record());
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPatherCells.class, "Failed to " + action.type() + " Pather cells at "
                        + action.record().marketId(), ex);
            }
        }
        return plan.size();
    }

    /** The engine-backed world: this game's markets. */
    public static final class SectorWorld implements World {
        private final EconomyAPI economy;

        public SectorWorld(EconomyAPI economy) {
            this.economy = Objects.requireNonNull(economy, "economy");
        }

        @Override
        public List<Cell> local() {
            List<Cell> out = new ArrayList<>();
            for (MarketAPI market : economy.getMarketsCopy()) {
                LuddicPathCellsIntel intel = cellsOf(market);
                if (intel != null && !intel.isEnding() && !intel.isEnded()) {
                    out.add(new Cell(market.getId(), intel.isSleeper()));
                }
            }
            return out;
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
    }
}
