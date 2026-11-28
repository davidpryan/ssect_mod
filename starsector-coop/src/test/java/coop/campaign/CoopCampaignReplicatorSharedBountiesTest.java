package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import coop.combat.CoopBattleResult;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static coop.campaign.CoopHostBountyTest.bounty;
import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track, shared host bounties, through the replicator: the host sends its set only with
 * {@code coop.guestQuests} on, clears the guest once when it is turned off, and the guest builds
 * and removes its own entries from what arrives.
 */
class CoopCampaignReplicatorSharedBountiesTest {

    private final AtomicLong now = new AtomicLong(10_000L);
    private final List<IntelInfoPlugin> intel = new ArrayList<>();
    private final AtomicInteger intelReads = new AtomicInteger();

    @BeforeEach
    void setUp() {
        IntelManagerAPI manager = (IntelManagerAPI) Proxy.newProxyInstance(IntelManagerAPI.class.getClassLoader(),
                new Class<?>[]{IntelManagerAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getIntel" -> {
                        intelReads.incrementAndGet();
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
        CampaignFleetAPI player = (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        Global.setSector((SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getIntelManager" -> manager;
                    case "getPlayerFleet" -> player;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                }));
    }

    @AfterEach
    void tearDown() {
        Global.setSector(null);
        CoopOptionsPolicy.uninstall();
    }

    private static void policy(boolean guestQuests, boolean archon) {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(CoopOptionsRegistry.GUEST_QUESTS, String.valueOf(guestQuests));
        policy.set(CoopOptionsRegistry.ARCHON_MODE, String.valueOf(archon));
        CoopOptionsPolicy.install(policy);
    }

    private static List<CoopMessages.Message> bountySets(RecordingNetService service) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.BOUNTY_SET) {
                out.add(message);
            }
        }
        return out;
    }

    private void ticks(CoopCampaignReplicator replicator, int count) {
        for (int i = 0; i < count; i++) {
            replicator.tickSharedBounties();
            now.addAndGet(CoopBountySync.HOST_POLL_INTERVAL_MILLIS);
        }
    }

    // ---- Host ---------------------------------------------------------------------------------

    @Test
    void policyOffTheHostSendsNothingAndReadsNothing() {
        policy(false, false);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        ticks(replicator, 5);
        assertTrue(bountySets(service).isEmpty());
        assertEquals(0, intelReads.get());
    }

    @Test
    void theDefaultsShareTheBounties() {
        CoopOptionsPolicy.install(new CoopOptionsPolicy(() -> true, HashMap::new));
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        ticks(replicator, 2);
        assertEquals(1, bountySets(service).size(), "Archon mode and the rule are both on by default");
    }

    @Test
    void archonModeOffStopsTheBountiesWhateverTheRuleSays() {
        policy(true, false);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        ticks(replicator, 5);
        assertTrue(bountySets(service).isEmpty());
    }

    @Test
    void theRuleOffAloneStopsTheBounties() {
        policy(false, true);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        ticks(replicator, 5);
        assertTrue(bountySets(service).isEmpty());
    }

    @Test
    void policyOnTheHostSendsItsSetOnceUntilItChanges() {
        policy(true, true);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        ticks(replicator, 4);
        List<CoopMessages.Message> sets = bountySets(service);
        assertEquals(1, sets.size(), "the first poll sends the (empty) set; unchanged polls send nothing");
        assertEquals("", CoopMessages.requiredPayloadString(sets.get(0), "bounties"));
    }

    @Test
    void turningThePolicyOffClearsTheGuestOnceAndThenGoesQuiet() {
        policy(true, true);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        ticks(replicator, 1);
        policy(false, false);
        ticks(replicator, 4);
        assertEquals(2, bountySets(service).size());
        policy(true, true);
        ticks(replicator, 1);
        assertEquals(3, bountySets(service).size(), "turned back on, the set goes out again");
    }

    @Test
    void theKillCreditReadsNothingWithThePolicyOffOrForTheHostsOwnBattle() {
        CoopBattleResult partner = new CoopBattleResult("b1", "guest-player", "WON", 3, List.of("fleet-1"), List.of());
        CoopBattleResult own = new CoopBattleResult("b2", "host-player", "WON", 3, List.of("fleet-1"), List.of());
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);

        policy(false, false);
        replicator.creditPartnerBounties(partner);
        assertEquals(0, intelReads.get());

        policy(true, true);
        replicator.creditPartnerBounties(own);
        assertEquals(0, intelReads.get(), "vanilla already paid the host for its own battle");

        replicator.creditPartnerBounties(partner);
        assertTrue(intelReads.get() > 0, "the partner's battle is checked");
        assertTrue(service.sent.isEmpty(), "no live bounty, nothing paid or sent");
    }

    // ---- Guest --------------------------------------------------------------------------------

    @Test
    void theGuestBuildsItsEntriesFromTheHostsSetAndRemovesThemWhenTheyGo() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        CoopHostBounty record = bounty("p1", "fleet-1", CoopHostBounty.Stage.ACTIVE);

        assertTrue(replicator.handle(CoopMessages.bountySet("session-a", 7L, 9_000L,
                CoopHostBounty.encodeSet(List.of(record)))));
        assertEquals(List.of(record), replicator.desiredSharedBounties());
        replicator.tickSharedBounties();
        assertEquals(1, intel.size());
        CoopPersonBountyIntel entry = (CoopPersonBountyIntel) intel.get(0);
        assertEquals(record, entry.toRecord());

        replicator.handle(CoopMessages.bountySet("session-a", 8L, 9_500L, ""));
        replicator.tickSharedBounties();
        assertTrue(intel.isEmpty());
        assertTrue(service.sent.isEmpty(), "the guest never answers a BOUNTY_SET");
    }

    @Test
    void theHostIgnoresABountySet() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.handle(CoopMessages.bountySet("session-a", 7L, 9_000L,
                CoopHostBounty.encodeSet(List.of(bounty("p1", "fleet-1", CoopHostBounty.Stage.ACTIVE)))));
        assertTrue(replicator.desiredSharedBounties().isEmpty());
    }
}
