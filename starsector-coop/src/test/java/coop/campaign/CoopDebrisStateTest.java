package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.terrain.DebrisFieldTerrainPlugin;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.ApiProxies;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #17: a debris field salvaged on one game is thinned on the other too. */
class CoopDebrisStateTest {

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
    void eachSalvageIsReportedOnceAndDecayIsNot() {
        DebrisFieldTerrainPlugin plugin = field("debris-1", 1f);
        FakeExploreWorld.Thing thing = world.find(world.system, "debris-1");
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), clock::get);
        tick(replicator);

        plugin.params.density = 0.9f;
        tick(replicator);
        assertTrue(debrisStates(service).isEmpty(), "decay changes no seed");

        plugin.params.density = 0.6f;
        thing.memory.put(MemFlags.SALVAGE_SEED, 2L);
        tick(replicator);
        tick(replicator);
        plugin.params.density = 0.3f;
        thing.memory.put(MemFlags.SALVAGE_SEED, 3L);
        tick(replicator);

        assertEquals(List.of("0.600", "0.300"), debrisStates(service));
    }

    @Test
    void thePartnersSalvageThinsThisCopyMinWinsAndTheEchoIsInert() {
        DebrisFieldTerrainPlugin plugin = field("debris-1", 1f);
        FakeExploreWorld.Thing thing = world.find(world.system, "debris-1");
        thing.memory.put(MemFlags.SALVAGE_SPECIAL_DATA, "a special");
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), clock::get);
        tick(replicator);

        replicator.handle(debrisMessage("debris-1", "0.600"));
        assertEquals(0.6f, plugin.params.density, 1e-6);
        assertTrue(plugin.isScavenged());
        assertFalse(thing.memory.containsKey(MemFlags.SALVAGE_SPECIAL_DATA), "the special is not found twice");
        assertEquals(List.of("0.600"), debrisStates(service), "the host rebroadcasts once");

        plugin.params.density = 0.2f;
        replicator.handle(debrisMessage("debris-1", "0.500"));
        assertEquals(0.2f, plugin.params.density, 1e-6, "a field is never refilled");

        replicator.handle(debrisMessage("debris-1", "0.500"));
        tick(replicator);
        assertEquals(List.of("0.600", "0.500"), debrisStates(service));
    }

    @Test
    void anIdThatIsNotADebrisFieldHereIsIgnored() {
        FakeExploreWorld.Thing probe = world.addCustom(world.system, "probe-1", "derelict_probe");
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), clock::get);

        replicator.handle(debrisMessage("probe-1", "0.100"));
        replicator.handle(debrisMessage("no-such-field", "0.100"));

        assertTrue(probe.memory.isEmpty());
    }

    private DebrisFieldTerrainPlugin field(String id, float density) {
        DebrisFieldTerrainPlugin plugin = new DebrisFieldTerrainPlugin();
        plugin.params = new DebrisFieldTerrainPlugin.DebrisFieldParams(200f, density, 30f, 15f);
        FakeExploreWorld.Thing thing = world.addTerrain(world.system, id, plugin);
        thing.tags.add(Tags.DEBRIS_FIELD);
        thing.memory.put(MemFlags.SALVAGE_SEED, 1L);
        return plugin;
    }

    private void tick(CoopCampaignReplicator replicator) {
        clock.addAndGet(CoopCampaignReplicator.SALVAGE_SCAN_INTERVAL_MILLIS);
        replicator.tickWorldDeltas();
    }

    private static CoopMessages.Message debrisMessage(String id, String density) {
        return CoopMessages.worldDelta("session-a", 1L, 0L, id, "DEBRIS_STATE", false, density, "other-player");
    }

    private static List<String> debrisStates(RecordingNetService service) {
        List<String> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.WORLD_DELTA
                    && "DEBRIS_STATE".equals(CoopMessages.requiredPayloadString(message, "kind"))) {
                out.add(CoopMessages.requiredPayloadString(message, "newStateJson"));
            }
        }
        return out;
    }
}
