package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import coop.campaign.CoopHostilities.Hostility;
import coop.colony.CoopExpeditionWarningSync;
import coop.colony.CoopPatherCells;
import coop.colony.CoopPatherCells.Cell;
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
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static coop.testing.ProxyDefaults.defaultValue;
import static coop.testing.TestSessions.activeGuestSession;
import static coop.testing.TestSessions.activeHostSession;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The host's NPC wars and Luddic Path cells, through the replicator: the host sends them with the
 * expedition warnings on a change, and the guest's game follows what arrives.
 */
class CoopCampaignReplicatorWorldNewsTest {

    private static final Hostility WAR = new Hostility("hegemony", "tritachyon", false);

    private final AtomicLong now = new AtomicLong(10_000L);
    private final List<IntelInfoPlugin> intel = new ArrayList<>();
    private final List<Boolean> addedWithoutMessage = new ArrayList<>();
    private final AtomicReference<List<Hostility>> hostWars = new AtomicReference<>(List.of(WAR));
    private final AtomicReference<List<Cell>> hostCells = new AtomicReference<>(List.of(new Cell("jangala", false)));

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
                        addedWithoutMessage.add(a.length > 1 && Boolean.TRUE.equals(a[1]));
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
        replicator.setWorldNewsSources(hostWars::get, hostCells::get);
        replicator.setCrisisMeterSource(() -> "");
        return replicator;
    }

    private static List<CoopMessages.Message> warnings(RecordingNetService service) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.EXPEDITION_WARNING) {
                out.add(message);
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
    void theHostSendsItsWarsAndCellsWithTheWarningsAndAgainOnlyOnAChange() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        assertEquals(1, warnings(service).size());
        CoopMessages.Message first = warnings(service).get(0);
        assertEquals(List.of(WAR), CoopHostilities.decodeSet(
                CoopMessages.optionalPayloadString(first, "hostilities", "")));
        assertEquals(List.of(new Cell("jangala", false)), CoopPatherCells.decodeSet(
                CoopMessages.optionalPayloadString(first, "cells", "")));

        hostWars.set(List.of(new Hostility("hegemony", "tritachyon", true)));
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);
        hostCells.set(List.of(new Cell("jangala", true)));
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        assertEquals(3, warnings(service).size(), "peace and the cells going to sleep are each sent");
    }

    @Test
    void aReadThatFailsKeepsTheLastSetInsteadOfClearingTheGuest() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        hostWars.set(null);
        hostCells.set(null);
        tick(replicator, CoopExpeditionWarningSync.HOST_POLL_INTERVAL_MILLIS);

        assertEquals(1, warnings(service).size(), "nothing new to say");
    }

    // ---- Guest --------------------------------------------------------------------------------

    @Test
    void theGuestShowsTheHostsWarsTheFirstSetWithoutAMessageAndLaterOnesWithOne() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.setWorldNewsWorlds(null, () -> null);

        replicator.handle(message(1L, List.of(WAR), List.of()));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        assertEquals(List.of(WAR), shownWars());
        assertEquals(List.of(true), addedWithoutMessage, "a war already running when the session began");

        Hostility another = new Hostility("luddic_church", "persean", false);
        replicator.handle(message(2L, List.of(WAR, another), List.of()));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        assertEquals(List.of(true, false), addedWithoutMessage, "a war that starts mid-session is announced");

        replicator.handle(message(3L, List.of(new Hostility("hegemony", "tritachyon", true), another), List.of()));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        CoopHostilitiesIntel heg = entry("hegemony");
        assertTrue(heg.isEnding(), "peace shows as Hostilities (Ended)");
        assertEquals("Hostilities (Ended)", heg.getName());

        replicator.handle(message(4L, List.of(another), List.of()));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        assertTrue(heg.isEnded());
        assertEquals(List.of(another), shownWars());
        assertTrue(service.sent.isEmpty(), "the guest never answers");
    }

    @Test
    void theGuestFollowsTheHostsCells() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        FakeCells cells = new FakeCells();
        replicator.setWorldNewsWorlds(null, () -> cells);

        replicator.handle(message(1L, List.of(), List.of(new Cell("jangala", false), new Cell("my_colony", true))));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        assertEquals(List.of(new Cell("jangala", false), new Cell("my_colony", true)), cells.markets);

        replicator.handle(message(2L, List.of(), List.of(new Cell("my_colony", false))));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        assertEquals(List.of(new Cell("my_colony", false)), cells.markets);
    }

    @Test
    void theGuestTakesTheHostsCellIncidentOnce() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        FakeCells cells = new FakeCells();
        replicator.setWorldNewsWorlds(null, () -> cells);
        // No clock on the test sector reads as 0, so an incident at 0 is news.
        Cell sabotaged = new Cell("my_colony", false,
                new CoopPatherCells.Incident("INDUSTRY_SABOTAGE", true, "heavyindustry", 0L, 90L * 86_400_000L, 0));

        replicator.handle(message(1L, List.of(), List.of(sabotaged)));
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);
        tick(replicator, CoopExpeditionWarningSync.GUEST_RECONCILE_INTERVAL_MILLIS);

        assertEquals(List.of("my_colony fresh"), cells.incidents);
        assertEquals(List.of(sabotaged), replicator.desiredPatherCells());
    }

    @Test
    void aMalformedSetIsDroppedAndTheWarningsStillArrive() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.handle(message(1L, List.of(WAR), List.of(new Cell("jangala", false))));

        replicator.handle(new CoopMessages.Message(CoopMessages.Type.EXPEDITION_WARNING, "session-a", 2L, 0L,
                "{\"warnings\":\"\",\"hostilities\":\"broken\",\"cells\":\"broken\"}"));

        assertEquals(List.of(WAR), replicator.desiredHostilities(), "the last good set stays");
        assertEquals(List.of(new Cell("jangala", false)), replicator.desiredPatherCells());
    }

    @Test
    void aMessageFromAnOlderHostReadsAsNoWarsAndNoCells() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopCampaignReplicator replicator = new CoopCampaignReplicator(service, activeGuestSession(), now::get);
        replicator.handle(message(1L, List.of(WAR), List.of(new Cell("jangala", false))));

        replicator.handle(new CoopMessages.Message(CoopMessages.Type.EXPEDITION_WARNING, "session-a", 2L, 0L,
                "{\"warnings\":\"\"}"));

        assertTrue(replicator.desiredHostilities().isEmpty());
        assertTrue(replicator.desiredPatherCells().isEmpty());
    }

    @Test
    void theHostIgnoresASetSentToIt() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopCampaignReplicator replicator = host(service);

        replicator.handle(message(1L, List.of(WAR), List.of(new Cell("jangala", false))));

        assertTrue(replicator.desiredHostilities().isEmpty());
        assertFalse(intel.stream().anyMatch(i -> i instanceof CoopHostilitiesIntel));
    }

    private static CoopMessages.Message message(long seq, List<Hostility> wars, List<Cell> cells) {
        return CoopMessages.expeditionWarning("session-a", seq, 0L, "", "",
                CoopHostilities.encodeSet(wars), CoopPatherCells.encodeSet(cells));
    }

    private List<Hostility> shownWars() {
        List<Hostility> out = new ArrayList<>();
        for (IntelInfoPlugin item : intel) {
            if (item instanceof CoopHostilitiesIntel entry && !entry.isEnded()) {
                out.add(entry.toRecord());
            }
        }
        return out;
    }

    private CoopHostilitiesIntel entry(String oneId) {
        for (IntelInfoPlugin item : intel) {
            if (item instanceof CoopHostilitiesIntel entry && entry.toRecord().oneId().equals(oneId)) {
                return entry;
            }
        }
        throw new AssertionError("no entry for " + oneId);
    }

    private static final class FakeCells implements CoopPatherCells.World {
        final List<Cell> markets = new ArrayList<>();
        final List<String> incidents = new ArrayList<>();

        @Override
        public List<Cell> local() {
            return new ArrayList<>(markets);
        }

        @Override
        public void add(Cell record) {
            markets.add(record);
        }

        @Override
        public void update(Cell record) {
            markets.replaceAll(c -> c.marketId().equals(record.marketId()) ? record : c);
        }

        @Override
        public void remove(Cell record) {
            markets.removeIf(c -> c.marketId().equals(record.marketId()));
        }

        @Override
        public void incident(Cell record, boolean fresh) {
            incidents.add(record.marketId() + (fresh ? " fresh" : " recorded"));
            markets.replaceAll(c -> c.marketId().equals(record.marketId()) ? record : c);
        }

        @Override
        public int endLocalVanilla() {
            return 0;
        }
    }
}
