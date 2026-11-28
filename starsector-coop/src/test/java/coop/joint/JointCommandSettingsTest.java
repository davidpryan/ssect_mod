package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointCommandSettingsTest {

    @Test
    void defaultsKeepJointCommandOff() {
        assertFalse(JointCommandSettings.DEFAULTS.enabled());
        assertSame(JointCommandSettings.DEFAULTS, JointCommandSettings.fromMap(null));
        assertSame(JointCommandSettings.DEFAULTS, JointCommandSettings.fromMap(Map.of()));
        assertEquals(JointCpMode.FREE, JointCommandSettings.DEFAULTS.cpMode());
        assertEquals(JointTransferRule.WARN, JointCommandSettings.DEFAULTS.transferRule());
        assertTrue(JointCommandSettings.DEFAULTS.sharedFullRetreat(), "J9: everyone leaves together");
    }

    @Test
    void readsEveryKey() {
        Map<String, String> v = new HashMap<>();
        v.put(JointCommandSettings.KEY_MODE, "PARTNER_ADMIRAL");
        v.put(JointCommandSettings.KEY_CP, "mod_ledger");
        v.put(JointCommandSettings.KEY_LEDGER_MAX, "8");
        v.put(JointCommandSettings.KEY_LEDGER_SECONDS, "12.5");
        v.put(JointCommandSettings.KEY_LEDGER_SHARED, "false");
        v.put(JointCommandSettings.KEY_MAX_ORDERS, "2");
        v.put(JointCommandSettings.KEY_TRANSFER, "block");
        v.put(JointCommandSettings.KEY_SHARED_RETREAT, "yes");
        v.put(JointCommandSettings.KEY_QUIET_ADMIRAL, "on");
        JointCommandSettings s = JointCommandSettings.fromMap(v);
        assertEquals(JointCommandMode.PARTNER_ADMIRAL, s.mode());
        assertEquals(JointCpMode.MOD_LEDGER, s.cpMode());
        assertEquals(8, s.ledgerMax());
        assertEquals(12.5f, s.ledgerSecondsPerPoint());
        assertFalse(s.ledgerShared());
        assertEquals(2, s.maxOrdersPerSecond());
        assertEquals(JointTransferRule.BLOCK, s.transferRule());
        assertTrue(s.sharedFullRetreat());
        assertTrue(s.quietAllyAdmiral());
    }

    @Test
    void badValuesFallBackAndClamp() {
        Map<String, String> v = new HashMap<>();
        v.put(JointCommandSettings.KEY_MODE, "OWN_SHIPS");
        v.put(JointCommandSettings.KEY_LEDGER_MAX, "lots");
        v.put(JointCommandSettings.KEY_LEDGER_SECONDS, "-3");
        v.put(JointCommandSettings.KEY_MAX_ORDERS, "1000");
        v.put(JointCommandSettings.KEY_SHARED_RETREAT, "maybe");
        JointCommandSettings s = JointCommandSettings.fromMap(v);
        assertEquals(6, s.ledgerMax());
        assertEquals(20f, s.ledgerSecondsPerPoint());
        assertEquals(60, s.maxOrdersPerSecond());
        assertTrue(s.sharedFullRetreat(), "unparseable falls back to the default");
    }
}
