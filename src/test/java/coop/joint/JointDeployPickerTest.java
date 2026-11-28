package coop.joint;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class JointDeployPickerTest {

    private static JointDeployPicker.Reserve r(String id, boolean flag, boolean civ, float cr, float dp, int order) {
        return new JointDeployPicker.Reserve(id, id.toUpperCase(), flag, civ, false, cr, dp, order);
    }

    @Test
    void flagshipFirstThenCombatShipsInFleetOrderThenCivilians() {
        List<JointDeployPicker.Reserve> reserves = List.of(r("tanker", false, true, 0.7f, 5, 0),
                r("frigate", false, false, 0.7f, 5, 2), r("cruiser", false, false, 0.7f, 15, 1),
                r("flag", true, false, 0.7f, 30, 3));
        assertEquals("flag", JointDeployPicker.pick(reserves, 0f, 100f).reserve().memberId());
        assertEquals("cruiser", JointDeployPicker.pick(reserves.subList(0, 3), 0f, 100f).reserve().memberId());
        assertEquals("tanker", JointDeployPicker.pick(reserves.subList(0, 1), 0f, 100f).reserve().memberId());
    }

    @Test
    void skipsShipsThatCannotFightAndThoseOverBudget() {
        List<JointDeployPicker.Reserve> reserves = List.of(
                new JointDeployPicker.Reserve("mothballed", "M", false, false, true, 0.7f, 5, 0),
                r("broken", false, false, 0f, 5, 1), r("big", false, false, 0.7f, 40, 2),
                r("small", false, false, 0.7f, 8, 3));
        assertEquals("small", JointDeployPicker.pick(reserves, 90f, 100f).reserve().memberId());
        assertFalse(JointDeployPicker.pick(reserves, 95f, 100f).deploys());
        assertEquals("big", JointDeployPicker.pick(reserves, 95f, 0f).reserve().memberId(), "0 max means unchecked");
        assertFalse(JointDeployPicker.pick(List.of(), 0f, 100f).deploys());
        assertEquals("No reserve ship is ready to fight",
                JointDeployPicker.pick(reserves.subList(0, 2), 0f, 100f).message());
    }

    @Test
    void entryPointsSpreadAlongThePlayerEdge() {
        float[] a = JointDeployPicker.entryPoint(0, 12000f, 10000f);
        float[] b = JointDeployPicker.entryPoint(1, 12000f, 10000f);
        assertEquals(-3800f, a[1]);
        assertEquals(90f, a[2]);
        assertNotEquals(a[0], b[0]);
        assertEquals(a[0], JointDeployPicker.entryPoint(5, 12000f, 10000f)[0]);
    }

    @Test
    void theHotkeyHasADefaultKeyAndIsNotAnOrder() {
        assertEquals(JointWingman.Action.DEPLOY_NEXT, JointKeyBindings.partnerDefaults().actionFor(210, true), "Insert, Cooperative Combat's pilot next ship");
        JointWingman.Outcome out = JointWingman.build(JointWingman.Action.DEPLOY_NEXT, new JointWingman.Context(
                JointSeat.PARTNER, JointRoster.empty(), null, null, List.of(), null, ""), -1);
        assertEquals(null, out.order());
    }
}
