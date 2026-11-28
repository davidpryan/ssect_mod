package coop.joint;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Join any battle: the words both machines and Cooperative Combat use. Pure, so every rule and every
 * line is unit-tested without the game.
 *
 * <p>When either player fights, the other may join by flying one ship of that battle as Cooperative
 * Combat's player 2 (through Parsec or Steam Remote Play, or at the same keyboard), whether or not
 * their own fleet is there. Four things travel:
 *
 * <table>
 *   <caption>Join lines</caption>
 *   <tr><th>Line</th><th>Where</th><th>Says</th></tr>
 *   <tr><td>{@code J|1|state|keys|points|maxPoints}</td><td>in every {@code BATTLE_STATUS}</td>
 *       <td>whether the fighting machine can hand a ship over ({@link CcState}), player 2's keys
 *       in words, side 0's deployment points</td></tr>
 *   <tr><td>{@code F|shipId|pilot|owner|hull}</td><td>same, one per own-side ship on the field</td>
 *       <td>who flies it ({@link Pilot}), whose fleet it is ({@link Owner}), its hull class</td></tr>
 *   <tr><td>{@code R|memberId|name|hull|owner|pilot|cost}</td><td>same, one per ship in reserve</td>
 *       <td>a reserve the joiner may deploy and fly</td></tr>
 *   <tr><td>{@code P|seq|state|shipId|name|text}</td><td>same, the newest request only</td>
 *       <td>how the joiner's last request went ({@link ResultState})</td></tr>
 *   <tr><td>{@code JP1|battleId|seq|kind|id}</td><td>a {@code JOINT_ORDER} body, joiner to
 *       fighter</td><td>fly this ship, deploy and fly this reserve, or let go</td></tr>
 * </table>
 *
 * <p>{@code CoopBattleStatus.decode} skips record types it does not know, so the extra lines cost an
 * older reader nothing, and an older fighter reads a {@code JP1} line as an order it cannot parse.
 *
 * <p>The hand-over to Cooperative Combat on the fighting machine goes through the combat engine's
 * custom data ({@link #PILOT_REQUEST_PREFIX}, {@link #PILOT_RESULT_PREFIX},
 * {@link #PILOTED_SHIP_PREFIX}, {@link #CC_PILOT_REQUESTS}); the fork's
 * {@code STARSECTOR_COOP_PAIRING.md} carries the same table and {@code CoopPartnerPilotTest} pins it.
 */
public final class JoinBattleWire {

    private JoinBattleWire() {
    }

    // ---- engine custom data: the contract with the Cooperative Combat fork --------------------------

    /** The fork, in {@code init}: {@code Boolean.TRUE} when it takes pilot requests. */
    public static final String CC_PILOT_REQUESTS = "coop.ccPilotRequests";
    /**
     * starsector-coop, plus the player number: {@code "<seq>|<shipId>"} asks Cooperative Combat
     * player N to fly that ship, {@code "<seq>|"} to let go of the one they fly. The fork removes it
     * once it has answered; a ship that has no AI yet (a reserve just spawned) waits a few frames.
     */
    public static final String PILOT_REQUEST_PREFIX = "coop.pilotRequest.p";
    /** The fork, plus the player number: {@code "<seq>|OK|<shipId>"} or {@code "<seq>|REFUSED|<reason>"}. */
    public static final String PILOT_RESULT_PREFIX = "coop.pilotResult.p";
    /** The fork, plus the player number, every frame: the id of the ship player N flies; absent when none. */
    public static final String PILOTED_SHIP_PREFIX = "coop.pilotedShip.p";

    /** The joiner is Cooperative Combat's player 2: the only player with keys by default. */
    public static final int JOIN_PLAYER = 2;

    /** How long the fighting machine waits for Cooperative Combat to answer one request. */
    public static final long ANSWER_TIMEOUT_MILLIS = 5_000L;

    // ---- line tags ---------------------------------------------------------------------------------

    static final String INFO_TAG = "J";
    static final String SHIP_TAG = "F";
    static final String RESERVE_TAG = "R";
    static final String RESULT_TAG = "P";
    public static final String REQUEST_TAG = "JP1";
    static final String INFO_VERSION = "1";

    /** Whether the fighting machine can hand a ship to the joiner. */
    public enum CcState {
        /** Cooperative Combat with pilot requests and player 2 keys. */
        READY,
        /** Cooperative Combat is running but too old to take pilot requests. */
        OLD,
        /** Cooperative Combat runs but player 2 has no keys set. */
        NO_PLAYER,
        /** Cooperative Combat is not enabled on the fighting machine. */
        OFF
    }

    /** Who flies a ship, or why nobody else may. */
    public enum Pilot {
        /** The joiner may take it. */
        OPEN,
        /** The fighting player flies it. */
        FIGHTER,
        /** The fighting player's flagship. */
        FLAGSHIP,
        /** Cooperative Combat player 2 flies it (the joiner, as a rule). */
        PLAYER_2,
        /** Cooperative Combat player 3 flies it. */
        PLAYER_3,
        /** Cooperative Combat flies it for a player this build cannot name. */
        PLAYER,
        /** A reserve that is mothballed or has no combat readiness. */
        NOT_READY,
        /** A reserve that would take side 0 past its deployment points. */
        NO_POINTS,
        /** Retreating, or everyone on this side is. */
        RETREATING,
        /** Anything else: another ally's ship, a station or module, a ship with no AI, a wreck. */
        NONE;

        static Pilot parse(String raw) {
            try {
                return Pilot.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (RuntimeException ex) {
                return NONE;
            }
        }
    }

    /** Whose fleet a ship belongs to, as the fighting machine sees it. */
    public enum Owner {
        /** The fighting player's own fleet. */
        FIGHTER,
        /** The joining player's fleet (their mirror fought as an ally). */
        PARTNER,
        /** Another fleet on the same side. */
        ALLY;

        static Owner parse(String raw) {
            try {
                return Owner.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (RuntimeException ex) {
                return ALLY;
            }
        }
    }

    /** How the joiner's newest request stands. */
    public enum ResultState {
        WORKING, OK, REFUSED, RELEASED;

        static ResultState parse(String raw) {
            try {
                return ResultState.valueOf(raw.trim().toUpperCase(Locale.ROOT));
            } catch (RuntimeException ex) {
                return REFUSED;
            }
        }
    }

    /** What the joiner asks for. */
    public enum Kind {
        /** Fly this ship on the field. */
        SHIP,
        /** Deploy this reserve and fly it. */
        RESERVE,
        /** Let go of the ship they fly; the AI takes it back. */
        RELEASE
    }

    // ---- records -----------------------------------------------------------------------------------

    public record Info(CcState state, String keys, float points, float maxPoints) {
        public Info {
            state = state == null ? CcState.OFF : state;
            keys = CoopDelimited.normalize(keys);
        }
    }

    public record ShipSeat(String shipId, Pilot pilot, Owner owner, String hullName) {
        public ShipSeat {
            shipId = CoopDelimited.normalize(shipId);
            pilot = pilot == null ? Pilot.NONE : pilot;
            owner = owner == null ? Owner.ALLY : owner;
            hullName = CoopDelimited.normalize(hullName);
        }
    }

    public record Reserve(String memberId, String name, String hullName, Owner owner, Pilot pilot, float cost) {
        public Reserve {
            memberId = CoopDelimited.normalize(memberId);
            name = CoopDelimited.normalize(name);
            hullName = CoopDelimited.normalize(hullName);
            owner = owner == null ? Owner.ALLY : owner;
            pilot = pilot == null ? Pilot.NONE : pilot;
        }
    }

    public record Result(long seq, ResultState state, String shipId, String name, String text) {
        public Result {
            state = state == null ? ResultState.REFUSED : state;
            shipId = CoopDelimited.normalize(shipId);
            name = CoopDelimited.normalize(name);
            text = CoopDelimited.normalize(text);
        }
    }

    public record Request(String battleId, long seq, Kind kind, String id) {
        public Request {
            battleId = CoopDelimited.normalize(battleId);
            kind = kind == null ? Kind.RELEASE : kind;
            id = CoopDelimited.normalize(id);
        }
    }

    /** Everything the join lines of one {@code BATTLE_STATUS} body say; null parts were absent. */
    public record View(Info info, List<ShipSeat> ships, List<Reserve> reserves, Result result) {
        public View {
            ships = ships == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(ships));
            reserves = reserves == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(reserves));
        }

        public ShipSeat seat(String shipId) {
            for (ShipSeat seat : ships) {
                if (seat.shipId().equals(shipId)) {
                    return seat;
                }
            }
            return null;
        }
    }

    // ---- rules -------------------------------------------------------------------------------------

    /**
     * Who flies a ship on the field, or why the joiner may not take it.
     *
     * @param ccPlayer the Cooperative Combat player the fork says flies it, 0 for none
     * @param flownByCc the ship's AI is Cooperative Combat's, whoever flies it
     */
    public static Pilot deployedPilot(boolean alive, boolean playerShip, int ccPlayer, boolean flownByCc,
                                      Owner owner, boolean stationOrModule, boolean fighterFlagship,
                                      boolean retreating, boolean hasAi) {
        if (!alive) {
            return Pilot.NONE;
        }
        if (playerShip) {
            return Pilot.FIGHTER;
        }
        if (ccPlayer == 2) {
            return Pilot.PLAYER_2;
        }
        if (ccPlayer == 3) {
            return Pilot.PLAYER_3;
        }
        if (flownByCc) {
            return Pilot.PLAYER;
        }
        if (owner == null || owner == Owner.ALLY || stationOrModule) {
            return Pilot.NONE;
        }
        if (fighterFlagship && owner == Owner.FIGHTER) {
            return Pilot.FLAGSHIP;
        }
        if (retreating) {
            return Pilot.RETREATING;
        }
        return hasAi ? Pilot.OPEN : Pilot.NONE;
    }

    /**
     * Whether a reserve may be deployed for the joiner to fly.
     *
     * @param maxPoints side 0's deployment-point limit; 0 or less means "do not check"
     */
    public static Pilot reservePilot(Owner owner, boolean fighterFlagship, boolean mothballed, float cr,
                                     boolean fullRetreat, float cost, float points, float maxPoints) {
        if (owner == null || owner == Owner.ALLY) {
            return Pilot.NONE;
        }
        if (fighterFlagship && owner == Owner.FIGHTER) {
            return Pilot.FLAGSHIP;
        }
        if (mothballed || !(cr > 0f)) {
            return Pilot.NOT_READY;
        }
        if (fullRetreat) {
            return Pilot.RETREATING;
        }
        if (maxPoints > 0f && points + Math.max(0f, cost) > maxPoints + 0.01f) {
            return Pilot.NO_POINTS;
        }
        return Pilot.OPEN;
    }

    /** Why the joiner may not take a ship, in words that finish "You cannot fly it: ...". */
    public static String refusal(Pilot pilot, String fighterName) {
        String fighter = fighterName == null || fighterName.isBlank() ? "your partner" : fighterName.trim();
        return switch (pilot == null ? Pilot.NONE : pilot) {
            case OPEN -> "";
            case FIGHTER -> fighter + " is flying it";
            case FLAGSHIP -> "it is " + fighter + "'s flagship";
            case PLAYER_2 -> "you already fly it";
            case PLAYER_3 -> "player 3 is flying it";
            case PLAYER -> "another player is flying it";
            case NOT_READY -> "it is mothballed or not ready for combat";
            case NO_POINTS -> "there are not enough deployment points for it";
            case RETREATING -> "it is retreating";
            case NONE -> "it is not a ship you can fly";
        };
    }

    /** Why a request cannot be sent to Cooperative Combat at all, or "" when it can. */
    public static String ccRefusal(CcState state, String fighterName) {
        String fighter = fighterName == null || fighterName.isBlank() ? "your partner" : fighterName.trim();
        return switch (state == null ? CcState.OFF : state) {
            case READY -> "";
            case OLD -> fighter + "'s Cooperative Combat is too old to hand over a ship; update it";
            case NO_PLAYER -> fighter + "'s Cooperative Combat has no player 2 keys set";
            case OFF -> "Cooperative Combat is not running on " + fighter + "'s game";
        };
    }

    /** The fighting machine's state, from what it can see. */
    public static CcState ccState(boolean ccEnabled, boolean takesRequests, boolean playerHasKeys) {
        if (!ccEnabled) {
            return CcState.OFF;
        }
        if (!takesRequests) {
            return CcState.OLD;
        }
        return playerHasKeys ? CcState.READY : CcState.NO_PLAYER;
    }

    // ---- status lines ------------------------------------------------------------------------------

    public static String encodeInfo(Info info) {
        return line(INFO_TAG, INFO_VERSION, info.state().name(), info.keys(), num(info.points()), num(info.maxPoints()));
    }

    public static String encodeShip(ShipSeat seat) {
        return line(SHIP_TAG, seat.shipId(), seat.pilot().name(), seat.owner().name(), seat.hullName());
    }

    public static String encodeReserve(Reserve r) {
        return line(RESERVE_TAG, r.memberId(), r.name(), r.hullName(), r.owner().name(), r.pilot().name(), num(r.cost()));
    }

    public static String encodeResult(Result r) {
        return line(RESULT_TAG, Long.toString(r.seq()), r.state().name(), r.shipId(), r.name(), r.text());
    }

    /**
     * Reads the join lines out of a whole {@code BATTLE_STATUS} body, skipping every other line and
     * anything it cannot read. Never throws.
     */
    public static View decodeView(String body) {
        Info info = null;
        Result result = null;
        List<ShipSeat> ships = new ArrayList<>();
        List<Reserve> reserves = new ArrayList<>();
        if (body == null || body.isEmpty()) {
            return new View(null, ships, reserves, null);
        }
        for (String line : body.split("\n", -1)) {
            if (line.isEmpty()) {
                continue;
            }
            try {
                List<String> f = CoopDelimited.split(line);
                switch (f.get(0)) {
                    case INFO_TAG -> {
                        if (f.size() >= 6) {
                            info = new Info(parseCc(f.get(2)), f.get(3), parseFloat(f.get(4)), parseFloat(f.get(5)));
                        }
                    }
                    case SHIP_TAG -> {
                        if (f.size() >= 5) {
                            ships.add(new ShipSeat(f.get(1), Pilot.parse(f.get(2)), Owner.parse(f.get(3)), f.get(4)));
                        }
                    }
                    case RESERVE_TAG -> {
                        if (f.size() >= 7) {
                            reserves.add(new Reserve(f.get(1), f.get(2), f.get(3), Owner.parse(f.get(4)),
                                    Pilot.parse(f.get(5)), parseFloat(f.get(6))));
                        }
                    }
                    case RESULT_TAG -> {
                        if (f.size() >= 6) {
                            result = new Result(Long.parseLong(f.get(1).trim()), ResultState.parse(f.get(2)),
                                    f.get(3), f.get(4), f.get(5));
                        }
                    }
                    default -> {
                        // a ship or kill-feed line, or a record type this build does not know
                    }
                }
            } catch (RuntimeException ex) {
                // one unreadable line never costs the rest
            }
        }
        return new View(info, ships, reserves, result);
    }

    // ---- the request, inside JOINT_ORDER -----------------------------------------------------------

    public static String encodeRequest(Request r) {
        return line(REQUEST_TAG, r.battleId(), Long.toString(r.seq()), r.kind().name(), r.id());
    }

    /** Whether a {@code JOINT_ORDER} body is a join request rather than an order or a map line. */
    public static boolean isRequest(String body) {
        return body != null && body.startsWith(REQUEST_TAG + "|");
    }

    /** The request in a {@code JOINT_ORDER} body, or null when it is something else or unreadable. */
    public static Request decodeRequest(String body) {
        if (!isRequest(body)) {
            return null;
        }
        try {
            List<String> f = CoopDelimited.split(body);
            if (f.size() < 5) {
                return null;
            }
            Kind kind = Kind.valueOf(f.get(3).trim().toUpperCase(Locale.ROOT));
            String id = f.get(4);
            if (kind != Kind.RELEASE && id.isBlank()) {
                return null;
            }
            return new Request(f.get(1), Long.parseLong(f.get(2).trim()), kind, id);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    // ---- the engine strings Cooperative Combat reads and writes -------------------------------------

    /** What starsector-coop writes under {@link #PILOT_REQUEST_PREFIX}: empty ship id lets go. */
    public static String engineRequest(long seq, String shipId) {
        return seq + "|" + (shipId == null ? "" : shipId);
    }

    /** An answer the fork wrote under {@link #PILOT_RESULT_PREFIX}. */
    public record EngineResult(long seq, boolean ok, String detail) {
    }

    /** Reads the fork's answer; null for anything that is not one. */
    public static EngineResult decodeEngineResult(Object raw) {
        if (!(raw instanceof String text)) {
            return null;
        }
        String[] parts = text.split("\\|", 3);
        if (parts.length < 2) {
            return null;
        }
        try {
            long seq = Long.parseLong(parts[0].trim());
            String verdict = parts[1].trim();
            String detail = parts.length > 2 ? parts[2] : "";
            if (verdict.equals("OK")) {
                return new EngineResult(seq, true, detail);
            }
            if (verdict.equals("REFUSED")) {
                return new EngineResult(seq, false, detail);
            }
            return null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** The Cooperative Combat player the fork says flies {@code shipId}: 2 or 3, else 0. */
    public static int ccPlayerOf(String shipId, Object player2Ship, Object player3Ship) {
        if (shipId == null || shipId.isEmpty()) {
            return 0;
        }
        if (shipId.equals(player2Ship)) {
            return 2;
        }
        if (shipId.equals(player3Ship)) {
            return 3;
        }
        return 0;
    }

    // ---- helpers -----------------------------------------------------------------------------------

    private static String line(String tag, String... fields) {
        StringBuilder out = new StringBuilder(tag);
        for (String field : fields) {
            out.append('|').append(CoopDelimited.field(CoopDelimited.normalize(field)));
        }
        return out.toString();
    }

    private static String num(float value) {
        if (!Float.isFinite(value)) {
            return "0";
        }
        return value == Math.rint(value) ? Integer.toString((int) value) : Float.toString(value);
    }

    private static CcState parseCc(String raw) {
        try {
            return CcState.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException ex) {
            return CcState.OFF;
        }
    }

    private static float parseFloat(String raw) {
        try {
            float value = Float.parseFloat(raw.trim());
            return Float.isFinite(value) ? value : 0f;
        } catch (RuntimeException ex) {
            return 0f;
        }
    }
}
