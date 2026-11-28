package coop.joint;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Wire text for orders and their acknowledgements: one line each, {@code |}-separated through
 * {@link CoopDelimited} so it rides inside one string field of the flat reliable envelope.
 *
 * <pre>
 * JO1|seq|issuer|type|targetKind|targetRef|x|y|arg|subject...
 * JA1|seq|issuer|accepted|reason|applied|cpLeft
 * </pre>
 *
 * Decoding never throws: anything unreadable is {@code null}.
 */
public final class JointOrderCodec {

    public static final String ORDER_TAG = "JO1";
    public static final String ACK_TAG = "JA1";
    private static final int ORDER_FIXED_FIELDS = 9;

    private JointOrderCodec() {
    }

    /** Acknowledgement of one order, sent back to the issuer. {@code cpLeft} is -1 when not metered. */
    public record Ack(long seq, JointSeat issuer, boolean accepted, JointRejectReason reason, int applied,
                      int cpLeft) {
        public Ack {
            reason = reason == null ? JointRejectReason.MALFORMED : reason;
        }
    }

    public static String encode(JointOrder order) {
        StringBuilder out = new StringBuilder(64);
        out.append(ORDER_TAG);
        field(out, Long.toString(order.seq()));
        field(out, order.issuer() == null ? "" : order.issuer().name());
        field(out, order.type().name());
        field(out, order.targetKind().name());
        field(out, order.targetRef());
        field(out, number(order.x()));
        field(out, number(order.y()));
        field(out, order.arg());
        for (String subject : order.subjects()) {
            field(out, subject);
        }
        return out.toString();
    }

    public static JointOrder decode(String line) {
        if (line == null || !line.startsWith(ORDER_TAG + "|")) {
            return null;
        }
        try {
            List<String> parts = CoopDelimited.split(line);
            if (parts.size() < ORDER_FIXED_FIELDS || !ORDER_TAG.equals(parts.get(0))) {
                return null;
            }
            long seq = Long.parseLong(parts.get(1));
            JointSeat issuer = JointSeat.parse(parts.get(2));
            JointOrderType type = JointOrderType.parse(parts.get(3));
            JointTargetKind kind = JointTargetKind.valueOf(parts.get(4));
            if (issuer == null || type == null) {
                return null;
            }
            float x = Float.parseFloat(parts.get(6));
            float y = Float.parseFloat(parts.get(7));
            List<String> subjects = new ArrayList<>();
            for (int i = ORDER_FIXED_FIELDS; i < parts.size(); i++) {
                if (!parts.get(i).isEmpty()) {
                    subjects.add(parts.get(i));
                }
            }
            return new JointOrder(seq, issuer, type, subjects, kind, parts.get(5), x, y, parts.get(8));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    public static String encodeAck(Ack ack) {
        StringBuilder out = new StringBuilder(40);
        out.append(ACK_TAG);
        field(out, Long.toString(ack.seq()));
        field(out, ack.issuer() == null ? "" : ack.issuer().name());
        field(out, ack.accepted() ? "1" : "0");
        field(out, ack.reason().name());
        field(out, Integer.toString(ack.applied()));
        field(out, Integer.toString(ack.cpLeft()));
        return out.toString();
    }

    public static Ack decodeAck(String line) {
        if (line == null || !line.startsWith(ACK_TAG + "|")) {
            return null;
        }
        try {
            List<String> parts = CoopDelimited.split(line);
            if (parts.size() < 7) {
                return null;
            }
            return new Ack(Long.parseLong(parts.get(1)), JointSeat.parse(parts.get(2)), "1".equals(parts.get(3)),
                    JointRejectReason.parse(parts.get(4)), Integer.parseInt(parts.get(5)),
                    Integer.parseInt(parts.get(6)));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private static void field(StringBuilder out, String value) {
        out.append('|').append(CoopDelimited.field(value));
    }

    static String number(float value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e7f) {
            return Long.toString((long) value);
        }
        return String.format(Locale.ROOT, "%.1f", value);
    }
}
