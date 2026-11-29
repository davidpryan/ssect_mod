package coop.missions;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared missions: the {@code MISSION_SET} record, its codec and its size budget. */
class CoopSharedMissionTest {

    static CoopSharedMission mission(String id, CoopSharedMission.Stage stage, long acceptedAt) {
        return new CoopSharedMission(id, "host-1", CoopSharedMission.Kind.MISSION, stage,
                "com.fs.starfarer.api.impl.campaign.missions.CheapCommodityMission", "cheapCom", "person|7",
                "Ilsa Vorn", "Cheap commodity: 1,200 food", "graphics/icons/missions/cargo.png", "hegemony", true,
                "jangala", "corvus_star", 12, 40, 30_000, List.of("Missions", "Accepted"),
                List.of(CoopMissionLine.para("Deliver %s to Jangala", "1,200 food")),
                List.of(new CoopMissionLine(CoopMissionLine.Kind.HEADING, "Contact", List.of()),
                        CoopMissionLine.para("Line one\nline two | with a pipe", "pipe")),
                List.of("fleet_1"), List.of("fleet_1"), List.of(), List.of("fleet_1"), acceptedAt);
    }

    static CoopSharedMission targeting(String id, List<String> hostile, List<String> lowRep, List<String> locked,
                                       CoopSharedMission.Stage stage) {
        List<String> targets = new ArrayList<>(hostile);
        targets.addAll(lowRep);
        targets.addAll(locked);
        return new CoopSharedMission(id, "host-1", CoopSharedMission.Kind.BOUNTY, stage, "x.Bounty", "", "", "",
                "A bounty", "", "", false, "", "", -1, -1, 0, List.of(), List.of(), List.of(), targets, hostile,
                locked, lowRep, 10L);
    }

    @Test
    void aRecordRoundTripsWithDelimitersAndNewlinesInsideItsFieldsAndLines() {
        CoopSharedMission record = mission("cls@123", CoopSharedMission.Stage.ACTIVE, 123L);
        assertEquals(record, CoopSharedMission.decode(record.encode()));
        List<CoopSharedMission> set = List.of(record, mission("cls@124", CoopSharedMission.Stage.COMPLETED, 124L));
        List<CoopSharedMission> back = CoopSharedMission.decodeSet(CoopSharedMission.encodeSet(set));
        assertEquals(2, back.size());
        assertTrue(back.containsAll(set));
    }

    @Test
    void theEmptySetIsAValueThatClearsThePartner() {
        assertEquals("", CoopSharedMission.encodeSet(List.of()));
        assertTrue(CoopSharedMission.decodeSet("").isEmpty());
    }

    @Test
    void aNewerBuildsExtraFieldsAreIgnoredAndUnknownNamesReadSafely() {
        CoopSharedMission record = mission("cls@1", CoopSharedMission.Stage.ACTIVE, 1L);
        assertEquals(record, CoopSharedMission.decode(record.encode() + "|something-new"));
        assertEquals(CoopSharedMission.Stage.ENDED, CoopSharedMission.Stage.parse("ESCAPED"),
                "a stage this build does not know must never show as a live mission");
        assertEquals(CoopSharedMission.Kind.MISSION, CoopSharedMission.Kind.parse("CONTRACT"));
        assertThrows(IllegalArgumentException.class, () -> CoopSharedMission.decode("cls@1|host|MISSION"));
        assertThrows(IllegalArgumentException.class,
                () -> CoopSharedMission.decode(record.encode().replace("|30000|", "|lots|")));
    }

    @Test
    void theRecordCleansWhatItIsGiven() {
        CoopSharedMission r = new CoopSharedMission("id", null, null, null, null, null, null, null, null, null,
                null, false, null, null, -7, 250, -3, null, null, null,
                List.of("a", "a", "", "b"), null, null, null, -9L);
        assertEquals(CoopSharedMission.Kind.MISSION, r.kind());
        assertEquals(CoopSharedMission.Stage.ACTIVE, r.stage());
        assertEquals(-1, r.daysLeft());
        assertEquals(100, r.timeLeftPercent());
        assertEquals(0, r.reward());
        assertEquals(0L, r.acceptedAt());
        assertEquals(List.of("a", "b"), r.targetFleetIds(), "duplicates and blanks go");
        assertThrows(RuntimeException.class, () -> mission("", CoopSharedMission.Stage.ACTIVE, 1L));
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            many.add("f" + i);
        }
        CoopSharedMission capped = targeting("c", many, List.of(), List.of(), CoopSharedMission.Stage.ACTIVE);
        assertEquals(CoopSharedMission.MAX_FLEETS, capped.hostileFleetIds().size());
    }

    @Test
    void withStageAndWithoutDescriptionChangeOnlyThatField() {
        CoopSharedMission r = mission("cls@5", CoopSharedMission.Stage.ACTIVE, 5L);
        CoopSharedMission done = r.withStage(CoopSharedMission.Stage.COMPLETED);
        assertEquals(CoopSharedMission.Stage.COMPLETED, done.stage());
        assertEquals(r, done.withStage(CoopSharedMission.Stage.ACTIVE));
        CoopSharedMission bare = r.withoutDescription();
        assertTrue(bare.description().isEmpty());
        assertEquals(r.bullets(), bare.bullets());
        assertEquals(r.title(), bare.title());
        assertEquals(r.targetFleetIds(), bare.targetFleetIds());
    }

    @Test
    void theHashIgnoresOrderAndSeesEveryChange() {
        CoopSharedMission a = mission("cls@1", CoopSharedMission.Stage.ACTIVE, 1L);
        CoopSharedMission b = mission("cls@2", CoopSharedMission.Stage.ACTIVE, 2L);
        assertEquals(CoopSharedMission.setHash(List.of(a, b)), CoopSharedMission.setHash(List.of(b, a)));
        assertEquals(CoopSharedMission.encodeSet(List.of(a, b)), CoopSharedMission.encodeSet(List.of(b, a)),
                "a given set is byte-stable");
        assertNotEquals(CoopSharedMission.setHash(List.of(a, b)),
                CoopSharedMission.setHash(List.of(a, b.withStage(CoopSharedMission.Stage.COMPLETED))));
    }

    @Test
    void theBudgetKeepsLiveMissionsFirstThenTheNewest() {
        List<CoopSharedMission> all = new ArrayList<>();
        for (int i = 0; i < CoopSharedMission.MAX_MISSIONS + 10; i++) {
            all.add(mission("cls@" + i, i % 2 == 0 ? CoopSharedMission.Stage.ACTIVE : CoopSharedMission.Stage.COMPLETED, i));
        }
        Collections.shuffle(all, new java.util.Random(7));
        List<CoopSharedMission> kept = CoopSharedMission.fitToBudget(all, CoopSharedMission.MAX_SET_CHARS);
        assertEquals(CoopSharedMission.MAX_MISSIONS, kept.size());
        long live = kept.stream().filter(CoopSharedMission::isActive).count();
        assertEquals(37, live, "every live one is kept");
        assertTrue(kept.get(0).isActive());
        assertEquals(CoopSharedMission.MAX_MISSIONS + 8L, kept.get(0).acceptedAt(), "newest live first");
        assertFalse(kept.get(kept.size() - 1).isActive());
    }

    @Test
    void anOversizedSetDropsDescriptionsFromTheEndThenWholeRecords() {
        List<CoopSharedMission> all = List.of(mission("cls@1", CoopSharedMission.Stage.ACTIVE, 1L),
                mission("cls@2", CoopSharedMission.Stage.ACTIVE, 2L), mission("cls@3", CoopSharedMission.Stage.ACTIVE, 3L));
        int full = CoopSharedMission.encodeSet(all).length();
        int oneCut = full - (all.get(0).encode().length() - all.get(0).withoutDescription().encode().length());
        List<CoopSharedMission> kept = CoopSharedMission.fitToBudget(all, oneCut);
        assertEquals(3, kept.size());
        assertFalse(kept.get(0).description().isEmpty(), "the newest keeps its description");
        assertTrue(kept.get(2).description().isEmpty(), "the oldest loses its description first");
        assertTrue(CoopSharedMission.encodeSet(kept).length() <= oneCut);

        int tiny = all.get(0).withoutDescription().encode().length();
        List<CoopSharedMission> one = CoopSharedMission.fitToBudget(all, tiny);
        assertEquals(1, one.size(), "with descriptions gone and still over, the oldest records go");
        assertEquals("cls@3", one.get(0).id());
        assertTrue(CoopSharedMission.encodeSet(one).length() <= tiny);
        assertTrue(CoopSharedMission.fitToBudget(all, 0).isEmpty());
    }

    @Test
    void daysRoundUpAndTheRingMovesInFivePercentSteps() {
        assertEquals(1, CoopSharedMission.bucketDays(0.2f));
        assertEquals(3, CoopSharedMission.bucketDays(2.01f));
        assertEquals(-1, CoopSharedMission.bucketDays(-4f), "past the deadline reads as no timer, never negative");
        assertEquals(-1, CoopSharedMission.bucketDays(Float.NaN));
        assertEquals(-1, CoopSharedMission.bucketDays(Float.POSITIVE_INFINITY));
        assertEquals(50, CoopSharedMission.bucketFraction(0.51f));
        assertEquals(55, CoopSharedMission.bucketFraction(0.53f));
        assertEquals(100, CoopSharedMission.bucketFraction(1f));
        assertEquals(-1, CoopSharedMission.bucketFraction(-0.1f));
        assertEquals(-1, CoopSharedMission.bucketFraction(Float.NaN));
    }

    @Test
    void theWholeSetAtItsCapsStillFitsOneFrame() {
        List<CoopMissionLine> lines = new ArrayList<>();
        for (int i = 0; i < CoopSharedMission.MAX_LINES; i++) {
            lines.add(CoopMissionLine.para("x".repeat(CoopMissionLine.MAX_TEXT + 50)));
        }
        List<CoopSharedMission> all = new ArrayList<>();
        for (int i = 0; i < CoopSharedMission.MAX_MISSIONS; i++) {
            all.add(new CoopSharedMission("cls@" + i, "h", CoopSharedMission.Kind.MISSION,
                    CoopSharedMission.Stage.ACTIVE, "c", "", "", "", "t", "", "", false, "", "", 1, 1, 1, List.of(),
                    lines, lines, List.of(), List.of(), List.of(), List.of(), i));
        }
        List<CoopSharedMission> kept = CoopSharedMission.fitToBudget(all, CoopSharedMission.MAX_SET_CHARS);
        assertTrue(CoopSharedMission.encodeSet(kept).length() <= CoopSharedMission.MAX_SET_CHARS);
        assertFalse(kept.isEmpty());
        // The frame cap is 1 MB; JSON escaping at most doubles the set.
        assertTrue(CoopSharedMission.MAX_SET_CHARS * 2 < 1_000_000);
    }
}
