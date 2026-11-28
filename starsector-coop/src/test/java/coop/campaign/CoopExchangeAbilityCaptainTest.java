package coop.campaign;

import com.fs.starfarer.api.FactoryAPI;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import coop.testing.ProxyDefaults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon review: a gifted ship's captain stays with the giver, and an AI core goes to the hold. */
class CoopExchangeAbilityCaptainTest {

    private FactoryAPI previousFactory;
    private final List<String> added = new ArrayList<>();
    private final Object[] captainSet = {"unset"};

    @BeforeEach
    void factory() {
        previousFactory = Global.getFactory();
        Global.setFactory((FactoryAPI) Proxy.newProxyInstance(FactoryAPI.class.getClassLoader(),
                new Class<?>[]{FactoryAPI.class},
                (proxy, method, args) -> "createPerson".equals(method.getName())
                        ? person(false, null) : ProxyDefaults.defaultValue(method.getReturnType())));
    }

    @AfterEach
    void restore() {
        Global.setFactory(previousFactory);
    }

    private static PersonAPI person(boolean aiCore, String coreId) {
        return (PersonAPI) Proxy.newProxyInstance(PersonAPI.class.getClassLoader(), new Class<?>[]{PersonAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isAICore" -> aiCore;
                    case "getAICoreId" -> coreId;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private FleetMemberAPI member(PersonAPI captain) {
        return (FleetMemberAPI) Proxy.newProxyInstance(FleetMemberAPI.class.getClassLoader(),
                new Class<?>[]{FleetMemberAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getCaptain" -> captain;
                    case "setCaptain" -> {
                        captainSet[0] = args[0];
                        yield null;
                    }
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private CargoAPI cargo() {
        return (CargoAPI) Proxy.newProxyInstance(CargoAPI.class.getClassLoader(), new Class<?>[]{CargoAPI.class},
                (proxy, method, args) -> {
                    if ("addCommodity".equals(method.getName())) {
                        added.add(args[0] + "x" + args[1]);
                    }
                    return ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    @Test
    void anAiCoreGoesBackIntoTheGiversHold() {
        CoopExchangeAbility.releaseCaptainForGift(member(person(true, "alpha_core")), cargo());
        assertEquals(List.of("alpha_corex1.0"), added);
        assertTrue(captainSet[0] instanceof PersonAPI, "the ship leaves with a blank captain");
    }

    @Test
    void anOfficerStaysOnTheBooksAndNothingGoesToTheHold() {
        CoopExchangeAbility.releaseCaptainForGift(member(person(false, null)), cargo());
        assertTrue(added.isEmpty());
        assertTrue(captainSet[0] instanceof PersonAPI);
    }

    @Test
    void aShipWithNoCaptainIsLeftAlone() {
        CoopExchangeAbility.releaseCaptainForGift(member(null), cargo());
        assertTrue(added.isEmpty());
        assertEquals("unset", captainSet[0]);
    }
}
