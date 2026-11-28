package coop.compat.nex;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopMarketStateWatcherTest {

    private static CoopMarketStateWatcher.MarketState state(String faction, int size) {
        return new CoopMarketStateWatcher.MarketState(faction, size, false);
    }

    private static Map<String, CoopMarketStateWatcher.MarketState> markets(Object... pairs) {
        Map<String, CoopMarketStateWatcher.MarketState> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], (CoopMarketStateWatcher.MarketState) pairs[i + 1]);
        }
        return out;
    }

    @Test
    void theFirstPollSeedsSilently() {
        CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
        assertTrue(watcher.diff(markets("a", state("hegemony", 6), "b", state("pirates", 4))).isEmpty());
        assertTrue(watcher.seeded());
    }

    @Test
    void anOwnerChangeIsReportedOnce() {
        CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
        watcher.diff(markets("a", state("hegemony", 6)));
        assertEquals(List.of(new CoopMarketStateWatcher.Change(CoopMarketStateWatcher.Kind.OWNER, "a",
                "persean")), watcher.diff(markets("a", state("persean", 6))));
        assertTrue(watcher.diff(markets("a", state("persean", 6))).isEmpty());
    }

    @Test
    void aSizeChangeIsReported() {
        CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
        watcher.diff(markets("a", state("hegemony", 6)));
        assertEquals(List.of(new CoopMarketStateWatcher.Change(CoopMarketStateWatcher.Kind.SIZE, "a", "5")),
                watcher.diff(markets("a", state("hegemony", 5))));
    }

    @Test
    void ownerAndSizeTogetherAreTwoChanges() {
        CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
        watcher.diff(markets("a", state("hegemony", 6)));
        List<CoopMarketStateWatcher.Change> changes = watcher.diff(markets("a", state("player", 5)));
        assertEquals(2, changes.size());
        assertEquals(CoopMarketStateWatcher.Kind.OWNER, changes.get(0).kind());
        assertEquals(CoopMarketStateWatcher.Kind.SIZE, changes.get(1).kind());
    }

    @Test
    void aNewMarketIsOneCreatedChangeAndNothingElse() {
        CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
        watcher.diff(markets("a", state("hegemony", 6)));
        List<CoopMarketStateWatcher.Change> changes = watcher.diff(markets("a", state("hegemony", 6),
                "b", state("tritachyon", 3)));
        assertEquals(List.of(new CoopMarketStateWatcher.Change(CoopMarketStateWatcher.Kind.CREATED, "b", "")),
                changes);
        assertEquals("tritachyon", watcher.last("b").factionId());
    }

    @Test
    void aVanishedMarketIsDroppedSilently() {
        CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
        watcher.diff(markets("a", state("hegemony", 6), "b", state("pirates", 4)));
        assertTrue(watcher.diff(markets("a", state("hegemony", 6))).isEmpty());
        // and if it comes back it is new again
        assertEquals(CoopMarketStateWatcher.Kind.CREATED,
                watcher.diff(markets("a", state("hegemony", 6), "b", state("pirates", 3))).get(0).kind());
    }

    @Test
    void clearReseedsSilently() {
        CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
        watcher.diff(markets("a", state("hegemony", 6)));
        watcher.clear();
        assertFalse(watcher.seeded());
        assertTrue(watcher.diff(markets("a", state("persean", 7))).isEmpty());
    }
}
