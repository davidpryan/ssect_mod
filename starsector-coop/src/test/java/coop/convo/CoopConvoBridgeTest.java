package coop.convo;

import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static coop.convo.ConvoFakes.opts;
import static coop.convo.ConvoFakes.paras;
import static coop.convo.ConvoFakes.snap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopConvoBridgeTest {

    @AfterEach
    void reset() {
        CoopConvo.install(null);
    }

    @Test
    void withNoSessionItSaysSo() throws Exception {
        CoopConvo.install(null);
        assertFalse(CoopConvoBridge.answer(new JSONObject(), 0).getBoolean("active"));
    }

    @Test
    void listenSuggestAndStopDoWhatTheKeyAndClicksDo() throws Exception {
        ConvoFakes.Pair pair = new ConvoFakes.Pair();
        pair.gameA.dialog = snap(new Object(), "Jangala", paras("You dock."), opts("Trade", "Leave"));
        pair.step(500);
        CoopConvo.install(pair.b);

        JSONObject read = CoopConvoBridge.answer(new JSONObject(), pair.now);
        assertTrue(read.getBoolean("ruleOn"));
        assertTrue(read.getBoolean("keyWanted"));
        assertEquals("a-1", read.getJSONObject("partner").getString("dialogId"));
        assertEquals(JSONObject.NULL, read.get("mirror"));
        assertFalse(read.getBoolean("mirrorShown"));

        JSONObject listen = CoopConvoBridge.answer(new JSONObject().put("listen", true), pair.now);
        assertEquals("ok", listen.getString("listenResult"));
        assertTrue(listen.getBoolean("listening"));
        assertEquals("already", CoopConvoBridge.answer(new JSONObject().put("listen", true), pair.now)
                .getString("listenResult"));
        pair.steps(3, 100);

        JSONObject copy = CoopConvoBridge.answer(new JSONObject(), pair.now).getJSONObject("mirror");
        assertEquals(1, copy.getInt("paraCount"));
        assertEquals("You dock.", copy.getString("lastPara"));
        assertEquals("Leave", copy.getJSONArray("options").getString(1));

        assertTrue(CoopConvoBridge.answer(new JSONObject().put("suggest", 1), pair.now).getBoolean("suggested"));
        pair.deliver();
        CoopConvo.install(pair.a);
        JSONObject speaker = CoopConvoBridge.answer(new JSONObject(), pair.now);
        assertEquals("Leave", speaker.getString("lastSuggestion"));
        assertTrue(speaker.getBoolean("partnerListening"));
        assertEquals(2, speaker.getJSONObject("own").getJSONArray("options").length());

        CoopConvo.install(pair.b);
        JSONObject stop = CoopConvoBridge.answer(new JSONObject().put("listen", false), pair.now);
        assertEquals("ok", stop.getString("listenResult"));
        assertFalse(stop.getBoolean("listening"));
        assertEquals("stopped", stop.getString("lastEnd"));
    }
}
