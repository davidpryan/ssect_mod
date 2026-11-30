package coop.ui;

import coop.config.CoopOptionsRegistry;
import coop.config.CoopOptionsStore;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The partner helpers' switches and the bridge readout, without a sector. */
class CoopPartnerWatchTest {

    private static final String[] KEYS = {CoopOptionsRegistry.PARTNER_HUD_LINE,
            CoopOptionsRegistry.PARTNER_ARROW, CoopOptionsRegistry.PARTNER_INTEL,
            CoopOptionsRegistry.PARTNER_NOTICES};

    @AfterEach
    void reset() {
        CoopPartnerWatch.resetShared();
    }

    private static CoopOptionsStore store(Map<String, Object> userFile) {
        JSONObject common = new JSONObject();
        try {
            for (Map.Entry<String, Object> entry : userFile.entrySet()) {
                common.put(entry.getKey(), entry.getValue());
            }
        } catch (JSONException ex) {
            throw new IllegalStateException(ex);
        }
        return new CoopOptionsStore(new CoopOptionsStore.JsonSource() {
            @Override
            public JSONObject shipped() {
                return null;
            }

            @Override
            public JSONObject common() {
                return common;
            }
        }, key -> null);
    }

    @Test
    void everyHelperIsAClientSwitchThatDefaultsOn() {
        for (String key : KEYS) {
            CoopOptionsRegistry.Option option = CoopOptionsRegistry.require(key);
            assertEquals(CoopOptionsRegistry.Tier.CLIENT, option.tier(), key);
            assertEquals(CoopOptionsRegistry.Type.BOOL, option.type(), key);
            assertEquals("true", option.defaultValue(), key);
            assertEquals(CoopOptionsRegistry.ApplyBoundary.IMMEDIATE, option.boundary(), key);
            assertTrue(CoopOptionsRegistry.fileBackedOptions().contains(option), key + " is file-backed");
            assertFalse(CoopOptionsView.label(key).equals(key), key + " has a page label");
        }
    }

    @Test
    void withNothingSetAllFourAreOn() {
        assertEquals(CoopPartnerWatch.Toggles.ALL_ON, CoopPartnerWatch.readToggles(store(Map.of())));
    }

    @Test
    void eachSwitchTurnsOffOnItsOwn() {
        CoopPartnerWatch.Toggles noArrow = CoopPartnerWatch.readToggles(
                store(Map.of(CoopOptionsRegistry.PARTNER_ARROW, false)));
        assertEquals(new CoopPartnerWatch.Toggles(true, false, true, true), noArrow);
        CoopPartnerWatch.Toggles quiet = CoopPartnerWatch.readToggles(store(Map.of(
                CoopOptionsRegistry.PARTNER_HUD_LINE, false, CoopOptionsRegistry.PARTNER_NOTICES, false)));
        assertEquals(new CoopPartnerWatch.Toggles(false, true, true, false), quiet);
    }

    @Test
    void noSessionMeansNoReadingAndAnEmptyHudRow() throws JSONException {
        assertNull(CoopPartnerWatch.current());
        assertNull(CoopPartnerWatch.currentFleet());
        assertEquals("", CoopLinkHud.partnerLine(null, CoopHudState.SEPARATOR_DOT));
        JSONObject json = CoopPartnerWatch.bridgeJson();
        assertFalse(json.getBoolean("live"));
        assertTrue(json.getBoolean("line"));
        assertEquals(0, json.getInt("logSize"));
    }

    /** #58: the arrow and the intel entry read this on every load, pump or not. */
    @Test
    void aGameLoadDropsThePreviousGamesReading() {
        CoopPartnerStatus status = new CoopPartnerStatus("Alice", true, "corvus", "Corvus", false, true,
                3_100f, 45f, CoopPartnerStatus.Activity.NONE, "", "", 14, 182);
        CoopPartnerWatch.setReadingForTest(status, null);
        assertNotNull(CoopPartnerWatch.current());

        CoopPartnerWatch.clearForGameLoad();

        assertNull(CoopPartnerWatch.current());
        assertNull(CoopPartnerWatch.currentFleet());
    }

    @Test
    void theHudRowIsThePartnerLine() {
        CoopPartnerStatus status = new CoopPartnerStatus("Alice", true, "corvus", "Corvus", false, true,
                3_100f, 45f, CoopPartnerStatus.Activity.NONE, "", "", 14, 182);
        assertEquals(status.hudLine(CoopHudState.SEPARATOR_DOT),
                CoopLinkHud.partnerLine(status, CoopHudState.SEPARATOR_DOT));
    }

    @Test
    void locationNamesWithoutALocation() {
        assertEquals("", CoopPartnerWatch.locationName(null));
    }
}
