package coop.convo;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Archon track, Listen in: the agent bridge's {@code convo} verb (archon-coop/test-bot). Reads both
 * sides of Listen in on this game, and with {@code listen} or {@code suggest} does what the key and a
 * click in the copy do.
 *
 * <ul>
 *   <li>{@code {}}: this game's own conversation as it is sent, the partner's as last heard, the copy
 *   on screen, and the Listen in flags.</li>
 *   <li>{@code {listen: true}}: what the key does with nothing open; {@code {listen: false}}: "Stop
 *   listening".</li>
 *   <li>{@code {suggest: n}}: a click on option {@code n} of the copy.</li>
 * </ul>
 */
public final class CoopConvoBridge {

    private CoopConvoBridge() {
    }

    public static JSONObject answer(JSONObject args, long now) throws JSONException {
        CoopConvo convo = CoopConvo.current();
        JSONObject out = new JSONObject();
        out.put("active", convo != null);
        if (convo == null) {
            return out;
        }
        if (args != null && args.has("listen")) {
            boolean want = args.getBoolean("listen");
            String result;
            if (want == convo.listening()) {
                result = "already";
            } else if (want) {
                String why = convo.pressListen(now);
                result = why == null ? "ok" : why;
            } else {
                convo.stopListening();
                result = "ok";
            }
            out.put("listenResult", result);
        }
        if (args != null && args.has("suggest")) {
            out.put("suggested", convo.suggest(args.getInt("suggest"), now));
        }
        out.put("ruleOn", convo.ruleOn());
        out.put("keyWanted", convo.keyWanted());
        out.put("listening", convo.listening());
        out.put("listeningTo", convo.listeningTo() == null ? "" : convo.listeningTo());
        out.put("lastEnd", convo.lastEnd());
        out.put("partnerListening", convo.partnerListening());
        out.put("lastSuggestion", convo.lastSuggestionReceived());
        out.put("own", view(convo.ownView()));
        out.put("partner", view(convo.partnerView()));
        out.put("mirror", view(convo.mirrorView()));
        out.put("mirrorShown", mirrorShown());
        return out;
    }

    static Object view(CoopConvoView view) throws JSONException {
        if (view == null) {
            return JSONObject.NULL;
        }
        JSONObject out = new JSONObject();
        out.put("dialogId", view.dialogId());
        out.put("rev", view.rev());
        out.put("state", view.state().name());
        out.put("full", view.full());
        out.put("title", view.title());
        out.put("screen", view.screen());
        out.put("person", view.person() == null ? "" : view.person().name());
        out.put("paraCount", view.paraCount());
        out.put("lastPara", view.paras().isEmpty() ? "" : view.paras().get(view.paras().size() - 1).text());
        out.put("options", new JSONArray(CoopConvo.optionTexts(view)));
        JSONArray enabled = new JSONArray();
        for (CoopConvoView.Opt opt : view.options()) {
            enabled.put(opt.enabled());
        }
        out.put("enabled", enabled);
        out.put("pickSeq", view.pickSeq());
        out.put("pickIndex", view.pickIndex());
        out.put("pickText", view.pickText());
        return out;
    }

    /** Whether the copy is the dialog on screen. */
    static boolean mirrorShown() {
        try {
            SectorAPI sector = Global.getSector();
            CampaignUIAPI ui = sector == null ? null : sector.getCampaignUI();
            InteractionDialogAPI dialog = ui == null ? null : ui.getCurrentInteractionDialog();
            return dialog != null && dialog.getPlugin() instanceof CoopConvoMirrorDialog mirror && !mirror.isDone();
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }
}
