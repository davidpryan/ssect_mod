package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #94: keying, matching and apply-once for station kills. */
class CoopStationKillsTest {

    private static CoopStationKills.StationFacts nexus(boolean involved, boolean playerSide) {
        return new CoopStationKills.StationFacts(true, true, involved, playerSide, "", false,
                "fleet_nexus_1", "sys_remnant", "remnant", "remnant_station2");
    }

    private static CoopStationKills.StationFacts orbital(String marketId, boolean hidden) {
        return new CoopStationKills.StationFacts(true, true, true, false, marketId, hidden,
                "fleet_station_9", "sys_core", "hegemony", "station_midline1");
    }

    @Test
    void aMarketStationIsKeyedByItsMarketAndANexusByItsFleet() {
        CoopStationKills.Kill market = CoopStationKills.killFrom(orbital("jangala", false), false, 77L);
        assertEquals("market:jangala", market.entityId());
        assertEquals(CoopStationKills.Target.MARKET, market.target());

        CoopStationKills.Kill nexus = CoopStationKills.killFrom(nexus(true, false), false, 78L);
        assertEquals("fleet:fleet_nexus_1", nexus.entityId());
        assertEquals("sys_remnant", nexus.systemId());
    }

    @Test
    void hiddenBasesAndThePlayersOwnSideAreNeverKeyed() {
        assertNull(CoopStationKills.killFrom(orbital("pirate_base_x", true), true, 1L), "#95 owns hidden bases");
        assertNull(CoopStationKills.killFrom(nexus(true, true), true, 1L), "a station on the player's side");
    }

    @Test
    void aGuestReportsOnlyItsPlayersKillsTheHostAlsoItsNpcBattles() {
        assertNull(CoopStationKills.killFrom(nexus(false, false), false, 1L));
        assertEquals("fleet:fleet_nexus_1", CoopStationKills.killFrom(nexus(false, false), true, 1L).entityId());
    }

    @Test
    void aStationThatLeftAnyOtherWayIsNotAKill() {
        CoopStationKills.StationFacts despawned = new CoopStationKills.StationFacts(true, false, true, false,
                "", false, "fleet_nexus_1", "sys", "remnant", "h");
        assertNull(CoopStationKills.killFrom(despawned, true, 1L));
        CoopStationKills.StationFacts notStation = new CoopStationKills.StationFacts(false, true, true, false,
                "", false, "fleet_1", "sys", "remnant", "h");
        assertNull(CoopStationKills.killFrom(notStation, true, 1L));
        assertNull(CoopStationKills.killFrom(null, true, 1L));
    }

    @Test
    void theKillRoundTripsThroughTheDelta() {
        CoopStationKills.Kill kill = new CoopStationKills.Kill(CoopStationKills.Target.FLEET, "fleet|odd",
                "sys|1", "remnant", "remnant_station2", 123456789L);
        CoopWorldDelta delta = kill.toDelta("guest");
        assertEquals(CoopWorldDelta.Kind.STATION_DESTROYED, delta.kind());
        assertFalse(delta.consumed());
        assertEquals(kill, CoopStationKills.Kill.decode(delta.entityId(), delta.newStateJson()));

        assertNull(CoopStationKills.Kill.decode("derelict-1", kill.encode()), "no known prefix");
        assertNull(CoopStationKills.Kill.decode("market:", kill.encode()), "no id");
        assertNull(CoopStationKills.Kill.decode("market:x", "a|b"), "short payload");
        assertNull(CoopStationKills.Kill.decode("market:x", "a|b|c|soon"), "bad stamp");
    }

    @Test
    void aFleetKillMatchesTheSameIdFirst() {
        CoopStationKills.Kill kill = CoopStationKills.killFrom(nexus(true, false), false, 1L);
        List<CoopStationKills.Candidate> here = List.of(
                new CoopStationKills.Candidate("other", "sys_remnant", "remnant", "remnant_station2"),
                new CoopStationKills.Candidate("fleet_nexus_1", "sys_elsewhere", "remnant", "x"));
        assertEquals("fleet_nexus_1", CoopStationKills.pick(kill, here));
    }

    @Test
    void withoutTheIdTheOneStationOfThatSystemFactionAndHullMatches() {
        CoopStationKills.Kill kill = CoopStationKills.killFrom(nexus(true, false), false, 1L);
        List<CoopStationKills.Candidate> here = List.of(
                new CoopStationKills.Candidate("a", "sys_remnant", "remnant", "remnant_station2"),
                new CoopStationKills.Candidate("b", "sys_remnant", "derelict", "remnant_station2"),
                new CoopStationKills.Candidate("c", "sys_other", "remnant", "remnant_station2"));
        assertEquals("a", CoopStationKills.pick(kill, here));
    }

    @Test
    void twoMatchingStationsOrNoneMatchNothing() {
        CoopStationKills.Kill kill = CoopStationKills.killFrom(nexus(true, false), false, 1L);
        assertNull(CoopStationKills.pick(kill, List.of(
                new CoopStationKills.Candidate("a", "sys_remnant", "remnant", "remnant_station2"),
                new CoopStationKills.Candidate("b", "sys_remnant", "remnant", "remnant_station2"))));
        assertNull(CoopStationKills.pick(kill, List.of(
                new CoopStationKills.Candidate("a", "sys_remnant", "remnant", "remnant_station1"))));
        assertNull(CoopStationKills.pick(kill, List.of()));
        CoopStationKills.Kill market = CoopStationKills.killFrom(orbital("jangala", false), false, 1L);
        assertNull(CoopStationKills.pick(market, List.of(
                new CoopStationKills.Candidate("fleet_station_9", "sys_core", "hegemony", "station_midline1"))),
                "a market kill is never resolved as a fleet");
    }

    @Test
    void eachKillAppliesOnceAndALaterKillOfTheSameStationApplies() {
        CoopStationKills kills = new CoopStationKills();
        CoopStationKills.Kill first = CoopStationKills.killFrom(orbital("jangala", false), false, 100L);
        CoopStationKills.Kill later = CoopStationKills.killFrom(orbital("jangala", false), false, 900L);
        assertTrue(kills.markApplied(first));
        assertFalse(kills.markApplied(first));
        assertTrue(kills.markApplied(later));
        kills.reset();
        assertFalse(kills.markApplied(first), "a session edge does not let a replayed kill run again");
        assertFalse(kills.markApplied(null));
    }

    @Test
    void aStationDespawnedEveryFrameIsReportedOnce() {
        CoopStationKills kills = new CoopStationKills();
        CoopStationKills.Kill kill = CoopStationKills.killFrom(orbital("jangala", false), false, 100L);
        assertTrue(kills.admitLocal(kill, 1_000L));
        assertFalse(kills.admitLocal(kill, 1_016L));
        assertFalse(kills.admitLocal(kill, 1_000L + CoopStationKills.SAME_KILL_WINDOW_MILLIS - 1));
        assertTrue(kills.admitLocal(kill, 1_000L + CoopStationKills.SAME_KILL_WINDOW_MILLIS));
        CoopStationKills.Kill other = CoopStationKills.killFrom(nexus(true, false), false, 100L);
        assertTrue(kills.admitLocal(other, 1_016L), "another station is not held back");
        assertFalse(kills.admitLocal(null, 0L));
    }

    @Test
    void theLedgerTakesEachKillOnceAndTheEchoIsInert() {
        CoopWorldDelta.Ledger ledger = new CoopWorldDelta.Ledger();
        CoopWorldDelta first = CoopStationKills.killFrom(orbital("jangala", false), false, 100L).toDelta("guest");
        CoopWorldDelta later = CoopStationKills.killFrom(orbital("jangala", false), false, 900L).toDelta("host");
        assertTrue(CoopWorldDelta.Kind.STATION_DESTROYED.latestWins());
        assertFalse(CoopWorldDelta.Kind.STATION_DESTROYED.hostOnly());
        assertTrue(ledger.apply(first));
        assertFalse(ledger.apply(first), "the host's echo");
        assertTrue(ledger.apply(later), "months later the station dies again");
    }
}
