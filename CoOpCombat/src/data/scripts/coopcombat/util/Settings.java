package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ShipAPI;
import org.apache.log4j.Level;
import org.apache.log4j.Logger;
import org.json.JSONArray;
import org.json.JSONObject;

import java.awt.*;

/**
 * Represents data found in CoOpCombatSettings.json
 */
public class Settings {

    private static final Logger log = Global.getLogger(data.scripts.coopcombat.util.Settings.class);

    private static JSONObject settingsJson;

    static {
        try {
            JSONObject settings = Global.getSettings().loadJSON("CoOpCombatSettings.json");
            settingsJson = settings.getJSONObject("CoOpCombat");
        } catch(Throwable t){
            settingsJson = null;
        }
    }

    public static final Color ReadyColor = getColorSetting("CoOp_ReadyColor", new Color(20,223,73));
    public static final Color AlmostColor = getColorSetting("CoOp_AlmostColor", new Color(251,237,5));
    public static final Color NotReadyColor = getColorSetting("CoOp_AlmostColor", new Color(255,127,39));
    public static final Color UnavailableColor = getColorSetting("CoOp_AlmostColor", new Color(251,5,5));
    public static final Color UiColor = getColorSetting("CoOp_AlmostColor", new Color(155,255,0)); // same color as the green used in the UI
    public static final String LoggingLevel = getStringSetting("CoOp_LoggingLevel", Level.INFO.toString());

    public static final int MaxCycleTargets = getIntegerSetting("CoOp_MaxCycleTargets", 12);
    public static final int MaxCycleTargetRange = getIntegerSetting("CoOp_MaxCycleTargetRange", 2500);
    public static final float ReticleDotSize = getFloatSetting("CoOp_ReticleDotSize", 6.5f);

    public static final Color[] PlayerColors = getColorSettings("CoOp_PlayerColors");

    private static String getStringSetting(String setting, String defaultValue){
        String ret = defaultValue;
        try {
            ret = settingsJson.getString(setting);
        } catch (Throwable e) {
            String message = "Unable to locate the setting '"+setting+"' in JSON, defaulting to '"+defaultValue+"'";
            log.error(message);
            Helpers.printErrorMessage(message);
        }

        return Helpers.coalesce(ret, defaultValue);
    }

    private static float getFloatSetting(String setting, float defaultValue){
        float ret = defaultValue;
        try {
            ret = (float)settingsJson.getDouble(setting);
        } catch (Throwable e) {
            String message = "Unable to locate the setting '"+setting+"' in JSON, defaulting to '"+defaultValue+"'";
            log.error(message);
            Helpers.printErrorMessage(message);
        }

        return ret;
    }

    private static boolean getBooleanSetting(String setting, boolean defaultValue){
        boolean ret = defaultValue;
        try {
            ret = settingsJson.getBoolean(setting);
        } catch (Throwable e) {
            String message = "Unable to locate the setting '"+setting+"' in JSON, defaulting to '"+defaultValue+"'";
            log.error(message);
            Helpers.printErrorMessage(message);
        }

        return ret;
    }

    private static int getIntegerSetting(String setting, int defaultValue){
        int ret = defaultValue;
        try {
            ret = settingsJson.getInt(setting);
        } catch (Throwable e) {
            String message = "Unable to locate the setting '"+setting+"' in JSON, defaulting to '"+defaultValue+"'";
            log.error(message);
            Helpers.printErrorMessage(message);
        }

        return ret;
    }

    private static Color getColorSetting(String setting, Color defaultValue){
        try {
            String rawColor = settingsJson.getString(setting);
            String[] color = rawColor.split("\\s*,\\s*", -1);
            return new Color(Integer.parseInt(color[0]), Integer.parseInt(color[1]), Integer.parseInt(color[2]));
        }
        catch (Throwable t){
            String message = "Unable to locate a valid setting for '"+setting+"' in JSON, defaulting to '"+defaultValue+"'";
            log.error(message);
            Helpers.printErrorMessage(message);
        }

        return defaultValue;
    }

    private static Color[] getColorSettings(String setting){
        try {
            JSONArray array = settingsJson.getJSONArray(setting);
            Color[] ret = new Color[array.length()];
            for(int i=0; i<ret.length; i++){
                String rawColor = array.getString(i);
                String[] color = rawColor.split("\\s*,\\s*", -1);
                ret[i] = new Color(Integer.parseInt(color[0]), Integer.parseInt(color[1]), Integer.parseInt(color[2]));
            }
            return ret;
        }
        catch (Throwable t){
            String message = "Unable to locate the setting '"+setting+"' in JSON, reason: '"+t.getMessage() + "'";
            log.error(message);
            Helpers.printErrorMessage(message);
        }

        return new Color[]{
                new Color(0, 242, 240)
        };
    }

    public static String tryGetConfigKey(String setting){
        try{
            String ret = settingsJson.getString(setting);
            if(ret != null){
                ret = ret.toUpperCase();
            }

            return ret;
        }
        catch (Exception ignored){
            return null;
        }
    }

    public static boolean IsCoOpAiCandidate(ShipAPI s){
        // if we ever want PvP back, just need to modify the below logic to allow players to select enemy ships
        // Main player's ship has no AI
        return s != null && s.getName() != null && !s.isShuttlePod() && s.getId() != null && !s.isFighter() && !s.isDrone() && s.isAlive() && s.getOwner() == 0 && s.getAI() != null;
    }
}
