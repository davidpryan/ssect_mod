package coop.ui;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** How the bridge's press verb finds the option a test runner names. */
class CoopBridgeOptionsTest {

    private static final Object SHIP_A = new Object();
    private static final Object SHIP_B = new Object();
    private static final Object STREAM = new Object();
    private static final Object VIEW = new Object();
    private static final Object DECLINE = new Object();

    private static CoopBridgeOptions joinList() {
        CoopBridgeOptions options = new CoopBridgeOptions();
        options.add("Fly ISS Hammer (Eagle, your ship)", SHIP_A);
        options.add("Fly ISS Anvil (Falcon, your ship)", SHIP_B);
        options.add("Watch and fly", STREAM);
        options.add("Fly it from here (battle view)", VIEW);
        options.add("Not this battle", DECLINE);
        return options;
    }

    @Test
    void anExactTextIgnoringCaseWins() {
        assertSame(STREAM, joinList().find("watch and FLY").data());
    }

    @Test
    void aUniquePrefixOrSubstringIsEnough() {
        assertSame(DECLINE, joinList().find("Not this").data());
        assertSame(VIEW, joinList().find("battle view").data());
        assertSame(SHIP_B, joinList().find("Anvil").data());
    }

    @Test
    void anAmbiguousOrUnknownTextPressesNothing() {
        assertNull(joinList().find("Fly ISS"), "two ships start with it");
        assertNull(joinList().find("Retreat"));
        assertNull(joinList().find(""));
        assertNull(joinList().find(null));
    }

    @Test
    void numbersCountEnabledOptionsFromOne() {
        CoopBridgeOptions options = joinList();
        options.disable(SHIP_A);
        assertSame(SHIP_B, options.find("#1").data());
        assertSame(STREAM, options.find("#2").data());
        assertNull(options.find("#9"));
        assertNull(options.find("#x"));
    }

    @Test
    void aDisabledOptionIsListedAsSuchAndNeverPressed() {
        CoopBridgeOptions options = joinList();
        options.disable(SHIP_A);
        assertEquals("(disabled) Fly ISS Hammer (Eagle, your ship)", options.texts().get(0));
        assertNull(options.find("Hammer"));
        assertSame(SHIP_B, options.find("Fly ISS").data(), "only one enabled ship starts with it now");
    }

    @Test
    void clearForgetsEverything() {
        CoopBridgeOptions options = joinList();
        options.clear();
        assertEquals(List.of(), options.texts());
        assertNull(options.find("#1"));
    }
}
