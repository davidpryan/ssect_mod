package data.scripts.coopcombat;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ViewportAPI;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import java.awt.*;

// taken from the excellent Leading Pip Mod, attribution is here by granted to Magehand LLC per licensing.
public class AimingReticle {

    private static void glColor(Color color, float alphaMult) {
        GL11.glColor4ub((byte) color.getRed(), (byte) color.getGreen(), (byte) color.getBlue(), (byte) (color.getAlpha() * alphaMult));
    }

    // this whole thing is horrific, it works, sort of.
    // The drawn pips aren't correct, they slant and my trig knowledge is failing me.
    // I'm pretty sure the correct implementation is half as many lines
    public static void drawAimingReticle(Vector2f start, Vector2f end, float distance, float angle, CombatEngineAPI engine, Color color) {
        if (engine == null || engine.getCombatUI() == null) {
            return;
        }

        if (!engine.isUIShowingHUD()) {
            return;
        }
        if (engine.getCombatUI().isShowingCommandUI()) {
            return;
        }

        if (start == null || end == null) {
            return;
        }

        // get the angle to draw our pips
        double angleAsRadians = Math.toRadians(angle+ 90);
        float cosFactor = (float) Math.cos(angleAsRadians );
        float sinFactor = (float) Math.sin(angleAsRadians);
//        return new Vector2f(location.x + (float)(distance * Math.cos(angleAsRadians)), location.y + (float)(distance * Math.sin(angleAsRadians)));

        ViewportAPI viewport = engine.getViewport();

        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        final int width = (int) (Display.getWidth() * Display.getPixelScaleFactor()), height = (int) (Display.getHeight() * Display.getPixelScaleFactor());
        GL11.glViewport(0, 0, width, height);

        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();
        GL11.glOrtho(viewport.getLLX(), viewport.getLLX() + viewport.getVisibleWidth(), viewport.getLLY(), viewport.getLLY() + viewport.getVisibleHeight(), -1, 1);

        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPushMatrix();
        GL11.glLoadIdentity();

        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glTranslatef(0.01f, 0.01f, 0);

        GL11.glLineWidth(3);

        glColor(color, .40f * (1f - Global.getCombatEngine().getCombatUI().getCommandUIOpacity()));

        int segments = (int)(distance / 125);
        float xRun = (end.x - start.x) / segments;
        float yRun = (end.y - start.y) / segments;

        float dotSize = 1.5f;
        float xDotSize = cosFactor * dotSize;
        float yDotSize = sinFactor * dotSize;

        float offsetFromCenter = 5;
        float xOffsetFromCenter = cosFactor * offsetFromCenter;
        float yOffsetFromCenter = sinFactor * offsetFromCenter;

        // start 1 segment in, don't draw on the ship
        float leftStartX = start.x + xRun + xOffsetFromCenter;
        float leftStartY = start.y + yRun + yOffsetFromCenter;
        float rightStartX = start.x + xRun - xOffsetFromCenter;
        float rightStartY = start.y + yRun - yOffsetFromCenter;
        for(int i=1; i<=segments; i++){

            // these don't look right, they are slightly slanty when rendered at an angle.
            GL11.glBegin(GL11.GL_LINE_LOOP);
            GL11.glVertex2f(leftStartX + xDotSize, leftStartY + yDotSize);
            GL11.glVertex2f(leftStartX - xDotSize, leftStartY - yDotSize);
            GL11.glEnd();

            GL11.glBegin(GL11.GL_LINE_LOOP);
            GL11.glVertex2f(rightStartX + xDotSize, rightStartY + yDotSize);
            GL11.glVertex2f(rightStartX - xDotSize, rightStartY - yDotSize);
            GL11.glEnd();

            leftStartX += xRun;
            leftStartY += yRun;
            rightStartX += xRun;
            rightStartY += yRun;
        }

        GL11.glDisable(GL11.GL_BLEND);

        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();

        GL11.glPopAttrib();
    }
}
