package coop.colony;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The guest's one read-only crisis page follows the host's last meter: show, update, clear. */
class CoopCrisisMeterSyncTest {

    /** The page as plain state, with a log of what was done to it. */
    static final class FakeWorld implements CoopCrisisMeterSync.MeterWorld {
        String shown;
        int touches;
        final List<String> calls = new ArrayList<>();

        @Override
        public String shownBlob() {
            return shown;
        }

        @Override
        public void show(String blob) {
            calls.add("show");
            shown = blob;
        }

        @Override
        public void update(String blob) {
            calls.add("update");
            shown = blob;
        }

        @Override
        public void clear() {
            calls.add("clear");
            shown = null;
        }

        @Override
        public void touch() {
            touches++;
        }
    }

    @Test
    void aMeterArrivingShowsThePageOnceAndThenOnlyKeepsItFresh() {
        FakeWorld world = new FakeWorld();
        String blob = CoopCrisisMeterTest.sample().encode();

        assertEquals(CoopCrisisMeterSync.Action.SHOW, CoopCrisisMeterSync.apply(world, blob));
        assertEquals(CoopCrisisMeterSync.Action.NONE, CoopCrisisMeterSync.apply(world, blob));

        assertEquals(List.of("show"), world.calls);
        assertEquals(blob, world.shown);
        assertEquals(2, world.touches, "every pass with a meter refreshes the staleness timer");
    }

    @Test
    void aChangedMeterUpdatesThePageInPlace() {
        FakeWorld world = new FakeWorld();
        CoopCrisisMeterSync.apply(world, CoopCrisisMeterTest.sample().encode());
        String moved = new CoopCrisisMeter(400, 600, 25, List.of(), List.of(), List.of()).encode();

        assertEquals(CoopCrisisMeterSync.Action.UPDATE, CoopCrisisMeterSync.apply(world, moved));

        assertEquals(List.of("show", "update"), world.calls);
        assertEquals(moved, world.shown);
    }

    @Test
    void noMeterClearsThePageAndThenDoesNothing() {
        FakeWorld world = new FakeWorld();
        CoopCrisisMeterSync.apply(world, CoopCrisisMeterTest.sample().encode());

        assertEquals(CoopCrisisMeterSync.Action.CLEAR, CoopCrisisMeterSync.apply(world, ""));
        assertEquals(CoopCrisisMeterSync.Action.NONE, CoopCrisisMeterSync.apply(world, ""));
        assertEquals(CoopCrisisMeterSync.Action.NONE, CoopCrisisMeterSync.apply(world, null));

        assertNull(world.shown);
        assertEquals(List.of("show", "clear"), world.calls);
        assertEquals(1, world.touches, "no meter, nothing to keep fresh");
    }
}
