package coop.joint;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The only seam between joint command and the rest of the mod. The main mod calls the setters once
 * (from {@code CoopModPlugin.onGameLoad}) and the {@code offer*} methods from its message dispatch;
 * joint command calls back through the sink. Everything has a safe default, so the module runs
 * (inert) with none of it wired, and a probe battle needs only {@code -Dcoop.joint.*} flags.
 *
 * <p>Single-threaded like the rest of the mod: campaign pump and combat plugin both run on the game
 * thread. Queues are bounded so a flood cannot grow memory during a long battle.
 */
public final class JointHooks {

    /** One message for the main mod to send. {@code type} is a {@link JointWire} constant. */
    public record Outbound(String type, String body) {
    }

    public static final int MAX_QUEUED = 64;

    private static Supplier<Map<String, String>> settingsSource = JointHooks::systemProperties;
    private static UnaryOperator<String> identity = UnaryOperator.identity();
    private static Consumer<Outbound> sink = message -> { };
    private static Supplier<String> partnerName = () -> "";
    private static java.util.function.BooleanSupplier partnerSameComputer = () -> false;
    private static java.util.function.LongSupplier partnerSilence = () -> -1L;
    private static Consumer<Boolean> followToggle;
    private static java.util.function.BooleanSupplier followActive;
    private static Predicate<String> doctrineWriter;
    private static java.util.function.BooleanSupplier doctrineOwner = () -> false;

    private static final Deque<String> remoteOrders = new ArrayDeque<>();
    /** Join any battle: {@link JoinBattleWire#REQUEST_TAG} lines, kept apart from the orders. */
    private static final Deque<String> pilotRequests = new ArrayDeque<>();
    private static final Deque<String> fleetRequests = new ArrayDeque<>();
    private static final Deque<String> fleetReplies = new ArrayDeque<>();
    private static String latestTactical;
    private static final Deque<String> orderAcks = new ArrayDeque<>();
    /** Battle view frames: a few are kept, because the view plays back between consecutive ones. */
    private static final Deque<String> views = new ArrayDeque<>();
    public static final int MAX_QUEUED_VIEWS = 8;
    /** Battle stream: the partner's {@link JointStreamWatch} lines, split off the order queue. */
    private static final Deque<String> streamSignals = new ArrayDeque<>();
    /** Battle stream: the newest {@link JointWire#JOINT_FRAME} body on the partner's machine. */
    private static String latestFrame;
    private static Runnable flush = () -> { };

    private JointHooks() {
    }

    // ---- wiring (main mod calls these once) -----------------------------------------------------

    /** Effective option values ({@code coop.joint.*} host policy plus client preferences). */
    public static void setSettingsSource(Supplier<Map<String, String>> source) {
        settingsSource = source == null ? JointHooks::systemProperties : source;
    }

    /**
     * Maps the partner mirror's combat member id to the owner's own fleetMemberId. Default is the
     * identity, which is right only if the mirror reuses the owner's ids; Phase 22 found it does not
     * after a roster rebuild, so the main mod should pass its mirror lookup here.
     */
    public static void setIdentity(UnaryOperator<String> mirrorToOwnerMemberId) {
        identity = mirrorToOwnerMemberId == null ? UnaryOperator.identity() : mirrorToOwnerMemberId;
    }

    /** Where joint command puts messages for the partner. Default drops them. */
    public static void setOutboundSink(Consumer<Outbound> outbound) {
        sink = outbound == null ? message -> { } : outbound;
    }

    public static void setPartnerName(Supplier<String> name) {
        partnerName = name == null ? () -> "" : name;
    }

    /**
     * Whether the partner's game runs on this computer ({@code CoopTestTools.sameComputer} of the
     * connected peer), the half of "this is a test run" the test bridge alone cannot tell.
     */
    public static void setPartnerSameComputer(java.util.function.BooleanSupplier sameComputer) {
        partnerSameComputer = sameComputer == null ? () -> false : sameComputer;
    }

    /**
     * How long since anything arrived from the partner, in millis, or negative when that cannot be
     * measured (no session, or inbound reading paused). Read by {@link JointPilotDropWatch}.
     */
    public static void setPartnerSilence(java.util.function.LongSupplier silenceMillis) {
        partnerSilence = silenceMillis == null ? () -> -1L : silenceMillis;
    }

    /**
     * The main mod's own "follow my partner" toggle ({@code coop_follow}). When set, the partner's
     * FOLLOW_ME and STOP_FOLLOWING requests switch it, and the module's built-in follow stays off, so
     * only one controller ever steers the fleet.
     */
    public static void setFollowToggle(Consumer<Boolean> toggle, java.util.function.BooleanSupplier isOn) {
        followToggle = toggle;
        followActive = isOn;
    }

    /** True when {@link #setFollowToggle} wired the main mod's toggle. */
    public static boolean hasFollowToggle() {
        return followToggle != null;
    }

    /** Switches the main mod's toggle; false when none is wired or it threw. */
    public static boolean switchFollow(boolean on) {
        if (followToggle == null) {
            return false;
        }
        try {
            followToggle.accept(on);
            return true;
        } catch (RuntimeException ex) {
            return false;
        }
    }

    public static boolean followOn() {
        try {
            return followActive != null && followActive.getAsBoolean();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    // ---- inbound (main mod's dispatch calls these) ----------------------------------------------

    /**
     * A {@link JointWire#JOINT_ORDER} body arrived on the fighting machine. A join request goes to its
     * own queue, because the battle bridge reads it whether or not joint command runs in this battle.
     * A battle-stream line ({@link JointStreamWatch}) goes to its own queue too, so the stream's acks
     * never crowd orders out of the bounded order queue and the joint-command plugin never sees them.
     */
    public static void offerRemoteOrder(String body) {
        if (JointStreamWatch.isLine(body)) {
            offer(streamSignals, body);
            return;
        }
        offer(JoinBattleWire.isRequest(body) ? pilotRequests : remoteOrders, body);
    }

    /** A {@link JointWire#JOINT_FRAME} body arrived on the partner's machine; only the latest is kept. */
    public static void offerFrame(String body) {
        if (body != null && !body.isEmpty()) {
            latestFrame = body;
        }
    }

    /**
     * How joint command pushes queued messages onto the wire right now: in combat the campaign pump
     * is stopped, and a video frame bigger than the socket buffer needs more than the one flush
     * {@link #send} does. Default does nothing.
     */
    public static void setFlush(Runnable flushNow) {
        flush = flushNow == null ? () -> { } : flushNow;
    }

    /** A {@link JointWire#JOINT_ORDER_ACK} body arrived on the partner's machine. */
    public static void offerOrderAck(String body) {
        offer(orderAcks, body);
    }

    /** A {@link JointWire#JOINT_TACTICAL} body arrived on the partner's machine; only the latest is kept. */
    public static void offerTactical(String body) {
        if (body != null) {
            latestTactical = body;
        }
    }

    /** A {@link JointWire#JOINT_VIEW} body arrived on the partner's machine. */
    public static void offerView(String body) {
        if (body == null) {
            return;
        }
        if (views.size() >= MAX_QUEUED_VIEWS) {
            views.removeFirst();
        }
        views.addLast(body);
    }

    public static void offerFleetRequest(String body) {
        offer(fleetRequests, body);
    }

    public static void offerFleetReply(String body) {
        offer(fleetReplies, body);
    }

    /**
     * Where the shared doctrine is stored: {@code owner} answers whether this machine holds the one
     * copy (the host, or nobody connected yet), and {@code writer} writes it there, returning whether
     * the stored value changed. Without them a received edit is ignored and a local edit is sent.
     */
    public static void setDoctrineWriter(java.util.function.BooleanSupplier owner, Predicate<String> writer) {
        doctrineOwner = owner == null ? () -> false : owner;
        doctrineWriter = writer;
    }

    private static Predicate<String> ownedWriter() {
        try {
            return doctrineWriter != null && doctrineOwner.getAsBoolean() ? doctrineWriter : null;
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /**
     * {@link JointWire#JOINT_DOCTRINE} arrived: the partner changed the shared doctrine (design J8).
     * The host writes it, latest wins; anything unreadable is ignored.
     */
    public static void offerDoctrine(String body) {
        String line = JointDoctrineEdit.acceptRemote(body);
        if (line == null) {
            coop.util.CoopLog.warn(JointHooks.class, "Coop joint doctrine: ignored an unreadable edit from the partner");
            return;
        }
        Predicate<String> writer = ownedWriter();
        if (writer == null) {
            return;
        }
        try {
            boolean changed = writer.test(line);
            coop.util.CoopLog.info(JointHooks.class, "Coop joint doctrine from the partner: "
                    + JointDoctrineEdit.describe(JointDoctrine.decode(line)) + (changed ? "" : " (no change)"));
        } catch (RuntimeException | LinkageError ex) {
            coop.util.CoopLog.warn(JointHooks.class, "Coop joint doctrine could not be written", ex);
        }
    }

    /**
     * A guest's edit of the shared doctrine: sends the whole new line to the host as
     * {@link JointWire#JOINT_DOCTRINE}. The host writes its own edits straight into the policy.
     */
    public static void proposeDoctrine(JointDoctrine doctrine) {
        send(JointWire.JOINT_DOCTRINE, JointDoctrineEdit.canonical(doctrine));
    }

    // ---- used inside the module ------------------------------------------------------------------

    public static Map<String, String> rawSettings() {
        try {
            Map<String, String> values = settingsSource.get();
            return values == null ? Map.of() : values;
        } catch (RuntimeException ex) {
            return Map.of();
        }
    }

    public static JointCommandSettings settings() {
        return JointCommandSettings.fromMap(rawSettings());
    }

    public static JointDoctrine doctrine() {
        return JointDoctrine.decode(rawSettings().get(JointDoctrine.KEY));
    }

    public static JointKeyBindings partnerKeys() {
        return partnerKeys(JointKeyBindings.partnerDefaults());
    }

    /** The partner's keys over {@code base} (the modifiers plus the keys Cooperative Combat published). */
    public static JointKeyBindings partnerKeys(JointKeyBindings base) {
        return JointKeyBindings.parse(rawSettings().get(JointKeyBindings.KEY_PARTNER), base);
    }

    public static JointKeyBindings fighterKeys() {
        return JointKeyBindings.parse(rawSettings().get(JointKeyBindings.KEY_FIGHTER),
                JointKeyBindings.fighterDefaults());
    }

    public static JointSteeringConsent steeringConsent() {
        return JointSteeringConsent.parse(rawSettings().get(JointSteeringConsent.KEY), JointSteeringConsent.ASK);
    }

    public static String ownerMemberId(String mirrorMemberId) {
        if (mirrorMemberId == null) {
            return null;
        }
        try {
            String mapped = identity.apply(mirrorMemberId);
            return mapped == null || mapped.isEmpty() ? mirrorMemberId : mapped;
        } catch (RuntimeException ex) {
            return mirrorMemberId;
        }
    }

    public static String partnerName() {
        try {
            String name = partnerName.get();
            return name == null ? "" : name;
        } catch (RuntimeException ex) {
            return "";
        }
    }

    /** {@link #setPartnerSameComputer}'s answer; false with no partner, no wiring or any error. */
    public static boolean partnerSameComputer() {
        try {
            return partnerSameComputer.getAsBoolean();
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** {@link #setPartnerSilence}'s answer; -1 with no wiring or any error. */
    public static long partnerSilenceMillis() {
        try {
            return partnerSilence.getAsLong();
        } catch (RuntimeException ex) {
            return -1L;
        }
    }

    public static void send(String type, String body) {
        try {
            sink.accept(new Outbound(type, body));
        } catch (RuntimeException ex) {
            // the sink belongs to the main mod; never let it break a battle frame
        }
    }

    public static List<String> drainRemoteOrders() {
        return drain(remoteOrders);
    }

    /** Battle stream, fighting machine: the partner's watch and ack lines since the last call. */
    public static List<String> drainStreamSignals() {
        return drain(streamSignals);
    }

    /** Battle stream, partner's machine: the newest frame body, or null if none came since the last call. */
    public static String takeFrame() {
        String body = latestFrame;
        latestFrame = null;
        return body;
    }

    /** Writes whatever is queued for the partner; never throws. */
    public static void flush() {
        try {
            flush.run();
        } catch (RuntimeException ex) {
            // the transport belongs to the main mod; never let it break a battle frame
        }
    }

    /** Join requests from the other player, oldest first ({@link JoinBattleHost}). */
    public static List<String> drainPilotRequests() {
        return drain(pilotRequests);
    }

    public static List<String> drainOrderAcks() {
        return drain(orderAcks);
    }

    public static String takeTactical() {
        String body = latestTactical;
        latestTactical = null;
        return body;
    }

    public static List<String> drainViews() {
        return drain(views);
    }

    public static List<String> drainFleetRequests() {
        return drain(fleetRequests);
    }

    public static List<String> drainFleetReplies() {
        return drain(fleetReplies);
    }

    /** Test and session-reset helper: clears queues and restores every default. */
    public static void reset() {
        settingsSource = JointHooks::systemProperties;
        identity = UnaryOperator.identity();
        sink = message -> { };
        partnerName = () -> "";
        partnerSameComputer = () -> false;
        partnerSilence = () -> -1L;
        followToggle = null;
        followActive = null;
        doctrineWriter = null;
        doctrineOwner = () -> false;
        remoteOrders.clear();
        pilotRequests.clear();
        orderAcks.clear();
        fleetRequests.clear();
        fleetReplies.clear();
        latestTactical = null;
        views.clear();
        streamSignals.clear();
        latestFrame = null;
        flush = () -> { };
    }

    private static void offer(Deque<String> queue, String body) {
        if (body == null) {
            return;
        }
        if (queue.size() >= MAX_QUEUED) {
            queue.removeFirst();
        }
        queue.addLast(body);
    }

    private static List<String> drain(Deque<String> queue) {
        if (queue.isEmpty()) {
            return List.of();
        }
        List<String> out = new ArrayList<>(queue);
        queue.clear();
        return out;
    }

    /** Default source: {@code -Dcoop.joint.*} flags, so a probe battle needs no wiring. */
    static Map<String, String> systemProperties() {
        Map<String, String> out = new HashMap<>();
        try {
            Properties props = System.getProperties();
            for (String name : props.stringPropertyNames()) {
                if (name.startsWith("coop.joint.")) {
                    out.put(name, props.getProperty(name));
                }
            }
        } catch (RuntimeException ex) {
            // a security manager may refuse; defaults then keep joint command off
        }
        return out;
    }
}
