package coop.time;

import org.junit.jupiter.api.Test;

import java.lang.invoke.MethodHandle;

import static org.junit.jupiter.api.Assertions.*;

class CoopFastForwardToggleResolveTest {

    @Test void withoutTheFieldItBindsTheRc9GetterAndSetterPair() throws Throwable {
        MethodHandle[] toggle = CoopFastForwardLock.resolveToggle(CoopFastForwardToggleFake.class);
        CoopFastForwardToggleFake.flag = false;
        toggle[1].invoke(true);
        assertTrue(CoopFastForwardToggleFake.flag);
        assertTrue((boolean) toggle[0].invoke());
        toggle[1].invoke(false);
        assertFalse((boolean) toggle[0].invoke());
    }

    @Test void aClassWithNoKnownNameFailsSoTheLockFallsBackTo1x() {
        assertThrows(Throwable.class, () -> CoopFastForwardLock.resolveToggle(String.class));
    }

    @Test void theRc9SetterNameIsTheLatinSmallOWithDiaeresis() {
        assertEquals("ö00000", CoopFastForwardLock.TOGGLE_SETTER_NAMES[0]);
        assertEquals('ö', CoopFastForwardLock.TOGGLE_SETTER_NAMES[0].charAt(0));
        assertEquals("class", CoopFastForwardLock.TOGGLE_FIELD);
    }
}
