package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CharacterDataAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.econ.EconomyAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.econ.MarketConditionAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import coop.config.CoopOptionsPolicy;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.LogCapture;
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

/**
 * The periodic state check end to end through two replicators: the session's relation set, the
 * once-a-minute digest, the guest's repair request after two misses in a row, the host's repair, and
 * the warning when a repair cannot take. Each side reads its own fake sector, swapped into
 * {@link Global} for the half of the exchange that runs on that machine.
 */
class CoopCampaignReplicatorStateCheckTest {

    private static final String HEG = "hegemony";
    private static final String TT = "tritachyon";
    private static final String LC = "luddic_church";
    private static final String PLAYER = "player";

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private FakeSector hostSector;
    private FakeSector guestSector;
    private RecordingNetService hostService;
    private RecordingNetService guestService;
    private CoopCampaignReplicator host;
    private CoopCampaignReplicator guest;

    @BeforeEach
    void setUp() {
        CoopOptionsPolicy.install(new CoopOptionsPolicy(() -> true, HashMap::new));
        hostSector = new FakeSector(PLAYER, HEG, TT, LC);
        guestSector = new FakeSector(PLAYER, HEG, TT, LC);
        hostService = new RecordingNetService(CoopConnectionRole.HOST);
        guestService = new RecordingNetService(CoopConnectionRole.GUEST);
        host = new CoopCampaignReplicator(hostService, activeHostSession(), now::get);
        guest = new CoopCampaignReplicator(guestService, activeGuestSession(), now::get);
    }

    @AfterEach
    void tearDown() {
        Global.setSector(null);
        CoopOptionsPolicy.uninstall();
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

    private static CoopMessages.Message last(RecordingNetService service, CoopMessages.Type type) {
        List<CoopMessages.Message> all = ofType(service, type);
        return all.isEmpty() ? null : all.get(all.size() - 1);
    }

    /** One host frame of the state check, on the host's sector. */
    private void hostTick() {
        Global.setSector(hostSector.proxy());
        host.tickStateDigest();
    }

    /** Delivers the host's newest message of {@code type} to the guest, on the guest's sector. */
    private void toGuest(CoopMessages.Type type) {
        CoopMessages.Message message = last(hostService, type);
        Global.setSector(guestSector.proxy());
        guest.handle(message);
    }

    private void toHost(CoopMessages.Type type) {
        CoopMessages.Message message = last(guestService, type);
        Global.setSector(hostSector.proxy());
        host.handle(message);
    }

    /** One full minute: the host digests, the guest compares. */
    private void oneDigest() {
        now.addAndGet(CoopStateDigest.HOST_INTERVAL_MILLIS);
        int before = ofType(hostService, CoopMessages.Type.STATE_DIGEST).size();
        hostTick();
        assertEquals(before + 1, ofType(hostService, CoopMessages.Type.STATE_DIGEST).size());
        toGuest(CoopMessages.Type.STATE_DIGEST);
    }

    /** The session start: the host's relation set lands on the guest. */
    private void startSession() {
        hostTick();
        toGuest(CoopMessages.Type.FACTION_REL_SET);
    }

    // ---- the session's relation set ------------------------------------------------------------

    @Test
    void theHostSendsEveryRelationAtSessionStartAndTheGuestAdoptsThem() {
        hostSector.set(HEG, TT, -0.6f);
        hostSector.set(HEG, LC, 0.25f);
        guestSector.set(HEG, TT, 0.1f); // the guest's save is from before the war

        hostTick();
        assertEquals(1, ofType(hostService, CoopMessages.Type.FACTION_REL_SET).size());
        assertTrue(ofType(hostService, CoopMessages.Type.STATE_DIGEST).isEmpty(),
                "the first digest waits for the opening burst to land");
        Map<String, Float> pairs = CoopStateDigest.decodeRelations(CoopMessages.requiredPayloadString(
                last(hostService, CoopMessages.Type.FACTION_REL_SET), "pairs"));
        assertEquals(3, pairs.size(), "three non-player factions, three pairs; the player's own are standings");

        toGuest(CoopMessages.Type.FACTION_REL_SET);
        assertEquals(-0.6f, guestSector.get(HEG, TT), 1e-6f);
        assertEquals(0.25f, guestSector.get(HEG, LC), 1e-6f);
        assertTrue(guestService.sent.isEmpty(), "the host's own values are not echoed back as guest moves");

        hostTick();
        assertEquals(1, ofType(hostService, CoopMessages.Type.FACTION_REL_SET).size(), "once per session");
    }

    @Test
    void aResumeOwesTheRelationSetAgain() {
        hostTick();
        host.rearmSessionBaselines();
        hostTick();
        assertEquals(2, ofType(hostService, CoopMessages.Type.FACTION_REL_SET).size(),
                "the guest may be a fresh process on an older save");
    }

    @Test
    void onlyTheHostDigestsAndOnlyTheGuestCompares() {
        Global.setSector(guestSector.proxy());
        guest.tickStateDigest();
        assertTrue(guestService.sent.isEmpty());

        Global.setSector(hostSector.proxy());
        host.handle(CoopMessages.stateDigest("session-a", 1L, 9_000L, "rel=0000000000000000"));
        assertTrue(hostService.sent.isEmpty());
    }

    // ---- the digest --------------------------------------------------------------------------------

    @Test
    void theDigestComesOncePerMinuteWithEveryReadableDomain() {
        startSession();
        now.addAndGet(CoopStateDigest.HOST_INTERVAL_MILLIS - 1L);
        hostTick();
        assertTrue(ofType(hostService, CoopMessages.Type.STATE_DIGEST).isEmpty());
        now.addAndGet(1L);
        hostTick();
        Map<CoopStateDigest.Domain, String> digest = CoopStateDigest.decode(CoopMessages.requiredPayloadString(
                last(hostService, CoopMessages.Type.STATE_DIGEST), "digest"));
        assertTrue(digest.containsKey(CoopStateDigest.Domain.RELATIONS), digest.toString());
        assertTrue(digest.containsKey(CoopStateDigest.Domain.STANDINGS), digest.toString());
        assertTrue(digest.containsKey(CoopStateDigest.Domain.MARKETS), digest.toString());
        assertTrue(!digest.containsKey(CoopStateDigest.Domain.TREASURY), "a feature that is not running is left out");
    }

    @Test
    void twoGamesInStepStayQuiet() {
        hostSector.set(HEG, TT, -0.6f);
        startSession();
        for (int i = 0; i < 5; i++) {
            oneDigest();
        }
        assertTrue(guestService.sent.isEmpty());
        assertEquals(5L, guest.stateTrackerForTest().comparedCount() / 3L, "three domains, five checks");
        assertEquals(0L, guest.stateTrackerForTest().mismatchCount());
    }

    @Test
    void aLostRelationChangeIsRepairedAfterTwoChecksInARow() {
        hostSector.set(HEG, TT, -0.6f);
        startSession();
        hostSector.set(HEG, TT, -0.9f); // the host's war got worse; the delta never reached the guest

        oneDigest();
        assertTrue(ofType(guestService, CoopMessages.Type.STATE_REPAIR).isEmpty(), "one miss is never acted on");
        oneDigest();
        CoopMessages.Message repair = last(guestService, CoopMessages.Type.STATE_REPAIR);
        assertEquals("rel", CoopMessages.requiredPayloadString(repair, "domains"));

        toHost(CoopMessages.Type.STATE_REPAIR);
        assertEquals(2, ofType(hostService, CoopMessages.Type.FACTION_REL_SET).size());
        toGuest(CoopMessages.Type.FACTION_REL_SET);
        assertEquals(-0.9f, guestSector.get(HEG, TT), 1e-6f);

        oneDigest();
        oneDigest();
        assertEquals(1, ofType(guestService, CoopMessages.Type.STATE_REPAIR).size(), "back in step, quiet again");
    }

    @Test
    void aStandingsRepairPullsTheSnapshotForward() {
        Global.setSector(hostSector.proxy());
        host.tickPlayerRepSync();
        assertEquals(1, ofType(hostService, CoopMessages.Type.PLAYER_REP_SNAPSHOT).size());
        now.addAndGet(1_000L);
        host.tickPlayerRepSync();
        assertEquals(1, ofType(hostService, CoopMessages.Type.PLAYER_REP_SNAPSHOT).size(), "on its own timer");

        host.handle(CoopMessages.stateRepair("session-a", 5L, 9_000L, "rep", "", ""));
        host.tickPlayerRepSync();
        assertEquals(2, ofType(hostService, CoopMessages.Type.PLAYER_REP_SNAPSHOT).size());
    }

    @Test
    void aDifferenceNoRepairCanFixWarnsBothPlayersOnceAndClearsWhenItGoes() {
        // A faction only the guest's game has: the host's set cannot remove it, so the relation
        // digests disagree for good. (In real play: a mod the host does not run.)
        guestSector = new FakeSector(PLAYER, HEG, TT, LC, "pirates");
        startSession();
        LogCapture hostLog = LogCapture.attach(CoopCampaignReplicator.class);
        try {
            for (int i = 0; i < CoopStateDigest.REPAIR_AFTER * CoopStateDigest.WARN_AFTER_REPAIRS; i++) {
                int before = ofType(guestService, CoopMessages.Type.STATE_REPAIR).size();
                oneDigest();
                if (ofType(guestService, CoopMessages.Type.STATE_REPAIR).size() > before) {
                    toHost(CoopMessages.Type.STATE_REPAIR);
                    toGuest(CoopMessages.Type.FACTION_REL_SET);
                }
            }
            CoopMessages.Message warned = last(guestService, CoopMessages.Type.STATE_REPAIR);
            // The extra faction shows in the player's standings too, so both domains are named.
            assertTrue(CoopStateDigest.decodeDomains(CoopMessages.optionalPayloadString(warned, "warn", ""))
                    .contains(CoopStateDigest.Domain.RELATIONS));
            assertEquals(CoopStateDigest.WARN_AFTER_REPAIRS,
                    ofType(guestService, CoopMessages.Type.STATE_REPAIR).size());
            assertTrue(hostLog.messages.stream().anyMatch(m -> m.contains("still disagree on relations between"
                    + " factions") && m.contains("after " + CoopStateDigest.WARN_AFTER_REPAIRS + " repairs")),
                    hostLog.messages.toString());

            // The guest drops the extra faction (in real play: both now run the same mods).
            guestSector.remove("pirates");
            oneDigest();
            CoopMessages.Message recovered = last(guestService, CoopMessages.Type.STATE_REPAIR);
            assertTrue(CoopStateDigest.decodeDomains(CoopMessages.optionalPayloadString(recovered, "recovered", ""))
                    .contains(CoopStateDigest.Domain.RELATIONS));
            toHost(CoopMessages.Type.STATE_REPAIR);
            assertTrue(hostLog.messages.stream().anyMatch(m -> m.contains("back in step with the guest: rel")),
                    hostLog.messages.toString());
        } finally {
            hostLog.detach();
        }
    }

    @Test
    void sharedKnowledgeThatDiffersIsResentByBothSidesAndNeverWarnsAnyone() {
        AtomicLong hostResends = new AtomicLong();
        AtomicLong guestResends = new AtomicLong();
        host.setSharedKnowledgeCheck(() -> "k-host", hostResends::incrementAndGet);
        guest.setSharedKnowledgeCheck(() -> "k-guest", guestResends::incrementAndGet);
        startSession();
        LogCapture guestLog = LogCapture.attach(CoopCampaignReplicator.class);
        try {
            oneDigest();
            oneDigest();
            CoopMessages.Message repair = last(guestService, CoopMessages.Type.STATE_REPAIR);
            assertEquals("kn", CoopMessages.requiredPayloadString(repair, "domains"));
            assertEquals(1L, guestResends.get(), "knowledge goes both ways, so the guest sends its own again");
            toHost(CoopMessages.Type.STATE_REPAIR);
            assertEquals(1L, hostResends.get());

            for (int i = 0; i < CoopStateDigest.REPAIR_AFTER * (CoopStateDigest.WARN_AFTER_REPAIRS + 2); i++) {
                int before = ofType(guestService, CoopMessages.Type.STATE_REPAIR).size();
                oneDigest();
                if (ofType(guestService, CoopMessages.Type.STATE_REPAIR).size() > before) {
                    toHost(CoopMessages.Type.STATE_REPAIR);
                }
            }
            assertEquals(CoopStateDigest.WARN_AFTER_REPAIRS, ofType(guestService, CoopMessages.Type.STATE_REPAIR).size(),
                    "three repairs, then left alone");
            for (CoopMessages.Message message : ofType(guestService, CoopMessages.Type.STATE_REPAIR)) {
                assertEquals("", CoopMessages.optionalPayloadString(message, "warn", ""), "nobody is warned");
            }
            assertTrue(guestLog.messages.stream().anyMatch(m -> m.contains("log only") && m.contains("kn")),
                    guestLog.messages.toString());
            assertTrue(guestLog.messages.stream().noneMatch(m -> m.contains("still disagree")),
                    guestLog.messages.toString());
        } finally {
            guestLog.detach();
        }
    }

    @Test
    void aDisposeStartsTheNextSessionFromScratch() {
        startSession();
        Global.setSector(hostSector.proxy());
        host.dispose(hostSector.proxy());
        hostTick();
        assertEquals(2, ofType(hostService, CoopMessages.Type.FACTION_REL_SET).size(),
                "a new session owes its own relation set");
        assertTrue(ofType(hostService, CoopMessages.Type.STATE_DIGEST).isEmpty(),
                "and its first digest waits a full interval again");
    }

    // ---- fork issue #45: commission and market conditions ------------------------------------

    @Test
    void aCommissionTheGuestLostIsRepairedByTheHostsBaseline() {
        hostSector.withCharacterMemory().put(CoopCommissionSync.MEMORY_KEY, HEG);
        guestSector.withCharacterMemory();
        startSession();

        oneDigest();
        Map<CoopStateDigest.Domain, String> digest = CoopStateDigest.decode(CoopMessages.requiredPayloadString(
                last(hostService, CoopMessages.Type.STATE_DIGEST), "digest"));
        assertEquals(HEG, digest.get(CoopStateDigest.Domain.COMMISSION), digest.toString());
        oneDigest();
        CoopMessages.Message repair = last(guestService, CoopMessages.Type.STATE_REPAIR);
        assertEquals("cm", CoopMessages.requiredPayloadString(repair, "domains"));

        Global.setSector(hostSector.proxy());
        host.tickWorldDeltas(); // this session's first poll: the baseline
        int before = commissionDeltas(hostService).size();
        now.addAndGet(CoopCommissionSync.POLL_INTERVAL_MILLIS);
        host.tickWorldDeltas();
        assertEquals(before, commissionDeltas(hostService).size(), "unchanged, so nothing new without a repair");

        toHost(CoopMessages.Type.STATE_REPAIR);
        Global.setSector(hostSector.proxy());
        now.addAndGet(CoopCommissionSync.POLL_INTERVAL_MILLIS);
        host.tickWorldDeltas();
        assertEquals(before + 1, commissionDeltas(hostService).size(), "the repair re-sends the baseline");
    }

    @Test
    void marketConditionsThatDifferAreLoggedOnceAndNeverRepaired() {
        hostSector.withMarket("jangala", List.of("habitable", "shipping_disruption"), List.of("spaceport"));
        guestSector.withMarket("jangala", List.of("habitable"), List.of());
        startSession();
        LogCapture guestLog = LogCapture.attach(CoopCampaignReplicator.class);
        try {
            for (int i = 0; i < 6; i++) {
                oneDigest();
            }
            assertTrue(ofType(guestService, CoopMessages.Type.STATE_REPAIR).isEmpty(),
                    "log only: nothing is asked of the host " + guestService.sent);
            assertEquals(1L, guestLog.messages.stream().filter(m -> m.contains("log only") && m.contains("mc"))
                    .count(), guestLog.messages.toString());
        } finally {
            guestLog.detach();
        }
    }

    @Test
    void marketConditionsInAnyOrderMatch() {
        assertEquals(
                CoopStateDigest.hashMarketConditions(Map.of("a", List.of("x", "y")), Map.of("a", List.of("i", "j"))),
                CoopStateDigest.hashMarketConditions(Map.of("a", List.of("y", "x")), Map.of("a", List.of("j", "i"))));
        assertTrue(!CoopStateDigest.hashMarketConditions(Map.of("a", List.of("x")), Map.of()).equals(
                CoopStateDigest.hashMarketConditions(Map.of("a", List.of("x")), Map.of("a", List.of("i")))),
                "a disrupted industry counts");
    }

    private static List<CoopMessages.Message> commissionDeltas(RecordingNetService service) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : ofType(service, CoopMessages.Type.WORLD_DELTA)) {
            if (CoopWorldDelta.Kind.COMMISSION.name().equals(CoopMessages.requiredPayloadString(message, "kind"))) {
                out.add(message);
            }
        }
        return out;
    }

    // ---- Fakes --------------------------------------------------------------------------------

    /** Factions whose relations live in one symmetric map; no markets, no systems. */
    private static final class FakeSector {
        private final Map<String, Float> values = new HashMap<>();
        private final Map<String, FactionAPI> factions = new LinkedHashMap<>();
        private SectorAPI proxy;
        private Map<String, Object> memory;
        private final List<MarketAPI> markets = new ArrayList<>();

        Map<String, Object> withCharacterMemory() {
            if (memory == null) {
                memory = new HashMap<>();
            }
            return memory;
        }

        void withMarket(String id, List<String> conditions, List<String> disrupted) {
            List<MarketConditionAPI> conds = new ArrayList<>();
            for (String c : conditions) {
                conds.add(fake(MarketConditionAPI.class, m -> "getId".equals(m) ? c : null));
            }
            List<Industry> industries = new ArrayList<>();
            for (String i : disrupted) {
                industries.add(fake(Industry.class, m -> switch (m) {
                    case "getId" -> i;
                    case "isDisrupted" -> true;
                    default -> null;
                }));
            }
            markets.add(fake(MarketAPI.class, m -> switch (m) {
                case "getId" -> id;
                case "getConditions" -> conds;
                case "getIndustries" -> industries;
                default -> null;
            }));
        }

        private MemoryAPI memoryProxy() {
            return fake(MemoryAPI.class, (name, args) -> switch (name) {
                case "getString" -> (String) memory.get(String.valueOf(args[0]));
                case "get" -> memory.get(String.valueOf(args[0]));
                case "contains" -> memory.containsKey(String.valueOf(args[0]));
                case "set" -> {
                    memory.put(String.valueOf(args[0]), args[1]);
                    yield null;
                }
                case "unset" -> {
                    memory.remove(String.valueOf(args[0]));
                    yield null;
                }
                default -> null;
            });
        }

        FakeSector(String... ids) {
            for (String id : ids) {
                factions.put(id, faction(id));
            }
        }

        float get(String a, String b) {
            return values.getOrDefault(CoopFactionRelations.pairKey(a, b), 0f);
        }

        void set(String a, String b, float value) {
            values.put(CoopFactionRelations.pairKey(a, b), value);
        }

        void remove(String id) {
            factions.remove(id);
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
            if (proxy == null) {
                proxy = (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                        new Class<?>[]{SectorAPI.class}, (p, m, a) -> switch (m.getName()) {
                            case "getFaction" -> factions.get(String.valueOf(a[0]));
                            case "getAllFactions" -> new ArrayList<>(factions.values());
                            case "getPlayerFaction" -> factions.get(PLAYER);
                            case "getStarSystems" -> new ArrayList<>();
                            case "getPersistentData" -> new HashMap<String, Object>();
                            case "getCharacterData" -> memory == null ? null : fake(CharacterDataAPI.class,
                                    m2 -> "getMemoryWithoutUpdate".equals(m2) ? memoryProxy() : null);
                            case "getEconomy" -> markets.isEmpty() ? null : fake(EconomyAPI.class,
                                    m2 -> "getMarketsCopy".equals(m2) ? new ArrayList<>(markets) : null);
                            case "toString" -> "Sector";
                            case "hashCode" -> System.identityHashCode(p);
                            case "equals" -> p == a[0];
                            default -> defaultValue(m.getReturnType());
                        });
            }
            return proxy;
        }
    }

    private interface Answer {
        Object answer(String method, Object[] args);
    }

    private static <T> T fake(Class<T> type, java.util.function.Function<String, Object> answers) {
        return fake(type, (name, args) -> answers.apply(name));
    }

    @SuppressWarnings("unchecked")
    private static <T> T fake(Class<T> type, Answer answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            Object[] args = a == null ? new Object[0] : a;
            switch (m.getName()) {
                case "toString":
                    return "Fake" + type.getSimpleName();
                case "hashCode":
                    return System.identityHashCode(p);
                case "equals":
                    return p == args[0];
                default:
                    break;
            }
            Object value = answers.answer(m.getName(), args);
            return value == null ? defaultValue(m.getReturnType()) : value;
        });
    }
}
