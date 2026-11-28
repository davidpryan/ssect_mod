package coop.joint;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.ByteArrayInputStream;
import java.util.Iterator;

/**
 * JPEG in and out of memory for the battle stream, with {@code javax.imageio} (the script
 * classloader allows it). Images are {@link BufferedImage#TYPE_3BYTE_BGR}: the JPEG writer encodes
 * that about twice as fast as packed ints (3.2 ms against 6 to 7 ms for 960x540 in the cloud), the
 * reader decodes into it, and OpenGL reads and writes it directly as {@code GL_BGR}.
 *
 * <p>Streams are {@code MemoryCache*} on purpose: ImageIO's one-call read and its stream factories
 * use a temporary file per call while ImageIO's disk cache is on, which it is by default.
 *
 * <p>One instance per thread; it reuses its image, buffer and codec objects between frames.
 */
public final class JointJpeg {

    private ImageWriter writer;
    private ImageWriteParam writeParam;
    private ImageReader reader;
    private final JointByteSink sink = new JointByteSink(256 * 1024);
    private BufferedImage encodeImage;
    private BufferedImage decodeImage;

    /** The image to fill before {@link #encode}: {@code width x height}, BGR bytes, top row first. */
    public BufferedImage encodeTarget(int width, int height) {
        if (encodeImage == null || encodeImage.getWidth() != width || encodeImage.getHeight() != height) {
            encodeImage = new BufferedImage(width, height, BufferedImage.TYPE_3BYTE_BGR);
        }
        return encodeImage;
    }

    /** The BGR bytes behind {@link #encodeTarget}: row 0 is the top of the picture. */
    public static byte[] bgr(BufferedImage image) {
        return ((DataBufferByte) image.getRaster().getDataBuffer()).getData();
    }

    /**
     * Encodes the {@link #encodeTarget} image.
     *
     * @return the sink holding the JPEG (valid until the next call), or null if encoding failed
     */
    public JointByteSink encode(float quality) throws Exception {
        if (encodeImage == null) {
            return null;
        }
        if (writer == null) {
            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
            if (!writers.hasNext()) {
                throw new IllegalStateException("no JPEG writer in this Java runtime");
            }
            writer = writers.next();
            writeParam = writer.getDefaultWriteParam();
            writeParam.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
        }
        writeParam.setCompressionQuality(Math.max(0.05f, Math.min(1f, quality)));
        sink.reset();
        MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(sink);
        try {
            writer.setOutput(out);
            writer.write(null, new IIOImage(encodeImage, null, null), writeParam);
        } finally {
            try {
                out.close(); // flushes into the sink; does not close the sink
            } catch (Exception ignored) {
                // nothing left to save
            }
            writer.setOutput(null);
        }
        return sink.overflowed() || sink.size() == 0 ? null : sink;
    }

    /**
     * Decodes one JPEG. The result is reused by the next call when the size is the same, and is
     * normally {@link BufferedImage#TYPE_3BYTE_BGR}; the caller must handle any other type.
     */
    public BufferedImage decode(byte[] jpeg) throws Exception {
        if (jpeg == null || jpeg.length == 0) {
            return null;
        }
        if (reader == null) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("jpeg");
            if (!readers.hasNext()) {
                throw new IllegalStateException("no JPEG reader in this Java runtime");
            }
            reader = readers.next();
        }
        if (decodeImage != null) {
            try {
                return read(jpeg, decodeImage);
            } catch (Exception incompatible) {
                decodeImage = null; // a fresh stream and a fresh image below
            }
        }
        decodeImage = read(jpeg, null);
        return decodeImage;
    }

    /** One read on its own stream; {@code into} is used only when it has the frame's size. */
    private BufferedImage read(byte[] jpeg, BufferedImage into) throws Exception {
        MemoryCacheImageInputStream in = new MemoryCacheImageInputStream(new ByteArrayInputStream(jpeg));
        try {
            reader.setInput(in, true, true);
            if (into != null && into.getWidth() == reader.getWidth(0) && into.getHeight() == reader.getHeight(0)) {
                ImageReadParam param = reader.getDefaultReadParam();
                param.setDestination(into);
                return reader.read(0, param);
            }
            if (into != null) {
                throw new IllegalArgumentException("frame size changed");
            }
            return reader.read(0);
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
                // memory only
            }
            reader.setInput(null);
        }
    }
}
