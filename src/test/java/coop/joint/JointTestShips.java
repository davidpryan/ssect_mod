package coop.joint;

import java.util.ArrayList;
import java.util.List;

/** Roster fixtures for the joint-command tests. */
final class JointTestShips {

    private JointTestShips() {
    }

    static JointRoster.Entry ship(String key, JointShipOwner owner, float x, float y) {
        return new JointRoster.Entry(key, owner, owner == JointShipOwner.PARTNER_FLEET || owner == JointShipOwner.NPC_ALLY,
                JointRoster.CRUISER, false, true, false, false, x, y, 90f, 1f, 0.7f, 0f, key.toUpperCase(), "");
    }

    static JointRoster.Entry ship(String key, JointShipOwner owner) {
        return ship(key, owner, 0f, 0f);
    }

    static JointRoster.Entry hurt(String key, JointShipOwner owner, float hull, float cr) {
        JointRoster.Entry e = ship(key, owner);
        return new JointRoster.Entry(e.key(), e.owner(), e.allyManager(), e.hullSize(), false, true, false, false,
                e.x(), e.y(), e.facing(), hull, cr, 0f, e.name(), "");
    }

    static JointRoster.Entry piloted(String key, JointShipOwner owner, float x, float y) {
        JointRoster.Entry e = ship(key, owner, x, y);
        return new JointRoster.Entry(e.key(), e.owner(), e.allyManager(), e.hullSize(), false, true, false, true,
                x, y, e.facing(), 1f, 0.7f, 0f, e.name(), "");
    }

    static JointRoster.Entry dead(String key, JointShipOwner owner) {
        JointRoster.Entry e = ship(key, owner);
        return new JointRoster.Entry(e.key(), e.owner(), e.allyManager(), e.hullSize(), false, false, false, false,
                0f, 0f, 0f, 0f, 0f, 0f, e.name(), "");
    }

    static JointRoster.Entry station(String key, JointShipOwner owner) {
        JointRoster.Entry e = ship(key, owner);
        return new JointRoster.Entry(e.key(), e.owner(), e.allyManager(), JointRoster.CAPITAL, true, true, false,
                false, 0f, 0f, 0f, 1f, 1f, 0f, e.name(), "");
    }

    static JointRoster.Entry sized(String key, JointShipOwner owner, int size, String name) {
        return new JointRoster.Entry(key, owner, false, size, false, true, false, false, 100f, 200f, 45f, 0.5f, 0.5f,
                0.25f, name, "");
    }

    /** f:a f:b (fighter), p:x p:y p:z (partner, ally manager), n:npc, e:1 e:2 (enemies). */
    static JointRoster standard() {
        List<JointRoster.Entry> list = new ArrayList<>();
        list.add(ship("f:a", JointShipOwner.FIGHTER_FLEET, 0f, 0f));
        list.add(ship("f:b", JointShipOwner.FIGHTER_FLEET, 100f, 0f));
        list.add(ship("p:x", JointShipOwner.PARTNER_FLEET, -100f, 0f));
        list.add(ship("p:y", JointShipOwner.PARTNER_FLEET, -200f, 0f));
        list.add(ship("p:z", JointShipOwner.PARTNER_FLEET, -300f, 0f));
        list.add(ship("n:npc", JointShipOwner.NPC_ALLY, 0f, -500f));
        list.add(ship("e:1", JointShipOwner.ENEMY, 0f, 3000f));
        list.add(ship("e:2", JointShipOwner.ENEMY, 500f, 3000f));
        return JointRoster.of(list);
    }

    static JointBattlefield field() {
        return new JointBattlefield(10000f, 8000f, 3, false);
    }

    static JointCommandSettings settings(JointCommandMode mode, JointCpMode cp) {
        JointCommandSettings d = JointCommandSettings.DEFAULTS;
        return new JointCommandSettings(mode, cp, 3, 10f, true, 4, d.transferRule(), false, false, true);
    }
}
