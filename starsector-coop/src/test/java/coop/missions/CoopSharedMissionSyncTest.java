package coop.missions;

import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import coop.testing.ApiProxies;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static coop.missions.CoopSharedMission.Stage.ACTIVE;
import static coop.missions.CoopSharedMission.Stage.COMPLETED;
import static coop.missions.CoopSharedMissionTest.mission;
import static coop.missions.CoopSharedMissionTest.targeting;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared missions: the partner's half, reconciled and styled. */
class CoopSharedMissionSyncTest {

    /** The partner's entries on this game, in a map, recording every change. */
    static final class FakeWorld implements CoopSharedMissionSync.MissionWorld {
        final Map<String, CoopSharedMission> entries = new LinkedHashMap<>();
        final List<String> log = new ArrayList<>();
        int touches;

        @Override
        public List<CoopSharedMission> localMissions() {
            return new ArrayList<>(entries.values());
        }

        @Override
        public void add(CoopSharedMission record) {
            log.add("add " + record.id());
            entries.put(record.id(), record);
        }

        @Override
        public void update(CoopSharedMission record) {
            log.add("update " + record.id());
            entries.put(record.id(), record);
        }

        @Override
        public void remove(CoopSharedMission record) {
            log.add("remove " + record.id());
            entries.remove(record.id());
        }

        @Override
        public void touchAll() {
            touches++;
        }
    }

    @Test
    void theInboundSetIsTheWholeTruthAppliedRemovesFirstThenUpdatesThenAdds() {
        FakeWorld world = new FakeWorld();
        CoopSharedMission a = mission("a@1", ACTIVE, 1L);
        CoopSharedMission b = mission("b@2", ACTIVE, 2L);
        CoopSharedMission c = mission("c@3", ACTIVE, 3L);
        assertEquals("added=2 updated=0 removed=0", CoopSharedMissionSync.apply(world, List.of(a, b)).toString());
        world.log.clear();
        CoopSharedMissionSync.Summary summary = CoopSharedMissionSync.apply(world,
                List.of(c, b.withStage(COMPLETED)));
        assertEquals(List.of("remove a@1", "update b@2", "add c@3"), world.log);
        assertEquals(new CoopSharedMissionSync.Summary(1, 1, 1), summary);
        assertEquals(COMPLETED, world.entries.get("b@2").stage(), "it completes for both");
        assertEquals(2, world.touches);
    }

    @Test
    void applyingTheSameSetTwicePlansNothingButStillKeepsEntriesFresh() {
        FakeWorld world = new FakeWorld();
        List<CoopSharedMission> set = List.of(mission("a@1", ACTIVE, 1L), mission("b@2", ACTIVE, 2L));
        CoopSharedMissionSync.apply(world, set);
        world.log.clear();
        assertTrue(CoopSharedMissionSync.apply(world, set).isNoOp());
        assertTrue(world.log.isEmpty());
        assertEquals(2, world.touches, "a quiet set still holds off the ten-day self-expiry");
    }

    @Test
    void theEmptySetRemovesEverythingAndDuplicatesCollapseLastWins() {
        FakeWorld world = new FakeWorld();
        CoopSharedMissionSync.apply(world, List.of(mission("a@1", ACTIVE, 1L)));
        CoopSharedMissionSync.apply(world, List.of());
        assertTrue(world.entries.isEmpty());
        CoopSharedMission first = mission("d@1", ACTIVE, 1L);
        CoopSharedMissionSync.apply(world, List.of(first, first.withStage(COMPLETED)));
        assertEquals(COMPLETED, world.entries.get("d@1").stage());
        assertEquals(1, world.entries.size());
    }

    @Test
    void onlyLiveMissionsStyleTheirTargets() {
        CoopSharedMissionSync.TargetStyle style = CoopSharedMissionSync.styleOf(List.of(
                targeting("x@1", List.of("h1"), List.of("r1"), List.of("l1"), ACTIVE),
                targeting("x@2", List.of("h2"), List.of(), List.of("l2"), COMPLETED),
                targeting("x@3", List.of("h1", "h3"), List.of(), List.of(), ACTIVE)));
        assertEquals(Set.of("h1", "h3"), style.hostile());
        assertEquals(Set.of("r1"), style.lowRep());
        assertEquals(Set.of("l1"), style.locked(), "an ended mission's fleet is left alone");
        assertTrue(CoopSharedMissionSync.styleOf(null).isEmpty());
        assertTrue(CoopSharedMissionSync.styleOf(List.of()).isEmpty());
    }

    @Test
    void aFlagIsSetOnceAndOnlyEverClearedWhereThisClassSetIt() {
        Map<String, Object> values = new HashMap<>();
        MemoryAPI memory = ApiProxies.memory(values);
        String flag = MemFlags.MEMORY_KEY_MAKE_HOSTILE;
        String marker = CoopSharedMissionSync.STYLED_HOSTILE;
        assertTrue(CoopSharedMissionSync.apply(memory, flag, marker, true));
        assertEquals(Boolean.TRUE, values.get(flag));
        assertFalse(CoopSharedMissionSync.apply(memory, flag, marker, true), "already styled: no change");
        assertTrue(CoopSharedMissionSync.apply(memory, flag, marker, false));
        assertFalse(values.containsKey(flag));
        assertFalse(values.containsKey(marker));

        // A flag the fleet had for its own reasons (the host's own mirror memory, another mod) stays.
        values.put(flag, true);
        assertFalse(CoopSharedMissionSync.apply(memory, flag, marker, false));
        assertEquals(Boolean.TRUE, values.get(flag));

        // Styled, then cleared by something else: styling puts it back.
        values.clear();
        CoopSharedMissionSync.apply(memory, flag, marker, true);
        values.remove(flag);
        assertTrue(CoopSharedMissionSync.apply(memory, flag, marker, true));
        assertEquals(Boolean.TRUE, values.get(flag));
    }

    @Test
    void stylingANullLocationChangesNothing() {
        assertEquals(0, CoopSharedMissionSync.styleTargets(null, CoopSharedMissionSync.TargetStyle.NONE));
    }
}
