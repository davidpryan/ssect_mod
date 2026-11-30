package coop.fleet;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The host fleet flags a guest's mirror needs to open the same conversation (ships in distress,
 * distress-call responders, scavengers), and the guest's outcomes going back to the host.
 */
class CoopFleetTalkTest {

    private static final Object EVENT = new Object();

    // ---- Codec ---------------------------------------------------------------------------------

    @Test
    void theSetRoundTripsSortedAndLeavesOutFleetsWithNothingToSay() {
        Map<String, String> flagged = new LinkedHashMap<>();
        flagged.put("fleet_b", "S");
        flagged.put("fleet_a", "HD");
        flagged.put("fleet_c", "");
        flagged.put("odd|id", "R");

        String encoded = CoopFleetTalk.encodeSet(flagged);

        assertEquals("fleet_a|DH\nfleet_b|S\nodd\\|id|R", encoded, "codes in a fixed order, ids escaped");
        Map<String, String> decoded = CoopFleetTalk.decodeSet(encoded);
        assertEquals(Map.of("fleet_a", "DH", "fleet_b", "S", "odd|id", "R"), decoded);
        assertEquals(CoopFleetTalk.setHash(Map.of("fleet_a", "HD")), CoopFleetTalk.setHash(Map.of("fleet_a", "DH")));
    }

    @Test
    void unknownCodesAreDroppedAndAnEmptySetIsEmpty() {
        assertEquals(Map.of("fleet_a", "S"), CoopFleetTalk.decodeSet("fleet_a|SXZ\nfleet_b|Q"));
        assertTrue(CoopFleetTalk.decodeSet("").isEmpty());
        assertTrue(CoopFleetTalk.decodeSet(null).isEmpty());
        assertEquals("", CoopFleetTalk.encodeSet(null));
    }

    @Test
    void aMalformedLineIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CoopFleetTalk.decodeSet("no-codes-here"));
        assertThrows(IllegalArgumentException.class, () -> CoopFleetTalk.decodeSet("|D"));
    }

    @Test
    void onlyTheFourConversationFlagsAreCopiedAndNeverTheSupportFleetKeys() {
        List<String> keys = new ArrayList<>();
        for (CoopFleetTalk.Flag flag : CoopFleetTalk.Flag.values()) {
            keys.add(flag.key());
        }
        assertEquals(List.of("$distress", "$distressTurnHostile", "$distressResponse", "$isScavenger"), keys);
        for (String key : keys) {
            assertFalse(key.startsWith("$supportFleet") || key.startsWith("$resuppliedPlayer"));
        }
        assertEquals("DRS", CoopFleetTalk.codesOf(key -> !key.equals("$distressTurnHostile")));
    }

    // ---- Guest: mirrors follow the host --------------------------------------------------------

    @Test
    void aMirrorGetsTheHostsFlagsAndAShipInDistressGetsThisGamesEvent() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror distressed = new FakeMirror("fleet_a");
        FakeMirror scavenger = new FakeMirror("fleet_b");
        FakeMirror quiet = new FakeMirror("fleet_c");
        List<String> sent = new ArrayList<>();

        int changes = talk.reconcileGuest(Map.of("fleet_a", "DH", "fleet_b", "S"),
                List.of(distressed, scavenger, quiet), EVENT, outbox(sent));

        assertEquals(3, changes);
        assertEquals(true, distressed.memory.get("$distress"));
        assertEquals(true, distressed.memory.get("$distressTurnHostile"));
        assertSame(EVENT, distressed.memory.get(CoopFleetTalk.DISTRESS_EVENT_REF), "its rules call into it");
        assertEquals(true, scavenger.memory.get("$isScavenger"));
        assertTrue(quiet.memory.isEmpty());
        assertTrue(sent.isEmpty());

        assertEquals(0, talk.reconcileGuest(Map.of("fleet_a", "DH", "fleet_b", "S"),
                List.of(distressed, scavenger, quiet), EVENT, outbox(sent)), "nothing new");
    }

    @Test
    void withNoEventToCallTheDistressWaitsAndIsWrittenOnceThereIsOne() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("fleet_a");
        List<String> sent = new ArrayList<>();

        talk.reconcileGuest(Map.of("fleet_a", "DH"), List.of(mirror), null, outbox(sent));
        assertFalse(mirror.memory.containsKey("$distress"), "a distress whose rules would call nothing");
        assertEquals(true, mirror.memory.get("$distressTurnHostile"));
        assertTrue(sent.isEmpty(), "a flag never written is not an outcome");

        talk.reconcileGuest(Map.of("fleet_a", "DH"), List.of(mirror), EVENT, outbox(sent));
        assertEquals(true, mirror.memory.get("$distress"));
        assertEquals("DH", talk.appliedCodes("fleet_a"));
    }

    @Test
    void theHostDroppingAFlagTakesItOffTheMirror() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("fleet_a");
        List<String> sent = new ArrayList<>();
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));

        // The host's own player helped it, or its timer ran out.
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));

        assertFalse(mirror.memory.containsKey("$distress"));
        assertFalse(mirror.memory.containsKey(CoopFleetTalk.DISTRESS_EVENT_REF));
        assertEquals("", talk.appliedCodes("fleet_a"));
        assertTrue(sent.isEmpty());
    }

    // ---- Fork #113: talking a fleet into leaving the guest alone ---------------------------------

    @Test
    void payingTheTitheIsReportedSoTheHostsFleetStopsToo() {
        // LPTithePay: MakeOtherFleetNonHostile tithe true 30 on the guest's mirror.
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("pather_1");
        List<String> sent = new ArrayList<>();
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));
        assertTrue(sent.isEmpty());

        mirror.nonHostile.put("tithe", 30f);
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));
        mirror.nonHostile.put("tithe", 29.6f); // the expiry counting down is not news
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));

        assertEquals(List.of("pather_1:nh+|tithe|30.00|1"), sent);
    }

    @Test
    void aReasonTakenOffOrPaidAgainIsReportedEachTime() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("pirate_1");
        List<String> sent = new ArrayList<>();
        mirror.nonHostile.put("pirateCargo", 30f);
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));
        mirror.nonHostile.remove("pirateCargo");
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));
        mirror.nonHostile.put("pirateCargo", 30f);
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));

        assertEquals(List.of("pirate_1:nh+|pirateCargo|30.00|1", "pirate_1:nh-|pirateCargo|2",
                "pirate_1:nh+|pirateCargo|30.00|3"), sent);
    }

    @Test
    void theDiffSetsExtendsAndClearsByReason() {
        List<CoopFleetTalk.NonHostile> changes = CoopFleetTalk.nonHostileChanges(
                Map.of("a", 10f, "b", 5f, "c", -1f), Map.of("a", 9.9f, "b", 20f, "d", -1f));
        assertEquals(List.of(new CoopFleetTalk.NonHostile(true, "b", 20f),
                new CoopFleetTalk.NonHostile(true, "d", -1f),
                new CoopFleetTalk.NonHostile(false, "c", -1f)), changes);
        assertEquals(List.of(new CoopFleetTalk.NonHostile(true, "a", -1f)),
                CoopFleetTalk.nonHostileChanges(Map.of("a", 3f), Map.of("a", -1f)),
                "a reason made permanent is news");
        assertTrue(CoopFleetTalk.nonHostileChanges(Map.of("a|x", 1f), Map.of()).isEmpty(),
                "a reason the wire cannot carry is never sent");
    }

    @Test
    void theHostAppliesTheReasonAndAnOlderOutcomeStillWorks() {
        FakeHostFleet fleet = new FakeHostFleet();
        assertEquals("nh+", CoopFleetTalk.applyOutcome(fleet, "nh+|tithe|30.00|4"));
        assertEquals("nh-", CoopFleetTalk.applyOutcome(fleet, "nh-|tithe"));
        assertEquals("nh+", CoopFleetTalk.applyOutcome(fleet, "nh+|fwt|-1"));
        assertEquals(List.of("nonHostile tithe true 30.0", "nonHostile tithe false -1.0",
                "nonHostile fwt true -1.0"), fleet.calls);
        assertEquals("unknown", CoopFleetTalk.applyOutcome(fleet, "nh+|tithe|soon"));
        assertEquals("unknown", CoopFleetTalk.applyOutcome(fleet, "nh+||5"));
        assertEquals("none", CoopFleetTalk.applyOutcome(new FakeHostFleet(), "undistress"));
    }

    @Test
    void aGoneMirrorForgetsItsReasons() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("pather_1");
        List<String> sent = new ArrayList<>();
        mirror.nonHostile.put("tithe", 30f);
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));
        talk.reconcileGuest(Map.of(), List.of(), EVENT, outbox(sent));
        talk.reconcileGuest(Map.of(), List.of(mirror), EVENT, outbox(sent));

        assertEquals(2, sent.size(), "a mirror made again reports what it carries afresh");
    }

    // ---- Guest: its own dialogs ----------------------------------------------------------------

    @Test
    void sellingFuelToAShipInDistressIsReportedOnceAndTheFlagStaysOff() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("fleet_a");
        List<String> sent = new ArrayList<>();
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));

        mirror.memory.remove("$distress"); // vanilla's undistress, run by the guest's own dialog
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));

        assertEquals(List.of("fleet_a:undistress"), sent);
        assertFalse(mirror.memory.containsKey("$distress"), "the host still says D, but nothing changed there");
    }

    @Test
    void takingAllTheCrewIsReportedAsCrewSoTheHostScuttlesToo() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("fleet_a");
        List<String> sent = new ArrayList<>();
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));

        mirror.memory.remove("$distress");
        mirror.memory.put(CoopFleetTalk.TOOK_CREW_FLAG, true);
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));

        assertEquals(List.of("fleet_a:crew"), sent);
    }

    @Test
    void aSmallCrewTakeThenAFuelSaleIsAPlainUndistress() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("fleet_a");
        List<String> sent = new ArrayList<>();
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));

        mirror.memory.put(CoopFleetTalk.TOOK_CREW_FLAG, true); // too few to end the distress
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));
        assertTrue(sent.isEmpty());

        mirror.memory.remove("$distress");
        talk.reconcileGuest(Map.of("fleet_a", "D"), List.of(mirror), EVENT, outbox(sent));
        assertEquals(List.of("fleet_a:undistress"), sent, "vanilla scuttled nothing for that take");
    }

    @Test
    void aResponderThatHasHelpedIsReported() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("fleet_r");
        List<String> sent = new ArrayList<>();
        talk.reconcileGuest(Map.of("fleet_r", "R"), List.of(mirror), EVENT, outbox(sent));
        assertEquals(true, mirror.memory.get("$distressResponse"));

        mirror.memory.remove("$distressResponse"); // DistressResponse.unrespond on the mirror
        talk.reconcileGuest(Map.of("fleet_r", "R"), List.of(mirror), EVENT, outbox(sent));

        assertEquals(List.of("fleet_r:unrespond"), sent);
    }

    @Test
    void aMirrorMadeAgainIsWrittenAfresh() {
        CoopFleetTalk talk = new CoopFleetTalk();
        List<String> sent = new ArrayList<>();
        talk.reconcileGuest(Map.of("fleet_b", "S"), List.of(new FakeMirror("fleet_b")), EVENT, outbox(sent));

        talk.reconcileGuest(Map.of("fleet_b", "S"), List.of(), EVENT, outbox(sent));
        FakeMirror again = new FakeMirror("fleet_b");
        talk.reconcileGuest(Map.of("fleet_b", "S"), List.of(again), EVENT, outbox(sent));

        assertEquals(true, again.memory.get("$isScavenger"));
        assertTrue(sent.isEmpty(), "a mirror that went away is not a dialog outcome");
    }

    @Test
    void resetForgetsEveryMirror() {
        CoopFleetTalk talk = new CoopFleetTalk();
        FakeMirror mirror = new FakeMirror("fleet_b");
        talk.reconcileGuest(Map.of("fleet_b", "S"), List.of(mirror), EVENT, null);
        talk.reset();
        assertEquals("", talk.appliedCodes("fleet_b"));
    }

    // ---- Host: outcomes ------------------------------------------------------------------------

    @Test
    void eachOutcomeRunsVanillasStepsOnlyWhileTheFleetStillHasTheFlag() {
        FakeHostFleet fleet = new FakeHostFleet("$distress");
        assertEquals("undistress", CoopFleetTalk.applyOutcome(fleet, "undistress"));
        assertEquals(List.of("undistress"), fleet.calls);
        assertEquals("none", CoopFleetTalk.applyOutcome(fleet, "undistress"), "already done");

        FakeHostFleet crewed = new FakeHostFleet("$distress");
        assertEquals("crew", CoopFleetTalk.applyOutcome(crewed, "crew"));
        assertEquals(List.of("undistress", "scuttle"), crewed.calls);
        assertEquals("none", CoopFleetTalk.applyOutcome(crewed, "crew"), "never scuttles twice");

        FakeHostFleet responder = new FakeHostFleet("$distressResponse");
        assertEquals("unrespond", CoopFleetTalk.applyOutcome(responder, "unrespond"));
        assertEquals(List.of("unrespond"), responder.calls);
        assertEquals("none", CoopFleetTalk.applyOutcome(responder, "unrespond"));
        assertEquals("none", CoopFleetTalk.applyOutcome(new FakeHostFleet(), "crew"));
        assertEquals("unknown", CoopFleetTalk.applyOutcome(new FakeHostFleet("$distress"), "bribe"));
    }

    // ---- Fakes ---------------------------------------------------------------------------------

    private static CoopFleetTalk.Outbox outbox(List<String> sent) {
        return (fleetId, outcome) -> sent.add(fleetId + ":" + outcome);
    }

    private static final class FakeMirror implements CoopFleetTalk.MirrorMemory {
        final String id;
        final Map<String, Object> memory = new HashMap<>();
        final Map<String, Float> nonHostile = new LinkedHashMap<>();

        @Override
        public Map<String, Float> nonHostileReasons() {
            return nonHostile;
        }

        FakeMirror(String id) {
            this.id = id;
        }

        @Override
        public String fleetId() {
            return id;
        }

        @Override
        public boolean has(String key) {
            return memory.containsKey(key);
        }

        @Override
        public void set(String key, Object value) {
            memory.put(key, value);
        }

        @Override
        public void unset(String key) {
            memory.remove(key);
        }
    }

    private static final class FakeHostFleet implements CoopFleetTalk.HostFleet {
        final Map<String, Object> memory = new HashMap<>();
        final List<String> calls = new ArrayList<>();

        @Override
        public void setNonHostile(String reason, boolean value, float days) {
            calls.add("nonHostile " + reason + " " + value + " " + days);
        }

        FakeHostFleet(String... keys) {
            for (String key : keys) {
                memory.put(key, true);
            }
        }

        @Override
        public boolean has(String key) {
            return memory.containsKey(key);
        }

        @Override
        public void undistress() {
            calls.add("undistress");
            memory.remove("$distress");
        }

        @Override
        public void scuttleForCrew() {
            calls.add("scuttle");
        }

        @Override
        public void unrespond() {
            calls.add("unrespond");
            memory.remove("$distressResponse");
        }
    }
}
