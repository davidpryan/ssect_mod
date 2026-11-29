package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignClockAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.econ.Industry;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.LuddicPathCellsIntel.IncidentType;
import coop.testing.ApiProxies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guest's copy of a Pather cell taking the host's incident: what it records, how it ages, and
 * when vanilla's feed line goes out. Vanilla's class reads three settings in its static block, which
 * the white settings proxy answers with zero.
 */
class CoopMirroredCellsIntelTest {

    private static final long DAY = CoopPatherCells.DAY_MILLIS;

    private boolean playerOwned = true;
    private boolean inRelayRange;
    private final List<Object> sent = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Global.setSettings(ApiProxies.whiteSettings());
        CampaignClockAPI clock = proxy(CampaignClockAPI.class, (m, a) -> switch (m) {
            // One second of advance is one day, so a test can count days.
            case "convertToDays" -> a[0];
            default -> null;
        });
        IntelManagerAPI intel = proxy(IntelManagerAPI.class, (m, a) -> switch (m) {
            case "isPlayerInRangeOfCommRelay" -> inRelayRange;
            default -> null;
        });
        Global.setSector(proxy(SectorAPI.class, (m, a) -> switch (m) {
            case "getClock" -> clock;
            case "getIntelManager" -> intel;
            default -> null;
        }));
    }

    @AfterEach
    void tearDown() {
        Global.setSector(null);
        Global.setSettings(null);
    }

    private CoopMirroredCellsIntel copy() {
        MarketAPI market = proxy(MarketAPI.class, (m, a) -> switch (m) {
            case "getId" -> "my_colony";
            case "getFactionId" -> "hegemony";
            case "isPlayerOwned" -> playerOwned;
            case "isInEconomy" -> true;
            case "addCondition" -> "pather_cells";
            default -> null;
        });
        return new CoopMirroredCellsIntel(market, false) {
            @Override
            public void sendUpdateIfPlayerHasIntel(Object listInfoParam, boolean onlyIfImportant) {
                sent.add(listInfoParam);
            }
        };
    }

    private static Industry industry(String id) {
        return proxy(Industry.class, (m, a) -> "getId".equals(m) ? id : null);
    }

    @Test
    void aSabotageIsRecordedAsVanillaRecordsItsOwn() {
        CoopMirroredCellsIntel cells = copy();
        long now = 500 * DAY;

        cells.recordHostIncident(IncidentType.INDUSTRY_SABOTAGE, true, industry("heavyindustry"), 2f);

        assertEquals(new CoopPatherCells.Incident("INDUSTRY_SABOTAGE", true, "heavyindustry", now - 2 * DAY, 0L, 0),
                cells.incidentRecord(now));
        cells.recordHostIncident(IncidentType.REDUCED_STABILITY, false, null, 0f);
        assertEquals("", cells.incidentRecord(now).industryId());
        assertTrue(!cells.incidentRecord(now).succeeded());
    }

    @Test
    void theIncidentAgesAndIsForgottenAfter180DaysAndTheDisruptionCountsDown() {
        CoopMirroredCellsIntel cells = copy();
        cells.recordHostIncident(IncidentType.REDUCED_STABILITY, true, null, 170f);
        cells.makeSleeper(30f);

        cells.advanceImpl(5f);
        assertEquals(25f, cells.getSleeperTimeout(), 1e-4);
        assertEquals(1000 * DAY - 175 * DAY, cells.incidentRecord(1000 * DAY).at(),
                "aged five days, through the sleeper spell too");

        cells.advanceImpl(6f);
        assertNull(cells.incidentRecord(1000 * DAY));
    }

    @Test
    void theFeedLineGoesOutOnVanillasConditions() {
        CoopMirroredCellsIntel colony = copy();
        colony.recordHostIncident(IncidentType.REDUCED_STABILITY, true, null, 0f);
        colony.announceIncident();
        assertEquals(List.of(LuddicPathCellsIntel.INCIDENT_HAPPENED), sent, "a player colony always hears");

        sent.clear();
        playerOwned = false;
        CoopMirroredCellsIntel npc = copy();
        npc.recordHostIncident(IncidentType.INDUSTRY_SABOTAGE, true, industry("heavyindustry"), 0f);
        npc.announceIncident();
        assertTrue(sent.isEmpty(), "an NPC market out of relay range is not heard from");

        inRelayRange = true;
        npc.announceIncident();
        npc.recordHostIncident(IncidentType.REDUCED_STABILITY, true, null, 0f);
        npc.announceIncident();
        npc.recordHostIncident(IncidentType.INDUSTRY_SABOTAGE, true, null, 0f);
        npc.announceIncident();
        assertEquals(1, sent.size(),
                "in range a sabotage is heard; unrest on an NPC market is not; a sabotage with no industry has no line");
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type, Answer answer) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> {
            switch (m.getName()) {
                case "hashCode":
                    return System.identityHashCode(p);
                case "equals":
                    return p == a[0];
                case "toString":
                    return type.getSimpleName();
                default:
                    Object value = answer.answer(m.getName(), a);
                    return value != null ? value : defaultValue(m.getReturnType());
            }
        });
    }

    private interface Answer {
        Object answer(String method, Object[] args);
    }
}
