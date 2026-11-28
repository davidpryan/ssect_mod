package coop.joint;

import com.fs.starfarer.api.combat.BattleObjectiveAPI;
import com.fs.starfarer.api.combat.BeamAPI;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.CombatEntityAPI;
import com.fs.starfarer.api.combat.DamagingProjectileAPI;
import com.fs.starfarer.api.combat.FighterLaunchBayAPI;
import com.fs.starfarer.api.combat.FighterWingAPI;
import com.fs.starfarer.api.combat.FluxTrackerAPI;
import com.fs.starfarer.api.combat.FogOfWarAPI;
import com.fs.starfarer.api.combat.MissileAPI;
import com.fs.starfarer.api.combat.ShieldAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.combat.ShipEngineControllerAPI;
import com.fs.starfarer.api.combat.ShipSystemAPI;
import com.fs.starfarer.api.combat.WeaponAPI;
import com.fs.starfarer.api.combat.WeaponGroupAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.loading.DamagingExplosionSpec;
import com.fs.starfarer.api.loading.ProjectileSpecAPI;
import com.fs.starfarer.api.loading.WeaponSpecAPI;
import coop.combat.CoopPartnerPilot;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Fighting machine: reads the combat engine into a {@link JointViewFrame} for the partner's battle
 * view. One per battle (it numbers ships and shot kinds for that battle). Everything the partner's
 * side would not see under side 0's fog of war is left out, as on the tactical map.
 *
 * <p>Engine reads only, each behind its own guard: one odd modded ship or projectile costs that
 * entity, never the frame.
 */
public final class JointViewCapture {

    /** Shots, beams and asteroids farther than this from the view's centre are not sent. */
    static final float SHOT_RANGE = 4_500f;
    static final int MAX_SHOTS = 900;
    static final int MAX_ROCKS = 150;
    static final int FRESH_SHIP_DEFS = 6;
    static final int STALE_SHIP_DEFS = 3;
    static final int FRESH_SHOT_DEFS = 12;
    static final int STALE_SHOT_DEFS = 2;
    /** Explosions and hit flashes sent in one frame at most; ship deaths come first. */
    static final int MAX_BLASTS = 48;
    private static final Color BLAST = new Color(255, 170, 80, 255);

    private final Map<ShipAPI, Integer> shipNumbers = new IdentityHashMap<>();
    private final Map<ShipAPI, List<WeaponAPI>> drawnWeapons = new IdentityHashMap<>();
    private final Map<ShipAPI, float[]> aliveAt = new IdentityHashMap<>();
    private final Map<String, Integer> shotNumbers = new HashMap<>();
    /** Shots drawn last frame and where, to flash the ones that hit something when they are gone. */
    private Map<DamagingProjectileAPI, float[]> lastShots = new IdentityHashMap<>();
    /** Area explosions already sent as a blast: they live in the projectile list for a few frames. */
    private Map<DamagingProjectileAPI, Boolean> sentExplosions = new IdentityHashMap<>();
    private final Map<Integer, JointViewFrame.ShotDef> shotDefs = new HashMap<>();
    private final JointViewDefSchedule schedule = new JointViewDefSchedule();
    private int nextShip = 1;
    private int nextShot = 1;
    private long seq;
    private int failures;

    /** The definition behind a shot number from {@link #shotKind}, or null. */
    JointViewFrame.ShotDef shotDef(int t) {
        return shotDefs.get(t);
    }

    /** The partner's view has just opened: send every definition again. */
    public void resend() {
        schedule.reset();
    }

    /**
     * @param pilot the ship the partner flies (Cooperative Combat's player), or null
     */
    public JointViewFrame capture(CombatEngineAPI engine, String battleId, ShipAPI pilot, long nowMillis) {
        FogOfWarAPI fog = safeFog(engine);
        ShipAPI fighter = engine.getPlayerShip();
        Vector2f center = pilot != null ? pilot.getLocation()
                : fighter != null ? fighter.getLocation() : new Vector2f(0f, 0f);
        float cx = center.x;
        float cy = center.y;

        List<ShipAPI> shown = new ArrayList<>();
        for (ShipAPI ship : engine.getShips()) {
            try {
                if (ship == null || ship.isPiece() || ship.getLocation() == null) {
                    continue;
                }
                if (ship.getOwner() == 1 && !ship.isHulk() && fog != null && !fog.isVisible(ship)) {
                    continue;
                }
                shown.add(ship);
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }
        ShipAPI first = pilot;
        shown.sort(Comparator.comparingInt((ShipAPI s) -> s == first ? 0 : 1)
                .thenComparingDouble(s -> dist2(s.getLocation(), cx, cy)));

        List<JointViewFrame.Blast> blasts = new ArrayList<>();
        Map<ShipAPI, float[]> nowAlive = new IdentityHashMap<>();
        for (ShipAPI ship : shown) {
            if (!ship.isHulk() && ship.isAlive()) {
                nowAlive.put(ship, new float[]{ship.getLocation().x, ship.getLocation().y, ship.getCollisionRadius()});
            }
        }
        for (Map.Entry<ShipAPI, float[]> was : aliveAt.entrySet()) {
            ShipAPI ship = was.getKey();
            // Destroyed, not merely gone: a retreating ship or a fighter landing leaves without a blast.
            if (!nowAlive.containsKey(ship) && (ship.isHulk() || ship.getHitpoints() <= 0f)) {
                float[] at = was.getValue();
                blasts.add(new JointViewFrame.Blast(at[0], at[1], Math.max(30f, at[2] * 1.4f), BLAST.getRGB()));
            }
        }
        aliveAt.clear();
        aliveAt.putAll(nowAlive);

        List<String> keys = new ArrayList<>();
        keys.add("G");
        for (ShipAPI ship : shown) {
            keys.add("D" + number(ship));
        }
        List<String> due = schedule.pick(keys, nowMillis, FRESH_SHIP_DEFS + 1, STALE_SHIP_DEFS + 1);
        JointViewFrame.Background background = null;
        List<JointViewFrame.ShipDef> shipDefs = new ArrayList<>();
        List<JointViewFrame.WeaponDef> weaponDefs = new ArrayList<>();
        List<JointViewFrame.EngineDef> engineDefs = new ArrayList<>();
        Map<Integer, ShipAPI> byNumber = new HashMap<>();
        for (ShipAPI ship : shown) {
            byNumber.put(number(ship), ship);
        }
        for (String key : due) {
            if (key.equals("G")) {
                background = background(engine);
                schedule.sent(key, nowMillis);
                continue;
            }
            ShipAPI ship = byNumber.get(Integer.parseInt(key.substring(1)));
            if (ship == null) {
                continue;
            }
            try {
                defineShip(ship, shipDefs, weaponDefs, engineDefs);
                schedule.sent(key, nowMillis);
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }

        List<JointViewFrame.Ship> ships = new ArrayList<>();
        for (ShipAPI ship : shown) {
            try {
                ships.add(shipState(ship));
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }
        JointViewFrame.Pilot pilotRecord = null;
        if (pilot != null && shipNumbers.containsKey(pilot)) {
            try {
                pilotRecord = pilotState(pilot, fog);
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }

        List<JointViewFrame.Shot> shots = new ArrayList<>();
        List<String> shotKeys = new ArrayList<>();
        captureShots(engine, fog, cx, cy, shots, shotKeys, blasts);
        List<JointViewFrame.ShotDef> shotDefList = new ArrayList<>();
        for (String key : schedule.pick(shotKeys, nowMillis, FRESH_SHOT_DEFS, STALE_SHOT_DEFS)) {
            JointViewFrame.ShotDef def = shotDefs.get(Integer.parseInt(key.substring(1)));
            if (def != null) {
                shotDefList.add(def);
                schedule.sent(key, nowMillis);
            }
        }

        List<JointViewFrame.Beam> beams = captureBeams(engine, fog, cx, cy);
        List<JointViewFrame.Rock> rocks = captureRocks(engine, cx, cy);
        List<JointTacticalSnapshot.Objective> objectives = new ArrayList<>();
        try {
            List<BattleObjectiveAPI> list = engine.getObjectives();
            if (list != null) {
                for (int i = 0; i < list.size(); i++) {
                    BattleObjectiveAPI o = list.get(i);
                    if (o != null && o.getLocation() != null) {
                        objectives.add(new JointTacticalSnapshot.Objective(i, o.getLocation().x, o.getLocation().y,
                                o.getOwner(), o.getType()));
                    }
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            warn(ex);
        }

        JointViewFrame.Header header = new JointViewFrame.Header(battleId, ++seq, nowMillis,
                (long) (engine.getTotalElapsedTime(false) * 1000f), engine.isPaused(), engine.getMapWidth(),
                engine.getMapHeight(), pilot == null ? -1 : number(pilot),
                fighter == null || !shipNumbers.containsKey(fighter) ? -1 : number(fighter));
        return new JointViewFrame(header, background, shipDefs, weaponDefs, engineDefs, shotDefList, ships,
                pilotRecord, objectives, blasts, beams, shots, rocks);
    }

    /** The ship with this combat id ({@code ShipAPI.getId()}), as Cooperative Combat names it. */
    public static ShipAPI shipById(CombatEngineAPI engine, Object id) {
        if (!(id instanceof String) || ((String) id).isEmpty()) {
            return null;
        }
        for (ShipAPI ship : engine.getShips()) {
            if (ship != null && id.equals(ship.getId())) {
                return ship;
            }
        }
        return null;
    }

    // ---- ships -----------------------------------------------------------------------------------

    private int number(ShipAPI ship) {
        Integer n = shipNumbers.get(ship);
        if (n == null) {
            n = nextShip++;
            shipNumbers.put(ship, n);
        }
        return n;
    }

    private static JointViewFrame.Background background(CombatEngineAPI engine) {
        try {
            Color c = engine.getBackgroundColor();
            return new JointViewFrame.Background(engine.getBackgroundSpriteName(),
                    c == null ? 0xFF000000 : c.getRGB());
        } catch (RuntimeException | LinkageError ex) {
            return new JointViewFrame.Background("", 0xFF000000);
        }
    }

    private void defineShip(ShipAPI ship, List<JointViewFrame.ShipDef> shipDefs,
                            List<JointViewFrame.WeaponDef> weaponDefs, List<JointViewFrame.EngineDef> engineDefs) {
        int n = number(ship);
        StringBuilder kind = new StringBuilder(4);
        if (ship.isAlly()) {
            kind.append('a');
        }
        if (Boolean.TRUE.equals(ship.getCustomData().get(CoopPartnerPilot.PARTNER_SHIP_KEY))) {
            kind.append('p');
        }
        if (ship.isFighter()) {
            kind.append('c');
        }
        if (ship.isStationModule()) {
            kind.append('m');
        }
        if (ship.isStation()) {
            kind.append('s');
        }
        SpriteAPI sprite = ship.getSpriteAPI();
        float facing = ship.getFacing();
        Vector2f at = ship.getLocation();
        float shieldR = 0f;
        float shieldX = 0f;
        float shieldY = 0f;
        int ring = 0;
        int inner = 0;
        ShieldAPI shield = ship.getShield();
        if (shield != null) {
            shieldR = shield.getRadius();
            Vector2f sl = shield.getLocation();
            if (sl != null) {
                float[] local = toLocal(sl.x - at.x, sl.y - at.y, facing);
                shieldX = local[0];
                shieldY = local[1];
            }
            ring = argb(shield.getRingColor(), 0xFFFFFFFF);
            inner = argb(shield.getInnerColor(), 0x40FFFFFF);
        }
        String spriteName = ship.getHullSpec() == null ? "" : ship.getHullSpec().getSpriteName();
        String hullName = ship.getHullSpec() == null ? "" : ship.getHullSpec().getHullName();
        shipDefs.add(new JointViewFrame.ShipDef(n, ship.getOwner(), kind.toString(),
                ship.getHullSize() == null ? 0 : ship.getHullSize().ordinal(), spriteName,
                sprite == null ? 0f : sprite.getWidth(), sprite == null ? 0f : sprite.getHeight(),
                sprite == null ? 0f : sprite.getCenterX(), sprite == null ? 0f : sprite.getCenterY(),
                shieldR, shieldX, shieldY, ring, inner, ship.getName(), hullName));

        List<WeaponAPI> drawn = weaponsToDraw(ship);
        for (int i = 0; i < drawn.size(); i++) {
            WeaponAPI w = drawn.get(i);
            WeaponSpecAPI spec = w.getSpec();
            boolean hardpoint = w.getSlot() != null && w.getSlot().isHardpoint();
            Vector2f wl = w.getLocation();
            float[] local = wl == null ? new float[]{0f, 0f} : toLocal(wl.x - at.x, wl.y - at.y, facing);
            SpriteAPI ws = w.getSprite();
            String main = spec == null ? "" : hardpoint ? spec.getHardpointSpriteName() : spec.getTurretSpriteName();
            String under = spec == null ? "" : hardpoint ? spec.getHardpointUnderSpriteName()
                    : spec.getTurretUnderSpriteName();
            weaponDefs.add(new JointViewFrame.WeaponDef(n, i, w.getId(), local[0], local[1], hardpoint,
                    ws == null ? 0f : ws.getCenterX(), ws == null ? 0f : ws.getCenterY(), main, under));
        }

        ShipEngineControllerAPI ec = ship.getEngineController();
        if (ec != null && ec.getShipEngines() != null) {
            int i = 0;
            for (ShipEngineControllerAPI.ShipEngineAPI engineNozzle : ec.getShipEngines()) {
                if (engineNozzle == null || engineNozzle.getEngineSlot() == null || engineNozzle.getLocation() == null) {
                    i++;
                    continue;
                }
                Vector2f el = engineNozzle.getLocation();
                float[] local = toLocal(el.x - at.x, el.y - at.y, facing);
                engineDefs.add(new JointViewFrame.EngineDef(n, i, local[0], local[1],
                        engineNozzle.getEngineSlot().getAngle(), engineNozzle.getEngineSlot().getWidth(),
                        engineNozzle.getEngineSlot().getLength(),
                        argb(engineNozzle.getEngineSlot().getColor(), 0xFFFFA040)));
                i++;
            }
        }
    }

    /** Weapons with something to draw, in a fixed order for the battle. */
    private List<WeaponAPI> weaponsToDraw(ShipAPI ship) {
        List<WeaponAPI> drawn = drawnWeapons.get(ship);
        if (drawn != null) {
            return drawn;
        }
        drawn = new ArrayList<>();
        List<WeaponAPI> all = ship.getAllWeapons();
        if (all != null) {
            for (WeaponAPI w : all) {
                try {
                    if (w == null || w.getSprite() == null || (w.getSlot() != null && w.getSlot().isHidden())) {
                        continue;
                    }
                    drawn.add(w);
                } catch (RuntimeException | LinkageError ex) {
                    warn(ex);
                }
            }
        }
        drawnWeapons.put(ship, drawn);
        return drawn;
    }

    JointViewFrame.Ship shipState(ShipAPI ship) {
        StringBuilder flags = new StringBuilder(6);
        if (ship.isHulk()) {
            flags.append('h');
        }
        if (ship.getFluxTracker() != null) {
            if (ship.getFluxTracker().isOverloaded()) {
                flags.append('o');
            }
            if (ship.getFluxTracker().isVenting()) {
                flags.append('v');
            }
        }
        if (ship.isPhased()) {
            flags.append('f');
        }
        ShipEngineControllerAPI ec = ship.getEngineController();
        if (ec != null) {
            if (ec.isFlamedOut()) {
                flags.append('x');
            } else if (ec.isAccelerating() || ec.isStrafingLeft() || ec.isStrafingRight()) {
                flags.append('e');
            } else if (ec.isAcceleratingBackwards()) {
                flags.append('b');
            }
        }
        ShipSystemAPI system = ship.getSystem();
        if (system != null && system.isOn()) {
            flags.append('y');
        }
        if (ship.isRetreating()) {
            flags.append('r');
        }
        ShieldAPI shield = ship.getShield();
        boolean shieldOn = shield != null && shield.isOn();
        List<WeaponAPI> drawn = weaponsToDraw(ship);
        float[] angles = new float[drawn.size()];
        for (int i = 0; i < angles.length; i++) {
            angles[i] = drawn.get(i).getCurrAngle();
        }
        Vector2f v = ship.getVelocity();
        return new JointViewFrame.Ship(number(ship), ship.getLocation().x, ship.getLocation().y, ship.getFacing(),
                v == null ? 0f : v.x, v == null ? 0f : v.y, pct(ship.getHullLevel()),
                ship.getFluxTracker() == null ? 0 : pct(ship.getFluxTracker().getFluxLevel()),
                pct(ship.getHardFluxLevel()), flags.toString(), pct(ship.getCombinedAlphaMult()),
                shieldOn ? shield.getFacing() : 0f, shieldOn ? shield.getActiveArc() : 0f, angles);
    }

    JointViewFrame.Pilot pilotState(ShipAPI ship, FogOfWarAPI fog) {
        ShipSystemAPI system = ship.getSystem();
        char state = 'n';
        String name = "";
        int cooldown = 0;
        int ammo = 0;
        int maxAmmo = 0;
        if (system != null) {
            name = system.getDisplayName();
            maxAmmo = Math.max(0, system.getMaxAmmo());
            ammo = Math.max(0, system.getAmmo());
            if (system.isActive() || system.isOn()) {
                state = 'a';
            } else if (system.isCoolingDown()) {
                state = 'c';
                cooldown = Math.round(system.getCooldownRemaining() * 10f);
            } else if (maxAmmo > 0 && maxAmmo < Integer.MAX_VALUE && ammo <= 0) {
                state = 'o';
            } else {
                state = 'r';
            }
            if (maxAmmo >= 1_000) {
                maxAmmo = 0; // effectively unlimited
                ammo = 0;
            }
        }
        List<JointViewFrame.Group> groups = new ArrayList<>();
        int selected = -1;
        List<JointViewFrame.Gun> guns = new ArrayList<>();
        List<WeaponGroupAPI> list = ship.getWeaponGroupsCopy();
        WeaponGroupAPI sel = ship.getSelectedGroupAPI();
        List<WeaponAPI> drawn = weaponsToDraw(ship);
        if (list != null) {
            for (int i = 0; i < list.size(); i++) {
                WeaponGroupAPI g = list.get(i);
                if (g == sel) {
                    selected = i;
                }
                groups.add(new JointViewFrame.Group(g.getWeaponsCopy() == null ? 0 : g.getWeaponsCopy().size(),
                        g.isAutofiring()));
            }
        }
        if (sel != null && sel.getWeaponsCopy() != null) {
            for (WeaponAPI w : sel.getWeaponsCopy()) {
                int index = drawn.indexOf(w);
                int max = w.usesAmmo() ? w.getMaxAmmo() : 0;
                float cd = w.getCooldown();
                int cdPct = cd > 0f ? pct(w.getCooldownRemaining() / cd) : 0;
                guns.add(new JointViewFrame.Gun(index, w.usesAmmo() ? w.getAmmo() : 0, max, cdPct, w.isDisabled()));
            }
        }
        int target = -1;
        ShipAPI t = ship.getShipTarget();
        if (t != null && shipNumbers.containsKey(t) && (t.getOwner() != 1 || fog == null || fog.isVisible(t))) {
            target = shipNumbers.get(t);
        }
        Vector2f v = ship.getVelocity();
        int speed = v == null ? 0 : Math.round(v.length());
        JointViewFrame.Status status = null;
        try {
            status = shipStatus(ship);
        } catch (RuntimeException | LinkageError ex) {
            warn(ex);
        }
        List<JointViewFrame.Arm> arms = new ArrayList<>();
        if (list != null) {
            for (int i = 0; i < list.size(); i++) {
                List<WeaponAPI> weapons = list.get(i).getWeaponsCopy();
                if (weapons == null) {
                    continue;
                }
                for (WeaponAPI w : weapons) {
                    try {
                        arms.add(arm(i, w, drawn.indexOf(w)));
                    } catch (RuntimeException | LinkageError ex) {
                        warn(ex);
                    }
                }
            }
        }
        List<JointViewFrame.Wing> wings = new ArrayList<>();
        try {
            wings = wings(ship);
        } catch (RuntimeException | LinkageError ex) {
            warn(ex);
        }
        return new JointViewFrame.Pilot(number(ship), pct(ship.getCurrentCR()), speed, name, state, cooldown, ammo,
                maxAmmo, selected, groups, target, guns, status, arms, wings);
    }

    private static JointViewFrame.Status shipStatus(ShipAPI ship) {
        FluxTrackerAPI flux = ship.getFluxTracker();
        char shieldType = 'n';
        boolean shieldOn = false;
        ShieldAPI shield = ship.getShield();
        if (shield != null && shield.getType() != null && shield.getType() != ShieldAPI.ShieldType.NONE) {
            shieldType = switch (shield.getType()) {
                case FRONT -> 'f';
                case OMNI -> 'o';
                case PHASE -> 'p';
                default -> 'n';
            };
            shieldOn = shield.isOn();
        }
        ShipSystemAPI cloak = ship.getPhaseCloak();
        if (shieldType == 'n' && cloak != null) {
            shieldType = 'p';
        }
        if (shieldType == 'p' && cloak != null) {
            shieldOn = cloak.isOn() || cloak.isActive() || ship.isPhased();
        }
        int peak = -1;
        if (ship.losesCRDuringCombat()) {
            float left = ship.getPeakTimeRemaining();
            peak = Float.isFinite(left) ? Math.max(0, Math.min(99_999, Math.round(left))) : -1;
        }
        boolean overloaded = flux != null && flux.isOverloaded();
        boolean venting = flux != null && flux.isVenting();
        return new JointViewFrame.Status(whole(ship.getHitpoints()), whole(ship.getMaxHitpoints()),
                armorPercent(ship.getArmorGrid() == null ? null : ship.getArmorGrid().getGrid(),
                        ship.getArmorGrid() == null ? 0f : ship.getArmorGrid().getMaxArmorInCell()),
                flux == null ? 0 : whole(flux.getCurrFlux()), flux == null ? 0 : whole(flux.getMaxFlux()),
                flux == null ? 0 : whole(flux.getHardFlux()), shieldType, shieldOn,
                overloaded ? whole(flux.getOverloadTimeRemaining() * 10f) : 0,
                venting ? whole(flux.getTimeToVent() * 10f) : 0, peak, whole(ship.getMaxSpeed()),
                ship.isEngineBoostActive(), ship.isPullBackFighters(),
                cloak == null || cloak.getDisplayName() == null ? "" : cloak.getDisplayName());
    }

    private static JointViewFrame.Arm arm(int group, WeaponAPI w, int drawnIndex) {
        char type = 'o';
        if (w.getType() != null) {
            type = switch (w.getType()) {
                case BALLISTIC -> 'b';
                case ENERGY -> 'e';
                case MISSILE -> 'm';
                default -> 'o';
            };
        }
        StringBuilder flags = new StringBuilder(3);
        if (w.isDisabled()) {
            flags.append('d');
        }
        if (w.isFiring()) {
            flags.append('f');
        }
        if (w.isBeam()) {
            flags.append('b');
        }
        boolean ammo = w.usesAmmo();
        float cd = w.getCooldown();
        return new JointViewFrame.Arm(group, w.getId(), type, ammo ? w.getAmmo() : 0, ammo ? w.getMaxAmmo() : 0,
                cd > 0f ? pct(w.getCooldownRemaining() / cd) : 0, whole(w.getRange()), whole(w.getArc()),
                whole(w.getArcFacing()), drawnIndex, flags.toString());
    }

    private static List<JointViewFrame.Wing> wings(ShipAPI ship) {
        List<JointViewFrame.Wing> out = new ArrayList<>();
        if (!ship.hasLaunchBays() || ship.getLaunchBaysCopy() == null) {
            return out;
        }
        List<FighterWingAPI> seen = new ArrayList<>();
        for (FighterLaunchBayAPI bay : ship.getLaunchBaysCopy()) {
            FighterWingAPI wing = bay == null ? null : bay.getWing();
            if (wing == null || seen.contains(wing)) {
                continue;
            }
            seen.add(wing);
            String name = wing.getSpec() == null ? "" : wing.getSpec().getWingName();
            int size = wing.getSpec() == null ? 0 : wing.getSpec().getNumFighters();
            int alive = wing.getWingMembers() == null ? 0 : wing.getWingMembers().size();
            int returning = wing.getReturning() == null ? 0 : wing.getReturning().size();
            out.add(new JointViewFrame.Wing(name, alive, size, returning));
        }
        return out;
    }

    /**
     * The armor left over the whole grid, in percent of a full grid: what the game's own armor bar
     * shows. Package-private for tests.
     */
    static int armorPercent(float[][] grid, float maxPerCell) {
        if (grid == null || !(maxPerCell > 0f)) {
            return 0;
        }
        double total = 0;
        int cells = 0;
        for (float[] column : grid) {
            if (column == null) {
                continue;
            }
            for (float v : column) {
                total += Float.isFinite(v) ? Math.max(0f, Math.min(maxPerCell, v)) : 0f;
                cells++;
            }
        }
        return cells == 0 ? 0 : pct((float) (total / (cells * (double) maxPerCell)));
    }

    private static int whole(float v) {
        return Float.isFinite(v) ? Math.round(Math.max(-1e9f, Math.min(1e9f, v))) : 0;
    }

    // ---- shots, beams, asteroids -----------------------------------------------------------------

    private void captureShots(CombatEngineAPI engine, FogOfWarAPI fog, float cx, float cy,
                              List<JointViewFrame.Shot> shots, List<String> shotKeys, List<JointViewFrame.Blast> blasts) {
        List<DamagingProjectileAPI> all = engine.getProjectiles();
        if (all == null) {
            return;
        }
        float range2 = SHOT_RANGE * SHOT_RANGE;
        List<DamagingProjectileAPI> near = new ArrayList<>();
        for (DamagingProjectileAPI p : all) {
            try {
                if (p == null || p.getLocation() == null) {
                    continue;
                }
                if (dist2(p.getLocation(), cx, cy) > range2) {
                    continue;
                }
                if (p.getOwner() != 0 && fog != null && !fog.isVisible(p.getLocation())) {
                    continue;
                }
                near.add(p);
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }
        near.sort(Comparator.comparingDouble(p -> dist2(p.getLocation(), cx, cy)));
        java.util.Set<String> seen = new java.util.LinkedHashSet<>();
        Map<DamagingProjectileAPI, float[]> nowShots = new IdentityHashMap<>();
        Map<DamagingProjectileAPI, Boolean> nowExplosions = new IdentityHashMap<>();
        for (int i = 0; i < near.size() && shots.size() < MAX_SHOTS; i++) {
            DamagingProjectileAPI p = near.get(i);
            try {
                JointViewFrame.Blast area = explosion(p);
                if (area != null) {
                    // A flak burst or a missile's blast area: an explosion for a few frames, not a shot.
                    nowExplosions.put(p, Boolean.TRUE);
                    if (!sentExplosions.containsKey(p) && blasts.size() < MAX_BLASTS) {
                        blasts.add(area);
                    }
                    continue;
                }
                int t = shotKind(p);
                if (t <= 0) {
                    continue;
                }
                seen.add("Q" + t);
                Vector2f v = p.getVelocity();
                float alpha = p instanceof MissileAPI m && m.isFizzling() ? 0.5f : p.getBrightness();
                shots.add(new JointViewFrame.Shot(t, p.getLocation().x, p.getLocation().y, v == null ? 0f : v.x,
                        v == null ? 0f : v.y, p.getFacing(), pct(alpha)));
                nowShots.put(p, new float[]{p.getLocation().x, p.getLocation().y});
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }
        for (Map.Entry<DamagingProjectileAPI, float[]> was : lastShots.entrySet()) {
            if (blasts.size() >= MAX_BLASTS) {
                break;
            }
            if (nowShots.containsKey(was.getKey())) {
                continue;
            }
            try {
                JointViewFrame.Blast hit = hitFlash(was.getKey(), was.getValue());
                if (hit != null) {
                    blasts.add(hit);
                }
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }
        lastShots = nowShots;
        sentExplosions = nowExplosions;
        shotKeys.addAll(seen);
    }

    /** The blast for an area explosion in the projectile list (flak, a missile's blast); null for a shot. */
    static JointViewFrame.Blast explosion(DamagingProjectileAPI p) {
        DamagingExplosionSpec spec;
        try {
            spec = p.getExplosionSpecIfExplosion();
        } catch (RuntimeException | LinkageError ex) {
            return null; // an older engine without explosions in the list
        }
        if (spec == null) {
            return null;
        }
        float radius = Math.max(spec.getRadius(), spec.getCoreRadius());
        int color = argb(spec.getExplosionColor(), argb(spec.getParticleColor(), BLAST.getRGB()));
        return new JointViewFrame.Blast(p.getLocation().x, p.getLocation().y, clampRadius(radius), color);
    }

    /**
     * A small flash where a shot that hit something was last seen; null for a shot that just ran
     * out, faded or flew off. A missile shot down by point defence flashes too.
     */
    static JointViewFrame.Blast hitFlash(DamagingProjectileAPI p, float[] at) {
        boolean shotDown = p instanceof MissileAPI m && m.getHitpoints() <= 0f && !m.isFizzling();
        if (!p.didDamage() && !shotDown) {
            return null;
        }
        float radius;
        int color;
        if (p instanceof MissileAPI m && m.getSpec() != null) {
            radius = m.getSpec().getExplosionRadius();
            color = argb(m.getSpec().getExplosionColor(), BLAST.getRGB());
        } else {
            ProjectileSpecAPI spec = p.getProjectileSpec();
            radius = spec == null ? 15f : Math.max(spec.getHitGlowRadius(), spec.getWidth());
            color = spec == null ? BLAST.getRGB() : argb(spec.getFringeColor(), BLAST.getRGB());
        }
        return new JointViewFrame.Blast(at[0], at[1], clampRadius(radius * 0.6f), color);
    }

    static float clampRadius(float radius) {
        return Float.isFinite(radius) ? Math.max(10f, Math.min(400f, radius)) : 30f;
    }

    /** The number for this kind of shot, defining it on first sight; 0 when it cannot be drawn. */
    int shotKind(DamagingProjectileAPI p) {
        String id = p.getProjectileSpecId();
        boolean missile = p instanceof MissileAPI;
        if ((id == null || id.isEmpty()) && p.getWeapon() != null) {
            id = "w:" + p.getWeapon().getId();
        }
        if (id == null || id.isEmpty()) {
            return 0;
        }
        String key = (missile ? "m:" : "p:") + id;
        Integer known = shotNumbers.get(key);
        if (known != null) {
            return known;
        }
        JointViewFrame.ShotDef def;
        int t = nextShot;
        if (missile) {
            MissileAPI m = (MissileAPI) p;
            SpriteAPI sprite = m.getSpriteAPI();
            String name = m.getSpec() != null && m.getSpec().getHullSpec() != null
                    ? m.getSpec().getHullSpec().getSpriteName() : "";
            int glow = m.getSpec() == null ? 0xFFFFC080 : argb(m.getSpec().getGlowColor(), 0xFFFFC080);
            def = new JointViewFrame.ShotDef(t, 'm', name, glow, glow, sprite == null ? 10f : sprite.getHeight(),
                    sprite == null ? 4f : sprite.getWidth(), sprite == null ? 0f : sprite.getCenterX(),
                    sprite == null ? 0f : sprite.getCenterY());
        } else {
            ProjectileSpecAPI spec = p.getProjectileSpec();
            if (spec == null) {
                def = new JointViewFrame.ShotDef(t, 'b', "", 0xFFFFFFFF, 0xFFFFC080, 20f, 4f, 0f, 0f);
            } else {
                String bullet = spec.getBulletSpriteName();
                char kind = JointViewContent.shotKind(spec.getSpawnType() == null ? "" : spec.getSpawnType().name(),
                        bullet);
                if (kind == 'g') {
                    // Plasma: a glowing ball; length carries the glow's radius.
                    def = new JointViewFrame.ShotDef(t, 'g', "", argb(spec.getCoreColor(), 0xFFFFFFFF),
                            argb(spec.getFringeColor(), 0xFFFFC080), spec.getGlowRadius(), spec.getWidth(), 0f, 0f);
                } else {
                    def = new JointViewFrame.ShotDef(t, kind, kind == 's' ? bullet : "",
                            argb(spec.getCoreColor(), 0xFFFFFFFF), argb(spec.getFringeColor(), 0xFFFFC080),
                            spec.getLength(), spec.getWidth(), 0f, 0f);
                }
            }
        }
        nextShot++;
        shotNumbers.put(key, t);
        shotDefs.put(t, def);
        return t;
    }

    private List<JointViewFrame.Beam> captureBeams(CombatEngineAPI engine, FogOfWarAPI fog, float cx, float cy) {
        List<JointViewFrame.Beam> out = new ArrayList<>();
        List<BeamAPI> all = engine.getBeams();
        if (all == null) {
            return out;
        }
        float range2 = SHOT_RANGE * SHOT_RANGE * 2f;
        for (BeamAPI b : all) {
            try {
                if (b == null || b.getFrom() == null || b.getTo() == null) {
                    continue;
                }
                if (dist2(b.getFrom(), cx, cy) > range2 && dist2(b.getTo(), cx, cy) > range2) {
                    continue;
                }
                ShipAPI source = b.getSource();
                if (source != null && source.getOwner() == 1 && fog != null && !fog.isVisible(b.getFrom())) {
                    continue;
                }
                out.add(new JointViewFrame.Beam(b.getFrom().x, b.getFrom().y, b.getTo().x, b.getTo().y, b.getWidth(),
                        argb(b.getCoreColor(), 0xFFFFFFFF), argb(b.getFringeColor(), 0xFF80C0FF),
                        pct(b.getBrightness())));
            } catch (RuntimeException | LinkageError ex) {
                warn(ex);
            }
        }
        return out;
    }

    private List<JointViewFrame.Rock> captureRocks(CombatEngineAPI engine, float cx, float cy) {
        List<JointViewFrame.Rock> out = new ArrayList<>();
        List<CombatEntityAPI> all;
        try {
            all = engine.getAsteroids();
        } catch (RuntimeException | LinkageError ex) {
            return out;
        }
        if (all == null || all.isEmpty()) {
            return out;
        }
        List<CombatEntityAPI> near = new ArrayList<>();
        float range2 = SHOT_RANGE * SHOT_RANGE;
        for (CombatEntityAPI a : all) {
            if (a != null && a.getLocation() != null && dist2(a.getLocation(), cx, cy) <= range2) {
                near.add(a);
            }
        }
        near.sort(Comparator.comparingDouble(a -> dist2(a.getLocation(), cx, cy)));
        for (int i = 0; i < near.size() && out.size() < MAX_ROCKS; i++) {
            CombatEntityAPI a = near.get(i);
            out.add(new JointViewFrame.Rock(a.getLocation().x, a.getLocation().y, a.getCollisionRadius(), a.getFacing()));
        }
        return out;
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private static FogOfWarAPI safeFog(CombatEngineAPI engine) {
        try {
            return engine.getFogOfWar(0);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** A world offset into the ship's own frame: x forward, y to its left. Package-private for tests. */
    static float[] toLocal(float dx, float dy, float facingDeg) {
        double a = Math.toRadians(-facingDeg);
        float c = (float) Math.cos(a);
        float s = (float) Math.sin(a);
        return new float[]{dx * c - dy * s, dx * s + dy * c};
    }

    private static double dist2(Vector2f p, float cx, float cy) {
        float dx = p.x - cx;
        float dy = p.y - cy;
        return dx * dx + dy * dy;
    }

    static int pct(float level) {
        if (!Float.isFinite(level)) {
            return 0;
        }
        return Math.max(0, Math.min(100, Math.round(level * 100f)));
    }

    private static int argb(Color c, int fallback) {
        return c == null ? fallback : c.getRGB();
    }

    /** How many things this capture could not read so far, for the content check. */
    int failureCount() {
        return failures;
    }

    private void warn(Throwable ex) {
        if (failures++ < 5) {
            coop.util.CoopLog.warn(JointViewCapture.class, "Coop battle view skipped one thing it could not read", ex);
        }
    }
}
