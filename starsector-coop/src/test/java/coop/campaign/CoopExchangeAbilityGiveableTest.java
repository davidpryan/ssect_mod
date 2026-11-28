package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetDataAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import coop.testing.ProxyDefaults;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Audit 2026-11-28: a ship whose captain is an integrated AI core is never offered as a gift, because
 * the gift carries no captain and the core would come back into the giver's cargo.
 */
class CoopExchangeAbilityGiveableTest {

    private static MemoryAPI memory(boolean unremovable) {
        return (MemoryAPI) Proxy.newProxyInstance(MemoryAPI.class.getClassLoader(), new Class<?>[]{MemoryAPI.class},
                (proxy, method, args) -> {
                    if (("is".equals(method.getName()) || "getBoolean".equals(method.getName()))
                            && args != null && "$captain_unremovable".equals(args[0])) {
                        if ("is".equals(method.getName())) {
                            return unremovable == Boolean.TRUE.equals(args[1]);
                        }
                        return unremovable;
                    }
                    return ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private static PersonAPI captain(boolean aiCore, boolean unremovable) {
        MemoryAPI mem = memory(unremovable);
        return (PersonAPI) Proxy.newProxyInstance(PersonAPI.class.getClassLoader(), new Class<?>[]{PersonAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAICore" -> aiCore;
                    case "isDefault" -> false;
                    case "getMemoryWithoutUpdate", "getMemory" -> mem;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private static FleetMemberAPI ship(String name, boolean flagship, PersonAPI captain) {
        return (FleetMemberAPI) Proxy.newProxyInstance(FleetMemberAPI.class.getClassLoader(),
                new Class<?>[]{FleetMemberAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getShipName" -> name;
                    case "isFlagship" -> flagship;
                    case "getCaptain" -> captain;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private static CampaignFleetAPI fleet(FleetMemberAPI... members) {
        List<FleetMemberAPI> list = List.of(members);
        FleetDataAPI data = (FleetDataAPI) Proxy.newProxyInstance(FleetDataAPI.class.getClassLoader(),
                new Class<?>[]{FleetDataAPI.class},
                (proxy, method, args) -> "getMembersListCopy".equals(method.getName())
                        ? new ArrayList<>(list) : ProxyDefaults.defaultValue(method.getReturnType()));
        return (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class},
                (proxy, method, args) -> "getFleetData".equals(method.getName())
                        ? data : ProxyDefaults.defaultValue(method.getReturnType()));
    }

    @Test
    void anIntegratedCoreShipIsNotOfferedAndIsNamed() {
        FleetMemberAPI flagship = ship("Flag", true, null);
        FleetMemberAPI plain = ship("Plain", false, null);
        FleetMemberAPI officered = ship("Officered", false, captain(false, false));
        FleetMemberAPI looseCore = ship("Loose", false, captain(true, false));
        FleetMemberAPI integrated = ship("Integrated", false, captain(true, true));
        CampaignFleetAPI fleet = fleet(flagship, plain, officered, looseCore, integrated);

        List<FleetMemberAPI> pool = CoopExchangeAbility.giveable(fleet);

        assertEquals(List.of("Plain", "Officered", "Loose"), pool.stream().map(FleetMemberAPI::getShipName).toList());
        assertEquals(List.of("Integrated"), CoopExchangeAbility.lockedShipNames(fleet));
    }

    @Test
    void theLockCheckReadsVanillasUnremovableFlag() {
        assertTrue(CoopExchangeAbility.hasLockedCaptain(ship("A", false, captain(true, true))));
        assertFalse(CoopExchangeAbility.hasLockedCaptain(ship("B", false, captain(true, false))));
        assertFalse(CoopExchangeAbility.hasLockedCaptain(ship("C", false, null)));
    }

    @Test
    void noSessionMeansNoPartnerBattle() {
        // No pump in a unit test: the check answers false rather than throwing.
        assertFalse(CoopExchangeAbility.partnerInBattle());
    }
}
