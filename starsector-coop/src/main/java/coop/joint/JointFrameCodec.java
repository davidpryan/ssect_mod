package coop.joint;

import java.util.Base64;

/**
 * The {@link JointWire#JOINT_FRAME} body: one JPEG of the fighting machine's screen.
 *
 * <pre>JI1|seq|capturedAtMillis|width|height|sourceWidth|sourceHeight|encodeMillis|base64url(jpeg)</pre>
 *
 * {@code width x height} is the JPEG; {@code sourceWidth x sourceHeight} is the fighter's screen in
 * pixels, so the partner can map its mouse back onto the fighter's view. The JPEG is URL-safe
 * base64 without padding: no character in it needs a JSON escape, so the body costs the same on the
 * wire at both envelope levels. Bodies over {@link #MAX_BODY_CHARS} are refused at both ends, which
 * keeps every frame well inside the transport's 1 MiB frame cap.
 */
public final class JointFrameCodec {

    public static final String TAG = "JI1"; // JF1 is JointFleetRequest's
    public static final String NOTICE_TAG = "JI0";
    /** Leaves room for the two JSON envelopes inside {@code CoopNetService.MAX_FRAME_BYTES}. */
    public static final int MAX_BODY_CHARS = 900_000;
    public static final int MAX_SIDE = 4096;

    /** One decoded frame. {@code jpeg} is the raw JPEG file. */
    public record Frame(long seq, long capturedAtMillis, int width, int height, int sourceWidth, int sourceHeight,
                        int encodeMillis, byte[] jpeg) {
    }

    private JointFrameCodec() {
    }

    /** The body for one frame, or null if it would be too large to send. */
    public static String encode(long seq, long capturedAtMillis, int width, int height, int sourceWidth,
                                int sourceHeight, int encodeMillis, byte[] jpeg, int jpegLength) {
        if (jpeg == null || jpegLength <= 0 || jpegLength > jpeg.length) {
            return null;
        }
        byte[] exact = jpeg;
        if (jpegLength != jpeg.length) {
            exact = new byte[jpegLength];
            System.arraycopy(jpeg, 0, exact, 0, jpegLength);
        }
        String data = Base64.getUrlEncoder().withoutPadding().encodeToString(exact);
        StringBuilder out = new StringBuilder(data.length() + 96);
        out.append(TAG).append('|').append(seq).append('|').append(capturedAtMillis).append('|')
                .append(width).append('|').append(height).append('|')
                .append(sourceWidth).append('|').append(sourceHeight).append('|')
                .append(Math.max(0, encodeMillis)).append('|').append(data);
        return out.length() > MAX_BODY_CHARS ? null : out.toString();
    }

    /**
     * A frame-less body telling the partner why no frames are coming (the stream is off on the
     * fighting machine, or its grab failed): {@code JI0|reason}.
     */
    public static String encodeNotice(String reason) {
        String text = reason == null ? "" : reason.replace('\n', ' ').replace('\r', ' ');
        if (text.length() > 300) {
            text = text.substring(0, 300);
        }
        return NOTICE_TAG + "|" + text;
    }

    /** The reason in a notice body, or null if the body is not one. */
    public static String decodeNotice(String body) {
        if (body == null || !body.startsWith(NOTICE_TAG + "|") || body.length() > 400) {
            return null;
        }
        return body.substring(NOTICE_TAG.length() + 1).trim();
    }

    /** The header fields only (no base64 decode), or null. Cheap enough to run on every arrival. */
    public static Frame decodeHeader(String body) {
        return decode(body, false);
    }

    /** The whole frame, or null for anything unreadable. */
    public static Frame decode(String body) {
        return decode(body, true);
    }

    private static Frame decode(String body, boolean withImage) {
        if (body == null || body.length() > MAX_BODY_CHARS || !body.startsWith(TAG + "|")) {
            return null;
        }
        int[] cuts = new int[8];
        int at = TAG.length() - 1; // the first bar sits right after the tag
        for (int i = 0; i < cuts.length; i++) {
            int bar = body.indexOf('|', at + 1);
            if (bar < 0) {
                return null;
            }
            cuts[i] = bar;
            at = bar;
        }
        try {
            long seq = Long.parseLong(body.substring(cuts[0] + 1, cuts[1]));
            long captured = Long.parseLong(body.substring(cuts[1] + 1, cuts[2]));
            int width = Integer.parseInt(body.substring(cuts[2] + 1, cuts[3]));
            int height = Integer.parseInt(body.substring(cuts[3] + 1, cuts[4]));
            int sourceWidth = Integer.parseInt(body.substring(cuts[4] + 1, cuts[5]));
            int sourceHeight = Integer.parseInt(body.substring(cuts[5] + 1, cuts[6]));
            int encodeMillis = Integer.parseInt(body.substring(cuts[6] + 1, cuts[7]));
            if (seq <= 0L || !side(width) || !side(height) || sourceWidth < 0 || sourceHeight < 0
                    || sourceWidth > MAX_SIDE * 2 || sourceHeight > MAX_SIDE * 2) {
                return null;
            }
            byte[] jpeg = null;
            if (withImage) {
                jpeg = Base64.getUrlDecoder().decode(body.substring(cuts[7] + 1));
                if (jpeg.length < 4) {
                    return null;
                }
            }
            return new Frame(seq, captured, width, height, sourceWidth, sourceHeight, encodeMillis, jpeg);
        } catch (IllegalArgumentException ex) {
            // NumberFormatException is one; so is a bad base64 character
            return null;
        }
    }

    private static boolean side(int v) {
        return v > 0 && v <= MAX_SIDE;
    }
}
