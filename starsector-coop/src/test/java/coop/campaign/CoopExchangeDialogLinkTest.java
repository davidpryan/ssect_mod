package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FleetDataAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import coop.testing.ProxyDefaults;
import coop.ui.CoopLinkScreens;
import coop.util.CoopGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Fork issue #28: Partner Exchange must stop listening to the link once it is closed, and must close
 * for a drop even after a picker failed to open over it.
 */
class CoopExchangeDialogLinkTest {

    private final List<String> notices = new ArrayList<>();
    private CoopLinkScreens screens;

    @BeforeEach
    void installScreens() {
        CoopGuard.resetForTest();
        screens = new CoopLinkScreens(notices::add);
        CoopLinkScreens.install(screens);
        screens.update(CoopLinkScreens.State.LIVE, "Sam");
    }

    @AfterEach
    void clear() {
        CoopLinkScreens.install(null);
        Global.setSector(null);
        CoopGuard.resetForTest();
    }

    @Test
    void aFailedOpenLeavesNothingRegisteredAndALaterDropSaysNothing() throws Exception {
        AtomicInteger dismissed = new AtomicInteger();
        InteractionDialogAPI dialog = dialog(dismissed, true, false);
        InteractionDialogPlugin exchange = newExchange();

        exchange.init(dialog);

        assertEquals(1, dismissed.get(), "a failed open closes the dialog once");
        assertEquals(0, screens.registeredCount(), "and stops listening to the link");
        assertNull(screens.update(CoopLinkScreens.State.RECONNECTING, "Sam"),
                "a drop afterwards closes nothing, so it reports nothing");
        assertEquals(1, dismissed.get());
    }

    @Test
    void aPickerThatFailsToOpenDoesNotStopTheDropFromClosingTheExchange() throws Exception {
        Global.setSector(sectorWithTwoShips());
        AtomicInteger dismissed = new AtomicInteger();
        InteractionDialogAPI dialog = dialog(dismissed, false, true);
        InteractionDialogPlugin exchange = newExchange();
        exchange.init(dialog);
        assertEquals(1, screens.registeredCount());

        exchange.optionSelected("Give ships", constant("SHIP"));
        assertEquals(0, dismissed.get(), "the failed picker leaves the exchange up");

        assertNotNull(screens.update(CoopLinkScreens.State.RECONNECTING, "Sam"));
        assertEquals(1, dismissed.get(), "no picker is up, so the drop closes the exchange at once");
        assertEquals(0, screens.registeredCount());
    }

    // ---- fakes ---------------------------------------------------------------------------------

    private static InteractionDialogPlugin newExchange() throws Exception {
        Class<?> type = Class.forName("coop.campaign.CoopExchangeAbility$ExchangeDialog");
        Constructor<?> ctor = type.getDeclaredConstructor();
        ctor.setAccessible(true);
        return (InteractionDialogPlugin) ctor.newInstance();
    }

    private static Object constant(String name) throws Exception {
        Field field = Class.forName("coop.campaign.CoopExchangeAbility$ExchangeDialog").getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static <T> T stub(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (proxy, method, args) -> switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                }));
    }

    private static InteractionDialogAPI dialog(AtomicInteger dismissed, boolean textPanelThrows,
                                               boolean pickerThrows) {
        TextPanelAPI text = stub(TextPanelAPI.class);
        OptionPanelAPI options = stub(OptionPanelAPI.class);
        return (InteractionDialogAPI) Proxy.newProxyInstance(InteractionDialogAPI.class.getClassLoader(),
                new Class<?>[]{InteractionDialogAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getTextPanel" -> {
                        if (textPanelThrows) {
                            throw new IllegalStateException("text panel not ready");
                        }
                        yield text;
                    }
                    case "getOptionPanel" -> options;
                    case "showFleetMemberPickerDialog", "showCargoPickerDialog" -> {
                        if (pickerThrows) {
                            throw new IllegalStateException("picker refused");
                        }
                        yield null;
                    }
                    case "dismiss" -> {
                        dismissed.incrementAndGet();
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }

    private static SectorAPI sectorWithTwoShips() {
        List<FleetMemberAPI> members = List.of(stub(FleetMemberAPI.class), stub(FleetMemberAPI.class));
        FleetDataAPI data = (FleetDataAPI) Proxy.newProxyInstance(FleetDataAPI.class.getClassLoader(),
                new Class<?>[]{FleetDataAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getMembersListCopy" -> new ArrayList<>(members);
                    case "getNumMembers" -> members.size();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
        CampaignFleetAPI fleet = (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getFleetData" -> data;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
        return (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getPlayerFleet" -> fleet;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> ProxyDefaults.defaultValue(method.getReturnType());
                });
    }
}
