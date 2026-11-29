package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The battle view's content rules: how each weapon, hull, wing and system is shown, and what is missing. */
class JointViewContentTest {

    private static final Predicate<String> ALL_LOAD = s -> true;
    private static final Predicate<String> NONE_LOAD = s -> false;

    private static JointViewContent.WeaponFacts gun(String shot, String spawnType, String bullet, String missile) {
        return new JointViewContent.WeaponFacts("lightmg", "Light Machine Gun", "BALLISTIC", "SMALL", shot, spawnType,
                bullet, missile, "graphics/weapons/lmg_t.png", "graphics/weapons/lmg_h.png", true,
                "graphics/weapons/lmg_t_barrel.png", "", false, "", false, 0);
    }

    private static List<JointViewContent.Level> levels(List<JointViewContent.Finding> findings) {
        return findings.stream().map(JointViewContent.Finding::level).toList();
    }

    private static boolean says(List<JointViewContent.Finding> findings, JointViewContent.Level level, String words) {
        return findings.stream().anyMatch(f -> f.level() == level && f.what().contains(words));
    }

    // ---- shots -----------------------------------------------------------------------------------

    @Test
    void plasmaIsAGlowSpritedShotsUseTheSpriteAndTheRestAreStreaks() {
        assertEquals('g', JointViewContent.shotKind("PLASMA", "graphics/missiles/shell.png"), "plasma wins over a sprite");
        assertEquals('g', JointViewContent.shotKind("PLASMA", null));
        assertEquals('s', JointViewContent.shotKind("BALLISTIC", "graphics/missiles/shell_large_blue.png"));
        assertEquals('s', JointViewContent.shotKind(null, "graphics/missiles/shell.png"));
        assertEquals('b', JointViewContent.shotKind("BALLISTIC_AS_BEAM", ""));
        assertEquals('b', JointViewContent.shotKind("BALLISTIC_AS_BEAM", null));
    }

    // ---- weapons ---------------------------------------------------------------------------------

    @Test
    void aPlainGunIsAllOk() {
        List<JointViewContent.Finding> out = JointViewContent.weapon(gun("projectile", "BALLISTIC_AS_BEAM", "", null),
                ALL_LOAD);
        assertEquals(List.of(JointViewContent.Level.OK), levels(out));
        assertTrue(says(out, JointViewContent.Level.OK, "two-colour streak"));
        assertEquals("weapon", out.get(0).kind());
        assertEquals("lightmg", out.get(0).id());
    }

    @Test
    void eachShotKindSaysHowItIsDrawn() {
        assertTrue(says(JointViewContent.weapon(gun("projectile", "PLASMA", "", null), ALL_LOAD),
                JointViewContent.Level.OK, "glowing ball"));
        assertTrue(says(JointViewContent.weapon(gun("projectile", "BALLISTIC", "graphics/x.png", null), ALL_LOAD),
                JointViewContent.Level.OK, "bullet sprite"));
        assertTrue(says(JointViewContent.weapon(gun("beam", "", null, null), ALL_LOAD),
                JointViewContent.Level.OK, "beam"));
        assertTrue(says(JointViewContent.weapon(gun("missile", "", null, "graphics/missiles/harpoon.png"), ALL_LOAD),
                JointViewContent.Level.OK, "missile"));
    }

    @Test
    void aSpriteThatDoesNotLoadIsAWarning() {
        Predicate<String> mountsOnly = s -> s.contains("lmg");
        List<JointViewContent.Finding> bullet = JointViewContent.weapon(
                gun("projectile", "BALLISTIC", "graphics/missing.png", null), mountsOnly);
        assertTrue(says(bullet, JointViewContent.Level.WARN, "bullet sprite graphics/missing.png"));

        List<JointViewContent.Finding> missile = JointViewContent.weapon(gun("missile", "", null, "graphics/gone.png"),
                mountsOnly);
        assertTrue(says(missile, JointViewContent.Level.WARN, "missile sprite graphics/gone.png does not load"));
        List<JointViewContent.Finding> unseen = JointViewContent.weapon(gun("missile", "", null, ""), mountsOnly);
        assertTrue(says(unseen, JointViewContent.Level.NOTE, "missile with no sprite of its own"),
                "a missile the game itself gives no picture is a note, not a warning");
        assertTrue(levels(unseen).stream().noneMatch(l -> l == JointViewContent.Level.WARN));

        List<JointViewContent.Finding> bare = JointViewContent.weapon(gun("projectile", "BALLISTIC_AS_BEAM", "", null),
                NONE_LOAD);
        assertTrue(says(bare, JointViewContent.Level.WARN, "no mount sprite loads"));
        assertTrue(says(bare, JointViewContent.Level.WARN, "turret barrel sprite"));
    }

    @Test
    void oneMissingMountIsOnlyANote() {
        Predicate<String> turretOnly = s -> !s.contains("_h.png");
        List<JointViewContent.Finding> out = JointViewContent.weapon(gun("projectile", "BALLISTIC_AS_BEAM", "", null),
                turretOnly);
        assertTrue(says(out, JointViewContent.Level.NOTE, "hardpoint sprite does not load"));
        assertTrue(levels(out).stream().noneMatch(l -> l == JointViewContent.Level.WARN));
    }

    @Test
    void noWpnFileMeansNoBarrels() {
        JointViewContent.WeaponFacts w = new JointViewContent.WeaponFacts("odd", "Odd Gun", "ENERGY", "MEDIUM",
                "projectile", "BALLISTIC_AS_BEAM", "", null, "t.png", "h.png", false, null, null, false, "", false, 0);
        assertTrue(says(JointViewContent.weapon(w, ALL_LOAD), JointViewContent.Level.WARN, "no data/weapons/odd.wpn"));
    }

    @Test
    void noNameOddSpawnScriptsAndUncountedAmmoAreFlagged() {
        JointViewContent.WeaponFacts w = new JointViewContent.WeaponFacts("x", " ", "ENERGY", "SMALL", "projectile",
                "OTHER", "", null, "t.png", "h.png", true, "", "", true, "on-hit coop.Thing", true, 0);
        List<JointViewContent.Finding> out = JointViewContent.weapon(w, ALL_LOAD);
        assertTrue(says(out, JointViewContent.Level.WARN, "no name"));
        assertTrue(says(out, JointViewContent.Level.NOTE, "spawn type OTHER"));
        assertTrue(says(out, JointViewContent.Level.OK, "area explosion"));
        assertTrue(says(out, JointViewContent.Level.NOTE, "custom script (on-hit coop.Thing)"));
        assertTrue(says(out, JointViewContent.Level.WARN, "uses ammo but has no maximum"));
    }

    @Test
    void baysAndSystemSlotsNeedNoNameOrMount() {
        JointViewContent.WeaponFacts bay = new JointViewContent.WeaponFacts("fighter_bay", null, "LAUNCH_BAY", "",
                "none", null, null, null, null, null, false, null, null, false, null, false, 0);
        assertEquals(List.of(), JointViewContent.weapon(bay, NONE_LOAD), "a launch bay has nothing to check");

        JointViewContent.WeaponFacts deco = new JointViewContent.WeaponFacts("deco", "Antenna", "DECORATIVE", "SMALL",
                "none", null, null, null, null, null, true, null, null, false, null, false, 0);
        assertEquals(List.of(), JointViewContent.weapon(deco, NONE_LOAD),
                "a decorative piece that fires nothing and has no sprite is invisible in the game too");

        JointViewContent.WeaponFacts unarmed = new JointViewContent.WeaponFacts("tool", "Tool", "ENERGY", "SMALL",
                "none", null, null, null, "t.png", "h.png", true, null, null, false, null, false, 0);
        assertTrue(says(JointViewContent.weapon(unarmed, ALL_LOAD), JointViewContent.Level.NOTE, "fires nothing"));
    }

    // ---- where the battle half runs ---------------------------------------------------------------

    @Test
    void theBattleHalfNeverRunsInTheMainMenusBackgroundBattle() {
        // The main menu's battle counts as a simulation and starts before any save is loaded.
        assertNull(JointViewCheckCombatPlugin.where(true, true, false, false));
        assertNull(JointViewCheckCombatPlugin.where(true, true, false, true), "not even when the bridge armed it");
        assertEquals("Simulator", JointViewCheckCombatPlugin.where(false, true, false, false));
        assertEquals("mission", JointViewCheckCombatPlugin.where(false, false, true, false));
        assertNull(JointViewCheckCombatPlugin.where(false, false, false, false), "a campaign battle is left alone");
        assertEquals("campaign battle (bridge)", JointViewCheckCombatPlugin.where(false, false, false, true));
    }

    // ---- hulls, wings, systems -------------------------------------------------------------------

    private static JointViewContent.HullFacts hull(String sprite, String name, String shield, String systemName,
                                                   List<String> missing) {
        return new JointViewContent.HullFacts("onslaught", name, sprite, shield, "burndrive", systemName, "", null, 0,
                missing, false, false);
    }

    @Test
    void aGoodHullIsOneOkLine() {
        List<JointViewContent.Finding> out = JointViewContent.hull(
                hull("graphics/ships/onslaught.png", "Onslaught", "FRONT", "Burn Drive", List.of()), ALL_LOAD);
        assertEquals(1, out.size());
        assertEquals(JointViewContent.Level.OK, out.get(0).level());
        assertEquals("ship, front shield, system Burn Drive", out.get(0).what());

        JointViewContent.HullFacts station = new JointViewContent.HullFacts("station1", "Orbital Station", "s.png",
                "OMNI", "", null, "", null, 4, List.of(), true, false);
        assertEquals("station, omni shield, 4 fighter bays", JointViewContent.hull(station, ALL_LOAD).get(0).what());
        JointViewContent.HullFacts module = new JointViewContent.HullFacts("station1_mod", "Module", "m.png",
                "PHASE", "", null, "phasecloak", "Phase Cloak", 0, null, false, true);
        assertEquals("module, phase cloak", JointViewContent.hull(module, ALL_LOAD).get(0).what());
    }

    @Test
    void hullProblemsAreEachNamed() {
        List<JointViewContent.Finding> out = JointViewContent.hull(
                hull("", "", "WEIRD", null, List.of("ghostgun")), ALL_LOAD);
        assertTrue(says(out, JointViewContent.Level.FAIL, "hull sprite does not load"));
        assertTrue(says(out, JointViewContent.Level.WARN, "no name"));
        assertTrue(says(out, JointViewContent.Level.WARN, "shield type WEIRD"));
        assertTrue(says(out, JointViewContent.Level.WARN, "system burndrive has no spec"));
        assertTrue(says(out, JointViewContent.Level.WARN, "built-in weapon ghostgun"));
        assertTrue(levels(out).stream().noneMatch(l -> l == JointViewContent.Level.OK));

        JointViewContent.HullFacts noDefense = new JointViewContent.HullFacts("h", "H", "h.png", "NONE", "", null,
                "mystery", " ", 0, List.of(), false, false);
        assertTrue(says(JointViewContent.hull(noDefense, ALL_LOAD), JointViewContent.Level.WARN, "defense mystery"));
    }

    @Test
    void wingsAndSystems() {
        assertEquals("2 fighters", JointViewContent.wing(new JointViewContent.WingFacts("talon_wing", "Talon", "t.png", 2),
                ALL_LOAD).get(0).what());
        List<JointViewContent.Finding> bad = JointViewContent.wing(new JointViewContent.WingFacts("w", "", "", 0),
                ALL_LOAD);
        assertEquals(Set.of(JointViewContent.Level.FAIL, JointViewContent.Level.WARN), Set.copyOf(levels(bad)));
        assertTrue(says(bad, JointViewContent.Level.WARN, "0/0"));

        List<JointViewContent.Finding> toggle = JointViewContent.system(
                new JointViewContent.SystemFacts("phasecloak", "Phase Cloak", true, ""));
        assertEquals(List.of(JointViewContent.Level.OK), levels(toggle));
        assertTrue(toggle.get(0).what().endsWith("(a toggle)"));
        List<JointViewContent.Finding> scripted = JointViewContent.system(
                new JointViewContent.SystemFacts("x", null, false, "com.x.Stats"));
        assertEquals(List.of(JointViewContent.Level.WARN, JointViewContent.Level.NOTE), levels(scripted));
    }

    @Test
    void theSummaryCountsEachLevel() {
        List<JointViewContent.Finding> all = List.of(
                new JointViewContent.Finding("weapon", "a", null, JointViewContent.Level.OK, null),
                new JointViewContent.Finding("weapon", "b", "B", JointViewContent.Level.OK, "x"),
                new JointViewContent.Finding("hull", "c", "C", JointViewContent.Level.NOTE, "x"),
                new JointViewContent.Finding("hull", "d", "D", JointViewContent.Level.FAIL, "x"));
        assertEquals("4 checks: 2 ok, 1 notes, 0 warnings, 1 failures", JointViewContent.summary(all));
        assertEquals("", all.get(0).name());
        assertEquals("", all.get(0).what());
    }
}
