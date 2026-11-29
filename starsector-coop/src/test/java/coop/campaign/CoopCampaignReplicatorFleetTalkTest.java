package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import coop.colony.CoopExpeditionWarningSync;
import coop.config.CoopOptionsPolicy;
import coop.fleet.CoopFleetTalk;
import coop.fleet.CoopMirrorTags;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.ApiProxies;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * NPC fleet conversations through the replicator: the host sends its talking fleets with the world
 * news, the guest's mirrors pick the flags up, and the guest's own outcome goes back as a
 * {@code WORLD_DELTA(FLEET_TALK)} the host runs on its real fleet.
 */
class CoopCampaignReplicatorFleetTalkTest {

    private final AtomicLong now = new AtomicLong(10_000L);
    private final AtomicReference<Map<String, String>> hostTalk =
            new AtomicReference<>(Map.of("fleet_scav", "S"));
    private final List<CampaignFleetAPI> fleets = new ArrayList<>();
    private final Map<String, CampaignFleetAPI> byId = new HashMap<>();

    @BeforeEach
    void setUp() {
        Global.setSettings(ApiProxies.whiteSettings());
        IntelManagerAPI intel = (IntelManagerAPI) Proxy.newProxyInstance(IntelManagerAPI.class.getClassLoader(),
                new Class<?>[]{IntelManagerAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        LocationAPI location = (LocationAPI) Proxy.newProxyInstance(LocationAPI.class.getClassLoader(),
                new Class<?>[]{LocationAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getFleets" -> new ArrayList<>(fleets);
                    case "getId" -> "loc-1";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        Global.setSector((SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getIntelManager" -> intel;
                    case "getAllLocations" -> List.of(location);
                    case "getEntityById" -> byId.get((String) a[0]);
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                }));
        CoopOptionsPolicy.install(new CoopOptionsPolicy(() -> true, HashMap::new));
    }

    @AfterEach
    void tearDown() {
        Global.setSector(null);
        CoopOptionsPolicy.uninstall();
    }

    private CoopCampaignReplicator host(RecordingNetService service) {
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.setWorldNewsSources(List::of, List::of);
        replicator.setCrisisMeterSource(() -> "");
        replicator.setFleetTalkSource(hostTalk::get);
        return replicator;
    }

    private void tick(CoopCampaignReplicator replicator, long advanceMillis) {
        replicator.tickExpeditionWarnings();
        now.addAndGet(advanceMillis);
    }

    private static List<CoopMessages.Message> ofType(RecordingNetService service, CoopMessages.Type type) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == type) {
                out.add(message);
            }
        }
        return out;
    }

    // ---- Host ---------------------------------------------------------------------------------

    @Test
    void theHostSendsItsTalkingFleetsAndAgainOnlyOnAChange() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        List<CoopMessages.Message> sent = ofType(service, CoopMessages.Type.EXPEDITION_WARNING);
        assertEquals(1, sent.size());
        assertEquals(Map.of("fleet_scav", "S"), CoopFleetTalk.decodeSet(
                CoopMessages.optionalPayloadString(sent.get(0), "fleetTalk", "")));

        hostTalk.set(Map.of("fleet_scav", "S", "fleet_ne", "D"));
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        hostTalk.set(null); // a read that fails keeps the last set
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        sent = ofType(service, CoopMessages.Type.EXPEDITION_WARNING);
        assertEquals(2, sent.size());
        assertEquals(Map.of("fleet_scav", "S", "fleet_ne", "D"), CoopFleetTalk.decodeSet(
                CoopMessages.optionalPayloadString(sent.get(1), "fleetTalk", "")));
    }

    @Test
    void theHostRunsTheGuestsOutcomeOnItsRealFleetOnce() {
        Map<String, Object> memory = new HashMap<>();
        memory.put("$distress", true);
        CampaignFleetAPI real = fleet("fleet_ne", memory);
        byId.put("fleet_ne", real);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        replicator.handle(CoopMessages.worldDelta("session-a", 1L, 0L, "fleet_ne", "FLEET_TALK", false,
                CoopFleetTalk.UNDISTRESS, "guest"));

        assertFalse(memory.containsKey("$distress"), "the host's ship stops asking for help");
        assertEquals(1, ofType(service, CoopMessages.Type.WORLD_DELTA).size(), "the usual echo");
    }

    @Test
    void theHostNeverRunsAnOutcomeOnAMirror() {
        Map<String, Object> memory = new HashMap<>();
        memory.put("$distress", true);
        memory.put(CoopMirrorTags.NPC_MIRROR_TAG, "guest:fleet_x");
        byId.put("fleet_x", fleet("fleet_x", memory));
        CoopCampaignReplicator replicator = host(new RecordingNetService(CoopConnectionRole.HOST));

        replicator.handle(CoopMessages.worldDelta("session-a", 1L, 0L, "fleet_x", "FLEET_TALK", false,
                CoopFleetTalk.UNDISTRESS, "guest"));

        assertTrue(memory.containsKey("$distress"));
    }

    // ---- Guest --------------------------------------------------------------------------------

    @Test
    void theGuestsMirrorPicksUpTheFlagAndItsOwnOutcomeGoesToTheHost() {
        Map<String, Object> scav = mirrorMemory("fleet_scav");
        Map<String, Object> responder = mirrorMemory("fleet_resp");
        fleets.add(fleet("mirror_1", scav));
        fleets.add(fleet("mirror_2", responder));
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);

        replicator.handle(message(1L, Map.of("fleet_scav", "S", "fleet_resp", "R")));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);

        assertEquals(true, scav.get("$isScavenger"), "it buys salvage and sells topography data");
        assertEquals(true, responder.get("$distressResponse"), "it offers the help it came for");
        assertTrue(service.sent.isEmpty());

        responder.remove("$distressResponse"); // the guest took the help in its own dialog
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);

        List<CoopMessages.Message> deltas = ofType(service, CoopMessages.Type.WORLD_DELTA);
        assertEquals(1, deltas.size());
        assertEquals("FLEET_TALK", CoopMessages.requiredPayloadString(deltas.get(0), "kind"));
        assertEquals("fleet_resp", CoopMessages.requiredPayloadString(deltas.get(0), "entityId"));
        assertEquals(CoopFleetTalk.UNRESPOND, CoopMessages.requiredPayloadString(deltas.get(0), "newStateJson"));
        assertFalse(responder.containsKey("$distressResponse"), "the host still says R; the guest's answer stands");
    }

    @Test
    void aMessageFromAnOlderHostReadsAsNoTalkingFleetsAndAMalformedSetKeepsTheLast() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.handle(message(1L, Map.of("fleet_scav", "S")));
        assertEquals(Map.of("fleet_scav", "S"), replicator.desiredFleetTalk());

        replicator.handle(new CoopMessages.Message(CoopMessages.Type.EXPEDITION_WARNING, "session-a", 2L, 0L,
                "{\"warnings\":\"\",\"fleetTalk\":\"broken\"}"));
        assertEquals(Map.of("fleet_scav", "S"), replicator.desiredFleetTalk());

        replicator.handle(new CoopMessages.Message(CoopMessages.Type.EXPEDITION_WARNING, "session-a", 3L, 0L,
                "{\"warnings\":\"\"}"));
        assertTrue(replicator.desiredFleetTalk().isEmpty());
    }

    private static CoopMessages.Message message(long seq, Map<String, String> talk) {
        return CoopMessages.expeditionWarning("session-a", seq, 0L, "", "", "", "",
                CoopFleetTalk.encodeSet(talk));
    }

    private static Map<String, Object> mirrorMemory(String hostFleetId) {
        Map<String, Object> memory = new HashMap<>();
        memory.put(CoopMirrorTags.NPC_MIRROR_TAG, hostFleetId);
        return memory;
    }

    private static CampaignFleetAPI fleet(String id, Map<String, Object> values) {
        MemoryAPI memory = ApiProxies.memory(values);
        return (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getId" -> id;
                    case "getMemoryWithoutUpdate", "getMemory" -> memory;
                    case "toString" -> "Fleet[" + id + "]";
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }
}
