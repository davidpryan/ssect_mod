package coop.debug;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The test session's hold on the campaign's help popups, against stand-ins for the engine classes. */
public class CoopTestHelpQuietTest {

    /** Stands in for {@code CampaignHelpManager}: a public class with the two public methods. */
    public static class FakeHelp {
        boolean enabled = true;
        int sets;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean on) {
            enabled = on;
            sets++;
        }
    }

    /** Stands in for {@code CampaignEngine}. */
    public static class FakeEngine {
        final FakeHelp help = new FakeHelp();

        public FakeHelp getCampaignHelp() {
            return help;
        }
    }

    /** An engine from a build without the method. */
    public static class OldEngine {
    }

    @BeforeEach
    void reset() {
        CoopTestHelpQuiet.resetForTests();
    }

    @Test
    void popupsThatAreOnAreTurnedOffAndOwedBack() {
        FakeEngine engine = new FakeEngine();
        assertNull(CoopTestHelpQuiet.hold(engine, FakeHelp.class));
        assertFalse(engine.help.enabled);
        assertTrue(CoopTestHelpQuiet.held());
    }

    @Test
    void everySaveIsWrittenWithThePopupsOnAndTheSessionGoesQuietAgainAfter() {
        FakeEngine engine = new FakeEngine();
        assertNull(CoopTestHelpQuiet.hold(engine, FakeHelp.class));
        CoopTestHelpQuiet.beforeSave();
        assertTrue(engine.help.enabled, "the save file keeps what the player chose");
        CoopTestHelpQuiet.afterSave();
        assertFalse(engine.help.enabled);
    }

    @Test
    void popupsThePlayerTurnedOffAreLeftAloneAndNothingIsOwed() {
        FakeEngine engine = new FakeEngine();
        engine.help.enabled = false;
        assertEquals("", CoopTestHelpQuiet.hold(engine, FakeHelp.class));
        assertEquals(0, engine.help.sets, "the switch was never touched");
        assertFalse(CoopTestHelpQuiet.held());
        CoopTestHelpQuiet.beforeSave();
        CoopTestHelpQuiet.afterSave();
        assertFalse(engine.help.enabled, "a save does not turn them on for a player who had them off");
    }

    @Test
    void aBuildWithoutTheSwitchSaysSoAndHoldsNothing() {
        assertNotNull(CoopTestHelpQuiet.hold(new OldEngine(), FakeHelp.class));
        assertNotNull(CoopTestHelpQuiet.hold(new FakeEngine(), null));
        assertNotNull(CoopTestHelpQuiet.hold(null, FakeHelp.class));
        assertFalse(CoopTestHelpQuiet.held());
    }

    @Test
    void theSwitchReadsAndSetsThroughPublicHandles() {
        FakeHelp help = new FakeHelp();
        assertEquals(Boolean.TRUE, CoopTestHelpQuiet.enabled(help));
        assertNull(CoopTestHelpQuiet.set(help, false));
        assertEquals(Boolean.FALSE, CoopTestHelpQuiet.enabled(help));
        assertNull(CoopTestHelpQuiet.enabled(new OldEngine()));
        assertNotNull(CoopTestHelpQuiet.set(new OldEngine(), true));
        assertNotNull(CoopTestHelpQuiet.set(null, true));
    }

    @Test
    void withoutABridgeNothingIsEverTouched() {
        // No bridge is installed in a unit test, as in a launch without -Dcoop.debug.bridge.
        FakeEngine engine = new FakeEngine();
        CoopTestHelpQuiet.onLoad(engine);
        CoopTestHelpQuiet.beforeSave();
        CoopTestHelpQuiet.afterSave();
        assertTrue(engine.help.enabled);
        assertEquals(0, engine.help.sets);
        assertFalse(CoopTestHelpQuiet.held());
    }
}
