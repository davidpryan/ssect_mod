package coop.joint;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

/**
 * What the partner's own machine needs to draw a live tactical map: every ship's position and
 * state, the objectives, and the command points. Sent by the fighting machine at 5 to 10 Hz,
 * latest wins. Pure codec with a byte budget.
 *
 * <pre>
 * H|battleId|seq|elapsedMs|mapW|mapH|cpFighter|cpPartner
 * S|key|owner|x|y|facing|hull%|flux%|cr%|flags|assignment|hullSize|name
 * O|index|x|y|owner|type
 * </pre>
 *
 * Positions are whole world units, facing whole degrees, levels whole percent. {@code flags} is
 * any of {@code a} (ally manager), {@code d} (destroyed or disabled), {@code r} (retreating),
 * {@code p} (human-piloted), {@code s} (station). Unknown record tokens and extra trailing fields
 * are ignored, as in {@code CoopBattleStatus}.
 *
 * <p><b>Budget.</b> Player-fleet ships always go first, then enemies largest first. When the text
 * would pass {@code maxBytes}, enemy names are dropped, then the smallest enemies. Nothing on the
 * player side is ever dropped: those are the ships the partner commands.
 */
public record JointTacticalSnapshot(String battleId, long seq, long elapsedMillis, float mapWidth,
                                    float mapHeight, int cpFighter, int cpPartner,
                                    List<JointRoster.Entry> ships, List<Objective> objectives) {

    /** @param owner 0 player side, 1 enemy, other neutral (the engine's objective owner) */
    public record Objective(int index, float x, float y, int owner, String type) {
        public Objective {
            type = type == null ? "" : type;
        }
    }

    public static final int DEFAULT_MAX_BYTES = 12_000;

    public JointTacticalSnapshot {
        battleId = battleId == null ? "" : battleId;
        ships = ships == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(ships));
        objectives = objectives == null ? List.of() : Collections.unmodifiableList(new ArrayList<>(objectives));
    }

    public JointRoster roster() {
        return JointRoster.of(ships);
    }

    /**
     * The partner's map shows what the fighting player's side sees: every side-0 ship, and only the
     * enemies {@code enemyVisible} accepts (side 0's fog of war in game).
     */
    public static List<JointRoster.Entry> fogged(List<JointRoster.Entry> entries,
                                                 Predicate<JointRoster.Entry> enemyVisible) {
        List<JointRoster.Entry> out = new ArrayList<>();
        if (entries == null) {
            return out;
        }
        for (JointRoster.Entry entry : entries) {
            if (entry == null) {
                continue;
            }
            if (entry.owner() != JointShipOwner.ENEMY || enemyVisible == null || enemyVisible.test(entry)) {
                out.add(entry);
            }
        }
        return out;
    }

    /** Latest wins: another battle always supersedes, otherwise a strictly higher seq. */
    public static boolean isNewer(String battleId, long seq, JointTacticalSnapshot current) {
        if (current == null) {
            return true;
        }
        if (!current.battleId().equals(battleId == null ? "" : battleId)) {
            return true;
        }
        return seq > current.seq();
    }

    public String encode(int maxBytes) {
        int budget = maxBytes <= 0 ? DEFAULT_MAX_BYTES : maxBytes;
        StringBuilder out = new StringBuilder(Math.min(budget, 16_384));
        out.append("H|").append(CoopDelimited.field(battleId)).append('|').append(seq).append('|')
                .append(elapsedMillis).append('|').append(Math.round(mapWidth)).append('|')
                .append(Math.round(mapHeight)).append('|').append(cpFighter).append('|').append(cpPartner);
        for (Objective o : objectives) {
            out.append('\n').append("O|").append(o.index()).append('|').append(Math.round(o.x())).append('|')
                    .append(Math.round(o.y())).append('|').append(o.owner()).append('|')
                    .append(CoopDelimited.field(o.type()));
        }
        List<JointRoster.Entry> ordered = new ArrayList<>(ships);
        ordered.sort(Comparator.comparing((JointRoster.Entry e) -> e.owner() == JointShipOwner.ENEMY)
                .thenComparing(Comparator.comparingInt(JointRoster.Entry::hullSize).reversed()));
        List<String> friendly = new ArrayList<>();
        List<JointRoster.Entry> enemies = new ArrayList<>();
        for (JointRoster.Entry e : ordered) {
            if (e.owner() == JointShipOwner.ENEMY) {
                enemies.add(e);
            } else {
                friendly.add(line(e, true));
            }
        }
        for (String line : friendly) {
            out.append('\n').append(line);
        }
        boolean withNames = fits(out.length(), enemies, true, budget);
        for (JointRoster.Entry e : enemies) {
            String line = line(e, withNames);
            if (out.length() + 1 + line.length() > budget) {
                break; // smallest enemies are last, so they are the ones dropped
            }
            out.append('\n').append(line);
        }
        return out.toString();
    }

    private static boolean fits(int used, List<JointRoster.Entry> enemies, boolean names, int budget) {
        int total = used;
        for (JointRoster.Entry e : enemies) {
            total += 1 + line(e, names).length();
            if (total > budget) {
                return false;
            }
        }
        return true;
    }

    static String line(JointRoster.Entry e, boolean withName) {
        StringBuilder flags = new StringBuilder(4);
        if (e.allyManager()) {
            flags.append('a');
        }
        if (!e.alive()) {
            flags.append('d');
        }
        if (e.retreating()) {
            flags.append('r');
        }
        if (e.piloted()) {
            flags.append('p');
        }
        if (e.station()) {
            flags.append('s');
        }
        return "S|" + CoopDelimited.field(e.key()) + '|' + e.owner().code() + '|' + Math.round(e.x()) + '|'
                + Math.round(e.y()) + '|' + Math.round(e.facing()) + '|' + Math.round(e.hullLevel() * 100f) + '|'
                + Math.round(e.flux() * 100f) + '|' + Math.round(e.cr() * 100f) + '|' + flags + '|'
                + CoopDelimited.field(e.assignment()) + '|' + e.hullSize() + '|'
                + (withName ? CoopDelimited.field(e.name()) : "");
    }

    /** Never throws; returns null when the header is missing or unreadable. */
    public static JointTacticalSnapshot decode(String text) {
        if (text == null || !text.startsWith("H|")) {
            return null;
        }
        try {
            String[] lines = text.split("\n");
            List<String> head = CoopDelimited.split(lines[0]);
            if (head.size() < 8) {
                return null;
            }
            List<JointRoster.Entry> ships = new ArrayList<>();
            List<Objective> objectives = new ArrayList<>();
            for (int i = 1; i < lines.length; i++) {
                List<String> f;
                try {
                    f = CoopDelimited.split(lines[i]);
                } catch (RuntimeException ex) {
                    continue;
                }
                if (f.isEmpty()) {
                    continue;
                }
                try {
                    if ("S".equals(f.get(0)) && f.size() >= 13) {
                        String flags = f.get(9);
                        JointShipOwner owner = f.get(2).isEmpty() ? null : JointShipOwner.fromCode(f.get(2).charAt(0));
                        ships.add(new JointRoster.Entry(f.get(1), owner, flags.indexOf('a') >= 0,
                                Integer.parseInt(f.get(11)), flags.indexOf('s') >= 0, flags.indexOf('d') < 0,
                                flags.indexOf('r') >= 0, flags.indexOf('p') >= 0, Float.parseFloat(f.get(3)),
                                Float.parseFloat(f.get(4)), Float.parseFloat(f.get(5)),
                                Float.parseFloat(f.get(6)) / 100f, Float.parseFloat(f.get(8)) / 100f,
                                Float.parseFloat(f.get(7)) / 100f, f.get(12), f.get(10)));
                    } else if ("O".equals(f.get(0)) && f.size() >= 6) {
                        objectives.add(new Objective(Integer.parseInt(f.get(1)), Float.parseFloat(f.get(2)),
                                Float.parseFloat(f.get(3)), Integer.parseInt(f.get(4)), f.get(5)));
                    }
                } catch (RuntimeException ex) {
                    // one bad record never costs the whole frame
                }
            }
            return new JointTacticalSnapshot(head.get(1), Long.parseLong(head.get(2)), Long.parseLong(head.get(3)),
                    Float.parseFloat(head.get(4)), Float.parseFloat(head.get(5)), Integer.parseInt(head.get(6)),
                    Integer.parseInt(head.get(7)), ships, objectives);
        } catch (RuntimeException ex) {
            return null;
        }
    }
}
