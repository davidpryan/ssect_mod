package data.scripts.coopcombat.settings;

import data.scripts.coopcombat.ConsoleCampaignListener;
import org.json.JSONObject;
import org.lwjgl.input.Keyboard;

import java.awt.Color;
import java.util.*;

// player level "PlayerConfig" object, found inside of CoOpCombatSettings.json
public class PlayerConfig {
    // things that will be in the PlayerConfig JSON object that aren't command keybinds
    private static final HashSet<String> nonCommandConfig = new HashSet<>(Arrays.asList("PlayerId", "PlayerColor"));

    // default colors if none is specified
    private static final Color[] playerColors = new Color[]{
            new Color(0, 242, 240),
            new Color(251, 196, 0),
            new Color(240, 255, 3),
    };

    public final int playerId;
    public final Color playerColor;
    public final Map<String, ActionKeyIndex> actionToKey = new HashMap<>();

    public PlayerConfig(int playerId, JSONObject rawPlayerConfig) throws Exception {
        this.playerId = playerId;

        // get our player color if specified
        playerColor = ConfigUtil.getColorSetting(rawPlayerConfig, "PlayerColor", playerColors[(playerId - 2) & playerColors.length]);

        // setup & validate keybinds
        Iterator<String> keys = rawPlayerConfig.keys();
        while(keys.hasNext()) {
            String jsonKey = keys.next();
            if(!nonCommandConfig.contains(jsonKey)){
                String keyboardKey = rawPlayerConfig.getString(jsonKey);
                int keyIndex = Keyboard.getKeyIndex(keyboardKey);
                if(keyIndex < 0){
                    throw new Exception("Could not locate keyboard key for value '"+keyboardKey+"' for action: '"+jsonKey+"' for PlayerId: " + playerId);
                }

                actionToKey.put(jsonKey, new ActionKeyIndex(jsonKey, keyboardKey, keyIndex));
            }
        }
    }

    public ActionKeyIndex getKeyForAction(String action){
        ActionKeyIndex ret = actionToKey.get(action);
        if(ret == null){
            ConsoleCampaignListener.enqueueForLogging("No configured key for action: '"+action+"'", Color.yellow);
        }

        return ret;
    }

    public void validate() throws Exception {
        String[] requiredActions = new String[]{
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
        };

        for(String action : requiredActions){
            ActionKeyIndex aki = actionToKey.get(action);
            if(aki == null){
                throw new Exception("Required PlayerConfig value of '"+action+"' was not found in configuration for PlayerId: " + playerId);
            }
        }

        // could check for duplicate key usage, but maybe that's OK
    }
}
