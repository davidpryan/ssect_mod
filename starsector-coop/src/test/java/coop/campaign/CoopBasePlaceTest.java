package coop.campaign;

import coop.campaign.CoopBaseAuthority.BaseWorld;
import coop.campaign.CoopBaseAuthority.PlaceResult;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import org.junit.jupiter.api.Test;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.Proxy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Hidden bases used to sit in a different spot under a different name on the guest's game: the base
 * constructors roll both locally. The host's record now carries where it put the base, and the
 * guest moves its copy there.
 */
class CoopBasePlaceTest {

    private static final CoopBasePlace HOST = new CoopBasePlace("Ruffian's Hideout", "corvus_planet_3",
            950f, 60f, 120f, 1_234_567L, 412.5f, -88.25f);

    private static CoopBaseRecord pirate(CoopBasePlace place) {
        return CoopBaseRecord.pirate("corvus", "pirates", "TIER_2_1MODULE", "market_host").withPlace(place);
    }

    // ---- Codec and hash ----------------------------------------------------------------------

    @Test
    void aRecordCarriesTheHostsPlacementThroughTheCodec() {
        CoopBaseRecord record = pirate(HOST);
        CoopBaseRecord decoded = CoopBaseRecord.decode(record.encode());
        assertEquals(record, decoded);
        assertEquals(HOST, decoded.place());
        assertEquals(5 + CoopBasePlace.FIELD_COUNT, CoopDelimited.split(record.encode()).size());
    }

    @Test
    void aNameWithDelimitersRoundTrips() {
        CoopBasePlace odd = new CoopBasePlace("Base | of \\ doom\n", "focus|1", 10f, -30f, 359.9f, 1L, 0f, 0f);
        assertEquals(odd, CoopBaseRecord.decode(pirate(odd).encode()).place());
        assertFalse(pirate(odd).encode().contains("\n"));
    }

    @Test
    void aRecordFromAnOlderGameWithNoPlacementStillDecodes() {
        CoopBaseRecord old = CoopBaseRecord.decode("PIRATE|corvus|pirates|TIER_2_1MODULE|market_host");
        assertSame(CoopBasePlace.NONE, old.place());
        assertEquals("PIRATE|corvus|pirates|TIER_2_1MODULE|market_host", old.encode(),
                "no placement, no extra fields");
    }

    @Test
    void anyOtherFieldCountIsRejected() {
        String twelve = pirate(HOST).encode().substring(0, pirate(HOST).encode().lastIndexOf('|'));
        assertThrows(IllegalArgumentException.class, () -> CoopBaseRecord.decode(twelve));
        String badNumber = pirate(HOST).encode().replace("950.0", "far");
        assertThrows(IllegalArgumentException.class, () -> CoopBaseRecord.decode(badNumber));
    }

    @Test
    void theSetHashIgnoresTheMovingPartsSoTheHostDoesNotRebroadcastEverySecond() {
        CoopBasePlace later = new CoopBasePlace(HOST.name(), HOST.focusId(), HOST.radius(), HOST.periodDays(),
                200f, 9_999_999L, -300f, 17f);
        assertEquals(CoopBaseRecord.setHash(List.of(pirate(HOST))), CoopBaseRecord.setHash(List.of(pirate(later))));
    }

    @Test
    void theSetHashSeesANewNameFocusOrRadius() {
        String base = CoopBaseRecord.setHash(List.of(pirate(HOST)));
        assertNotEquals(base, CoopBaseRecord.setHash(List.of(pirate(new CoopBasePlace("Other", HOST.focusId(),
                950f, 60f, 120f, 1L, 0f, 0f)))));
        assertNotEquals(base, CoopBaseRecord.setHash(List.of(pirate(new CoopBasePlace(HOST.name(), "corvus_star",
                950f, 60f, 120f, 1L, 0f, 0f)))));
        assertNotEquals(base, CoopBaseRecord.setHash(List.of(pirate(new CoopBasePlace(HOST.name(), HOST.focusId(),
                1200f, 60f, 120f, 1L, 0f, 0f)))));
        assertNotEquals(base, CoopBaseRecord.setHash(List.of(pirate(CoopBasePlace.NONE))),
                "the first set with placements is sent once to a guest that had none");
    }

    // ---- The orbit clock ---------------------------------------------------------------------

    @Test
    void theAngleAdvancesTheWayVanillasCircularOrbitDoes() {
        assertEquals(120f, HOST.angleAfter(0f), 1e-3f);
        assertEquals(210f, HOST.angleAfter(15f), 1e-3f, "a quarter of a 60-day period is 90 degrees");
        assertEquals(120f, HOST.angleAfter(60f), 1e-3f, "a whole period comes round");
        assertEquals(30f, HOST.angleAfter(-15f), 1e-3f, "a guest clock a little behind runs it back");
        CoopBasePlace backwards = new CoopBasePlace("", "f", 100f, -60f, 10f, 1L, 0f, 0f);
        assertEquals(280f, backwards.angleAfter(15f), 1e-3f, "a negative period orbits the other way");
        assertEquals(120f, HOST.angleAfter(Float.NaN), 1e-3f);
    }

    @Test
    void anglesWrapAtThreeHundredSixty() {
        assertEquals(2f, CoopBasePlace.arcBetween(359f, 1f), 1e-4f);
        assertEquals(180f, CoopBasePlace.arcBetween(0f, 180f), 1e-4f);
        assertEquals(0f, CoopBasePlace.normalize(720f), 1e-4f);
        assertEquals(350f, CoopBasePlace.normalize(-10f), 1e-4f);
    }

    // ---- When to move ------------------------------------------------------------------------

    @Test
    void aGuestCopyRolledElsewhereHasToMove() {
        CoopBasePlace guestRoll = new CoopBasePlace("Smuggler's Den", "corvus_planet_1", 400f, 25f, 10f, 5L, 0f, 0f);
        assertTrue(HOST.differsFrom(guestRoll, 120f));
    }

    @Test
    void aCopyAlreadyOnTheHostsOrbitStaysPut() {
        CoopBasePlace same = new CoopBasePlace(HOST.name(), HOST.focusId(), 950.4f, 60f, 121.5f, 5L, 1f, 1f);
        assertFalse(HOST.differsFrom(same, 120f), "within float noise and under two degrees of arc");
        CoopBasePlace drifted = new CoopBasePlace(HOST.name(), HOST.focusId(), 950f, 60f, 125f, 5L, 1f, 1f);
        assertTrue(HOST.differsFrom(drifted, 120f), "five degrees off is a visible gap");
    }

    @Test
    void eachFixedPartOnItsOwnIsADifference() {
        float a = 120f;
        assertTrue(HOST.differsFrom(new CoopBasePlace("Other", HOST.focusId(), 950f, 60f, a, 1L, 0f, 0f), a));
        assertTrue(HOST.differsFrom(new CoopBasePlace(HOST.name(), "x", 950f, 60f, a, 1L, 0f, 0f), a));
        assertTrue(HOST.differsFrom(new CoopBasePlace(HOST.name(), HOST.focusId(), 990f, 60f, a, 1L, 0f, 0f), a));
        assertTrue(HOST.differsFrom(new CoopBasePlace(HOST.name(), HOST.focusId(), 950f, 61f, a, 1L, 0f, 0f), a));
    }

    @Test
    void aBaseWithNoOrbitIsComparedByPosition() {
        CoopBasePlace fixed = new CoopBasePlace("Drifter", "", 0f, 0f, 0f, 1L, 100f, 200f);
        assertFalse(fixed.differsFrom(new CoopBasePlace("Drifter", "", 0f, 0f, 0f, 9L, 100.5f, 199.5f), 0f));
        assertTrue(fixed.differsFrom(new CoopBasePlace("Drifter", "", 0f, 0f, 0f, 9L, 150f, 200f), 0f));
        assertTrue(fixed.differsFrom(new CoopBasePlace("Drifter", "p", 50f, 30f, 0f, 9L, 100f, 200f), 0f),
                "an orbiting copy of a fixed base has to stop");
    }

    @Test
    void noPlacementNeverMovesAnything() {
        assertFalse(CoopBasePlace.NONE.known());
        assertFalse(CoopBasePlace.NONE.differsFrom(HOST, 0f));
    }

    // ---- placeAll ----------------------------------------------------------------------------

    @Test
    void everyMirroredBaseIsMovedOnceAndThenLeftAlone() {
        PlacingWorld world = new PlacingWorld();
        world.answer.put("PIRATE", PlaceResult.MOVED);
        List<CoopBaseRecord> desired = List.of(pirate(HOST),
                CoopBaseRecord.pather("askonia", "luddic_path", true));
        assertEquals(1, CoopBaseAuthority.placeAll(world, desired, new HashSet<>(), new HashSet<>()));
        assertEquals(List.of("PIRATE/corvus"), world.calls, "a record with no placement is not asked");
    }

    @Test
    void aBaseWhoseConstructionFailedIsNotMoved() {
        PlacingWorld world = new PlacingWorld();
        Set<String> failed = new HashSet<>(Set.of(pirate(HOST).identityKey()));
        assertEquals(0, CoopBaseAuthority.placeAll(world, List.of(pirate(HOST)), failed, new HashSet<>()));
        assertTrue(world.calls.isEmpty());
    }

    @Test
    void anApproximateMoveIsNotRepeatedEveryPass() {
        PlacingWorld world = new PlacingWorld();
        world.answer.put("PIRATE", PlaceResult.APPROXIMATE);
        Set<String> approximate = new HashSet<>();
        assertEquals(1, CoopBaseAuthority.placeAll(world, List.of(pirate(HOST)), new HashSet<>(), approximate));
        assertEquals(0, CoopBaseAuthority.placeAll(world, List.of(pirate(HOST)), new HashSet<>(), approximate));
        assertEquals(1, world.calls.size());
    }

    @Test
    void aWorldThatThrowsCostsOneBaseNotTheRest() {
        PlacingWorld world = new PlacingWorld();
        world.throwFor = "PIRATE";
        world.answer.put("PATHER", PlaceResult.MOVED);
        CoopBaseRecord pather = CoopBaseRecord.pather("askonia", "luddic_path", true).withPlace(HOST);
        assertEquals(1, CoopBaseAuthority.placeAll(world, List.of(pirate(HOST), pather), null, null));
    }

    @Test
    void aWorldThatCannotMoveBasesLeavesThemByDefault() {
        assertEquals(0, CoopBaseAuthority.placeAll(new PlainWorld(), List.of(pirate(HOST)), null, null));
    }

    // ---- The engine-side move, against proxy entities ---------------------------------------

    /** Every call an entity, market or location proxy saw, as "method(args)". */
    private final List<String> seen = new ArrayList<>();

    @SuppressWarnings("unchecked")
    private <T> T proxy(Class<T> type, String label, Map<String, Object> answers) {
        return (T) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[]{type},
                (self, method, args) -> {
                    String name = method.getName();
                    if (name.startsWith("set")) {
                        StringBuilder call = new StringBuilder(label).append('.').append(name).append('(');
                        for (int i = 0; args != null && i < args.length; i++) {
                            Object arg = args[i];
                            call.append(i == 0 ? "" : ",").append(arg instanceof Proxy ? "proxy" : arg);
                        }
                        seen.add(call.append(')').toString());
                        return null;
                    }
                    return switch (name) {
                        case "hashCode" -> System.identityHashCode(self);
                        case "equals" -> self == args[0];
                        case "toString" -> label;
                        default -> answers.containsKey(name + ":" + (args == null ? "" : args[0]))
                                ? answers.get(name + ":" + args[0]) : answers.get(name);
                    };
                });
    }

    @Test
    void theGuestsStationGoesOntoTheHostsOrbitUnderTheHostsName() {
        SectorEntityToken focus = proxy(SectorEntityToken.class, "planet", Map.of());
        LocationAPI system = proxy(LocationAPI.class, "system", Map.of("getEntityById:corvus_planet_3", focus));
        SectorEntityToken station = proxy(SectorEntityToken.class, "station", Map.of("getContainingLocation", system));
        MarketAPI market = proxy(MarketAPI.class, "market", Map.of());

        assertEquals(PlaceResult.MOVED, CoopBaseAuthority.moveTo(station, market, HOST, 210f));
        assertEquals(List.of("station.setName(Ruffian's Hideout)", "market.setName(Ruffian's Hideout)",
                "station.setCircularOrbitWithSpin(proxy,210.0,950.0,60.0,-5.0,-5.0)"), seen);
    }

    @Test
    void aFocusThatIsNotInThisGameOrbitsTheSystemCentreAtTheHostsDistance() {
        SectorEntityToken center = proxy(SectorEntityToken.class, "center", Map.of("getLocation", new Vector2f(0f, 0f)));
        StarSystemAPI system = proxy(StarSystemAPI.class, "system", Map.of("getCenter", center));
        SectorEntityToken station = proxy(SectorEntityToken.class, "station", Map.of("getContainingLocation", system));
        CoopBasePlace inAField = new CoopBasePlace("Field Base", "asteroid_field_7", 200f, 40f, 30f, 1L, 0f, 500f);

        assertEquals(PlaceResult.APPROXIMATE, CoopBaseAuthority.moveTo(station, null, inAField, 30f));
        assertEquals(List.of("station.setName(Field Base)",
                "station.setCircularOrbitWithSpin(proxy,90.0,500.0,40.0,-5.0,-5.0)"), seen,
                "500 su straight up from the centre is 90 degrees at radius 500");
    }

    @Test
    void aBaseWithNoOrbitIsPutAtTheHostsPosition() {
        SectorEntityToken station = proxy(SectorEntityToken.class, "station", Map.of());
        CoopBasePlace fixed = new CoopBasePlace("", "", 0f, 0f, 0f, 1L, 120f, -40f);
        assertEquals(PlaceResult.MOVED, CoopBaseAuthority.moveTo(station, null, fixed, 0f));
        assertEquals(List.of("station.setFixedLocation(120.0,-40.0)"), seen, "no name sent, none written");
    }

    @Test
    void theHostsPlacementIsReadFromItsStation() {
        SectorEntityToken focus = proxy(SectorEntityToken.class, "planet", Map.of("getId", "corvus_planet_3"));
        SectorEntityToken station = proxy(SectorEntityToken.class, "station", Map.of(
                "getOrbitFocus", focus, "getLocation", new Vector2f(412.5f, -88.25f), "getName", "Ruffian's Hideout",
                "getCircularOrbitRadius", 950f, "getCircularOrbitPeriod", 60f, "getCircularOrbitAngle", 120f));
        CoopBasePlace read = CoopBaseAuthority.placeOf(station);
        assertEquals(new CoopBasePlace("Ruffian's Hideout", "corvus_planet_3", 950f, 60f, 120f, 0L, 412.5f, -88.25f),
                read, "no sector in a unit test, so the stamp is 0");
        assertSame(CoopBasePlace.NONE, CoopBaseAuthority.placeOf(null));
    }

    /** A world written before bases could move: no {@code place} of its own. */
    private static class PlainWorld implements BaseWorld {
        @Override
        public List<CoopBaseRecord> localBases() {
            return List.of();
        }

        @Override
        public boolean create(CoopBaseRecord record) {
            return true;
        }

        @Override
        public void remove(CoopBaseRecord record) {
        }

        @Override
        public boolean updateAttr(CoopBaseRecord record) {
            return true;
        }

        @Override
        public void endDerivedActivityIntel() {
        }
    }

    private static final class PlacingWorld extends PlainWorld {
        final List<String> calls = new ArrayList<>();
        final Map<String, PlaceResult> answer = new HashMap<>();
        String throwFor = "";

        @Override
        public PlaceResult place(CoopBaseRecord desired) {
            calls.add(desired.kind() + "/" + desired.systemId());
            if (throwFor.equals(desired.kind().name())) {
                throw new IllegalStateException("engine said no");
            }
            return answer.getOrDefault(desired.kind().name(), PlaceResult.UNCHANGED);
        }
    }
}
