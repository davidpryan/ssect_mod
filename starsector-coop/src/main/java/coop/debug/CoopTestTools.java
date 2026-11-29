package coop.debug;

import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * The test-only switches this launch has on, named the way a player reads them, and the one check
 * that tells a test run from real play: whether the partner's game runs on this same computer.
 *
 * <p>Every test tool is off unless a {@code -D} flag on the launch line turns it on, and the launch
 * scripts only add one when asked ({@code coop-mac.sh bridge both on}, {@code selftest APP script}).
 * A flag stays there until it is taken off, though, so the copy a person tests with is the copy they
 * then play with for real. This class is what lets real play say so: the session tips name the tools
 * that are on ({@code CoopSessionTips}), the log says it at load, and the self-test script, the one
 * tool that changes a campaign by itself, refuses to when the partner is on another computer.
 *
 * <p>Pure apart from {@link #activeInThisLaunch()} and {@link #sameComputer(InetAddress)}, which read
 * the JVM's properties and network interfaces; the parsing below matches each owner's own reader.
 */
public final class CoopTestTools {

    // The owners' own constants. Each is a compile-time String, so naming it here inlines the text
    // and loads none of those classes (two are combat plugins, one reads the engine at init).
    static final String VIEW_CHECK_PROPERTY = coop.joint.JointViewCheck.PROPERTY;
    static final String JOINT_PROBE_PROPERTY = coop.joint.JointCommandProbePlugin.PROPERTY;
    static final String DIAGNOSTICS_PROPERTY = coop.config.CoopOptionsRegistry.DEBUG_DIAGNOSTICS;
    static final String WIRETAP_PROPERTY = coop.config.CoopOptionsRegistry.DEBUG_WIRETAP;
    static final String FRAME_PROFILE_PROPERTY = coop.config.CoopOptionsRegistry.DEBUG_FRAME_PROFILE;
    static final String INTERACTION_DELAY_PROPERTY = coop.config.CoopOptionsRegistry.DEBUG_INTERACTION_DELAY_MS;

    private CoopTestTools() {
    }

    /**
     * The test tools the given properties turn on, in a fixed order, each as a short phrase ("the
     * test bridge"). Empty when none is on, which is every launch the scripts made for real play.
     */
    public static List<String> active(UnaryOperator<String> property) {
        List<String> out = new ArrayList<>();
        if (property == null) {
            return out;
        }
        if (port(property.apply(CoopAgentBridge.PORT_PROPERTY)) > 0) {
            out.add("the test bridge");
            // The expanded run's list adds seeding (credits, cargo, ships) on a marked test campaign.
            if (CoopBridgeAccess.namesFullList(property.apply(CoopBridgeAccess.VERBS_PROPERTY))) {
                out.add("the full test run's seeding");
            }
        }
        CoopSelfTestPlan.Mode selfTest = CoopSelfTestPlan.parse(property.apply(CoopSelfTestPlan.PROPERTY));
        if (selfTest == CoopSelfTestPlan.Mode.SCRIPT) {
            out.add("the self-test script");
        } else if (selfTest == CoopSelfTestPlan.Mode.RECORD) {
            out.add("the self-test recorder");
        }
        if (switchedOn(property.apply(VIEW_CHECK_PROPERTY))) {
            out.add("the battle view content check");
        }
        String probe = property.apply(JOINT_PROBE_PROPERTY);
        if (probe != null && !probe.isBlank()) {
            out.add("the joint command probe");
        }
        if (Boolean.parseBoolean(trim(property.apply(DIAGNOSTICS_PROPERTY)))) {
            out.add("debug diagnostics");
        }
        if (Boolean.parseBoolean(trim(property.apply(WIRETAP_PROPERTY)))) {
            out.add("the wiretap");
        }
        if (Boolean.parseBoolean(trim(property.apply(FRAME_PROFILE_PROPERTY)))) {
            out.add("the frame profiler");
        }
        if (positive(property.apply(INTERACTION_DELAY_PROPERTY))) {
            out.add("the interaction delay");
        }
        return out;
    }

    /** {@link #active} over this JVM's system properties. Never throws; a refused read is "off". */
    public static List<String> activeInThisLaunch() {
        return active(key -> {
            try {
                return System.getProperty(key);
            } catch (RuntimeException ex) {
                return null;
            }
        });
    }

    /**
     * The feed lines that say test tools are on: what is on, and how to take it off before playing
     * for real. Empty when {@code tools} is.
     */
    public static List<String> noticeLines(List<String> tools) {
        if (tools == null || tools.isEmpty()) {
            return List.of();
        }
        return List.of("Test tools are on in this game: " + join(tools) + ". They are for test runs only.",
                "Before you play for real, quit and turn them off: coop-mac.sh testoff on a Mac,"
                        + " coop-win.bat bridge off on Windows.");
    }

    /**
     * Whether the partner's game runs on this computer: its address is a loopback one, or one of this
     * computer's own. A test run is two copies on one machine; real play never is. Null (no partner
     * attached) is false.
     */
    public static boolean sameComputer(InetAddress peer, Predicate<InetAddress> ownAddress) {
        if (peer == null) {
            return false;
        }
        if (peer.isLoopbackAddress()) {
            return true;
        }
        try {
            return ownAddress != null && ownAddress.test(peer);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** {@link #sameComputer(InetAddress, Predicate)} against this computer's network interfaces. */
    public static boolean sameComputer(InetAddress peer) {
        return sameComputer(peer, address -> {
            try {
                return NetworkInterface.getByInetAddress(address) != null;
            } catch (Exception ex) {
                return false;
            }
        });
    }

    /** A port, 1 to 65535, else 0: what {@code CoopAgentBridge.configuredPort} accepts. */
    static int port(String raw) {
        String t = trim(raw);
        if (t.isEmpty()) {
            return 0;
        }
        try {
            int value = Integer.parseInt(t);
            return value > 0 && value <= 65535 ? value : 0;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    /** {@code CoopDebug}'s rule for the interaction delay: a whole number above zero. */
    static boolean positive(String raw) {
        try {
            return Integer.parseInt(trim(raw)) > 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /** {@code JointViewCheck.enabled}'s rule: anything but blank, 0, false, off and no. */
    static boolean switchedOn(String raw) {
        String t = trim(raw).toLowerCase(Locale.ROOT);
        return !t.isEmpty() && !t.equals("0") && !t.equals("false") && !t.equals("off") && !t.equals("no");
    }

    private static String trim(String raw) {
        return raw == null ? "" : raw.trim();
    }

    private static String join(List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }
}
