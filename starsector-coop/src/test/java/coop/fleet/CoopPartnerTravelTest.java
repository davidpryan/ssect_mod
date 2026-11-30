package coop.fleet;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Fork #8: the partner's running travel abilities on the fleet tick. */
class CoopPartnerTravelTest {

    private static final CoopSensorSync.Profile SENSORS =
            new CoopSensorSync.Profile(300f, 0f, 0f, 1f, 200f);

    private static CoopFleetSnapshot snapshot(boolean ally) {
        return CoopFleetSnapshot.create("p1", "Alice", "corvus", 10f, 20f, 3f, 4f, "player", true,
                SENSORS, List.of(new CoopFleetSnapshot.Member("m1", "wolf", "wolf_Assault", "Wolf", "",
                        0.7f, 0.9f)), ally, "", 0);
    }

    @Test
    void theFieldIsSortedPrefixedAndKeepsOnlyTravelIds() {
        assertEquals("Tgo_dark,sustained_burn",
                CoopPartnerTravel.encode(List.of("sustained_burn", "coop_ally", "go_dark", "transponder")));
        assertEquals("", CoopPartnerTravel.encode(List.of("interdiction_pulse")));
        assertEquals("", CoopPartnerTravel.encode(null));
    }

    @Test
    void decodingDropsUnknownIdsAndRejectsAnythingWithoutThePrefix() {
        assertEquals(Set.of("emergency_burn", "go_dark"),
                CoopPartnerTravel.decode("Temergency_burn,go_dark,warp_drive"));
        assertEquals(Set.of(), CoopPartnerTravel.decode("0.5"));
        assertEquals(Set.of(), CoopPartnerTravel.decode("T"));
        assertEquals(Set.of(), CoopPartnerTravel.decode(null));
        assertFalse(CoopPartnerTravel.isField("T" + "x".repeat(CoopPartnerTravel.MAX_FIELD_CHARS)));
    }

    @Test
    void sustainedBurnShowsOnlyOnceItsRampUpIsDone() {
        assertFalse(CoopPartnerTravel.shows("sustained_burn", true, 0.5f), "still braking: vanilla draws nothing");
        assertTrue(CoopPartnerTravel.shows("sustained_burn", true, 1f));
        assertTrue(CoopPartnerTravel.shows("sustained_burn", false, 0.4f), "the fade after switching off");
        assertTrue(CoopPartnerTravel.shows("go_dark", true, 0.2f));
        assertFalse(CoopPartnerTravel.shows("go_dark", false, 0f));
        assertFalse(CoopPartnerTravel.shows("emergency_burn", true, Float.NaN));
    }

    @Test
    void onlyNewlyRunningAbilitiesAreAnnounced() {
        assertEquals(Set.of("go_dark"),
                CoopPartnerTravel.switchedOn(Set.of("sustained_burn"), Set.of("sustained_burn", "go_dark")));
        assertEquals(Set.of(), CoopPartnerTravel.switchedOn(Set.of("go_dark"), Set.of()));
        assertEquals(Set.of("sensor_burst"), CoopPartnerTravel.switchedOn(null, Set.of("sensor_burst")));
    }

    @Test
    void theTravelFieldRidesTheTickAfterTheAllyBit() {
        String field = CoopPartnerTravel.encode(List.of("emergency_burn"));
        CoopFleetSnapshot.Tick tick = CoopFleetSnapshot.Tick.of(snapshot(true), field);

        CoopFleetSnapshot.Tick decoded = CoopFleetSnapshot.Tick.decode(tick.encode());

        assertEquals(tick, decoded);
        assertTrue(decoded.allyAllowed());
        assertEquals(Set.of("emergency_burn"), CoopPartnerTravel.decode(decoded.travel()));
        assertEquals(tick.members(), decoded.members());
    }

    @Test
    void aQuietTickIsByteIdenticalToOneWithoutTheField() {
        CoopFleetSnapshot snapshot = snapshot(false);

        assertEquals(CoopFleetSnapshot.Tick.of(snapshot).encode(),
                CoopFleetSnapshot.Tick.of(snapshot, "").encode());
        assertEquals("", CoopFleetSnapshot.Tick.decode(CoopFleetSnapshot.Tick.of(snapshot).encode()).travel());
    }

    @Test
    void aStrayTrailingFieldIsStillAMalformedTick() {
        String encoded = CoopFleetSnapshot.Tick.of(snapshot(true)).encode();

        assertThrows(IllegalArgumentException.class, () -> CoopFleetSnapshot.Tick.decode(encoded + "|0.5"));
    }

    @Test
    void aTravelValueThatIsNotAFieldIsDroppedFromTheTick() {
        CoopFleetSnapshot.Tick tick = CoopFleetSnapshot.Tick.of(snapshot(true), "sustained_burn");

        assertEquals("", tick.travel());
    }
}
