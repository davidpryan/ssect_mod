package coop.joint;

import coop.util.CoopLog;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.ARBFramebufferObject;
import org.lwjgl.opengl.ContextCapabilities;
import org.lwjgl.opengl.EXTFramebufferBlit;
import org.lwjgl.opengl.EXTFramebufferObject;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLContext;

import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;

/**
 * Reads the fighting machine's screen, scaled down, for the battle stream. GL thread only (the
 * combat plugin's {@code renderInUICoords}).
 *
 * <p>One grab: remember every binding it touches; blit the currently bound read framebuffer
 * (GraphicsLib may render through its own) into a small renderbuffer with {@code GL_LINEAR}; read
 * that back as {@code GL_BGR} bytes; restore everything. If the scaled blit is refused (a
 * multisampled source cannot be scaled in one blit), it switches for good to a full-size resolve
 * first. With {@code pbo} on, the read goes into a pixel buffer object and is collected on the next
 * frame instead of stalling this one.
 *
 * <p>Any GL failure turns the grab off for the rest of the battle with one log line, and
 * {@link #failure()} says why, so the partner's view can show it.
 */
public final class JointScreenGrab {

    private enum Api { EXT, ARB, CORE }

    private static final int GL_PIXEL_PACK_BUFFER_BINDING = 0x88ED;

    private final boolean pboWanted;
    private final String logName;
    private Api api;
    private boolean pboAvailable;
    private boolean checked;
    private String failure;
    private boolean resolveFirst;

    private int smallFbo;
    private int smallRbo;
    private int smallW;
    private int smallH;
    private int bigFbo;
    private int bigRbo;
    private int bigW;
    private int bigH;
    private ByteBuffer pixels;
    private final IntBuffer viewport = BufferUtils.createIntBuffer(16);

    private int pbo;
    private int pboBytes;
    private boolean grabPending;
    private int pendingW;
    private int pendingH;
    private int pendingSourceW;
    private int pendingSourceH;
    private long pendingAtMillis;

    private int sourceW;
    private int sourceH;
    private int frameW;
    private int frameH;
    private long grabbedAtMillis;
    private boolean loggedFirst;

    public JointScreenGrab(boolean pbo) {
        this(pbo, "Coop battle stream");
    }

    /** {@code logName} leads this grab's log lines (the test runner's screenshots use their own). */
    public JointScreenGrab(boolean pbo, String logName) {
        this.pboWanted = pbo;
        this.logName = logName == null || logName.isBlank() ? "Coop battle stream" : logName;
    }

    /** Why grabbing stopped for this battle, or null while it works. */
    public String failure() {
        return failure;
    }

    /** The size of the last frame {@link #collect} returned. */
    public int width() {
        return frameW;
    }

    public int height() {
        return frameH;
    }

    /** The screen size, in pixels, of the last frame {@link #collect} returned. */
    public int sourceWidth() {
        return sourceW;
    }

    public int sourceHeight() {
        return sourceH;
    }

    /** Wall clock of the moment the last returned frame was on screen. */
    public long grabbedAtMillis() {
        return grabbedAtMillis;
    }

    /** True while a started grab is waiting to be collected (one frame later with a PBO). */
    public boolean pending() {
        return grabPending;
    }

    /**
     * Starts a grab of the current screen, at most {@code settings.width} wide. Without a PBO the
     * picture is ready at once and this returns true; with one, it is ready on the next
     * {@link #collect}. False if nothing was started.
     */
    public boolean start(JointStreamSettings settings, long nowMillis) {
        if (failure != null || grabPending || !ensureCapabilities()) {
            return false;
        }
        int[] source = sourceViewport();
        if (source == null) {
            return false;
        }
        int[] size = settings.captureSize(source[2], source[3]);
        int w = size[0];
        int h = size[1];
        if (w < 2 || h < 2) {
            return false;
        }
        State saved = State.save(api, pboAvailable);
        try {
            if (!ensureSmall(w, h)) {
                return false;
            }
            clearErrors();
            boolean ok = blitToSmall(saved.readFbo, source);
            if (!ok) {
                return false;
            }
            bind(readTarget(), smallFbo);
            GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
            GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
            int bytes = w * h * 3;
            boolean usePbo = pboWanted && pboAvailable;
            if (usePbo) {
                if (pbo == 0) {
                    pbo = GL15.glGenBuffers();
                }
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo);
                if (pboBytes != bytes) {
                    GL15.glBufferData(GL21.GL_PIXEL_PACK_BUFFER, bytes, GL15.GL_STREAM_READ);
                    pboBytes = bytes;
                }
                GL11.glReadPixels(0, 0, w, h, GL12.GL_BGR, GL11.GL_UNSIGNED_BYTE, 0L);
            } else {
                if (saved.packBuffer != 0) {
                    GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
                }
                if (pixels == null || pixels.capacity() < bytes) {
                    pixels = BufferUtils.createByteBuffer(bytes);
                }
                pixels.clear();
                pixels.limit(bytes);
                GL11.glReadPixels(0, 0, w, h, GL12.GL_BGR, GL11.GL_UNSIGNED_BYTE, pixels);
            }
            int error = GL11.glGetError();
            if (error != GL11.GL_NO_ERROR) {
                fail("glReadPixels failed (GL error 0x" + Integer.toHexString(error) + ")", null);
                return false;
            }
            pendingW = w;
            pendingH = h;
            pendingSourceW = source[2];
            pendingSourceH = source[3];
            pendingAtMillis = nowMillis;
            grabPending = true;
            if (!loggedFirst) {
                loggedFirst = true;
                CoopLog.info(JointScreenGrab.class, logName + ": grabbing " + source[2] + "x" + source[3]
                        + " at " + source[0] + "," + source[1] + " (read framebuffer " + saved.readFbo + ", " + api
                        + (resolveFirst ? ", resolve first" : "") + (usePbo ? ", PBO" : "") + "; window "
                        + displaySize() + ") into " + w + "x" + h);
            }
            return !usePbo;
        } catch (Throwable ex) {
            fail("the grab threw " + ex.getClass().getSimpleName(), ex);
            return false;
        } finally {
            saved.restore(api, pboAvailable);
        }
    }

    /**
     * Copies the started grab into {@code image} (which must be {@code w x h} BGR, see
     * {@link JointJpeg#encodeTarget}), top row first. GL thread. False if nothing is ready.
     */
    public boolean collect(JointJpeg jpeg) {
        if (!grabPending || failure != null) {
            return false;
        }
        int w = pendingW;
        int h = pendingH;
        int rowBytes = w * 3;
        BufferedImage image = jpeg.encodeTarget(w, h);
        byte[] out = JointJpeg.bgr(image);
        boolean usePbo = pboWanted && pboAvailable;
        try {
            ByteBuffer src;
            int savedPack = 0;
            if (usePbo) {
                savedPack = GL11.glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, pbo);
                src = GL15.glMapBuffer(GL21.GL_PIXEL_PACK_BUFFER, GL15.GL_READ_ONLY, (long) rowBytes * h, null);
                if (src == null) {
                    GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, savedPack);
                    fail("glMapBuffer returned nothing", null);
                    return false;
                }
            } else {
                src = pixels;
            }
            try {
                // GL's first row is the bottom of the screen.
                for (int y = 0; y < h; y++) {
                    src.position((h - 1 - y) * rowBytes);
                    src.get(out, y * rowBytes, rowBytes);
                }
            } finally {
                if (usePbo) {
                    GL15.glUnmapBuffer(GL21.GL_PIXEL_PACK_BUFFER);
                    GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, savedPack);
                }
            }
            sourceW = pendingSourceW;
            sourceH = pendingSourceH;
            frameW = w;
            frameH = h;
            grabbedAtMillis = pendingAtMillis;
            return true;
        } catch (Throwable ex) {
            fail("reading the grab threw " + ex.getClass().getSimpleName(), ex);
            return false;
        } finally {
            grabPending = false;
        }
    }

    /** Frees the GL objects. GL thread; safe to call twice. */
    public void release() {
        try {
            if (smallFbo != 0 || bigFbo != 0) {
                deleteFbo(smallFbo, smallRbo);
                deleteFbo(bigFbo, bigRbo);
            }
            if (pbo != 0) {
                GL15.glDeleteBuffers(pbo);
            }
        } catch (Throwable ex) {
            CoopLog.warn(JointScreenGrab.class, logName + " could not free its GL objects", ex);
        }
        smallFbo = smallRbo = bigFbo = bigRbo = pbo = 0;
        smallW = smallH = bigW = bigH = pboBytes = 0;
        grabPending = false;
        pixels = null;
    }

    // ---- internals -------------------------------------------------------------------------------

    private boolean ensureCapabilities() {
        if (checked) {
            return api != null;
        }
        checked = true;
        try {
            ContextCapabilities caps = GLContext.getCapabilities();
            if (caps.GL_EXT_framebuffer_object && caps.GL_EXT_framebuffer_blit) {
                api = Api.EXT;
            } else if (caps.GL_ARB_framebuffer_object) {
                api = Api.ARB;
            } else if (caps.OpenGL30) {
                api = Api.CORE;
            }
            pboAvailable = caps.OpenGL21 || caps.GL_ARB_pixel_buffer_object;
            if (api == null || !caps.OpenGL12) {
                api = null;
                fail("this graphics driver has no framebuffer blit", null);
                return false;
            }
            return true;
        } catch (Throwable ex) {
            api = null;
            fail("no GL capabilities", ex);
            return false;
        }
    }

    /** The window as LWJGL reports it, for the first log line: a mismatch with the viewport shows there. */
    private static String displaySize() {
        try {
            return org.lwjgl.opengl.Display.getWidth() + "x" + org.lwjgl.opengl.Display.getHeight() + " x"
                    + org.lwjgl.opengl.Display.getPixelScaleFactor();
        } catch (Throwable ex) {
            return "unknown";
        }
    }

    /**
     * {x, y, width, height} of what is on screen, in pixels, or null. The engine's viewport while
     * the UI draws covers the whole drawable (pixels, so twice the window size on a Retina screen);
     * the first log line prints it next to the window size in case a driver says otherwise.
     */
    private int[] sourceViewport() {
        viewport.clear();
        GL11.glGetInteger(GL11.GL_VIEWPORT, viewport);
        int x = viewport.get(0);
        int y = viewport.get(1);
        int w = viewport.get(2);
        int h = viewport.get(3);
        if (w < 16 || h < 16 || w > 16384 || h > 16384) {
            return null;
        }
        return new int[]{x, y, w, h};
    }

    private boolean ensureSmall(int w, int h) {
        if (smallFbo != 0 && smallW == w && smallH == h) {
            return true;
        }
        deleteFbo(smallFbo, smallRbo);
        int[] made = makeFbo(w, h);
        if (made == null) {
            smallFbo = smallRbo = 0;
            return false;
        }
        smallFbo = made[0];
        smallRbo = made[1];
        smallW = w;
        smallH = h;
        return true;
    }

    private boolean ensureBig(int w, int h) {
        if (bigFbo != 0 && bigW == w && bigH == h) {
            return true;
        }
        deleteFbo(bigFbo, bigRbo);
        int[] made = makeFbo(w, h);
        if (made == null) {
            bigFbo = bigRbo = 0;
            return false;
        }
        bigFbo = made[0];
        bigRbo = made[1];
        bigW = w;
        bigH = h;
        return true;
    }

    private boolean blitToSmall(int sourceFbo, int[] src) {
        int x0 = src[0];
        int y0 = src[1];
        int x1 = src[0] + src[2];
        int y1 = src[1] + src[3];
        if (!resolveFirst) {
            bind(readTarget(), sourceFbo);
            bind(drawTarget(), smallFbo);
            blit(x0, y0, x1, y1, smallW, smallH, GL11.GL_LINEAR);
            int error = GL11.glGetError();
            if (error == GL11.GL_NO_ERROR) {
                return true;
            }
            resolveFirst = true;
            CoopLog.info(JointScreenGrab.class, logName + ": scaled blit refused (GL error 0x"
                    + Integer.toHexString(error) + "); resolving at full size first from now on");
        }
        if (!ensureBig(src[2], src[3])) {
            return false;
        }
        bind(readTarget(), sourceFbo);
        bind(drawTarget(), bigFbo);
        blit(x0, y0, x1, y1, src[2], src[3], GL11.GL_NEAREST);
        bind(readTarget(), bigFbo);
        bind(drawTarget(), smallFbo);
        blit(0, 0, src[2], src[3], smallW, smallH, GL11.GL_LINEAR);
        int error = GL11.glGetError();
        if (error != GL11.GL_NO_ERROR) {
            fail("framebuffer blit failed (GL error 0x" + Integer.toHexString(error) + ")", null);
            return false;
        }
        return true;
    }

    private void blit(int x0, int y0, int x1, int y1, int dw, int dh, int filter) {
        switch (api) {
            case EXT -> EXTFramebufferBlit.glBlitFramebufferEXT(x0, y0, x1, y1, 0, 0, dw, dh,
                    GL11.GL_COLOR_BUFFER_BIT, filter);
            case ARB -> ARBFramebufferObject.glBlitFramebuffer(x0, y0, x1, y1, 0, 0, dw, dh,
                    GL11.GL_COLOR_BUFFER_BIT, filter);
            case CORE -> GL30.glBlitFramebuffer(x0, y0, x1, y1, 0, 0, dw, dh, GL11.GL_COLOR_BUFFER_BIT, filter);
        }
    }

    /** {fbo, renderbuffer}, or null if the driver refused. Leaves both bindings changed: callers restore. */
    private int[] makeFbo(int w, int h) {
        int fbo;
        int rbo;
        int status;
        switch (api) {
            case EXT -> {
                fbo = EXTFramebufferObject.glGenFramebuffersEXT();
                rbo = EXTFramebufferObject.glGenRenderbuffersEXT();
                EXTFramebufferObject.glBindRenderbufferEXT(EXTFramebufferObject.GL_RENDERBUFFER_EXT, rbo);
                EXTFramebufferObject.glRenderbufferStorageEXT(EXTFramebufferObject.GL_RENDERBUFFER_EXT, GL11.GL_RGBA8, w, h);
                EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT, fbo);
                EXTFramebufferObject.glFramebufferRenderbufferEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT,
                        EXTFramebufferObject.GL_COLOR_ATTACHMENT0_EXT, EXTFramebufferObject.GL_RENDERBUFFER_EXT, rbo);
                status = EXTFramebufferObject.glCheckFramebufferStatusEXT(EXTFramebufferObject.GL_FRAMEBUFFER_EXT);
            }
            default -> {
                fbo = api == Api.ARB ? ARBFramebufferObject.glGenFramebuffers() : GL30.glGenFramebuffers();
                rbo = api == Api.ARB ? ARBFramebufferObject.glGenRenderbuffers() : GL30.glGenRenderbuffers();
                if (api == Api.ARB) {
                    ARBFramebufferObject.glBindRenderbuffer(ARBFramebufferObject.GL_RENDERBUFFER, rbo);
                    ARBFramebufferObject.glRenderbufferStorage(ARBFramebufferObject.GL_RENDERBUFFER, GL11.GL_RGBA8, w, h);
                    ARBFramebufferObject.glBindFramebuffer(ARBFramebufferObject.GL_FRAMEBUFFER, fbo);
                    ARBFramebufferObject.glFramebufferRenderbuffer(ARBFramebufferObject.GL_FRAMEBUFFER,
                            ARBFramebufferObject.GL_COLOR_ATTACHMENT0, ARBFramebufferObject.GL_RENDERBUFFER, rbo);
                    status = ARBFramebufferObject.glCheckFramebufferStatus(ARBFramebufferObject.GL_FRAMEBUFFER);
                } else {
                    GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, rbo);
                    GL30.glRenderbufferStorage(GL30.GL_RENDERBUFFER, GL11.GL_RGBA8, w, h);
                    GL30.glBindFramebuffer(GL30.GL_FRAMEBUFFER, fbo);
                    GL30.glFramebufferRenderbuffer(GL30.GL_FRAMEBUFFER, GL30.GL_COLOR_ATTACHMENT0,
                            GL30.GL_RENDERBUFFER, rbo);
                    status = GL30.glCheckFramebufferStatus(GL30.GL_FRAMEBUFFER);
                }
            }
        }
        // FRAMEBUFFER_COMPLETE has the same value (0x8CD5) in all three APIs.
        if (status != GL30.GL_FRAMEBUFFER_COMPLETE) {
            deleteFbo(fbo, rbo);
            fail("the driver refused a " + w + "x" + h + " framebuffer (status 0x" + Integer.toHexString(status) + ")", null);
            return null;
        }
        return new int[]{fbo, rbo};
    }

    private void deleteFbo(int fbo, int rbo) {
        if (api == null) {
            return;
        }
        switch (api) {
            case EXT -> {
                if (fbo != 0) {
                    EXTFramebufferObject.glDeleteFramebuffersEXT(fbo);
                }
                if (rbo != 0) {
                    EXTFramebufferObject.glDeleteRenderbuffersEXT(rbo);
                }
            }
            case ARB -> {
                if (fbo != 0) {
                    ARBFramebufferObject.glDeleteFramebuffers(fbo);
                }
                if (rbo != 0) {
                    ARBFramebufferObject.glDeleteRenderbuffers(rbo);
                }
            }
            case CORE -> {
                if (fbo != 0) {
                    GL30.glDeleteFramebuffers(fbo);
                }
                if (rbo != 0) {
                    GL30.glDeleteRenderbuffers(rbo);
                }
            }
        }
    }

    private int readTarget() {
        return api == Api.EXT ? EXTFramebufferBlit.GL_READ_FRAMEBUFFER_EXT : GL30.GL_READ_FRAMEBUFFER;
    }

    private int drawTarget() {
        return api == Api.EXT ? EXTFramebufferBlit.GL_DRAW_FRAMEBUFFER_EXT : GL30.GL_DRAW_FRAMEBUFFER;
    }

    private void bind(int target, int fbo) {
        switch (api) {
            case EXT -> EXTFramebufferObject.glBindFramebufferEXT(target, fbo);
            case ARB -> ARBFramebufferObject.glBindFramebuffer(target, fbo);
            case CORE -> GL30.glBindFramebuffer(target, fbo);
        }
    }

    private static void clearErrors() {
        for (int i = 0; i < 16 && GL11.glGetError() != GL11.GL_NO_ERROR; i++) {
            // someone else's error; not ours to report
        }
    }

    private void fail(String why, Throwable ex) {
        if (failure != null) {
            return;
        }
        failure = why;
        if (ex == null) {
            CoopLog.warn(JointScreenGrab.class, logName + " stopped: " + why);
        } else {
            CoopLog.warn(JointScreenGrab.class, logName + " stopped: " + why, ex);
        }
    }

    /** Every binding and switch a grab touches, put back exactly afterwards. */
    private record State(int readFbo, int drawFbo, int renderbuffer, int packAlignment, int packRowLength,
                         int packBuffer, boolean scissor) {

        static State save(Api api, boolean pbo) {
            int read;
            int draw;
            int rb;
            if (api == Api.EXT) {
                read = GL11.glGetInteger(EXTFramebufferBlit.GL_READ_FRAMEBUFFER_BINDING_EXT);
                draw = GL11.glGetInteger(EXTFramebufferBlit.GL_DRAW_FRAMEBUFFER_BINDING_EXT);
                rb = GL11.glGetInteger(EXTFramebufferObject.GL_RENDERBUFFER_BINDING_EXT);
            } else {
                read = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
                draw = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
                rb = GL11.glGetInteger(GL30.GL_RENDERBUFFER_BINDING);
            }
            int pack = pbo ? GL11.glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING) : 0;
            boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
            if (scissor) {
                GL11.glDisable(GL11.GL_SCISSOR_TEST); // a blit obeys the scissor box
            }
            return new State(read, draw, rb, GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT),
                    GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH), pack, scissor);
        }

        void restore(Api api, boolean pbo) {
            try {
                if (api == Api.EXT) {
                    EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferBlit.GL_READ_FRAMEBUFFER_EXT, readFbo);
                    EXTFramebufferObject.glBindFramebufferEXT(EXTFramebufferBlit.GL_DRAW_FRAMEBUFFER_EXT, drawFbo);
                    EXTFramebufferObject.glBindRenderbufferEXT(EXTFramebufferObject.GL_RENDERBUFFER_EXT, renderbuffer);
                } else if (api == Api.ARB) {
                    ARBFramebufferObject.glBindFramebuffer(ARBFramebufferObject.GL_READ_FRAMEBUFFER, readFbo);
                    ARBFramebufferObject.glBindFramebuffer(ARBFramebufferObject.GL_DRAW_FRAMEBUFFER, drawFbo);
                    ARBFramebufferObject.glBindRenderbuffer(ARBFramebufferObject.GL_RENDERBUFFER, renderbuffer);
                } else {
                    GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFbo);
                    GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFbo);
                    GL30.glBindRenderbuffer(GL30.GL_RENDERBUFFER, renderbuffer);
                }
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, packAlignment);
                GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, packRowLength);
                if (pbo) {
                    GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, packBuffer);
                }
                if (scissor) {
                    GL11.glEnable(GL11.GL_SCISSOR_TEST);
                }
            } catch (Throwable ex) {
                CoopLog.warn(JointScreenGrab.class, "Coop screen grab could not restore GL state", ex);
            }
        }
    }
}
