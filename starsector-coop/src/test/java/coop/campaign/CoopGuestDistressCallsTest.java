package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** #93: the guest shows each distress call the host rolled for it once, and never a stale one. */
class CoopGuestDistressCallsTest {

    private static final class FakeWorld implements CoopGuestDistressCalls.World {
        Set<String> seen = new LinkedHashSet<>();
        final List<String> shown = new ArrayList<>();
        final Map<Long, Float> ages = new HashMap<>();
        final Set<String> missing = new LinkedHashSet<>();
        int setSeenCalls;
        boolean throwOnShow;

        @Override public Set<String> seen() { return new LinkedHashSet<>(seen); }
        @Override public void setSeen(Set<String> ids) { seen = new LinkedHashSet<>(ids); setSeenCalls++; }
        @Override public float ageDays(long timestamp) { return ages.getOrDefault(timestamp, 1f); }
        @Override public boolean show(String systemId) {
            if (throwOnShow) throw new IllegalStateException("boom");
            if (missing.contains(systemId)) return false;
            shown.add(systemId);
            return true;
        }
    }

    @Test
    void eachNewCallIsShownOnceAcrossResends() {
        FakeWorld world = new FakeWorld();
        assertEquals(1, CoopGuestDistressCalls.apply(world, "sys_a@10"));
        assertEquals(0, CoopGuestDistressCalls.apply(world, "sys_a@10"), "a resend shows nothing");
        assertEquals(1, CoopGuestDistressCalls.apply(world, "sys_a@10,sys_b@20"));
        assertEquals(List.of("sys_a", "sys_b"), world.shown);
        assertEquals(Set.of("sys_a@10", "sys_b@20"), world.seen);
    }

    @Test
    void aLaterCallFromTheSameSystemIsANewCall() {
        FakeWorld world = new FakeWorld();
        CoopGuestDistressCalls.apply(world, "sys_a@10");
        CoopGuestDistressCalls.apply(world, "sys_a@10,sys_a@99");
        assertEquals(List.of("sys_a", "sys_a"), world.shown);
    }

    @Test
    void aCallTooOldWhenItArrivesIsRememberedButNotShown() {
        FakeWorld world = new FakeWorld();
        world.ages.put(10L, CoopGuestDistressCalls.SHOW_DAYS + 1f);
        world.ages.put(20L, CoopGuestDistressCalls.SHOW_DAYS);
        assertEquals(1, CoopGuestDistressCalls.apply(world, "old@10,edge@20"));
        assertEquals(List.of("edge"), world.shown);
        assertEquals(Set.of("old@10", "edge@20"), world.seen);
    }

    @Test
    void aSystemThisGameLacksOrAFailedShowIsRetriedNextPass() {
        FakeWorld world = new FakeWorld();
        world.missing.add("sys_a");
        assertEquals(0, CoopGuestDistressCalls.apply(world, "sys_a@10"));
        assertTrue(world.seen.isEmpty());
        world.missing.clear();
        world.throwOnShow = true;
        assertEquals(0, CoopGuestDistressCalls.apply(world, "sys_a@10"));
        assertTrue(world.seen.isEmpty());
        world.throwOnShow = false;
        assertEquals(1, CoopGuestDistressCalls.apply(world, "sys_a@10"));
    }

    @Test
    void theRememberedSetFollowsTheHostsRecordAndIsOnlyWrittenOnAChange() {
        FakeWorld world = new FakeWorld();
        CoopGuestDistressCalls.apply(world, "sys_a@10,sys_b@20");
        int writes = world.setSeenCalls;
        CoopGuestDistressCalls.apply(world, "sys_a@10,sys_b@20");
        assertEquals(writes, world.setSeenCalls, "nothing new, nothing written");
        CoopGuestDistressCalls.apply(world, "sys_b@20");
        assertEquals(Set.of("sys_b@20"), world.seen, "the host dropped an expired call");
        CoopGuestDistressCalls.apply(world, "");
        assertTrue(world.seen.isEmpty());
        assertEquals(List.of("sys_a", "sys_b"), world.shown, "nothing shown twice on the way");
    }

    @Test
    void malformedRecordsShowNothing() {
        FakeWorld world = new FakeWorld();
        assertEquals(0, CoopGuestDistressCalls.apply(world, "garbage,@,x@y"));
        assertEquals(0, CoopGuestDistressCalls.apply(world, null));
        assertTrue(world.shown.isEmpty());
    }

    @Test
    void theSeenCodecRoundTrips() {
        Set<String> ids = new LinkedHashSet<>(List.of("a@1", "b@2"));
        assertEquals(ids, CoopGuestDistressCalls.decodeSeen(CoopGuestDistressCalls.encodeSeen(ids)));
        assertTrue(CoopGuestDistressCalls.decodeSeen(null).isEmpty());
        assertTrue(CoopGuestDistressCalls.decodeSeen(7).isEmpty());
    }
}
