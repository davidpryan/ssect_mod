package coop.joint;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.graphics.SpriteAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import coop.ui.CoopBitmapFont;
import coop.util.CoopLog;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

import java.awt.Color;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The partner's battle view: draws the battle running on the other player's machine from the
 * {@link JointViewFrame}s it streams, with the game's own ship, weapon, missile and background
 * sprites, centred on the ship the partner flies. The partner's keys and mouse fly that ship
 * (Cooperative Combat's player 2 on the fighting machine) through {@link JointViewSession}.
 *
 * <p>Esc closes the view, Tab switches to the tactical map, the mouse wheel zooms. Everything
 * else is the flying keys ({@link JointPilotKeys}). Drawing is plain GL11 plus {@link SpriteAPI},
 * in world units under one matrix.
 */
public class JointBattleViewPanel implements CustomUIPanelPlugin {

    static final float MIN_ZOOM = 0.5f;
    static final float MAX_ZOOM = 5f;
    static final float DEFAULT_ZOOM = 1.6f;
    private static final long HELP_MILLIS = 15_000L;
    private static final String FONT_PATH = "graphics/fonts/insignia15LTaa.fnt";

    private static final Color FRIEND = new Color(90, 255, 140);
    private static final Color PARTNER = new Color(90, 220, 255);
    private static final Color ENEMY = new Color(255, 90, 80);
    private static final Color NEUTRAL = new Color(200, 200, 200);
    private static final Color TEXT = new Color(200, 230, 255);
    private static final Color DIM = new Color(140, 160, 180);
    private static final Color WARN = new Color(255, 190, 90);

    private final JointViewSession session;
    private final JointViewSprites sprites = new JointViewSprites();
    private final long openedAt;
    private PositionAPI position;
    private float zoom = DEFAULT_ZOOM;
    private float mouseX = Float.NaN;
    private float mouseY = Float.NaN;
    private float camX;
    private float camY;
    private JointViewModel.Scene scene;
    private Runnable onEscape;
    private Runnable onTab;
    private String noShipHint;
    private CoopBitmapFont font;
    private boolean fontTried;
    private int drawFailures;

    public JointBattleViewPanel(JointViewSession session) {
        this.session = session;
        this.openedAt = System.currentTimeMillis();
    }

    public void setOnEscape(Runnable onEscape) {
        this.onEscape = onEscape;
    }

    public void setOnTab(Runnable onTab) {
        this.onTab = onTab;
    }

    /** The line shown while the player flies nothing; null for the default (take a ship with a key). */
    public void setNoShipHint(String noShipHint) {
        this.noShipHint = noShipHint == null || noShipHint.isBlank() ? null : noShipHint;
    }

    public JointViewSession session() {
        return session;
    }

    /** World units per UI unit at the current zoom (the zoom is per screen pixel). */
    private float worldPerUi() {
        return zoom * screenScaleMult();
    }

    @Override
    public void positionChanged(PositionAPI position) {
        this.position = position;
    }

    @Override
    public void advance(float amount) {
        float[] aim = null;
        if (position != null && Float.isFinite(mouseX) && inside(mouseX, mouseY)) {
            aim = toWorld(mouseX, mouseY);
        }
        session.tick(aim, windowActive());
        scene = session.model().scene(System.currentTimeMillis());
        if (scene != null) {
            JointViewModel.ShownShip follow = scene.pilotShip() != null ? scene.pilotShip() : scene.fighterShip();
            if (follow != null) {
                camX = follow.state().x();
                camY = follow.state().y();
            }
        }
    }

    // ---- input -----------------------------------------------------------------------------------

    @Override
    public void processInput(List<InputEventAPI> events) {
        if (position == null || events == null) {
            return;
        }
        for (InputEventAPI e : events) {
            if (e.isConsumed()) {
                continue;
            }
            if (e.isMouseEvent()) {
                mouseX = e.getX();
                mouseY = e.getY();
                if (e.isMouseScrollEvent()) {
                    float factor = e.getEventValue() > 0 ? 1f / 1.15f : 1.15f;
                    zoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom * factor));
                }
                if (inside(mouseX, mouseY)) {
                    e.consume(); // clicks fly the ship; they must not reach the dialog behind
                }
                continue;
            }
            if (e.isKeyDownEvent()) {
                int key = e.getEventValue();
                if (key == Keyboard.KEY_ESCAPE && onEscape != null) {
                    onEscape.run();
                } else if (key == Keyboard.KEY_TAB && onTab != null) {
                    onTab.run();
                }
                e.consume();
            } else if (e.isKeyUpEvent() || e.isKeyboardEvent()) {
                e.consume();
            }
        }
    }

    @Override
    public void buttonPressed(Object buttonId) {
    }

    private boolean inside(float x, float y) {
        return position != null && x >= position.getX() && y >= position.getY()
                && x <= position.getX() + position.getWidth() && y <= position.getY() + position.getHeight();
    }

    private float[] toWorld(float uiX, float uiY) {
        float cx = position.getX() + position.getWidth() / 2f;
        float cy = position.getY() + position.getHeight() / 2f;
        return new float[]{camX + (uiX - cx) * worldPerUi(), camY + (uiY - cy) * worldPerUi()};
    }

    // ---- drawing ---------------------------------------------------------------------------------

    @Override
    public void renderBelow(float alphaMult) {
        if (position == null) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        Color bg = scene != null && scene.background() != null ? new Color(scene.background().color(), true) : null;
        if (bg != null) {
            GL11.glColor4f(bg.getRed() / 255f * 0.35f, bg.getGreen() / 255f * 0.35f, bg.getBlue() / 255f * 0.35f,
                    alphaMult);
        } else {
            GL11.glColor4f(0.01f, 0.015f, 0.03f, alphaMult);
        }
        rect(position.getX(), position.getY(), position.getWidth(), position.getHeight(), true);
        GL11.glPopAttrib();
    }

    @Override
    public void render(float alphaMult) {
        if (position == null) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glPushMatrix();
        try {
            GL11.glEnable(GL11.GL_SCISSOR_TEST);
            int[] clip = JointTacticalMapPanel.scissorBox(position.getX(), position.getY(), position.getWidth(),
                    position.getHeight(), screenScaleMult());
            GL11.glScissor(clip[0], clip[1], clip[2], clip[3]);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            if (scene != null) {
                drawBackground(alphaMult);
                float wpu = worldPerUi();
                GL11.glTranslatef(position.getX() + position.getWidth() / 2f,
                        position.getY() + position.getHeight() / 2f, 0f);
                GL11.glScalef(1f / wpu, 1f / wpu, 1f);
                GL11.glTranslatef(-camX, -camY, 0f);
                drawWorld(scene, alphaMult);
                GL11.glPopMatrix();
                GL11.glPushMatrix();
            }
            drawHud(alphaMult);
        } catch (RuntimeException | LinkageError ex) {
            if (drawFailures++ < 5) {
                CoopLog.warn(JointBattleViewPanel.class, "Coop battle view could not draw a frame", ex);
            }
        } finally {
            GL11.glPopMatrix();
            GL11.glPopAttrib();
        }
    }

    /** The battle's backdrop, drifting slowly with the camera like the game's own. */
    private void drawBackground(float alphaMult) {
        if (scene.background() == null) {
            return;
        }
        SpriteAPI bg = sprites.get(scene.background().sprite());
        if (bg == null) {
            return;
        }
        float w = position.getWidth();
        float h = position.getHeight();
        float size = Math.max(w, h) * 1.4f;
        float shiftX = clamp(-camX * 0.02f, -size * 0.12f, size * 0.12f);
        float shiftY = clamp(-camY * 0.02f, -size * 0.12f, size * 0.12f);
        bg.setSize(size, size * (bg.getHeight() > 0f ? bg.getHeight() / Math.max(1f, bg.getWidth()) : 1f));
        bg.setAngle(0f);
        bg.setColor(Color.WHITE);
        bg.setAlphaMult(alphaMult);
        bg.setNormalBlend();
        bg.renderAtCenter(position.getX() + w / 2f + shiftX, position.getY() + h / 2f + shiftY);
    }

    private void drawWorld(JointViewModel.Scene s, float alphaMult) {
        drawDust(alphaMult);
        for (JointTacticalSnapshot.Objective o : s.objectives()) {
            untextured();
            color(o.owner() == 0 ? FRIEND : o.owner() == 1 ? ENEMY : NEUTRAL, 0.7f * alphaMult);
            GL11.glLineWidth(2f);
            diamond(o.x(), o.y(), 90f);
        }
        for (JointViewFrame.Rock r : s.rocks()) {
            untextured();
            GL11.glColor4f(0.35f, 0.32f, 0.3f, 0.95f * alphaMult);
            polygon(r.x(), r.y(), r.radius(), 7, r.facing(), true);
        }
        List<JointViewModel.ShownShip> ordered = new ArrayList<>(s.ships());
        ordered.sort(Comparator.comparingInt((JointViewModel.ShownShip sh) -> sh.state().has('h') ? 0 : 1)
                .thenComparingInt(sh -> sh.def() != null && sh.def().has('c') ? 1 : 0)
                .thenComparingInt(sh -> sh.def() == null ? 0 : -sh.def().hullSize()));
        for (JointViewModel.ShownShip ship : ordered) {
            drawShip(ship, alphaMult);
        }
        for (JointViewModel.ShownShip ship : ordered) {
            drawShield(ship, alphaMult);
        }
        for (JointViewModel.ShownShot shot : s.shots()) {
            drawShot(shot, alphaMult);
        }
        for (JointViewFrame.Beam b : s.beams()) {
            drawBeam(b, alphaMult);
        }
        for (JointViewModel.ShownBlast x : s.blasts()) {
            untextured();
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
            Color c = new Color(x.color(), true);
            float fade = (1f - x.age());
            GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, 0.8f * fade * alphaMult);
            polygon(x.x(), x.y(), x.radius() * (0.5f + 0.9f * x.age()), 24, 0f, true);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        }
        drawMarkers(s, alphaMult);
    }

    /** Faint fixed points every few hundred units, so motion reads even in empty space. */
    private void drawDust(float alphaMult) {
        float wpu = worldPerUi();
        float halfW = position.getWidth() / 2f * wpu;
        float halfH = position.getHeight() / 2f * wpu;
        float step = 400f;
        if (halfW * 2f / step > 120f) {
            return;
        }
        untextured();
        GL11.glPointSize(2f);
        GL11.glColor4f(0.6f, 0.7f, 0.9f, 0.18f * alphaMult);
        GL11.glBegin(GL11.GL_POINTS);
        for (float x = (float) Math.floor((camX - halfW) / step) * step; x <= camX + halfW; x += step) {
            for (float y = (float) Math.floor((camY - halfH) / step) * step; y <= camY + halfH; y += step) {
                GL11.glVertex2f(x, y);
            }
        }
        GL11.glEnd();
    }

    private void drawShip(JointViewModel.ShownShip ship, float alphaMult) {
        JointViewFrame.ShipDef def = ship.def();
        JointViewFrame.Ship st = ship.state();
        float alpha = Math.max(0.15f, st.alpha() / 100f) * alphaMult;
        boolean hulk = st.has('h');
        SpriteAPI hull = def == null ? null : sprites.get(def.sprite());
        if (hull == null) {
            untextured();
            color(def == null ? NEUTRAL : sideColor(def), alpha);
            float r = def == null ? 30f : Math.max(12f, Math.max(def.width(), def.height()) / 2f);
            triangle(st.x(), st.y(), r, st.facing());
            return;
        }
        if (!hulk) {
            drawEngines(ship, alpha);
            drawWeapons(ship, true, alpha);
        }
        hull.setSize(def.width() > 0f ? def.width() : hull.getWidth(), def.height() > 0f ? def.height() : hull.getHeight());
        if (def.centerX() > 0f || def.centerY() > 0f) {
            hull.setCenter(def.centerX(), def.centerY());
        }
        hull.setAngle(st.facing() - 90f);
        hull.setColor(hulk ? new Color(110, 105, 100) : Color.WHITE);
        hull.setAlphaMult(alpha);
        hull.setNormalBlend();
        hull.renderAtCenter(st.x(), st.y());
        if (!hulk) {
            drawWeapons(ship, false, alpha);
            if (st.has('o') || st.has('v')) {
                untextured();
                color(st.has('o') ? new Color(255, 120, 255) : new Color(255, 255, 255), 0.35f * alpha);
                GL11.glLineWidth(2f);
                polygon(st.x(), st.y(), Math.max(def.width(), def.height()) * 0.55f, 20, 0f, false);
            }
        }
    }

    private void drawWeapons(JointViewModel.ShownShip ship, boolean hardpoints, float alpha) {
        JointViewFrame.Ship st = ship.state();
        double a = Math.toRadians(st.facing());
        float c = (float) Math.cos(a);
        float s = (float) Math.sin(a);
        for (JointViewFrame.WeaponDef w : ship.weapons()) {
            if (w.hardpoint() != hardpoints) {
                continue;
            }
            float wx = st.x() + w.x() * c - w.y() * s;
            float wy = st.y() + w.x() * s + w.y() * c;
            float angle = ship.weaponAngle(w.index()) - 90f;
            JointViewSprites.Barrel barrel = sprites.barrel(w.weaponId());
            String barrelName = hardpoints ? barrel.hardpoint() : barrel.turret();
            weaponSprite(w.under(), w, wx, wy, angle, alpha);
            if (barrel.below()) {
                weaponSprite(barrelName, w, wx, wy, angle, alpha);
                weaponSprite(w.sprite(), w, wx, wy, angle, alpha);
            } else {
                weaponSprite(w.sprite(), w, wx, wy, angle, alpha);
                weaponSprite(barrelName, w, wx, wy, angle, alpha);
            }
        }
    }

    private void weaponSprite(String name, JointViewFrame.WeaponDef w, float x, float y, float angle, float alpha) {
        SpriteAPI sprite = sprites.get(name);
        if (sprite == null) {
            return;
        }
        if (w.centerX() > 0f || w.centerY() > 0f) {
            sprite.setCenter(w.centerX(), w.centerY());
        }
        sprite.setAngle(angle);
        sprite.setColor(Color.WHITE);
        sprite.setAlphaMult(alpha);
        sprite.setNormalBlend();
        sprite.renderAtCenter(x, y);
    }

    private void drawEngines(JointViewModel.ShownShip ship, float alpha) {
        JointViewFrame.Ship st = ship.state();
        boolean lit = st.has('e');
        boolean back = st.has('b');
        if (st.has('x') || (!lit && !back) || ship.engines().isEmpty()) {
            return;
        }
        double a = Math.toRadians(st.facing());
        float c = (float) Math.cos(a);
        float s = (float) Math.sin(a);
        untextured();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        for (JointViewFrame.EngineDef e : ship.engines()) {
            float ex = st.x() + e.x() * c - e.y() * s;
            float ey = st.y() + e.x() * s + e.y() * c;
            double dir = Math.toRadians(st.facing() + e.angle());
            float dx = (float) Math.cos(dir);
            float dy = (float) Math.sin(dir);
            float len = Math.max(8f, e.length()) * (lit ? 1f : 0.45f);
            float half = Math.max(2f, e.width()) / 2f;
            Color col = new Color(e.color(), true);
            GL11.glBegin(GL11.GL_TRIANGLES);
            GL11.glColor4f(col.getRed() / 255f, col.getGreen() / 255f, col.getBlue() / 255f, 0.85f * alpha);
            GL11.glVertex2f(ex - dy * half, ey + dx * half);
            GL11.glVertex2f(ex + dy * half, ey - dx * half);
            GL11.glColor4f(col.getRed() / 255f, col.getGreen() / 255f, col.getBlue() / 255f, 0f);
            GL11.glVertex2f(ex + dx * len, ey + dy * len);
            GL11.glEnd();
        }
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void drawShield(JointViewModel.ShownShip ship, float alphaMult) {
        JointViewFrame.ShipDef def = ship.def();
        JointViewFrame.Ship st = ship.state();
        if (def == null || st.shieldArc() <= 0f || def.shieldRadius() <= 0f || st.has('h')) {
            return;
        }
        double a = Math.toRadians(st.facing());
        float c = (float) Math.cos(a);
        float s = (float) Math.sin(a);
        float sx = st.x() + def.shieldX() * c - def.shieldY() * s;
        float sy = st.y() + def.shieldX() * s + def.shieldY() * c;
        float r = def.shieldRadius();
        float arc = Math.min(360f, st.shieldArc());
        float start = st.shieldFacing() - arc / 2f;
        int segments = Math.max(6, Math.round(arc / 6f));
        Color inner = new Color(def.innerColor(), true);
        Color ring = new Color(def.ringColor(), true);
        untextured();
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(inner.getRed() / 255f, inner.getGreen() / 255f, inner.getBlue() / 255f,
                inner.getAlpha() / 255f * 0.6f * alphaMult);
        GL11.glVertex2f(sx, sy);
        for (int i = 0; i <= segments; i++) {
            double t = Math.toRadians(start + arc * i / segments);
            GL11.glVertex2f(sx + (float) Math.cos(t) * r, sy + (float) Math.sin(t) * r);
        }
        GL11.glEnd();
        GL11.glLineWidth(2f);
        GL11.glBegin(GL11.GL_LINE_STRIP);
        GL11.glColor4f(ring.getRed() / 255f, ring.getGreen() / 255f, ring.getBlue() / 255f, 0.9f * alphaMult);
        for (int i = 0; i <= segments; i++) {
            double t = Math.toRadians(start + arc * i / segments);
            GL11.glVertex2f(sx + (float) Math.cos(t) * r, sy + (float) Math.sin(t) * r);
        }
        GL11.glEnd();
    }

    private void drawShot(JointViewModel.ShownShot shot, float alphaMult) {
        JointViewFrame.ShotDef def = shot.def();
        float alpha = Math.max(0.1f, shot.alpha() / 100f) * alphaMult;
        double a = Math.toRadians(shot.facing());
        float dx = (float) Math.cos(a);
        float dy = (float) Math.sin(a);
        if (def.kind() == 'm' || def.kind() == 's') {
            SpriteAPI sprite = sprites.get(def.sprite());
            if (sprite != null) {
                float len = def.length() > 0f ? def.length() : sprite.getHeight();
                float wid = def.width() > 0f ? def.width() : sprite.getWidth();
                sprite.setSize(wid, len);
                if (def.centerX() > 0f || def.centerY() > 0f) {
                    sprite.setCenter(def.centerX(), def.centerY());
                }
                sprite.setAngle(shot.facing() - 90f);
                sprite.setColor(Color.WHITE);
                sprite.setAlphaMult(alpha);
                if (def.kind() == 's') {
                    sprite.setAdditiveBlend();
                    sprite.renderAtCenter(shot.x() - dx * len / 2f, shot.y() - dy * len / 2f);
                } else {
                    sprite.setNormalBlend();
                    sprite.renderAtCenter(shot.x(), shot.y());
                    Color glow = new Color(def.core(), true);
                    untextured();
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
                    GL11.glColor4f(glow.getRed() / 255f, glow.getGreen() / 255f, glow.getBlue() / 255f, 0.6f * alpha);
                    polygon(shot.x() - dx * len * 0.5f, shot.y() - dy * len * 0.5f, Math.max(4f, wid * 0.6f), 8, 0f, true);
                    GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
                }
                return;
            }
        }
        float len = Math.max(6f, def.length());
        float wid = Math.max(2f, def.width());
        untextured();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        streak(shot.x(), shot.y(), shot.x() - dx * len, shot.y() - dy * len, wid, new Color(def.fringe(), true), alpha);
        streak(shot.x(), shot.y(), shot.x() - dx * len, shot.y() - dy * len, wid * 0.45f, new Color(def.core(), true),
                alpha);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private void drawBeam(JointViewFrame.Beam b, float alphaMult) {
        float alpha = Math.max(0.1f, b.brightness() / 100f) * alphaMult;
        untextured();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        streak(b.x1(), b.y1(), b.x2(), b.y2(), Math.max(2f, b.width()), new Color(b.fringe(), true), alpha);
        streak(b.x1(), b.y1(), b.x2(), b.y2(), Math.max(1f, b.width() * 0.4f), new Color(b.core(), true), alpha);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    /** Corner brackets: your target in red, the other player's ship in green, your fleet's in blue. */
    private void drawMarkers(JointViewModel.Scene s, float alphaMult) {
        int target = s.pilot() == null ? -1 : s.pilot().target();
        untextured();
        GL11.glLineWidth(2f);
        for (JointViewModel.ShownShip ship : s.ships()) {
            JointViewFrame.ShipDef def = ship.def();
            if (def == null || ship.state().has('h')) {
                continue;
            }
            int n = ship.state().n();
            float r = Math.max(20f, Math.max(def.width(), def.height()) * 0.6f);
            if (n == target) {
                color(ENEMY, 0.9f * alphaMult);
                brackets(ship.state().x(), ship.state().y(), r);
            } else if (n == s.header().fighter() && n != s.header().pilot()) {
                color(FRIEND, 0.6f * alphaMult);
                brackets(ship.state().x(), ship.state().y(), r);
            } else if (def.has('p') && !def.has('c') && n != s.header().pilot()) {
                color(PARTNER, 0.35f * alphaMult);
                brackets(ship.state().x(), ship.state().y(), r);
            }
        }
        if (Float.isFinite(mouseX) && inside(mouseX, mouseY)) {
            float[] w = toWorld(mouseX, mouseY);
            float r = 14f * worldPerUi();
            color(PARTNER, 0.8f * alphaMult);
            GL11.glLineWidth(1.5f);
            polygon(w[0], w[1], r, 20, 0f, false);
            GL11.glBegin(GL11.GL_LINES);
            GL11.glVertex2f(w[0] - r * 1.6f, w[1]);
            GL11.glVertex2f(w[0] - r * 0.5f, w[1]);
            GL11.glVertex2f(w[0] + r * 0.5f, w[1]);
            GL11.glVertex2f(w[0] + r * 1.6f, w[1]);
            GL11.glVertex2f(w[0], w[1] - r * 1.6f);
            GL11.glVertex2f(w[0], w[1] - r * 0.5f);
            GL11.glVertex2f(w[0], w[1] + r * 0.5f);
            GL11.glVertex2f(w[0], w[1] + r * 1.6f);
            GL11.glEnd();
        }
    }

    // ---- HUD -------------------------------------------------------------------------------------

    private void drawHud(float alphaMult) {
        CoopBitmapFont f = font();
        float x = position.getX();
        float y = position.getY();
        float w = position.getWidth();
        float h = position.getHeight();
        long now = System.currentTimeMillis();
        JointViewModel model = session.model();
        List<String> top = new ArrayList<>();
        if (scene == null) {
            top.add("Waiting for the battle picture...");
            if (now - openedAt > 4_000L) {
                top.add("Nothing yet. The other player's game needs this build of the mod, with joint command on.");
            }
        } else {
            JointViewModel.ShownShip me = scene.pilotShip();
            String who = me == null || me.def() == null ? "no ship yet"
                    : me.def().name().isEmpty() ? me.def().hullName() : me.def().name() + " (" + me.def().hullName() + ")";
            top.add("Flying: " + who + "   picture " + Math.round(1000.0 / Math.max(1.0, model.clock().intervalMillis()))
                    + "/s, " + model.clock().delayMillis() + " ms behind" + (scene.header().paused() ? "   PAUSED" : ""));
            if (scene.sinceFrameMillis() > 1_500L) {
                top.add("No picture for " + scene.sinceFrameMillis() / 1000L + " s: the link may be slow or the battle over.");
            }
            if (me == null) {
                top.add(noShipHint != null ? noShipHint
                        : "Press " + keyName("SELECT_SHIP") + " to take a ship (Cooperative Combat player 2 on the other game).");
            }
        }
        float ty = y + h - 8f;
        for (String line : top) {
            text(f, line, x + 12f, ty, line.startsWith("Flying") ? TEXT : WARN, alphaMult);
            ty -= 18f;
        }
        if (now - openedAt < HELP_MILLIS || scene == null) {
            String help = "Mouse aims, " + keyName("FIRE") + " fires, " + keyName("TOGGLE_SHIELD_OR_PHASE_CLOAK")
                    + " shield, " + keyName("ACCELERATE") + keyName("TURN_LEFT") + keyName("ACCELERATE_BACKWARDS")
                    + keyName("TURN_RIGHT") + " fly, " + keyName("STRAFE_LEFT") + "/" + keyName("STRAFE_RIGHT")
                    + " strafe, " + keyName("USE_SYSTEM") + " system, " + keyName("VENT_FLUX") + " vent, "
                    + keyName("SELECT_GROUP") + " next group, " + keyName("NEXT_TARGET") + " target, "
                    + keyName("SELECT_SHIP") + " next ship. Wheel zooms, " + (onTab != null ? "Tab map, " : "")
                    + "Esc closes.";
            text(f, help, x + 12f, y + 30f, DIM, alphaMult);
        }
        if (scene == null || scene.pilot() == null || scene.pilotShip() == null) {
            return;
        }
        JointViewFrame.Pilot p = scene.pilot();
        JointViewFrame.Ship st = scene.pilotShip().state();
        float bx = x + 16f;
        float by = y + 140f;
        bar(bx, by, 220f, 10f, st.hull() / 100f, -1f, FRIEND, alphaMult);
        text(f, "HULL " + st.hull() + "%", bx + 228f, by + 12f, TEXT, alphaMult);
        bar(bx, by - 18f, 220f, 10f, st.flux() / 100f, st.hard() / 100f, PARTNER, alphaMult);
        text(f, "FLUX " + st.flux() + "%" + (st.has('o') ? "  OVERLOADED" : st.has('v') ? "  VENTING" : ""),
                bx + 228f, by - 6f, st.has('o') ? WARN : TEXT, alphaMult);
        String sys = p.system().isEmpty() ? "" : p.system() + ": " + switch (p.state()) {
            case 'a' -> "active";
            case 'c' -> String.format(Locale.ROOT, "%.1f s", p.cooldownTenths() / 10f);
            case 'o' -> "no charges";
            case 'r' -> "ready";
            default -> "";
        } + (p.maxAmmo() > 0 ? "  (" + p.ammo() + "/" + p.maxAmmo() + ")" : "");
        text(f, "CR " + p.cr() + "%   " + p.speed() + " su/s   " + sys, bx, by - 30f, TEXT, alphaMult);
        if (p.group() >= 0 && p.group() < p.groups().size()) {
            JointViewFrame.Group g = p.groups().get(p.group());
            StringBuilder line = new StringBuilder("Group " + (p.group() + 1) + " of " + p.groups().size()
                    + (g.autofire() ? " (autofire)" : "") + ":");
            for (JointViewFrame.Gun gun : p.guns()) {
                line.append("  ").append(weaponName(scene.pilotShip(), gun.index()));
                if (gun.disabled()) {
                    line.append(" (out)");
                } else if (gun.maxAmmo() > 0) {
                    line.append(' ').append(gun.ammo()).append('/').append(gun.maxAmmo());
                }
                if (!gun.disabled() && gun.cooldown() > 0) {
                    line.append(" ..");
                }
            }
            text(f, line.toString(), bx, by - 48f, TEXT, alphaMult);
        }
        if (p.target() >= 0) {
            for (JointViewModel.ShownShip t : scene.ships()) {
                if (t.state().n() == p.target() && t.def() != null) {
                    String name = t.def().name().isEmpty() ? t.def().hullName() : t.def().name();
                    float rx = x + w - 260f;
                    text(f, "Target: " + name + " (" + t.def().hullName() + ")", rx, by + 12f, ENEMY, alphaMult);
                    bar(rx, by - 6f, 220f, 8f, t.state().hull() / 100f, -1f, ENEMY, alphaMult);
                    bar(rx, by - 20f, 220f, 8f, t.state().flux() / 100f, t.state().hard() / 100f, PARTNER, alphaMult);
                }
            }
        }
    }

    private String weaponName(JointViewModel.ShownShip ship, int index) {
        for (JointViewFrame.WeaponDef w : ship.weapons()) {
            if (w.index() == index) {
                try {
                    var spec = Global.getSettings().getWeaponSpec(w.weaponId());
                    if (spec != null && spec.getWeaponName() != null) {
                        return spec.getWeaponName();
                    }
                } catch (Throwable ex) {
                    return w.weaponId();
                }
                return w.weaponId();
            }
        }
        return "?";
    }

    private String keyName(String action) {
        List<Integer> keys = session.keys().keysFor(action);
        return keys == null || keys.isEmpty() ? "?" : JointPilotKeys.keyName(keys.get(0));
    }

    private CoopBitmapFont font() {
        if (!fontTried) {
            fontTried = true;
            try {
                font = CoopBitmapFont.load(FONT_PATH);
            } catch (Throwable ex) {
                font = null;
                CoopLog.warn(JointBattleViewPanel.class, "Coop battle view has no font; the HUD will be bars only", ex);
            }
        }
        return font;
    }

    private static void text(CoopBitmapFont f, String text, float x, float y, Color c, float alphaMult) {
        if (f == null) {
            return;
        }
        f.draw(text, x, y, new Color(c.getRed(), c.getGreen(), c.getBlue(),
                Math.max(0, Math.min(255, Math.round(255 * alphaMult)))));
    }

    private static void bar(float x, float y, float w, float h, float level, float hardLevel, Color c, float alphaMult) {
        untextured();
        GL11.glColor4f(0f, 0f, 0f, 0.6f * alphaMult);
        rect(x, y, w, h, true);
        float l = clamp(level, 0f, 1f);
        color(c, 0.85f * alphaMult);
        rect(x, y, w * l, h, true);
        if (hardLevel > 0f) {
            GL11.glColor4f(1f, 1f, 1f, 0.5f * alphaMult);
            rect(x, y, w * clamp(hardLevel, 0f, 1f), h, true);
        }
        color(c, 0.6f * alphaMult);
        GL11.glLineWidth(1f);
        rect(x, y, w, h, false);
    }

    // ---- GL helpers ------------------------------------------------------------------------------

    private static Color sideColor(JointViewFrame.ShipDef def) {
        if (def.owner() == 1) {
            return ENEMY;
        }
        if (def.owner() == 0) {
            return def.has('p') ? PARTNER : FRIEND;
        }
        return NEUTRAL;
    }

    /** Plain coloured shapes with normal blending, whatever the last sprite left behind. */
    private static void untextured() {
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
    }

    private static void color(Color c, float alpha) {
        GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, alpha);
    }

    private static void streak(float x1, float y1, float x2, float y2, float width, Color c, float alpha) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 0.01f) {
            return;
        }
        float nx = -dy / len * width / 2f;
        float ny = dx / len * width / 2f;
        GL11.glBegin(GL11.GL_QUADS);
        GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, c.getAlpha() / 255f * alpha);
        GL11.glVertex2f(x1 + nx, y1 + ny);
        GL11.glVertex2f(x1 - nx, y1 - ny);
        GL11.glColor4f(c.getRed() / 255f, c.getGreen() / 255f, c.getBlue() / 255f, 0.15f * alpha);
        GL11.glVertex2f(x2 - nx, y2 - ny);
        GL11.glVertex2f(x2 + nx, y2 + ny);
        GL11.glEnd();
    }

    private static void rect(float x, float y, float w, float h, boolean filled) {
        GL11.glBegin(filled ? GL11.GL_QUADS : GL11.GL_LINE_LOOP);
        GL11.glVertex2f(x, y);
        GL11.glVertex2f(x + w, y);
        GL11.glVertex2f(x + w, y + h);
        GL11.glVertex2f(x, y + h);
        GL11.glEnd();
    }

    private static void diamond(float x, float y, float r) {
        GL11.glBegin(GL11.GL_LINE_LOOP);
        GL11.glVertex2f(x, y + r);
        GL11.glVertex2f(x + r, y);
        GL11.glVertex2f(x, y - r);
        GL11.glVertex2f(x - r, y);
        GL11.glEnd();
    }

    private static void polygon(float x, float y, float r, int sides, float rotationDeg, boolean filled) {
        GL11.glBegin(filled ? GL11.GL_TRIANGLE_FAN : GL11.GL_LINE_LOOP);
        if (filled) {
            GL11.glVertex2f(x, y);
        }
        for (int i = 0; i <= sides; i++) {
            double t = Math.toRadians(rotationDeg) + Math.PI * 2 * i / sides;
            GL11.glVertex2f(x + (float) Math.cos(t) * r, y + (float) Math.sin(t) * r);
        }
        GL11.glEnd();
    }

    private static void triangle(float x, float y, float r, float facingDeg) {
        double a = Math.toRadians(facingDeg);
        float cx = (float) Math.cos(a);
        float cy = (float) Math.sin(a);
        GL11.glBegin(GL11.GL_TRIANGLES);
        GL11.glVertex2f(x + cx * r * 1.4f, y + cy * r * 1.4f);
        GL11.glVertex2f(x - cx * r - cy * r * 0.8f, y - cy * r + cx * r * 0.8f);
        GL11.glVertex2f(x - cx * r + cy * r * 0.8f, y - cy * r - cx * r * 0.8f);
        GL11.glEnd();
    }

    private static void brackets(float x, float y, float r) {
        float k = r * 0.35f;
        GL11.glBegin(GL11.GL_LINES);
        float[][] corners = {{-1, -1}, {1, -1}, {1, 1}, {-1, 1}};
        for (float[] c : corners) {
            float cx = x + c[0] * r;
            float cy = y + c[1] * r;
            GL11.glVertex2f(cx, cy);
            GL11.glVertex2f(cx - c[0] * k, cy);
            GL11.glVertex2f(cx, cy);
            GL11.glVertex2f(cx, cy - c[1] * k);
        }
        GL11.glEnd();
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : v > hi ? hi : v;
    }

    private static float screenScaleMult() {
        try {
            float s = Global.getSettings().getScreenScaleMult();
            return Float.isFinite(s) && s > 0f ? s : 1f;
        } catch (Throwable ex) {
            return 1f;
        }
    }

    private static boolean windowActive() {
        try {
            return Display.isActive();
        } catch (Throwable ex) {
            return true;
        }
    }
}
