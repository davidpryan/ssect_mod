package coop.joint;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * The battle view's content check without the game: given what one weapon, hull, fighter wing or
 * ship system is (read from the game by {@link JointViewCheck}), says how the battle view and its
 * HUD handle it and what will be missing. Pure, so every rule is unit-tested; the in-game check and
 * the offline data test both use it.
 *
 * <p>A {@link Finding} is {@code ok} (handled), {@code note} (handled, with a known limit worth
 * knowing, such as a custom script whose own extra visuals are not in the picture), {@code warn}
 * (shown, but something is drawn plainer or named by its id) or {@code fail} (not shown, or the
 * HUD cannot read it).
 */
final class JointViewContent {

    enum Level { OK, NOTE, WARN, FAIL }

    record Finding(String kind, String id, String name, Level level, String what) {
        Finding {
            name = name == null ? "" : name;
            what = what == null ? "" : what;
        }
    }

    private JointViewContent() {
    }

    // ---- shots -----------------------------------------------------------------------------------

    /**
     * How the view draws a projectile that is not a missile: {@code g} a plasma glow ball,
     * {@code s} its bullet sprite, {@code b} a two-colour streak (the game's own look for bolts drawn
     * as beams).
     */
    static char shotKind(String spawnType, String bulletSprite) {
        if ("PLASMA".equals(spawnType)) {
            return 'g';
        }
        return bulletSprite != null && !bulletSprite.isEmpty() ? 's' : 'b';
    }

    /** What one weapon is, as the game's spec says. {@code shot}: beam, missile, projectile or none. */
    record WeaponFacts(String id, String name, String type, String size, String shot, String spawnType,
                       String bulletSprite, String missileSprite, String turretSprite, String hardpointSprite,
                       boolean wpnFile, String turretGun, String hardpointGun, boolean explodes,
                       String scripts, boolean usesAmmo, int maxAmmo) {
        WeaponFacts {
            id = id == null ? "" : id;
            type = type == null ? "" : type;
            shot = shot == null ? "none" : shot;
            spawnType = spawnType == null ? "" : spawnType;
            scripts = scripts == null ? "" : scripts;
        }
    }

    /** One weapon's findings: name, mount sprites, barrels, its shots, scripts, ammo. */
    static List<Finding> weapon(WeaponFacts w, Predicate<String> spriteLoads) {
        List<Finding> out = new ArrayList<>();
        String name = w.name() == null || w.name().isBlank() ? null : w.name();
        boolean mountless = w.type().equals("LAUNCH_BAY") || w.type().equals("SYSTEM")
                || w.type().equals("STATION_MODULE");
        boolean decorative = w.type().equals("DECORATIVE");
        if (name == null && !mountless) {
            out.add(f(w, Level.WARN, "no name: the weapons panel shows its id"));
        }
        if (!mountless) {
            boolean turret = loads(w.turretSprite(), spriteLoads);
            boolean hardpoint = loads(w.hardpointSprite(), spriteLoads);
            if (!turret && !hardpoint) {
                if (!decorative) {
                    out.add(f(w, Level.WARN, "no mount sprite loads: drawn without its turret"));
                }
            } else if (!turret || !hardpoint) {
                out.add(f(w, Level.NOTE, (turret ? "hardpoint" : "turret") + " sprite does not load: that mount is drawn bare"));
            }
            if (!w.wpnFile()) {
                out.add(f(w, Level.WARN, "no data/weapons/" + w.id() + ".wpn: drawn without its barrels"));
            } else {
                if (!blank(w.turretGun()) && !loads(w.turretGun(), spriteLoads)) {
                    out.add(f(w, Level.WARN, "turret barrel sprite " + w.turretGun() + " does not load"));
                }
                if (!blank(w.hardpointGun()) && !loads(w.hardpointGun(), spriteLoads)) {
                    out.add(f(w, Level.WARN, "hardpoint barrel sprite " + w.hardpointGun() + " does not load"));
                }
            }
        }
        switch (w.shot()) {
            case "beam" -> out.add(f(w, Level.OK, "beam: drawn from the battle's beams, both colours and width"));
            case "missile" -> {
                if (loads(w.missileSprite(), spriteLoads)) {
                    out.add(f(w, Level.OK, "missile: drawn with its sprite and glow"));
                } else if (blank(w.missileSprite())) {
                    // The game gives it no picture either: its own script or glow is what a player sees.
                    out.add(f(w, Level.NOTE, "missile with no sprite of its own: drawn as a streak in its glow colour"));
                } else {
                    out.add(f(w, Level.WARN, "missile sprite " + w.missileSprite() + " does not load: drawn as a streak"));
                }
            }
            case "projectile" -> {
                char kind = shotKind(w.spawnType(), w.bulletSprite());
                if (!w.spawnType().isEmpty() && !List.of("BALLISTIC", "BALLISTIC_AS_BEAM", "PLASMA", "BEAM", "MISSILE")
                        .contains(w.spawnType())) {
                    out.add(f(w, Level.NOTE, "spawn type " + w.spawnType() + ": drawn as a streak"));
                } else if (kind == 's' && !loads(w.bulletSprite(), spriteLoads)) {
                    out.add(f(w, Level.WARN, "bullet sprite " + w.bulletSprite() + " does not load: drawn bare"));
                } else {
                    out.add(f(w, Level.OK, switch (kind) {
                        case 'g' -> "plasma: drawn as a glowing ball";
                        case 's' -> "shot: drawn with its bullet sprite";
                        default -> "bolt: drawn as a two-colour streak";
                    }));
                }
            }
            default -> {
                if (!mountless && !decorative) {
                    out.add(f(w, Level.NOTE, "fires nothing the view can see"));
                }
            }
        }
        if (w.explodes()) {
            out.add(f(w, Level.OK, "area explosion: drawn as a blast"));
        }
        if (!w.scripts().isEmpty()) {
            out.add(f(w, Level.NOTE, "custom script (" + w.scripts() + "): its own extra visuals are not in the picture"));
        }
        if (w.usesAmmo() && w.maxAmmo() <= 0) {
            out.add(f(w, Level.WARN, "uses ammo but has no maximum: the panel shows no count"));
        }
        return out;
    }

    // ---- hulls, wings, systems -------------------------------------------------------------------

    /**
     * One hull. {@code shield}: the shield type's name; {@code systemName} and {@code defenseName}
     * null when the hull names a system the game does not have; {@code missingWeapons} built-in
     * weapons with no spec.
     */
    record HullFacts(String id, String name, String sprite, String shield, String systemId, String systemName,
                     String defenseId, String defenseName, int bays, List<String> missingWeapons, boolean station,
                     boolean module) {
        HullFacts {
            id = id == null ? "" : id;
            shield = shield == null ? "" : shield;
            systemId = systemId == null ? "" : systemId;
            defenseId = defenseId == null ? "" : defenseId;
            missingWeapons = missingWeapons == null ? List.of() : List.copyOf(missingWeapons);
        }
    }

    static List<Finding> hull(HullFacts h, Predicate<String> spriteLoads) {
        List<Finding> out = new ArrayList<>();
        if (!loads(h.sprite(), spriteLoads)) {
            out.add(f("hull", h.id(), h.name(), Level.FAIL, "hull sprite does not load: drawn as a triangle"));
        }
        if (blank(h.name())) {
            out.add(f("hull", h.id(), h.name(), Level.WARN, "no name: the HUD shows the id"));
        }
        if (!List.of("NONE", "FRONT", "OMNI", "PHASE", "").contains(h.shield())) {
            out.add(f("hull", h.id(), h.name(), Level.WARN, "shield type " + h.shield() + ": the HUD says no shield"));
        }
        if (!h.systemId().isEmpty() && blank(h.systemName())) {
            out.add(f("hull", h.id(), h.name(), Level.WARN, "system " + h.systemId() + " has no spec or name"));
        }
        if (!h.defenseId().isEmpty() && blank(h.defenseName())) {
            out.add(f("hull", h.id(), h.name(), Level.WARN, "defense " + h.defenseId() + " has no spec or name"));
        }
        for (String w : h.missingWeapons()) {
            out.add(f("hull", h.id(), h.name(), Level.WARN, "built-in weapon " + w + " has no spec"));
        }
        if (out.isEmpty()) {
            String shape = h.station() ? "station" : h.module() ? "module" : "ship";
            out.add(f("hull", h.id(), h.name(), Level.OK, shape + ", " + shieldWords(h.shield())
                    + (h.systemId().isEmpty() ? "" : ", system " + h.systemName())
                    + (h.bays() > 0 ? ", " + h.bays() + " fighter bays" : "")));
        }
        return out;
    }

    static String shieldWords(String shield) {
        return switch (shield) {
            case "FRONT" -> "front shield";
            case "OMNI" -> "omni shield";
            case "PHASE" -> "phase cloak";
            default -> "no shield";
        };
    }

    record WingFacts(String id, String name, String sprite, int fighters) {
    }

    static List<Finding> wing(WingFacts w, Predicate<String> spriteLoads) {
        List<Finding> out = new ArrayList<>();
        if (!loads(w.sprite(), spriteLoads)) {
            out.add(f("wing", w.id(), w.name(), Level.FAIL, "fighter sprite does not load: drawn as triangles"));
        }
        if (blank(w.name())) {
            out.add(f("wing", w.id(), w.name(), Level.WARN, "no wing name: the HUD says \"wing\""));
        }
        if (w.fighters() <= 0) {
            out.add(f("wing", w.id(), w.name(), Level.WARN, "no fighters in the wing: the HUD shows 0/0"));
        }
        if (out.isEmpty()) {
            out.add(f("wing", w.id(), w.name(), Level.OK, w.fighters() + " fighters"));
        }
        return out;
    }

    record SystemFacts(String id, String name, boolean toggle, String scripts) {
    }

    static List<Finding> system(SystemFacts s) {
        List<Finding> out = new ArrayList<>();
        if (blank(s.name())) {
            out.add(f("system", s.id(), s.name(), Level.WARN, "no name: the HUD shows no system line"));
        } else {
            out.add(f("system", s.id(), s.name(), Level.OK, "F uses it at the mouse or the target; the HUD shows its state"
                    + (s.toggle() ? " (a toggle)" : "")));
        }
        if (!blank(s.scripts())) {
            out.add(f("system", s.id(), s.name(), Level.NOTE, "custom script: its own visuals are not in the picture"));
        }
        return out;
    }

    // ---- summary ---------------------------------------------------------------------------------

    /** Counts by level, then the warnings and failures, for the log and the report's head. */
    static String summary(List<Finding> all) {
        int[] counts = new int[Level.values().length];
        for (Finding f : all) {
            counts[f.level().ordinal()]++;
        }
        return String.format(Locale.ROOT, "%d checks: %d ok, %d notes, %d warnings, %d failures", all.size(),
                counts[0], counts[1], counts[2], counts[3]);
    }

    private static boolean loads(String sprite, Predicate<String> spriteLoads) {
        return !blank(sprite) && spriteLoads != null && spriteLoads.test(sprite);
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static Finding f(WeaponFacts w, Level level, String what) {
        return new Finding("weapon", w.id(), w.name(), level, what);
    }

    private static Finding f(String kind, String id, String name, Level level, String what) {
        return new Finding(kind, id, name, level, what);
    }
}
