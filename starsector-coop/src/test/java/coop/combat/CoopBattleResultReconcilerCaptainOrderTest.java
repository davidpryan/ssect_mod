package coop.combat;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.campaign.FleetDataAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import coop.fleet.CoopFleetSnapshot;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The roster diff keeps the host ship whose officer came back (Archon track, shared host bounties):
 * of two Eagles, the one whose captain survived on the partner's mirror is the one the host keeps.
 */
class CoopBattleResultReconcilerCaptainOrderTest {

    @Test
    void shipsWhoseOfficerCameBackAreMatchedFirst() {
        assertEquals(List.of(1, 0, 2), CoopBattleResultReconciler.survivorCaptainsFirst(
                List.of("", "Jaen Vorhees", "Other"), List.of("jaen  vorhees")));
        assertEquals(List.of(0, 1), CoopBattleResultReconciler.survivorCaptainsFirst(
                List.of("A", "B"), List.of()), "no names: roster order, as before");
        assertEquals(List.of(0, 1, 2), CoopBattleResultReconciler.survivorCaptainsFirst(
                List.of("", "", ""), List.of("", "")), "unnamed ships are never reordered");
        assertEquals(List.of(0, 1), CoopBattleResultReconciler.survivorCaptainsFirst(
                List.of("A", "A"), List.of("A")), "one name matches one ship, the first");
    }

    // ---- Through EngineFleets ------------------------------------------------------------------

    private static PersonAPI person(String name) {
        return (PersonAPI) Proxy.newProxyInstance(PersonAPI.class.getClassLoader(),
                new Class<?>[]{PersonAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getNameString" -> name;
                    case "isDefault" -> name.isEmpty();
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    private static FleetMemberAPI ship(String id, String hull, String captain) {
        PersonAPI officer = person(captain);
        return (FleetMemberAPI) Proxy.newProxyInstance(FleetMemberAPI.class.getClassLoader(),
                new Class<?>[]{FleetMemberAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getId" -> id;
                    case "getHullId" -> hull;
                    case "getCaptain" -> officer;
                    case "toString" -> id;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    @Test
    void ofTwoEaglesTheOneWhoseCaptainSurvivedIsKept() {
        FleetMemberAPI escort = ship("escort", "eagle", "");
        FleetMemberAPI flagship = ship("flagship", "eagle", "Jaen Vorhees");
        List<FleetMemberAPI> roster = new ArrayList<>(List.of(escort, flagship));
        List<FleetMemberAPI> removed = new ArrayList<>();
        FleetDataAPI data = (FleetDataAPI) Proxy.newProxyInstance(FleetDataAPI.class.getClassLoader(),
                new Class<?>[]{FleetDataAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getMembersListCopy" -> new ArrayList<>(roster);
                    case "removeFleetMember" -> {
                        roster.remove((FleetMemberAPI) a[0]);
                        removed.add((FleetMemberAPI) a[0]);
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        List<CampaignFleetAPI> fleets = new ArrayList<>();
        LocationAPI location = (LocationAPI) Proxy.newProxyInstance(LocationAPI.class.getClassLoader(),
                new Class<?>[]{LocationAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getFleets" -> fleets;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        CampaignFleetAPI fleet = (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getId" -> "bounty-fleet";
                    case "getFleetData" -> data;
                    case "isAlive" -> true;
                    case "getContainingLocation" -> location;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        fleets.add(fleet);
        SectorAPI sector = (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getAllLocations" -> List.of(location);
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        CoopBattleResultReconciler.EngineFleets engine =
                new CoopBattleResultReconciler.EngineFleets(() -> sector, () -> { }, id -> { });

        // The partner killed the escort; the flagship came back with its captain aboard.
        assertTrue(engine.applySurvivingRoster("bounty-fleet", List.of(
                new CoopFleetSnapshot.Member("mirror-1", "eagle", "", "Ship", "Jaen Vorhees", 0.6f, 0.8f))));
        assertEquals(List.of(escort), removed, "the escort died, not the flagship listed after it");
        assertEquals(List.of(flagship), roster);
    }
}
