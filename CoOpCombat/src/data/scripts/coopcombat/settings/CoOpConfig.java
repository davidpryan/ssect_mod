package data.scripts.coopcombat.settings;

import com.fs.starfarer.api.Global;
import org.apache.log4j.Level;
import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

// represents data found in CoOpCombatSettings.json
public class CoOpConfig {

    private static JSONObject settingsJson;
    public static final PlayerConfig[] PlayerConfigs;

    static {
        try {
            JSONObject settings = Global.getSettings().loadJSON("CoOpCombatSettings.json");
            settingsJson = settings.getJSONObject("CoOpCombat");
            JSONArray rawPlayerConfigs = settingsJson.getJSONArray("PlayerConfig");

            List<PlayerConfig> playerConfigList = new ArrayList<>();
            for(int i=0; i<rawPlayerConfigs.length(); i++){
                JSONObject rawPlayerConfig = (JSONObject)rawPlayerConfigs.get(i);
                playerConfigList.add(new PlayerConfig(rawPlayerConfig));
            }

            PlayerConfigs = playerConfigList.toArray(new PlayerConfig[0]);

            for(PlayerConfig playerConfig : PlayerConfigs){
                playerConfig.validate();
            }
        } catch(Throwable t){
            throw new RuntimeException("Error parsing CoOpCombatSettings.json, reason: " + t.getMessage(),  t);
        }
    }

    public static final Color ReadyColor = ConfigUtil.getColorSetting(settingsJson, "CoOp_ReadyColor", new Color(20,223,73));
    public static final Color AlmostColor = ConfigUtil.getColorSetting(settingsJson, "CoOp_AlmostColor", new Color(251,237,5));
    public static final Color NotReadyColor = ConfigUtil.getColorSetting(settingsJson, "CoOp_NotReadyColor", new Color(255,127,39));
    public static final Color UnavailableColor = ConfigUtil.getColorSetting(settingsJson, "CoOp_UnavailableColor", new Color(251,5,5));
    public static final Color UiColor = ConfigUtil.getColorSetting(settingsJson, "CoOp_UiColor", new Color(155,255,0)); // same color as the green used in the UI
    public static final String LoggingLevel = ConfigUtil.getStringSetting(settingsJson, "CoOp_LoggingLevel", Level.INFO.toString());

    public static final int MaxCycleTargets = ConfigUtil.getIntegerSetting(settingsJson, "CoOp_MaxCycleTargets", 12);
    public static final int MaxCycleTargetRange = ConfigUtil.getIntegerSetting(settingsJson, "CoOp_MaxCycleTargetRange", 3500);
    public static final float ReticleDotSize = ConfigUtil.getFloatSetting(settingsJson, "CoOp_ReticleDotSize", 6.0f);
}
