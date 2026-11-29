package coop.joint;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CollisionClass;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.MissileSpecAPI;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import coop.util.CoopLog;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The combat half of the battle view's content check ({@link JointViewCheck}): once per game launch,
 * in the first Simulator or mission battle while {@value JointViewCheck#PROPERTY} is on (a campaign
 * battle only when the bridge armed it, and never the main menu's background battle), fires one real shot of every weapon that fires shots, a
 * few at a time, at a spot clear of every ship, and checks each one the
 * way the partner would see it: the view's capture can draw it, the kind is the one the data says,
 * its sprite loads, and it survives the wire into a decoded frame. Each shot is removed the frame
 * after it appears, before it can hit anything. It also spawns one harmless area explosion (no
 * damage, no collision) and reads every ship in the battle as if a partner flew it, so the HUD's
 * records are known to read for those hulls. Beams are not fired: the engine makes them only from
 * a weapon on a ship, and they are drawn from the battle's beam list whatever weapon made them.
 *
 * <p>Weapons with their own script (an on-fire, on-hit or every-frame class, or a custom
 * behaviour) are listed but not fired, since a script may expect a weapon on a ship. Inert unless
 * the property is on or the bridge armed it ({@link #arm()}).
 */
public final class JointViewCheckCombatPlugin extends BaseEveryFrameCombatPlugin {

    static final int BATCH = 16;
    static final float START_SECONDS = 1.5f;
    /** Captures per batch, so every new shot definition has been sent (12 fresh ones a frame). */
    static final int ROUNDS = 3;
    static final float CLEAR = 900f;

    private static volatile boolean done;
    /** Set by the bridge's {@code viewcheck} verb: run once more in the next battle, of any kind. */
    private static volatile boolean armed;

    private record Pending(String weaponId, String name, char expected, CombatEntityAPI entity) {
    }

    private CombatEngineAPI engine;
    private List<WeaponSpecAPI> queue;
    private final List<Pending> pending = new ArrayList<>();
    private final List<JointViewContent.Finding> findings = new ArrayList<>();
    private final JointViewCapture capture = new JointViewCapture();
    private final JointViewSprites sprites = new JointViewSprites();
    /** Every shot definition read back off the wire so far: a type is sent once, then only repeated. */
    private final Map<Integer, JointViewFrame.ShotDef> wireDefs = new HashMap<>();
    private Vector2f spot;
    private float angle;
    private DamagingProjectileAPI testBlast;
    private Vector2f testBlastAt;
    /** Where this run happens, for the log, the battle message and the report. */
    private String where;

    @Override
    public void init(CombatEngineAPI engine) {
        this.engine = engine;
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (done || engine == null || !(armed || JointViewCheck.enabled())) {
            return;
        }
        String here = where(Global.getCurrentState() == GameState.TITLE, engine.isSimulation(), engine.isMission(),
                armed);
        if (here == null) {
            return;
        }
        where = here;
        ShipAPI me = engine.getPlayerShip();
        if (me == null || me.getLocation() == null || engine.isPaused()
                || engine.getTotalElapsedTime(false) < START_SECONDS) {
            return;
        }
        try {
            step(me);
        } catch (Throwable ex) {
            CoopLog.warn(JointViewCheckCombatPlugin.class, "Coop view check stopped in battle", ex);
            findings.add(JointViewCheck.broken("weapon-live", "*", ex));
            clearPending();
            finish();
        }
    }

    /**
     * Where the check may run, or null where it must not. Never in the main menu's background
     * battle, which counts as a simulation and starts before any save is loaded. With the flag,
     * only where nothing is at stake: the Simulator or a mission. The bridge's arm is a test run
     * asking for this battle, whatever it is.
     */
    static String where(boolean titleScreen, boolean simulation, boolean mission, boolean armed) {
        if (titleScreen) {
            return null;
        }
        if (simulation) {
            return "Simulator";
        }
        if (mission) {
            return "mission";
        }
        return armed ? "campaign battle (bridge)" : null;
    }

    private void step(ShipAPI me) {
        if (queue == null) {
            start(me);
            return;
        }
        if (testBlast != null) {
            checkBlast(me);
        }
        if (!pending.isEmpty()) {
            verify(me);
        }
        if (queue.isEmpty()) {
            finish();
            return;
        }
        for (int i = 0; i < BATCH && !queue.isEmpty(); i++) {
            fire(me, queue.remove(0), i);
        }
    }

    private void start(ShipAPI me) {
        queue = new ArrayList<>();
        for (WeaponSpecAPI w : Global.getSettings().getAllWeaponSpecs()) {
            if (w == null || w.isBeam()) {
                continue;
            }
            Object proj = w.getProjectileSpec();
            if (!(proj instanceof ProjectileSpecAPI) && !(proj instanceof MissileSpecAPI)) {
                continue;
            }
            String script = script(w, proj);
            if (!script.isEmpty()) {
                findings.add(new JointViewContent.Finding("weapon-live", w.getWeaponId(), w.getWeaponName(),
                        JointViewContent.Level.NOTE, "not fired by the check (" + script + "): fire it by hand"));
                continue;
            }
            queue.add(w);
        }
        pickSpot(me);
        readShips();
        spawnTestBlast(me);
        CoopLog.info(JointViewCheckCombatPlugin.class, "Coop view check firing " + queue.size()
                + " weapons near (" + Math.round(spot.x) + ", " + Math.round(spot.y) + ") in this battle ("
                + where + ")");
    }

    private static String script(WeaponSpecAPI w, Object proj) {
        if (w.getEveryFrameClassName() != null && !w.getEveryFrameClassName().isBlank()) {
            return "every-frame script";
        }
        if (proj instanceof ProjectileSpecAPI p) {
            if (has(p.getOnFireClassName()) || has(p.getOnHitClassName())) {
                return "on-fire or on-hit script";
            }
            if (p.getBehaviorJSON() != null && "CUSTOM".equals(p.getBehaviorJSON().optString("behavior"))) {
                return "custom behaviour";
            }
        }
        if (proj instanceof MissileSpecAPI m) {
            if (has(m.getOnFireClassName()) || has(m.getOnHitClassName())) {
                return "on-fire or on-hit script";
            }
            if (m.getBehaviorJSON() != null && "CUSTOM".equals(m.getBehaviorJSON().optString("behavior"))) {
                return "custom behaviour";
            }
        }
        return "";
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    /** A spot 1,400 to 2,600 units from the player ship with no ship within {@link #CLEAR}. */
    private void pickSpot(ShipAPI me) {
        Vector2f best = null;
        float bestClear = -1f;
        for (float dist : new float[]{1_400f, 2_000f, 2_600f}) {
            for (int k = 0; k < 8; k++) {
                double a = Math.toRadians(me.getFacing() + 90f + k * 45f);
                Vector2f at = new Vector2f(me.getLocation().x + (float) Math.cos(a) * dist,
                        me.getLocation().y + (float) Math.sin(a) * dist);
                float clear = Float.MAX_VALUE;
                for (ShipAPI s : engine.getShips()) {
                    if (s != null && s.getLocation() != null) {
                        clear = Math.min(clear, Vector2f.sub(s.getLocation(), at, null).length() - s.getCollisionRadius());
                    }
                }
                if (clear > bestClear) {
                    bestClear = clear;
                    best = at;
                }
                if (clear >= CLEAR) {
                    spot = at;
                    angle = (float) Math.toDegrees(Math.atan2(at.y - me.getLocation().y, at.x - me.getLocation().x));
                    return;
                }
            }
        }
        spot = best == null ? new Vector2f(me.getLocation().x + 1_400f, me.getLocation().y) : best;
        angle = (float) Math.toDegrees(Math.atan2(spot.y - me.getLocation().y, spot.x - me.getLocation().x));
    }

    private void fire(ShipAPI me, WeaponSpecAPI w, int slot) {
        Object proj = w.getProjectileSpec();
        char expected = proj instanceof MissileSpecAPI ? 'm'
                : JointViewContent.shotKind(((ProjectileSpecAPI) proj).getSpawnType() == null ? ""
                : ((ProjectileSpecAPI) proj).getSpawnType().name(), ((ProjectileSpecAPI) proj).getBulletSpriteName());
        Vector2f at = new Vector2f(spot.x + (slot % 4) * 70f, spot.y + (slot / 4) * 70f);
        try {
            CombatEntityAPI shot = engine.spawnProjectile(me, null, w.getWeaponId(), at, angle, new Vector2f());
            if (shot == null) {
                findings.add(live(w.getWeaponId(), w.getWeaponName(), JointViewContent.Level.FAIL,
                        "the engine made no shot for it"));
                return;
            }
            pending.add(new Pending(w.getWeaponId(), w.getWeaponName(), expected, shot));
        } catch (Throwable ex) {
            findings.add(live(w.getWeaponId(), w.getWeaponName(), JointViewContent.Level.NOTE,
                    "could not be fired without a ship's weapon: " + ex.getClass().getSimpleName()));
        }
    }

    /** One frame after the batch was fired: capture it as the partner would get it, then remove it. */
    private void verify(ShipAPI me) {
        Map<CombatEntityAPI, Boolean> inBattle = new IdentityHashMap<>();
        for (DamagingProjectileAPI p : engine.getProjectiles()) {
            inBattle.put(p, Boolean.TRUE);
        }
        JointViewFrame last = null;
        long now = System.currentTimeMillis();
        for (int r = 0; r < ROUNDS; r++) {
            JointViewFrame frame = capture.capture(engine, "viewcheck", me, now + r);
            last = JointViewFrame.decode(frame.encode(JointViewFrame.DEFAULT_MAX_BYTES));
            if (last != null) {
                for (JointViewFrame.ShotDef d : last.shotDefs()) {
                    wireDefs.put(d.t(), d);
                }
            }
        }
        for (Pending p : pending) {
            try {
                findings.add(check(p, inBattle, last));
            } catch (Throwable ex) {
                findings.add(live(p.weaponId(), p.name(), JointViewContent.Level.FAIL,
                        "check failed: " + ex.getClass().getSimpleName() + ": " + ex.getMessage()));
            }
        }
        clearPending();
    }

    private JointViewContent.Finding check(Pending p, Map<CombatEntityAPI, Boolean> inBattle, JointViewFrame last) {
        if (!inBattle.containsKey(p.entity()) || !(p.entity() instanceof DamagingProjectileAPI shot)) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.NOTE,
                    "gone within a frame (it may burst or split at once): not checked");
        }
        if (JointViewCapture.explosion(shot) != null) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.OK, "an area explosion: drawn as a blast");
        }
        int t = capture.shotKind(shot);
        if (t <= 0) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.FAIL, "the view cannot draw this shot");
        }
        JointViewFrame.ShotDef def = capture.shotDef(t);
        if (def == null) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.FAIL, "no shot definition was made");
        }
        if ((def.kind() == 's' || def.kind() == 'm') && sprites.get(def.sprite()) == null) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.WARN,
                    "sprite " + def.sprite() + " does not load: drawn as a streak");
        }
        JointViewFrame.ShotDef wire = wireDefs.get(t);
        if (wire == null || wire.kind() != def.kind()) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.FAIL, "its definition did not survive the wire");
        }
        boolean sent = false;
        if (last != null) {
            for (JointViewFrame.Shot s : last.shots()) {
                if (s.t() == t && Math.abs(s.x() - shot.getLocation().x) < 40f
                        && Math.abs(s.y() - shot.getLocation().y) < 40f) {
                    sent = true;
                    break;
                }
            }
        }
        if (!sent) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.FAIL, "the shot did not reach the partner's frame");
        }
        String kind = switch (def.kind()) {
            case 'm' -> "a missile";
            case 's' -> "a sprite bullet";
            case 'g' -> "a plasma glow";
            default -> "a streak";
        };
        if (def.kind() != p.expected()) {
            return live(p.weaponId(), p.name(), JointViewContent.Level.WARN,
                    "drawn as " + kind + " where its data says '" + p.expected() + "'");
        }
        return live(p.weaponId(), p.name(), JointViewContent.Level.OK, "fired, drawn as " + kind + ", sent and read back");
    }

    private void clearPending() {
        for (Pending p : pending) {
            try {
                engine.removeEntity(p.entity());
            } catch (Throwable ex) {
                // already gone
            }
        }
        pending.clear();
    }

    /** A harmless area explosion (no damage, collides with nothing) must come through as a blast. */
    private void spawnTestBlast(ShipAPI me) {
        try {
            DamagingExplosionSpec spec = new DamagingExplosionSpec(0.2f, 90f, 45f, 0f, 0f, CollisionClass.NONE,
                    CollisionClass.NONE, 2f, 2f, 0.3f, 0, new Color(255, 160, 80, 255), new Color(255, 160, 80, 255));
            testBlastAt = new Vector2f(spot.x - 300f, spot.y - 300f);
            testBlast = engine.spawnDamagingExplosion(spec, me, testBlastAt, false);
        } catch (Throwable ex) {
            findings.add(live("area-explosion", "", JointViewContent.Level.WARN,
                    "could not spawn a test explosion: " + ex.getClass().getSimpleName()));
        }
    }

    private void checkBlast(ShipAPI me) {
        boolean listed = false;
        for (DamagingProjectileAPI p : engine.getProjectiles()) {
            if (p == testBlast) {
                listed = true;
                break;
            }
        }
        JointViewCapture fresh = new JointViewCapture();
        JointViewFrame frame = JointViewFrame.decode(fresh.capture(engine, "viewcheck-blast", me,
                System.currentTimeMillis()).encode(JointViewFrame.DEFAULT_MAX_BYTES));
        boolean blast = false;
        if (frame != null) {
            for (JointViewFrame.Blast b : frame.blasts()) {
                if (Math.abs(b.x() - testBlastAt.x) < 30f && Math.abs(b.y() - testBlastAt.y) < 30f) {
                    blast = true;
                }
            }
        }
        if (!listed) {
            findings.add(live("area-explosion", "", JointViewContent.Level.NOTE,
                    "the test explosion was gone within a frame: not checked"));
        } else {
            findings.add(live("area-explosion", "", blast ? JointViewContent.Level.OK : JointViewContent.Level.FAIL,
                    blast ? "flak and missile blast areas come through as blasts"
                            : "an area explosion did not come through as a blast"));
        }
        try {
            engine.removeEntity(testBlast);
        } catch (Throwable ex) {
            // already gone
        }
        testBlast = null;
    }

    /** Every ship here read for the picture and the partner's HUD, as if a partner flew it. */
    private void readShips() {
        for (ShipAPI ship : new ArrayList<>(engine.getShips())) {
            if (ship == null || ship.getHullSpec() == null) {
                continue;
            }
            String id = ship.getHullSpec().getHullId();
            String name = ship.getHullSpec().getHullName();
            int before = capture.failureCount();
            try {
                capture.shipState(ship);
                JointViewFrame.Pilot pilot = capture.pilotState(ship, null);
                String encoded = JointViewFrame.pilotLine(pilot);
                boolean hud = pilot.status() != null && (pilot.groups().isEmpty() || !pilot.arms().isEmpty()
                        || ship.getAllWeapons() == null || ship.getAllWeapons().isEmpty());
                if (capture.failureCount() > before || !hud || encoded.isEmpty()) {
                    findings.add(live("ship-live", id, name, JointViewContent.Level.WARN,
                            "part of it could not be read for the HUD (see the log)"));
                } else if (sprites.get(ship.getHullSpec().getSpriteName()) == null) {
                    findings.add(live("ship-live", id, name, JointViewContent.Level.FAIL,
                            "its sprite does not load: drawn as a triangle"));
                } else {
                    findings.add(live("ship-live", id, name, JointViewContent.Level.OK,
                            "read for the picture and the HUD: " + pilot.arms().size() + " weapons in "
                                    + pilot.groups().size() + " groups, " + pilot.wings().size() + " wings"));
                }
            } catch (Throwable ex) {
                findings.add(live("ship-live", id, name, JointViewContent.Level.FAIL,
                        "could not be read: " + ex.getClass().getSimpleName() + ": " + ex.getMessage()));
            }
        }
    }

    private void finish() {
        if (done) {
            return;
        }
        done = true;
        armed = false;
        JointViewCheck.combatDone(findings, where);
        try {
            engine.getCombatUI().addMessage(1, new Color(90, 220, 255), "Coop view check (" + where + "): "
                    + JointViewContent.summary(findings) + ". Report in saves/common/" + JointViewCheck.REPORT + ".data");
        } catch (Throwable ex) {
            // no combat UI (a mission's end screen): the log has it
        }
    }

    private static JointViewContent.Finding live(String id, String name, JointViewContent.Level level, String what) {
        return new JointViewContent.Finding("weapon-live", id, name, level, what);
    }

    private static JointViewContent.Finding live(String kind, String id, String name, JointViewContent.Level level,
                                                 String what) {
        return new JointViewContent.Finding(kind, id, name, level, what);
    }

    /** For the bridge and tests: whether the combat half has run since launch or the last arm. */
    public static boolean hasRun() {
        return done;
    }

    /** The bridge's {@code viewcheck combat}: run again in the next battle of any kind, flag or not. */
    public static void arm() {
        armed = true;
        done = false;
    }
}
