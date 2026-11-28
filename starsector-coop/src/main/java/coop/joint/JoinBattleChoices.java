package coop.joint;

import coop.combat.CoopBattleStatus;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The ship list on the joining player's screen, from the newest {@code BATTLE_STATUS}: every ship
 * of that battle they may fly, their own first when their fleet is there, then the fighting
 * player's ships on the field, then the reserves (picking one deploys it). Reserves that need more
 * deployment points than are left are listed but cannot be picked. Pure.
 */
public final class JoinBattleChoices {

    /** Ships on one page of the dialog, so the options never run off the screen. */
    public static final int PAGE_SIZE = 8;

    private JoinBattleChoices() {
    }

    public record Choice(JoinBattleWire.Kind kind, String id, String name, String label, boolean enabled,
                         String disabledWhy, boolean own) {
    }

    /** The ships the joiner may pick, in the order the dialog lists them. */
    public static List<Choice> build(CoopBattleStatus status, JoinBattleWire.View view) {
        List<Choice> out = new ArrayList<>();
        if (view == null) {
            return out;
        }
        if (status != null) {
            for (CoopBattleStatus.ShipRecord ship : status.ownShips()) {
                JoinBattleWire.ShipSeat seat = view.seat(ship.shipId());
                if (seat == null || seat.pilot() != JoinBattleWire.Pilot.OPEN
                        || ship.state() != CoopBattleStatus.ShipState.ALIVE) {
                    continue;
                }
                boolean own = seat.owner() == JoinBattleWire.Owner.PARTNER;
                out.add(new Choice(JoinBattleWire.Kind.SHIP, ship.shipId(), ship.name(),
                        shipLabel(ship.name(), seat.hullName(), ship.hullFraction(), own), true, "", own));
            }
        }
        for (JoinBattleWire.Reserve reserve : view.reserves()) {
            boolean open = reserve.pilot() == JoinBattleWire.Pilot.OPEN;
            if (!open && reserve.pilot() != JoinBattleWire.Pilot.NO_POINTS) {
                continue;
            }
            boolean own = reserve.owner() == JoinBattleWire.Owner.PARTNER;
            out.add(new Choice(JoinBattleWire.Kind.RESERVE, reserve.memberId(), reserve.name(),
                    reserveLabel(reserve, own), open, open ? "" : JoinBattleWire.refusal(reserve.pilot(), null), own));
        }
        out.sort(Comparator.comparing((Choice c) -> !c.enabled())
                .thenComparing(c -> c.kind() == JoinBattleWire.Kind.RESERVE)
                .thenComparing(c -> !c.own())
                .thenComparing(c -> c.name().toLowerCase(Locale.ROOT)));
        return out;
    }

    /** The name of the ship the joiner flies now, or "" when none. */
    public static String flying(CoopBattleStatus status, JoinBattleWire.View view) {
        if (view == null) {
            return "";
        }
        for (JoinBattleWire.ShipSeat seat : view.ships()) {
            if (seat.pilot() == JoinBattleWire.Pilot.PLAYER_2) {
                return nameOf(status, seat.shipId());
            }
        }
        return "";
    }

    /** The id of the ship the joiner flies now, or "" when none. */
    public static String flyingId(JoinBattleWire.View view) {
        if (view == null) {
            return "";
        }
        for (JoinBattleWire.ShipSeat seat : view.ships()) {
            if (seat.pilot() == JoinBattleWire.Pilot.PLAYER_2) {
                return seat.shipId();
            }
        }
        return "";
    }

    /** Whether the joiner's own fleet is in the battle (any of their ships on the field or in reserve). */
    public static boolean ownFleetPresent(JoinBattleWire.View view) {
        if (view == null) {
            return false;
        }
        for (JoinBattleWire.ShipSeat seat : view.ships()) {
            if (seat.owner() == JoinBattleWire.Owner.PARTNER) {
                return true;
            }
        }
        for (JoinBattleWire.Reserve reserve : view.reserves()) {
            if (reserve.owner() == JoinBattleWire.Owner.PARTNER) {
                return true;
            }
        }
        return false;
    }

    /** Page {@code page} (from 0) of the list; an out-of-range page wraps to the first. */
    public static List<Choice> page(List<Choice> all, int page) {
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        int pages = pages(all);
        int p = page < 0 || page >= pages ? 0 : page;
        int from = p * PAGE_SIZE;
        return all.subList(from, Math.min(all.size(), from + PAGE_SIZE));
    }

    public static int pages(List<Choice> all) {
        return all == null || all.isEmpty() ? 1 : (all.size() + PAGE_SIZE - 1) / PAGE_SIZE;
    }

    /** Changes when the list the dialog shows would change, so it redraws only then. */
    public static String digest(List<Choice> all) {
        StringBuilder out = new StringBuilder();
        for (Choice c : all) {
            out.append(c.kind()).append(c.id()).append(c.enabled()).append(c.label()).append(';');
        }
        return out.toString();
    }

    static String shipLabel(String name, String hull, float hullFraction, boolean own) {
        StringBuilder out = new StringBuilder("Fly ").append(display(name, hull));
        out.append(", hull ").append(Math.round(hullFraction * 100f)).append('%');
        if (own) {
            out.append(", your ship");
        }
        return out.toString();
    }

    static String reserveLabel(JoinBattleWire.Reserve reserve, boolean own) {
        StringBuilder out = new StringBuilder("Deploy and fly ").append(display(reserve.name(), reserve.hullName()));
        out.append(", from reserve, ").append(Math.round(reserve.cost())).append(" deployment points");
        if (own) {
            out.append(", your ship");
        }
        return out.toString();
    }

    private static String display(String name, String hull) {
        String n = name == null || name.isBlank() ? "a ship" : name.trim();
        return hull == null || hull.isBlank() ? n : n + " (" + hull.trim() + ")";
    }

    private static String nameOf(CoopBattleStatus status, String shipId) {
        if (status != null) {
            for (CoopBattleStatus.ShipRecord ship : status.ships()) {
                if (ship.shipId().equals(shipId)) {
                    return ship.name();
                }
            }
        }
        return "your ship";
    }
}
