package coop.interaction;

import coop.colony.CoopAdminShare;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #86: two players docked at one station hire from its comm directory one at a time, so the
 * same administrator is hired once, sits once on both rosters and is paid for once.
 */
class CoopCommDirectoryHireTest {

    private static final String STATION = "jangala";
    private static final String DESK = CoopSharedStation.commIdFor(STATION);
    private static final String HOST = "host-player";
    private static final String GUEST = "guest-player";
    private static final String ADMIN = "admin_x";
    private static final int BONUS = 5000;

    @Test
    void twoHiresOfTheSamePersonOnTheSameFrameHireThemOnce() {
        CoopInteractionGate hostGate = new CoopInteractionGate();
        CoopInteractionGate guestMirror = new CoopInteractionGate();
        FakeGame host = new FakeGame(hostGate, HOST, "Guest");
        FakeGame guest = new FakeGame(guestMirror, GUEST, "Host");
        host.pool.add(ADMIN);
        guest.pool.add(ADMIN);

        // Frame 1: both open the administrator in the comm directory. The host's desk claim is
        // arbitrated on its own game at once; the guest's is on its way to the host.
        CoopInteractionGate.ClaimResult hostClaim = hostGate.arbitrate(DESK, HOST, "Jangala");
        assertTrue(hostClaim.accepted());

        // Same frame: both press Hire.
        CoopCommDirectoryHire.Frame hostFrame = host.frame(false);
        CoopCommDirectoryHire.Frame guestFrame = guest.frame(false);
        host.pressHire(hostFrame);
        guest.pressHire(guestFrame);

        assertEquals(CoopCommDirectoryHire.State.ALLOWED, hostFrame.state());
        assertFalse(hostFrame.holdHireOptions());
        assertEquals(CoopCommDirectoryHire.State.WAITING, guestFrame.state(),
                "the guest does not hold the desk until the host says so");
        assertTrue(guestFrame.holdHireOptions(), "a greyed Hire cannot be pressed");

        // The messages cross: the host's accept reaches the guest, the guest's claim loses on the host.
        guestMirror.applyAccepted(hostClaim.claim());
        assertFalse(hostGate.arbitrate(DESK, GUEST, "Jangala").accepted(), "the desk is one player at a time");
        CoopCommDirectoryHire.Frame told = guest.frame(false);
        assertEquals(CoopCommDirectoryHire.State.PARTNER_AT_DESK, told.state());
        assertEquals("Host is using the comm directory here. Hiring opens for you when they step away.",
                told.line());
        guest.pressHire(told);

        // The host ends the conversation and lets go of the desk; the guest asks for the market as it
        // is now (the host's pool no longer has the administrator).
        hostGate.release(DESK, HOST);
        guestMirror.release(DESK, HOST);
        guest.pool.retainAll(host.pool);
        CoopCommDirectoryHire.Frame gone = guest.frame(false);
        assertEquals(CoopCommDirectoryHire.State.GONE, gone.state());
        assertTrue(gone.holdHireOptions());
        assertEquals("Admin X is no longer for hire: Host hired them first.", gone.line());
        guest.pressHire(gone);
        assertNull(guest.frame(false).line(), "said once");

        // The shared roster then carries them to the guest's game.
        CoopAdminShare hostShare = new CoopAdminShare(host.admins, () -> true);
        CoopAdminShare guestShare = new CoopAdminShare(guest.admins, () -> true);
        String guestAfter = guestShare.apply(CoopAdminShare.ROSTER, hostShare.read().get(CoopAdminShare.ROSTER));
        hostShare.apply(CoopAdminShare.ROSTER, guestAfter);

        assertEquals(1, host.hires + guest.hires, "one hire");
        assertEquals(Set.of(ADMIN), host.admins.roster.keySet(), "one person on the host's roster");
        assertEquals(Set.of(ADMIN), guest.admins.roster.keySet(), "the same one person on the guest's");
        assertEquals(BONUS, host.paid + guest.paid, "one hiring bonus");
        // One salary: each game charges its roster's salaries, and each roster holds the administrator
        // once, which the month-end colony split (coop.sharedAdmins) halves between the two players.
        assertEquals(1, host.admins.roster.size());
        assertEquals(1, guest.admins.roster.size());
    }

    @Test
    void whenTheGuestsClaimIsDrainedFirstTheGuestHiresAndTheHostIsTold() {
        CoopInteractionGate hostGate = new CoopInteractionGate();
        CoopInteractionGate guestMirror = new CoopInteractionGate();
        FakeGame host = new FakeGame(hostGate, HOST, "Guest");
        FakeGame guest = new FakeGame(guestMirror, GUEST, "Host");
        host.pool.add(ADMIN);
        guest.pool.add(ADMIN);

        // Same frame on the host: the guest's claim is drained before the host's own click claims.
        CoopInteractionGate.ClaimResult guestClaim = hostGate.arbitrate(DESK, GUEST, "Jangala");
        assertTrue(guestClaim.accepted());
        assertFalse(hostGate.arbitrate(DESK, HOST, "Jangala").accepted());
        CoopCommDirectoryHire.Frame hostFrame = host.frame(false);
        CoopCommDirectoryHire.Frame guestFrame = guest.frame(false);
        host.pressHire(hostFrame);
        guest.pressHire(guestFrame);
        assertEquals(CoopCommDirectoryHire.State.PARTNER_AT_DESK, hostFrame.state());
        assertEquals(CoopCommDirectoryHire.State.WAITING, guestFrame.state());

        // The accept lands; the guest's Hire is live now and it hires.
        guestMirror.applyAccepted(guestClaim.claim());
        CoopCommDirectoryHire.Frame allowed = guest.frame(false);
        assertEquals(CoopCommDirectoryHire.State.ALLOWED, allowed.state());
        guest.pressHire(allowed);

        // The guest's hire goes out before its desk release, on one ordered stream.
        host.pool.remove(ADMIN);
        hostGate.release(DESK, GUEST);
        CoopCommDirectoryHire.Frame gone = host.frame(false);
        assertEquals(CoopCommDirectoryHire.State.GONE, gone.state());
        assertEquals("Admin X is no longer for hire: Guest hired them first.", gone.line());
        host.pressHire(gone);

        CoopAdminShare hostShare = new CoopAdminShare(host.admins, () -> true);
        CoopAdminShare guestShare = new CoopAdminShare(guest.admins, () -> true);
        String hostAfter = hostShare.apply(CoopAdminShare.ROSTER, guestShare.read().get(CoopAdminShare.ROSTER));
        guestShare.apply(CoopAdminShare.ROSTER, hostAfter);

        assertEquals(1, host.hires + guest.hires);
        assertEquals(Set.of(ADMIN), host.admins.roster.keySet());
        assertEquals(Set.of(ADMIN), guest.admins.roster.keySet());
        assertEquals(BONUS, guest.paid);
        assertEquals(0, host.paid);
    }

    @Test
    void thePartnerSteppingAwayWithoutHiringOpensHiringWithOneLine() {
        CoopInteractionGate gate = new CoopInteractionGate();
        CoopCommDirectoryHire hire = new CoopCommDirectoryHire();
        gate.arbitrate(DESK, HOST, "Jangala");

        CoopCommDirectoryHire.Frame waiting = hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", true, false);
        assertEquals(CoopCommDirectoryHire.State.PARTNER_AT_DESK, waiting.state());
        assertNull(hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", true, false).line(), "said once");

        gate.release(DESK, HOST);
        assertEquals(CoopCommDirectoryHire.State.WAITING,
                hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", true, false).state());
        gate.arbitrate(DESK, GUEST, "Jangala");
        CoopCommDirectoryHire.Frame syncing = hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", true, true);
        assertEquals(CoopCommDirectoryHire.State.WAITING, syncing.state(), "held until the fresh stock lands");
        assertTrue(syncing.holdHireOptions());

        CoopCommDirectoryHire.Frame open = hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", true, false);
        assertEquals(CoopCommDirectoryHire.State.ALLOWED, open.state());
        assertFalse(open.holdHireOptions());
        assertEquals("Host has left the comm directory. Hiring is open to you now.", open.line());
        assertNull(hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", true, false).line());
    }

    @Test
    void outsideAHireAtASharedStationNothingIsHeld() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate(DESK, HOST, "Jangala");
        CoopCommDirectoryHire hire = new CoopCommDirectoryHire();

        CoopCommDirectoryHire.Frame noStation = hire.onFrame(gate, null, GUEST, "Host", ADMIN, "Admin X", true, false);
        assertEquals(CoopCommDirectoryHire.State.NONE, noStation.state(), "the rule off, or not a shared dock");
        assertFalse(noStation.holdHireOptions());
        assertEquals(CoopCommDirectoryHire.State.NONE,
                hire.onFrame(gate, STATION, GUEST, "Host", null, null, true, false).state(), "no conversation");
        CoopCommDirectoryHire.Frame contact = hire.onFrame(gate, STATION, GUEST, "Host", "contact_y", "Y", false, false);
        assertEquals(CoopCommDirectoryHire.State.NONE, contact.state(), "someone never for hire is not a hire");
        assertFalse(contact.holdHireOptions());
        assertNull(contact.line());
    }

    @Test
    void someoneWhoStopsBeingForHireWithoutThePartnerIsNotBlamedOnThem() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate(DESK, GUEST, "Jangala");
        CoopCommDirectoryHire hire = new CoopCommDirectoryHire();
        assertEquals(CoopCommDirectoryHire.State.ALLOWED,
                hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", true, false).state());

        CoopCommDirectoryHire.Frame gone = hire.onFrame(gate, STATION, GUEST, "Host", ADMIN, "Admin X", false, false);
        assertEquals(CoopCommDirectoryHire.State.GONE, gone.state());
        assertEquals("Admin X is no longer for hire.", gone.line());
    }

    @Test
    void theHireDeskIsItsOwnOnePlayerClaimAtTheStation() {
        CoopInteractionGate gate = new CoopInteractionGate();
        gate.arbitrate(STATION, GUEST, "Jangala", true);
        assertTrue(gate.arbitrate(DESK, HOST, "Jangala").accepted());
        assertFalse(gate.arbitrate(DESK, GUEST, "Jangala", true).accepted(), "never shared, even when asked");

        assertTrue(gate.partnerAtComm(STATION, GUEST));
        assertFalse(gate.partnerAtComm(STATION, HOST), "your own desk claim is not the partner's");
        assertFalse(gate.partnerAtShop(STATION, GUEST), "the desk is not the shop");
        assertFalse(gate.partnerAtComm(null, GUEST));
        assertEquals(STATION, gate.sharedStationOf(HOST), "at the desk is still docked at the station");
        assertEquals(STATION, gate.partnerSharedStation(GUEST));

        // The shop counter and the desk are separate: the guest may trade while the host hires.
        assertTrue(gate.arbitrate(CoopSharedStation.shopIdFor(STATION), GUEST, "Jangala").accepted());
    }

    @Test
    void aDeskIdNamesItsStation() {
        assertTrue(CoopSharedStation.isCommId(DESK));
        assertEquals(STATION, CoopSharedStation.stationOfComm(DESK));
        assertFalse(CoopSharedStation.isCommId(CoopSharedStation.COMM_PREFIX), "no station key");
        assertFalse(CoopSharedStation.isCommId(CoopSharedStation.shopIdFor(STATION)));
        assertFalse(CoopSharedStation.isShopId(DESK));
        assertNull(CoopSharedStation.stationOfComm(STATION));
        assertEquals(STATION, CoopSharedStation.stationOf(new CoopInteractionClaim(DESK, "p", "J", 1L)));
        assertEquals(List.of("ome_askHire", "ome_hireYes"), CoopCommDirectoryHire.HIRE_OPTION_IDS,
                "vanilla's rules.csv option ids");
    }

    /** One player's game: its gate, its copy of the market's pool, its roster and wallet. */
    private static final class FakeGame {
        final CoopInteractionGate gate;
        final String playerId;
        final String partnerName;
        final CoopCommDirectoryHire hire = new CoopCommDirectoryHire();
        final Set<String> pool = new LinkedHashSet<>();
        final FakeAdmins admins = new FakeAdmins();
        int hires;
        int paid;

        FakeGame(CoopInteractionGate gate, String playerId, String partnerName) {
            this.gate = gate;
            this.playerId = playerId;
            this.partnerName = partnerName;
        }

        CoopCommDirectoryHire.Frame frame(boolean syncPending) {
            return hire.onFrame(gate, STATION, playerId, partnerName, ADMIN, "Admin X", pool.contains(ADMIN),
                    syncPending);
        }

        /** Vanilla's {@code hireOfficer}, reachable only through an option that is not greyed. */
        void pressHire(CoopCommDirectoryHire.Frame frame) {
            if (frame.holdHireOptions() || !pool.remove(ADMIN)) {
                return;
            }
            admins.roster.put(ADMIN, "detail-x");
            hires++;
            paid += BONUS;
        }
    }

    private static final class FakeAdmins implements CoopAdminShare.Engine {
        final Map<String, String> roster = new TreeMap<>();
        final Set<String> dismissed = new LinkedHashSet<>();

        @Override
        public Map<String, String> roster() {
            return new TreeMap<>(roster);
        }

        @Override
        public boolean hire(String personId, String detail) {
            roster.put(personId, detail);
            return true;
        }

        @Override
        public boolean dismiss(String personId) {
            roster.remove(personId);
            return true;
        }

        @Override
        public Set<String> dismissed() {
            return new LinkedHashSet<>(dismissed);
        }

        @Override
        public void markDismissed(String personId) {
            dismissed.add(personId);
        }

        @Override
        public Map<String, String> governors() {
            return new LinkedHashMap<>();
        }

        @Override
        public boolean setGovernors(Map<String, String> wanted) {
            return true;
        }
    }
}
