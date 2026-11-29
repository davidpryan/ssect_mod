package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import coop.colony.CoopCrisisMeter;
import coop.colony.CoopCrisisMeterIntel;
import coop.colony.CoopCrisisMeterSync;
import coop.colony.CoopExpeditionWarningSync;
import coop.config.CoopOptionsPolicy;
import coop.config.CoopOptionsRegistry;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track, the guest's copy of the colony crisis meter, through the replicator: the host sends
 * its meter next to the expedition warnings, only with {@code coop.sharedCrisisMeter} on, and the
 * guest's one read-only page follows what arrives.
 */
class CoopCampaignReplicatorCrisisMeterTest {

    private final AtomicLong now = new AtomicLong(10_000L);
    private final List<IntelInfoPlugin> intel = new ArrayList<>();
    private final AtomicReference<String> hostMeter = new AtomicReference<>(
            new CoopCrisisMeter(120, 600, 20, List.of(), List.of(), List.of()).encode());

    @BeforeEach
    void setUp() {
        IntelManagerAPI manager = (IntelManagerAPI) Proxy.newProxyInstance(IntelManagerAPI.class.getClassLoader(),
                new Class<?>[]{IntelManagerAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getIntel" -> {
                        List<IntelInfoPlugin> matching = new ArrayList<>();
                        for (IntelInfoPlugin item : intel) {
                            if (a == null || a.length == 0 || ((Class<?>) a[0]).isInstance(item)) {
                                matching.add(item);
                            }
                        }
                        yield matching;
                    }
                    case "addIntel" -> {
                        intel.add((IntelInfoPlugin) a[0]);
                        yield null;
                    }
                    case "removeIntel" -> {
                        intel.remove(a[0]);
                        yield null;
                    }
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        Global.setSector((SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getIntelManager" -> manager;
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
        replicator.setCrisisMeterSource(hostMeter::get);
        return replicator;
    }

    private static List<String> sentMeters(RecordingNetService service) {
        List<String> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.EXPEDITION_WARNING) {
                out.add(CoopMessages.optionalPayloadString(message, "crisis", "<missing>"));
            }
        }
        return out;
    }

    private void tick(CoopCampaignReplicator replicator, long advanceMillis) {
        replicator.tickExpeditionWarnings();
        now.addAndGet(advanceMillis);
    }

    // ---- Host ---------------------------------------------------------------------------------

    @Test
    void byDefaultTheHostSendsItsMeterWithTheWarnings() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        assertEquals(List.of(hostMeter.get()), sentMeters(service), "sent once, then only on a change");
    }

    @Test
    void aMovedMeterIsSentAgainOnItsNextRead() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        String first = hostMeter.get();

        String moved = new CoopCrisisMeter(140, 600, 20, List.of(), List.of(), List.of()).encode();
        hostMeter.set(moved);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        assertEquals(List.of(first), sentMeters(service), "the meter is read on its own slower tick");

        now.addAndGet(CoopCrisisMeterSync.HOST_POLL_INTERVAL_MILLIS);
        tick(replicator, 0L);
        assertEquals(List.of(first, moved), sentMeters(service));
    }

    @Test
    void withTheRuleOffTheHostSendsNoMeterAndReadsNothing() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(CoopOptionsRegistry.SHARED_CRISIS_METER, "false");
        CoopOptionsPolicy.install(policy);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.setCrisisMeterSource(() -> {
            throw new AssertionError("the meter must not be read with the rule off");
        });

        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        assertEquals(List.of(""), sentMeters(service));
    }

    @Test
    void withArchonModeOffTheHostSendsNoMeter() {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(CoopOptionsRegistry.ARCHON_MODE, "false");
        CoopOptionsPolicy.install(policy);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        assertEquals(List.of(""), sentMeters(service));
    }

    @Test
    void aReadThatFailsKeepsTheLastMeterInsteadOfClearingTheGuest() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);
        tick(replicator, CoopCrisisMeterSync.HOST_POLL_INTERVAL_MILLIS);
        String first = hostMeter.get();

        hostMeter.set(null);
        tick(replicator, CoopCrisisMeterSync.HOST_POLL_INTERVAL_MILLIS);
        tick(replicator, CoopCrisisMeterSync.HOST_POLL_INTERVAL_MILLIS);

        assertEquals(List.of(first), sentMeters(service));
    }

    @Test
    void theHostIgnoresAMeterSentToIt() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        replicator.handle(CoopMessages.expeditionWarning("session-a", 1L, 0L, "", "M|1|600|0"));

        assertEquals("", replicator.desiredCrisisMeter());
    }

    // ---- Guest --------------------------------------------------------------------------------

    @Test
    void theGuestShowsOneReadOnlyPageAndTakesItDownWhenTheMeterGoes() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        String meter = hostMeter.get();

        replicator.handle(CoopMessages.expeditionWarning("session-a", 1L, 0L, "", meter));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);

        List<CoopCrisisMeterIntel> pages = pages();
        assertEquals(1, pages.size());
        assertEquals(meter, pages.get(0).blob());

        replicator.handle(CoopMessages.expeditionWarning("session-a", 2L, 0L, "", meter));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        assertEquals(1, pages().size(), "one page, however often the meter arrives");

        replicator.handle(CoopMessages.expeditionWarning("session-a", 3L, 0L, "", ""));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        assertTrue(pages().isEmpty());
        assertTrue(service.sent.isEmpty(), "the guest never answers");
    }

    @Test
    void aWarningMessageFromAnOlderHostReadsAsNoMeter() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.handle(CoopMessages.expeditionWarning("session-a", 1L, 0L, "", hostMeter.get()));

        replicator.handle(new CoopMessages.Message(CoopMessages.Type.EXPEDITION_WARNING, "session-a", 2L, 0L,
                "{\"warnings\":\"\"}"));

        assertEquals("", replicator.desiredCrisisMeter());
    }

    private List<CoopCrisisMeterIntel> pages() {
        List<CoopCrisisMeterIntel> out = new ArrayList<>();
        for (IntelInfoPlugin item : intel) {
            if (item instanceof CoopCrisisMeterIntel page && !page.isEnded() && !page.isEnding()) {
                out.add(page);
            }
        }
        return out;
    }
}
