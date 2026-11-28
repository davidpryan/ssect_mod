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
 * <p>Esc closes the view, Tab switches to the tactical map, the mouse wheel zooms, M opens the
 * battle map over the view (Esc or M closes it; flying goes on). Everything else is the flying keys
 * ({@link JointPilotKeys}). Drawing is plain GL11 plus {@link SpriteAPI}, in world units under one
 * matrix for the battle, then UI units for the HUD: the ship panel bottom left, the minimap top
 * right with the target under it, and every weapon group bottom right ({@link JointBattleHud}).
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
    private static final Color ARMOR = new Color(230, 220, 150);
    private static final Color BALLISTIC = new Color(255, 215, 90);
    private static final Color ENERGY = new Color(110, 190, 255);
    private static final Color MISSILE = new Color(120, 255, 140);
    /** HUD row height and panel widths, in UI units. */
    static final float ROW = 16f;
    static final float SHIP_W = 330f;
    static final float RIGHT_W = 320f;
    /** How strong a range arc is drawn. */
    private static final float ARC_ALPHA = 0.16f;
    /** How opaque the HUD panels are. */
    static final float PANEL_ALPHA = 0.9f;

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
    private boolean battleMap;
    /** Where the top lines end, so the battle map starts under them. */
    private float hudTopY = Float.NaN;
    private final java.util.Map<String, String> weaponNames = new java.util.HashMap<>();
    /** The stretch of the battle each map shows, eased toward the fighting a little every frame. */
    private JointBattleHud.Area miniArea;
    private JointBattleHud.Area bigArea;
    /** The ship this player last flew here, so the top line can tell "lost" from "not yet". */
    private String lastFlown;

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

    /** Whether the M battle map is open over the view. */
    public boolean battleMapOpen() {
        return battleMap;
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
            JointBattleHud.MapFit fit = battleMap && scene != null ? battleMapFit() : null;
            aim = fit != null && fit.contains(mouseX, mouseY) ? fit.toWorld(mouseX, mouseY) : toWorld(mouseX, mouseY);
        }
        session.tick(aim, windowActive());
        double frameAt = session.frameMillis();
        scene = Double.isNaN(frameAt)
                ? session.model().scene(System.currentTimeMillis())
                : session.model().scene(frameAt);
        if (scene != null) {
            JointViewModel.ShownShip follow = scene.pilotShip() != null ? scene.pilotShip() : scene.fighterShip();
            if (follow != null) {
                camX = follow.state().x();
                camY = follow.state().y();
            }
            if (scene.pilotShip() != null && scene.pilotShip().def() != null) {
                lastFlown = shipName(scene.pilotShip().def());
            }
            if (position != null) {
                easeMapAreas(amount);
            }
        }
        if (coop.debug.CoopTestBurst.recording()) {
            traceFrame(amount);
        }
    }

    /** This frame of the battle view, for the test runner's burst trace. */
    private void traceFrame(float amount) {
        JointViewModel model = session.model();
        coop.debug.CoopTestBurst.note("view.amount", amount);
        // By name (CoopTraceRead): the clock's getter once it has one, its field until then.
        double offset = coop.debug.CoopTraceRead.number(model.clock(), "offsetMillis");
        coop.debug.CoopTestBurst.note("view.offsetMs", Double.isNaN(offset)
                ? coop.debug.CoopTraceRead.number(model.clock(), "offset") : offset);
        coop.debug.CoopTestBurst.note("view.playOffsetMs", coop.debug.CoopTraceRead.number(model.clock(),
                "playOffsetMillis"));
        coop.debug.CoopTestBurst.note("view.frameMillis", coop.debug.CoopTraceRead.number(session, "frameMillis"));
        coop.debug.CoopTestBurst.note("view.jitterMs", coop.debug.CoopTraceRead.number(model.clock(), "jitterMillis"));
        coop.debug.CoopTestBurst.note("view.delayMs", model.clock().delayMillis());
        coop.debug.CoopTestBurst.note("view.intervalMs", model.clock().intervalMillis());
        JointViewModel.SceneTrace t = model.lastSceneTrace();
        if (t != null) {
            coop.debug.CoopTestBurst.note("view.nowMillis", t.nowMillis());
            coop.debug.CoopTestBurst.note("view.shownAt", t.shownAt());
            coop.debug.CoopTestBurst.note("view.aSeq", t.aSeq());
            coop.debug.CoopTestBurst.note("view.aWall", t.aWall());
            coop.debug.CoopTestBurst.note("view.bSeq", t.bSeq());
            coop.debug.CoopTestBurst.note("view.bWall", t.bWall());
            coop.debug.CoopTestBurst.note("view.alpha", t.alpha());
            coop.debug.CoopTestBurst.note("view.coasted", t.coasted() ? 1 : 0);
        }
        coop.debug.CoopTestBurst.note("view.camX", camX);
        coop.debug.CoopTestBurst.note("view.camY", camY);
        coop.debug.CoopTestBurst.note("view.zoom", zoom);
        JointViewModel.ShownShip me = scene == null ? null : scene.pilotShip();
        if (me != null) {
            coop.debug.CoopTestBurst.note("view.pilotX", me.state().x());
            coop.debug.CoopTestBurst.note("view.pilotY", me.state().y());
            coop.debug.CoopTestBurst.note("view.pilotFacing", me.state().facing());
        }
        coop.debug.CoopTestBurst.note("focus", windowActive() ? 1 : 0);
    }

    /**
     * Moves both maps toward the stretch of the battle the fighting covers: every ship still in it
     * and the camera's view. Eased, so a ship dying at the far edge does not make the map jump.
     */
    private void easeMapAreas(float amount) {
        List<JointViewModel.ShownShip> ships = scene.ships();
        float[] xs = new float[ships.size() + 4];
        float[] ys = new float[ships.size() + 4];
        int n = 0;
        for (JointViewModel.ShownShip ship : ships) {
            JointViewFrame.ShipDef def = ship.def();
            if (def == null || def.has('c') || def.has('m') || ship.state().has('h')) {
                continue;
            }
            xs[n] = ship.state().x();
            ys[n] = ship.state().y();
            n++;
        }
        float wpu = worldPerUi();
        float halfW = position.getWidth() / 2f * wpu;
        float halfH = position.getHeight() / 2f * wpu;
        for (float[] corner : new float[][]{{-1f, -1f}, {1f, -1f}, {1f, 1f}, {-1f, 1f}}) {
            xs[n] = camX + corner[0] * halfW;
            ys[n] = camY + corner[1] * halfH;
            n++;
        }
        float mapW = scene.header().mapWidth();
        float mapH = scene.header().mapHeight();
        float[] mini = minimapMapBox();
        JointBattleHud.Area miniTarget = JointBattleHud.activeArea(xs, ys, n, JointBattleHud.MINIMAP_PAD,
                JointBattleHud.MINIMAP_SPAN, mini[2] / Math.max(1f, mini[3]), mapW, mapH);
        float[] big = battleMapInner();
        JointBattleHud.Area bigTarget = JointBattleHud.activeArea(xs, ys, n, JointBattleHud.BATTLE_MAP_PAD,
                JointBattleHud.BATTLE_MAP_SPAN, big[2] / Math.max(1f, big[3]), mapW, mapH);
        float k = 1f - (float) Math.exp(-Math.max(0f, amount) * 2.5f);
        miniArea = miniArea == null ? miniTarget : miniArea.toward(miniTarget, k);
        bigArea = bigArea == null ? bigTarget : bigArea.toward(bigTarget, k);
    }

    private static String shipName(JointViewFrame.ShipDef def) {
        return def.name().isEmpty() ? def.hullName() : def.name() + " (" + def.hullName() + ")";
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
                if (key == Keyboard.KEY_ESCAPE && battleMap) {
                    battleMap = false;
                } else if (key == Keyboard.KEY_ESCAPE && onEscape != null) {
                    onEscape.run();
                } else if (key == Keyboard.KEY_M && mapKeyFree()) {
                    battleMap = !battleMap;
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
        drawRangeArcs(s, alphaMult);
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
        if (def.kind() == 'g') {
            drawPlasma(shot, def, alpha);
            return;
        }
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

    /** A plasma shot: a soft halo in its fringe colour round a bright core, as the game draws it. */
    private static void drawPlasma(JointViewModel.ShownShot shot, JointViewFrame.ShotDef def, float alpha) {
        Color core = new Color(def.core(), true);
        Color fringe = new Color(def.fringe(), true);
        float r = Math.max(4f, def.width() / 2f);
        float halo = Math.max(r * 1.8f, def.length() * 0.5f);
        untextured();
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE);
        GL11.glBegin(GL11.GL_TRIANGLE_FAN);
        GL11.glColor4f(fringe.getRed() / 255f, fringe.getGreen() / 255f, fringe.getBlue() / 255f, 0.7f * alpha);
        GL11.glVertex2f(shot.x(), shot.y());
        GL11.glColor4f(fringe.getRed() / 255f, fringe.getGreen() / 255f, fringe.getBlue() / 255f, 0f);
        for (int i = 0; i <= 16; i++) {
            double t = Math.PI * 2 * i / 16;
            GL11.glVertex2f(shot.x() + (float) Math.cos(t) * halo, shot.y() + (float) Math.sin(t) * halo);
        }
        GL11.glEnd();
        GL11.glColor4f(core.getRed() / 255f, core.getGreen() / 255f, core.getBlue() / 255f, 0.95f * alpha);
        polygon(shot.x(), shot.y(), r * 0.6f, 12, 0f, true);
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
            String who = me == null || me.def() == null ? (lastFlown == null ? "no ship yet" : "no ship")
                    : shipName(me.def());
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
        if (now - openedAt < HELP_MILLIS || scene == null) {
            top.add("Mouse aims, " + keyName("FIRE") + " fires, " + keyName("TOGGLE_SHIELD_OR_PHASE_CLOAK")
                    + " shield, " + keyName("ACCELERATE") + keyName("TURN_LEFT") + keyName("ACCELERATE_BACKWARDS")
                    + keyName("TURN_RIGHT") + " fly, " + keyName("STRAFE_LEFT") + "/" + keyName("STRAFE_RIGHT")
                    + " strafe, " + keyName("USE_SYSTEM") + " system, " + keyName("VENT_FLUX") + " vent, "
                    + keyName("SELECT_GROUP") + " next group, " + keyName("TOGGLE_AUTOFIRE") + " autofire, "
                    + keyName("NEXT_TARGET") + " target, " + keyName("SELECT_SHIP") + " next ship.");
            top.add("Wheel zooms, " + (mapKeyFree() ? "M battle map, " : "") + (onTab != null ? "Tab orders map, " : "")
                    + "Esc closes.");
        }
        float ty = y + h - 8f;
        for (String line : top) {
            text(f, line, x + 12f, ty, line.startsWith("Flying") ? TEXT : line.startsWith("Mouse")
                    || line.startsWith("Wheel") ? DIM : WARN, alphaMult);
            ty -= 18f;
        }
        hudTopY = ty - 4f;
        if (scene == null) {
            return;
        }
        float rightTop = y + h - 12f;
        if (!battleMap) {
            float[] box = JointBattleHud.minimapBox(x, y, w, h);
            drawMinimap(f, box, alphaMult);
            rightTop = box[1] - 10f;
        }
        if (scene.pilot() == null || scene.pilotShip() == null) {
            if (battleMap) {
                drawBattleMap(f, alphaMult);
            }
            return;
        }
        drawShipPanel(f, x + 12f, y + 12f, alphaMult);
        if (battleMap) {
            drawBattleMap(f, alphaMult);
            return;
        }
        rightTop = drawTargetPanel(f, x + w - 12f - RIGHT_W, rightTop, alphaMult);
        drawWeaponPanel(f, x + w - 12f - RIGHT_W, y + 12f, rightTop - 8f, alphaMult);
    }

    /** Hull, armor and flux bars, then the defence, system, speed, CR and fighter lines. */
    private void drawShipPanel(CoopBitmapFont f, float px, float py, float alphaMult) {
        JointViewFrame.Pilot p = scene.pilot();
        JointViewFrame.Ship st = scene.pilotShip().state();
        JointViewFrame.Status k = p.status();
        List<String> lines = JointBattleHud.shipLines(p, st);
        List<String> wingLines = JointBattleHud.wingLines(p, keyName("PULL_BACK_FIGHTERS"));
        boolean oldFighter = p.arms().isEmpty();
        int bars = k == null ? 2 : 3;
        float height = 10f + bars * 22f + (lines.size() + wingLines.size() + (oldFighter ? 1 : 0)) * ROW + 6f;
        panelBox(px, py, SHIP_W, height, alphaMult);
        float by = py + height - 10f;
        String hull = k == null ? "HULL " + st.hull() + "%"
                : "HULL " + JointBattleHud.num(k.hull()) + " / " + JointBattleHud.num(k.hullMax());
        by = barRow(f, hull, st.hull() / 100f, -1f, FRIEND, px, by, alphaMult);
        if (k != null) {
            by = barRow(f, "ARMOR " + k.armor() + "%", k.armor() / 100f, -1f, ARMOR, px, by, alphaMult);
        }
        String flux = k == null ? "FLUX " + st.flux() + "%"
                : "FLUX " + JointBattleHud.num(k.flux()) + " / " + JointBattleHud.num(k.fluxMax())
                + "   hard " + st.hard() + "%";
        by = barRow(f, flux, st.flux() / 100f, st.hard() / 100f, st.has('o') ? WARN : PARTNER, px, by, alphaMult);
        for (String line : lines) {
            boolean alert = line.contains("OVERLOADED") || line.contains("VENTING") || line.contains("falling");
            text(f, line, px + 8f, by, alert ? WARN : TEXT, alphaMult);
            by -= ROW;
        }
        if (oldFighter) {
            text(f, oldGroupLine(p), px + 8f, by, TEXT, alphaMult);
            by -= ROW;
        }
        for (String line : wingLines) {
            text(f, line, px + 8f, by, line.startsWith("Fighters") ? TEXT : DIM, alphaMult);
            by -= ROW;
        }
    }

    /** A label over a bar; returns the y of the next row. */
    private float barRow(CoopBitmapFont f, String label, float level, float hard, Color c, float px, float by,
                         float alphaMult) {
        text(f, label, px + 8f, by, TEXT, alphaMult);
        bar(px + 8f, by - 20f, SHIP_W - 16f, 5f, level, hard, c, alphaMult);
        return by - 22f;
    }

    /** The one-line group readout, for a fighting machine that sends no full loadout. */
    private String oldGroupLine(JointViewFrame.Pilot p) {
        if (p.group() < 0 || p.group() >= p.groups().size()) {
            return "";
        }
        JointViewFrame.Group g = p.groups().get(p.group());
        StringBuilder line = new StringBuilder("Group " + (p.group() + 1) + " of " + p.groups().size()
                + (g.autofire() ? " (autofire)" : "") + ":");
        for (JointViewFrame.Gun gun : p.guns()) {
            line.append("  ").append(weaponName(drawnWeaponId(scene.pilotShip(), gun.index())));
            if (gun.disabled()) {
                line.append(" (out)");
            } else if (gun.maxAmmo() > 0) {
                line.append(' ').append(gun.ammo()).append('/').append(gun.maxAmmo());
            }
        }
        return line.toString();
    }

    /** Target name, bars, distance and range; returns the y just under it. */
    private float drawTargetPanel(CoopBitmapFont f, float px, float topY, float alphaMult) {
        JointViewFrame.Pilot p = scene.pilot();
        if (p.target() < 0) {
            return topY;
        }
        JointViewModel.ShownShip t = shownShip(p.target());
        if (t == null || t.def() == null) {
            return topY;
        }
        float height = 3 * ROW + 2 * 12f + 10f;
        float py = topY - height;
        panelBox(px, py, RIGHT_W, height, alphaMult);
        String name = t.def().name().isEmpty() ? t.def().hullName() : t.def().name() + " (" + t.def().hullName() + ")";
        float by = topY - 6f;
        text(f, "Target: " + name, px + 8f, by, ENEMY, alphaMult);
        by -= ROW + 2f;
        bar(px + 8f, by - 6f, RIGHT_W - 16f, 6f, t.state().hull() / 100f, -1f, ENEMY, alphaMult);
        bar(px + 8f, by - 18f, RIGHT_W - 16f, 6f, t.state().flux() / 100f, t.state().hard() / 100f, PARTNER, alphaMult);
        by -= 24f;
        float radius = Math.max(t.def().width(), t.def().height()) / 2f;
        String range = JointBattleHud.targetLine(p, scene.pilotShip().state(), t.state(), radius);
        text(f, "Hull " + t.state().hull() + "%  flux " + t.state().flux() + "%", px + 8f, by, DIM, alphaMult);
        by -= ROW;
        text(f, range, px + 8f, by, range.contains("IN RANGE") ? FRIEND : TEXT, alphaMult);
        return py;
    }

    /** Every weapon group with its weapons, ammo, cooldown and state; the other groups fold when short of room. */
    private void drawWeaponPanel(CoopBitmapFont f, float px, float bottom, float top, float alphaMult) {
        JointViewFrame.Pilot p = scene.pilot();
        List<JointBattleHud.WeaponRow> rows = JointBattleHud.weaponRows(p, this::weaponName, false);
        if (rows.isEmpty()) {
            return;
        }
        float room = top - bottom - 30f;
        if (rows.size() * ROW > room) {
            rows = JointBattleHud.weaponRows(p, this::weaponName, true);
        }
        int fits = Math.max(1, (int) (room / ROW));
        boolean cut = rows.size() > fits;
        if (cut) {
            rows = rows.subList(0, fits - 1);
        }
        float height = (rows.size() + 1 + (cut ? 1 : 0)) * ROW + 12f;
        panelBox(px, bottom, RIGHT_W, height, alphaMult);
        float by = bottom + height - 6f;
        text(f, "WEAPONS   " + keyName("SELECT_GROUP") + " next group, " + keyName("TOGGLE_AUTOFIRE") + " autofire",
                px + 8f, by, DIM, alphaMult);
        by -= ROW;
        for (JointBattleHud.WeaponRow row : rows) {
            if (row.header()) {
                if (row.selected()) {
                    untextured();
                    color(PARTNER, 0.18f * alphaMult);
                    rect(px + 2f, by - ROW + 2f, RIGHT_W - 4f, ROW, true);
                }
                text(f, row.text(), px + 8f, by, row.selected() ? TEXT : DIM, alphaMult);
            } else {
                untextured();
                color(typeColor(row.type()), (row.disabled() ? 0.3f : 0.9f) * alphaMult);
                rect(px + 14f, by - 11f, 6f, 6f, true);
                Color c = row.disabled() ? WARN : row.selected() ? (row.firing() ? Color.WHITE : TEXT) : DIM;
                text(f, row.text(), px + 26f, by, c, alphaMult);
                if (!row.disabled() && row.cooldown() > 0.01f) {
                    bar(px + RIGHT_W - 52f, by - 11f, 40f, 4f, 1f - row.cooldown(), -1f, typeColor(row.type()),
                            alphaMult);
                }
            }
            by -= ROW;
        }
        if (cut) {
            text(f, "...", px + 8f, by, DIM, alphaMult);
        }
    }

    // ---- maps ------------------------------------------------------------------------------------

    /** Where the corner minimap draws its map, inside its box under the caption. */
    private float[] minimapMapBox() {
        float[] box = JointBattleHud.minimapBox(position.getX(), position.getY(), position.getWidth(),
                position.getHeight());
        return new float[]{box[0] + 6f, box[1] + 18f, box[2] - 12f, box[3] - 24f};
    }

    /** The corner minimap: the stretch of the battle the fighting covers, your camera's box, ships and objectives. */
    private void drawMinimap(CoopBitmapFont f, float[] box, float alphaMult) {
        panelBox(box[0], box[1], box[2], box[3], alphaMult);
        float[] inner = minimapMapBox();
        JointBattleHud.MapFit fit = miniArea == null
                ? JointBattleHud.MapFit.fit(inner[0], inner[1], inner[2], inner[3], scene.header().mapWidth(),
                scene.header().mapHeight())
                : JointBattleHud.MapFit.fit(inner[0], inner[1], inner[2], inner[3], miniArea);
        drawMapContents(f, fit, false, alphaMult);
        text(f, mapKeyFree() ? "M  battle map" : "minimap", box[0] + 6f, box[1] + 16f, DIM, alphaMult);
    }

    /** The M battle map over the view, above the ship panel. */
    private void drawBattleMap(CoopBitmapFont f, float alphaMult) {
        JointBattleHud.MapFit fit = battleMapFit();
        float[] box = battleMapBox();
        untextured();
        GL11.glColor4f(0.01f, 0.02f, 0.04f, 0.9f * alphaMult);
        rect(box[0], box[1], box[2], box[3], true);
        color(DIM, 0.6f * alphaMult);
        GL11.glLineWidth(1f);
        rect(box[0], box[1], box[2], box[3], false);
        text(f, "BATTLE MAP   You keep flying; the mouse aims where it points here. M or Esc closes.",
                box[0] + 10f, box[1] + box[3] - 6f, TEXT, alphaMult);
        float lx = box[0] + 10f;
        String[] legend = {"You", "Other player and allies", "Enemies", "Diamonds: objectives   white box: your view"};
        Color[] colors = {PARTNER, FRIEND, ENEMY, DIM};
        for (int i = 0; i < legend.length && f != null; i++) {
            text(f, legend[i], lx, box[1] + 18f, colors[i], alphaMult);
            lx += f.width(legend[i]) + 18f;
        }
        drawMapContents(f, fit, true, alphaMult);
    }

    private float[] battleMapBox() {
        float topY = Float.isFinite(hudTopY) ? hudTopY : position.getY() + position.getHeight() - 48f;
        return JointBattleHud.battleMapBox(position.getX(), position.getY(), position.getWidth(), topY, SHIP_W + 24f);
    }

    private float[] battleMapInner() {
        float[] box = battleMapBox();
        return new float[]{box[0] + 10f, box[1] + 26f, box[2] - 20f, box[3] - 52f};
    }

    private JointBattleHud.MapFit battleMapFit() {
        float[] inner = battleMapInner();
        if (bigArea != null) {
            return JointBattleHud.MapFit.fit(inner[0], inner[1], inner[2], inner[3], bigArea);
        }
        return JointBattleHud.MapFit.fit(inner[0], inner[1], inner[2], inner[3],
                scene == null ? 0f : scene.header().mapWidth(), scene == null ? 0f : scene.header().mapHeight());
    }

    /** Ships, objectives and the camera box on a fitted map; {@code big} adds a grid and names. */
    private void drawMapContents(CoopBitmapFont f, JointBattleHud.MapFit fit, boolean big, float alphaMult) {
        untextured();
        GL11.glLineWidth(1f);
        float left = fit.centreX() - fit.mapWidth() / 2f;
        float right = fit.centreX() + fit.mapWidth() / 2f;
        float bottom = fit.centreY() - fit.mapHeight() / 2f;
        float top = fit.centreY() + fit.mapHeight() / 2f;
        if (big) {
            float step = Math.max(fit.mapWidth(), fit.mapHeight()) > 12_000f ? 2_000f : 1_000f;
            color(DIM, 0.12f * alphaMult);
            GL11.glBegin(GL11.GL_LINES);
            for (float gx = (float) Math.ceil(left / step) * step; gx <= right; gx += step) {
                float[] a = fit.toMap(gx, bottom);
                float[] b = fit.toMap(gx, top);
                GL11.glVertex2f(a[0], a[1]);
                GL11.glVertex2f(b[0], b[1]);
            }
            for (float gy = (float) Math.ceil(bottom / step) * step; gy <= top; gy += step) {
                float[] a = fit.toMap(left, gy);
                float[] b = fit.toMap(right, gy);
                GL11.glVertex2f(a[0], a[1]);
                GL11.glVertex2f(b[0], b[1]);
            }
            GL11.glEnd();
        }
        color(new Color(80, 130, 180), 0.7f * alphaMult);
        rect(fit.x(), fit.y(), fit.w(), fit.h(), false);
        for (JointTacticalSnapshot.Objective o : scene.objectives()) {
            if (!fit.shows(o.x(), o.y())) {
                continue; // off this stretch of the map; clamping it to the edge would put it in the wrong place
            }
            float[] at = fit.toMap(o.x(), o.y());
            untextured();
            color(o.owner() == 0 ? FRIEND : o.owner() == 1 ? ENEMY : NEUTRAL, 0.85f * alphaMult);
            GL11.glLineWidth(big ? 2f : 1f);
            diamond(at[0], at[1], big ? 8f : 4f);
            if (big && o.type() != null && !o.type().isEmpty()) {
                text(f, objectiveName(o.type()), at[0] + 11f, at[1] + 7f, DIM, alphaMult);
            }
        }
        int pilotN = scene.header().pilot();
        int fighterN = scene.header().fighter();
        int targetN = scene.pilot() == null ? -1 : scene.pilot().target();
        List<JointViewModel.ShownShip> ordered = new ArrayList<>(scene.ships());
        ordered.sort(Comparator.comparingInt((JointViewModel.ShownShip sh) -> sh.state().has('h') ? 0 : 1)
                .thenComparingInt(sh -> sh.state().n() == pilotN ? 1 : 0));
        for (JointViewModel.ShownShip ship : ordered) {
            JointViewFrame.ShipDef def = ship.def();
            JointViewFrame.Ship st = ship.state();
            if (def == null || def.has('m')) {
                continue;
            }
            float[] at = fit.clamp(fit.toMap(st.x(), st.y()));
            boolean hulk = st.has('h');
            if (def.has('c')) {
                untextured();
                color(sideColor(def), 0.55f * alphaMult);
                GL11.glPointSize(big ? 2f : 1f);
                GL11.glBegin(GL11.GL_POINTS);
                GL11.glVertex2f(at[0], at[1]);
                GL11.glEnd();
                continue;
            }
            float r = JointBattleHud.markerSize(def.hullSize(), def.has('s'), big);
            untextured();
            if (hulk) {
                GL11.glColor4f(0.45f, 0.43f, 0.4f, 0.5f * alphaMult);
                polygon(at[0], at[1], r * 0.6f, 4, 45f, true);
                continue;
            }
            Color c = st.n() == pilotN ? PARTNER : sideColor(def);
            color(c, 0.95f * alphaMult);
            if (def.has('s')) {
                polygon(at[0], at[1], r, 4, 45f, true);
            } else {
                triangle(at[0], at[1], r, st.facing());
            }
            if (st.n() == pilotN || st.n() == fighterN || st.n() == targetN) {
                color(st.n() == targetN ? ENEMY : c, 0.9f * alphaMult);
                GL11.glLineWidth(1.5f);
                polygon(at[0], at[1], r * 1.9f + 2f, 16, 0f, false);
                if (big) {
                    String label = st.n() == pilotN ? "You" : st.n() == fighterN ? "Other player"
                            : "Target: " + (def.name().isEmpty() ? def.hullName() : def.name());
                    text(f, label, at[0] + r * 2f + 5f, at[1] + 7f, st.n() == targetN ? ENEMY : c, alphaMult);
                }
            } else if (big && def.has('p') && def.owner() == 0) {
                color(PARTNER, 0.5f * alphaMult);
                GL11.glLineWidth(1f);
                polygon(at[0], at[1], r * 1.6f + 1f, 12, 0f, false);
            }
        }
        float wpu = worldPerUi();
        float halfW = position.getWidth() / 2f * wpu;
        float halfH = position.getHeight() / 2f * wpu;
        float[] a = fit.clamp(fit.toMap(camX - halfW, camY - halfH));
        float[] b = fit.clamp(fit.toMap(camX + halfW, camY + halfH));
        untextured();
        GL11.glColor4f(1f, 1f, 1f, 0.45f * alphaMult);
        GL11.glLineWidth(1f);
        rect(a[0], a[1], b[0] - a[0], b[1] - a[1], false);
    }

    /** Faint reach arcs for the selected group's working weapons, from each weapon's own mount. */
    private void drawRangeArcs(JointViewModel.Scene s, float alphaMult) {
        JointViewFrame.Pilot p = s.pilot();
        JointViewModel.ShownShip me = s.pilotShip();
        if (p == null || me == null || me.state().has('h')) {
            return;
        }
        JointViewFrame.Ship st = me.state();
        double fa = Math.toRadians(st.facing());
        float c = (float) Math.cos(fa);
        float sn = (float) Math.sin(fa);
        untextured();
        GL11.glLineWidth(1f);
        java.util.Set<String> drawnArcs = new java.util.HashSet<>();
        for (JointViewFrame.Arm a : p.arms()) {
            if (a.group() != p.group() || a.has('d') || a.range() <= 0) {
                continue;
            }
            float ox = st.x();
            float oy = st.y();
            for (JointViewFrame.WeaponDef w : me.weapons()) {
                if (w.index() == a.drawn()) {
                    ox = st.x() + w.x() * c - w.y() * sn;
                    oy = st.y() + w.x() * sn + w.y() * c;
                }
            }
            String key = Math.round(ox / 8f) + ":" + Math.round(oy / 8f) + ":" + a.range() + ":" + a.arc() + ":"
                    + a.arcFacing();
            if (!drawnArcs.add(key)) {
                continue;
            }
            Color tint = typeColor(a.type());
            float arc = Math.min(360f, Math.max(1f, a.arc()));
            float start = st.facing() + a.arcFacing() - arc / 2f;
            int segments = Math.max(8, Math.round(arc / 4f));
            // The reach itself, at full strength.
            color(tint, ARC_ALPHA * alphaMult);
            GL11.glBegin(arc >= 359f ? GL11.GL_LINE_LOOP : GL11.GL_LINE_STRIP);
            for (int i = 0; i <= segments; i++) {
                double t = Math.toRadians(start + arc * i / segments);
                GL11.glVertex2f(ox + (float) Math.cos(t) * a.range(), oy + (float) Math.sin(t) * a.range());
            }
            GL11.glEnd();
            if (arc >= 359f) {
                continue;
            }
            // The arc's two sides fade out a short way from the mount. Drawn to the full reach, a
            // narrow hardpoint arc was two long lines across the screen (a 3,000-unit Salamander
            // ran off the top of every frame).
            float side = JointBattleHud.arcSideLength(a.range());
            GL11.glBegin(GL11.GL_LINES);
            for (float edge : new float[]{start, start + arc}) {
                double t = Math.toRadians(edge);
                color(tint, ARC_ALPHA * alphaMult);
                GL11.glVertex2f(ox, oy);
                color(tint, 0f);
                GL11.glVertex2f(ox + (float) Math.cos(t) * side, oy + (float) Math.sin(t) * side);
            }
            GL11.glEnd();
        }
    }

    private JointViewModel.ShownShip shownShip(int n) {
        if (scene == null) {
            return null;
        }
        for (JointViewModel.ShownShip s : scene.ships()) {
            if (s.state().n() == n) {
                return s;
            }
        }
        return null;
    }

    private static String drawnWeaponId(JointViewModel.ShownShip ship, int index) {
        for (JointViewFrame.WeaponDef w : ship.weapons()) {
            if (w.index() == index) {
                return w.weaponId();
            }
        }
        return "?";
    }

    /** The weapon's name from this game's own weapon list, kept for the battle. */
    private String weaponName(String weaponId) {
        if (weaponId == null || weaponId.isEmpty()) {
            return "?";
        }
        return weaponNames.computeIfAbsent(weaponId, id -> {
            try {
                var spec = Global.getSettings().getWeaponSpec(id);
                if (spec != null && spec.getWeaponName() != null && !spec.getWeaponName().isBlank()) {
                    return spec.getWeaponName();
                }
            } catch (Throwable ex) {
                // a weapon this game does not have
            }
            return id;
        });
    }

    /** {@code nav_buoy} as {@code Nav buoy}. */
    static String objectiveName(String type) {
        String t = type.replace('_', ' ').trim();
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1).toLowerCase(Locale.ROOT);
    }

    /** M opens the battle map unless the player has given M to a flying action. */
    private boolean mapKeyFree() {
        for (List<Integer> keys : session.keys().asMap().values()) {
            if (keys.contains(Keyboard.KEY_M)) {
                return false;
            }
        }
        return true;
    }

    private static Color typeColor(char type) {
        return switch (type) {
            case 'b' -> BALLISTIC;
            case 'e' -> ENERGY;
            case 'm' -> MISSILE;
            default -> NEUTRAL;
        };
    }

    private static void panelBox(float x, float y, float w, float h, float alphaMult) {
        untextured();
        // Nearly solid: at 0.72 a blast behind the panel showed through it.
        GL11.glColor4f(0.02f, 0.03f, 0.06f, PANEL_ALPHA * alphaMult);
        rect(x, y, w, h, true);
        GL11.glColor4f(0.35f, 0.5f, 0.65f, 0.45f * alphaMult);
        GL11.glLineWidth(1f);
        rect(x, y, w, h, false);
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
