package coop.joint;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JointPlatformTest {

    @Test
    void macOsNamesReadAsAMac() {
        assertEquals(JointPlatform.MAC, JointPlatform.of("Mac OS X"));
        assertEquals(JointPlatform.MAC, JointPlatform.of("macOS"));
        assertEquals(JointPlatform.MAC, JointPlatform.of("Darwin"));
    }

    @Test
    void everythingElseReadsAsAPc() {
        assertEquals(JointPlatform.PC, JointPlatform.of("Windows 11"));
        assertEquals(JointPlatform.PC, JointPlatform.of("Linux"));
        assertEquals(JointPlatform.PC, JointPlatform.of(""));
        assertEquals(JointPlatform.PC, JointPlatform.of(null));
    }

    @Test
    void theModifierIsNamedForTheKeyboard() {
        assertEquals("Right Option", JointPlatform.MAC.modifierName());
        assertEquals("Right Ctrl", JointPlatform.PC.modifierName());
    }
}
