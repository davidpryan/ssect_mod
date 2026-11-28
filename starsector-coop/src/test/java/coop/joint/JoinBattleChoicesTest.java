package coop.joint;

import coop.combat.CoopBattleStatus;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static coop.joint.JoinBattleWire.Owner.FIGHTER;
import static coop.joint.JoinBattleWire.Owner.PARTNER;
import static coop.joint.JoinBattleWire.Pilot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JoinBattleChoicesTest {

    private static CoopBattleStatus.ShipRecord ship(String id, String name, boolean enemy) {
        return new CoopBattleStatus.ShipRecord(id, "hull", name, enemy, 0.5f, 0f, CoopBattleStatus.ShipState.ALIVE);
    }

    private static CoopBattleStatus status(CoopBattleStatus.ShipRecord... ships) {
        return new CoopBattleStatus("b1", 1, 0, List.of(ships), List.of());
    }

    @Test
    void ownShipsFirstThenTheFightersThenReservesThenWhatCannotBePicked() {
        CoopBattleStatus status = status(ship("f1", "ISS Wolfpack", false), ship("p1", "ISS Zephyr", false),
                ship("f2", "ISS Anvil", false), ship("f3", "ISS Flagship", false), ship("e1", "Pirate", true),
                ship("p2", "ISS Mine Flown", false));
        JoinBattleWire.View view = new JoinBattleWire.View(
                new JoinBattleWire.Info(JoinBattleWire.CcState.READY, "", 50f, 100f),
                List.of(new JoinBattleWire.ShipSeat("f1", Pilot.OPEN, FIGHTER, "Wolf"),
                        new JoinBattleWire.ShipSeat("p1", Pilot.OPEN, PARTNER, "Eagle"),
                        new JoinBattleWire.ShipSeat("f2", Pilot.OPEN, FIGHTER, "Enforcer"),
                        new JoinBattleWire.ShipSeat("f3", Pilot.FLAGSHIP, FIGHTER, "Onslaught"),
                        new JoinBattleWire.ShipSeat("p2", Pilot.PLAYER_2, PARTNER, "Falcon")),
                List.of(new JoinBattleWire.Reserve("m1", "ISS Big", "Paragon", FIGHTER, Pilot.NO_POINTS, 60f),
                        new JoinBattleWire.Reserve("m2", "ISS Spare", "Lasher", FIGHTER, Pilot.OPEN, 5f),
                        new JoinBattleWire.Reserve("m3", "ISS Mine Too", "Hound", PARTNER, Pilot.OPEN, 3f),
                        new JoinBattleWire.Reserve("m4", "ISS Mothball", "Atlas", FIGHTER, Pilot.NOT_READY, 5f)),
                null);

        List<JoinBattleChoices.Choice> all = JoinBattleChoices.build(status, view);
        List<String> ids = new ArrayList<>();
        for (JoinBattleChoices.Choice c : all) {
            ids.add(c.id());
        }
        assertEquals(List.of("p1", "f2", "f1", "m3", "m2", "m1"), ids,
                "no flagship, no ship already flown, no enemy, no mothballed reserve");
        assertEquals("Fly ISS Zephyr (Eagle), hull 50%, your ship", all.get(0).label());
        assertEquals(JoinBattleWire.Kind.RESERVE, all.get(3).kind());
        assertEquals("Deploy and fly ISS Mine Too (Hound), from reserve, 3 deployment points, your ship",
                all.get(3).label());
        JoinBattleChoices.Choice big = all.get(5);
        assertFalse(big.enabled());
        assertEquals("there are not enough deployment points for it", big.disabledWhy());

        assertEquals("ISS Mine Flown", JoinBattleChoices.flying(status, view));
        assertEquals("p2", JoinBattleChoices.flyingId(view));
        assertTrue(JoinBattleChoices.ownFleetPresent(view));
    }

    @Test
    void withoutTheirFleetOnlyTheFightersShipsAndNothingFlown() {
        CoopBattleStatus status = status(ship("f1", "ISS Wolfpack", false));
        JoinBattleWire.View view = new JoinBattleWire.View(null,
                List.of(new JoinBattleWire.ShipSeat("f1", Pilot.OPEN, FIGHTER, "Wolf")), List.of(), null);
        assertEquals(1, JoinBattleChoices.build(status, view).size());
        assertEquals("", JoinBattleChoices.flying(status, view));
        assertFalse(JoinBattleChoices.ownFleetPresent(view));
        assertTrue(JoinBattleChoices.build(status, null).isEmpty());
    }

    @Test
    void aShipThatIsDisabledIsNotOffered() {
        CoopBattleStatus status = new CoopBattleStatus("b1", 1, 0, List.of(new CoopBattleStatus.ShipRecord("f1",
                "hull", "ISS Hulk", false, 0f, 0f, CoopBattleStatus.ShipState.DISABLED)), List.of());
        JoinBattleWire.View view = new JoinBattleWire.View(null,
                List.of(new JoinBattleWire.ShipSeat("f1", Pilot.OPEN, FIGHTER, "Wolf")), List.of(), null);
        assertTrue(JoinBattleChoices.build(status, view).isEmpty());
    }

    @Test
    void pagesOfEight() {
        List<JoinBattleChoices.Choice> all = new ArrayList<>();
        for (int i = 0; i < 19; i++) {
            all.add(new JoinBattleChoices.Choice(JoinBattleWire.Kind.SHIP, "s" + i, "n" + i, "l" + i, true, "", false));
        }
        assertEquals(3, JoinBattleChoices.pages(all));
        assertEquals(8, JoinBattleChoices.page(all, 0).size());
        assertEquals("s16", JoinBattleChoices.page(all, 2).get(0).id());
        assertEquals(3, JoinBattleChoices.page(all, 2).size());
        assertEquals("s0", JoinBattleChoices.page(all, 3).get(0).id(), "out of range wraps to the first page");
        assertEquals(1, JoinBattleChoices.pages(List.of()));
        assertTrue(JoinBattleChoices.page(List.of(), 0).isEmpty());
    }
}
