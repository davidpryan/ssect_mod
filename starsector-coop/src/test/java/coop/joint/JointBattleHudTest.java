package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The battle view's loadout records, the HUD's text, and where its two maps sit. */
class JointBattleHudTest {

    private static JointViewFrame.Header header() {
        return new JointViewFrame.Header("b1", 4L, 1_000L, 2_000L, false, 12_000f, 16_000f, 2, 1);
    }

    private static JointViewFrame.Ship ship(int n, float x, float y, String flags) {
        return new JointViewFrame.Ship(n, x, y, 90f, 0f, 0f, 80, 40, 15, flags, 100, 0f, 0f, new float[0]);
    }

    private static JointViewFrame.Status status(char shield, boolean on, int peak, boolean boost) {
        return new JointViewFrame.Status(8_200, 10_000, 64, 3_000, 10_000, 1_500, shield, on, 34, 0, peak, 150,
                boost, false);
    }

    private static JointViewFrame.Arm arm(int group, String id, char type, int ammo, int max, int cd, int range,
                                          String flags) {
        return new JointViewFrame.Arm(group, id, type, ammo, max, cd, range, 150, 0, -1, flags);
    }

    /** Group 1: two Heavy Maulers and a beam; group 2: a Harpoon pod on autofire. */
    private static JointViewFrame.Pilot pilot(int selected, JointViewFrame.Status status, List<JointViewFrame.Wing> wings) {
        return new JointViewFrame.Pilot(2, 70, 85, "Burn Drive", 'r', 0, 0, 0, selected,
                List.of(new JointViewFrame.Group(3, false), new JointViewFrame.Group(1, true)), 5, List.of(), status,
                List.of(arm(0, "heavymauler", 'b', 30, 40, 0, 1_000, ""),
                        arm(0, "heavymauler", 'b', 7, 40, 55, 1_000, "f"),
                        arm(0, "gravitonbeam|x", 'e', 0, 0, 0, 600, "bd"),
                        arm(1, "harpoon", 'm', 2, 4, 0, 2_500, "")),
                wings);
    }

    private static JointViewFrame frame(JointViewFrame.Pilot pilot, List<JointViewFrame.Ship> ships) {
        return new JointViewFrame(header(), null, List.of(), List.of(), List.of(), List.of(), ships, pilot, List.of(),
                List.of(), List.of(), List.of(), List.of());
    }

    // ---- wire ------------------------------------------------------------------------------------

    @Test
    void theLoadoutRecordsRoundTrip() {
        JointViewFrame.Pilot p = pilot(0, status('o', true, 95, true),
                List.of(new JointViewFrame.Wing("Broadsword | Wing", 2, 3, 1)));
        JointViewFrame back = JointViewFrame.decode(frame(p, List.of(ship(2, 0f, 0f, "e"))).encode(0));
        assertNotNull(back);
        JointViewFrame.Pilot q = back.pilot();
        assertEquals(p.status(), q.status());
        assertEquals(p.arms(), q.arms(), "every weapon of every group, escaped ids included");
        assertEquals(p.wings(), q.wings());
        assertEquals(p.groups(), q.groups());
        assertEquals("Burn Drive", q.system());
    }

    @Test
    void theDefenceNameRidesOnTheStatusAndAnOlderStatusStillReads() {
        JointViewFrame.Status named = new JointViewFrame.Status(1, 2, 3, 4, 5, 6, 'p', true, 7, 8, 9, 10, false, true,
                "Phase | Skimmer");
        JointViewFrame.Pilot p = pilot(0, named, List.of());
        String text = frame(p, List.of(ship(2, 0f, 0f, "e"))).encode(0);
        assertEquals(named, JointViewFrame.decode(text).pilot().status(), "the name survives, a bar in it too");

        // An older host sends the K record without the name: fifteen fields.
        String older = text.replaceAll("(?m)^(K(\\|[^|\\n]*){14})\\|[^\\n]*$", "$1");
        assertTrue(older.lines().anyMatch(l -> l.startsWith("K|") && l.split("\\|", -1).length == 15), older);
        JointViewFrame.Status back = JointViewFrame.decode(older).pilot().status();
        assertNotNull(back);
        assertEquals("", back.defense());
        assertEquals(named.hull(), back.hull());
        assertTrue(back.pullBack());
    }

    @Test
    void aFighterWithoutTheLoadoutStillGivesThePilotLine() {
        JointViewFrame.Pilot old = new JointViewFrame.Pilot(2, 70, 85, "Burn Drive", 'r', 0, 0, 0, 0,
                List.of(new JointViewFrame.Group(1, false)), -1, List.of(new JointViewFrame.Gun(0, 0, 0, 0, false)));
        JointViewFrame.Pilot back = JointViewFrame.decode(frame(old, List.of()).encode(0)).pilot();
        assertNotNull(back);
        assertNull(back.status());
        assertTrue(back.arms().isEmpty());
        assertTrue(back.wings().isEmpty());
        assertTrue(JointBattleHud.weaponRows(back, id -> id, false).isEmpty(), "the panel keeps its one-line group");
        assertEquals(1, JointBattleHud.shipLines(back, ship(2, 0f, 0f, "")).size());
    }

    @Test
    void anOlderPartnerSkipsTheNewRecordsAndKeepsTheRest() {
        String text = frame(pilot(0, status('f', false, -1, false), List.of()), List.of(ship(2, 5f, 6f, "e")))
                .encode(0);
        // An older partner's decoder: drop the records it does not know, as its default branch does.
        StringBuilder older = new StringBuilder();
        for (String line : text.split("\n")) {
            if (!(line.startsWith("K|") || line.startsWith("L|") || line.startsWith("W|"))) {
                older.append(older.length() == 0 ? "" : "\n").append(line);
            }
        }
        JointViewFrame back = JointViewFrame.decode(older.toString());
        assertEquals(1, back.ships().size());
        assertNotNull(back.pilot());
        assertTrue(text.contains("\nK|") && text.contains("\nL|"));
    }

    @Test
    void theLoadoutGoesOutBeforeTheShipsSoATightBudgetKeepsIt() {
        JointViewFrame f = frame(pilot(0, status('o', false, 10, false), List.of()),
                List.of(ship(2, 0f, 0f, "e"), ship(3, 10f, 10f, ""), ship(4, 20f, 20f, "")));
        String text = f.encode(0);
        int ships = text.indexOf("\nS|");
        String tight = f.encode(ships + 4);
        JointViewFrame back = JointViewFrame.decode(tight);
        assertNotNull(back.pilot().status());
        assertEquals(4, back.pilot().arms().size());
        assertTrue(back.ships().isEmpty(), "the ships were cut, not the loadout");
    }

    @Test
    void armorIsTheWholeGridAgainstAFullGrid() {
        assertEquals(100, JointViewCapture.armorPercent(new float[][]{{50f, 50f}, {50f, 50f}}, 50f));
        assertEquals(50, JointViewCapture.armorPercent(new float[][]{{50f, 0f}, {25f, 25f}}, 50f));
        assertEquals(100, JointViewCapture.armorPercent(new float[][]{{80f}}, 50f), "over-full cells count as full");
        assertEquals(0, JointViewCapture.armorPercent(null, 50f));
        assertEquals(0, JointViewCapture.armorPercent(new float[][]{{10f}}, 0f));
        assertEquals(0, JointViewCapture.armorPercent(new float[][]{{Float.NaN}}, 10f));
    }

    // ---- weapons ---------------------------------------------------------------------------------

    @Test
    void theWeaponPanelListsEveryGroupAndMergesTheSameWeapons() {
        List<JointBattleHud.WeaponRow> rows = JointBattleHud.weaponRows(pilot(0, null, List.of()),
                id -> id.equals("heavymauler") ? "Heavy Mauler" : id.equals("harpoon") ? "Harpoon MRM" : null, false);
        assertEquals(5, rows.size());
        assertTrue(rows.get(0).header() && rows.get(0).selected());
        assertEquals("Group 1   (selected)", rows.get(0).text());
        assertEquals("2x Heavy Mauler   37/80", rows.get(1).text());
        assertEquals(0.55f, rows.get(1).cooldown(), 0.001f);
        assertTrue(rows.get(1).firing());
        assertEquals("gravitonbeam|x   DISABLED", rows.get(2).text(), "an unknown name falls back to the id");
        assertTrue(rows.get(2).disabled());
        assertEquals("Group 2   autofire", rows.get(3).text());
        assertFalse(rows.get(3).selected());
        assertEquals("Harpoon MRM   2/4", rows.get(4).text());
        assertEquals('m', rows.get(4).type());
    }

    @Test
    void aMissileWithNoAmmoCountSaysSoInsteadOfLookingEmpty() {
        JointViewFrame.Pilot p = new JointViewFrame.Pilot(2, 70, 85, "", 'r', 0, 0, 0, 0,
                List.of(new JointViewFrame.Group(2, false)), -1, List.of(), null,
                List.of(arm(0, "heatseeker", 'm', 0, 0, 0, 3_000, ""), arm(0, "lightac", 'b', 0, 0, 0, 700, "")),
                List.of());
        List<JointBattleHud.WeaponRow> rows = JointBattleHud.weaponRows(p,
                id -> id.equals("heatseeker") ? "Salamander MRM" : "Light Autocannon", false);
        assertEquals("Salamander MRM   " + JointBattleHud.NO_AMMO_LIMIT, rows.get(1).text());
        assertEquals("Light Autocannon", rows.get(2).text(), "guns without ammo stay plain");
    }

    @Test
    void shortOfRoomTheOtherGroupsFold() {
        List<JointBattleHud.WeaponRow> rows = JointBattleHud.weaponRows(pilot(1, null, List.of()), id -> id, true);
        assertEquals(3, rows.size());
        assertEquals("Group 1   3 weapons", rows.get(0).text());
        assertEquals("Group 2   autofire   (selected)", rows.get(1).text());
        assertEquals("harpoon   2/4", rows.get(2).text());
    }

    @Test
    void theTargetLineSaysWhetherTheSelectedGroupReaches() {
        JointViewFrame.Pilot p = pilot(0, null, List.of());
        assertEquals(1_000, JointBattleHud.groupReach(p), "the disabled beam does not count");
        assertEquals(2_500, JointBattleHud.groupReach(pilot(1, null, List.of())));
        JointViewFrame.Ship me = ship(2, 0f, 0f, "");
        assertEquals("Distance 900   group 1 reaches 1000: IN RANGE",
                JointBattleHud.targetLine(p, me, ship(5, 1_000f, 0f, ""), 100f));
        assertEquals("Distance 1900   group 1 reaches 1000: out of range",
                JointBattleHud.targetLine(p, me, ship(5, 0f, 2_000f, ""), 100f));
        assertEquals("", JointBattleHud.targetLine(p, me, null, 0f));
    }

    // ---- ship ------------------------------------------------------------------------------------

    @Test
    void theShipLinesReadTheShieldSystemSpeedAndPeakTime() {
        List<String> lines = JointBattleHud.shipLines(pilot(0, status('o', true, 95, true), List.of()),
                ship(2, 0f, 0f, "o"));
        assertEquals(List.of("Omni shield UP   OVERLOADED 3.4 s", "Burn Drive: ready",
                "85 / 150 su/s   ZERO-FLUX BOOST", "CR 70%   peak 1:35 left"), lines);
        assertEquals("Phase cloak off", JointBattleHud.shipLines(pilot(0, status('p', false, 0, false), List.of()),
                ship(2, 0f, 0f, "")).get(0));
        JointViewFrame.Status damper = new JointViewFrame.Status(1, 1, 1, 1, 1, 1, 'p', true, 0, 0, -1, 1, false,
                false, "Damper Field");
        assertEquals("Damper Field ON", JointBattleHud.shipLines(pilot(0, damper, List.of()), ship(2, 0f, 0f, ""))
                .get(0), "a right-click defence that is not a phase cloak goes by its own name");
        assertEquals("CR 70%   past peak: CR falling", JointBattleHud.shipLines(
                pilot(0, status('n', false, 0, false), List.of()), ship(2, 0f, 0f, "")).get(3));
        assertEquals("CR 70%   no CR loss", JointBattleHud.shipLines(
                pilot(0, status('f', false, -1, false), List.of()), ship(2, 0f, 0f, "")).get(3));
    }

    @Test
    void fightersShowEachWingAndTheOrder() {
        JointViewFrame.Status regroup = new JointViewFrame.Status(1, 1, 1, 1, 1, 1, 'f', false, 0, 0, -1, 1, false,
                true);
        List<String> lines = JointBattleHud.wingLines(pilot(0, regroup,
                List.of(new JointViewFrame.Wing("Talon Wing", 1, 2, 1), new JointViewFrame.Wing("", 3, 3, 0))), "Z");
        assertEquals(List.of("Fighters: REGROUP   (Z switches)", "  Talon Wing  1/2   1 rearming", "  wing  3/3"),
                lines);
        assertTrue(JointBattleHud.wingLines(pilot(0, regroup, List.of()), "Z").isEmpty());
    }

    // ---- maps ------------------------------------------------------------------------------------

    @Test
    void aMapKeepsItsShapeAndMapsBothWays() {
        JointBattleHud.MapFit fit = JointBattleHud.MapFit.fit(100f, 50f, 200f, 200f, 12_000f, 16_000f);
        assertEquals(200f, fit.h(), 0.001f, "the taller side fills the box");
        assertEquals(150f, fit.w(), 0.001f);
        assertEquals(125f, fit.x(), 0.001f, "and it is centred");
        float[] centre = fit.toMap(0f, 0f);
        assertEquals(200f, centre[0], 0.001f);
        assertEquals(150f, centre[1], 0.001f);
        float[] corner = fit.toMap(6_000f, 8_000f);
        assertEquals(275f, corner[0], 0.01f);
        assertEquals(250f, corner[1], 0.01f);
        float[] back = fit.toWorld(corner[0], corner[1]);
        assertEquals(6_000f, back[0], 0.5f);
        assertEquals(8_000f, back[1], 0.5f);
        assertTrue(fit.contains(200f, 150f));
        assertFalse(fit.contains(110f, 150f));
        float[] kept = fit.clamp(fit.toMap(20_000f, -20_000f));
        assertEquals(275f, kept[0], 0.01f);
        assertEquals(50f, kept[1], 0.01f);
        JointBattleHud.MapFit unknown = JointBattleHud.MapFit.fit(0f, 0f, 100f, 100f, 0f, Float.NaN);
        assertEquals(100f, unknown.w(), 0.001f, "an unreadable map size is a square");
    }

    @Test
    void aMapCanShowOneStretchOfTheBattle() {
        JointBattleHud.MapFit fit = JointBattleHud.MapFit.fit(0f, 0f, 100f, 100f,
                new JointBattleHud.Area(2_000f, -5_000f, 4_000f, 4_000f));
        float[] centre = fit.toMap(2_000f, -5_000f);
        assertEquals(50f, centre[0], 0.001f, "the area's centre is the box's centre");
        assertEquals(50f, centre[1], 0.001f);
        float[] corner = fit.toMap(4_000f, -3_000f);
        assertEquals(100f, corner[0], 0.01f);
        assertEquals(100f, corner[1], 0.01f);
        float[] back = fit.toWorld(25f, 75f);
        assertEquals(1_000f, back[0], 0.5f);
        assertEquals(-4_000f, back[1], 0.5f);
        assertTrue(fit.shows(3_000f, -6_000f));
        assertFalse(fit.shows(0f, 0f), "the map's middle is off this stretch");
    }

    @Test
    void theMapsFitTheFightingNotTheWholeBattlefield() {
        // Four ships near the bottom edge of a 12,000 x 16,000 map, as a battle starts.
        float[] xs = {-600f, 400f, 0f, 900f};
        float[] ys = {-7_000f, -6_800f, -5_200f, -5_000f};
        JointBattleHud.Area area = JointBattleHud.activeArea(xs, ys, 4, 800f, 4_000f, 1f, 12_000f, 16_000f);
        assertEquals(4_000f, area.w(), 0.01f, "the ships span 1,500 + 1,600 padding: the least span wins");
        assertEquals(4_000f, area.h(), 0.01f, "square for a square box");
        assertEquals(150f, area.cx(), 0.01f);
        assertEquals(-6_000f, area.cy(), 0.01f, "2,000 above the bottom edge: still on the map");
        JointBattleHud.MapFit fit = JointBattleHud.MapFit.fit(0f, 0f, 200f, 200f, area);
        float[] a = fit.toMap(-600f, -7_000f);
        float[] b = fit.toMap(900f, -5_000f);
        assertTrue(b[0] - a[0] > 70f, "the ships spread over a third of the minimap, not one dot: " + (b[0] - a[0]));

        JointBattleHud.Area edge = JointBattleHud.activeArea(new float[]{0f}, new float[]{-7_900f}, 1, 800f,
                4_000f, 1f, 12_000f, 16_000f);
        assertEquals(-6_000f, edge.cy(), 0.01f, "pushed back inside the map at its edge");

        JointBattleHud.Area shaped = JointBattleHud.activeArea(new float[]{-5_000f, 5_000f}, new float[]{0f, 0f}, 2,
                800f, 4_000f, 2f, 12_000f, 16_000f);
        assertEquals(11_600f, shaped.w(), 0.01f);
        assertEquals(5_800f, shaped.h(), 0.01f, "shaped 2:1 like its box");
        JointBattleHud.Area wide = JointBattleHud.activeArea(new float[]{-6_000f, 6_000f}, new float[]{0f, 0f}, 2,
                800f, 4_000f, 2f, 12_000f, 16_000f);
        assertEquals(12_000f, wide.w(), 0.01f, "never wider than the map");
        assertEquals(0f, wide.cx(), 0.01f);

        JointBattleHud.Area none = JointBattleHud.activeArea(new float[0], new float[0], 0, 800f, 4_000f, 1f,
                12_000f, 16_000f);
        assertEquals(new JointBattleHud.Area(0f, 0f, 12_000f, 16_000f), none, "nothing to fit: the whole map");
    }

    @Test
    void aMapAreaEasesTowardItsTarget() {
        JointBattleHud.Area from = new JointBattleHud.Area(0f, 0f, 4_000f, 4_000f);
        JointBattleHud.Area to = new JointBattleHud.Area(1_000f, -1_000f, 6_000f, 8_000f);
        assertEquals(new JointBattleHud.Area(500f, -500f, 5_000f, 6_000f), from.toward(to, 0.5f));
        assertEquals(to, from.toward(to, 3f));
        assertEquals(from, from.toward(null, 0.5f));
    }

    @Test
    void rangeArcSidesStopShortOfTheScreenEdge() {
        assertEquals(240f, JointBattleHud.arcSideLength(600), 0.001f);
        assertEquals(JointBattleHud.ARC_SIDE_MAX, JointBattleHud.arcSideLength(3_000), 0.001f,
                "a 3,000-unit missile's sides stop at 500");
        assertEquals(0f, JointBattleHud.arcSideLength(-5), 0.001f);
    }

    @Test
    void theMinimapSitsTopRightAndTheBattleMapBesideTheShipPanel() {
        float[] mini = JointBattleHud.minimapBox(16f, 16f, 1_400f, 900f);
        assertEquals(216f, mini[2], 0.001f, "a quarter of the shorter side");
        assertEquals(16f + 1_400f - 12f, mini[0] + mini[2], 0.001f);
        assertEquals(16f + 900f - 12f, mini[1] + mini[3], 0.001f);
        assertEquals(JointBattleHud.MINIMAP_MIN, JointBattleHud.minimapBox(0f, 0f, 400f, 300f)[2], 0.001f);
        assertEquals(JointBattleHud.MINIMAP_MAX, JointBattleHud.minimapBox(0f, 0f, 4_000f, 3_000f)[2], 0.001f);
        float[] big = JointBattleHud.battleMapBox(16f, 16f, 1_400f, 840f, 354f);
        assertEquals(370f, big[0], 0.001f);
        assertEquals(28f, big[1], 0.001f);
        assertEquals(16f + 1_400f - 12f - 370f, big[2], 0.001f);
        assertEquals(840f - 28f, big[3], 0.001f);
    }

    @Test
    void markersGrowWithHullSize() {
        assertTrue(JointBattleHud.markerSize(1, false, false) < JointBattleHud.markerSize(2, false, false));
        assertTrue(JointBattleHud.markerSize(2, false, false) < JointBattleHud.markerSize(5, false, false));
        assertTrue(JointBattleHud.markerSize(2, true, false) >= 8f, "stations stand out");
        assertTrue(JointBattleHud.markerSize(3, false, true) > JointBattleHud.markerSize(3, false, false));
        assertEquals("Nav buoy", JointBattleViewPanel.objectiveName("nav_buoy"));
        assertEquals("Sensor array", JointBattleViewPanel.objectiveName("SENSOR_ARRAY"));
    }

    @Test
    void smallFormats() {
        assertEquals("1:05", JointBattleHud.clock(65));
        assertEquals("0:00", JointBattleHud.clock(-3));
        assertEquals("3.4 s", JointBattleHud.tenths(34));
        assertEquals("12,500", JointBattleHud.num(12_500));
    }
}
