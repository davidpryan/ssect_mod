package coop.colony;

import coop.colony.CoopPatherCells.Action;
import coop.colony.CoopPatherCells.ActionType;
import coop.colony.CoopPatherCells.Cell;
import coop.colony.CoopPatherCells.Incident;
import coop.colony.CoopPatherCells.Seen;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Luddic Path cells on the guest's game: the codec and the reconcile decision. */
class CoopPatherCellsTest {

    private static final long DAY = CoopPatherCells.DAY_MILLIS;
    private static final long NOW = 1_000 * DAY;
    private static final Incident SABOTAGE =
            new Incident("INDUSTRY_SABOTAGE", true, "heavyindustry", NOW - DAY / 2, NOW + 90 * DAY, 0);

    @Test
    void aSetRoundTripsWithOneEncoding() {
        List<Cell> set = List.of(new Cell("jangala", false), new Cell("my_colony", true), new Cell("odd|id", false));

        assertTrue(CoopPatherCells.decodeSet(CoopPatherCells.encodeSet(set)).containsAll(set));
        assertEquals(CoopPatherCells.encodeSet(set),
                CoopPatherCells.encodeSet(List.of(set.get(2), set.get(1), set.get(0))));
        assertTrue(CoopPatherCells.decodeSet("").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> CoopPatherCells.decodeSet("jangala"));
    }

    @Test
    void cellsAreAddedWokenOrPutToSleepAndEndedToMatchTheHost() {
        List<Action> plan = CoopPatherCells.plan(
                List.of(new Cell("a", false), new Cell("b", true), new Cell("c", false)),
                List.of(new Cell("b", false), new Cell("c", false), new Cell("gone", true)), NOW);

        assertEquals(List.of(
                new Action(ActionType.REMOVE, new Cell("gone", true)),
                new Action(ActionType.UPDATE, new Cell("b", true)),
                new Action(ActionType.ADD, new Cell("a", false))), plan);
    }

    @Test
    void theSameCellsAskForNothing() {
        List<Cell> cells = List.of(new Cell("a", false), new Cell("b", true));

        assertTrue(CoopPatherCells.plan(cells, cells, NOW).isEmpty());
        assertTrue(CoopPatherCells.plan(List.of(new Cell("", false)), List.of(), NOW).isEmpty(),
                "a record with no market is dropped");
    }

    // ---- Incidents ---------------------------------------------------------------------------

    @Test
    void anIncidentRidesTheCellAndAnOlderHostsTwoFieldsStillRead() {
        List<Cell> set = List.of(new Cell("my_colony", false, SABOTAGE),
                new Cell("jangala", true, new Incident("REDUCED_STABILITY", false, "", NOW - 40 * DAY, 0L, 0)));

        assertEquals(set, CoopPatherCells.decodeSet(CoopPatherCells.encodeSet(set)).stream()
                .sorted((a, b) -> b.marketId().compareTo(a.marketId())).toList());
        assertEquals(List.of(new Cell("jangala", true)), CoopPatherCells.decodeSet("jangala|1"));
        assertThrows(IllegalArgumentException.class,
                () -> CoopPatherCells.decodeSet("jangala|1|INDUSTRY_SABOTAGE|1|x|soon|0|0"));
    }

    @Test
    void theHostStampsAnIncidentOnceAndKeepsTheStampAsDaysPassAndWhileTheCellsSleep() {
        Seen first = CoopPatherCells.track(null, "INDUSTRY_SABOTAGE", true, "heavyindustry", 0.1f, NOW, 120f, 0);
        assertEquals(NOW - Math.round(0.1 * DAY), first.incident().at());
        assertEquals(NOW + 120 * DAY, first.incident().disruptedUntil());

        Seen later = CoopPatherCells.track(first, "INDUSTRY_SABOTAGE", true, "heavyindustry", 20.1f, NOW + 20 * DAY, 100f, 0);
        assertSame(first.incident(), later.incident(), "the same incident twenty days on");
        Seen asleep = CoopPatherCells.track(later, "INDUSTRY_SABOTAGE", true, "heavyindustry", 20.1f, NOW + 50 * DAY, 70f, 0);
        assertSame(first.incident(), asleep.incident(), "vanilla's day count stops while the cells sleep");

        Seen next = CoopPatherCells.track(asleep, "INDUSTRY_SABOTAGE", true, "heavyindustry", 0.2f, NOW + 300 * DAY, 90f, 0);
        assertNotEquals(first.incident(), next.incident(), "the count went back: a new incident");
        Seen other = CoopPatherCells.track(first, "REDUCED_STABILITY", true, "", 0.3f, NOW + DAY, 0f, 5);
        assertEquals(5, other.incident().unrest());
        assertEquals(0L, other.incident().disruptedUntil());

        Seen averted = CoopPatherCells.track(null, "INDUSTRY_SABOTAGE", false, "heavyindustry", 0f, NOW, 30f, 4);
        assertEquals(0L, averted.incident().disruptedUntil(), "an averted sabotage disrupts nothing");
        assertEquals(0, averted.incident().unrest());
    }

    @Test
    void aNewCopyTakesItsIncidentAfterItExistsAndOnlyOnce() {
        Cell cell = new Cell("my_colony", false, SABOTAGE);

        assertEquals(List.of(new Action(ActionType.ADD, cell), new Action(ActionType.INCIDENT, cell, true)),
                CoopPatherCells.plan(List.of(cell), List.of(), NOW));

        Incident mine = new Incident("INDUSTRY_SABOTAGE", true, "heavyindustry", SABOTAGE.at() + DAY, 0L, 0);
        assertTrue(CoopPatherCells.plan(List.of(cell), List.of(new Cell("my_colony", false, mine)), NOW).isEmpty(),
                "the copy holds it, read a day apart");
        Incident older = new Incident("INDUSTRY_SABOTAGE", true, "heavyindustry", SABOTAGE.at() - 200 * DAY, 0L, 0);
        assertEquals(List.of(new Action(ActionType.INCIDENT, cell, true)),
                CoopPatherCells.plan(List.of(cell), List.of(new Cell("my_colony", false, older)), NOW),
                "the copy holds an older one");
    }

    @Test
    void anIncidentTheGuestMissedIsRecordedNotNewsAndAForgottenOneIsLeftAlone() {
        Cell missed = new Cell("my_colony", false,
                new Incident("REDUCED_STABILITY", true, "", NOW - 10 * DAY, 0L, 3));
        Cell forgotten = new Cell("jangala", false,
                new Incident("REDUCED_STABILITY", true, "", NOW - 180 * DAY, 0L, 3));

        assertEquals(List.of(new Action(ActionType.INCIDENT, missed, false)),
                CoopPatherCells.plan(List.of(missed, forgotten),
                        List.of(new Cell("my_colony", false), new Cell("jangala", false)), NOW));
        assertTrue(SABOTAGE.freshAt(NOW + 2 * DAY));
        assertTrue(!SABOTAGE.freshAt(NOW + 3 * DAY));
    }

    @Test
    void applyEndsTheGamesOwnCellsFirstAndCountsThem() {
        FakeWorld world = new FakeWorld();
        world.ownVanilla = 2;
        world.failIncident = true;
        Cell cell = new Cell("my_colony", false, SABOTAGE);

        assertEquals(5, CoopPatherCells.apply(world, List.of(cell, new Cell("jangala", true)), NOW));
        assertEquals(List.of("endLocalVanilla", "add my_colony", "add jangala", "incident my_colony fresh"), world.log);
        assertEquals(2, world.cells.size(), "a failed incident leaves the copies");
    }

    private static final class FakeWorld implements CoopPatherCells.World {
        final List<Cell> cells = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        int ownVanilla;
        boolean failIncident;

        @Override
        public List<Cell> local() {
            return new ArrayList<>(cells);
        }

        @Override
        public void add(Cell record) {
            cells.add(new Cell(record.marketId(), record.sleeper()));
            log.add("add " + record.marketId());
        }

        @Override
        public void update(Cell record) {
            log.add("update " + record.marketId());
        }

        @Override
        public void remove(Cell record) {
            log.add("remove " + record.marketId());
        }

        @Override
        public void incident(Cell record, boolean fresh) {
            log.add("incident " + record.marketId() + (fresh ? " fresh" : " recorded"));
            if (failIncident) {
                throw new IllegalStateException("no");
            }
        }

        @Override
        public int endLocalVanilla() {
            log.add("endLocalVanilla");
            int ended = ownVanilla;
            ownVanilla = 0;
            return ended;
        }
    }
}
