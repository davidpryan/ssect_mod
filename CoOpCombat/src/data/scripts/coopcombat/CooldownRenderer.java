package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import com.fs.starfarer.api.graphics.SpriteAPI;
import org.apache.log4j.Logger;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;

public class CooldownRenderer {

    public static void drawCooldownIndicator(Vector2f anchor, float percentReady, float angle, int group, int size) {

        ViewportAPI screen = Global.getCombatEngine().getViewport();

        SpriteAPI sprite;
        if(percentReady >= .9999999999f){
            sprite = Global.getSettings().getSprite("misc", "CoOp_Ready");
        }
        else if(percentReady >= .75){
            sprite = Global.getSettings().getSprite("misc", "CoOp_Almost");
        }
        else if(percentReady >= 0)
        {
            sprite = Global.getSettings().getSprite("misc", "CoOp_NotReady");
        }
        else
        {
            sprite = Global.getSettings().getSprite("misc", "CoOp_Unavailable");
        }

        if(angle != 0){
            sprite.setAngle(angle);
        }

        sprite.setSize(size*screen.getViewMult(), size*screen.getViewMult());
        sprite.renderAtCenter(anchor.x, anchor.y);

        if(group > 0){
            sprite = Global.getSettings().getSprite("misc", "CoOp_"+group);
            sprite.setSize(size*screen.getViewMult(), size*screen.getViewMult());
            sprite.renderAtCenter(anchor.x, anchor.y);
        }
    }

}
