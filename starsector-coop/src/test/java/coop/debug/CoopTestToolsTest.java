package coop.debug;

import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which test switches a launch has on, how real play is told, and the same-computer check. */
class CoopTestToolsTest {

    private static List<String> active(String... keyValues) {
        Map<String, String> props = new HashMap<>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            props.put(keyValues[i], keyValues[i + 1]);
        }
        return CoopTestTools.active(props::get);
    }

    @Test
    void aLaunchTheScriptsMadeForRealPlayHasNone() {
        // What coop-mac.sh role host and coop-win.bat role guest write: role, port and seed only.
        assertEquals(List.of(), active("coop.hostPort", "7777", "coop.newGameSeed", "MN-123",
                "coop.joint.stream.preset", "high"));
        assertEquals(List.of(), active("coop.connectHost", "100.64.1.2", "coop.connectPort", "7777"));
        assertEquals(List.of(), CoopTestTools.active(null));
        assertEquals(List.of(), CoopTestTools.noticeLines(List.of()));
    }

    @Test
    void namesEachSwitchTheWayItsOwnerReadsIt() {
        assertEquals(List.of("the test bridge"), active("coop.debug.bridge", "7801",
                "coop.debug.bridge.token", "abc", "coop.debug.bridge.verbs", "test,campaign"));
        assertEquals(List.of("the test bridge", "the full test run's seeding"), active("coop.debug.bridge", "7801",
                "coop.debug.bridge.token", "abc", "coop.debug.bridge.verbs", "test,campaign,full"));
        assertEquals(List.of(), active("coop.debug.bridge.verbs", "test,campaign,full"),
                "the verbs list alone, with no bridge port, is no tool");
        assertEquals(List.of(), active("coop.debug.bridge", "0"), "0 is the bridge's own off");
        assertEquals(List.of(), active("coop.debug.bridge", "seven"), "a typo leaves the bridge dormant");
        assertEquals(List.of(), active("coop.debug.bridge", "70000"), "out of range is dormant too");

        assertEquals(List.of("the self-test script"), active("coop.selftest", "script"));
        assertEquals(List.of("the self-test recorder"), active("coop.selftest", "record"));
        assertEquals(List.of(), active("coop.selftest", "off"));

        assertEquals(List.of("the battle view content check"), active("coop.viewcheck", "1"));
        assertEquals(List.of(), active("coop.viewcheck", "false"));
        assertEquals(List.of("the joint command probe"), active("coop.joint.probe", "read"));
        assertEquals(List.of("debug diagnostics"), active("coop.debug.diagnostics", "true"));
        assertEquals(List.of("the wiretap"), active("coop.debug.wiretap", "true"));
        assertEquals(List.of("the frame profiler"), active("coop.debug.frameProfile", "true"));
        assertEquals(List.of("the interaction delay"), active("coop.debug.interactionDelayMs", "2000"));
        assertEquals(List.of(), active("coop.debug.interactionDelayMs", "-1"));
    }

    @Test
    void theNoticeNamesEveryToolAndSaysHowToTurnThemOff() {
        List<String> tools = active("coop.debug.bridge", "7801", "coop.selftest", "script");
        assertEquals(List.of("the test bridge", "the self-test script"), tools);
        List<String> lines = CoopTestTools.noticeLines(tools);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).contains("the test bridge and the self-test script"), lines.get(0));
        assertTrue(lines.get(1).contains("coop-mac.sh testoff"), lines.get(1));
        assertTrue(lines.get(1).contains("coop-win.bat bridge off"), lines.get(1));
    }

    @Test
    void onlyAPartnerOnThisComputerCountsAsATestRun() throws Exception {
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        InetAddress loopback6 = InetAddress.getByName("::1");
        InetAddress tailscale = InetAddress.getByName("100.101.102.103");
        InetAddress lan = InetAddress.getByName("192.168.1.20");

        assertTrue(CoopTestTools.sameComputer(loopback, a -> false));
        assertTrue(CoopTestTools.sameComputer(loopback6, a -> false));
        assertFalse(CoopTestTools.sameComputer(tailscale, a -> false), "a partner over Tailscale is real play");
        assertFalse(CoopTestTools.sameComputer(lan, a -> false), "so is one on the same network");
        assertTrue(CoopTestTools.sameComputer(lan, lan::equals), "this computer's own address is this computer");
        assertFalse(CoopTestTools.sameComputer(null, a -> true), "no partner is not a test run");
        assertFalse(CoopTestTools.sameComputer(lan, a -> {
            throw new IllegalStateException("interfaces unreadable");
        }), "an unreadable interface list refuses");
        assertTrue(CoopTestTools.sameComputer(loopback), "the real interface check keeps loopback");
    }
}
