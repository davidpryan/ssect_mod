package coop.compat.nex;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopNexConfigRulesTest {

    @Test
    void oneEntryPerFieldInOrder() {
        List<String> entries = CoopNexConfigRules.entries(name -> 1);
        assertEquals(CoopNexConfigRules.SHARED_FIELDS.size(), entries.size());
        assertEquals("baseTariffMult=1", entries.get(0));
    }

    @Test
    void aMissingOrThrowingFieldIsAQuestionMarkNotAFailure() {
        List<String> entries = CoopNexConfigRules.entries(name -> {
            if ("maxAgents".equals(name)) {
                throw new IllegalStateException("renamed");
            }
            return null;
        });
        assertTrue(entries.contains("maxAgents=?"));
        assertTrue(entries.contains("baseTariffMult=?"));
    }

    @Test
    void theSameValueReadsTheSameFromTheFileOrFromLunaLib() {
        // The file gives a float parsed from JSON; LunaLib a double narrowed to the same float.
        assertEquals(CoopNexConfigRules.canonical(0.6f), CoopNexConfigRules.canonical(0.6d));
        assertEquals("0.6", CoopNexConfigRules.canonical(0.6f));
        assertEquals("0.3", CoopNexConfigRules.canonical(0.1d + 0.2d), "a double is narrowed to the field's float");
        assertEquals("2", CoopNexConfigRules.canonical(2.0f));
        assertEquals("2000", CoopNexConfigRules.canonical(2000));
        assertEquals("true", CoopNexConfigRules.canonical(Boolean.TRUE));
    }

    @Test
    void aChangedSharedValueChangesTheEntries() {
        Map<String, Object> host = new HashMap<>();
        Map<String, Object> guest = new HashMap<>();
        guest.put("agentBaseSalary", 5000);
        assertFalse(CoopNexConfigRules.entries(host::get).equals(CoopNexConfigRules.entries(guest::get)));
    }

    @Test
    void perPlayerAndHostOnlyValuesAreLeftOut() {
        for (String left : List.of("directoryDialogKey", "diplomacyEventFilterLevel", "nexIntelQueued",
                "ceasefireNotificationPopup", "enableInvasions", "enableDiplomacy", "enableStrategicAI")) {
            assertFalse(CoopNexConfigRules.SHARED_FIELDS.containsKey(left), left);
        }
    }

    @Test
    void everyFieldHasAPrimitiveType() {
        for (Map.Entry<String, Class<?>> e : CoopNexConfigRules.SHARED_FIELDS.entrySet()) {
            assertTrue(e.getValue().isPrimitive(), e.getKey());
        }
    }

    /** Stands in for {@code NexConfig}: public static fields of the declared types. */
    public static final class FakeNexConfig {
        public static float baseTariffMult = 0.6f;
        public static int maxAgents = 2;
        public static boolean legacyInvasions = false;
    }

    @Test
    void theDeclaredTypesFindPublicStaticFieldsThroughTheBridge() throws Exception {
        String fake = FakeNexConfig.class.getName();
        assertEquals(0.6f, CoopNexCalls.staticField(fake, "baseTariffMult",
                CoopNexConfigRules.SHARED_FIELDS.get("baseTariffMult")));
        assertEquals(2, CoopNexCalls.staticField(fake, "maxAgents",
                CoopNexConfigRules.SHARED_FIELDS.get("maxAgents")));
        assertEquals(false, CoopNexCalls.staticField(fake, "legacyInvasions",
                CoopNexConfigRules.SHARED_FIELDS.get("legacyInvasions")));
    }
}
