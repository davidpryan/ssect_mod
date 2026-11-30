package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.impl.campaign.ids.Entities;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** #15: cargo pods in hyperspace are taken (or decay) on one game and must go on the other too. */
class CoopHyperspacePodConsumeTest {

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
    void aReplicatedPodTakenInHyperspaceIsReportedUnderItsCoopId() {
        FakeExploreWorld.Thing pod = world.addCustom(world.hyperspace, "engine-7", Entities.CARGO_PODS);
        pod.memory.put(CoopWorldEntitySpawn.COOP_ENTITY_TAG, "host-player:engine-3");
        world.putPlayerIn(world.hyperspace);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), clock::get);

        tick(replicator);
        assertTrue(consumes(service).isEmpty(), "the first pass only seeds the baseline");

        world.hyperspace.things.remove(pod);
        tick(replicator);

        assertEquals(List.of("host-player:engine-3"), consumes(service));
    }

    @Test
    void hyperspaceEntitiesWithoutACoopIdAreNeverReported() {
        FakeExploreWorld.Thing localPod = world.addCustom(world.hyperspace, "engine-9", Entities.CARGO_PODS);
        FakeExploreWorld.Thing wreck = world.addCustom(world.hyperspace, "engine-10", Entities.WRECK);
        wreck.memory.put(CoopWorldEntitySpawn.COOP_ENTITY_TAG, "not-a-pod");
        world.putPlayerIn(world.hyperspace);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), clock::get);

        tick(replicator);
        world.hyperspace.things.remove(localPod);
        world.hyperspace.things.remove(wreck);
        tick(replicator);

        assertTrue(consumes(service).isEmpty(), "runtime engine ids differ per game: " + consumes(service));
        assertNull(CoopCampaignReplicator.hyperspaceConsumeKey(localPod.token()));
    }

    @Test
    void jumpingIntoHyperspaceSeedsSilentlyAndTheSystemWatcherIsUnchanged() {
        FakeExploreWorld.Thing derelict = world.addCustom(world.system, "derelict-1", "derelict_probe");
        FakeExploreWorld.Thing pod = world.addCustom(world.hyperspace, "engine-7", Entities.CARGO_PODS);
        pod.memory.put(CoopWorldEntitySpawn.COOP_ENTITY_TAG, "guest-player:engine-1");
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), clock::get);

        tick(replicator);
        world.system.things.remove(derelict);
        tick(replicator);
        assertEquals(List.of("derelict-1"), consumes(service), "system salvage still keys on the engine id");

        world.putPlayerIn(world.hyperspace);
        tick(replicator);
        assertEquals(List.of("derelict-1"), consumes(service), "entering hyperspace reports nothing");

        world.putPlayerIn(world.system);
        tick(replicator);
        assertEquals(List.of("derelict-1"), consumes(service), "leaving it reports nothing either");
    }

    private void tick(CoopCampaignReplicator replicator) {
        clock.addAndGet(CoopCampaignReplicator.SALVAGE_SCAN_INTERVAL_MILLIS);
        replicator.tickWorldDeltas();
    }

    private static List<String> consumes(RecordingNetService service) {
        List<String> ids = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.WORLD_DELTA
                    && "CONSUME".equals(CoopMessages.requiredPayloadString(message, "kind"))) {
                ids.add(CoopMessages.requiredPayloadString(message, "entityId"));
            }
        }
        return ids;
    }
}
