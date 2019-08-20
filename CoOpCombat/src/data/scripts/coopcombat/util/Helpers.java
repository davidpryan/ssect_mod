package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;

import java.awt.*;

public class Helpers {

    public static void logCombatErrorMessage(String message){
        Global.getCombatEngine().getCombatUI().addMessage(1, Color.RED, message);
    }

}
