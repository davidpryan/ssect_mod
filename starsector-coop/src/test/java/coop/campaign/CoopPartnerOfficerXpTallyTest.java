package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide;
import com.fs.starfarer.api.campaign.FleetEncounterContextPlugin.DataForEncounterSide.OfficerEngagementData;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import coop.combat.CoopPartnerOfficerXp;
import com.fs.starfarer.api.FactoryAPI;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.fleet.CrewCompositionAPI;
import coop.testing.ProxyDefaults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track: which entries of vanilla's battle record are the partner's officers. Built the way
 * vanilla's {@code tallyOfficerTime} fills the record: a captain that is not a registered officer of
 * its source fleet (every mirror captain) goes in the member map with {@code person} null.
 */
class CoopPartnerOfficerXpTallyTest {

    private FactoryAPI previousFactory;

    @BeforeEach
    void factory() {
        // DataForEncounterSide's field initialisers ask the factory for crew compositions.
        previousFactory = Global.getFactory();
        Global.setFactory((FactoryAPI) Proxy.newProxyInstance(FactoryAPI.class.getClassLoader(),
                new Class<?>[]{FactoryAPI.class},
                (proxy, method, args) -> "createCrewComposition".equals(method.getName())
                        ? Proxy.newProxyInstance(CrewCompositionAPI.class.getClassLoader(),
                                new Class<?>[]{CrewCompositionAPI.class},
                                (p, m, a) -> ProxyDefaults.defaultValue(m.getReturnType()))
                        : ProxyDefaults.defaultValue(method.getReturnType())));
    }

    @AfterEach
    void restoreFactory() {
        Global.setFactory(previousFactory);
    }

    private static PersonAPI person(boolean isDefault, boolean isPlayer) {
        return (PersonAPI) Proxy.newProxyInstance(PersonAPI.class.getClassLoader(), new Class<?>[]{PersonAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isDefault" -> isDefault;
                    case "isPlayer" -> isPlayer;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private static FleetMemberAPI member(String id, PersonAPI captain) {
        return (FleetMemberAPI) Proxy.newProxyInstance(FleetMemberAPI.class.getClassLoader(),
                new Class<?>[]{FleetMemberAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getId" -> id;
                    case "getCaptain" -> captain;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private static CampaignFleetAPI fleet() {
        return (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    /** Vanilla's non-officer branch: the member map, person left null. */
    private static void deployedNonRegistered(DataForEncounterSide side, CampaignFleetAPI source,
                                              FleetMemberAPI member, float time) {
        OfficerEngagementData oed = new OfficerEngagementData(source);
        oed.person = null;
        oed.timeDeployed = time;
        side.getFleetMemberDeploymentData().put(member, oed);
    }

    /** Vanilla's registered-officer branch: the officer map, keyed by person. */
    private static void deployedOfficer(DataForEncounterSide side, CampaignFleetAPI source, PersonAPI person,
                                        float time) {
        OfficerEngagementData oed = new OfficerEngagementData(source);
        oed.person = person;
        oed.timeDeployed = time;
        side.getOfficerData().put(person, oed);
    }

    @Test
    void thePartnersOfficersAreFoundInTheMemberMapWherePersonIsNull() {
        CampaignFleetAPI player = fleet();
        CampaignFleetAPI mirror = fleet();
        DataForEncounterSide side = new DataForEncounterSide(player);
        deployedOfficer(side, player, person(false, false), 100f);                          // our officer
        deployedNonRegistered(side, player, member("own-noofficer", person(true, false)), 100f); // our default captain
        deployedNonRegistered(side, mirror, member("eng-1", person(false, false)), 60f);     // partner officer
        deployedNonRegistered(side, mirror, member("eng-2", person(true, false)), 80f);      // partner, no officer
        deployedNonRegistered(side, mirror, member("eng-3", person(false, true)), 90f);      // partner flying it

        List<CoopPartnerOfficerXp.Officer> found = CoopCampaignReplicator.partnerOfficersIn(side,
                f -> f == mirror, id -> "owner-" + id);

        assertEquals(List.of(new CoopPartnerOfficerXp.Officer("owner-eng-1", 60f)), found);
    }

    @Test
    void theShareCountsThePartnersOfficersAlongsideOurOwn() {
        CampaignFleetAPI player = fleet();
        CampaignFleetAPI mirror = fleet();
        DataForEncounterSide side = new DataForEncounterSide(player);
        side.setMaxTimeDeployed(100f);
        deployedOfficer(side, player, person(false, false), 100f);
        deployedNonRegistered(side, mirror, member("eng-1", person(false, false)), 100f);
        Map<String, Long> shares = CoopCampaignReplicator.partnerOfficerShares(side,
                f -> f == mirror, id -> "owner-" + id, 1_000L);
        assertEquals(Map.of("owner-eng-1", 500L), shares, "as one of two officers on the side");
    }

    @Test
    void noRecordFindsNothing() {
        assertTrue(CoopCampaignReplicator.partnerOfficersIn(null, f -> true, id -> id).isEmpty());
    }
}
