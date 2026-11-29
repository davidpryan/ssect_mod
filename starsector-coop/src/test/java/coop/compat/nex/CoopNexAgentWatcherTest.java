package coop.compat.nex;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Only a finish the watcher saw happen is sent, once, and only a successful one. */
class CoopNexAgentWatcherTest {

    private static CoopNexAgentWatcher.Seen running(Object key) {
        return new CoopNexAgentWatcher.Seen(key, CoopNexActions.AGENT_DESTABILIZE, false, false, Map.of());
    }

    private static CoopNexAgentWatcher.Seen finished(Object key, boolean success) {
        return new CoopNexAgentWatcher.Seen(key, CoopNexActions.AGENT_DESTABILIZE, true, success,
                Map.of(CoopNexActions.F_MARKET, "sindria", CoopNexActions.F_AMOUNT, "3"));
    }

    @Test
    void aSuccessSeenHappeningIsSentOnce() {
        Object action = new Object();
        CoopNexAgentWatcher watcher = new CoopNexAgentWatcher();

        assertEquals(List.of(), watcher.observe(List.of(running(action))));
        List<CoopNexAgentWatcher.Finished> sent = watcher.observe(List.of(finished(action, true)));

        assertEquals(1, sent.size());
        assertEquals(CoopNexActions.AGENT_DESTABILIZE, sent.get(0).action());
        assertEquals("3", sent.get(0).fields().get(CoopNexActions.F_AMOUNT));
        assertEquals(List.of(), watcher.observe(List.of(finished(action, true))), "never twice");
    }

    @Test
    void anActionAlreadyFinishedWhenFirstSeenIsNotSent() {
        // A save loaded after the action ended: the host had its own copy of the result then.
        CoopNexAgentWatcher watcher = new CoopNexAgentWatcher();
        assertEquals(List.of(), watcher.observe(List.of(finished(new Object(), true))));
    }

    @Test
    void aFailureIsNotSent() {
        Object action = new Object();
        CoopNexAgentWatcher watcher = new CoopNexAgentWatcher();
        watcher.observe(List.of(running(action)));
        assertEquals(List.of(), watcher.observe(List.of(finished(action, false))));
        assertEquals(0, watcher.watching());
    }

    @Test
    void anActionThatDisappearsUnfinishedIsForgotten() {
        Object aborted = new Object();
        CoopNexAgentWatcher watcher = new CoopNexAgentWatcher();
        watcher.observe(List.of(running(aborted)));
        watcher.observe(List.of());
        assertEquals(0, watcher.watching());
        assertEquals(List.of(), watcher.observe(List.of(finished(aborted, true))));
    }

    @Test
    void identityNotEqualityTellsActionsApart() {
        // Two actions that would compare equal are still two actions.
        String first = new String("same");
        String second = new String("same");
        CoopNexAgentWatcher watcher = new CoopNexAgentWatcher();
        watcher.observe(List.of(running(first)));
        assertEquals(List.of(), watcher.observe(List.of(running(first), finished(second, true))));
        assertEquals(1, watcher.observe(List.of(finished(first, true))).size());
    }

    @Test
    void scansAreSpacedASecondApart() {
        CoopNexAgentWatcher watcher = new CoopNexAgentWatcher();
        assertTrue(watcher.due(10_000L));
        assertFalse(watcher.due(10_999L));
        assertTrue(watcher.due(11_000L));
        watcher.reset();
        assertTrue(watcher.due(11_001L));
    }
}
