package coop.compat.nex;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The host's Nexerelin state that nothing else copies to the guest (Archon track,
 * {@code coop.nexerelinCompat}): its alliances, and which colonies the player governs or has made
 * autonomous. The market owner mirror ({@link CoopMarketOwnershipSync}) moves a market between
 * factions, and a hand-over sets "player owned" to "the player's faction owns it"; a bought colony
 * (another faction's market the player governs) and an autonomous one (the player's market the
 * player does not run) are the two exceptions, and they are what this record lists.
 *
 * <p>The guest does not run Nexerelin's alliance manager ({@link CoopNexGuestScripts}), so without
 * this its alliances stay as the new game made them, and its dialogs offer to join an alliance the
 * player is already in. {@link #planAlliances} and {@link #planMarkets} turn the host's state and
 * the guest's own into the steps that make the guest match; the live side carries them out with
 * Nexerelin's own calls.
 *
 * <p>Text form, one line each, every value escaped by {@link CoopDelimited}:
 * {@code a|name|alignment|member,member|perma,perma}, {@code g|marketId} (governed),
 * {@code u|marketId} (autonomous). Lines come out sorted, so the same state is the same text. Pure.
 */
public record CoopNexState(List<Alliance> alliances, Set<String> governed, Set<String> autonomous) {

    /** One alliance. Members and perma-members are sorted. */
    public record Alliance(String name, String alignment, List<String> members, List<String> perma) {
        public Alliance {
            name = name == null ? "" : name;
            alignment = alignment == null ? "" : alignment;
            members = List.copyOf(new TreeSet<>(members == null ? List.of() : members));
            perma = List.copyOf(new TreeSet<>(perma == null ? List.of() : perma));
        }
    }

    public CoopNexState {
        List<Alliance> sorted = new ArrayList<>(alliances == null ? List.of() : alliances);
        sorted.removeIf(a -> a == null || a.name().isEmpty());
        sorted.sort((x, y) -> x.name().compareTo(y.name()));
        alliances = List.copyOf(sorted);
        governed = Set.copyOf(new TreeSet<>(governed == null ? Set.of() : governed));
        autonomous = Set.copyOf(new TreeSet<>(autonomous == null ? Set.of() : autonomous));
    }

    public String encode() {
        StringBuilder out = new StringBuilder();
        for (Alliance alliance : alliances) {
            line(out, "a", alliance.name(), alliance.alignment(), String.join(",", alliance.members()),
                    String.join(",", alliance.perma()));
        }
        for (String id : new TreeSet<>(governed)) {
            line(out, "g", id);
        }
        for (String id : new TreeSet<>(autonomous)) {
            line(out, "u", id);
        }
        return out.toString();
    }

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

    /** The state, or an empty one for text that holds none. Unknown line kinds are skipped. */
    public static CoopNexState decode(String text) {
        List<Alliance> alliances = new ArrayList<>();
        Set<String> governed = new LinkedHashSet<>();
        Set<String> autonomous = new LinkedHashSet<>();
        if (text != null && !text.isEmpty()) {
            for (String raw : text.split("\n", -1)) {
                List<String> f = CoopDelimited.split(raw);
                if (f.isEmpty()) {
                    continue;
                }
                switch (f.get(0)) {
                    case "a" -> {
                        if (f.size() >= 5 && !f.get(1).isEmpty()) {
                            alliances.add(new Alliance(f.get(1), f.get(2), ids(f.get(3)), ids(f.get(4))));
                        }
                    }
                    case "g" -> {
                        if (f.size() >= 2 && !f.get(1).isEmpty()) {
                            governed.add(f.get(1));
                        }
                    }
                    case "u" -> {
                        if (f.size() >= 2 && !f.get(1).isEmpty()) {
                            autonomous.add(f.get(1));
                        }
                    }
                    default -> {
                        // A newer build's line; ignored.
                    }
                }
            }
        }
        return new CoopNexState(alliances, governed, autonomous);
    }

    private static List<String> ids(String joined) {
        List<String> out = new ArrayList<>();
        for (String id : joined.split(",", -1)) {
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }

    // ---- Alliances ---------------------------------------------------------------------------

    /** One step on the guest's alliance manager. */
    public record AllianceStep(Kind kind, String alliance, String faction, String other, String alignment) {
        public enum Kind {
            /** Dissolve {@code alliance} quietly. */
            DISSOLVE,
            /** {@code faction} leaves whatever alliance it is in, quietly and even if a perma-member. */
            LEAVE,
            /** Found {@code alliance} ({@code alignment}) with {@code faction} and {@code other}. */
            CREATE,
            /** {@code faction} joins {@code alliance} quietly. */
            JOIN,
            /** Make {@code faction} a perma-member of {@code alliance}. */
            PERMA
        }
    }

    /**
     * The steps that turn the guest's alliances into the host's. Models Nexerelin's rule that a
     * faction leaving a two-member alliance dissolves it ({@code AllianceManager.leaveAlliance}), so a
     * later step never names an alliance an earlier one ended.
     */
    public static List<AllianceStep> planAlliances(List<Alliance> host, List<Alliance> guest) {
        List<AllianceStep> steps = new ArrayList<>();
        Map<String, Set<String>> sim = new LinkedHashMap<>();
        Map<String, Set<String>> simPerma = new LinkedHashMap<>();
        Set<String> hostNames = new LinkedHashSet<>();
        for (Alliance a : host) {
            hostNames.add(a.name());
        }
        for (Alliance a : guest) {
            if (!hostNames.contains(a.name())) {
                steps.add(new AllianceStep(AllianceStep.Kind.DISSOLVE, a.name(), "", "", ""));
                continue;
            }
            sim.put(a.name(), new LinkedHashSet<>(a.members()));
            simPerma.put(a.name(), new LinkedHashSet<>(a.perma()));
        }
        for (Alliance want : host) {
            Set<String> target = new LinkedHashSet<>(want.members());
            for (String faction : target) {
                String current = allianceOf(sim, faction);
                if (current != null && !current.equals(want.name())) {
                    leave(steps, sim, simPerma, faction);
                }
            }
            Set<String> have = sim.get(want.name());
            if (have != null) {
                for (String member : new ArrayList<>(have)) {
                    if (!target.contains(member)) {
                        leave(steps, sim, simPerma, member);
                        if (!sim.containsKey(want.name())) {
                            break;
                        }
                    }
                }
                have = sim.get(want.name());
            }
            List<String> missing = new ArrayList<>();
            for (String faction : target) {
                if (have == null || !have.contains(faction)) {
                    missing.add(faction);
                }
            }
            if (have == null) {
                if (missing.size() < 2) {
                    continue;
                }
                steps.add(new AllianceStep(AllianceStep.Kind.CREATE, want.name(), missing.get(0), missing.get(1),
                        want.alignment()));
                have = new LinkedHashSet<>(List.of(missing.get(0), missing.get(1)));
                sim.put(want.name(), have);
                simPerma.put(want.name(), new LinkedHashSet<>());
                missing = missing.subList(2, missing.size());
            }
            for (String faction : missing) {
                steps.add(new AllianceStep(AllianceStep.Kind.JOIN, want.name(), faction, "", ""));
                have.add(faction);
            }
            Set<String> perma = simPerma.get(want.name());
            for (String faction : want.perma()) {
                if (have.contains(faction) && !perma.contains(faction)) {
                    steps.add(new AllianceStep(AllianceStep.Kind.PERMA, want.name(), faction, "", ""));
                    perma.add(faction);
                }
            }
        }
        return steps;
    }

    private static void leave(List<AllianceStep> steps, Map<String, Set<String>> sim,
                              Map<String, Set<String>> simPerma, String faction) {
        String name = allianceOf(sim, faction);
        if (name == null) {
            return;
        }
        steps.add(new AllianceStep(AllianceStep.Kind.LEAVE, name, faction, "", ""));
        Set<String> members = sim.get(name);
        if (members.size() <= 2) {
            sim.remove(name);
            simPerma.remove(name);
        } else {
            members.remove(faction);
            simPerma.get(name).remove(faction);
        }
    }

    private static String allianceOf(Map<String, Set<String>> sim, String faction) {
        for (Map.Entry<String, Set<String>> entry : sim.entrySet()) {
            if (entry.getValue().contains(faction)) {
                return entry.getKey();
            }
        }
        return null;
    }

    // ---- Governed and autonomous colonies ---------------------------------------------------

    /** One market as the guest's game has it. */
    public record MarketView(String id, boolean playerFaction, boolean playerOwned, boolean suspended) {
    }

    /** One change to a guest market. */
    public record MarketStep(Kind kind, String marketId) {
        public enum Kind {
            /** Another faction's market: the player now governs it. */
            GOVERN,
            /** Another faction's market: the player no longer governs it. */
            UNGOVERN,
            /** The player's market: now autonomous. */
            GRANT_AUTONOMY,
            /** The player's market: autonomy revoked. */
            REVOKE_AUTONOMY
        }
    }

    /**
     * The market changes that make the guest match. A market whose autonomy the guest has suspended
     * for its own visit (Nexerelin's "take temporary control") is left alone: the guest's game puts
     * it back when the guest leaves.
     */
    public static List<MarketStep> planMarkets(CoopNexState host, Collection<MarketView> guest) {
        List<MarketStep> steps = new ArrayList<>();
        for (MarketView market : guest) {
            if (market == null || market.id() == null || market.suspended()) {
                continue;
            }
            if (!market.playerFaction()) {
                boolean want = host.governed().contains(market.id());
                if (want != market.playerOwned()) {
                    steps.add(new MarketStep(want ? MarketStep.Kind.GOVERN : MarketStep.Kind.UNGOVERN, market.id()));
                }
            } else {
                boolean wantAutonomous = host.autonomous().contains(market.id());
                if (wantAutonomous == market.playerOwned()) {
                    steps.add(new MarketStep(wantAutonomous ? MarketStep.Kind.GRANT_AUTONOMY
                            : MarketStep.Kind.REVOKE_AUTONOMY, market.id()));
                }
            }
        }
        return steps;
    }

    /**
     * The host's lists from its own markets: governed is another faction's market the player owns;
     * autonomous is the player's market the player does not, counting one whose autonomy is only
     * suspended for a visit as still autonomous.
     */
    public static CoopNexState fromHost(List<Alliance> alliances, Collection<MarketView> markets) {
        Set<String> governed = new LinkedHashSet<>();
        Set<String> autonomous = new LinkedHashSet<>();
        for (MarketView market : markets) {
            if (market == null || market.id() == null) {
                continue;
            }
            if (!market.playerFaction() && market.playerOwned()) {
                governed.add(market.id());
            } else if (market.playerFaction() && (!market.playerOwned() || market.suspended())) {
                autonomous.add(market.id());
            }
        }
        return new CoopNexState(alliances, governed, autonomous);
    }
}
