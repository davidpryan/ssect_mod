package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import coop.colony.CoopExpeditionWarningSync;
import coop.config.CoopOptionsPolicy;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #93 through the replicator: the host sends the distress calls it rolled around the guest with the
 * world news, and the guest shows each one once.
 */
class CoopCampaignReplicatorDistressCallsTest {

    private final AtomicLong now = new AtomicLong(10_000L);
    private final AtomicReference<String> hostRecord = new AtomicReference<>("sys_a@10");
    private final List<String> shown = new ArrayList<>();
    private final Set<String> seen = new LinkedHashSet<>();

    @BeforeEach
    void setUp() {
        Global.setSettings(ApiProxies.whiteSettings());
        IntelManagerAPI intel = (IntelManagerAPI) Proxy.newProxyInstance(IntelManagerAPI.class.getClassLoader(),
                new Class<?>[]{IntelManagerAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        Global.setSector((SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getIntelManager" -> intel;
                    case "getAllLocations" -> List.of();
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

    private CoopGuestDistressCalls.World world() {
        return new CoopGuestDistressCalls.World() {
            @Override public Set<String> seen() { return new LinkedHashSet<>(seen); }
            @Override public void setSeen(Set<String> ids) { seen.clear(); seen.addAll(ids); }
            @Override public float ageDays(long timestamp) { return 0f; }
            @Override public boolean show(String systemId) { shown.add(systemId); return true; }
        };
    }

    private CoopCampaignReplicator host(RecordingNetService service) {
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.setWorldNewsSources(List::of, List::of);
        replicator.setCrisisMeterSource(() -> "");
        replicator.setFleetTalkSource(java.util.Map::of);
        replicator.setDistressCallSeams(hostRecord::get, sector -> world());
        return replicator;
    }

    private void tick(CoopCampaignReplicator replicator, long advanceMillis) {
        replicator.tickExpeditionWarnings();
        now.addAndGet(advanceMillis);
    }

    private static List<CoopMessages.Message> warnings(RecordingNetService service) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.EXPEDITION_WARNING) out.add(message);
        }
        return out;
    }

    @Test
    void theHostSendsTheGuestsCallsAndAgainOnlyOnAChange() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        List<CoopMessages.Message> sent = warnings(service);
        assertEquals(1, sent.size());
        assertEquals("sys_a@10", CoopMessages.optionalPayloadString(sent.get(0), "distressCalls", ""));

        hostRecord.set("sys_a@10,sys_b@20");
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        hostRecord.set(null); // a read that fails keeps the last record
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        sent = warnings(service);
        assertEquals(2, sent.size());
        assertEquals("sys_a@10,sys_b@20", CoopMessages.optionalPayloadString(sent.get(1), "distressCalls", ""));
    }

    @Test
    void theGuestShowsEachCallOnceAndSendsNothingBack() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.setDistressCallSeams(() -> "", sector -> world());

        replicator.handle(message(1L, "sys_a@10"));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        replicator.handle(message(2L, "sys_a@10"));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);

        assertEquals(List.of("sys_a"), shown);
        assertEquals(Set.of("sys_a@10"), seen);
        assertTrue(service.sent.isEmpty());
    }

    @Test
    void aMessageFromAnOlderHostReadsAsNoCalls() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.handle(message(1L, "sys_a@10"));
        assertEquals("sys_a@10", replicator.desiredDistressCalls());
        replicator.handle(new CoopMessages.Message(CoopMessages.Type.EXPEDITION_WARNING, "session-a", 2L, 0L,
                "{\"warnings\":\"\"}"));
        assertEquals("", replicator.desiredDistressCalls());
    }

    private static CoopMessages.Message message(long seq, String calls) {
        return CoopMessages.expeditionWarning("session-a", seq, 0L, "", "", "", "", "", calls);
    }
}
