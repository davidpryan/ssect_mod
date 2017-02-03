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

    private static final float SEGMENT_LEN = 125;

    private static void glColor(Color color, float alphaMult) {
        GL11.glColor4ub((byte) color.getRed(), (byte) color.getGreen(), (byte) color.getBlue(), (byte) (color.getAlpha() * alphaMult));
    }

    public static void drawAimingReticle(Vector2f start, float distance, float angle, CombatEngineAPI engine, Color color) {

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

        // the line width should be a non-integral value to give better smoothing using the blend function. this value gives pleasantly plump pips.
        // http://stackoverflow.com/questions/3512456/how-to-draw-smooth-line-with-antialias
        // http://stackoverflow.com/a/3533721/787960
        GL11.glLineWidth(2.3f);

        glColor(color, .45f * (1f - Global.getCombatEngine().getCombatUI().getCommandUIOpacity()));

        // length of our line, enough to create a boxy-dot approximation
        float dotSize = 1.5f;

        // get the angle to draw our pips. 90 degrees is used to offset the aiming pips perpendicular to our aim angle (pip bracketing)
        double angleAsRadians = Math.toRadians(angle + 90);
        float cosFactor = (float) Math.cos(angleAsRadians );
        float sinFactor = (float) Math.sin(angleAsRadians);

        float offsetFromCenter = 5;
        float xOffsetFromCenter = cosFactor * offsetFromCenter;
        float yOffsetFromCenter = sinFactor * offsetFromCenter;

        int segments = (int)(distance / SEGMENT_LEN);

        // our line calculations use the normal aiming angle (without the 90 degree adjustment)
        angleAsRadians = Math.toRadians(angle);

        // heading vector for drawing our line segments
        float xIdent = (float) (Math.cos(angleAsRadians));
        float yIdent = (float) (Math.sin(angleAsRadians));

        // the origins of our aiming pip lines
        Vector2f leftStartOrig = new Vector2f(start.x + xOffsetFromCenter, start.y + yOffsetFromCenter);
        Vector2f rightStartOrig = new Vector2f(start.x - xOffsetFromCenter, start.y - yOffsetFromCenter);

        for(int i = 1; i < segments; i++) {
            // start and end of each pip, left-side. use the heading vector times the segment length as our offset from the origin
            Vector2f leftStart = Vector2f.add(leftStartOrig, new Vector2f(xIdent*SEGMENT_LEN*i, yIdent*SEGMENT_LEN*i), null);
            Vector2f leftEnd = Vector2f.add(leftStart, new Vector2f(xIdent*dotSize, yIdent*dotSize), null);

            // start and end of each pip, right-side. use the heading vector times the segment length as our offset from the origin
            Vector2f rightStart = Vector2f.add(rightStartOrig, new Vector2f(xIdent*SEGMENT_LEN*i, yIdent*SEGMENT_LEN*i), null);
            Vector2f rightEnd = Vector2f.add(rightStart, new Vector2f(xIdent*dotSize, yIdent*dotSize), null);

            GL11.glBegin(GL11.GL_LINE_LOOP);
            GL11.glVertex2f(leftStart.x, leftStart.y);
            GL11.glVertex2f(leftEnd.x, leftEnd.y);
            GL11.glEnd();

            GL11.glBegin(GL11.GL_LINE_LOOP);
            GL11.glVertex2f(rightStart.x, rightStart.y);
            GL11.glVertex2f(rightEnd.x, rightEnd.y);
            GL11.glEnd();
        }

        GL11.glDisable(GL11.GL_BLEND);

        GL11.glMatrixMode(GL11.GL_MODELVIEW);
        GL11.glPopMatrix();
        GL11.glMatrixMode(GL11.GL_PROJECTION);
        GL11.glPopMatrix();

        GL11.glPopAttrib();
    }
}
