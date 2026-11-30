package coop.compat.nex;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Nexerelin player task groups for both players (Archon track, {@code coop.nexerelinCompat};
 * issue #82). The pure part: what crosses the wire and what each side decides from it.
 *
 * <p><b>Why the host runs them.</b> A task group is a {@code PlayerSpecialForcesIntel}: a route the
 * route manager spawns as a fleet, steered by Nexerelin's special-forces route AI. The guest's game
 * runs neither and removes the NPC fleets the host did not send, so a group made there would never
 * become a fleet. The host's game holds every group; the guest sees the host's fleet as its mirror.
 *
 * <p><b>Create.</b> The guest builds the group in Nexerelin's own screen (give and take ships, pick
 * officers, the commander and the flagship): all of that is local and moves the guest's own ships
 * into a temporary fleet. Its "Create" is answered by a co-op rules row instead of Nexerelin's, which
 * sends the temporary fleet ({@link Payload}: every ship's full refit, its officers, the commander and
 * the flagship) as one {@link CoopNexActions#TASKGROUP_CREATE} request, and drops the temporary
 * fleet on the guest's side: its ships now belong to the host's group. The host builds the same
 * fleet and starts the group with Nexerelin's own {@code init}, once per request id, remembered in
 * the host's save ({@link #firstTime}), so a resend after a dropped link makes no second group. The
 * guest keeps the payload until the answer ({@link #remember}); a refusal gives the ships back.
 *
 * <p><b>Orders and disbanding.</b> The host sends its groups ({@link Group}) whenever they change; the
 * guest shows one intel item per group, whose "Give orders" dialog sends
 * {@link CoopNexActions#TASKGROUP_ORDER} (Nexerelin's patrol, orbit, follow, wait, auto-assign and
 * go-and-despawn orders, with "follow" and "wait" meaning the guest) and
 * {@link CoopNexActions#TASKGROUP_DISBAND}. As in Nexerelin, disbanding merges the group into the
 * fleet of whoever gave the order: the host's answer carries the ships back as a {@link Payload}.
 *
 * <p>Pure: no game types.
 */
public final class CoopNexTaskGroups {

    // ---- Orders (Nexerelin 0.12.3 Nex_SpecialForcesCommands task names) ------------------------
    public static final String ORDER_PATROL = "patrol";
    public static final String ORDER_ORBIT = "wait_orbit";
    public static final String ORDER_FOLLOW = "follow_player";
    public static final String ORDER_WAIT = "wait_player";
    public static final String ORDER_AUTO = "auto";
    public static final String ORDER_DESPAWN = "disband";

    /** Every order a guest may send; anything else is refused. */
    public static final List<String> ORDERS = List.of(ORDER_PATROL, ORDER_ORBIT, ORDER_FOLLOW, ORDER_WAIT,
            ORDER_AUTO, ORDER_DESPAWN);

    /** Orders that name a place: a star system ({@link #F_SYSTEM}) or a market ({@link CoopNexActions#F_MARKET}). */
    public static boolean needsSystem(String order) {
        return ORDER_PATROL.equals(order);
    }

    public static boolean needsMarket(String order) {
        return ORDER_ORBIT.equals(order) || ORDER_DESPAWN.equals(order);
    }

    // ---- Field names -----------------------------------------------------------------------------
    public static final String F_GROUP = "group";
    public static final String F_ORDER = "order";
    public static final String F_PAYLOAD = "payload";
    public static final String F_SYSTEM = "system";
    public static final String F_LOCATION = "location";
    public static final String F_X = "x";
    public static final String F_Y = "y";

    /** Nexerelin's cap on ships in one fleet is the game's ({@code getMaxShipsInFleet}); this is a backstop. */
    public static final int MAX_SHIPS = 60;
    /** Created-group request ids the host keeps in its save. */
    public static final int LEDGER_CAPACITY = 128;

    private CoopNexTaskGroups() {
    }

    // ---- Payload: one temporary fleet, or a disbanded group --------------------------------------

    /** A captain reference: none, one of the payload's officers, or an AI core rebuilt from its id. */
    public static final String CAPTAIN_OFFICER = "o:";
    public static final String CAPTAIN_AI_CORE = "ai:";

    /** One ship: its {@code CoopShipDetail} text and who commands it. */
    public record Ship(String detail, String captain) {
        public Ship {
            detail = CoopDelimited.normalize(detail);
            captain = CoopDelimited.normalize(captain);
        }

        public String officerId() {
            return captain.startsWith(CAPTAIN_OFFICER) ? captain.substring(CAPTAIN_OFFICER.length()) : "";
        }

        public String aiCoreId() {
            return captain.startsWith(CAPTAIN_AI_CORE) ? captain.substring(CAPTAIN_AI_CORE.length()) : "";
        }
    }

    /** One officer: their id and {@code CoopPersonDetail} text. */
    public record Officer(String id, String detail) {
        public Officer {
            id = CoopDelimited.normalize(id);
            detail = CoopDelimited.normalize(detail);
        }
    }

    /**
     * A fleet's worth of ships, officers and cargo. {@code commander} is an officer id;
     * {@code flagship} an index into {@code ships}, or -1.
     */
    public record Payload(String name, List<Ship> ships, List<Officer> officers, String commander, int flagship,
                          Map<String, Integer> cargo) {
        public Payload {
            name = CoopDelimited.normalize(name);
            ships = List.copyOf(ships == null ? List.of() : ships);
            officers = List.copyOf(officers == null ? List.of() : officers);
            commander = CoopDelimited.normalize(commander);
            cargo = Collections.unmodifiableMap(new TreeMap<>(cargo == null ? Map.of() : cargo));
        }

        public Officer officer(String id) {
            for (Officer officer : officers) {
                if (officer.id().equals(id)) {
                    return officer;
                }
            }
            return null;
        }

        /** Text form: one line per entry, {@code n|name}, {@code s|detail|captain}, {@code o|id|detail}, {@code c|id}, {@code f|index}, {@code g|commodity|count}. */
        public String encode() {
            StringBuilder out = new StringBuilder();
            line(out, "n", name);
            for (Ship ship : ships) {
                line(out, "s", ship.detail(), ship.captain());
            }
            for (Officer officer : officers) {
                line(out, "o", officer.id(), officer.detail());
            }
            line(out, "c", commander);
            line(out, "f", Integer.toString(flagship));
            for (Map.Entry<String, Integer> stack : cargo.entrySet()) {
                line(out, "g", stack.getKey(), Integer.toString(stack.getValue()));
            }
            return out.toString();
        }

        /** The payload, or an empty one for text that holds none. Unknown line kinds are skipped. */
        public static Payload decode(String text) {
            String name = "";
            List<Ship> ships = new ArrayList<>();
            List<Officer> officers = new ArrayList<>();
            String commander = "";
            int flagship = -1;
            Map<String, Integer> cargo = new LinkedHashMap<>();
            if (text != null && !text.isEmpty()) {
                for (String raw : text.split("\n", -1)) {
                    if (raw.isEmpty()) {
                        continue;
                    }
                    List<String> f = CoopDelimited.split(raw);
                    String kind = f.get(0);
                    switch (kind) {
                        case "n" -> name = at(f, 1);
                        case "s" -> ships.add(new Ship(at(f, 1), at(f, 2)));
                        case "o" -> officers.add(new Officer(at(f, 1), at(f, 2)));
                        case "c" -> commander = at(f, 1);
                        case "f" -> flagship = parseInt(at(f, 1), -1);
                        case "g" -> {
                            int count = parseInt(at(f, 2), 0);
                            if (!at(f, 1).isEmpty() && count > 0) {
                                cargo.merge(at(f, 1), count, Integer::sum);
                            }
                        }
                        default -> {
                            // A newer build's line: skip it.
                        }
                    }
                }
            }
            return new Payload(name, ships, officers, commander, flagship, cargo);
        }

        /**
         * Why the host must not build a new group from this, or {@code null} when it may: at least one
         * ship, no more than {@code maxShips}, a flagship among them, a commander among the officers,
         * and every officer captain listed.
         */
        public String problemForCreate(int maxShips) {
            if (ships.isEmpty()) {
                return "the task group has no ships";
            }
            if (ships.size() > Math.min(maxShips, MAX_SHIPS)) {
                return "the task group has more ships than a fleet can hold";
            }
            if (flagship < 0 || flagship >= ships.size()) {
                return "the task group has no flagship";
            }
            if (commander.isEmpty() || officer(commander) == null) {
                return "the task group has no commander";
            }
            Set<String> captains = new LinkedHashSet<>();
            for (Ship ship : ships) {
                if (ship.detail().isEmpty()) {
                    return "a ship in the task group could not be read";
                }
                String officer = ship.officerId();
                if (!officer.isEmpty()) {
                    if (officer(officer) == null) {
                        return "a ship's captain is not among the task group's officers";
                    }
                    if (!captains.add(officer)) {
                        return "one officer captains two ships";
                    }
                }
            }
            return null;
        }
    }

    // ---- Groups: the host's list for the guest ----------------------------------------------------

    /**
     * One group as the guest sees it: Nexerelin's id, its name, the commander's name, ships and fleet
     * points, the current task's text, where it is, and the host's fleet id (empty until it spawns),
     * whose guest mirror shows it on the map.
     */
    public record Group(String id, String name, String commander, int ships, int fp, String task,
                        String location, String fleetId) {
        public Group {
            id = CoopDelimited.normalize(id);
            name = CoopDelimited.normalize(name);
            commander = CoopDelimited.normalize(commander);
            task = CoopDelimited.normalize(task);
            location = CoopDelimited.normalize(location);
            fleetId = CoopDelimited.normalize(fleetId);
        }

        public String title() {
            return name.isEmpty() ? "Task group" : name;
        }

        /** The lines the guest's intel item shows. */
        public List<String> describe() {
            List<String> lines = new ArrayList<>();
            if (!commander.isEmpty()) {
                lines.add("Commander: " + commander);
            }
            lines.add("Ships: " + ships + (fp > 0 ? " (" + fp + " fleet points)" : ""));
            if (!task.isEmpty()) {
                lines.add("Task: " + task);
            }
            if (!location.isEmpty()) {
                lines.add("Location: " + location);
            }
            return lines;
        }
    }

    /** The host's groups as one text, sorted by id, so the same groups are the same text. */
    public static String encodeGroups(List<Group> groups) {
        Map<String, Group> sorted = new TreeMap<>();
        for (Group group : groups == null ? List.<Group>of() : groups) {
            if (group != null && !group.id().isEmpty()) {
                sorted.put(group.id(), group);
            }
        }
        StringBuilder out = new StringBuilder();
        for (Group g : sorted.values()) {
            line(out, "t", g.id(), g.name(), g.commander(), Integer.toString(g.ships()), Integer.toString(g.fp()),
                    g.task(), g.location(), g.fleetId());
        }
        return out.toString();
    }

    public static List<Group> decodeGroups(String text) {
        List<Group> out = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String raw : text.split("\n", -1)) {
            if (raw.isEmpty()) {
                continue;
            }
            List<String> f = CoopDelimited.split(raw);
            if (!"t".equals(f.get(0)) || at(f, 1).isEmpty()) {
                continue;
            }
            out.add(new Group(at(f, 1), at(f, 2), at(f, 3), parseInt(at(f, 4), 0), parseInt(at(f, 5), 0),
                    at(f, 6), at(f, 7), at(f, 8)));
        }
        return out;
    }

    /** What the guest does to its stand-ins for a new list: which to add, update and end. */
    public record Plan(List<Group> add, List<Group> update, List<String> end) {
    }

    public static Plan plan(Set<String> have, List<Group> host) {
        List<Group> add = new ArrayList<>();
        List<Group> update = new ArrayList<>();
        Set<String> left = new LinkedHashSet<>(have == null ? Set.of() : have);
        for (Group group : host == null ? List.<Group>of() : host) {
            if (left.remove(group.id())) {
                update.add(group);
            } else {
                add.add(group);
            }
        }
        return new Plan(add, update, new ArrayList<>(left));
    }

    // ---- Host: requests carried out, kept in the save -------------------------------------------

    /**
     * Whether {@code id} is new to {@code ledger}; if so it is added, and the oldest ids beyond
     * {@code capacity} are dropped. The host's in-session memory ({@code CoopNexActions}) answers a
     * replay in the same session; this list is in the host's save, so a request resent after the
     * host reloaded is not carried out twice either.
     */
    public static boolean firstTime(List<String> ledger, String id, int capacity) {
        if (ledger == null || id == null || id.isEmpty()) {
            return true;
        }
        if (ledger.contains(id)) {
            return false;
        }
        ledger.add(id);
        while (ledger.size() > Math.max(1, capacity)) {
            ledger.remove(0);
        }
        return true;
    }

    // ---- Guest: what an answer means for its ships ------------------------------------------------

    /** What the guest's game does with one answer. */
    public enum Effect {
        /** Nothing to add: the ships are in the host's group, or the answer is not about ships. */
        NONE,
        /** The host refused to create the group: give the guest back the ships it sent. */
        RESTORE,
        /** The host disbanded a group into the guest's fleet: add these ships. */
        RECEIVE
    }

    public record Decision(Effect effect, Payload payload) {
        static final Decision NONE = new Decision(Effect.NONE, null);
    }

    private static final Map<String, Payload> PENDING = new LinkedHashMap<>();

    /** Guest: keeps what a create request took out of the fleet until the host answers. */
    public static void remember(String requestId, Payload payload) {
        synchronized (PENDING) {
            PENDING.put(requestId, payload);
        }
    }

    /** Create requests not yet answered (tests, diagnostics). */
    public static int pendingCreates() {
        synchronized (PENDING) {
            return PENDING.size();
        }
    }

    /** New game or loaded save: what was waiting belongs to another campaign. */
    public static void clearPending() {
        synchronized (PENDING) {
            PENDING.clear();
        }
    }

    /**
     * Guest: what one of the host's answers means. A create answer settles its pending payload, given
     * back only when the host refused; a disband answer that worked carries the ships to add. Each
     * pending payload is settled once, so a repeated answer gives nothing back twice.
     */
    public static Decision onAnswer(CoopNexActionRecord answer) {
        if (answer == null) {
            return Decision.NONE;
        }
        boolean ok = answer.getBool(CoopNexActions.F_OK);
        if (CoopNexActions.TASKGROUP_CREATE.equals(answer.action())) {
            Payload sent;
            synchronized (PENDING) {
                sent = PENDING.remove(answer.id());
            }
            return !ok && sent != null ? new Decision(Effect.RESTORE, sent) : Decision.NONE;
        }
        if (CoopNexActions.TASKGROUP_DISBAND.equals(answer.action()) && ok) {
            Payload back = Payload.decode(answer.get(F_PAYLOAD));
            return back.ships().isEmpty() && back.officers().isEmpty() && back.cargo().isEmpty()
                    ? Decision.NONE : new Decision(Effect.RECEIVE, back);
        }
        return Decision.NONE;
    }

    // ---- Helpers ----------------------------------------------------------------------------------

    private static void line(StringBuilder out, String... fields) {
        if (out.length() > 0) {
            out.append('\n');
        }
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) {
                out.append('|');
            }
            out.append(CoopDelimited.field(fields[i]));
        }
    }

    private static String at(List<String> fields, int index) {
        return index < fields.size() ? fields.get(index) : "";
    }

    private static int parseInt(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
