package coop.joint;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Everything the partner's tactical map does except drawing: camera, picking, selection, composing
 * an order from clicks, and tracking sent orders until the fighting machine acknowledges them.
 * Pure, so the whole interaction is unit-tested; {@code JointTacticalMapPanel} only renders it and
 * forwards input.
 *
 * <p>Screen space is the panel's own: (0,0) bottom left, y up, as Starsector's UI and GL draw.
 * World space is the battle map, centre (0,0), y up.
 *
 * <p>Interaction, modelled on vanilla's war room:
 * <ul>
 *   <li>left click a ship you command selects it (shift adds); drag a box to select several; left
 *       click empty space clears;</li>
 *   <li>right click gives the obvious order: enemy ship = engage, friendly ship = escort, objective =
 *       capture (or defend if already yours), empty space = rally;</li>
 *   <li>or arm an order from the button row first ({@link #arm}), then left click its target;
 *       target-less orders (retreat, cancel, full assault, full retreat) send on arm.</li>
 * </ul>
 */
public final class JointTacticalMapModel {

    public enum State {
        IDLE, AWAITING_TARGET
    }

    /** One order sent and not yet answered. */
    public record Pending(JointOrder order, float sentAt) {
    }

    /** Last answer, for the status line. */
    public record Feedback(long seq, boolean accepted, String text, float at) {
    }

    public static final float PICK_RADIUS_PX = 14f;
    public static final float ACK_TIMEOUT_SECONDS = 3f;
    public static final float MIN_ZOOM = 0.005f;
    public static final float MAX_ZOOM = 2f;

    private final JointSeat seat;
    private JointCommandMode mode;

    private float viewWidth = 1f;
    private float viewHeight = 1f;
    private float centerX;
    private float centerY;
    private float zoom = 0.05f;

    private JointTacticalSnapshot snapshot;
    /** Draws ships between snapshots; see {@link JointTacticalMotion}. */
    private final JointTacticalMotion motion = new JointTacticalMotion();
    /** The local clock as of the last {@link #tick} or snapshot, which drawing and picking read. */
    private float clock;
    private final Set<String> selected = new LinkedHashSet<>();
    private State state = State.IDLE;
    private JointOrderType armed;
    private String armedArg = "";

    /** Where order seqs come from; shared across maps so a reopened map never repeats one. */
    private final java.util.function.LongSupplier seqs;
    private final Map<Long, Pending> pending = new LinkedHashMap<>();
    private final List<JointOrder> outbox = new ArrayList<>();
    private Feedback lastFeedback;

    public JointTacticalMapModel(JointSeat seat, JointCommandMode mode) {
        this(seat, mode, JointOrderSeq.SHARED);
    }

    /** @param seqs order seq source; see {@link JointOrderSeq} for why it must outlive one map */
    public JointTacticalMapModel(JointSeat seat, JointCommandMode mode, java.util.function.LongSupplier seqs) {
        this.seat = seat;
        this.mode = mode == null ? JointCommandMode.OFF : mode;
        this.seqs = seqs == null ? JointOrderSeq.SHARED : seqs;
    }

    // ---- data ------------------------------------------------------------------------------------

    /** Applies a decoded snapshot if it is newer; the first snapshot of a battle fits the camera. */
    public boolean offerSnapshot(JointTacticalSnapshot incoming) {
        return offerSnapshot(incoming, clock);
    }

    /** As {@link #offerSnapshot(JointTacticalSnapshot)}, arriving at local time {@code now} (seconds). */
    public boolean offerSnapshot(JointTacticalSnapshot incoming, float now) {
        if (incoming == null || !JointTacticalSnapshot.isNewer(incoming.battleId(), incoming.seq(), snapshot)) {
            return false;
        }
        clock = Math.max(clock, now);
        boolean newBattle = snapshot == null || !snapshot.battleId().equals(incoming.battleId());
        motion.accept(incoming, clock);
        snapshot = incoming;
        if (newBattle) {
            selected.clear();
            pending.clear();
            cancelArm();
            fitToMap();
        }
        JointRoster roster = incoming.roster();
        selected.removeIf(key -> {
            JointRoster.Entry entry = roster.get(key);
            return entry == null || !commandable(entry);
        });
        return true;
    }

    public JointTacticalSnapshot snapshot() {
        return snapshot;
    }

    /**
     * {@code {x, y, facing}} the map draws {@code entry} at now: moved on from its last report and
     * smoothed into the next one ({@link JointTacticalMotion}). Picking reads the same, so a click
     * lands on the ship where it is drawn.
     */
    public float[] shown(JointRoster.Entry entry) {
        return motion.shown(entry, clock);
    }

    public void setMode(JointCommandMode mode) {
        this.mode = mode == null ? JointCommandMode.OFF : mode;
    }

    public boolean commandable(JointRoster.Entry entry) {
        return entry != null && entry.alive() && !entry.station() && !entry.piloted()
                && mode.canCommand(seat, entry.owner());
    }

    // ---- camera ----------------------------------------------------------------------------------

    public void setViewport(float width, float height) {
        viewWidth = Math.max(1f, width);
        viewHeight = Math.max(1f, height);
    }

    public void fitToMap() {
        if (snapshot == null || snapshot.mapWidth() <= 0f || snapshot.mapHeight() <= 0f) {
            return;
        }
        centerX = 0f;
        centerY = 0f;
        zoom = clampZoom(Math.min(viewWidth / snapshot.mapWidth(), viewHeight / snapshot.mapHeight()) * 0.95f);
    }

    public float[] worldToScreen(float wx, float wy) {
        return new float[]{(wx - centerX) * zoom + viewWidth / 2f, (wy - centerY) * zoom + viewHeight / 2f};
    }

    public float[] screenToWorld(float sx, float sy) {
        return new float[]{(sx - viewWidth / 2f) / zoom + centerX, (sy - viewHeight / 2f) / zoom + centerY};
    }

    /** Drag with the middle button or the camera keys: moves the map with the cursor. */
    public void pan(float dxPx, float dyPx) {
        centerX -= dxPx / zoom;
        centerY -= dyPx / zoom;
    }

    /** Wheel zoom that keeps the world point under the cursor fixed. */
    public void zoomAt(float sx, float sy, float factor) {
        if (!(factor > 0f)) {
            return;
        }
        float[] before = screenToWorld(sx, sy);
        zoom = clampZoom(zoom * factor);
        float[] after = screenToWorld(sx, sy);
        centerX += before[0] - after[0];
        centerY += before[1] - after[1];
    }

    public float zoom() {
        return zoom;
    }

    private static float clampZoom(float z) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, z));
    }

    // ---- picking and selection -------------------------------------------------------------------

    /** Nearest living ship within the pick radius of the cursor, or null. */
    public JointRoster.Entry pickShip(float sx, float sy) {
        if (snapshot == null) {
            return null;
        }
        JointRoster.Entry best = null;
        float bestDist = Float.MAX_VALUE;
        for (JointRoster.Entry entry : snapshot.ships()) {
            if (!entry.alive()) {
                continue;
            }
            float[] at = shown(entry);
            float[] s = worldToScreen(at[0], at[1]);
            float radius = PICK_RADIUS_PX + entry.hullSize() * 2f;
            float d = (s[0] - sx) * (s[0] - sx) + (s[1] - sy) * (s[1] - sy);
            if (d <= radius * radius && d < bestDist) {
                bestDist = d;
                best = entry;
            }
        }
        return best;
    }

    /** Objective index within the pick radius, or -1. */
    public int pickObjective(float sx, float sy) {
        if (snapshot == null) {
            return -1;
        }
        float radius = PICK_RADIUS_PX * 1.5f;
        for (JointTacticalSnapshot.Objective o : snapshot.objectives()) {
            float[] s = worldToScreen(o.x(), o.y());
            if ((s[0] - sx) * (s[0] - sx) + (s[1] - sy) * (s[1] - sy) <= radius * radius) {
                return o.index();
            }
        }
        return -1;
    }

    public Set<String> selected() {
        return Collections.unmodifiableSet(selected);
    }

    public void selectBox(float sx1, float sy1, float sx2, float sy2, boolean add) {
        if (!add) {
            selected.clear();
        }
        if (snapshot == null) {
            return;
        }
        float minX = Math.min(sx1, sx2);
        float maxX = Math.max(sx1, sx2);
        float minY = Math.min(sy1, sy2);
        float maxY = Math.max(sy1, sy2);
        for (JointRoster.Entry entry : snapshot.ships()) {
            float[] at = shown(entry);
            float[] s = worldToScreen(at[0], at[1]);
            if (commandable(entry) && s[0] >= minX && s[0] <= maxX && s[1] >= minY && s[1] <= maxY) {
                selected.add(entry.key());
            }
        }
    }

    /** Selects every ship this seat commands (the "select all" key). */
    public void selectAll() {
        selected.clear();
        if (snapshot != null) {
            for (JointRoster.Entry entry : snapshot.ships()) {
                if (commandable(entry)) {
                    selected.add(entry.key());
                }
            }
        }
    }

    // ---- input -----------------------------------------------------------------------------------

    /** Left click. Returns true when it was used (selection or an armed order's target). */
    public boolean leftClick(float sx, float sy, boolean shift, float now) {
        if (state == State.AWAITING_TARGET) {
            return target(sx, sy, armed, armedArg, now);
        }
        JointRoster.Entry hit = pickShip(sx, sy);
        if (hit != null && commandable(hit)) {
            if (!shift) {
                selected.clear();
            }
            if (shift && selected.contains(hit.key())) {
                selected.remove(hit.key());
            } else {
                selected.add(hit.key());
            }
            return true;
        }
        if (!shift) {
            selected.clear();
        }
        return hit == null;
    }

    /** Right click: the obvious order for what is under the cursor. */
    public boolean rightClick(float sx, float sy, float now) {
        if (state == State.AWAITING_TARGET) {
            cancelArm();
            return true;
        }
        if (selected.isEmpty()) {
            return false;
        }
        JointRoster.Entry hit = pickShip(sx, sy);
        if (hit != null) {
            JointOrderType type = hit.owner() == JointShipOwner.ENEMY ? JointOrderType.ENGAGE : JointOrderType.ESCORT;
            return target(sx, sy, type, type == JointOrderType.ESCORT ? escortSize() : "", now);
        }
        int objective = pickObjective(sx, sy);
        if (objective >= 0) {
            boolean ours = snapshot.objectives().stream().anyMatch(o -> o.index() == objective && o.owner() == 0);
            return target(sx, sy, ours ? JointOrderType.DEFEND : JointOrderType.CAPTURE, "", now);
        }
        return target(sx, sy, JointOrderType.RALLY, "", now);
    }

    /**
     * Arms an order from the button row. Target-less orders are sent at once. Returns false when there
     * is nothing selected for an order that needs a selection.
     */
    public boolean arm(JointOrderType type, String arg, float now) {
        if (type == null) {
            return false;
        }
        if (!type.fleetWide() && selected.isEmpty()) {
            return false;
        }
        if (type.requiredTarget() == JointTargetKind.NONE || type == JointOrderType.FULL_ASSAULT
                || type == JointOrderType.FULL_RETREAT) {
            send(JointOrder.untargeted(seqs.getAsLong(), seat, type, new ArrayList<>(selected), arg), now);
            return true;
        }
        state = State.AWAITING_TARGET;
        armed = type;
        armedArg = arg == null ? "" : arg;
        return true;
    }

    public void cancelArm() {
        state = State.IDLE;
        armed = null;
        armedArg = "";
    }

    public State state() {
        return state;
    }

    public JointOrderType armed() {
        return armed;
    }

    private boolean target(float sx, float sy, JointOrderType type, String arg, float now) {
        List<String> subjects = new ArrayList<>(selected);
        JointOrder order = null;
        JointRoster.Entry hit = pickShip(sx, sy);
        int objective = pickObjective(sx, sy);
        float[] world = screenToWorld(sx, sy);
        boolean onShip = type.acceptsTarget(JointTargetKind.SHIP) && hit != null;
        boolean onObjective = !onShip && type.acceptsTarget(JointTargetKind.OBJECTIVE) && objective >= 0;
        boolean onPoint = !onShip && !onObjective && type.acceptsTarget(JointTargetKind.POINT);
        if (!onShip && !onObjective && !onPoint) {
            feedback(-1, false, "Click a target: " + describeTarget(type), now);
            return true; // stay armed so the next click can try again
        }
        long seq = seqs.getAsLong();
        if (onShip) {
            order = JointOrder.atShip(seq, seat, type, subjects, hit.key(), arg);
        } else if (onObjective) {
            order = JointOrder.atObjective(seq, seat, type, subjects, objective);
        } else {
            order = JointOrder.atPoint(seq, seat, type, subjects, world[0], world[1]);
        }
        cancelArm();
        send(order, now);
        return true;
    }

    private String escortSize() {
        return selected.size() >= 3 ? "HEAVY" : selected.size() == 2 ? "MEDIUM" : "LIGHT";
    }

    private static String describeTarget(JointOrderType type) {
        return switch (type) {
            case ENGAGE, STRIKE, AVOID -> "enemy ship";
            case ESCORT -> "friendly ship";
            case CAPTURE, CONTROL -> "objective";
            case DEFEND -> "objective or point";
            default -> "point";
        };
    }

    // ---- outbox and acknowledgements ------------------------------------------------------------

    private void send(JointOrder order, float now) {
        outbox.add(order);
        pending.put(order.seq(), new Pending(order, now));
    }

    /** Orders to put on the wire, oldest first; clears the outbox. */
    public List<JointOrder> drainOutbox() {
        List<JointOrder> out = new ArrayList<>(outbox);
        outbox.clear();
        return out;
    }

    public Map<Long, Pending> pending() {
        return Collections.unmodifiableMap(pending);
    }

    public void onAck(JointOrderCodec.Ack ack, float now) {
        if (ack == null || ack.issuer() != seat) {
            return;
        }
        Pending was = pending.remove(ack.seq());
        if (was == null) {
            return;
        }
        String what = was.order().type().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        if (ack.accepted() && ack.applied() > 0) {
            feedback(ack.seq(), true, capitalize(what) + ": " + ack.applied() + " ship(s)", now);
        } else {
            JointRejectReason reason = ack.accepted() ? JointRejectReason.ENGINE_REFUSED : ack.reason();
            feedback(ack.seq(), false, capitalize(what) + " refused: " + reason.text(), now);
        }
    }

    /** Expires unanswered orders; call every frame. */
    public void tick(float now) {
        clock = Math.max(clock, now);
        pending.values().removeIf(p -> {
            if (now - p.sentAt() >= ACK_TIMEOUT_SECONDS) {
                feedback(p.order().seq(), false, "No answer from the battle; the order may not have arrived", now);
                return true;
            }
            return false;
        });
    }

    public Feedback lastFeedback() {
        return lastFeedback;
    }

    private void feedback(long seq, boolean ok, String text, float now) {
        lastFeedback = new Feedback(seq, ok, text, now);
    }

    private static String capitalize(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
