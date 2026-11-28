package coop.joint;

import org.junit.jupiter.api.Test;

import static coop.joint.JointSeat.DOCTRINE;
import static coop.joint.JointSeat.FIGHTER;
import static coop.joint.JointSeat.PARTNER;
import static coop.joint.JointShipOwner.ENEMY;
import static coop.joint.JointShipOwner.FIGHTER_FLEET;
import static coop.joint.JointShipOwner.NPC_ALLY;
import static coop.joint.JointShipOwner.PARTNER_FLEET;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointCommandModeTest {

    @Test
    void offCommandsNothing() {
        for (JointSeat seat : JointSeat.values()) {
            for (JointShipOwner owner : JointShipOwner.values()) {
                assertFalse(JointCommandMode.OFF.canCommand(seat, owner));
            }
        }
    }

    @Test
    void ownShipsKeepsEachPlayerToTheirFleet() {
        JointCommandMode m = JointCommandMode.OWN_SHIPS;
        assertTrue(m.canCommand(PARTNER, PARTNER_FLEET));
        assertFalse(m.canCommand(PARTNER, FIGHTER_FLEET));
        assertTrue(m.canCommand(FIGHTER, FIGHTER_FLEET));
        assertFalse(m.canCommand(FIGHTER, PARTNER_FLEET));
    }

    @Test
    void coAdmiralsShareBothFleets() {
        JointCommandMode m = JointCommandMode.CO_ADMIRALS;
        assertTrue(m.canCommand(PARTNER, FIGHTER_FLEET));
        assertTrue(m.canCommand(FIGHTER, PARTNER_FLEET));
    }

    @Test
    void admiralModesGiveOneSideBothFleets() {
        assertTrue(JointCommandMode.FIGHTER_ADMIRAL.canCommand(FIGHTER, PARTNER_FLEET));
        assertFalse(JointCommandMode.FIGHTER_ADMIRAL.canCommand(PARTNER, PARTNER_FLEET));
        assertTrue(JointCommandMode.PARTNER_ADMIRAL.canCommand(PARTNER, FIGHTER_FLEET));
        assertTrue(JointCommandMode.PARTNER_ADMIRAL.canCommand(FIGHTER, FIGHTER_FLEET));
        assertFalse(JointCommandMode.PARTNER_ADMIRAL.canCommand(FIGHTER, PARTNER_FLEET));
    }

    @Test
    void npcAlliesAndEnemiesAreNeverOrderable() {
        for (JointCommandMode m : JointCommandMode.values()) {
            for (JointSeat seat : JointSeat.values()) {
                assertFalse(m.canCommand(seat, NPC_ALLY));
                assertFalse(m.canCommand(seat, ENEMY));
            }
        }
    }

    @Test
    void doctrineCoversBothFleetsWhenOn() {
        assertTrue(JointCommandMode.OWN_SHIPS.canCommand(DOCTRINE, FIGHTER_FLEET));
        assertTrue(JointCommandMode.OWN_SHIPS.canCommand(DOCTRINE, PARTNER_FLEET));
    }

    @Test
    void parseIsLenient() {
        assertEquals(JointCommandMode.CO_ADMIRALS, JointCommandMode.parse("co-admirals", JointCommandMode.OFF));
        assertEquals(JointCommandMode.CO_ADMIRALS, JointCommandMode.parse("true", JointCommandMode.OFF));
        assertEquals(JointCommandMode.OFF, JointCommandMode.parse("false", JointCommandMode.OWN_SHIPS));
        assertEquals(JointCommandMode.OFF, JointCommandMode.parse("nonsense", JointCommandMode.OFF));
        assertEquals(JointCommandMode.OFF, JointCommandMode.parse(null, JointCommandMode.OFF));
    }
}
