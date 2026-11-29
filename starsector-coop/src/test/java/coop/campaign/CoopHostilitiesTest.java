package coop.campaign;

import coop.campaign.CoopHostilities.Action;
import coop.campaign.CoopHostilities.ActionType;
import coop.campaign.CoopHostilities.Hostility;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The host's NPC wars on the guest's intel screen: the codec and the reconcile decision. */
class CoopHostilitiesTest {

    private static final Hostility HEG_TT = new Hostility("hegemony", "tritachyon", false);
    private static final Hostility HEG_TT_ENDED = new Hostility("hegemony", "tritachyon", true);
    private static final Hostility LC_PL = new Hostility("luddic_church", "persean", false);

    @Test
    void aSetRoundTripsAndHasOneEncodingWhateverTheOrder() {
        List<Hostility> set = List.of(LC_PL, HEG_TT_ENDED, new Hostility("a|b", "c\nd", false));

        assertEquals(set.size(), CoopHostilities.decodeSet(CoopHostilities.encodeSet(set)).size());
        assertTrue(CoopHostilities.decodeSet(CoopHostilities.encodeSet(set)).containsAll(set));
        assertEquals(CoopHostilities.encodeSet(set),
                CoopHostilities.encodeSet(List.of(set.get(2), set.get(0), set.get(1))));
        assertEquals(CoopHostilities.setHash(set), CoopHostilities.setHash(List.of(set.get(1), set.get(2), set.get(0))));
        assertTrue(CoopHostilities.decodeSet("").isEmpty(), "the empty set clears every entry");
        assertThrows(IllegalArgumentException.class, () -> CoopHostilities.decodeSet("only|two"));
    }

    @Test
    void eitherWayRoundIsTheSameWar() {
        assertEquals(HEG_TT.identityKey(), new Hostility("tritachyon", "hegemony", false).identityKey());
    }

    @Test
    void aNewWarIsAddedAndAGoneOneRemoved() {
        List<Action> plan = CoopHostilities.plan(List.of(HEG_TT), List.of(LC_PL));

        assertEquals(List.of(new Action(ActionType.REMOVE, LC_PL), new Action(ActionType.ADD, HEG_TT)), plan);
        assertTrue(CoopHostilities.plan(List.of(HEG_TT), List.of(HEG_TT)).isEmpty(), "nothing moved");
    }

    @Test
    void peaceOnTheHostMarksTheEntryEndedOnce() {
        assertEquals(List.of(new Action(ActionType.MARK_ENDED, HEG_TT_ENDED)),
                CoopHostilities.plan(List.of(HEG_TT_ENDED), List.of(HEG_TT)));
        assertTrue(CoopHostilities.plan(List.of(HEG_TT_ENDED), List.of(HEG_TT_ENDED)).isEmpty());
    }

    @Test
    void anEndedWarIsNeverAddedSoAnEntryThatRanOutStaysGone() {
        assertTrue(CoopHostilities.plan(List.of(HEG_TT_ENDED), List.of()).isEmpty());
    }

    @Test
    void aNewWarDuringThePeaceDaysReplacesTheEndedEntry() {
        assertEquals(List.of(new Action(ActionType.REMOVE, HEG_TT_ENDED), new Action(ActionType.ADD, HEG_TT)),
                CoopHostilities.plan(List.of(HEG_TT), List.of(HEG_TT_ENDED)));
    }

    @Test
    void theHostsTwoEntriesForOnePairCollapseToTheLiveOne() {
        // A new war between two factions still in the last one's ended days.
        Map<String, Hostility> byKey = new LinkedHashMap<>();
        CoopHostilities.collapse(byKey, HEG_TT_ENDED);
        CoopHostilities.collapse(byKey, HEG_TT);
        CoopHostilities.collapse(byKey, HEG_TT_ENDED);

        assertEquals(List.of(HEG_TT), List.copyOf(byKey.values()));
        CoopHostilities.collapse(byKey, new Hostility("", "tritachyon", false));
        assertEquals(1, byKey.size(), "a record without both factions is dropped");
    }

    @Test
    void applyAnnouncesOnlyWhenAskedAndRefreshesEveryEntry() {
        FakeWorld world = new FakeWorld();
        world.shown.add(LC_PL);

        CoopHostilities.apply(world, List.of(HEG_TT, LC_PL), false);
        assertEquals(List.of("add hegemony/tritachyon silent"), world.log);
        assertEquals(1, world.touches);

        CoopHostilities.apply(world, List.of(HEG_TT, LC_PL, new Hostility("pirates", "sindrian_diktat", false)), true);
        assertEquals("add pirates/sindrian_diktat announced", world.log.get(world.log.size() - 1));
        assertEquals(2, world.touches);
    }

    @Test
    void oneFailingStepDoesNotStopTheRest() {
        FakeWorld world = new FakeWorld();
        world.shown.add(LC_PL);
        world.failRemove = true;

        CoopHostilities.apply(world, List.of(HEG_TT), true);

        assertTrue(world.log.contains("add hegemony/tritachyon announced"));
        assertEquals(1, world.touches);
        assertFalse(world.shown.isEmpty(), "the failed removal left its entry");
    }

    @Test
    void theGuestsOwnFrozenEntriesEndOnEveryPass() {
        FakeWorld world = new FakeWorld();
        world.localVanilla = 3;

        assertEquals(4, CoopHostilities.apply(world, List.of(HEG_TT), false),
                "the three opening wars the load restarted, then the host's one");
        assertEquals(0, world.localVanilla);
        assertEquals(0, CoopHostilities.apply(world, List.of(HEG_TT), false));

        world.failLocalVanilla = true;
        assertEquals(1, CoopHostilities.apply(world, List.of(HEG_TT, LC_PL), true),
                "a failure there does not stop the copies");
    }

    private static final class FakeWorld implements CoopHostilities.World {
        final List<Hostility> shown = new ArrayList<>();
        final List<String> log = new ArrayList<>();
        int touches;
        boolean failRemove;
        int localVanilla;
        boolean failLocalVanilla;

        @Override
        public List<Hostility> local() {
            return new ArrayList<>(shown);
        }

        @Override
        public void add(Hostility record, boolean announce) {
            shown.add(record);
            log.add("add " + record.oneId() + "/" + record.twoId() + (announce ? " announced" : " silent"));
        }

        @Override
        public void markEnded(Hostility record) {
            shown.removeIf(h -> h.identityKey().equals(record.identityKey()));
            shown.add(record);
            log.add("end " + record.oneId());
        }

        @Override
        public void remove(Hostility record) {
            if (failRemove) {
                throw new IllegalStateException("no");
            }
            shown.removeIf(h -> h.identityKey().equals(record.identityKey()));
            log.add("remove " + record.oneId());
        }

        @Override
        public void touchAll() {
            touches++;
        }

        @Override
        public int endLocalVanilla() {
            if (failLocalVanilla) {
                throw new IllegalStateException("no");
            }
            int ended = localVanilla;
            localVanilla = 0;
            return ended;
        }
    }
}
