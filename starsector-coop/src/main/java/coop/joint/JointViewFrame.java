package coop.joint;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * One picture of the battle for the partner's battle view: what the fighting machine's combat
 * engine shows, sent about 20 times a second while the partner's view is open
 * ({@link JointWire#JOINT_VIEW}, latest wins). The partner's game draws it with the same sprites,
 * so the partner can fly their ship from their own screen instead of watching a video.
 *
 * <p>Pure codec with a byte budget. One record per line, fields split by {@code |}, text fields
 * escaped by {@link CoopDelimited}. Positions are whole world units, angles whole degrees, levels
 * whole percent, colours {@code RRGGBBAA}.
 *
 * <pre>
 * H|battleId|seq|wallMs|combatMs|paused|mapW|mapH|pilot|fighter      header (pilot, fighter: ship n or -1)
 * G|sprite|rgba                                                        battle background
 * D|n|owner|kind|hullSize|sprite|w|h|cx|cy|shieldR|shieldX|shieldY|ring|inner|name|hullName
 * E|n|i|weaponId|x|y|hardpoint|cx|cy|sprite|under                      one weapon of ship n
 * J|n|i|x|y|angle|width|length|rgba                                    one engine nozzle of ship n
 * Q|t|kind|sprite|core|fringe|length|width|cx|cy                       one kind of shot
 * S|n|x|y|facing|vx|vy|hull|flux|hard|flags|alpha|shieldFacing|shieldArc|angles
 * M|n|cr|speed|system|state|cooldownTenths|ammo|maxAmmo|group|groups|target|guns
 * K|hull|hullMax|armor|flux|fluxMax|hard|shield|shieldOn|overloadTenths|ventTenths|peak|maxSpeed|boost|pullBack|defense
 * L|group|weaponId|type|ammo|maxAmmo|cooldown|range|arc|arcFacing|drawn|flags   one weapon of the pilot's ship
 * W|wing|alive|size|returning                                          one fighter wing of the pilot's ship
 * O|index|x|y|owner|type                                               objective
 * X|x|y|radius|rgba                                                    explosion this frame
 * B|x1|y1|x2|y2|width|core|fringe|brightness                           beam
 * P|t|x|y|vx|vy|facing|alpha                                           shot (projectile or missile)
 * A|x|y|radius|facing                                                  asteroid
 * </pre>
 *
 * Definitions ({@code G D E J Q}) are not in every frame: the fighting machine sends each when it
 * first appears and then repeats them in turn ({@link JointViewDefSchedule}), and the partner keeps
 * them for the battle. Ship {@code kind} is any of {@code a} (ally manager), {@code p} (the
 * partner's ship), {@code c} (fighter craft), {@code m} (module), {@code s} (station). Ship
 * {@code flags} is any of {@code h} (hulk), {@code o} (overloaded), {@code v} (venting),
 * {@code f} (phased), {@code e} (engines lit), {@code b} (backing), {@code x} (flamed out),
 * {@code y} (system on), {@code r} (retreating). {@code angles} is the weapons' facings in their
 * {@code E} order, comma separated. {@code groups} is {@code count:autofire} per weapon group,
 * comma separated; {@code guns} is {@code i:ammo:maxAmmo:cooldown%:disabled} per weapon of the
 * selected group, comma separated. Shot {@code kind} is {@code b} (bolt drawn as a streak),
 * {@code s} (sprite bullet), {@code g} (plasma glow ball; {@code length} is the glow's radius) or
 * {@code m} (missile); an older partner draws {@code g} as a streak. {@code X} carries ship deaths,
 * area explosions (flak, missile blast areas) and the flash where a shot hit something.
 *
 * <p>{@code K L W} describe the pilot's own ship for the loadout HUD and follow its {@code M}
 * record. {@code K} is whole hull points, armor percent, whole flux, the shield type ({@code n}
 * none, {@code f} front, {@code o} omni, {@code p} phase cloak), seconds of peak time left
 * ({@code -1} when the ship does not lose CR) and the top speed. {@code L} is one weapon in every
 * group, in group order: {@code type} is {@code b} ballistic, {@code e} energy, {@code m} missile
 * or {@code o} other; {@code drawn} is the weapon's index in the ship's {@code E} records (its
 * slot, for range arcs) or {@code -1}; {@code flags} is any of {@code d} (disabled), {@code f}
 * (firing), {@code b} (beam). Older partners skip these records.
 *
 * <p><b>Budget.</b> Records go out in the order above and the lists are expected nearest first,
 * so when a frame would pass {@code maxBytes} the far shots and asteroids are what is dropped. The
 * header, the pilot's own records ({@code M K L W}) and the ships are written first.
 */
public record JointViewFrame(Header header, Background background, List<ShipDef> shipDefs,
                             List<WeaponDef> weaponDefs, List<EngineDef> engineDefs, List<ShotDef> shotDefs,
                             List<Ship> ships, Pilot pilot, List<JointTacticalSnapshot.Objective> objectives,
                             List<Blast> blasts, List<Beam> beams, List<Shot> shots, List<Rock> rocks) {

    public static final String TAG = "H|";
    public static final int DEFAULT_MAX_BYTES = 48_000;

    public record Header(String battleId, long seq, long wallMillis, long combatMillis, boolean paused,
                         float mapWidth, float mapHeight, int pilot, int fighter) {
        public Header {
            battleId = battleId == null ? "" : battleId;
        }
    }

    public record Background(String sprite, int color) {
        public Background {
            sprite = sprite == null ? "" : sprite;
        }
    }

    /** @param owner 0 the fighting player's side, 1 enemy, other neutral */
    public record ShipDef(int n, int owner, String kind, int hullSize, String sprite, float width, float height,
                          float centerX, float centerY, float shieldRadius, float shieldX, float shieldY,
                          int ringColor, int innerColor, String name, String hullName) {
        public ShipDef {
            kind = kind == null ? "" : kind;
            sprite = sprite == null ? "" : sprite;
            name = name == null ? "" : name;
            hullName = hullName == null ? "" : hullName;
        }

        public boolean has(char k) {
            return kind.indexOf(k) >= 0;
        }
    }

    /** @param x forward of the ship's centre, @param y to its left, both in the ship's own frame */
    public record WeaponDef(int n, int index, String weaponId, float x, float y, boolean hardpoint, float centerX,
                            float centerY, String sprite, String under) {
        public WeaponDef {
            weaponId = weaponId == null ? "" : weaponId;
            sprite = sprite == null ? "" : sprite;
            under = under == null ? "" : under;
        }
    }

    /** A nozzle in the ship's own frame; {@code angle} relative to the ship's facing. */
    public record EngineDef(int n, int index, float x, float y, float angle, float width, float length, int color) {
    }

    public record ShotDef(int t, char kind, String sprite, int core, int fringe, float length, float width,
                          float centerX, float centerY) {
        public ShotDef {
            sprite = sprite == null ? "" : sprite;
        }
    }

    public record Ship(int n, float x, float y, float facing, float vx, float vy, int hull, int flux, int hard,
                       String flags, int alpha, float shieldFacing, float shieldArc, float[] angles) {
        public Ship {
            flags = flags == null ? "" : flags;
            angles = angles == null ? new float[0] : angles;
        }

        public boolean has(char flag) {
            return flags.indexOf(flag) >= 0;
        }
    }

    public record Group(int weapons, boolean autofire) {
    }

    public record Gun(int index, int ammo, int maxAmmo, int cooldown, boolean disabled) {
    }

    /**
     * The pilot ship's condition ({@code K}). {@code shield}: {@code n} none, {@code f} front,
     * {@code o} omni, {@code p} phase cloak; {@code shieldOn} is a raised shield or an active cloak.
     * {@code peakSeconds} is -1 when the ship does not lose CR in combat. {@code defense} names the
     * ship's right-click system (a phase cloak or another), empty when it has none.
     */
    public record Status(int hull, int hullMax, int armor, int flux, int fluxMax, int hard, char shield,
                         boolean shieldOn, int overloadTenths, int ventTenths, int peakSeconds, int maxSpeed,
                         boolean boost, boolean pullBack, String defense) {
        public Status {
            defense = defense == null ? "" : defense;
        }

        /** Without the defence system's name. */
        public Status(int hull, int hullMax, int armor, int flux, int fluxMax, int hard, char shield, boolean shieldOn,
                      int overloadTenths, int ventTenths, int peakSeconds, int maxSpeed, boolean boost,
                      boolean pullBack) {
            this(hull, hullMax, armor, flux, fluxMax, hard, shield, shieldOn, overloadTenths, ventTenths, peakSeconds,
                    maxSpeed, boost, pullBack, "");
        }
    }

    /**
     * One weapon of the pilot's ship ({@code L}), in any group. {@code type}: {@code b} ballistic,
     * {@code e} energy, {@code m} missile, {@code o} other. {@code drawn} is its index among the
     * ship's {@code E} records, or -1 when it has no sprite there.
     */
    public record Arm(int group, String weaponId, char type, int ammo, int maxAmmo, int cooldown, int range,
                      int arc, int arcFacing, int drawn, String flags) {
        public Arm {
            weaponId = weaponId == null ? "" : weaponId;
            flags = flags == null ? "" : flags;
        }

        public boolean has(char flag) {
            return flags.indexOf(flag) >= 0;
        }
    }

    /** One fighter wing of the pilot's ship ({@code W}). */
    public record Wing(String name, int alive, int size, int returning) {
        public Wing {
            name = name == null ? "" : name;
        }
    }

    /**
     * The partner's own ship, for the HUD. {@code state}: {@code r} ready, {@code a} active,
     * {@code c} cooling down, {@code o} out of charges, {@code n} no system. {@code status},
     * {@code arms} and {@code wings} come from the {@code K L W} records; null and empty from a
     * fighting machine that does not send them.
     */
    public record Pilot(int n, int cr, int speed, String system, char state, int cooldownTenths, int ammo,
                        int maxAmmo, int group, List<Group> groups, int target, List<Gun> guns, Status status,
                        List<Arm> arms, List<Wing> wings) {
        public Pilot {
            system = system == null ? "" : system;
            groups = groups == null ? List.of() : List.copyOf(groups);
            guns = guns == null ? List.of() : List.copyOf(guns);
            arms = arms == null ? List.of() : List.copyOf(arms);
            wings = wings == null ? List.of() : List.copyOf(wings);
        }

        /** Without the loadout records. */
        public Pilot(int n, int cr, int speed, String system, char state, int cooldownTenths, int ammo, int maxAmmo,
                     int group, List<Group> groups, int target, List<Gun> guns) {
            this(n, cr, speed, system, state, cooldownTenths, ammo, maxAmmo, group, groups, target, guns, null, null,
                    null);
        }

        Pilot withLoadout(Status status, List<Arm> arms, List<Wing> wings) {
            return new Pilot(n, cr, speed, system, state, cooldownTenths, ammo, maxAmmo, group, groups, target, guns,
                    status, arms, wings);
        }
    }

    public record Blast(float x, float y, float radius, int color) {
    }

    public record Beam(float x1, float y1, float x2, float y2, float width, int core, int fringe, int brightness) {
    }

    public record Shot(int t, float x, float y, float vx, float vy, float facing, int alpha) {
    }

    public record Rock(float x, float y, float radius, float facing) {
    }

    public JointViewFrame {
        shipDefs = copy(shipDefs);
        weaponDefs = copy(weaponDefs);
        engineDefs = copy(engineDefs);
        shotDefs = copy(shotDefs);
        ships = copy(ships);
        objectives = copy(objectives);
        blasts = copy(blasts);
        beams = copy(beams);
        shots = copy(shots);
        rocks = copy(rocks);
    }

    private static <T> List<T> copy(List<T> list) {
        return list == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(list));
    }

    // ---- encode ----------------------------------------------------------------------------------

    public String encode(int maxBytes) {
        int budget = maxBytes <= 0 ? DEFAULT_MAX_BYTES : maxBytes;
        StringBuilder out = new StringBuilder(Math.min(budget, 64 * 1024));
        Header h = header;
        out.append("H|").append(CoopDelimited.field(h.battleId())).append('|').append(h.seq()).append('|')
                .append(h.wallMillis()).append('|').append(h.combatMillis()).append('|').append(h.paused() ? 1 : 0)
                .append('|').append(i(h.mapWidth())).append('|').append(i(h.mapHeight())).append('|')
                .append(h.pilot()).append('|').append(h.fighter());
        Budget b = new Budget(out, budget);
        if (background != null) {
            b.add("G|" + CoopDelimited.field(background.sprite()) + '|' + rgba(background.color()));
        }
        for (ShipDef d : shipDefs) {
            if (!b.add(shipDef(d))) {
                break;
            }
        }
        for (WeaponDef w : weaponDefs) {
            if (!b.add("E|" + w.n() + '|' + w.index() + '|' + CoopDelimited.field(w.weaponId()) + '|' + i(w.x())
                    + '|' + i(w.y()) + '|' + (w.hardpoint() ? 1 : 0) + '|' + f1(w.centerX()) + '|' + f1(w.centerY())
                    + '|' + CoopDelimited.field(w.sprite()) + '|' + CoopDelimited.field(w.under()))) {
                break;
            }
        }
        for (EngineDef e : engineDefs) {
            if (!b.add("J|" + e.n() + '|' + e.index() + '|' + i(e.x()) + '|' + i(e.y()) + '|' + i(e.angle()) + '|'
                    + f1(e.width()) + '|' + f1(e.length()) + '|' + rgba(e.color()))) {
                break;
            }
        }
        for (ShotDef q : shotDefs) {
            if (!b.add("Q|" + q.t() + '|' + q.kind() + '|' + CoopDelimited.field(q.sprite()) + '|' + rgba(q.core())
                    + '|' + rgba(q.fringe()) + '|' + f1(q.length()) + '|' + f1(q.width()) + '|' + f1(q.centerX())
                    + '|' + f1(q.centerY()))) {
                break;
            }
        }
        if (pilot != null) {
            b.add(pilotLine(pilot));
            if (pilot.status() != null) {
                b.add(statusLine(pilot.status()));
            }
            for (Arm a : pilot.arms()) {
                if (!b.add(armLine(a))) {
                    break;
                }
            }
            for (Wing w : pilot.wings()) {
                b.add("W|" + CoopDelimited.field(w.name()) + '|' + w.alive() + '|' + w.size() + '|' + w.returning());
            }
        }
        boolean shipsFit = true;
        for (Ship s : ships) {
            if (!b.add(shipLine(s))) {
                shipsFit = false;
                break;
            }
        }
        if (!shipsFit) {
            return out.toString();
        }
        for (JointTacticalSnapshot.Objective o : objectives) {
            b.add("O|" + o.index() + '|' + i(o.x()) + '|' + i(o.y()) + '|' + o.owner() + '|'
                    + CoopDelimited.field(o.type()));
        }
        for (Blast x : blasts) {
            b.add("X|" + i(x.x()) + '|' + i(x.y()) + '|' + i(x.radius()) + '|' + rgba(x.color()));
        }
        for (Beam m : beams) {
            if (!b.add("B|" + i(m.x1()) + '|' + i(m.y1()) + '|' + i(m.x2()) + '|' + i(m.y2()) + '|' + f1(m.width())
                    + '|' + rgba(m.core()) + '|' + rgba(m.fringe()) + '|' + m.brightness())) {
                break;
            }
        }
        for (Shot p : shots) {
            if (!b.add("P|" + p.t() + '|' + i(p.x()) + '|' + i(p.y()) + '|' + i(p.vx()) + '|' + i(p.vy()) + '|'
                    + i(p.facing()) + '|' + p.alpha())) {
                break;
            }
        }
        for (Rock r : rocks) {
            if (!b.add("A|" + i(r.x()) + '|' + i(r.y()) + '|' + i(r.radius()) + '|' + i(r.facing()))) {
                break;
            }
        }
        return out.toString();
    }

    private static final class Budget {
        private final StringBuilder out;
        private final int max;

        Budget(StringBuilder out, int max) {
            this.out = out;
            this.max = max;
        }

        boolean add(String line) {
            if (out.length() + 1 + line.length() > max) {
                return false;
            }
            out.append('\n').append(line);
            return true;
        }
    }

    static String shipDef(ShipDef d) {
        return "D|" + d.n() + '|' + d.owner() + '|' + CoopDelimited.field(d.kind()) + '|' + d.hullSize() + '|'
                + CoopDelimited.field(d.sprite()) + '|' + f1(d.width()) + '|' + f1(d.height()) + '|'
                + f1(d.centerX()) + '|' + f1(d.centerY()) + '|' + i(d.shieldRadius()) + '|' + i(d.shieldX()) + '|'
                + i(d.shieldY()) + '|' + rgba(d.ringColor()) + '|' + rgba(d.innerColor()) + '|'
                + CoopDelimited.field(d.name()) + '|' + CoopDelimited.field(d.hullName());
    }

    static String shipLine(Ship s) {
        StringBuilder a = new StringBuilder(s.angles().length * 4);
        for (int k = 0; k < s.angles().length; k++) {
            if (k > 0) {
                a.append(',');
            }
            a.append(i(s.angles()[k]));
        }
        return "S|" + s.n() + '|' + i(s.x()) + '|' + i(s.y()) + '|' + i(s.facing()) + '|' + i(s.vx()) + '|'
                + i(s.vy()) + '|' + s.hull() + '|' + s.flux() + '|' + s.hard() + '|' + CoopDelimited.field(s.flags())
                + '|' + s.alpha() + '|' + i(s.shieldFacing()) + '|' + i(s.shieldArc()) + '|' + a;
    }

    static String pilotLine(Pilot p) {
        StringBuilder groups = new StringBuilder();
        for (Group g : p.groups()) {
            if (groups.length() > 0) {
                groups.append(',');
            }
            groups.append(g.weapons()).append(':').append(g.autofire() ? 1 : 0);
        }
        StringBuilder guns = new StringBuilder();
        for (Gun g : p.guns()) {
            if (guns.length() > 0) {
                guns.append(',');
            }
            guns.append(g.index()).append(':').append(g.ammo()).append(':').append(g.maxAmmo()).append(':')
                    .append(g.cooldown()).append(':').append(g.disabled() ? 1 : 0);
        }
        return "M|" + p.n() + '|' + p.cr() + '|' + p.speed() + '|' + CoopDelimited.field(p.system()) + '|'
                + p.state() + '|' + p.cooldownTenths() + '|' + p.ammo() + '|' + p.maxAmmo() + '|' + p.group() + '|'
                + groups + '|' + p.target() + '|' + guns;
    }

    static String statusLine(Status k) {
        return "K|" + k.hull() + '|' + k.hullMax() + '|' + k.armor() + '|' + k.flux() + '|' + k.fluxMax() + '|'
                + k.hard() + '|' + k.shield() + '|' + (k.shieldOn() ? 1 : 0) + '|' + k.overloadTenths() + '|'
                + k.ventTenths() + '|' + k.peakSeconds() + '|' + k.maxSpeed() + '|' + (k.boost() ? 1 : 0) + '|'
                + (k.pullBack() ? 1 : 0) + '|' + CoopDelimited.field(k.defense());
    }

    static String armLine(Arm a) {
        return "L|" + a.group() + '|' + CoopDelimited.field(a.weaponId()) + '|' + a.type() + '|' + a.ammo() + '|'
                + a.maxAmmo() + '|' + a.cooldown() + '|' + a.range() + '|' + a.arc() + '|' + a.arcFacing() + '|'
                + a.drawn() + '|' + CoopDelimited.field(a.flags());
    }

    static long i(float v) {
        return Float.isFinite(v) ? Math.round(v) : 0L;
    }

    /** One decimal, trailing ".0" dropped: sprite sizes and centres need better than whole units. */
    static String f1(float v) {
        if (!Float.isFinite(v)) {
            return "0";
        }
        long tenths = Math.round(v * 10f);
        if (tenths % 10 == 0) {
            return Long.toString(tenths / 10);
        }
        return String.format(Locale.ROOT, "%.1f", tenths / 10f);
    }

    /** ARGB int to {@code RRGGBBAA}. */
    public static String rgba(int argb) {
        int a = (argb >>> 24) & 0xFF;
        int rgb = argb & 0xFFFFFF;
        return String.format(Locale.ROOT, "%06x%02x", rgb, a);
    }

    /** {@code RRGGBBAA} (or {@code RRGGBB}, opaque) to ARGB; opaque white when unreadable. */
    public static int parseRgba(String text) {
        try {
            if (text.length() == 8) {
                long v = Long.parseLong(text, 16);
                return (int) (((v & 0xFF) << 24) | (v >>> 8));
            }
            if (text.length() == 6) {
                return 0xFF000000 | Integer.parseInt(text, 16);
            }
        } catch (RuntimeException ex) {
            // fall through
        }
        return 0xFFFFFFFF;
    }

    // ---- decode ----------------------------------------------------------------------------------

    /** Never throws; null when the header is missing or unreadable. One bad record is skipped. */
    public static JointViewFrame decode(String text) {
        if (text == null || !text.startsWith(TAG)) {
            return null;
        }
        String[] lines = text.split("\n");
        Header header;
        try {
            List<String> h = CoopDelimited.split(lines[0]);
            if (h.size() < 10) {
                return null;
            }
            header = new Header(h.get(1), Long.parseLong(h.get(2)), Long.parseLong(h.get(3)), Long.parseLong(h.get(4)),
                    "1".equals(h.get(5)), Float.parseFloat(h.get(6)), Float.parseFloat(h.get(7)),
                    Integer.parseInt(h.get(8)), Integer.parseInt(h.get(9)));
        } catch (RuntimeException ex) {
            return null;
        }
        Background background = null;
        List<ShipDef> shipDefs = new ArrayList<>();
        List<WeaponDef> weaponDefs = new ArrayList<>();
        List<EngineDef> engineDefs = new ArrayList<>();
        List<ShotDef> shotDefs = new ArrayList<>();
        List<Ship> ships = new ArrayList<>();
        Pilot pilot = null;
        Status status = null;
        List<Arm> arms = new ArrayList<>();
        List<Wing> wings = new ArrayList<>();
        List<JointTacticalSnapshot.Objective> objectives = new ArrayList<>();
        List<Blast> blasts = new ArrayList<>();
        List<Beam> beams = new ArrayList<>();
        List<Shot> shots = new ArrayList<>();
        List<Rock> rocks = new ArrayList<>();
        for (int k = 1; k < lines.length; k++) {
            String line = lines[k];
            if (line.length() < 2 || line.charAt(1) != '|') {
                continue;
            }
            try {
                List<String> f = CoopDelimited.split(line);
                switch (line.charAt(0)) {
                    case 'G' -> {
                        if (f.size() >= 3) {
                            background = new Background(f.get(1), parseRgba(f.get(2)));
                        }
                    }
                    case 'D' -> {
                        if (f.size() >= 17) {
                            shipDefs.add(new ShipDef(n(f, 1), n(f, 2), f.get(3), n(f, 4), f.get(5), fl(f, 6), fl(f, 7),
                                    fl(f, 8), fl(f, 9), fl(f, 10), fl(f, 11), fl(f, 12), parseRgba(f.get(13)),
                                    parseRgba(f.get(14)), f.get(15), f.get(16)));
                        }
                    }
                    case 'E' -> {
                        if (f.size() >= 11) {
                            weaponDefs.add(new WeaponDef(n(f, 1), n(f, 2), f.get(3), fl(f, 4), fl(f, 5),
                                    "1".equals(f.get(6)), fl(f, 7), fl(f, 8), f.get(9), f.get(10)));
                        }
                    }
                    case 'J' -> {
                        if (f.size() >= 9) {
                            engineDefs.add(new EngineDef(n(f, 1), n(f, 2), fl(f, 3), fl(f, 4), fl(f, 5), fl(f, 6),
                                    fl(f, 7), parseRgba(f.get(8))));
                        }
                    }
                    case 'Q' -> {
                        if (f.size() >= 10 && !f.get(2).isEmpty()) {
                            shotDefs.add(new ShotDef(n(f, 1), f.get(2).charAt(0), f.get(3), parseRgba(f.get(4)),
                                    parseRgba(f.get(5)), fl(f, 6), fl(f, 7), fl(f, 8), fl(f, 9)));
                        }
                    }
                    case 'S' -> {
                        if (f.size() >= 15) {
                            ships.add(new Ship(n(f, 1), fl(f, 2), fl(f, 3), fl(f, 4), fl(f, 5), fl(f, 6), n(f, 7),
                                    n(f, 8), n(f, 9), f.get(10), n(f, 11), fl(f, 12), fl(f, 13), angles(f.get(14))));
                        }
                    }
                    case 'M' -> {
                        if (f.size() >= 13 && !f.get(5).isEmpty()) {
                            pilot = new Pilot(n(f, 1), n(f, 2), n(f, 3), f.get(4), f.get(5).charAt(0), n(f, 6),
                                    n(f, 7), n(f, 8), n(f, 9), groups(f.get(10)), n(f, 11), guns(f.get(12)));
                        }
                    }
                    case 'K' -> {
                        if (f.size() >= 15 && !f.get(7).isEmpty()) {
                            status = new Status(n(f, 1), n(f, 2), n(f, 3), n(f, 4), n(f, 5), n(f, 6), f.get(7).charAt(0),
                                    "1".equals(f.get(8)), n(f, 9), n(f, 10), n(f, 11), n(f, 12), "1".equals(f.get(13)),
                                    "1".equals(f.get(14)), f.size() >= 16 ? f.get(15) : "");
                        }
                    }
                    case 'L' -> {
                        if (f.size() >= 12 && !f.get(3).isEmpty()) {
                            arms.add(new Arm(n(f, 1), f.get(2), f.get(3).charAt(0), n(f, 4), n(f, 5), n(f, 6), n(f, 7),
                                    n(f, 8), n(f, 9), n(f, 10), f.get(11)));
                        }
                    }
                    case 'W' -> {
                        if (f.size() >= 5) {
                            wings.add(new Wing(f.get(1), n(f, 2), n(f, 3), n(f, 4)));
                        }
                    }
                    case 'O' -> {
                        if (f.size() >= 6) {
                            objectives.add(new JointTacticalSnapshot.Objective(n(f, 1), fl(f, 2), fl(f, 3), n(f, 4),
                                    f.get(5)));
                        }
                    }
                    case 'X' -> {
                        if (f.size() >= 5) {
                            blasts.add(new Blast(fl(f, 1), fl(f, 2), fl(f, 3), parseRgba(f.get(4))));
                        }
                    }
                    case 'B' -> {
                        if (f.size() >= 9) {
                            beams.add(new Beam(fl(f, 1), fl(f, 2), fl(f, 3), fl(f, 4), fl(f, 5), parseRgba(f.get(6)),
                                    parseRgba(f.get(7)), n(f, 8)));
                        }
                    }
                    case 'P' -> {
                        if (f.size() >= 8) {
                            shots.add(new Shot(n(f, 1), fl(f, 2), fl(f, 3), fl(f, 4), fl(f, 5), fl(f, 6), n(f, 7)));
                        }
                    }
                    case 'A' -> {
                        if (f.size() >= 5) {
                            rocks.add(new Rock(fl(f, 1), fl(f, 2), fl(f, 3), fl(f, 4)));
                        }
                    }
                    default -> {
                        // a record from a newer fighter: ignored
                    }
                }
            } catch (RuntimeException ex) {
                // one bad record never costs the whole frame
            }
        }
        if (pilot != null && (status != null || !arms.isEmpty() || !wings.isEmpty())) {
            pilot = pilot.withLoadout(status, arms, wings);
        }
        return new JointViewFrame(header, background, shipDefs, weaponDefs, engineDefs, shotDefs, ships, pilot,
                objectives, blasts, beams, shots, rocks);
    }

    private static int n(List<String> f, int index) {
        return Integer.parseInt(f.get(index));
    }

    private static float fl(List<String> f, int index) {
        float v = Float.parseFloat(f.get(index));
        if (!Float.isFinite(v)) {
            throw new NumberFormatException("not finite");
        }
        return v;
    }

    static float[] angles(String text) {
        if (text == null || text.isEmpty()) {
            return new float[0];
        }
        String[] parts = text.split(",");
        float[] out = new float[parts.length];
        for (int k = 0; k < parts.length; k++) {
            try {
                out[k] = Float.parseFloat(parts[k]);
            } catch (NumberFormatException ex) {
                out[k] = Float.NaN; // that weapon is drawn at the ship's facing
            }
        }
        return out;
    }

    static List<Group> groups(String text) {
        List<Group> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String part : text.split(",")) {
            String[] p = part.split(":");
            if (p.length >= 2) {
                try {
                    out.add(new Group(Integer.parseInt(p[0]), "1".equals(p[1])));
                } catch (NumberFormatException ex) {
                    // skipped
                }
            }
        }
        return out;
    }

    static List<Gun> guns(String text) {
        List<Gun> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String part : text.split(",")) {
            String[] p = part.split(":");
            if (p.length >= 5) {
                try {
                    out.add(new Gun(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]),
                            Integer.parseInt(p[3]), "1".equals(p[4])));
                } catch (NumberFormatException ex) {
                    // skipped
                }
            }
        }
        return out;
    }
}
