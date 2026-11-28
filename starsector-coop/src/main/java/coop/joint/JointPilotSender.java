package coop.joint;

import java.util.Set;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Partner side: decides when a {@link JointPilotInput} line goes out. A change of held actions goes
 * at once; a moving aim at most every {@link #AIM_INTERVAL_MILLIS}; while anything is held or aimed
 * a heartbeat every {@link #HELD_HEARTBEAT_MILLIS}, well inside the fighter's
 * {@link JointRemotePilot#STALE_MILLIS}, so a lost link lets go of the ship instead of flying it
 * into a wall. Idle, it still sends every {@link #IDLE_HEARTBEAT_MILLIS} so the fighter can show
 * the partner as connected. Pure, on an injected wall clock.
 */
public final class JointPilotSender {

    public static final long AIM_INTERVAL_MILLIS = 33L;
    public static final long HELD_HEARTBEAT_MILLIS = 100L;
    public static final long IDLE_HEARTBEAT_MILLIS = 500L;
    /** Aim moves smaller than this many world units (or 1/2000 of the screen) are not news. */
    static final float AIM_EPSILON_WORLD = 4f;
    static final float AIM_EPSILON_SCREEN = 0.0005f;

    private final LongSupplier clock;
    private final Consumer<String> out;
    private long seq;
    private long lastSentAt = Long.MIN_VALUE;
    private JointPilotInput last;

    public JointPilotSender(LongSupplier clock, Consumer<String> out) {
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.out = out == null ? line -> { } : out;
    }

    /** Sends to the fighting machine through {@link JointHooks}. */
    public static JointPilotSender toFighter(LongSupplier clock) {
        return new JointPilotSender(clock, line -> JointHooks.send(JointWire.JOINT_ORDER, line));
    }

    /**
     * One frame of input.
     *
     * @return true if a line went out this frame
     */
    public boolean tick(Set<String> held, char aimKind, float aimX, float aimY, long ackSeq) {
        long now = clock.getAsLong();
        JointPilotInput next = new JointPilotInput(seq + 1, now, held, aimKind, aimX, aimY, ackSeq);
        long since = lastSentAt == Long.MIN_VALUE ? Long.MAX_VALUE : now - lastSentAt;
        boolean due;
        if (last == null || !last.actions().equals(next.actions()) || last.aimKind() != next.aimKind()) {
            due = true;
        } else if (aimMoved(last, next) && since >= AIM_INTERVAL_MILLIS) {
            due = true;
        } else {
            boolean active = !next.actions().isEmpty() || next.hasAim();
            due = since >= (active ? HELD_HEARTBEAT_MILLIS : IDLE_HEARTBEAT_MILLIS) || since < 0;
        }
        if (!due) {
            return false;
        }
        send(next, now);
        return true;
    }

    /** Lets go of everything at once, for when the view closes or loses focus. */
    public void release() {
        long now = clock.getAsLong();
        send(new JointPilotInput(seq + 1, now, Set.of(), JointPilotInput.AIM_NONE, 0f, 0f,
                last == null ? 0L : last.ackSeq()), now);
    }

    public JointPilotInput last() {
        return last;
    }

    private void send(JointPilotInput input, long now) {
        seq = input.seq();
        last = input;
        lastSentAt = now;
        out.accept(input.encode());
    }

    private static boolean aimMoved(JointPilotInput a, JointPilotInput b) {
        if (!a.hasAim() && !b.hasAim()) {
            return false;
        }
        float eps = b.aimKind() == JointPilotInput.AIM_SCREEN ? AIM_EPSILON_SCREEN : AIM_EPSILON_WORLD;
        return Math.abs(a.aimX() - b.aimX()) > eps || Math.abs(a.aimY() - b.aimY()) > eps;
    }
}
