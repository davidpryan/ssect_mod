package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import com.fs.starfarer.api.combat.ShipHullSpecAPI;
import com.fs.starfarer.api.combat.ShipSystemSpecAPI;
import com.fs.starfarer.api.loading.FighterWingSpecAPI;
import com.fs.starfarer.api.loading.HullModSpecAPI;
import com.fs.starfarer.api.loading.MissileSpecAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import coop.util.CoopLog;
import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;

/**
 * The battle view's content check, in the game: with {@value #PROPERTY} on, every weapon, hull,
 * fighter wing, ship system and hullmod the game has loaded (vanilla and mods alike) goes through
 * {@link JointViewContent}'s rules on game load, using the view's own sprite and barrel lookups;
 * then the first battle (the refit screen's simulator is enough) fires one real shot of every
 * weapon and reads every ship there through the view's capture ({@link JointViewCheckCombatPlugin}).
 *
 * <p>The report goes to {@code saves/common/coop_viewcheck.json.data} and its summary and every
 * warning to the log; the bridge's {@code viewcheck} verb returns it. Nothing in the game changes:
 * the test shots are removed one frame after they appear, away from every ship. Off by default.
 */
public final class JointViewCheck {

    public static final String PROPERTY = "coop.viewcheck";
    public static final String REPORT = "coop_viewcheck.json";
    private static final int LOG_LINES = 250;
    /** Past this many findings the report keeps only the notes, warnings and failures. */
    static final int MAX_ROWS = 3_000;

    private static volatile boolean dataDone;
    private static volatile JSONObject dataReport;
    private static volatile JSONObject combatReport;

    private JointViewCheck() {
    }

    public static boolean enabled() {
        String v = System.getProperty(PROPERTY);
        if (v == null) {
            return false;
        }
        String t = v.trim().toLowerCase(Locale.ROOT);
        return !t.isEmpty() && !t.equals("0") && !t.equals("false") && !t.equals("off") && !t.equals("no");
    }

    /** From the mod plugin's game load: the data sweep, once per game start, when switched on. */
    public static void onGameLoad() {
        if (!enabled() || dataDone) {
            return;
        }
        dataDone = true;
        try {
            runData();
        } catch (Throwable ex) {
            CoopLog.warn(JointViewCheck.class, "Coop view check could not run its data sweep", ex);
        }
    }

    /** The data sweep now, whatever the flag says (the bridge verb). */
    public static JSONObject runData() {
        JointViewSprites sprites = new JointViewSprites();
        List<JointViewContent.Finding> all = sweep(Global.getSettings(), sprites);
        JSONObject json = toJson("data", all);
        dataReport = json;
        log("data", all);
        write();
        return json;
    }

    /** From the combat half: its findings join the report, with where the battle was. */
    static void combatDone(List<JointViewContent.Finding> all, String where) {
        JSONObject json = toJson("combat", all);
        try {
            json.put("where", where == null ? "" : where);
        } catch (Exception ex) {
            // JSONException only on a null key
        }
        combatReport = json;
        log(where == null || where.isEmpty() ? "combat" : "combat, " + where, all);
        write();
    }

    /** Both parts so far, for the bridge. */
    public static JSONObject report() {
        JSONObject out = new JSONObject();
        try {
            out.put("enabled", enabled());
            out.put("data", dataReport == null ? JSONObject.NULL : dataReport);
            out.put("combat", combatReport == null ? JSONObject.NULL : combatReport);
        } catch (Exception ex) {
            // JSONException only on non-finite numbers, which there are none of
        }
        return out;
    }

    // ---- the data sweep --------------------------------------------------------------------------

    static List<JointViewContent.Finding> sweep(SettingsAPI settings, JointViewSprites sprites) {
        Predicate<String> loads = name -> sprites.get(name) != null;
        List<JointViewContent.Finding> all = new ArrayList<>();
        for (WeaponSpecAPI w : settings.getAllWeaponSpecs()) {
            try {
                all.addAll(JointViewContent.weapon(weaponFacts(w, sprites), loads));
            } catch (Throwable ex) {
                all.add(broken("weapon", w == null ? "?" : w.getWeaponId(), ex));
            }
        }
        for (ShipHullSpecAPI h : settings.getAllShipHullSpecs()) {
            try {
                all.addAll(JointViewContent.hull(hullFacts(settings, h), loads));
            } catch (Throwable ex) {
                all.add(broken("hull", h == null ? "?" : h.getHullId(), ex));
            }
        }
        for (FighterWingSpecAPI w : settings.getAllFighterWingSpecs()) {
            try {
                String sprite = w.getVariant() == null || w.getVariant().getHullSpec() == null ? ""
                        : w.getVariant().getHullSpec().getSpriteName();
                all.addAll(JointViewContent.wing(new JointViewContent.WingFacts(w.getId(), w.getWingName(), sprite,
                        w.getNumFighters()), loads));
            } catch (Throwable ex) {
                all.add(broken("wing", w == null ? "?" : w.getId(), ex));
            }
        }
        for (ShipSystemSpecAPI s : settings.getAllShipSystemSpecs()) {
            try {
                all.addAll(JointViewContent.system(new JointViewContent.SystemFacts(s.getId(), s.getName(), s.isToggle(),
                        "")));
            } catch (Throwable ex) {
                all.add(broken("system", s == null ? "?" : s.getId(), ex));
            }
        }
        int hullmods = 0;
        for (HullModSpecAPI m : settings.getAllHullModSpecs()) {
            if (m != null) {
                hullmods++;
            }
        }
        all.add(new JointViewContent.Finding("hullmod", "*", hullmods + " hullmods", JointViewContent.Level.OK,
                "the HUD reads what they change from the ship in battle: shield type, bays, ammo, range, speed"));
        return all;
    }

    private static JointViewContent.WeaponFacts weaponFacts(WeaponSpecAPI w, JointViewSprites sprites) {
        Object proj = w.getProjectileSpec();
        String shot = w.isBeam() ? "beam" : proj instanceof MissileSpecAPI ? "missile"
                : proj instanceof ProjectileSpecAPI ? "projectile" : "none";
        String spawnType = "";
        String bullet = "";
        String missileSprite = "";
        boolean explodes = false;
        List<String> scripts = new ArrayList<>();
        addScript(scripts, w.getEveryFrameClassName());
        if (proj instanceof ProjectileSpecAPI p) {
            spawnType = p.getSpawnType() == null ? "" : p.getSpawnType().name();
            bullet = p.getBulletSpriteName() == null ? "" : p.getBulletSpriteName();
            explodes = behavior(p.getBehaviorJSON()).equals("PROXIMITY_FUSE");
            addScript(scripts, p.getOnHitClassName());
            addScript(scripts, p.getOnFireClassName());
        } else if (proj instanceof MissileSpecAPI m) {
            missileSprite = m.getHullSpec() == null ? "" : m.getHullSpec().getSpriteName();
            explodes = m.getExplosionSpec() != null || behavior(m.getBehaviorJSON()).equals("PROXIMITY_FUSE");
            addScript(scripts, m.getOnHitClassName());
            addScript(scripts, m.getOnFireClassName());
        }
        JointViewSprites.Barrel barrel = sprites.barrel(w.getWeaponId());
        return new JointViewContent.WeaponFacts(w.getWeaponId(), w.getWeaponName(),
                w.getType() == null ? "" : w.getType().name(), w.getSize() == null ? "" : w.getSize().name(), shot,
                spawnType, bullet, missileSprite, w.getTurretSpriteName(), w.getHardpointSpriteName(), barrel.file(),
                barrel.turret(), barrel.hardpoint(), explodes, String.join(", ", scripts), w.usesAmmo(),
                w.usesAmmo() ? w.getMaxAmmo() : 0);
    }

    private static JointViewContent.HullFacts hullFacts(SettingsAPI settings, ShipHullSpecAPI h) {
        String systemName = null;
        if (h.getShipSystemId() != null && !h.getShipSystemId().isEmpty()) {
            systemName = systemName(settings, h.getShipSystemId());
        }
        String defenseName = null;
        if (h.getShipDefenseId() != null && !h.getShipDefenseId().isEmpty()) {
            defenseName = systemName(settings, h.getShipDefenseId());
        }
        List<String> missing = new ArrayList<>();
        Map<String, String> builtIn = h.getBuiltInWeapons();
        if (builtIn != null) {
            for (String id : builtIn.values()) {
                WeaponSpecAPI spec = null;
                try {
                    spec = settings.getWeaponSpec(id);
                } catch (Throwable ex) {
                    spec = null;
                }
                if (spec == null && !missing.contains(id)) {
                    missing.add(id);
                }
            }
        }
        boolean station = h.getHints() != null && h.getHints().contains(ShipHullSpecAPI.ShipTypeHints.STATION);
        boolean module = h.getHints() != null && h.getHints().contains(ShipHullSpecAPI.ShipTypeHints.MODULE);
        return new JointViewContent.HullFacts(h.getHullId(), h.getHullName(), h.getSpriteName(),
                h.getShieldType() == null ? "" : h.getShieldType().name(), h.getShipSystemId(), systemName,
                h.getShipDefenseId(), defenseName, h.getFighterBays(), missing, station, module);
    }

    private static String systemName(SettingsAPI settings, String id) {
        try {
            ShipSystemSpecAPI spec = settings.getShipSystemSpec(id);
            return spec == null ? null : spec.getName();
        } catch (Throwable ex) {
            return null;
        }
    }

    private static String behavior(JSONObject json) {
        return json == null ? "" : json.optString("behavior", "");
    }

    private static void addScript(List<String> scripts, String className) {
        if (className == null || className.isBlank()) {
            return;
        }
        int dot = className.lastIndexOf('.');
        scripts.add(dot >= 0 ? className.substring(dot + 1) : className);
    }

    static JointViewContent.Finding broken(String kind, String id, Throwable ex) {
        return new JointViewContent.Finding(kind, id == null ? "?" : id, "", JointViewContent.Level.FAIL,
                "could not be read: " + ex.getClass().getSimpleName() + ": " + ex.getMessage());
    }

    // ---- output ----------------------------------------------------------------------------------

    static JSONObject toJson(String part, List<JointViewContent.Finding> all) {
        JSONObject out = new JSONObject();
        try {
            out.put("part", part);
            out.put("atMillis", System.currentTimeMillis());
            out.put("summary", JointViewContent.summary(all));
            JSONArray rows = new JSONArray();
            boolean skipOk = all.size() > MAX_ROWS; // writeJSONToCommon refuses files over 1 MB
            out.put("okRowsLeftOut", skipOk);
            for (JointViewContent.Finding f : all) {
                if (skipOk && f.level() == JointViewContent.Level.OK) {
                    continue;
                }
                JSONObject row = new JSONObject();
                row.put("kind", f.kind());
                row.put("id", f.id());
                row.put("name", f.name());
                row.put("level", f.level().name().toLowerCase(Locale.ROOT));
                row.put("what", f.what());
                rows.put(row);
            }
            out.put("findings", rows);
        } catch (Exception ex) {
            // JSONException only on non-finite numbers, which there are none of
        }
        return out;
    }

    private static void log(String part, List<JointViewContent.Finding> all) {
        CoopLog.info(JointViewCheck.class, "Coop view check (" + part + "): " + JointViewContent.summary(all));
        int lines = 0;
        for (JointViewContent.Finding f : all) {
            if (f.level() == JointViewContent.Level.WARN || f.level() == JointViewContent.Level.FAIL) {
                if (lines++ >= LOG_LINES) {
                    CoopLog.info(JointViewCheck.class, "Coop view check: more in saves/common/" + REPORT + ".data");
                    break;
                }
                CoopLog.info(JointViewCheck.class, "Coop view check " + f.level().name().toLowerCase(Locale.ROOT) + ": "
                        + f.kind() + " " + f.id() + (f.name().isEmpty() ? "" : " (" + f.name() + ")") + ": " + f.what());
            }
        }
    }

    private static void write() {
        try {
            Global.getSettings().writeJSONToCommon(REPORT, report(), false);
            CoopLog.info(JointViewCheck.class, "Coop view check wrote saves/common/" + REPORT + ".data");
        } catch (Throwable ex) {
            // writeJSONToCommon declares IOException; the script classloader forbids naming it.
            CoopLog.warn(JointViewCheck.class, "Coop view check could not write its report", ex);
        }
    }
}
