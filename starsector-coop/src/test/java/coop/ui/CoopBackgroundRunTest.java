package coop.ui;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.SettingsAPI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Vanilla idles a paused game whose window is not active, which froze the co-op lobby on whichever
 * window did not have focus (the host sat 92 s with the guest's connection in its accept backlog).
 */
class CoopBackgroundRunTest {

    private final SettingsAPI previousSettings = Global.getSettings();

    @BeforeEach
    void forget() {
        CoopBackgroundRun.resetForTests();
    }

    @AfterEach
    void reset() {
        CoopBackgroundRun.resetForTests();
        Global.setSettings(previousSettings);
        System.clearProperty(CoopBackgroundRun.KEEP_VANILLA_IDLE_PROPERTY);
    }

    @Test
    void aCoopLaunchTurnsTheBackgroundIdleOff() {
        List<String> writes = new ArrayList<>();

        assertTrue(CoopBackgroundRun.apply(recording(writes, false), "test", null));

        assertEquals(List.of(CoopBackgroundRun.IDLE_SETTING + "=false"), writes);
        assertEquals("idleWhileWindowNotVisible", CoopBackgroundRun.IDLE_SETTING,
                "the key BaseGameState.traverse reads; a typo here compiles and fixes nothing");
    }

    @Test
    void theEscapeHatchKeepsVanillasIdle() {
        List<String> writes = new ArrayList<>();

        assertFalse(CoopBackgroundRun.apply(recording(writes, false), "test", "true"));

        assertTrue(writes.isEmpty(), writes.toString());
    }

    @Test
    void noSettingsOrARefusingOneIsNotFatal() {
        assertFalse(CoopBackgroundRun.apply(null, "test", null));
        assertFalse(CoopBackgroundRun.apply(recording(new ArrayList<>(), true), "test", null));
    }

    @Test
    void itIsAppliedOncePerLaunchAndRetriedUntilItTakes() {
        List<String> writes = new ArrayList<>();

        Global.setSettings(null);
        assertFalse(CoopBackgroundRun.keepRunningInBackground("no settings yet"));
        Global.setSettings(recording(writes, false));
        assertTrue(CoopBackgroundRun.keepRunningInBackground("took the HOST role"));
        assertTrue(CoopBackgroundRun.keepRunningInBackground("took the HOST role again"));

        assertEquals(1, writes.size(), writes.toString());
    }

    private static SettingsAPI recording(List<String> writes, boolean refuse) {
        return (SettingsAPI) Proxy.newProxyInstance(SettingsAPI.class.getClassLoader(),
                new Class<?>[]{SettingsAPI.class}, (proxy, method, args) -> {
                    if (method.getName().equals("setBoolean")) {
                        if (refuse) {
                            throw new UnsupportedOperationException("setBoolean");
                        }
                        writes.add(args[0] + "=" + args[1]);
                        return null;
                    }
                    if (method.getReturnType() == boolean.class) {
                        return false;
                    }
                    return null;
                });
    }
}
