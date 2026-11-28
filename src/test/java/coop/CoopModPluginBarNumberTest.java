package coop;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CoopModPluginBarNumberTest {

    @Test
    void barNumberIsOneBasedFromTheSlotString() {
        assertEquals(1, CoopModPlugin.barNumber("0/7"));
        assertEquals(2, CoopModPlugin.barNumber("1/0"));
        assertEquals(0, CoopModPlugin.barNumber(null));
        assertEquals(0, CoopModPlugin.barNumber("x/1"));
    }
}
