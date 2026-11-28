package data.scripts.coopcombat.settings;

import data.scripts.coopcombat.ConsoleCampaignListener;
import data.scripts.coopcombat.util.MacKeys;
import lunalib.lunaSettings.LunaSettings;
import org.json.JSONObject;

import java.awt.Color;
import java.util.*;

// player level "PlayerConfig" object, found inside of CoOpCombatSettings.json
public class PlayerConfig {

    private static final List<String> ConfiguredActions = Arrays.asList(
            "TURN_LEFT",
            "TURN_RIGHT",
            "STRAFE_LEFT",
            "STRAFE_RIGHT",
            "ACCELERATE",
            "ACCELERATE_BACKWARDS",
            "DECELERATE",
            "FIRE",
            "SELECT_GROUP",
            "TOGGLE_AUTOFIRE",
            "VENT_FLUX",
            "TOGGLE_SHIELD_OR_PHASE_CLOAK",
            "HOLD_FIRE",
            "USE_SYSTEM",
            "NEXT_TARGET",
            "PREV_TARGET",
            "PULL_BACK_FIGHTERS",
            "SELECT_SHIP"
    );

    // default colors if none is specified
    private static final Color[] playerColors = new Color[]{
            new Color(0, 242, 240),
            new Color(251, 196, 0),
            new Color(240, 255, 3),
    };

    public final int playerId;
    public final Color playerColor;
    public final Map<String, ActionKeyIndex> actionToKey = new HashMap<>();

    /** starsector-coop pairing: offer this player only the partner's ships. Off by default. */
    public final boolean partnerShipsOnly;
    /** starsector-coop pairing: hand this player the partner's flagship at battle start. Off by default. */
    public final boolean autoPilotPartnerFlagship;
    /**
     * starsector-coop pairing: when this seat is flown from another computer and that player sends
     * nothing for a few seconds, the AI flies the ship until they are back. On by default.
     */
    public final boolean aiWhenAway;
    /** Whether keys left at their PC defaults moved to the Mac keys (pN_KEY_LAYOUT, see MacKeys). */
    public final boolean macKeys;

    public PlayerConfig(int playerId) throws Exception {
        this.playerId = playerId;

        // get our player color if specified
        playerColor = playerColors[(playerId - 2) % playerColors.length];

        // setup & validate keybinds
        Map<String, Integer> codes = new HashMap<>();
        for(String key : ConfiguredActions){
            Integer keyIndex = getKeyCode(playerId, key);
            if(keyIndex == null){
                throw new Exception("Could not locate keyboard key for action: '"+key+"' for PlayerId: " + playerId);
            }
            codes.put(key, keyIndex);
        }
        // A Mac keyboard has no numpad or Insert: keys still at the PC defaults move to the Mac keys.
        macKeys = MacKeys.useMacKeys(getString(playerId, "KEY_LAYOUT"), MacKeys.osName())
                && !MacKeys.macKeysFor(playerId).isEmpty();
        if (macKeys) {
            codes = MacKeys.apply(codes, MacKeys.pcDefaultsFor(playerId), MacKeys.macKeysFor(playerId));
        }
        for (Map.Entry<String, Integer> e : codes.entrySet()) {
            actionToKey.put(e.getKey(), new ActionKeyIndex(e.getKey(), e.getValue()));
        }

        partnerShipsOnly = getBool(playerId, "PARTNER_SHIPS_ONLY");
        autoPilotPartnerFlagship = getBool(playerId, "AUTO_PILOT_PARTNER_FLAGSHIP");
        aiWhenAway = getBool(playerId, "AI_WHEN_AWAY", true);
    }

    /** A missing or unreadable setting is false, which is the shipped behaviour. */
    private static boolean getBool(int playerId, String setting) {
        return getBool(playerId, setting, false);
    }

    /** A missing or unreadable setting is {@code fallback}. */
    private static boolean getBool(int playerId, String setting, boolean fallback) {
        try {
            Boolean value = LunaSettings.getBoolean("CoOpCombat", "p" + playerId + "_" + setting);
            return value == null ? fallback : value;
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** A missing or unreadable choice is null, which MacKeys reads as Automatic. */
    private static String getString(int playerId, String setting) {
        try {
            return LunaSettings.getString("CoOpCombat", "p" + playerId + "_" + setting);
        } catch (Throwable t) {
            return null;
        }
    }

    public Integer getKeyCode(int playerId, String setting) {
        String settingName = "p"+playerId+"_"+setting;
        return LunaSettings.getInt("CoOpCombat", settingName);
    }

    public ActionKeyIndex getKeyForAction(String action){
        ActionKeyIndex ret = actionToKey.get(action);
        if(ret == null){
            ConsoleCampaignListener.enqueueForLogging("No configured key for action: '"+action+"'", Color.yellow);
        }

        return ret;
    }
}
