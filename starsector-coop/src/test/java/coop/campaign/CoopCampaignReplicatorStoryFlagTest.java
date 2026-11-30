package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import coop.campaign.CoopStoryOutcomes.Change;
import coop.campaign.CoopStoryOutcomes.Scope;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #81 wiring: what the replicator does with a {@code WORLD_DELTA(STORY_FLAG)} off the wire. The
 * decisions are {@link CoopStoryOutcomeSync}'s and are tested there.
 */
class CoopCampaignReplicatorStoryFlagTest {

    private final Map<String, Object> sectorMemory = new HashMap<>();
    private final Map<String, Object> playerMemory = new HashMap<>();

    @AfterEach
    void clearGlobalSector() {
        Global.setSector(null);
    }

    @Test
    void theGuestWritesTheHostsOutcomeAndDoesNotRebroadcast() {
        Global.setSector(sector());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(
                service, activeGuestSession(), () -> 1_000_000L);

        replicator.handle(story(new Change(Scope.PLAYER, "$isLeagueMember", "-", "b:true", 0f),
                "host-player"));

        assertEquals(Boolean.TRUE, playerMemory.get("$isLeagueMember"));
        assertTrue(service.sent.isEmpty());
    }

    @Test
    void theHostTakesAGuestChangeAndRebroadcastsIt() {
        Global.setSector(sector());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(
                service, activeHostSession(), () -> 1_000_000L);

        replicator.handle(story(new Change(Scope.GLOBAL, "$sdtu_completed", "-", "b:true", 0f),
                "guest-player"));

        assertEquals(Boolean.TRUE, sectorMemory.get("$sdtu_completed"));
        assertEquals(1, service.sent.size());
        assertEquals("STORY_FLAG", CoopMessages.requiredPayloadString(service.sent.get(0), "kind"));

        replicator.handle(story(new Change(Scope.GLOBAL, "$sdtu_completed", "-", "b:true", 0f),
                "guest-player"));
        assertEquals(1, service.sent.size(), "a duplicate is not sent again");
    }

    @Test
    void theHostKeepsItsValueAndAnswersAStaleGuestChange() {
        sectorMemory.put("$jethroName", "Jethro");
        Global.setSector(sector());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(
                service, activeHostSession(), () -> 1_000_000L);

        replicator.handle(story(new Change(Scope.GLOBAL, "$jethroName", "-", "s:Jeff", 0f),
                "guest-player"));

        assertEquals("Jethro", sectorMemory.get("$jethroName"));
        assertEquals(1, service.sent.size(), "the host's answer");
        Change answer = Change.decode(
                CoopMessages.requiredPayloadString(service.sent.get(0), "entityId"),
                CoopMessages.requiredPayloadString(service.sent.get(0), "newStateJson"));
        assertEquals("s:Jethro", answer.next());
    }

    @Test
    void theHostRefusesAKeyThatIsNotAStoryOutcome() {
        Global.setSector(sector());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(
                service, activeHostSession(), () -> 1_000_000L);

        replicator.handle(story(new Change(Scope.GLOBAL, "$coopIsGuest", "-", "b:true", 0f),
                "guest-player"));

        assertFalse(sectorMemory.containsKey("$coopIsGuest"));
        assertTrue(service.sent.isEmpty());
    }

    @Test
    void noStoryChangeIsSentIntoADeadLinkAndItGoesOutOnceTheLinkIsBack() {
        // #20: a change polled during a reconnect grace was burned into a dead link.
        playerMemory.put("$kantaProtection", false);
        Global.setSector(sector());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        long[] clock = {1_000_000L};
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(
                service, activeGuestSession(), () -> clock[0]);
        replicator.tickWorldDeltas();
        service.sent.clear();

        service.connected = false;
        playerMemory.put("$kantaProtection", true);
        for (int i = 0; i < 5; i++) {
            clock[0] += CoopStoryOutcomeSync.POLL_INTERVAL_MILLIS;
            replicator.tickWorldDeltas();
        }
        assertTrue(storyDeltas(service).isEmpty(), "nothing is sent while the link is down");

        service.connected = true;
        clock[0] += CoopStoryOutcomeSync.POLL_INTERVAL_MILLIS;
        replicator.tickWorldDeltas();
        java.util.List<Change> sent = storyDeltas(service);
        assertEquals(java.util.List.of(new Change(Scope.PLAYER, "$kantaProtection", "b:false", "b:true", 0f)),
                sent);
    }

    private static java.util.List<Change> storyDeltas(RecordingNetService service) {
        java.util.List<Change> out = new java.util.ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if ("STORY_FLAG".equals(CoopMessages.optionalPayloadString(message, "kind", ""))) {
                out.add(Change.decode(CoopMessages.requiredPayloadString(message, "entityId"),
                        CoopMessages.requiredPayloadString(message, "newStateJson")));
            }
        }
        return out;
    }

    private static CoopMessages.Message story(Change change, String actingPlayerId) {
        return CoopMessages.worldDelta("session-a", 1L, 0L, change.entityId(), "STORY_FLAG", false,
                change.payload(), actingPlayerId);
    }

    private static MemoryAPI memory(Map<String, Object> values) {
        return (MemoryAPI) Proxy.newProxyInstance(
                MemoryAPI.class.getClassLoader(),
                new Class<?>[]{MemoryAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "set" -> {
                        values.put((String) args[0], args[1]);
                        yield null;
                    }
                    case "unset" -> {
                        values.remove((String) args[0]);
                        yield null;
                    }
                    case "get" -> values.get((String) args[0]);
                    case "getKeys" -> values.keySet();
                    case "contains" -> values.containsKey((String) args[0]);
                    case "getBoolean" -> Boolean.TRUE.equals(values.get((String) args[0]));
                    case "toString" -> "Memory";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }

    private SectorAPI sector() {
        MemoryAPI global = memory(sectorMemory);
        MemoryAPI player = memory(playerMemory);
        return (SectorAPI) Proxy.newProxyInstance(
                SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMemoryWithoutUpdate", "getMemory" -> global;
                    case "getPlayerMemoryWithoutUpdate" -> player;
                    case "getPersistentData" -> new HashMap<String, Object>();
                    case "toString" -> "Sector";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> defaultValue(method.getReturnType());
                });
    }
}
