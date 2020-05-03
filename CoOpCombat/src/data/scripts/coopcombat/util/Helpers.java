package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;
import data.scripts.coopcombat.CoOpCombatModPlugin;
import data.scripts.coopcombat.ConsoleCampaignListener;
import org.apache.log4j.Logger;
import org.lwjgl.input.Keyboard;

import java.awt.*;

public class Helpers {
    private static Logger log = CoOpCombatModPlugin.getLogger();

    public static void logCombatErrorMessage(String message){
        Global.getCombatEngine().getCombatUI().addMessage(1, Color.RED, message);
    }

    public static void printErrorMessage(String message){
        ConsoleCampaignListener.enqueueForLogging("CoOp Combat: "+message+"  See log for details.", Color.RED);
    }

    @SafeVarargs
    public static <T> T coalesce(T... values){

        for(T value : values){
            if(value != null){
                return value;
            }
        }

        return null;
    }

    public static int getKeyIndex(String value){
        int keyIndex = Keyboard.getKeyIndex(value);  // get the key index to check
        if (keyIndex < 0) {
            log.warn("Unable to locate the value: '"+value + "' in Keyboard.  Verify that keybinding is correct.");
        }

        return keyIndex;
    }

}
