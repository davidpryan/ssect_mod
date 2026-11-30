package coop.interaction;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issue #80: a shared dock is checked again while it is held, not only when a player docks. */
class CoopStationRecheckTest {

    private static final String HOST = "host";
    private static final String GUEST = "guest";
    private static final String STATION = "jangala";

    /** The fake world: which stations turned hostile, and who made each station's faction hostile. */
    private final Set<String> hostile = new HashSet<>();
    private final Map<String, String> actor = new HashMap<>();

    private List<CoopStationRecheck.Undock> plan(CoopInteractionGate gate) {
        return CoopStationRecheck.plan(gate, key -> !hostile.contains(key), actor::get);
    }

    private static CoopInteractionGate bothDocked() {
        CoopInteractionGate gate = new CoopInteractionGate();
        assertTrue(gate.arbitrate(STATION, HOST, "Jangala", true).accepted());
        assertTrue(gate.arbitrate(STATION, GUEST, "Jangala", true).accepted());
        return gate;
    }

    @Test
    void aShareableStationTwoPlayersHoldIsLeftAlone() {
        assertTrue(plan(bothDocked()).isEmpty());
    }

    @Test
    void theHostStartsAFightAndTheGuestIsUndocked() {
        CoopInteractionGate gate = bothDocked();
        assertTrue(plan(gate).isEmpty(), "shareable at first");

        hostile.add(STATION);
        actor.put(STATION, HOST);
        List<CoopStationRecheck.Undock> undocks = plan(gate);

        assertEquals(1, undocks.size());
        CoopStationRecheck.Undock undock = undocks.get(0);
        assertEquals(GUEST, undock.playerId());
        assertEquals(STATION, undock.stationKey());
        assertEquals("Jangala", undock.stationName());
        assertTrue(CoopStationRecheck.isUndockReason(undock.reason()));
        assertEquals("Host started a fight at Jangala; you were undocked.",
                CoopStationRecheck.undockLine(undock.reason(), "Host", undock.stationName()));
    }

    @Test
    void theGuestStartsAFightAndTheHostIsUndocked() {
        CoopInteractionGate gate = bothDocked();
        hostile.add(STATION);
        actor.put(STATION, GUEST);

        List<CoopStationRecheck.Undock> undocks = plan(gate);

        assertEquals(1, undocks.size());
        assertEquals(HOST, undocks.get(0).playerId(), "both players are treated alike");
    }

    @Test
    void thePartnerAtTheShopIsUndockedToo() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate(STATION, HOST, "Jangala", true);
        gate.arbitrate(CoopSharedStation.shopIdFor(STATION), GUEST, "Jangala");
        hostile.add(STATION);
        actor.put(STATION, HOST);

        List<CoopStationRecheck.Undock> undocks = plan(gate);

        assertEquals(1, undocks.size());
        assertEquals(GUEST, undocks.get(0).playerId());
    }

    @Test
    void theStarterAlreadyOnTheDefenceFleetStillUndocksThePartner() {
        // Engaging the station moves the starter's dialog onto the station's fleet, a claim of its own.
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate(STATION, GUEST, "Jangala", true);
        gate.arbitrate("station_fleet_1", HOST, "Jangala Station");
        hostile.add(STATION);
        actor.put(STATION, HOST);

        List<CoopStationRecheck.Undock> undocks = plan(gate);

        assertEquals(1, undocks.size());
        assertEquals(GUEST, undocks.get(0).playerId());
    }

    @Test
    void aStarterInNoDialogIsNoFightAndAPlayerAloneStaysDocked() {
        // The faction turned hostile through an event far away: one player alone keeps the dialog,
        // as vanilla does.
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate(STATION, GUEST, "Jangala", true);
        hostile.add(STATION);
        actor.put(STATION, HOST);

        assertTrue(plan(gate).isEmpty());
    }

    @Test
    void withNobodyToBlameTheSecondPlayerToDockIsUndocked() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate(STATION, GUEST, "Jangala", true);
        gate.arbitrate(STATION, HOST, "Jangala", true);
        hostile.add(STATION);

        List<CoopStationRecheck.Undock> undocks = plan(gate);

        assertEquals(1, undocks.size());
        assertEquals(HOST, undocks.get(0).playerId(), "the guest docked first");
        assertEquals("Jangala is no longer open to both of you; you were undocked.",
                CoopStationRecheck.undockLine(undocks.get(0).reason(), "Guest", "Jangala"));
    }

    @Test
    void releasingTheUndockedPlayersClaimsEndsTheRecheck() {
        CoopInteractionGate gate = bothDocked();
        hostile.add(STATION);
        actor.put(STATION, HOST);
        for (CoopStationRecheck.Undock undock : plan(gate)) {
            for (CoopInteractionClaim claim : gate.snapshot()) {
                if (claim.playerId().equals(undock.playerId())
                        && undock.stationKey().equals(CoopSharedStation.stationOf(claim))) {
                    gate.release(claim.entityId(), claim.playerId());
                }
            }
        }

        assertTrue(plan(gate).isEmpty(), "undocked once, not every frame");
        assertTrue(gate.holds(STATION, HOST), "the player who started the fight keeps the dialog");
        assertFalse(gate.holds(STATION, GUEST));
    }

    @Test
    void anotherStationsHostilityTouchesNoOneHere() {
        CoopInteractionGate gate = bothDocked();
        hostile.add("sindria");
        actor.put("sindria", HOST);

        assertTrue(plan(gate).isEmpty());
    }

    @Test
    void onlyTheUndockReasonIsAnUndock() {
        assertFalse(CoopStationRecheck.isUndockReason("already_claimed_by:host"));
        assertFalse(CoopStationRecheck.isUndockReason(null));
        assertTrue(CoopStationRecheck.isUndockReason(CoopStationRecheck.UNDOCK_REASON_PREFIX + "fight"));
        assertEquals("The other player started a fight at the station; you were undocked.",
                CoopStationRecheck.undockLine(CoopStationRecheck.UNDOCK_REASON_PREFIX + "fight", null, null));
    }
}
