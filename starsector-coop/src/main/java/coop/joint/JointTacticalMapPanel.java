package coop.joint;

import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;

import java.util.List;

/**
 * The partner's live tactical map: a {@link CustomUIPanelPlugin} that draws a
 * {@link JointRemoteMapSession} and forwards mouse and keys to its model. The main mod shows it
 * inside {@link JointMapDialog}, opt-in and dismissable; the dialog shows {@link #statusLine()} above
 * the map.
 *
 * <p>Controls: left click or drag selects your ships, shift adds; right click gives the obvious
 * order; keys arm an order then left click its target: E engage, S escort, D defend, C capture,
 * G rally, R retreat, X cancel, A full assault, F full retreat; Ctrl+A (Cmd+A on a Mac) selects
 * all; Esc disarms, then closes the map; Tab switches to the battle view, or to the battle stream
 * when the view is not offered; mouse wheel zooms; middle drag pans; Home (fn + Left on a Mac
 * keyboard) fits the map.
 *
 * <p>Drawing is plain GL11 like {@code CoopBitmapFont}: untested in game, so the first live check
 * is just "does it draw" (see the probe checklist in HOOKS.md).
 */
public class JointTacticalMapPanel implements CustomUIPanelPlugin {

    private final JointRemoteMapSession session;
    private PositionAPI position;
    private boolean dragging;
    private boolean panning;
    private float dragX;
    private float dragY;
    private float mouseX;
    private float mouseY;
    private Runnable onEscape;
    private Runnable onTab;

    public JointTacticalMapPanel(JointRemoteMapSession session) {
        this.session = session;
    }

    /** What Esc does when no order is armed (the host dialog closes the map with it). */
    public void setOnEscape(Runnable onEscape) {
        this.onEscape = onEscape;
    }

    /** What Tab does (the host dialog switches to the battle view or stream with it); null leaves Tab alone. */
    public void setOnTab(Runnable onTab) {
        this.onTab = onTab;
    }

    public JointRemoteMapSession session() {
        return session;
    }

    /** One line for the host dialog's text panel: last answer, armed order, selection. */
    public String statusLine() {
        JointTacticalMapModel m = session.model();
        StringBuilder out = new StringBuilder();
        if (m.snapshot() == null) {
            return "Waiting for the battle...";
        }
        out.append(m.selected().size()).append(" selected");
        if (m.armed() != null) {
            out.append(", choose a target for ").append(m.armed().name().toLowerCase(java.util.Locale.ROOT));
        }
        if (m.snapshot().cpPartner() >= 0) {
            out.append(", command points ").append(m.snapshot().cpPartner());
        }
        if (m.lastFeedback() != null) {
            out.append(". ").append(m.lastFeedback().text());
        }
        return out.toString();
    }

    @Override
    public void positionChanged(PositionAPI position) {
        this.position = position;
        if (position != null) {
            session.model().setViewport(position.getWidth(), position.getHeight());
            session.model().fitToMap();
        }
    }

    @Override
    public void renderBelow(float alphaMult) {
        if (position == null) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(0.02f, 0.04f, 0.07f, 0.92f * alphaMult);
        rect(position.getX(), position.getY(), position.getWidth(), position.getHeight(), true);
        GL11.glPopAttrib();
    }

    @Override
    public void render(float alphaMult) {
        if (position == null) {
            return;
        }
        JointTacticalMapModel m = session.model();
        JointTacticalSnapshot snap = m.snapshot();
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glEnable(GL11.GL_SCISSOR_TEST);
        int[] clip = scissorBox(position.getX(), position.getY(), position.getWidth(), position.getHeight(),
                screenScaleMult());
        GL11.glScissor(clip[0], clip[1], clip[2], clip[3]);
        if (snap != null) {
            float[] a = toPanel(m.worldToScreen(-snap.mapWidth() / 2f, -snap.mapHeight() / 2f));
            float[] b = toPanel(m.worldToScreen(snap.mapWidth() / 2f, snap.mapHeight() / 2f));
            GL11.glColor4f(0.3f, 0.5f, 0.7f, 0.6f * alphaMult);
            rect(a[0], a[1], b[0] - a[0], b[1] - a[1], false);
            for (JointTacticalSnapshot.Objective o : snap.objectives()) {
                float[] s = toPanel(m.worldToScreen(o.x(), o.y()));
                color(o.owner() == 0 ? 0.4f : o.owner() == 1 ? 1f : 0.7f, o.owner() == 0 ? 1f : 0.4f,
                        o.owner() == 0 ? 0.5f : 0.4f, alphaMult);
                diamond(s[0], s[1], 9f);
            }
            List<JointRoster.Entry> ships = snap.ships();
            for (JointRoster.Entry e : ships) {
                if (!e.alive()) {
                    continue;
                }
                float[] at = m.shown(e);
                float[] s = toPanel(m.worldToScreen(at[0], at[1]));
                float size = 4f + e.hullSize() * 2f;
                switch (e.owner()) {
                    case PARTNER_FLEET -> color(0.45f, 0.85f, 1f, alphaMult);
                    case FIGHTER_FLEET -> color(0.45f, 1f, 0.55f, alphaMult);
                    case NPC_ALLY -> color(0.6f, 0.8f, 0.6f, alphaMult * 0.7f);
                    case ENEMY -> color(1f, 0.4f, 0.35f, alphaMult);
                }
                ship(s[0], s[1], size, at[2], e.retreating());
                if (m.selected().contains(e.key())) {
                    color(1f, 1f, 1f, alphaMult);
                    rect(s[0] - size - 3f, s[1] - size - 3f, size * 2f + 6f, size * 2f + 6f, false);
                }
            }
        }
        if (dragging) {
            color(1f, 1f, 1f, alphaMult * 0.5f);
            float[] a = toPanel(new float[]{dragX, dragY});
            float[] b = toPanel(new float[]{mouseX, mouseY});
            rect(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.abs(b[0] - a[0]), Math.abs(b[1] - a[1]), false);
        }
        GL11.glDisable(GL11.GL_SCISSOR_TEST);
        GL11.glPopAttrib();
    }

    /**
     * {@code glScissor} takes real window pixels, while the panel's position is in Starsector's UI
     * units, which are pixels divided by {@code getScreenScaleMult()} (the UI scale setting, 2 on a
     * Retina display). Unscaled, the map was clipped to a corner at any UI scale but 100%.
     * Package-private for tests.
     */
    static int[] scissorBox(float x, float y, float width, float height, float scale) {
        float s = Float.isFinite(scale) && scale > 0f ? scale : 1f;
        int left = (int) Math.floor(x * s);
        int bottom = (int) Math.floor(y * s);
        int right = (int) Math.ceil((x + width) * s);
        int top = (int) Math.ceil((y + height) * s);
        return new int[]{left, bottom, Math.max(0, right - left), Math.max(0, top - bottom)};
    }

    private static float screenScaleMult() {
        try {
            return com.fs.starfarer.api.Global.getSettings().getScreenScaleMult();
        } catch (Throwable ex) {
            return 1f;
        }
    }

    @Override
    public void advance(float amount) {
        session.tick(amount);
    }

    @Override
    public void processInput(List<InputEventAPI> events) {
        if (position == null || events == null) {
            return;
        }
        JointTacticalMapModel m = session.model();
        float now = session.clock();
        for (InputEventAPI e : events) {
            if (e.isConsumed()) {
                continue;
            }
            if (e.isMouseEvent()) {
                float x = e.getX() - position.getX();
                float y = e.getY() - position.getY();
                boolean inside = x >= 0f && y >= 0f && x <= position.getWidth() && y <= position.getHeight();
                if (e.isMouseMoveEvent()) {
                    if (panning) {
                        m.pan(x - mouseX, y - mouseY);
                    }
                    mouseX = x;
                    mouseY = y;
                    continue;
                }
                if (!inside && !dragging && !panning) {
                    continue;
                }
                if (e.isMouseScrollEvent()) {
                    m.zoomAt(x, y, e.getEventValue() > 0 ? 1.15f : 1f / 1.15f);
                    e.consume();
                } else if (e.isLMBDownEvent()) {
                    dragging = true;
                    dragX = x;
                    dragY = y;
                    e.consume();
                } else if (e.isLMBUpEvent() && dragging) {
                    dragging = false;
                    if (Math.abs(x - dragX) > 6f || Math.abs(y - dragY) > 6f) {
                        m.selectBox(dragX, dragY, x, y, e.isShiftDown());
                    } else {
                        m.leftClick(x, y, e.isShiftDown(), now);
                    }
                    e.consume();
                } else if (e.isRMBDownEvent()) {
                    m.rightClick(x, y, now);
                    e.consume();
                } else if (e.isMouseDownEvent() && e.getEventValue() == 2) {
                    panning = true;
                    e.consume();
                } else if (e.isMouseUpEvent() && e.getEventValue() == 2) {
                    panning = false;
                    e.consume();
                }
            } else if (e.isKeyDownEvent()) {
                if (handleKey(e, m, now)) {
                    e.consume();
                }
            }
        }
    }

    private boolean handleKey(InputEventAPI e, JointTacticalMapModel m, float now) {
        int key = e.getEventValue();
        if (key == Keyboard.KEY_A && (e.isCtrlDown() || commandHeld())) {
            m.selectAll();
            return true;
        }
        if (key == Keyboard.KEY_ESCAPE) {
            if (m.armed() != null) {
                m.cancelArm();
                return true; // the first Esc disarms; the next one closes the map
            }
            if (onEscape != null) {
                onEscape.run();
                return true;
            }
            return false;
        }
        if (key == Keyboard.KEY_TAB && onTab != null) {
            onTab.run();
            return true;
        }
        if (key == Keyboard.KEY_HOME) {
            m.fitToMap();
            return true;
        }
        JointOrderType type = switch (key) {
            case Keyboard.KEY_E -> JointOrderType.ENGAGE;
            case Keyboard.KEY_S -> JointOrderType.ESCORT;
            case Keyboard.KEY_D -> JointOrderType.DEFEND;
            case Keyboard.KEY_C -> JointOrderType.CAPTURE;
            case Keyboard.KEY_G -> JointOrderType.RALLY;
            case Keyboard.KEY_R -> JointOrderType.RETREAT;
            case Keyboard.KEY_X -> JointOrderType.CANCEL;
            case Keyboard.KEY_A -> JointOrderType.FULL_ASSAULT;
            case Keyboard.KEY_F -> JointOrderType.FULL_RETREAT;
            default -> null;
        };
        if (type == null) {
            return false;
        }
        String arg = type == JointOrderType.ESCORT ? (m.selected().size() >= 3 ? "HEAVY"
                : m.selected().size() == 2 ? "MEDIUM" : "LIGHT") : "";
        m.arm(type, arg, now);
        return true;
    }

    @Override
    public void buttonPressed(Object buttonId) {
        // no vanilla buttons: the row is keyboard-driven
    }

    /** Either Command key, for the Mac's select-all; the event carries no flag for it. */
    private static boolean commandHeld() {
        try {
            return Keyboard.isKeyDown(Keyboard.KEY_LMETA) || Keyboard.isKeyDown(Keyboard.KEY_RMETA);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    // ---- GL helpers ------------------------------------------------------------------------------

    private float[] toPanel(float[] local) {
        return new float[]{local[0] + position.getX(), local[1] + position.getY()};
    }

    private static void color(float r, float g, float b, float a) {
        GL11.glColor4f(r, g, b, a);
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

    private static void ship(float x, float y, float r, float facingDeg, boolean retreating) {
        double a = Math.toRadians(facingDeg);
        float cx = (float) Math.cos(a);
        float cy = (float) Math.sin(a);
        GL11.glBegin(retreating ? GL11.GL_LINE_LOOP : GL11.GL_TRIANGLES);
        GL11.glVertex2f(x + cx * r * 1.4f, y + cy * r * 1.4f);
        GL11.glVertex2f(x - cx * r + -cy * r * 0.8f, y - cy * r + cx * r * 0.8f);
        GL11.glVertex2f(x - cx * r - -cy * r * 0.8f, y - cy * r - cx * r * 0.8f);
        GL11.glEnd();
    }
}
