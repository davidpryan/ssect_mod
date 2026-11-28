package coop.joint;

import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipAPI;
import com.fs.starfarer.api.fleet.FleetMemberAPI;
import org.junit.jupiter.api.Test;
import org.lwjgl.util.vector.Vector2f;

import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link JointRosterReader#read} against interface fakes; no game, no sector (so no battle). */
class JointRosterReaderTest {

    /** A fake for any API interface: listed methods return their value, the rest a zero or null. */
    @SuppressWarnings("unchecked")
    static <T> T fake(Class<T> type, Map<String, Object> answers) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (proxy, method, args) -> {
            if (answers.containsKey(method.getName())) {
                return answers.get(method.getName());
            }
            switch (method.getName()) {
                case "hashCode":
                    return System.identityHashCode(proxy);
                case "equals":
                    return proxy == args[0];
                case "toString":
                    return type.getSimpleName() + answers;
                default:
                    break;
            }
            Class<?> r = method.getReturnType();
            if (r == boolean.class) {
                return false;
            }
            if (r == int.class) {
                return 0;
            }
            if (r == float.class) {
                return 0f;
            }
            if (r == long.class) {
                return 0L;
            }
            if (r == double.class) {
                return 0d;
            }
            return null;
        });
    }

    private static FleetMemberAPI member(String id) {
        return fake(FleetMemberAPI.class, Map.of("getId", id));
    }

    private static ShipAPI ship(String name, int owner, FleetMemberAPI member, boolean module) {
        Map<String, Object> a = new HashMap<>();
        a.put("getName", name);
        a.put("getOwner", owner);
        a.put("getFleetMember", member);
        a.put("isAlive", true);
        a.put("isStationModule", module);
        a.put("getLocation", new Vector2f(0f, 0f));
        a.put("getHullSize", ShipAPI.HullSize.CRUISER);
        a.put("getId", name);
        return fake(ShipAPI.class, a);
    }

    private static CombatEngineAPI engine(List<ShipAPI> ships) {
        return fake(CombatEngineAPI.class, Map.of("getShips", ships));
    }

    /**
     * A modular ship's module may report its parent's fleet member. Before, it took the parent's key,
     * and the ship map kept whichever came last, so an order to the parent could land on the module.
     */
    @Test
    void modulesNeverTakeTheirParentsKey() {
        FleetMemberAPI parentMember = member("m1");
        ShipAPI parent = ship("Parent", 1, parentMember, false);
        ShipAPI module = ship("Parent module", 1, parentMember, true);
        JointRosterReader.Snapshot snap = JointRosterReader.read(engine(List.of(parent, module)));
        assertEquals(1, snap.roster().entries().size());
        assertSame(parent, snap.ships().get("e:m1"));
        assertEquals("Parent", snap.roster().get("e:m1").name());
    }

    @Test
    void aModuleWithItsOwnMemberIsStillLeftOut() {
        ShipAPI parent = ship("Station", 1, member("s1"), false);
        ShipAPI module = ship("Station gun", 1, member("s1-mod"), true);
        JointRosterReader.Snapshot snap = JointRosterReader.read(engine(List.of(module, parent)));
        assertEquals(List.of("e:s1"), snap.roster().entries().stream().map(JointRoster.Entry::key).toList());
    }

    @Test
    void twoShipsOnOneKeyKeepTheFirstInBothMaps() {
        FleetMemberAPI shared = member("dup");
        ShipAPI first = ship("First", 1, shared, false);
        ShipAPI second = ship("Second", 1, shared, false);
        JointRosterReader.Snapshot snap = JointRosterReader.read(engine(List.of(first, second)));
        assertEquals(1, snap.roster().entries().size());
        assertSame(first, snap.ships().get("e:dup"));
        assertEquals("First", snap.roster().get("e:dup").name());
    }

    @Test
    void fightersDronesAndPodsStayOut() {
        assertFalse(JointRosterReader.listed(null));
        assertFalse(JointRosterReader.listed(fake(ShipAPI.class, Map.of("isFighter", true))));
        assertFalse(JointRosterReader.listed(fake(ShipAPI.class, Map.of("isDrone", true))));
        assertFalse(JointRosterReader.listed(fake(ShipAPI.class, Map.of("isShuttlePod", true))));
        assertFalse(JointRosterReader.listed(fake(ShipAPI.class, Map.of("isStationModule", true))));
        assertTrue(JointRosterReader.listed(fake(ShipAPI.class, Map.of())));
    }
}
