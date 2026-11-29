package coop.debug;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The pre-deploy switch is reached by name on the engine object's own class through a public
 * method handle; these fakes stand in for RC9's CombatEngine (public class, public methods).
 */
public class CoopTestAutoDeployTest {

    /** Shaped like the RC9 engine's two methods. Public, as publicLookup needs. */
    public static final class FakeEngine {
        boolean preDeploy;
        int calls;

        public void setPreDeploy(boolean on) {
            preDeploy = on;
            calls++;
        }

        public boolean isPreDeploy() {
            return preDeploy;
        }
    }

    /** A build where the engine has no such switch. */
    public static final class OldEngine {
        public void somethingElse() {
        }
    }

    @Test
    void turnsTheSwitchOnAndOffThroughTheEnginesOwnMethod() {
        FakeEngine engine = new FakeEngine();
        assertNull(CoopTestAutoDeploy.set(engine, true));
        assertTrue(engine.preDeploy);
        assertEquals(Boolean.TRUE, CoopTestAutoDeploy.read(engine));
        assertNull(CoopTestAutoDeploy.set(engine, false));
        assertFalse(engine.preDeploy);
        assertEquals(2, engine.calls);
        assertEquals(Boolean.FALSE, CoopTestAutoDeploy.read(engine));
    }

    @Test
    void anEngineWithoutTheSwitchSaysWhyAndNothingThrows() {
        String why = CoopTestAutoDeploy.set(new OldEngine(), true);
        assertNotNull(why);
        assertTrue(why.contains("NoSuchMethod"), why);
        assertNull(CoopTestAutoDeploy.read(new OldEngine()));
        assertEquals("no combat engine", CoopTestAutoDeploy.set(null, true));
        assertNull(CoopTestAutoDeploy.read(null));
    }
}
