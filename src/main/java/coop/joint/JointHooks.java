package coop.joint;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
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
    private static Consumer<Boolean> followToggle;
    private static java.util.function.BooleanSupplier followActive;

    private static final Deque<String> remoteOrders = new ArrayDeque<>();
    private static final Deque<String> fleetRequests = new ArrayDeque<>();
    private static final Deque<String> fleetReplies = new ArrayDeque<>();
    private static String latestTactical;
    private static final Deque<String> orderAcks = new ArrayDeque<>();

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

    /** A {@link JointWire#JOINT_ORDER} body arrived on the fighting machine. */
    public static void offerRemoteOrder(String body) {
        offer(remoteOrders, body);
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

    public static void offerFleetRequest(String body) {
        offer(fleetRequests, body);
    }

    public static void offerFleetReply(String body) {
        offer(fleetReplies, body);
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

    /** The partner's keys over {@code base} (Right Ctrl plus the keys Cooperative Combat published). */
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

    public static List<String> drainOrderAcks() {
        return drain(orderAcks);
    }

    public static String takeTactical() {
        String body = latestTactical;
        latestTactical = null;
        return body;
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
        followToggle = null;
        followActive = null;
        remoteOrders.clear();
        orderAcks.clear();
        fleetRequests.clear();
        fleetReplies.clear();
        latestTactical = null;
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
