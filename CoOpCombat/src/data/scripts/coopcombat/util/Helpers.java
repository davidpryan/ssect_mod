package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;
import data.scripts.coopcombat.ConsoleCampaignListener;

import java.awt.*;

public class Helpers {

    public static void logCombatErrorMessage(String message){
        Global.getCombatEngine().getCombatUI().addMessage(1, Color.RED, message);
    }

    public static void printErrorMessage(String message){
        ConsoleCampaignListener.enqueueForLogging("CoOp Combat: "+message+"  See log for details.", Color.RED);
    }

    public static <T> T coalesce(T... values){

        for(T value : values){
            if(value != null){
                return value;
            }
        }

        return null;
    }

}
