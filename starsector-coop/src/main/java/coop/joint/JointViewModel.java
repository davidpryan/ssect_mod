package coop.joint;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Partner side of the battle view, minus drawing: keeps the definitions and the last few
 * {@link JointViewFrame}s of the battle, and works out what to show at any moment by moving every
 * ship between the two frames around {@link JointViewClock#showAt}. Shots move on their own
 * velocity from the nearer frame. Pure, so the whole playback is unit-tested;
 * {@code JointBattleViewPanel} draws the {@link Scene}.
 */
public final class JointViewModel {

    public static final int KEEP_FRAMES = 24;
    /** With no newer frame, ships coast on their velocity this long and then hold. */
    static final long MAX_COAST_MILLIS = 250L;
    static final long BLAST_MILLIS = 900L;

    public record ShownShip(JointViewFrame.ShipDef def, JointViewFrame.Ship state,
                            List<JointViewFrame.WeaponDef> weapons, List<JointViewFrame.EngineDef> engines) {
        /** Facing of weapon {@code i}, or the ship's facing when the frame has none for it. */
        public float weaponAngle(int i) {
            float[] a = state.angles();
            return i >= 0 && i < a.length && Float.isFinite(a[i]) ? a[i] : state.facing();
        }
    }

    public record ShownShot(JointViewFrame.ShotDef def, float x, float y, float facing, int alpha) {
    }

    /** @param age 0 when it went off, 1 when it is gone */
    public record ShownBlast(float x, float y, float radius, int color, float age) {
    }

    public record Scene(JointViewFrame.Header header, JointViewFrame.Background background, List<ShownShip> ships,
                        JointViewFrame.Pilot pilot, ShownShip pilotShip, ShownShip fighterShip,
                        List<ShownShot> shots, List<JointViewFrame.Beam> beams, List<JointViewFrame.Rock> rocks,
                        List<ShownBlast> blasts, List<JointTacticalSnapshot.Objective> objectives,
                        long sinceFrameMillis) {
    }

    private record Received(JointViewFrame frame, long arrived, Map<Integer, JointViewFrame.Ship> byNumber) {
        long wall() {
            return frame.header().wallMillis();
        }
    }

    private record ActiveBlast(JointViewFrame.Blast blast, long startedAt) {
    }

    private String battleId;
    private long lastSeq = Long.MIN_VALUE;
    private long lastArrival = Long.MIN_VALUE;
    private final Map<Integer, JointViewFrame.ShipDef> shipDefs = new HashMap<>();
    private final Map<Integer, TreeMap<Integer, JointViewFrame.WeaponDef>> weaponDefs = new HashMap<>();
    private final Map<Integer, TreeMap<Integer, JointViewFrame.EngineDef>> engineDefs = new HashMap<>();
    private final Map<Integer, JointViewFrame.ShotDef> shotDefs = new HashMap<>();
    private JointViewFrame.Background background;
    private final ArrayDeque<Received> frames = new ArrayDeque<>();
    private final JointViewClock clock = new JointViewClock();
    private final List<ActiveBlast> active = new ArrayList<>();
    private long blastsShownTo = Long.MIN_VALUE;
    private long received;
    private long skipped;

    /** @return false when the frame is unreadable or older than one already held */
    public boolean offer(JointViewFrame frame, long arrivedMillis) {
        if (frame == null) {
            skipped++;
            return false;
        }
        JointViewFrame.Header h = frame.header();
        if (!h.battleId().equals(battleId)) {
            resetFor(h.battleId());
        } else if (h.seq() <= lastSeq) {
            skipped++;
            return false;
        }
        lastSeq = h.seq();
        lastArrival = arrivedMillis;
        received++;
        if (coop.debug.CoopTestBurst.recording()) {
            coop.debug.CoopTestBurst.event("view.frame", "seq", h.seq(), "wallMillis", h.wallMillis(),
                    "combatMillis", h.combatMillis(), "arrivedMillis", arrivedMillis, "paused", h.paused());
        }
        if (frame.background() != null) {
            background = frame.background();
        }
        for (JointViewFrame.ShipDef d : frame.shipDefs()) {
            shipDefs.put(d.n(), d);
            weaponDefs.remove(d.n());
            engineDefs.remove(d.n());
        }
        for (JointViewFrame.WeaponDef w : frame.weaponDefs()) {
            weaponDefs.computeIfAbsent(w.n(), k -> new TreeMap<>()).put(w.index(), w);
        }
        for (JointViewFrame.EngineDef e : frame.engineDefs()) {
            engineDefs.computeIfAbsent(e.n(), k -> new TreeMap<>()).put(e.index(), e);
        }
        for (JointViewFrame.ShotDef q : frame.shotDefs()) {
            shotDefs.put(q.t(), q);
        }
        Map<Integer, JointViewFrame.Ship> byNumber = new HashMap<>();
        for (JointViewFrame.Ship s : frame.ships()) {
            byNumber.put(s.n(), s);
        }
        frames.addLast(new Received(frame, arrivedMillis, byNumber));
        while (frames.size() > KEEP_FRAMES) {
            frames.pollFirst();
        }
        clock.onFrame(h.wallMillis(), arrivedMillis);
        return true;
    }

    private void resetFor(String id) {
        battleId = id;
        lastSeq = Long.MIN_VALUE;
        shipDefs.clear();
        weaponDefs.clear();
        engineDefs.clear();
        shotDefs.clear();
        background = null;
        frames.clear();
        clock.reset();
        active.clear();
        blastsShownTo = Long.MIN_VALUE;
    }

    public boolean hasPicture() {
        return !frames.isEmpty();
    }

    public long receivedCount() {
        return received;
    }

    public long skippedCount() {
        return skipped;
    }

    public int shipDefCount() {
        return shipDefs.size();
    }

    public JointViewClock clock() {
        return clock;
    }

    /** The newest frame's sequence number, for the pilot line's ack; 0 before any. */
    public long lastSeq() {
        return frames.isEmpty() ? 0L : lastSeq;
    }

    /**
     * How the last {@link #scene} was made, for the test runner's burst trace: the wall time asked for,
     * the fighter-clock moment shown, the frames before ({@code a}) and after ({@code b}, -1 when
     * none) with their sequence numbers and fighter wall times, the blend between them, and whether
     * it coasted past the newest frame (no {@code b}).
     */
    public record SceneTrace(double nowMillis, double shownAt, long aSeq, long aWall, long bSeq, long bWall,
                             float alpha, boolean coasted) {
    }

    private SceneTrace lastTrace;

    /** The last {@link #scene}'s trace, or null before the first. Read-only. */
    public SceneTrace lastSceneTrace() {
        return lastTrace;
    }

    /** What to draw at {@code nowMillis} (this machine's wall clock), or null before the first frame. */
    public Scene scene(long nowMillis) {
        return scene((double) nowMillis);
    }

    /**
     * {@link #scene(long)} at a fractional time. The panel passes the precise time read at the top
     * of its frame, before any decoding, so whole-millisecond steps and decode time do not make a
     * ship flying straight speed up and slow down.
     */
    public Scene scene(double nowMillis) {
        if (frames.isEmpty()) {
            return null;
        }
        double t = clock.showAt(nowMillis);
        Received a = null;
        Received b = null;
        Received beforeA = null;
        for (Received r : frames) {
            if (r.wall() <= t) {
                beforeA = a;
                a = r;
            } else {
                b = r;
                break;
            }
        }
        if (a == null) {
            a = frames.peekFirst(); // before the first frame: hold it
            b = null;
            t = a.wall();
        }
        float alpha = 0f;
        if (b != null && b.wall() > a.wall()) {
            alpha = clamp01((float) ((t - a.wall()) / (double) (b.wall() - a.wall())));
        }
        float rate = rate(beforeA, a, b);
        double sinceA = Math.max(0.0, t - a.wall());
        if (b == null) {
            sinceA = Math.min(sinceA, MAX_COAST_MILLIS);
        }
        float coastSeconds = (float) (sinceA * rate / 1000.0);
        Received near = b != null && alpha >= 0.5f ? b : a;
        lastTrace = new SceneTrace(nowMillis, t, a.frame().header().seq(), a.wall(),
                b == null ? -1L : b.frame().header().seq(), b == null ? -1L : b.wall(), alpha, b == null);

        List<ShownShip> ships = new ArrayList<>();
        ShownShip pilotShip = null;
        ShownShip fighterShip = null;
        JointViewFrame.Header header = near.frame().header();
        for (JointViewFrame.Ship sa : a.frame().ships()) {
            JointViewFrame.Ship sb = b == null ? null : b.byNumber().get(sa.n());
            JointViewFrame.Ship shown = sb != null ? lerp(sa, sb, alpha) : coast(sa, coastSeconds);
            ShownShip ship = shown(shown);
            ships.add(ship);
        }
        if (b != null && alpha >= 0.5f) {
            for (JointViewFrame.Ship sb : b.frame().ships()) {
                if (!a.byNumber().containsKey(sb.n())) {
                    ships.add(shown(sb));
                }
            }
        }
        for (ShownShip s : ships) {
            if (s.state().n() == header.pilot()) {
                pilotShip = s;
            }
            if (s.state().n() == header.fighter()) {
                fighterShip = s;
            }
        }

        List<ShownShot> shots = new ArrayList<>();
        float shotSeconds = (float) ((t - near.wall()) * rate / 1000.0);
        if (near == a) {
            shotSeconds = coastSeconds;
        }
        for (JointViewFrame.Shot p : near.frame().shots()) {
            JointViewFrame.ShotDef def = shotDefs.get(p.t());
            if (def == null) {
                continue;
            }
            shots.add(new ShownShot(def, p.x() + p.vx() * shotSeconds, p.y() + p.vy() * shotSeconds, p.facing(),
                    p.alpha()));
        }

        long shownTo = (long) Math.floor(t); // frame walls are whole milliseconds
        long nowWhole = (long) Math.floor(nowMillis);
        if (blastsShownTo == Long.MIN_VALUE) {
            blastsShownTo = shownTo; // a view opened mid-battle shows no old explosions
        }
        for (Received r : frames) {
            if (r.wall() > blastsShownTo && r.wall() <= shownTo) {
                for (JointViewFrame.Blast x : r.frame().blasts()) {
                    active.add(new ActiveBlast(x, nowWhole));
                }
            }
        }
        blastsShownTo = Math.max(blastsShownTo, shownTo);
        List<ShownBlast> blasts = new ArrayList<>();
        for (Iterator<ActiveBlast> it = active.iterator(); it.hasNext(); ) {
            ActiveBlast x = it.next();
            long age = nowWhole - x.startedAt();
            if (age > BLAST_MILLIS || age < 0) {
                it.remove();
                continue;
            }
            blasts.add(new ShownBlast(x.blast().x(), x.blast().y(), x.blast().radius(), x.blast().color(),
                    age / (float) BLAST_MILLIS));
        }

        return new Scene(header, background, Collections.unmodifiableList(ships), near.frame().pilot(), pilotShip,
                fighterShip, shots, near.frame().beams(), near.frame().rocks(), blasts, near.frame().objectives(),
                Math.max(0L, nowWhole - lastArrival));
    }

    private ShownShip shown(JointViewFrame.Ship state) {
        JointViewFrame.ShipDef def = shipDefs.get(state.n());
        TreeMap<Integer, JointViewFrame.WeaponDef> w = weaponDefs.get(state.n());
        TreeMap<Integer, JointViewFrame.EngineDef> e = engineDefs.get(state.n());
        return new ShownShip(def, state, w == null ? List.of() : new ArrayList<>(w.values()),
                e == null ? List.of() : new ArrayList<>(e.values()));
    }

    /** Combat seconds per real second between the frames: 0 paused, below 1 slowed. */
    static float rate(Received beforeA, Received a, Received b) {
        if (a.frame().header().paused()) {
            return 0f;
        }
        Received from = b != null ? a : beforeA;
        Received to = b != null ? b : a;
        if (from == null || to == null || to.wall() <= from.wall()) {
            return 1f;
        }
        float r = (to.frame().header().combatMillis() - from.frame().header().combatMillis())
                / (float) (to.wall() - from.wall());
        return Float.isFinite(r) ? Math.max(0f, Math.min(4f, r)) : 1f;
    }

    static JointViewFrame.Ship lerp(JointViewFrame.Ship a, JointViewFrame.Ship b, float t) {
        JointViewFrame.Ship near = t < 0.5f ? a : b;
        float[] angles;
        if (a.angles().length == b.angles().length) {
            angles = new float[a.angles().length];
            for (int i = 0; i < angles.length; i++) {
                angles[i] = lerpAngle(a.angles()[i], b.angles()[i], t);
            }
        } else {
            angles = near.angles();
        }
        boolean bothShields = a.shieldArc() > 0f && b.shieldArc() > 0f;
        return new JointViewFrame.Ship(a.n(), lerp(a.x(), b.x(), t), lerp(a.y(), b.y(), t),
                lerpAngle(a.facing(), b.facing(), t), lerp(a.vx(), b.vx(), t), lerp(a.vy(), b.vy(), t), near.hull(),
                near.flux(), near.hard(), near.flags(), Math.round(lerp(a.alpha(), b.alpha(), t)),
                bothShields ? lerpAngle(a.shieldFacing(), b.shieldFacing(), t) : near.shieldFacing(),
                bothShields ? lerp(a.shieldArc(), b.shieldArc(), t) : near.shieldArc(), angles);
    }

    static JointViewFrame.Ship coast(JointViewFrame.Ship s, float seconds) {
        if (seconds <= 0f) {
            return s;
        }
        return new JointViewFrame.Ship(s.n(), s.x() + s.vx() * seconds, s.y() + s.vy() * seconds, s.facing(), s.vx(),
                s.vy(), s.hull(), s.flux(), s.hard(), s.flags(), s.alpha(), s.shieldFacing(), s.shieldArc(),
                s.angles());
    }

    static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** Along the shorter way round, in degrees. */
    static float lerpAngle(float a, float b, float t) {
        if (!Float.isFinite(a) || !Float.isFinite(b)) {
            return Float.isFinite(b) ? b : a;
        }
        float d = ((b - a) % 360f + 540f) % 360f - 180f;
        return a + d * t;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : v > 1f ? 1f : v;
    }
}
