package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.ModManagerAPI;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import coop.config.CoopOptionsPolicy;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.RecordingNetService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track ({@code coop.guestFactionActions}): the replicator's two halves of a guest relation move. */
class CoopCampaignReplicatorGuestRelationTest {

    private static final String HEG = "hegemony";
    private static final String TT = "tritachyon";
    private static final String PLAYER = "player";

    private final AtomicLong now = new AtomicLong(10_000L);
    private FakeSector sector;
    private SettingsAPI oldSettings;

    @BeforeEach
    void setUp() {
        oldSettings = Global.getSettings();
        sector = new FakeSector();
        Global.setSector(sector.proxy());
    }

    @AfterEach
    void tearDown() {
        Global.setSector(null);
        Global.setSettings(oldSettings);
        CoopOptionsPolicy.uninstall();
    }

    /** Archon mode off, so each switch is read on its own (Archon mode covers both). */
    private static void policy(boolean on, boolean nexCompat) {
        CoopOptionsPolicy policy = new CoopOptionsPolicy(() -> true, HashMap::new);
        policy.set(coop.config.CoopOptionsRegistry.ARCHON_MODE, "false");
        if (on) {
            policy.set(CoopGuestRelationWatcher.KEY, "true");
        }
        if (nexCompat) {
            policy.set(coop.config.CoopOptionsRegistry.NEXERELIN_COMPAT, "true");
        }
        CoopOptionsPolicy.install(policy);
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
    void theHostFoldsTheGuestsMoveInAndAnswersWithTheResult() {
        policy(true, false);
        sector.set(HEG, TT, -0.2f);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);

        replicator.handle(CoopMessages.guestRepDelta("session-a", 3L, 9_000L, "FACTION_PAIR",
                "hegemony|tritachyon", -0.3f));

        assertEquals(-0.5f, sector.get(HEG, TT), 1e-6f);
        List<CoopMessages.Message> answers = ofType(service, CoopMessages.Type.FACTION_REL_DELTA);
        assertEquals(1, answers.size());
        assertEquals(-0.5f, CoopMessages.requiredPayloadFloat(answers.get(0), "resultingValue"), 1e-6f);
        assertEquals(1, service.sent.size(), "one answer, no REP_DELTA");
    }

    @Test
    void theHostClampsTheResult() {
        policy(true, false);
        sector.set(HEG, TT, 0.9f);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.handle(CoopMessages.guestRepDelta("session-a", 3L, 9_000L, "FACTION_PAIR",
                "hegemony|tritachyon", 0.5f));
        assertEquals(1.0f, sector.get(HEG, TT), 1e-6f);
    }

    @Test
    void archonModeAloneLetsTheHostFoldTheGuestsMoveIn() {
        CoopOptionsPolicy.install(new CoopOptionsPolicy(() -> true, HashMap::new));
        sector.set(HEG, TT, -0.2f);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.handle(CoopMessages.guestRepDelta("session-a", 3L, 9_000L, "FACTION_PAIR",
                "hegemony|tritachyon", -0.3f));
        assertEquals(-0.5f, sector.get(HEG, TT), 1e-6f, "Archon mode, on by default, covers the option");
    }

    @Test
    void policyOffTheHostChangesNothing() {
        policy(false, false);
        sector.set(HEG, TT, -0.2f);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.handle(CoopMessages.guestRepDelta("session-a", 3L, 9_000L, "FACTION_PAIR",
                "hegemony|tritachyon", -0.3f));
        assertEquals(-0.2f, sector.get(HEG, TT), 1e-6f);
        assertTrue(service.sent.isEmpty());
    }

    @Test
    void theHostRefusesThePlayersFactionUnknownFactionsAndGarbage() {
        policy(true, false);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeHostSession(), now::get);
        replicator.handle(CoopMessages.guestRepDelta("session-a", 3L, 9_000L, "FACTION_PAIR",
                "hegemony|player", -0.3f));
        replicator.handle(CoopMessages.guestRepDelta("session-a", 4L, 9_000L, "FACTION_PAIR",
                "hegemony|no_such_faction", -0.3f));
        replicator.handle(CoopMessages.guestRepDelta("session-a", 5L, 9_000L, "FACTION_PAIR",
                "hegemony", -0.3f));
        replicator.handle(CoopMessages.guestRepDelta("session-a", 6L, 9_000L, "FACTION_PAIR",
                "hegemony|tritachyon", 7f));
        assertTrue(service.sent.isEmpty());
        assertTrue(sector.values.isEmpty(), "nothing was set");
    }

    // ---- Guest --------------------------------------------------------------------------------

    @Test
    void theGuestSendsItsOwnMoveOnceAndNotWhatWasThereBefore() {
        policy(true, false);
        sector.set(HEG, TT, -0.2f);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);

        replicator.tickGuestRelations();
        assertTrue(service.sent.isEmpty(), "the first scan only records");

        sector.set(HEG, TT, -0.6f);
        now.addAndGet(CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS);
        replicator.tickGuestRelations();
        List<CoopMessages.Message> moves = ofType(service, CoopMessages.Type.GUEST_REP_DELTA);
        assertEquals(1, moves.size());
        assertEquals("FACTION_PAIR", CoopMessages.requiredPayloadString(moves.get(0), "targetType"));
        assertEquals("hegemony|tritachyon", CoopMessages.requiredPayloadString(moves.get(0), "targetId"));
        assertEquals(-0.4f, CoopMessages.requiredPayloadFloat(moves.get(0), "delta"), 1e-6f);

        now.addAndGet(CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS);
        replicator.tickGuestRelations();
        assertEquals(1, service.sent.size());
    }

    @Test
    void theHostsValueIsNotEchoedButAPendingGuestMoveGoesFirst() {
        policy(true, false);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.tickGuestRelations();

        replicator.handle(CoopMessages.factionRelDelta("session-a", 1L, 9_000L, HEG, TT, -0.5f));
        assertEquals(-0.5f, sector.get(HEG, TT), 1e-6f);
        now.addAndGet(CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS);
        replicator.tickGuestRelations();
        assertTrue(service.sent.isEmpty(), "the host's own value is not sent back");

        sector.set(HEG, TT, -0.7f); // the guest's agent, before the next scan
        replicator.handle(CoopMessages.factionRelDelta("session-a", 2L, 9_100L, HEG, TT, -0.4f));
        List<CoopMessages.Message> moves = ofType(service, CoopMessages.Type.GUEST_REP_DELTA);
        assertEquals(1, moves.size());
        assertEquals(-0.2f, CoopMessages.requiredPayloadFloat(moves.get(0), "delta"), 1e-6f);
        assertEquals(-0.4f, sector.get(HEG, TT), 1e-6f, "the host's value stands until it answers");
    }

    @Test
    void policyOffTheGuestSendsNothing() {
        policy(false, false);
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.tickGuestRelations();
        sector.set(HEG, TT, -0.6f);
        now.addAndGet(CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS);
        replicator.tickGuestRelations();
        assertTrue(service.sent.isEmpty());
    }

    @Test
    void withNexerelinButWithoutItsSupportTheGuestSendsNothing() {
        policy(true, false);
        Global.setSettings(settingsWithMods("nexerelin"));
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.tickGuestRelations();
        sector.set(HEG, TT, -0.6f);
        now.addAndGet(CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS);
        replicator.tickGuestRelations();
        assertTrue(service.sent.isEmpty(), "the guest's own Nexerelin diplomacy is a second war");

        policy(true, true);
        replicator.tickGuestRelations(); // a fresh baseline after the gap
        sector.set(HEG, TT, -0.8f);
        now.addAndGet(CoopGuestRelationWatcher.SCAN_INTERVAL_MILLIS);
        replicator.tickGuestRelations();
        assertEquals(1, service.sent.size(), "with Nexerelin support on, the guest's moves count");
        assertEquals(-0.2f, CoopMessages.requiredPayloadFloat(service.sent.get(0), "delta"), 1e-6f);
    }

    @Test
    void theGuestIgnoresAPairOnTheReputationPath() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.handle(CoopMessages.repDelta("session-a", 1L, 9_000L, "FACTION_PAIR",
                "hegemony|tritachyon", 0.1f, 0.3f));
        assertTrue(sector.values.isEmpty());
    }

    // ---- Fakes --------------------------------------------------------------------------------

    private static SettingsAPI settingsWithMods(String... enabled) {
        List<String> mods = List.of(enabled);
        ModManagerAPI modManager = (ModManagerAPI) Proxy.newProxyInstance(ModManagerAPI.class.getClassLoader(),
                new Class<?>[]{ModManagerAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "isModEnabled" -> mods.contains(String.valueOf(a[0]));
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
        return (SettingsAPI) Proxy.newProxyInstance(SettingsAPI.class.getClassLoader(),
                new Class<?>[]{SettingsAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getModManager" -> modManager;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    /** A sector of three factions whose relations live in one symmetric map. */
    private static final class FakeSector {
        private final Map<String, Float> values = new HashMap<>();
        private final Map<String, FactionAPI> factions = new LinkedHashMap<>();

        FakeSector() {
            for (String id : List.of(PLAYER, HEG, TT)) {
                factions.put(id, faction(id));
            }
        }

        float get(String a, String b) {
            return values.getOrDefault(CoopFactionRelations.pairKey(a, b), 0f);
        }

        void set(String a, String b, float value) {
            values.put(CoopFactionRelations.pairKey(a, b), value);
        }

        private FactionAPI faction(String id) {
            return (FactionAPI) Proxy.newProxyInstance(FactionAPI.class.getClassLoader(),
                    new Class<?>[]{FactionAPI.class}, (p, m, a) -> switch (m.getName()) {
                        case "getId" -> id;
                        case "getRelationship" -> get(id, String.valueOf(a[0]));
                        case "setRelationship" -> {
                            if (a[1] instanceof Float value) {
                                set(id, String.valueOf(a[0]), value);
                            }
                            yield null;
                        }
                        case "toString" -> "Faction[" + id + "]";
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> defaultValue(m.getReturnType());
                    });
        }

        SectorAPI proxy() {
            return (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                    new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                        case "getFaction" -> factions.get(String.valueOf(a[0]));
                        case "getAllFactions" -> new ArrayList<>(factions.values());
                        case "getPlayerFaction" -> factions.get(PLAYER);
                        case "toString" -> "Sector";
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> defaultValue(m.getReturnType());
                    });
        }
    }
}
