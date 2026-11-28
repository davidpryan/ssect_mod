package coop.joint;

/**
 * Suggested wire messages for the main mod's {@code CoopMessages.Type}. Every body is one string
 * field ({@code "body"}) holding the text the named codec writes, so the flat envelope parser needs
 * nothing new. Each new type needs its rows in the eight policy tables, as usual.
 *
 * <table>
 *   <caption>Messages</caption>
 *   <tr><th>Type</th><th>Direction</th><th>Delivery</th><th>Body</th></tr>
 *   <tr><td>{@value #JOINT_ORDER}</td><td>partner to fighter, during combat</td><td>reliable, in order;
 *       must be drained from the combat frame</td><td>{@link JointOrderCodec#encode}, or a
 *       {@link JointMapWatch} or {@link JointViewWatch} line saying whether the partner's map or
 *       battle view is open, a {@link JointStreamWatch} line saying whether the partner's battle
 *       stream is open and which frame it showed last, a {@link JointPilotInput} line (the partner's
 *       keys and mouse), or a
 *       {@link JoinBattleWire} request to fly a ship of the battle</td></tr>
 *   <tr><td>{@value #JOINT_ORDER_ACK}</td><td>fighter to partner</td><td>reliable</td>
 *       <td>{@link JointOrderCodec#encodeAck}</td></tr>
 *   <tr><td>{@value #JOINT_TACTICAL}</td><td>fighter to partner, about 7 Hz while the partner's map is
 *       open and 1 Hz otherwise</td><td>latest wins, may drop
 *       (TCP is fine at about 10 KB a frame; or append to BATTLE_STATUS)</td>
 *       <td>{@link JointTacticalSnapshot#encode}</td></tr>
 *   <tr><td>{@value #JOINT_VIEW}</td><td>fighter to partner, about 20 Hz and only while the partner's
 *       battle view is open</td><td>latest wins, may drop</td><td>{@link JointViewFrame#encode}</td></tr>
 *   <tr><td>{@value #JOINT_FLEET_REQUEST}</td><td>either way, campaign</td><td>reliable</td>
 *       <td>{@link JointFleetRequest#encode}</td></tr>
 *   <tr><td>{@value #JOINT_FLEET_REPLY}</td><td>either way, campaign</td><td>reliable</td>
 *       <td>{@link JointFleetRequest#encodeReply}</td></tr>
 *   <tr><td>{@value #JOINT_DOCTRINE}</td><td>guest to host, campaign</td><td>latest wins: coalesced,
 *       plain TCP, survives a drop</td><td>the whole doctrine, {@link JointDoctrine#encode} ("" clears
 *       it)</td></tr>
 *   <tr><td>{@value #JOINT_FRAME}</td><td>fighter to partner, during combat, only while the partner's
 *       battle stream is open</td><td>latest wins: coalesced, plain TCP, never replayed; at most
 *       {@link JointStreamSettings#inFlight} frames unacknowledged</td>
 *       <td>{@link JointFrameCodec#encode}: a JPEG of the fighter's screen</td></tr>
 * </table>
 *
 * The doctrine itself is an ordinary host policy option ({@link JointDoctrine#KEY}): the host edits
 * it directly, and {@code OPTIONS_SNAPSHOT} carries it to the guest. {@value #JOINT_DOCTRINE} is
 * only how a guest's edit reaches the host (design J8, {@link JointDoctrineEdit}).
 */
public final class JointWire {

    public static final String JOINT_ORDER = "JOINT_ORDER";
    public static final String JOINT_ORDER_ACK = "JOINT_ORDER_ACK";
    public static final String JOINT_TACTICAL = "JOINT_TACTICAL";
    public static final String JOINT_VIEW = "JOINT_VIEW";
    public static final String JOINT_FLEET_REQUEST = "JOINT_FLEET_REQUEST";
    public static final String JOINT_FLEET_REPLY = "JOINT_FLEET_REPLY";
    public static final String JOINT_DOCTRINE = "JOINT_DOCTRINE";
    public static final String JOINT_FRAME = "JOINT_FRAME";
    public static final String BODY_FIELD = "body";

    private JointWire() {
    }
}
