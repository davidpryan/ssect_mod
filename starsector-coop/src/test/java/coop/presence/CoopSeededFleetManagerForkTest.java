package coop.presence;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.impl.campaign.fleets.SeededFleetManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The forked {@code SeededFleetManager} (the base of {@code RemnantSeededFleetManager}): a Remnant
 * system's seeded patrols exist for whichever player is near it, and are only despawned once both
 * players are far away. With no presence entity it behaves exactly as vanilla.
 *
 * <p>The fork is on the test classpath ahead of {@code starfarer.api.jar}, as it is ahead of it in
 * the game, so {@link SeededFleetManager} here is the forked class.
 */
class CoopSeededFleetManagerForkTest {

    /** Vanilla's {@code unitsPerLightYear}. */
    private static final float UNITS_PER_LY = 2000f;

    private Vector2f hostAt;
    private Vector2f guestAt;
    private final List<String> despawned = new ArrayList<>();

    /** A Remnant-style manager: 1 LY inflate range, fleets placed at the system. */
    private final class Manager extends SeededFleetManager {
        int spawned;

        Manager(StarSystemAPI system, int seeds) {
            super(system, 1f);
            for (int i = 0; i < seeds; i++) {
                addSeed(i);
            }
        }

        @Override
        protected CampaignFleetAPI spawnFleet(long seed) {
            spawned++;
            return fleet("seeded-" + seed, system.getLocation());
        }

        int live() {
            int n = 0;
            for (SeededFleet f : fleets) {
                if (f.fleet != null) {
                    n++;
                }
            }
            return n;
        }
    }

    @BeforeEach
    void setUp() throws Exception {
        resetVersionVerdict();
        CoopPresenceRegistry.clear();
        hostAt = new Vector2f();
        guestAt = new Vector2f();
        despawned.clear();
        Global.setSettings(settings());
        Global.setSector(sector());
    }

    @AfterEach
    void tearDown() throws Exception {
        CoopPresenceRegistry.clear();
        resetVersionVerdict();
        Global.setSector(null);
        Global.setSettings(null);
    }

    @Test
    void withNoGuestTheSystemFollowsTheHostAlone() {
        Manager manager = new Manager(system(new Vector2f(0f, 0f)), 4);
        hostAt.set(10 * UNITS_PER_LY, 0f);

        manager.advance(0.1f);
        assertEquals(0, manager.spawned, "host 10 LY out: vanilla spawns nothing");

        hostAt.set(0f, 0f);
        manager.advance(0.1f);
        assertEquals(4, manager.live(), "host in the system: every seed is out");
    }

    @Test
    void aGuestAloneInTheSystemMeetsItsPatrols() {
        Manager manager = new Manager(system(new Vector2f(0f, 0f)), 4);
        hostAt.set(10 * UNITS_PER_LY, 0f);
        guestAt.set(0f, 0f);
        CoopPresenceRegistry.set(presence());

        manager.advance(0.1f);

        assertEquals(4, manager.live(), "the guest is in the system, so its patrols exist");
    }

    @Test
    void theHostLeavingDoesNotDespawnPatrolsBesideTheGuest() {
        Manager manager = new Manager(system(new Vector2f(0f, 0f)), 3);
        CoopPresenceRegistry.set(presence());
        manager.advance(0.1f);
        assertEquals(3, manager.live());

        hostAt.set(20 * UNITS_PER_LY, 0f);
        manager.advance(0.1f);

        assertEquals(3, manager.live(), "the guest is still there");
        assertTrue(despawned.isEmpty(), "nothing was despawned: " + despawned);
    }

    @Test
    void patrolsGoOnceBothPlayersAreFarAway() {
        Manager manager = new Manager(system(new Vector2f(0f, 0f)), 3);
        CoopPresenceRegistry.set(presence());
        manager.advance(0.1f);

        hostAt.set(20 * UNITS_PER_LY, 0f);
        guestAt.set(-20 * UNITS_PER_LY, 0f);
        manager.advance(0.1f);

        assertEquals(0, manager.live());
        assertEquals(3, despawned.size());
    }

    @Test
    void aWrongGameVersionLeavesVanillaBehaviour() throws Exception {
        Global.setSettings(settings("0.97a-RC11"));
        Manager manager = new Manager(system(new Vector2f(0f, 0f)), 2);
        hostAt.set(10 * UNITS_PER_LY, 0f);
        CoopPresenceRegistry.set(presence());

        manager.advance(0.1f);

        assertEquals(0, manager.spawned, "the presence term is off on an unpinned build");
    }

    // ---- fakes ---------------------------------------------------------------------------------

    private static void resetVersionVerdict() throws Exception {
        Field verdict = CoopPresenceRegistry.class.getDeclaredField("versionOk");
        verdict.setAccessible(true);
        verdict.set(null, null);
    }

    private static SettingsAPI settings() {
        return settings(CoopPresenceRegistry.PINNED_VERSION);
    }

    private static SettingsAPI settings(String version) {
        return (SettingsAPI) Proxy.newProxyInstance(SettingsAPI.class.getClassLoader(),
                new Class<?>[]{SettingsAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getFloat" -> "unitsPerLightYear".equals(args[0]) ? UNITS_PER_LY : 0f;
                    case "getVersionString" -> version;
                    case "isDevMode" -> false;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private SectorAPI sector() {
        CampaignFleetAPI player = fleet("host", null);
        return (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getPlayerFleet" -> player;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static StarSystemAPI system(Vector2f location) {
        return (StarSystemAPI) Proxy.newProxyInstance(StarSystemAPI.class.getClassLoader(),
                new Class<?>[]{StarSystemAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLocation" -> location;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private SectorEntityToken presence() {
        return (SectorEntityToken) Proxy.newProxyInstance(SectorEntityToken.class.getClassLoader(),
                new Class<?>[]{SectorEntityToken.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLocationInHyperspace" -> guestAt;
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    /** A fleet at {@code at}; {@code null} means the host's own fleet, which reads {@link #hostAt}. */
    private CampaignFleetAPI fleet(String name, Vector2f at) {
        return (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getLocationInHyperspace" -> at == null ? hostAt : at;
                    case "getFleetPoints" -> 10;
                    case "getName" -> name;
                    case "despawn" -> {
                        despawned.add(name);
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }
}
