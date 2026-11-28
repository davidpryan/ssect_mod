package coop.combat;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopJointCommandTest {

    /** A ship is just an id; its ally flag lives in this map. */
    private final Map<String, Boolean> ally = new HashMap<>();
    private final CoopJointCommand<String> command = new CoopJointCommand<>(new CoopJointCommand.Flags<String>() {
        @Override
        public String id(String ship) {
            return ship;
        }

        @Override
        public boolean isAlly(String ship) {
            return ally.getOrDefault(ship, false);
        }

        @Override
        public void setAlly(String ship, boolean value) {
            ally.put(ship, value);
        }
    });

    @Test
    void grantClearsTheAllyFlagOnce() {
        ally.put("a", true);
        assertTrue(command.grant("a"));
        assertFalse(ally.get("a"));
        assertFalse(command.grant("a"), "a second scan must not double-count");
        assertEquals(1, command.grantedCount());
    }

    @Test
    void aShipThatWasNeverAnAllyIsNotTouchedOrRestored() {
        ally.put("own", false);
        assertFalse(command.grant("own"));
        command.restoreAll();
        assertFalse(ally.get("own"), "restoring must not turn the player's own ship into an ally");
    }

    @Test
    void restoreAllPutsEveryFlagBack() {
        ally.put("a", true);
        ally.put("b", true);
        command.grant("a");
        command.grant("b");
        List<String> restored = command.restoreAll();
        assertEquals(List.of("a", "b"), restored);
        assertTrue(ally.get("a"));
        assertTrue(ally.get("b"));
    }

    @Test
    void afterRestoreNothingMoreIsGranted() {
        ally.put("a", true);
        command.restoreAll();
        assertFalse(command.grant("a"));
        assertTrue(ally.get("a"));
        assertTrue(command.restoreAll().isEmpty(), "restore is idempotent");
    }

    @Test
    void nullsAreIgnored() {
        assertFalse(command.grant(null));
    }
}
