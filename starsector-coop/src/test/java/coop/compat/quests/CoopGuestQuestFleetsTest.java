package coop.compat.quests;

import coop.config.CoopArchonMode;
import coop.config.CoopOptionsRegistry;
import coop.fleet.CoopNpcFleetSetSnapshot;
import coop.fleet.CoopNpcFleetSnapshot;
import coop.fleet.CoopSensorSync;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopGuestQuestFleetsTest {

    private static CoopGuestQuestFleets.FleetFacts world(String id) {
        return new CoopGuestQuestFleets.FleetFacts(id, false, false, false, false, false, false, false);
    }

    private static CoopGuestQuestFleets.FleetFacts important(String id) {
        return new CoopGuestQuestFleets.FleetFacts(id, false, false, false, false, true, false, false);
    }

    private static CoopGuestQuestFleets.FleetFacts watched(String id) {
        return new CoopGuestQuestFleets.FleetFacts(id, false, false, false, false, false, true, false);
    }

    private static CoopGuestQuestFleets.FleetFacts stamped(String id) {
        return new CoopGuestQuestFleets.FleetFacts(id, false, false, false, false, false, false, true);
    }

    // ---- Literals other code and mods read ---------------------------------------------------

    @Test
    void theLiteralsArePinned() {
        assertEquals("coop.guestQuests", CoopGuestQuestFleets.KEY);
        assertEquals(CoopOptionsRegistry.GUEST_QUESTS, CoopGuestQuestFleets.KEY);
        assertEquals("guest:", CoopGuestQuestFleets.ID_PREFIX);
        assertEquals("$coopGuestQuestFleet", CoopGuestQuestFleets.OWNED_FLAG);
        // A mod sets this one on its own fleets, so renaming it breaks them silently.
        assertEquals("$coopGuestOwned", CoopGuestQuestFleets.OPT_IN_FLAG);
        assertEquals(1000L, CoopGuestQuestFleets.SEND_INTERVAL_MILLIS);
    }

    @Test
    void itIsAHostPolicyThatArchonModeTurnsOn() {
        CoopOptionsRegistry.Option option = CoopOptionsRegistry.require(CoopGuestQuestFleets.KEY);
        assertEquals(CoopOptionsRegistry.Tier.POLICY, option.tier());
        assertEquals("true", option.defaultValue(), "its own switch, on by default; in force while Archon mode is on");
        assertTrue(CoopArchonMode.COVERED.contains(CoopGuestQuestFleets.KEY));
    }

    // ---- Which fleets are the guest's ---------------------------------------------------------

    @Test
    void anOrdinaryWorldFleetIsStillSwept() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(world("trader-1")));
        assertTrue(core.owned().isEmpty());
    }

    @Test
    void aMissionImportantFleetBecomesTheGuestsOnce() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        assertEquals(CoopGuestQuestFleets.Verdict.NEWLY_OWNED, core.judge(important("bounty-1")));
        assertEquals(CoopGuestQuestFleets.Verdict.OWNED, core.judge(important("bounty-1")),
                "the second sweep is not news: no second stamp, no second log line");
        assertEquals(Set.of("bounty-1"), core.owned());
    }

    @Test
    void aFleetAnIntelListensToIsTheGuests() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        assertEquals(CoopGuestQuestFleets.Verdict.NEWLY_OWNED, core.judge(watched("target-1")));
    }

    @Test
    void ownershipOutlivesTheQuestMark() {
        // A HubMission clears $missionImportant on some stage changes; the fleet is still the quest's.
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        core.judge(important("quest-1"));
        assertEquals(CoopGuestQuestFleets.Verdict.OWNED, core.judge(world("quest-1")));
    }

    @Test
    void aStampedOrOptedInFleetIsTheGuestsWithoutBeingNews() {
        // After a reload the stamp is all that is left; a mod's opt-in is the same flag in effect.
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        assertEquals(CoopGuestQuestFleets.Verdict.OWNED, core.judge(stamped("saved-1")));
        assertTrue(core.owns("saved-1"));
    }

    @Test
    void thePlayerStationsMirrorsAndStagedEncountersAreNeverTheGuestsQuestFleets() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(
                new CoopGuestQuestFleets.FleetFacts("p", true, false, false, false, true, true, true)));
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(
                new CoopGuestQuestFleets.FleetFacts("s", false, true, false, false, true, true, true)));
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(
                new CoopGuestQuestFleets.FleetFacts("m", false, false, true, false, true, true, true)),
                "a host mirror is the host's fleet, whatever its memory says");
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(
                new CoopGuestQuestFleets.FleetFacts("e", false, false, false, true, true, true, true)));
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(important(" ")));
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(important(null)));
        assertEquals(CoopGuestQuestFleets.Verdict.NOT_OWNED, core.judge(null));
        assertTrue(core.owned().isEmpty());
    }

    @Test
    void aFleetThatIsGoneIsForgotten() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        core.judge(important("a"));
        core.judge(important("b"));
        core.retainPresent(List.of("b"));
        assertEquals(Set.of("b"), core.owned());
        core.retainPresent(null);
        assertTrue(core.owned().isEmpty());
    }

    // ---- When the guest sends -------------------------------------------------------------

    @Test
    void theFirstSendOfASessionGoesAtOnceEvenEmpty() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        assertTrue(core.shouldSend(false, 0L), "a host left with mirrors from before learns they are gone");
    }

    @Test
    void nothingToSayIsSaidOnce() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        core.noteSent(false, 0L);
        assertFalse(core.shouldSend(false, 5_000L));
    }

    @Test
    void ownedFleetsGoOutOnceASecond() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        core.noteSent(true, 1_000L);
        assertFalse(core.shouldSend(true, 1_500L));
        assertFalse(core.shouldSend(true, 1_999L));
        assertTrue(core.shouldSend(true, 2_000L));
    }

    @Test
    void theLastFleetGoingIsSentAtOnce() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        core.noteSent(true, 1_000L);
        assertTrue(core.shouldSend(false, 1_100L), "the host drops its last mirror without waiting");
        core.noteSent(false, 1_100L);
        assertFalse(core.shouldSend(false, 3_000L));
    }

    @Test
    void rearmSendsOnTheNextTick() {
        CoopGuestQuestFleets core = new CoopGuestQuestFleets();
        core.noteSent(false, 0L);
        core.rearm();
        assertTrue(core.shouldSend(false, 1L));
        core.noteSent(false, 1L);
        assertFalse(core.shouldSend(false, 2L));
    }

    // ---- What the host accepts ----------------------------------------------------------------

    @Test
    void wireIdsCarryThePrefix() {
        assertEquals("guest:fleet_12", CoopGuestQuestFleets.wireId("fleet_12"));
        assertTrue(CoopGuestQuestFleets.isGuestOwnedId("guest:fleet_12"));
        assertFalse(CoopGuestQuestFleets.isGuestOwnedId("guest:"));
        assertFalse(CoopGuestQuestFleets.isGuestOwnedId("fleet_12"));
        assertFalse(CoopGuestQuestFleets.isGuestOwnedId(null));
    }

    @Test
    void theHostDropsEverythingWithoutThePrefix() {
        CoopNpcFleetSetSnapshot set = CoopNpcFleetSetSnapshot.create(List.of(
                snapshot("guest:quest-1"), snapshot("host-patrol-7"), snapshot("guest:")));
        CoopNpcFleetSetSnapshot kept = CoopGuestQuestFleets.acceptedFromGuest(set);
        assertEquals(1, kept.fleets().size());
        assertEquals("guest:quest-1", kept.fleets().get(0).coopFleetId());
        assertTrue(CoopGuestQuestFleets.acceptedFromGuest(null).fleets().isEmpty());
    }

    // ---- Where the host draws them -----------------------------------------------------------

    @Test
    void theHostCursorTrailsTheNewestSampleByOneIntervalAndGlides() {
        assertTrue(Double.isNaN(CoopGuestQuestFleets.hostCursorSeconds(Double.NaN, 0L, 0L)));
        assertEquals(9.0, CoopGuestQuestFleets.hostCursorSeconds(10.0, 5_000L, 5_000L), 1e-9);
        assertEquals(9.5, CoopGuestQuestFleets.hostCursorSeconds(10.0, 5_000L, 5_500L), 1e-9);
        assertEquals(10.0, CoopGuestQuestFleets.hostCursorSeconds(10.0, 5_000L, 9_000L), 1e-9,
                "never past the newest sample: a paused guest sends no new time");
        assertEquals(9.0, CoopGuestQuestFleets.hostCursorSeconds(10.0, 5_000L, 4_000L), 1e-9,
                "a clock that moved backwards does not run the cursor backwards");
    }

    static CoopNpcFleetSnapshot snapshot(String id) {
        return CoopNpcFleetSnapshot.create(id, "pirates", "Bounty " + id, "corvus", 1f, 2f, 0f, 0f,
                false, CoopSensorSync.Profile.UNKNOWN, "the partner's quest", List.of());
    }
}
