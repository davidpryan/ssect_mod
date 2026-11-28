package coop.compat.quests;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import coop.config.CoopOptionsPolicy;
import coop.fleet.CoopMirrorTags;
import coop.fleet.CoopNpcFleetMotion;
import coop.fleet.CoopNpcFleetSetSnapshot;
import coop.fleet.CoopNpcFleetSnapshot;
import coop.fleet.CoopNpcMirror;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopGuestQuestFleetSyncTest {

    private final AtomicLong now = new AtomicLong(10_000L);
    private final List<FakeMirror> mirrors = new ArrayList<>();
    private CoopGuestQuestFleetSync sync;

    @BeforeEach
    void setUp() {
        sync = new CoopGuestQuestFleetSync(() -> {
            FakeMirror mirror = new FakeMirror();
            mirrors.add(mirror);
            return mirror;
        }, now::get);
    }

    @AfterEach
    void uninstall() {
        CoopOptionsPolicy.uninstall();
    }

    /** Off means Archon mode off as well, since Archon mode (on by default) covers the option. */
    private static void policy(boolean on) {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(coop.config.CoopOptionsRegistry.ARCHON_MODE, "false");
        if (on) {
            policy.set(CoopGuestQuestFleets.KEY, "true");
        }
        CoopOptionsPolicy.install(policy);
    }

    // ---- Policy -------------------------------------------------------------------------------

    @Test
    void offWithNoPolicyAndOnByDefault() {
        CoopOptionsPolicy.uninstall();
        assertFalse(CoopGuestQuestFleetSync.enabled());
        CoopOptionsPolicy.install(new CoopOptionsPolicy(() -> true, HashMap::new));
        assertTrue(CoopGuestQuestFleetSync.enabled(), "Archon mode is on by default and covers it");
        policy(false);
        assertFalse(CoopGuestQuestFleetSync.enabled());
        policy(true);
        assertTrue(CoopGuestQuestFleetSync.enabled());
    }

    @Test
    void policyOffKeepsNothing() {
        policy(false);
        FakeFleet bounty = FakeFleet.npc("bounty-1").with(MemFlags.ENTITY_MISSION_IMPORTANT, true);
        assertFalse(sync.keepLocal(bounty.proxy(), null), "the sweep's old rule stands");
        assertFalse(bounty.memory.containsKey(CoopGuestQuestFleets.OWNED_FLAG));
    }

    // ---- Guest sweep exception ------------------------------------------------------------

    @Test
    void aMissionImportantFleetIsKeptAndStamped() {
        policy(true);
        FakeFleet bounty = FakeFleet.npc("bounty-1").with(MemFlags.ENTITY_MISSION_IMPORTANT, true);
        assertTrue(sync.keepLocal(bounty.proxy(), null));
        assertEquals(Boolean.TRUE, bounty.memory.get(CoopGuestQuestFleets.OWNED_FLAG),
                "stamped, so it stays the guest's across a save and a reload");
    }

    @Test
    void aFleetABountyIntelListensToIsKept() {
        policy(true);
        FakeFleet target = FakeFleet.npc("target-1");
        target.listeners.add(intelListener());
        assertTrue(sync.keepLocal(target.proxy(), null));
    }

    @Test
    void aPlainListenerIsNotAQuest() {
        policy(true);
        FakeFleet trader = FakeFleet.npc("trader-1");
        trader.listeners.add((FleetEventListener) Proxy.newProxyInstance(
                FleetEventListener.class.getClassLoader(), new Class<?>[]{FleetEventListener.class},
                (p, m, a) -> null));
        assertFalse(sync.keepLocal(trader.proxy(), null));
    }

    @Test
    void aModsOptInIsKept() {
        policy(true);
        FakeFleet modded = FakeFleet.npc("mod-1").with(CoopGuestQuestFleets.OPT_IN_FLAG, true);
        assertTrue(sync.keepLocal(modded.proxy(), null));
    }

    @Test
    void anOrdinaryFleetAHostMirrorAndThePlayerAreNotKept() {
        policy(true);
        assertFalse(sync.keepLocal(FakeFleet.npc("trader-1").proxy(), null));
        FakeFleet mirror = FakeFleet.npc("m-1").with(CoopMirrorTags.NPC_MIRROR_TAG, "host-7")
                .with(MemFlags.ENTITY_MISSION_IMPORTANT, true);
        assertFalse(sync.keepLocal(mirror.proxy(), null));
        CampaignFleetAPI player = FakeFleet.npc("player").with(MemFlags.ENTITY_MISSION_IMPORTANT, true).proxy();
        assertFalse(sync.keepLocal(player, player));
    }

    @Test
    void aKeptFleetStaysKeptAfterItsMarkLapses() {
        policy(true);
        FakeFleet quest = FakeFleet.npc("quest-1").with(MemFlags.ENTITY_MISSION_IMPORTANT, true);
        assertTrue(sync.keepLocal(quest.proxy(), null));
        quest.memory.clear();
        assertTrue(sync.keepLocal(quest.proxy(), null));
    }

    @Test
    void aFleetThatThrowsIsNotKept() {
        policy(true);
        CampaignFleetAPI broken = (CampaignFleetAPI) Proxy.newProxyInstance(
                CampaignFleetAPI.class.getClassLoader(), new Class<?>[]{CampaignFleetAPI.class},
                (p, m, a) -> switch (m.getName()) {
                    case "getId" -> "broken";
                    case "hashCode" -> 1;
                    case "equals" -> p == a[0];
                    default -> throw new IllegalStateException("engine says no");
                });
        assertFalse(sync.keepLocal(broken, null));
    }

    // ---- Guest publish ----------------------------------------------------------------------

    @Test
    void theGuestSendsTheFleetsItKeepsUnderThePrefixAndForgetsTheGoneOnes() {
        policy(true);
        FakeFleet bounty = FakeFleet.npc("bounty-1").with(MemFlags.ENTITY_MISSION_IMPORTANT, true);
        FakeFleet trader = FakeFleet.npc("trader-1");
        List<CampaignFleetAPI> fleets = new ArrayList<>(List.of(bounty.proxy(), trader.proxy()));
        SectorAPI sector = sectorWith(fleets);
        List<String> sent = new ArrayList<>();
        sync.keepLocal(bounty.proxy(), null);
        sync.keepLocal(trader.proxy(), null);

        sync.tickGuest(sector, sent::add);
        assertEquals(1, sent.size());
        CoopNpcFleetSetSnapshot set = CoopNpcFleetSetSnapshot.decode(sent.get(0));
        assertEquals(1, set.fleets().size(), "only the kept fleet goes, the trader is the sweep's");
        assertEquals("guest:bounty-1", set.fleets().get(0).coopFleetId());
        assertEquals("corvus", set.fleets().get(0).locationId());

        now.addAndGet(500L);
        sync.tickGuest(sector, sent::add);
        assertEquals(1, sent.size(), "once a second");

        fleets.remove(bounty.proxy()); // the bounty was killed
        now.addAndGet(500L);
        sync.tickGuest(sector, sent::add);
        assertEquals(2, sent.size());
        assertTrue(CoopNpcFleetSetSnapshot.decode(sent.get(1)).fleets().isEmpty(),
                "the host is told the fleet is gone");
        assertTrue(sync.coreForTest().owned().isEmpty());
        now.addAndGet(5_000L);
        sync.tickGuest(sector, sent::add);
        assertEquals(2, sent.size(), "and then nothing more is sent");
    }

    @Test
    void policyOffTheGuestSendsNothing() {
        policy(false);
        List<String> sent = new ArrayList<>();
        sync.tickGuest(sectorWith(List.of()), sent::add);
        assertTrue(sent.isEmpty());
    }

    // ---- Host side ------------------------------------------------------------------------

    @Test
    void theHostMirrorsOnlyPrefixedFleets() {
        policy(true);
        sync.applyFromGuest(CoopNpcFleetSetSnapshot.create(List.of(
                CoopGuestQuestFleetsTest.snapshot("guest:quest-1"),
                CoopGuestQuestFleetsTest.snapshot("hegemony-patrol-3"))).encode(), 12.0);
        assertEquals(1, sync.hostMirrorCountForTest());
        assertEquals(1, mirrors.size());
        assertEquals("guest:quest-1", mirrors.get(0).lastId);
    }

    @Test
    void anEmptySetDropsTheHostsMirrors() {
        policy(true);
        sync.applyFromGuest(oneQuestFleet(), 12.0);
        sync.applyFromGuest(CoopNpcFleetSetSnapshot.create(List.of()).encode(), 13.0);
        assertEquals(0, sync.hostMirrorCountForTest());
        assertEquals(1, mirrors.get(0).disposeCalls);
    }

    @Test
    void theHostNeverLowersTheShield() {
        policy(true);
        sync.applyFromGuest(oneQuestFleet(), 12.0);
        sync.tickHost();
        assertEquals(1, mirrors.get(0).shieldCalls);
        assertEquals(null, mirrors.get(0).lastShieldTarget,
                "no interaction target is ever passed, so the host cannot engage it");
    }

    @Test
    void thePolicyTurningOffClearsTheHostsMirrors() {
        policy(true);
        sync.applyFromGuest(oneQuestFleet(), 12.0);
        policy(false);
        sync.tickHost();
        assertEquals(0, sync.hostMirrorCountForTest());
        sync.applyFromGuest(oneQuestFleet(), 13.0);
        assertEquals(0, sync.hostMirrorCountForTest(), "with the policy off nothing is mirrored");
    }

    @Test
    void theSessionEndingClearsTheHostsMirrors() {
        policy(true);
        sync.applyFromGuest(oneQuestFleet(), 12.0);
        sync.sessionEnded();
        assertEquals(0, sync.hostMirrorCountForTest());
    }

    @Test
    void aSessionStartSendsTheGuestsSetAtOnce() {
        sync.coreForTest().noteSent(false, 0L);
        assertFalse(sync.coreForTest().shouldSend(false, 1L));
        sync.sessionStarted();
        assertTrue(sync.coreForTest().shouldSend(false, 1L));
        sync.coreForTest().noteSent(false, 1L);
        sync.forceResend();
        assertTrue(sync.coreForTest().shouldSend(false, 2L));
    }

    // ---- Fakes --------------------------------------------------------------------------------

    private static SectorAPI sectorWith(List<CampaignFleetAPI> fleets) {
        LocationAPI corvus = (LocationAPI) Proxy.newProxyInstance(LocationAPI.class.getClassLoader(),
                new Class<?>[]{LocationAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getId" -> "corvus";
                    case "getFleets" -> new ArrayList<>(fleets);
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        return (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getAllLocations" -> new ArrayList<>(List.of(corvus));
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    private static String oneQuestFleet() {
        return CoopNpcFleetSetSnapshot.create(List.of(
                CoopGuestQuestFleetsTest.snapshot("guest:quest-1"))).encode();
    }

    private static FleetEventListener intelListener() {
        return (FleetEventListener) Proxy.newProxyInstance(FleetEventListener.class.getClassLoader(),
                new Class<?>[]{FleetEventListener.class, IntelInfoPlugin.class}, (p, m, a) -> null);
    }

    private static final class FakeMirror implements CoopNpcMirror {
        private String lastId;
        private int disposeCalls;
        private int shieldCalls;
        private Object lastShieldTarget = "unset";

        @Override
        public void applySnapshot(CoopNpcFleetSnapshot snapshot, double sampleTimeSeconds) {
            lastId = snapshot.coopFleetId();
        }

        @Override
        public void applyMotion(CoopNpcFleetMotion motion, double sampleTimeSeconds) {
        }

        @Override
        public void assertEngagementShield(Object playerInteractionTarget, long nowMillis) {
            shieldCalls++;
            lastShieldTarget = playerInteractionTarget;
        }

        @Override
        public void dispose() {
            disposeCalls++;
        }
    }

    private static final class FakeFleet {
        private final String id;
        private final Map<String, Object> memory = new HashMap<>();
        private final List<FleetEventListener> listeners = new ArrayList<>();
        private CampaignFleetAPI proxy;

        private FakeFleet(String id) {
            this.id = id;
        }

        static FakeFleet npc(String id) {
            return new FakeFleet(id);
        }

        FakeFleet with(String key, Object value) {
            memory.put(key, value);
            return this;
        }

        CampaignFleetAPI proxy() {
            if (proxy != null) {
                return proxy;
            }
            MemoryAPI mem = (MemoryAPI) Proxy.newProxyInstance(MemoryAPI.class.getClassLoader(),
                    new Class<?>[]{MemoryAPI.class}, (m, mm, a) -> switch (mm.getName()) {
                        case "hashCode" -> System.identityHashCode(m);
                        case "equals" -> m == a[0];
                        case "getBoolean" -> Boolean.TRUE.equals(memory.get(String.valueOf(a[0])));
                        case "contains" -> memory.containsKey(String.valueOf(a[0]));
                        case "get" -> memory.get(String.valueOf(a[0]));
                        case "set" -> {
                            memory.put(String.valueOf(a[0]), a[1]);
                            yield null;
                        }
                        default -> null;
                    });
            FactionAPI faction = (FactionAPI) Proxy.newProxyInstance(FactionAPI.class.getClassLoader(),
                    new Class<?>[]{FactionAPI.class}, (f, fm, a) -> "getId".equals(fm.getName()) ? "pirates" : null);
            proxy = (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                    new Class<?>[]{CampaignFleetAPI.class}, (p, m, a) -> switch (m.getName()) {
                        case "toString" -> "FakeFleet " + id;
                        case "hashCode" -> System.identityHashCode(this);
                        case "equals" -> p == a[0];
                        case "getId" -> id;
                        case "getName" -> "Fleet " + id;
                        case "isStationMode" -> Boolean.FALSE;
                        case "getFaction" -> faction;
                        case "getMemoryWithoutUpdate" -> mem;
                        case "getEventListeners" -> new ArrayList<>(listeners);
                        case "getLocation" -> new Vector2f(100f, -50f);
                        default -> defaultValue(m.getReturnType());
                    });
            return proxy;
        }
    }
}
