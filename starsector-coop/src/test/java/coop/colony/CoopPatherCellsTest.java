package coop.colony;

import coop.colony.CoopPatherCells.Action;
import coop.colony.CoopPatherCells.ActionType;
import coop.colony.CoopPatherCells.Cell;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Luddic Path cells on the guest's game: the codec and the reconcile decision. */
class CoopPatherCellsTest {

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
                List.of(new Cell("b", false), new Cell("c", false), new Cell("gone", true)));

        assertEquals(List.of(
                new Action(ActionType.REMOVE, new Cell("gone", true)),
                new Action(ActionType.UPDATE, new Cell("b", true)),
                new Action(ActionType.ADD, new Cell("a", false))), plan);
    }

    @Test
    void theSameCellsAskForNothing() {
        List<Cell> cells = List.of(new Cell("a", false), new Cell("b", true));

        assertTrue(CoopPatherCells.plan(cells, cells).isEmpty());
        assertTrue(CoopPatherCells.plan(List.of(new Cell("", false)), List.of()).isEmpty(),
                "a record with no market is dropped");
    }
}
