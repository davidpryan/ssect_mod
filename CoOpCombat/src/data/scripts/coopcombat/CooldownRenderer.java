package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;

public final class CooldownRenderer {
    // color a white sprite with the colors specified in the config
    private static final Color READY = colorFromSettingKey("CoOp_ReadyColor");
    private static final Color ALMOST = colorFromSettingKey("CoOp_AlmostColor");
    private static final Color NOT_READY = colorFromSettingKey("CoOp_NotReadyColor");
    private static final Color UNAVAILABLE = colorFromSettingKey("CoOp_UnavailableColor");
    private static final Color UI = colorFromSettingKey("CoOp_UiColor");  // same color as the green used in the UI

    public static void drawCooldownIndicator(Vector2f anchor, float percentReady, float angle, int number, int size, boolean isDisabled) {
        ViewportAPI screen = Global.getCombatEngine().getViewport();

        SpriteAPI sprite;
        //todo percent ready means too many things, just pass in the color
        if(percentReady >= .9999999999f){
            sprite = getSprite(READY);
        }
        else if(percentReady >= .75){
            sprite = getSprite(ALMOST);
        }
        else if(percentReady >= 0)
        {
            sprite = getSprite(NOT_READY);
        }
        else if(percentReady == 0)
        {
            sprite = getSprite(UNAVAILABLE);
        }
        else
        {
            sprite = getSprite(UI);
        }

        if(angle != 0){
            sprite.setAngle(angle);
        }

        float scaledSize = size*screen.getViewMult();
        sprite.setSize(scaledSize, scaledSize);
        sprite.renderAtCenter(anchor.x, anchor.y);

        if(isDisabled){
            sprite = Global.getSettings().getSprite("misc", "CoOp_Disabled");
            sprite.setSize(scaledSize, scaledSize);
            sprite.renderAtCenter(anchor.x, anchor.y);
        } else if(number > 9){
            sprite = Global.getSettings().getSprite("misc", "CoOp_Plus");
            sprite.setSize(scaledSize, scaledSize);
            sprite.renderAtCenter(anchor.x, anchor.y);
        } else if(number > 0){
            sprite = Global.getSettings().getSprite("misc", "CoOp_"+number);
            sprite.setSize(scaledSize, scaledSize);
            sprite.renderAtCenter(anchor.x, anchor.y);
        }
    }

    private static SpriteAPI getSprite(Color c){
        SpriteAPI ret = Global.getSettings().getSprite("misc", "CoOp_White");
        ret.setColor(c);

        return ret;
    }

    private static Color colorFromSettingKey(String key){
        try {
            String rawColor = Global.getSettings().getString(key);
            String[] color = rawColor.split(",", -1);

            return new Color(Integer.parseInt(color[0]), Integer.parseInt(color[1]), Integer.parseInt(color[2]));
        }
        catch (Throwable t){
            throw new RuntimeException("Unable to parse color for key: " + key, t);
        }
    }

}
