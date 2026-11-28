package coop.joint;

import java.io.OutputStream;

/**
 * A growing in-memory {@link OutputStream} for the JPEG encoder. The JDK's own byte-array output
 * stream is refused by the game's script classloader (it allows {@code OutputStream} itself), so
 * this is the few lines it would have given. Reused frame after frame: {@link #reset} keeps the buffer.
 */
public final class JointByteSink extends OutputStream {

    /** Far past any frame the stream sends; a runaway encoder stops here instead of eating the heap. */
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    private byte[] buffer;
    private int size;
    private boolean overflowed;

    public JointByteSink(int initialCapacity) {
        buffer = new byte[Math.max(16, initialCapacity)];
    }

    @Override
    public void write(int b) {
        if (ensure(1)) {
            buffer[size++] = (byte) b;
        }
    }

    @Override
    public void write(byte[] b, int off, int len) {
        if (b == null || off < 0 || len < 0 || off + len > b.length || len == 0) {
            return;
        }
        if (ensure(len)) {
            System.arraycopy(b, off, buffer, size, len);
            size += len;
        }
    }

    private boolean ensure(int more) {
        if (overflowed) {
            return false;
        }
        long want = (long) size + more;
        if (want > MAX_BYTES) {
            overflowed = true;
            return false;
        }
        if (want > buffer.length) {
            int next = (int) Math.min(MAX_BYTES, Math.max(want, (long) buffer.length * 2));
            byte[] grown = new byte[next];
            System.arraycopy(buffer, 0, grown, 0, size);
            buffer = grown;
        }
        return true;
    }

    public void reset() {
        size = 0;
        overflowed = false;
    }

    public int size() {
        return size;
    }

    /** True once a write would have passed {@link #MAX_BYTES}; the contents are then incomplete. */
    public boolean overflowed() {
        return overflowed;
    }

    /** The backing array; only the first {@link #size} bytes are meaningful. */
    public byte[] buffer() {
        return buffer;
    }

    public byte[] toByteArray() {
        byte[] out = new byte[size];
        System.arraycopy(buffer, 0, out, 0, size);
        return out;
    }
}
