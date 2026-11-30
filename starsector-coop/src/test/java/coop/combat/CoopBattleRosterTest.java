package coop.combat;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Issue #6: the fighting machine's per-battle roster behind the partner's counts and kill feed. */
class CoopBattleRosterTest {

    private static CoopBattleRoster.Seen seen(String id, boolean enemy, CoopBattleStatus.ShipState state,
                                              boolean retreating) {
        return new CoopBattleRoster.Seen(new CoopBattleStatus.ShipRecord(id, "hull", "Ship " + id, enemy,
                0.5f, 0.2f, state), retreating);
    }

    private static CoopBattleRoster.Seen alive(String id) {
        return seen(id, false, CoopBattleStatus.ShipState.ALIVE, false);
    }

    @Test
    void aShipThatLeavesStaysInEverySnapshotWithItsReason() {
        CoopBattleRoster roster = new CoopBattleRoster(200);
        List<String> feed = new ArrayList<>();
        roster.capture(List.of(alive("a"), seen("b", false, CoopBattleStatus.ShipState.ALIVE, true),
                alive("c"), seen("d", false, CoopBattleStatus.ShipState.DESTROYED, false)), feed);
        assertEquals(List.of(), feed);

        List<CoopBattleStatus.ShipRecord> out = roster.capture(List.of(alive("a")), feed);

        assertEquals(List.of("Ship b retreated", "Ship c destroyed", "Ship d destroyed"), feed);
        assertEquals(List.of("a", "b", "c", "d"), out.stream().map(CoopBattleStatus.ShipRecord::shipId).toList());
        assertEquals(CoopBattleStatus.ShipState.RETREATED, out.get(1).state());
        assertEquals(CoopBattleStatus.ShipState.DESTROYED, out.get(2).state());
        assertEquals(0f, out.get(2).hullFraction());
        assertEquals(CoopBattleStatus.ShipState.DESTROYED, out.get(3).state());

        feed.clear();
        out = roster.capture(List.of(alive("a")), feed);
        assertEquals(List.of(), feed, "a departure is announced once");
        assertEquals(4, out.size());
    }

    @Test
    void aShipBackOnTheMapIsLiveAgainAndANewBattleStartsEmpty() {
        CoopBattleRoster roster = new CoopBattleRoster(200);
        List<String> feed = new ArrayList<>();
        roster.capture(List.of(alive("a"), seen("b", false, CoopBattleStatus.ShipState.ALIVE, true)), feed);
        roster.capture(List.of(alive("a")), feed);
        List<CoopBattleStatus.ShipRecord> out = roster.capture(List.of(alive("a"), alive("b")), feed);
        assertEquals(2, out.size());
        assertEquals(CoopBattleStatus.ShipState.ALIVE, out.get(1).state());

        roster.clear();
        feed.clear();
        out = roster.capture(List.of(alive("z")), feed);
        assertEquals(List.of("z"), out.stream().map(CoopBattleStatus.ShipRecord::shipId).toList());
        assertEquals(List.of(), feed);
    }

    @Test
    void enemyDeparturesAreNamedAsEnemiesAndTheSnapshotIsCapped() {
        CoopBattleRoster roster = new CoopBattleRoster(2);
        List<String> feed = new ArrayList<>();
        roster.capture(List.of(alive("a"), seen("e", true, CoopBattleStatus.ShipState.ALIVE, false)), feed);
        List<CoopBattleStatus.ShipRecord> out = roster.capture(List.of(alive("a"), alive("b"), alive("c")), feed);
        assertEquals(List.of("Enemy Ship e destroyed"), feed);
        assertEquals(2, out.size(), "present ships first, never past the cap");
    }

    @Test
    void theSummaryNamesLossesAndRetreatsOnlyWhenThereAreAny() {
        CoopBattleStatus.ShipRecord up = alive("a").record();
        CoopBattleStatus.ShipRecord lost = seen("b", false, CoopBattleStatus.ShipState.DISABLED, false).record();
        CoopBattleStatus.ShipRecord gone = seen("c", false, CoopBattleStatus.ShipState.RETREATED, false).record();
        assertEquals("", CoopBattleRoster.summary(List.of()));
        assertEquals("1 of 1 ship standing", CoopBattleRoster.summary(List.of(up)));
        assertEquals("1 of 3 ships standing, 1 lost, 1 retreated", CoopBattleRoster.summary(List.of(up, lost, gone)));
        assertEquals("0 of 1 ship standing, 1 retreated", CoopBattleRoster.summary(List.of(gone)));
    }
}
