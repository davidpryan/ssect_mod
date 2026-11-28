package coop.joint;

import com.fs.starfarer.api.campaign.CustomUIPanelPlugin;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.PositionAPI;
import coop.util.CoopLog;
import org.lwjgl.BufferUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GLContext;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.List;

/**
 * The partner's "Watch and fly" view: draws the newest picture of the fighting machine's screen
 * ({@link JointStreamView}) as large as the panel allows, keeping its shape, and hands mouse and
 * keys to the pilot input ({@link Input}) so the partner flies their ship in the other player's
 * battle. {@link JointMapDialog} shows it in a large custom visual dialog.
 *
 * <p>Keys: Tab switches to the tactical map, Esc closes the view. Every other key and click goes to
 * the pilot input and is then consumed, so the dialog underneath never reads a flying key as one of
 * its own options.
 *
 * <p>Drawing is plain GL11 plus one texture, uploaded only when a new picture arrived. Untested in
 * game: the first live check is "does a picture appear" (see BATTLE_STREAM.md).
 */
public class JointStreamPanel implements CustomUIPanelPlugin {

    /**
     * Where the partner's keys and mouse go. {@code aimX, aimY} are 0..1 across the fighter's screen
     * (0,0 bottom left), or NaN when the mouse is off the picture.
     */
    public interface Input {
        void onFrame(float amount, List<InputEventAPI> events, float aimX, float aimY);

        /** The view closed or switched away: release every held key. */
        default void onHidden() {
        }
    }

    private static final int GL_PIXEL_UNPACK_BUFFER_BINDING = 0x88EF;

    private final JointStreamView view;
    private PositionAPI position;
    private Runnable onEscape;
    private Runnable onTab;
    private Input input;

    private int texture;
    private int texW;
    private int texH;
    private int uploadedVersion = -1;
    private ByteBuffer upload;
    private IntBuffer uploadInts;
    private boolean glFailed;

    // where the picture was drawn last, in UI units
    private float drawX;
    private float drawY;
    private float drawW;
    private float drawH;
    private float aimX = Float.NaN;
    private float aimY = Float.NaN;
    private List<InputEventAPI> pendingEvents = List.of();

    public JointStreamPanel(JointStreamView view) {
        this.view = view;
    }

    public JointStreamView view() {
        return view;
    }

    public void setOnEscape(Runnable onEscape) {
        this.onEscape = onEscape;
    }

    public void setOnTab(Runnable onTab) {
        this.onTab = onTab;
    }

    public void setInput(Input input) {
        this.input = input;
    }

    /** 0..1 across the fighter's screen, NaN off the picture. */
    public float aimX() {
        return aimX;
    }

    public float aimY() {
        return aimY;
    }

    @Override
    public void positionChanged(PositionAPI position) {
        this.position = position;
    }

    @Override
    public void advance(float amount) {
        view.tick();
        Input in = input;
        if (in != null) {
            try {
                in.onFrame(amount, pendingEvents, aimX, aimY);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(JointStreamPanel.class, "Coop battle stream input failed; flying is off for this view", ex);
                input = null;
            }
        }
        pendingEvents = List.of();
    }

    /** Room kept free at the top of the panel for the dialog's status line. */
    public static final float TOP_STRIP = 30f;

    /**
     * The picture is drawn here, below the panel's own UI elements, so the status line the dialog
     * puts at the top stays readable over it.
     */
    @Override
    public void renderBelow(float alphaMult) {
        if (position == null) {
            return;
        }
        GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
        GL11.glDisable(GL11.GL_TEXTURE_2D);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        GL11.glColor4f(0f, 0f, 0f, alphaMult);
        quad(position.getX(), position.getY(), position.getWidth(), position.getHeight(), false);
        GL11.glPopAttrib();
        drawPicture(alphaMult);
    }

    @Override
    public void render(float alphaMult) {
        // everything is drawn in renderBelow
    }

    private void drawPicture(float alphaMult) {
        if (position == null || glFailed) {
            return;
        }
        BufferedImage image = view.image();
        if (image == null) {
            return;
        }
        try {
            if (view.imageVersion() != uploadedVersion) {
                uploadTexture(image);
                uploadedVersion = view.imageVersion();
            }
            if (texture == 0) {
                return;
            }
            float[] r = fit(position.getX(), position.getY(), position.getWidth(),
                    Math.max(1f, position.getHeight() - TOP_STRIP), aspect(view.lastFrame(), image));
            drawX = r[0];
            drawY = r[1];
            drawW = r[2];
            drawH = r[3];
            GL11.glPushAttrib(GL11.GL_ALL_ATTRIB_BITS);
            GL11.glEnable(GL11.GL_TEXTURE_2D);
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            GL11.glEnable(GL11.GL_BLEND);
            GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
            GL11.glColor4f(1f, 1f, 1f, alphaMult);
            quad(drawX, drawY, drawW, drawH, true);
            GL11.glPopAttrib();
        } catch (Throwable ex) {
            glFailed = true;
            CoopLog.warn(JointStreamPanel.class, "Coop battle stream could not draw the picture", ex);
        }
    }

    /**
     * The largest rectangle of this shape inside the box, centred: {x, y, w, h}. Package-private
     * for tests.
     */
    static float[] fit(float x, float y, float w, float h, float aspect) {
        if (!(aspect > 0f) || !Float.isFinite(aspect) || w <= 0f || h <= 0f) {
            return new float[]{x, y, Math.max(0f, w), Math.max(0f, h)};
        }
        float dw = w;
        float dh = w / aspect;
        if (dh > h) {
            dh = h;
            dw = h * aspect;
        }
        return new float[]{x + (w - dw) / 2f, y + (h - dh) / 2f, dw, dh};
    }

    /**
     * The mouse as 0..1 across the picture (0,0 bottom left), or NaN off it. Package-private for
     * tests.
     */
    static float[] normalized(float mouseX, float mouseY, float[] drawn) {
        if (drawn == null || drawn[2] <= 0f || drawn[3] <= 0f) {
            return new float[]{Float.NaN, Float.NaN};
        }
        float nx = (mouseX - drawn[0]) / drawn[2];
        float ny = (mouseY - drawn[1]) / drawn[3];
        if (nx < 0f || ny < 0f || nx > 1f || ny > 1f) {
            return new float[]{Float.NaN, Float.NaN};
        }
        return new float[]{nx, ny};
    }

    private static float aspect(JointFrameCodec.Frame frame, BufferedImage image) {
        if (frame != null && frame.sourceWidth() > 0 && frame.sourceHeight() > 0) {
            return (float) frame.sourceWidth() / frame.sourceHeight();
        }
        return (float) image.getWidth() / Math.max(1, image.getHeight());
    }

    @Override
    public void processInput(List<InputEventAPI> events) {
        if (events == null) {
            return;
        }
        for (InputEventAPI e : events) {
            if (e.isConsumed()) {
                continue;
            }
            if (e.isMouseEvent()) {
                float[] n = normalized(e.getX(), e.getY(), new float[]{drawX, drawY, drawW, drawH});
                aimX = n[0];
                aimY = n[1];
                if (!e.isMouseMoveEvent()) {
                    e.consume();
                }
                continue;
            }
            if (e.isKeyDownEvent() && e.getEventValue() == Keyboard.KEY_TAB) {
                e.consume();
                hidden();
                if (onTab != null) {
                    onTab.run();
                }
                return;
            }
            if (e.isKeyDownEvent() && e.getEventValue() == Keyboard.KEY_ESCAPE) {
                e.consume();
                hidden();
                if (onEscape != null) {
                    onEscape.run();
                }
                return;
            }
        }
        // The pilot input reads this frame's events in advance(), then nobody else may have them.
        pendingEvents = List.copyOf(events);
        for (InputEventAPI e : events) {
            if (!e.isConsumed() && (e.isKeyboardEvent() || (e.isMouseEvent() && !e.isMouseMoveEvent()))) {
                e.consume();
            }
        }
    }

    private void hidden() {
        Input in = input;
        if (in != null) {
            try {
                in.onHidden();
            } catch (RuntimeException | LinkageError ignored) {
                // best effort: the fighter's remote pilot also goes stale on its own
            }
        }
    }

    @Override
    public void buttonPressed(Object buttonId) {
        // no vanilla buttons
    }

    /** Frees the texture. GL thread; safe to call twice. */
    public void release() {
        hidden();
        if (texture != 0) {
            try {
                GL11.glDeleteTextures(texture);
            } catch (Throwable ex) {
                CoopLog.warn(JointStreamPanel.class, "Coop battle stream could not free its texture", ex);
            }
        }
        texture = 0;
        texW = texH = 0;
        uploadedVersion = -1;
        upload = null;
        uploadInts = null;
    }

    // ---- GL ------------------------------------------------------------------------------------

    private void uploadTexture(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        boolean bgr = image.getType() == BufferedImage.TYPE_3BYTE_BGR
                && image.getRaster().getDataBuffer() instanceof DataBufferByte;
        int savedTexture = GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D);
        int savedAlign = GL11.glGetInteger(GL11.GL_UNPACK_ALIGNMENT);
        int savedRowLength = GL11.glGetInteger(GL11.GL_UNPACK_ROW_LENGTH);
        boolean pbo = pboCapable();
        int savedUnpack = pbo ? GL11.glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING) : 0;
        try {
            if (savedUnpack != 0) {
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, 0);
            }
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, 1);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, 0);
            if (texture == 0) {
                texture = GL11.glGenTextures();
            }
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, texture);
            boolean fresh = texW != w || texH != h;
            if (fresh) {
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MIN_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_MAG_FILTER, GL11.GL_LINEAR);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_S, GL12.GL_CLAMP_TO_EDGE);
                GL11.glTexParameteri(GL11.GL_TEXTURE_2D, GL11.GL_TEXTURE_WRAP_T, GL12.GL_CLAMP_TO_EDGE);
            }
            if (bgr) {
                byte[] data = ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
                if (upload == null || upload.capacity() < data.length) {
                    upload = BufferUtils.createByteBuffer(data.length);
                }
                upload.clear();
                upload.put(data, 0, Math.min(data.length, w * h * 3));
                upload.flip();
                if (fresh) {
                    GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, w, h, 0, GL12.GL_BGR,
                            GL11.GL_UNSIGNED_BYTE, upload);
                } else {
                    GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, w, h, GL12.GL_BGR, GL11.GL_UNSIGNED_BYTE, upload);
                }
            } else {
                int[] argb = image.getRGB(0, 0, w, h, null, 0, w);
                if (uploadInts == null || uploadInts.capacity() < argb.length) {
                    uploadInts = BufferUtils.createIntBuffer(argb.length);
                }
                uploadInts.clear();
                uploadInts.put(argb);
                uploadInts.flip();
                if (fresh) {
                    GL11.glTexImage2D(GL11.GL_TEXTURE_2D, 0, GL11.GL_RGB8, w, h, 0, GL12.GL_BGRA,
                            GL12.GL_UNSIGNED_INT_8_8_8_8_REV, uploadInts);
                } else {
                    GL11.glTexSubImage2D(GL11.GL_TEXTURE_2D, 0, 0, 0, w, h, GL12.GL_BGRA,
                            GL12.GL_UNSIGNED_INT_8_8_8_8_REV, uploadInts);
                }
            }
            texW = w;
            texH = h;
        } finally {
            GL11.glBindTexture(GL11.GL_TEXTURE_2D, savedTexture);
            GL11.glPixelStorei(GL11.GL_UNPACK_ALIGNMENT, savedAlign);
            GL11.glPixelStorei(GL11.GL_UNPACK_ROW_LENGTH, savedRowLength);
            if (savedUnpack != 0) {
                GL15.glBindBuffer(GL21.GL_PIXEL_UNPACK_BUFFER, savedUnpack);
            }
        }
    }

    private static boolean pboCapable() {
        try {
            return GLContext.getCapabilities().OpenGL21;
        } catch (Throwable ex) {
            return false;
        }
    }

    /** Row 0 of the texture is the top of the picture, so the top edge samples t = 0. */
    private static void quad(float x, float y, float w, float h, boolean textured) {
        GL11.glBegin(GL11.GL_QUADS);
        if (textured) {
            GL11.glTexCoord2f(0f, 1f);
        }
        GL11.glVertex2f(x, y);
        if (textured) {
            GL11.glTexCoord2f(1f, 1f);
        }
        GL11.glVertex2f(x + w, y);
        if (textured) {
            GL11.glTexCoord2f(1f, 0f);
        }
        GL11.glVertex2f(x + w, y + h);
        if (textured) {
            GL11.glTexCoord2f(0f, 0f);
        }
        GL11.glVertex2f(x, y + h);
        GL11.glEnd();
    }
}
