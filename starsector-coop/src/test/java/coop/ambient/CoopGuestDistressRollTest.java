package coop.ambient;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.impl.campaign.events.nearby.NearbyEventsEvent;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import coop.presence.CoopPresenceRegistry;
import coop.testing.ApiProxies;
import coop.testing.ProxyDefaults;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * #93: the host's pinned {@code NearbyEventsEvent} rolls distress calls around the guest's mirror too,
 * records them for the guest instead of adding host intel, and keeps one call per system across both
 * anchors. The guest's own roll is suppressed.
 */
class CoopGuestDistressRollTest {
    private SettingsAPI previousSettings;
    private SectorAPI previousSector;
    private Object previousPresenceVersion;
    private boolean previousTestMode;
    private CampaignFleetAPI player;
    private final Map<String, Object> sectorMemory = new HashMap<>();
    private final List<Object> addedIntel = new ArrayList<>();
    private final List<StarSystemAPI> systems = new ArrayList<>();

    @BeforeEach
    void setup() throws Exception {
        previousSettings = Global.getSettings();
        previousSector = Global.getSector();
        previousTestMode = NearbyEventsEvent.TEST_MODE;
        Field guard = field(CoopPresenceRegistry.class, "versionOk");
        previousPresenceVersion = guard.get(null);
        guard.set(null, null);
        CoopPresenceRegistry.clear();
        CoopWreckBridge.clear();
        Global.setSettings(proxy(SettingsAPI.class, Map.of("getVersionString", "Starsector 0.98.5a-RC9",
                "getColor", Color.WHITE, "getFloat", 10f, "getUnitsPerLightYear", 2000f)));
        CampaignClockAPI clock = proxy(CampaignClockAPI.class, Map.of("getTimestamp", 123L,
                "getElapsedDaysSince", 0f));
        IntelManagerAPI intel = (IntelManagerAPI) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{IntelManagerAPI.class}, (p, m, a) -> {
                    if (m.getName().equals("addIntel")) addedIntel.add(a[0]);
                    return ProxyDefaults.defaultValue(m.getReturnType());
                });
        EconomyAPI economy = proxy(EconomyAPI.class, Map.of("getMarkets", new ArrayList<>()));
        var memory = ApiProxies.memory(sectorMemory);
        Global.setSector((SectorAPI) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getClock" -> clock;
                    case "getPlayerFleet" -> player;
                    case "getIntelManager" -> intel;
                    case "getEconomy" -> economy;
                    case "getStarSystems" -> new ArrayList<>(systems);
                    case "getMemoryWithoutUpdate", "getMemory" -> memory;
                    default -> ProxyDefaults.defaultValue(m.getReturnType());
                }));
    }

    @AfterEach
    void cleanup() throws Exception {
        NearbyEventsEvent.TEST_MODE = previousTestMode;
        CoopWreckBridge.clear();
        CoopPresenceRegistry.clear();
        field(CoopPresenceRegistry.class, "versionOk").set(null, previousPresenceVersion);
        Global.setSettings(previousSettings);
        Global.setSector(previousSector);
    }

    @Test
    void theHostRollsAroundItsPlayerAndAroundTheGuestsMirror() {
        Anchors event = new Anchors();
        player = fleet(true, 0f);
        CampaignFleetAPI guest = fleet(true, 1f);
        CoopPresenceRegistry.set(guest);
        event.roll();
        assertEquals(List.of("host", "guest"), event.anchors);
        assertSame(guest, event.guestAnchor);
    }

    @Test
    void noGuestRollWithoutAPresenceOrWhenThePresenceIsThePlayer() {
        Anchors event = new Anchors();
        player = fleet(true, 0f);
        event.roll();
        assertEquals(List.of("host"), event.anchors);
        event.anchors.clear();
        CoopPresenceRegistry.set(player);
        event.roll();
        assertEquals(List.of("host"), event.anchors);
    }

    @Test
    void theGuestNeverRollsDistressCallsOfItsOwn() {
        Anchors event = new Anchors();
        player = fleet(true, 0f);
        CoopWreckBridge.setGuestMode(true);
        event.roll();
        assertTrue(event.anchors.isEmpty());
        NearbyEventsEvent.TEST_MODE = true;
        systems.add(system("sys_a"));
        assertNull(new NearbyEventsEvent().coopTrySpawnDistressCallNear(player, false));
        assertTrue(addedIntel.isEmpty());
        assertFalse(sectorMemory.containsKey(CoopDistressBridge.RECORD_KEY));
    }

    @Test
    void anAnchorOutsideHyperspaceOrMissingRollsNothing() {
        NearbyEventsEvent.TEST_MODE = true;
        systems.add(system("sys_a"));
        assertNull(new NearbyEventsEvent().coopTrySpawnDistressCallNear(fleet(false, 0f), true));
        assertNull(new NearbyEventsEvent().coopTrySpawnDistressCallNear(null, true));
        assertFalse(sectorMemory.containsKey(CoopDistressBridge.RECORD_KEY));
    }

    @Test
    void aGuestCallIsRecordedForTheGuestAndNotAddedAsHostIntel() {
        NearbyEventsEvent.TEST_MODE = true; // past vanilla's probability check
        systems.add(system("sys_a"));
        player = fleet(true, 0f);
        NearbyEventsEvent event = new NearbyEventsEvent();
        StarSystemAPI rolled = event.coopTrySpawnDistressCallNear(fleet(true, 0f), true);
        assertNotNull(rolled);
        assertEquals("sys_a", rolled.getId());
        assertEquals("sys_a@123", sectorMemory.get(CoopDistressBridge.RECORD_KEY));
        assertTrue(addedIntel.isEmpty(), "the host's intel screen does not get the guest's call");
    }

    @Test
    void oneCallPerSystemAcrossBothAnchors() {
        NearbyEventsEvent.TEST_MODE = true;
        systems.add(system("sys_a"));
        NearbyEventsEvent event = new NearbyEventsEvent();
        assertNotNull(event.coopTrySpawnDistressCallNear(fleet(true, 0f), true));
        // The host's own roll right after: the system is on the shared repeat timer.
        assertNull(event.coopTrySpawnDistressCallNear(fleet(true, 0f), false));
        assertTrue(addedIntel.isEmpty());
        assertEquals("sys_a@123", sectorMemory.get(CoopDistressBridge.RECORD_KEY));
    }

    @Test
    void theHostsOwnCallStillBecomesHostIntelAndRecordsNothing() {
        NearbyEventsEvent.TEST_MODE = true;
        systems.add(system("sys_a"));
        StarSystemAPI rolled = new NearbyEventsEvent().coopTrySpawnDistressCallNear(fleet(true, 0f), false);
        assertNotNull(rolled);
        assertEquals(1, addedIntel.size());
        assertFalse(sectorMemory.containsKey(CoopDistressBridge.RECORD_KEY));
    }

    @Test
    void noCandidateSystemsMeansNoCall() {
        assertNull(new NearbyEventsEvent().coopTrySpawnDistressCallNear(fleet(true, 0f), true));
        assertFalse(sectorMemory.containsKey(CoopDistressBridge.RECORD_KEY));
    }

    private static Field field(Class<?> type, String name) throws Exception {
        Field result = type.getDeclaredField(name);
        result.setAccessible(true);
        return result;
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Map<String, Object> answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> switch (m.getName()) {
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            case "toString" -> type.getSimpleName();
            default -> answers.containsKey(m.getName()) ? answers.get(m.getName())
                    : ProxyDefaults.defaultValue(m.getReturnType());
        });
    }

    private static CampaignFleetAPI fleet(boolean inHyper, float x) {
        return proxy(CampaignFleetAPI.class, Map.of("isInHyperspace", inHyper,
                "isInHyperspaceTransition", false,
                "getLocation", new Vector2f(x, 0), "getLocationInHyperspace", new Vector2f(x, 0)));
    }

    /** A quiet, unclaimed misc-theme system with no jump point (so no fleet route is added). */
    private static StarSystemAPI system(String id) {
        SectorEntityToken center = proxy(SectorEntityToken.class, Map.of("getLocation", new Vector2f()));
        Map<String, Object> answers = new HashMap<>();
        answers.put("getId", id);
        answers.put("getLocation", new Vector2f(50f, 0f));
        answers.put("getDaysSinceLastPlayerVisit", 1000f);
        answers.put("getTags", List.of(Tags.THEME_MISC));
        answers.put("getFleets", List.of());
        answers.put("getJumpPoints", List.of());
        answers.put("getCenter", center);
        answers.put("getNameWithLowercaseType", "Test star system");
        answers.put("getName", id);
        return proxy(StarSystemAPI.class, answers);
    }

    /** Records which anchors the fork's wrapper asks the native body to roll around. */
    private final class Anchors extends NearbyEventsEvent {
        final List<String> anchors = new ArrayList<>();
        CampaignFleetAPI guestAnchor;
        void roll() { maybeSpawnDistressCall(); }
        @Override public StarSystemAPI coopTrySpawnDistressCallNear(CampaignFleetAPI anchor, boolean forGuest) {
            anchors.add(forGuest ? "guest" : "host");
            if (forGuest) guestAnchor = anchor;
            return null;
        }
    }
}
