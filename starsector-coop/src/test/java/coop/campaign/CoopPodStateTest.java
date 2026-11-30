package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CargoAPI;
import com.fs.starfarer.api.campaign.CargoStackAPI;
import com.fs.starfarer.api.impl.campaign.ids.Entities;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.ApiProxies;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #16: a pod that stays after a partial take, an addition or a stabilization. */
class CoopPodStateTest {

    private final FakeExploreWorld world = new FakeExploreWorld();
    private final AtomicLong clock = new AtomicLong(1_000_000L);

    @BeforeEach
    void install() {
        Global.setSettings(ApiProxies.whiteSettings());
        Global.setSector(world.sector());
    }

    @AfterEach
    void clear() {
        Global.setSector(null);
    }

    @Test
    void theCodecRoundTripsAndIsStable() {
        Map<String, Integer> contents = new LinkedHashMap<>();
        contents.put("WEAPON:lightmg", 2);
        contents.put("COMMODITY:metals", 100);
        CoopPodState state = new CoopPodState(contents, true, 400);
        assertEquals(state, CoopPodState.decode(state.encode()));
        Map<String, Integer> reversed = new LinkedHashMap<>();
        reversed.put("COMMODITY:metals", 100);
        reversed.put("WEAPON:lightmg", 2);
        assertEquals(state.encode(), new CoopPodState(reversed, true, 400).encode());
        assertEquals(new CoopPodState(Map.of(), false, 0), CoopPodState.decode("0|0|0"));
    }

    @Test
    void aPartialTakeIsReportedOnceAndAFirstSightingIsNot() {
        Map<String, Float> cargo = podWith("host-player:p1", Map.of("metals", 100f, "heavy_machinery", 10f));
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), clock::get);

        tick(replicator);
        tick(replicator);
        assertTrue(podStates(service).isEmpty(), "seeing a pod is not a change");

        cargo.remove("heavy_machinery");
        tick(replicator);
        tick(replicator);

        assertEquals(List.of(new CoopPodState(Map.of("COMMODITY:metals", 100), false, 0).encode()),
                podStates(service));
    }

    @Test
    void thePartnersStateReplacesThisCopyAndTheEchoIsInert() {
        Map<String, Float> cargo = podWith("guest-player:p2", Map.of("metals", 100f, "heavy_machinery", 10f));
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), clock::get);
        tick(replicator);

        String state = new CoopPodState(Map.of("COMMODITY:metals", 60, "COMMODITY:food", 5), false, 0).encode();
        replicator.handle(podMessage("guest-player:p2", state));

        assertEquals(Map.of("metals", 60f, "food", 5f), cargo);
        assertEquals(List.of(state), podStates(service), "the host rebroadcasts the guest's change once");

        tick(replicator);
        tick(replicator);
        assertEquals(List.of(state), podStates(service), "this game's next scans do not report it back");
    }

    @Test
    void aPartialTakeInHyperspaceIsReportedToo() {
        FakeExploreWorld.Thing pod = world.addCustom(world.hyperspace, "engine-5", Entities.CARGO_PODS);
        pod.memory.put(CoopWorldEntitySpawn.COOP_ENTITY_TAG, "host-player:p5");
        Map<String, Float> commodities = new LinkedHashMap<>(Map.of("fuel", 50f));
        CargoAPI cargo = cargo(commodities);
        pod.extra = m -> m.getName().equals("getCargo") ? cargo : FakeExploreWorld.NO_ANSWER;
        world.putPlayerIn(world.hyperspace);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), clock::get);
        tick(replicator);

        commodities.put("fuel", 20f);
        tick(replicator);

        assertEquals(List.of(new CoopPodState(Map.of("COMMODITY:fuel", 20), false, 0).encode()),
                podStates(service));
    }

    @Test
    void stabilizingIsCarried() {
        podWith("host-player:p3", Map.of("metals", 10f));
        FakeExploreWorld.Thing pod = world.find(world.system, "engine-1");
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), clock::get);
        tick(replicator);

        pod.memory.put(CoopCampaignReplicator.POD_STABILIZED, true);
        tick(replicator);
        assertEquals(List.of(new CoopPodState(Map.of("COMMODITY:metals", 10), true, 0).encode()),
                podStates(service));

        replicator.handle(podMessage("host-player:p3",
                new CoopPodState(Map.of("COMMODITY:metals", 10), false, 0).encode()));
        assertTrue(!pod.memory.containsKey(CoopCampaignReplicator.POD_STABILIZED), "destabilized by the partner");
    }

    @Test
    void anIdThatIsNotACargoPodHereIsIgnored() {
        FakeExploreWorld.Thing probe = world.addCustom(world.system, "probe-1", "derelict_probe");
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), clock::get);

        replicator.handle(podMessage("probe-1", new CoopPodState(Map.of("COMMODITY:metals", 1), true, 0).encode()));

        assertTrue(probe.memory.isEmpty());
    }

    private Map<String, Float> podWith(String coopId, Map<String, Float> initial) {
        FakeExploreWorld.Thing pod = world.addCustom(world.system, "engine-1", Entities.CARGO_PODS);
        pod.memory.put(CoopWorldEntitySpawn.COOP_ENTITY_TAG, coopId);
        Map<String, Float> commodities = new LinkedHashMap<>(initial);
        CargoAPI cargo = cargo(commodities);
        pod.extra = m -> m.getName().equals("getCargo") ? cargo : FakeExploreWorld.NO_ANSWER;
        return commodities;
    }

    private static CargoAPI cargo(Map<String, Float> commodities) {
        return (CargoAPI) Proxy.newProxyInstance(CargoAPI.class.getClassLoader(), new Class<?>[]{CargoAPI.class},
                (p, m, a) -> switch (m.getName()) {
                    case "getStacksCopy" -> {
                        List<CargoStackAPI> stacks = new ArrayList<>();
                        for (Map.Entry<String, Float> e : commodities.entrySet()) {
                            stacks.add(stack(e.getKey(), e.getValue()));
                        }
                        yield stacks;
                    }
                    case "removeStack" -> {
                        commodities.remove(((CargoStackAPI) a[0]).getCommodityId());
                        yield null;
                    }
                    case "addCommodity" -> {
                        commodities.merge((String) a[0], (Float) a[1], Float::sum);
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    private static CargoStackAPI stack(String id, float size) {
        return (CargoStackAPI) Proxy.newProxyInstance(CargoStackAPI.class.getClassLoader(),
                new Class<?>[]{CargoStackAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "isCommodityStack" -> true;
                    case "getCommodityId" -> id;
                    case "getSize" -> size;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    private void tick(CoopCampaignReplicator replicator) {
        clock.addAndGet(CoopCampaignReplicator.SALVAGE_SCAN_INTERVAL_MILLIS);
        replicator.tickWorldDeltas();
    }

    private static CoopMessages.Message podMessage(String id, String state) {
        return CoopMessages.worldDelta("session-a", 1L, 0L, id, "POD_STATE", false, state, "other-player");
    }

    private static List<String> podStates(RecordingNetService service) {
        List<String> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.WORLD_DELTA
                    && "POD_STATE".equals(CoopMessages.requiredPayloadString(message, "kind"))) {
                out.add(CoopMessages.requiredPayloadString(message, "newStateJson"));
            }
        }
        return out;
    }
}
