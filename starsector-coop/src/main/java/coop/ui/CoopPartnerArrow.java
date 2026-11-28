package coop.ui;

import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.listeners.CampaignUIRenderingListener;
import com.fs.starfarer.api.combat.ViewportAPI;
import coop.util.CoopLog;
import org.lwjgl.opengl.GL11;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;

/**
 * Archon track: a small chevron at the edge of the campaign view pointing at the partner, with their
 * name and distance, whenever they are off screen or in another location.
 *
 * <ul>
 *   <li>Same location, off screen: the chevron sits where the line from the screen centre to the
 *   partner's fleet leaves the view, so it slides along the edge as either of you moves.</li>
 *   <li>Same location, on screen but further than the mirror's reliable sighting range: a small
 *   diamond on the partner's spot with the same label (the fleet itself may not be drawn).</li>
 *   <li>Another location: the chevron points the hyperspace direction from your position to theirs
 *   and the label names their system and the distance in light years.</li>
 *   <li>On screen and close: nothing. Vanilla already draws the partner's fleet and its name.</li>
 * </ul>
 *
 * <p>Drawn in the {@code belowUI} pass, so vanilla's own panels and buttons cover it rather than the
 * reverse, and hidden while a dialog, menu or core screen is open. Placement is pure
 * ({@link #edgePoint}, {@link #worldToUi}) and unit-tested; only {@link #render} touches GL. Like the
 * link HUD, the first throwable switches it off for the session after one log line.
 */
public final class CoopPartnerArrow implements CampaignUIRenderingListener {

    /** Clearances from the screen edges, in UI units: the vanilla top widgets and bottom bar. */
    static final float INSET_SIDE = 46f;
    static final float INSET_TOP = 118f;
    static final float INSET_BOTTOM = 150f;

    /**
     * On screen beyond this distance (campaign units), the partner gets the diamond marker: the
     * engine caps how far a fleet can be seen at 5,000 su in a system and 2,000 su in hyperspace
     * ({@code CoopPresenceIndicator}), so past these the mirror may not be drawn at all.
     */
    static final float SIGHTED_LIMIT = 4_500f;
    static final float SIGHTED_LIMIT_HYPERSPACE = 1_800f;

    /** Chevron size in UI units. */
    static final float CHEVRON_LENGTH = 18f;
    static final float CHEVRON_HALF_WIDTH = 10f;
    static final float CHEVRON_NOTCH = 7f;

    static final Color ARROW_COLOR = new Color(120, 200, 255);
    static final Color BATTLE_COLOR = new Color(255, 170, 90);
    private static final Color SHADOW_COLOR = new Color(0, 0, 0, 150);

    private CoopBitmapFont font;
    private String separator = CoopHudState.SEPARATOR_PIPE;
    private boolean fontLoadAttempted;
    private boolean disabled;

    private CoopPartnerArrow() {
    }

    /** Registers a fresh arrow on {@code sector}, replacing any previous one. Transient. */
    public static void install(SectorAPI sector) {
        if (sector == null) {
            return;
        }
        try {
            sector.getListenerManager().removeListenerOfClass(CoopPartnerArrow.class);
            sector.getListenerManager().addListener(new CoopPartnerArrow(), true);
        } catch (Throwable ex) {
            CoopLog.warn(CoopPartnerArrow.class, "Coop partner arrow could not be installed; continuing without it", ex);
        }
    }

    // ---- pure placement ----------------------------------------------------------------------------

    /** A drawn marker: where (UI units), which way it points, and whether it is the edge chevron. */
    record Placement(float x, float y, float angleDegrees, boolean edge) {
    }

    /**
     * World to UI coordinates through the campaign viewport: the visible world rectangle
     * ({@code llx, lly, visibleWidth, visibleHeight}) maps onto the whole screen.
     */
    static float[] worldToUi(float worldX, float worldY, float llx, float lly, float visibleWidth,
                             float visibleHeight, float screenWidth, float screenHeight) {
        if (visibleWidth <= 0f || visibleHeight <= 0f) {
            return null;
        }
        return new float[]{(worldX - llx) / visibleWidth * screenWidth,
                (worldY - lly) / visibleHeight * screenHeight};
    }

    /** Whether a UI point is inside the inset area, where the partner is plainly on screen. */
    static boolean insideInset(float x, float y, float screenWidth, float screenHeight) {
        return x >= INSET_SIDE && x <= screenWidth - INSET_SIDE
                && y >= INSET_BOTTOM && y <= screenHeight - INSET_TOP;
    }

    /**
     * Where a ray from the inset area's centre at {@code angleDegrees} (Starsector convention) leaves
     * the inset rectangle. The chevron is drawn there, pointing along the ray.
     */
    static Placement edgePoint(float angleDegrees, float screenWidth, float screenHeight) {
        float left = INSET_SIDE;
        float right = Math.max(left + 1f, screenWidth - INSET_SIDE);
        float bottom = INSET_BOTTOM;
        float top = Math.max(bottom + 1f, screenHeight - INSET_TOP);
        float cx = (left + right) / 2f;
        float cy = (bottom + top) / 2f;
        double radians = Math.toRadians(angleDegrees);
        double dx = Math.cos(radians);
        double dy = Math.sin(radians);
        double tx = Math.abs(dx) < 1e-6 ? Double.MAX_VALUE : ((dx > 0 ? right : left) - cx) / dx;
        double ty = Math.abs(dy) < 1e-6 ? Double.MAX_VALUE : ((dy > 0 ? top : bottom) - cy) / dy;
        double t = Math.min(tx, ty);
        return new Placement((float) (cx + dx * t), (float) (cy + dy * t), angleDegrees, true);
    }

    /**
     * The marker for one frame, or null for none.
     *
     * @param status       the newest partner reading
     * @param partnerUi    the partner's position in UI units (same location only), or null
     * @param screenWidth  UI-unit screen width
     * @param screenHeight UI-unit screen height
     */
    static Placement place(CoopPartnerStatus status, float[] partnerUi, float screenWidth, float screenHeight) {
        if (status == null || !status.located() || status.beside()) {
            return null;
        }
        if (!status.sameLocation()) {
            return edgePoint(status.bearingDegrees(), screenWidth, screenHeight);
        }
        if (partnerUi == null) {
            return null;
        }
        float x = partnerUi[0];
        float y = partnerUi[1];
        if (insideInset(x, y, screenWidth, screenHeight)) {
            float limit = status.inHyperspace() ? SIGHTED_LIMIT_HYPERSPACE : SIGHTED_LIMIT;
            return status.distance() > limit ? new Placement(x, y, 0f, false) : null;
        }
        float cx = (INSET_SIDE + screenWidth - INSET_SIDE) / 2f;
        float cy = (INSET_BOTTOM + screenHeight - INSET_TOP) / 2f;
        float angle = CoopPartnerStatus.bearing(cx, cy, x, y);
        return edgePoint(angle, screenWidth, screenHeight);
    }

    /**
     * The label's top-left (UI units, as {@link CoopBitmapFont#draw} takes it): set back from the
     * chevron towards the screen centre and kept on screen.
     */
    static float[] labelAnchor(Placement placement, float labelWidth, float lineHeight,
                               float screenWidth, float screenHeight) {
        double radians = Math.toRadians(placement.angleDegrees());
        float back = placement.edge() ? CHEVRON_LENGTH + 10f : 0f;
        float bx = placement.x() - (float) Math.cos(radians) * back;
        float by = placement.y() - (float) Math.sin(radians) * back;
        float x = bx - labelWidth / 2f;
        // Under the marker, unless that runs off the bottom; then over it.
        float y = by - 8f;
        if (y - lineHeight < 4f) {
            y = by + 8f + lineHeight;
        }
        x = Math.max(4f, Math.min(x, screenWidth - labelWidth - 4f));
        y = Math.max(lineHeight + 4f, Math.min(y, screenHeight - 4f));
        return new float[]{x, y};
    }

    // ---- listener ----------------------------------------------------------------------------------

    @Override
    public void renderInUICoordsBelowUI(ViewportAPI viewport) {
        if (disabled) {
            return;
        }
        try {
            render();
        } catch (Throwable ex) {
            disabled = true;
            CoopLog.warn(CoopPartnerArrow.class, "Coop partner arrow failed and is now off for this session", ex);
        }
    }

    @Override
    public void renderInUICoordsAboveUIBelowTooltips(ViewportAPI viewport) {
        // Nothing here: vanilla's panels belong over the arrow.
    }

    @Override
    public void renderInUICoordsAboveUIAndTooltips(ViewportAPI viewport) {
        // Nothing here.
    }

    private void render() {
        if (!CoopPartnerWatch.toggles().arrow()) {
            return;
        }
        CoopPartnerStatus status = CoopPartnerWatch.current();
        if (status == null || !status.located() || status.beside()) {
            return;
        }
        if (Global.getCurrentState() != GameState.CAMPAIGN) {
            return;
        }
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            return;
        }
        CampaignUIAPI ui = sector.getCampaignUI();
        if (ui == null || ui.isHideUI() || ui.isShowingDialog() || ui.isShowingMenu()
                || ui.getCurrentCoreTab() != null) {
            return;
        }
        float screenWidth = Global.getSettings().getScreenWidth();
        float screenHeight = Global.getSettings().getScreenHeight();
        float[] partnerUi = null;
        if (status.sameLocation()) {
            CampaignFleetAPI partner = CoopPartnerWatch.currentFleet();
            ViewportAPI view = sector.getViewport();
            Vector2f at = partner == null ? null : partner.getLocation();
            if (view == null || at == null) {
                return;
            }
            partnerUi = worldToUi(at.x, at.y, view.getLLX(), view.getLLY(), view.getVisibleWidth(),
                    view.getVisibleHeight(), screenWidth, screenHeight);
        }
        Placement placement = place(status, partnerUi, screenWidth, screenHeight);
        if (placement == null) {
            return;
        }
        Color color = status.activity() == CoopPartnerStatus.Activity.IN_BATTLE ? BATTLE_COLOR : ARROW_COLOR;
        if (placement.edge()) {
            drawChevron(placement, color);
        } else {
            drawDiamond(placement, color);
        }
        if (ensureFont()) {
            String label = status.arrowLabel(separator);
            float width = font.width(label);
            float[] anchor = labelAnchor(placement, width, font.lineHeight(), screenWidth, screenHeight);
            font.draw(label, anchor[0] + 1f, anchor[1] - 1f, SHADOW_COLOR);
            font.draw(label, anchor[0], anchor[1], color);
        }
    }

    private static void drawChevron(Placement p, Color color) {
        double radians = Math.toRadians(p.angleDegrees());
        float cos = (float) Math.cos(radians);
        float sin = (float) Math.sin(radians);
        // In the chevron's own frame the tip is at the origin, pointing along +x.
        float[][] local = {
                {0f, 0f},
                {-CHEVRON_LENGTH, CHEVRON_HALF_WIDTH},
                {-CHEVRON_LENGTH + CHEVRON_NOTCH, 0f},
                {-CHEVRON_LENGTH, -CHEVRON_HALF_WIDTH}};
        float[][] pts = new float[local.length][2];
        for (int i = 0; i < local.length; i++) {
            pts[i][0] = p.x() + local[i][0] * cos - local[i][1] * sin;
            pts[i][1] = p.y() + local[i][0] * sin + local[i][1] * cos;
        }
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            triangles(pts, 1.5f, -1.5f, SHADOW_COLOR, 1f);
            triangles(pts, 0f, 0f, color, 0.9f);
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** The chevron as two triangles meeting at the notch, offset by (dx, dy). */
    private static void triangles(float[][] pts, float dx, float dy, Color color, float alpha) {
        GL11.glColor4f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f,
                color.getAlpha() / 255f * alpha);
        GL11.glBegin(GL11.GL_TRIANGLES);
        GL11.glVertex2f(pts[0][0] + dx, pts[0][1] + dy);
        GL11.glVertex2f(pts[1][0] + dx, pts[1][1] + dy);
        GL11.glVertex2f(pts[2][0] + dx, pts[2][1] + dy);
        GL11.glVertex2f(pts[0][0] + dx, pts[0][1] + dy);
        GL11.glVertex2f(pts[2][0] + dx, pts[2][1] + dy);
        GL11.glVertex2f(pts[3][0] + dx, pts[3][1] + dy);
        GL11.glEnd();
    }

    private static void drawDiamond(Placement p, Color color) {
        float r = 7f;
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_COLOR_BUFFER_BIT
                | GL11.GL_LINE_BIT);
        try {
            GL11.glDisable(GL11.GL_TEXTURE_2D);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glLineWidth(2f);
            GL11.glColor4f(color.getRed() / 255f, color.getGreen() / 255f, color.getBlue() / 255f, 0.9f);
            GL11.glBegin(GL11.GL_LINE_LOOP);
            GL11.glVertex2f(p.x(), p.y() + r);
            GL11.glVertex2f(p.x() + r, p.y());
            GL11.glVertex2f(p.x(), p.y() - r);
            GL11.glVertex2f(p.x() - r, p.y());
            GL11.glEnd();
        } finally {
            GL11.glPopAttrib();
        }
    }

    /** Loads the HUD font once; a failed load leaves the chevron without a label. */
    private boolean ensureFont() {
        if (font != null) {
            return true;
        }
        if (fontLoadAttempted) {
            return false;
        }
        fontLoadAttempted = true;
        try {
            CoopBitmapFont loaded = CoopBitmapFont.load(CoopLinkHud.FONT_PATH);
            separator = loaded.hasGlyph(CoopHudState.SEPARATOR_DOT_CODE_POINT)
                    ? CoopHudState.SEPARATOR_DOT
                    : CoopHudState.SEPARATOR_PIPE;
            font = loaded;
            return true;
        } catch (Throwable ex) {
            CoopLog.warn(CoopPartnerArrow.class, "Coop partner arrow could not load its font; drawing it unlabelled", ex);
            return false;
        }
    }
}
