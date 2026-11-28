package coop.campaign;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track: Teleport to Partner, over a fake fleet and a fake wire between host and guest. */
class CoopTeleportTest {

    /** One machine's fleets, screens and feed. */
    static class Game implements CoopTeleport.Engine {
        CoopTeleport.Fleet self;
        CoopTeleport.Fleet partner;
        boolean selfBusy;
        boolean partnerInBattle;
        boolean partnerBusy;
        final Set<String> knownLocations = new HashSet<>(Set.of("hyperspace", "corvus", "askonia"));
        final Map<String, List<CoopTeleport.Obstacle>> obstacles = new HashMap<>();
        final List<CoopTeleport.Landing> jumps = new ArrayList<>();
        final List<String> feed = new ArrayList<>();
        int refunds;

        @Override public CoopTeleport.Fleet self() { return self; }
        @Override public CoopTeleport.Fleet partner() { return partner; }
        @Override public boolean selfBusy() { return selfBusy; }
        @Override public boolean partnerInBattle() { return partnerInBattle; }
        @Override public boolean partnerBusy() { return partnerBusy; }

        @Override
        public List<CoopTeleport.Obstacle> obstacles(String locationKey) {
            return obstacles.getOrDefault(locationKey, List.of());
        }

        @Override
        public boolean jump(CoopTeleport.Landing landing) {
            if (!knownLocations.contains(landing.locationKey())) {
                return false;
            }
            jumps.add(landing);
            return true;
        }

        @Override public void notifyPlayer(String text) { feed.add(text); }
        @Override public void refundCooldown() { refunds++; }

        CoopTeleport.Station partnerStation;
        CoopTeleport.Station selfStation;
        final List<CoopTeleport.Landing> joinLandings = new ArrayList<>();
        final List<String> joinStations = new ArrayList<>();

        @Override public CoopTeleport.Station partnerStation() { return partnerStation; }
        @Override public CoopTeleport.Station selfStation() { return selfStation; }

        @Override
        public boolean joinAt(CoopTeleport.Landing landing, String stationKey) {
            if (!knownLocations.contains(landing.locationKey())) {
                return false;
            }
            joinLandings.add(landing);
            joinStations.add(stationKey);
            return true;
        }

        String lastLine() {
            return feed.isEmpty() ? null : feed.get(feed.size() - 1);
        }
    }

    /** One machine's end of the link; {@link #peer} receives what it sends. */
    static final class Wire implements CoopTeleport.Link {
        final boolean host;
        boolean connected = true;
        long now = 1_000L;
        int ids;
        final List<String> requests = new ArrayList<>();
        final List<String> results = new ArrayList<>();

        Wire(boolean host) {
            this.host = host;
        }

        @Override public boolean canSend() { return connected; }
        @Override public boolean isHost() { return host; }
        @Override public long nowMillis() { return now; }
        @Override public String mintId() { return "tp-" + (++ids); }
        @Override public void sendRequest(String body) { requests.add(body); }
        @Override public void sendResult(String to, String body) { results.add(body); }
    }

    static CoopTeleport.Fleet fleet(String where, float x, float y) {
        return new CoopTeleport.Fleet(where, x, y, 0f, 0f, 40f, false);
    }

    static CoopTeleport.Fleet moving(String where, float x, float y, float vx, float vy) {
        return new CoopTeleport.Fleet(where, x, y, vx, vy, 40f, false);
    }

    static float distance(CoopTeleport.Landing landing, CoopTeleport.Fleet fleet) {
        return (float) Math.hypot(landing.x() - fleet.x(), landing.y() - fleet.y());
    }

    // ---- the host's own press --------------------------------------------------------------------

    @Test
    void theHostJumpsBesideTheGuestAcrossLocations() {
        Game host = new Game();
        host.self = fleet("hyperspace", 5_000f, 5_000f);
        host.partner = fleet("corvus", 1_000f, -2_000f);
        CoopTeleport teleport = new CoopTeleport(host, new Wire(true));

        assertEquals(CoopTeleport.Outcome.JUMPED, teleport.press());

        assertEquals(1, host.jumps.size());
        CoopTeleport.Landing landing = host.jumps.get(0);
        assertEquals("corvus", landing.locationKey());
        assertEquals(40f + 40f + CoopTeleport.GAP, distance(landing, host.partner), 0.01f);
        assertEquals("Jumping to your partner.", host.lastLine());
    }

    @Test
    void theHostIsToldWhenTheGuestHasAScreenOpenOrIsFighting() {
        Game host = new Game();
        host.self = fleet("hyperspace", 0f, 0f);
        host.partner = fleet("corvus", 0f, 0f);
        Wire wire = new Wire(true);
        CoopTeleport teleport = new CoopTeleport(host, wire);

        host.partnerBusy = true;
        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.PARTNER_BUSY.text, host.lastLine());

        host.partnerBusy = false;
        host.partnerInBattle = true;
        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.PARTNER_IN_BATTLE.text, host.lastLine());

        host.partnerInBattle = false;
        host.partner = null;
        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.PARTNER_MISSING.text, host.lastLine());

        assertTrue(host.jumps.isEmpty());
        assertTrue(wire.requests.isEmpty() && wire.results.isEmpty(), "the host's own press sends nothing");
    }

    @Test
    void aPressBesideThePartnerIsRefusedAndAFarOneIsNot() {
        Game host = new Game();
        host.partner = fleet("hyperspace", 0f, 0f);
        CoopTeleport teleport = new CoopTeleport(host, new Wire(true));
        float reach = 40f + 40f + CoopTeleport.GAP + CoopTeleport.BESIDE_MARGIN;

        host.self = fleet("hyperspace", reach - 1f, 0f);
        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.BESIDE.text, host.lastLine());

        host.self = fleet("hyperspace", reach + 1f, 0f);
        assertEquals(CoopTeleport.Outcome.JUMPED, teleport.press());

        host.self = fleet("corvus", 0f, 0f);
        assertEquals(CoopTeleport.Outcome.JUMPED, teleport.press(), "same coordinates, other location");
    }

    @Test
    void nothingHappensWithoutAPartnerOrWhileBusyOrJumping() {
        Game game = new Game();
        game.self = fleet("hyperspace", 0f, 0f);
        game.partner = fleet("corvus", 0f, 0f);
        Wire wire = new Wire(true);
        CoopTeleport teleport = new CoopTeleport(game, wire);

        wire.connected = false;
        assertFalse(teleport.canPress());
        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.NO_SESSION.text, game.lastLine());

        wire.connected = true;
        game.selfBusy = true;
        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.BUSY.text, game.lastLine());

        game.selfBusy = false;
        game.self = new CoopTeleport.Fleet("hyperspace", 0f, 0f, 0f, 0f, 40f, true);
        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.JUMPING.text, game.lastLine());

        assertTrue(game.jumps.isEmpty());
        assertEquals(0, game.refunds, "a refusal at the press is the ability's to refund, not a second one");
    }

    // ---- a guest's press, end to end -----------------------------------------------------------

    /** A host and a guest wired back to back. */
    static final class Pair {
        final Game hostGame = new Game();
        final Game guestGame = new Game();
        final Wire hostWire = new Wire(true);
        final Wire guestWire = new Wire(false);
        final CoopTeleport host = new CoopTeleport(hostGame, hostWire);
        final CoopTeleport guest = new CoopTeleport(guestGame, guestWire);

        Pair() {
            hostGame.self = fleet("askonia", 3_000f, 0f);
            guestGame.self = fleet("hyperspace", -9_000f, 4_000f);
            hostGame.partner = guestGame.self; // the host's mirror of the guest
        }

        /** Carries the guest's last request to the host and the host's answer back. */
        void deliver() {
            host.onRequest(guestWire.requests.get(guestWire.requests.size() - 1), "guest-1");
            guest.onResult(hostWire.results.get(hostWire.results.size() - 1));
        }
    }

    @Test
    void aGuestAsksTheHostAndJumpsBesideTheHostsRealFleet() {
        Pair p = new Pair();

        assertEquals(CoopTeleport.Outcome.ASKED, p.guest.press());
        assertTrue(p.guestGame.jumps.isEmpty(), "nothing moves before the host answers");
        assertFalse(p.guest.canPress(), "one question at a time");
        assertTrue(p.guest.waiting());

        p.deliver();

        assertEquals(1, p.guestGame.jumps.size());
        CoopTeleport.Landing landing = p.guestGame.jumps.get(0);
        assertEquals("askonia", landing.locationKey());
        assertEquals(40f + 40f + CoopTeleport.GAP, distance(landing, p.hostGame.self), 0.01f);
        assertEquals("Jumping to your partner.", p.guestGame.lastLine());
        assertEquals("Your partner is jumping to you.", p.hostGame.lastLine());
        assertTrue(p.hostGame.jumps.isEmpty(), "the host's fleet stays put");
        assertTrue(p.guest.canPress());
        assertEquals(0, p.guestGame.refunds);
    }

    @Test
    void theHostLandsTheGuestUsingTheGuestsOwnRadius() {
        Pair p = new Pair();
        p.guestGame.self = new CoopTeleport.Fleet("hyperspace", -9_000f, 4_000f, 0f, 0f, 120f, false);

        p.guest.press();
        p.deliver();

        assertEquals(40f + 120f + CoopTeleport.GAP, distance(p.guestGame.jumps.get(0), p.hostGame.self), 0.01f);
    }

    @Test
    void theHostRefusesWhileItIsBusyOrJumpingOrTheGuestHasAScreenOpen() {
        Pair p = new Pair();

        p.hostGame.selfBusy = true;
        p.guest.press();
        p.deliver();
        assertEquals(CoopTeleport.Refusal.PARTNER_BUSY.text, p.guestGame.lastLine());

        p.hostGame.selfBusy = false;
        p.hostGame.self = new CoopTeleport.Fleet("askonia", 3_000f, 0f, 0f, 0f, 40f, true);
        p.guest.press();
        p.deliver();
        assertEquals(CoopTeleport.Refusal.PARTNER_JUMPING.text, p.guestGame.lastLine());

        p.hostGame.self = fleet("askonia", 3_000f, 0f);
        p.hostGame.partnerBusy = true;
        p.guest.press();
        p.deliver();
        assertEquals(CoopTeleport.Refusal.BUSY.text, p.guestGame.lastLine());

        assertTrue(p.guestGame.jumps.isEmpty());
        assertEquals(3, p.guestGame.refunds, "every refusal gives the cooldown back");
        assertFalse(p.hostGame.feed.contains("Your partner is jumping to you."));
    }

    @Test
    void theHostRefusesAGuestThatIsAlreadyBesideIt() {
        Pair p = new Pair();
        p.guestGame.self = fleet("askonia", 3_100f, 0f);
        p.hostGame.partner = p.guestGame.self;

        p.guest.press();
        p.deliver();

        assertEquals(CoopTeleport.Refusal.BESIDE.text, p.guestGame.lastLine());
        assertTrue(p.guestGame.jumps.isEmpty());
    }

    @Test
    void aGuestDoesNotAskWhileTheHostIsInABattle() {
        Pair p = new Pair();
        p.guestGame.partnerInBattle = true;

        assertEquals(CoopTeleport.Outcome.REFUSED, p.guest.press());

        assertTrue(p.guestWire.requests.isEmpty());
        assertEquals(CoopTeleport.Refusal.PARTNER_IN_BATTLE.text, p.guestGame.lastLine());
        assertTrue(p.guest.canPress());
    }

    @Test
    void aGuestThatOpenedADialogWhileWaitingDoesNotJump() {
        Pair p = new Pair();
        p.guest.press();
        p.guestGame.selfBusy = true;

        p.deliver();

        assertTrue(p.guestGame.jumps.isEmpty());
        assertEquals(CoopTeleport.Refusal.BUSY.text, p.guestGame.lastLine());
        assertEquals(1, p.guestGame.refunds);
    }

    @Test
    void aLandingInALocationTheGuestDoesNotHaveIsRefused() {
        Pair p = new Pair();
        p.guestGame.knownLocations.remove("askonia");

        p.guest.press();
        p.deliver();

        assertTrue(p.guestGame.jumps.isEmpty());
        assertEquals(CoopTeleport.Refusal.UNKNOWN_PLACE.text, p.guestGame.lastLine());
        assertEquals(1, p.guestGame.refunds);
    }

    @Test
    void anAnswerThatNeverComesTimesOutAndALateOneMovesNobody() {
        Pair p = new Pair();
        p.guest.press();
        String request = p.guestWire.requests.get(0);

        p.guestWire.now += CoopTeleport.REPLY_TIMEOUT_MILLIS - 1;
        p.guest.tick();
        assertTrue(p.guest.waiting(), "still inside the window");

        p.guestWire.now += 1;
        p.guest.tick();
        assertFalse(p.guest.waiting());
        assertEquals(CoopTeleport.Refusal.NO_ANSWER.text, p.guestGame.lastLine());
        assertEquals(1, p.guestGame.refunds);

        // The host was in a battle; it reads the request afterwards and says yes.
        p.host.onRequest(request, "guest-1");
        p.guest.onResult(p.hostWire.results.get(0));
        assertTrue(p.guestGame.jumps.isEmpty(), "a yes to a question the guest gave up on moves nothing");
        assertEquals(1, p.guestGame.refunds);
    }

    @Test
    void anAnswerToAnEarlierQuestionIsIgnored() {
        Pair p = new Pair();
        p.guest.press();
        String first = p.guestWire.requests.get(0);
        p.guestWire.now += CoopTeleport.REPLY_TIMEOUT_MILLIS;
        p.guest.tick();
        p.guest.press();

        p.host.onRequest(first, "guest-1");
        p.guest.onResult(p.hostWire.results.get(0));
        assertTrue(p.guest.waiting(), "the first question's answer does not settle the second");
        assertTrue(p.guestGame.jumps.isEmpty());

        p.deliver();
        assertEquals(1, p.guestGame.jumps.size());
    }

    @Test
    void eachSideIgnoresTheOtherSidesMessage() {
        Pair p = new Pair();
        p.guest.press();
        String request = p.guestWire.requests.get(0);

        p.guest.onRequest(request, "host");
        assertTrue(p.guestWire.results.isEmpty(), "a guest never answers a request");

        p.host.onRequest(request, "guest-1");
        p.host.onResult(p.hostWire.results.get(0));
        assertTrue(p.hostGame.jumps.isEmpty(), "a host never acts on a result");
    }

    // ---- landing spot --------------------------------------------------------------------------

    @Test
    void aMovingPartnerIsLandedBehindNotInFront() {
        CoopTeleport.Fleet partner = moving("hyperspace", 0f, 0f, 200f, 0f);

        CoopTeleport.Landing landing = CoopTeleport.landingNear(partner, 40f, List.of());

        assertTrue(landing.x() < -100f, "behind a partner flying +x: " + landing);
        assertEquals(0f, landing.y(), 0.01f);
    }

    @Test
    void aStillPartnerAtAStationIsLandedOnTheFarSideFromIt() {
        CoopTeleport.Fleet partner = fleet("corvus", 1_000f, 0f);
        List<CoopTeleport.Obstacle> planet = List.of(new CoopTeleport.Obstacle(700f, 0f, 250f));

        CoopTeleport.Landing landing = CoopTeleport.landingNear(partner, 40f, planet);

        assertTrue(landing.x() > partner.x(), "away from the planet: " + landing);
        assertTrue(CoopTeleport.clear(landing.x(), landing.y(), 40f, planet));
    }

    @Test
    void aStillPartnerInOpenSpaceIsLandedBelow() {
        CoopTeleport.Landing landing = CoopTeleport.landingNear(fleet("hyperspace", 0f, 0f), 40f, List.of());

        assertEquals(0f, landing.x(), 0.01f);
        assertTrue(landing.y() < 0f);
    }

    @Test
    void aBlockedSpotTurnsToTheNearestClearOne() {
        CoopTeleport.Fleet partner = moving("corvus", 0f, 0f, 100f, 0f);
        // A moon sits exactly where "behind" would put the new arrival.
        List<CoopTeleport.Obstacle> moon = List.of(new CoopTeleport.Obstacle(-180f, 0f, 60f));

        CoopTeleport.Landing landing = CoopTeleport.landingNear(partner, 40f, moon);

        assertTrue(CoopTeleport.clear(landing.x(), landing.y(), 40f, moon), landing.toString());
        assertEquals(40f + 40f + CoopTeleport.GAP, distance(landing, partner), 0.01f);
        double turned = Math.abs(Math.toDegrees(Math.atan2(landing.y(), -landing.x())));
        assertTrue(turned >= 29.9 && turned <= 90.1, "turned by a step or two, not flung round: " + turned);
    }

    @Test
    void aPartnerBoxedInStillGetsASpotBesideThem() {
        CoopTeleport.Fleet partner = fleet("corvus", 0f, 0f);
        List<CoopTeleport.Obstacle> star = List.of(new CoopTeleport.Obstacle(0f, 0f, 5_000f));

        CoopTeleport.Landing landing = CoopTeleport.landingNear(partner, 40f, star);

        assertEquals(40f + 40f + CoopTeleport.GAP, distance(landing, partner), 0.01f);
    }

    @Test
    void nonsenseRadiiFallBackToAFleetSizedGap() {
        assertEquals(CoopTeleport.DEFAULT_RADIUS, CoopTeleport.radius(Float.NaN));
        assertEquals(CoopTeleport.DEFAULT_RADIUS, CoopTeleport.radius(-3f));
        assertEquals(CoopTeleport.MAX_RADIUS, CoopTeleport.radius(1e9f));
    }

    // ---- wire ----------------------------------------------------------------------------------

    @Test
    void theWireFormatIsPinned() {
        assertEquals("1|tp-7|55.0", CoopTeleport.encodeRequest("tp-7", 55f));
        assertEquals("1|tp-7|OK|corvus|100.0|-50.5",
                CoopTeleport.encodeResult("tp-7", new CoopTeleport.Landing("corvus", 100f, -50.5f), null));
        assertEquals("1|tp-7|PARTNER_BUSY",
                CoopTeleport.encodeResult("tp-7", null, CoopTeleport.Refusal.PARTNER_BUSY));
    }

    @Test
    void theWireRoundTripsEscapedLocationKeysAndRefusals() {
        CoopTeleport.Result granted = CoopTeleport.decodeResult(CoopTeleport.encodeResult("a|b",
                new CoopTeleport.Landing("odd|system", 1.5f, 2.5f), null));
        assertEquals("a|b", granted.id());
        assertEquals(new CoopTeleport.Landing("odd|system", 1.5f, 2.5f), granted.landing());
        assertNull(granted.refusal());

        CoopTeleport.Result refused = CoopTeleport.decodeResult(
                CoopTeleport.encodeResult("x", null, CoopTeleport.Refusal.BESIDE));
        assertEquals(CoopTeleport.Refusal.BESIDE, refused.refusal());
        assertNull(refused.landing());

        assertEquals(CoopTeleport.Refusal.FAILED,
                CoopTeleport.decodeResult("1|x|SOME_NEWER_REASON").refusal(), "a newer partner's reason");
        assertEquals(new CoopTeleport.Request("r", 80f), CoopTeleport.decodeRequest("1|r|80.0"));
    }

    @Test
    void malformedBodiesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeRequest("2|r|80.0"));
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeRequest("1||80.0"));
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeRequest("1|r|wide"));
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeResult("1|r|OK|corvus|1.0"));
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeResult("1|r|OK|corvus|NaN|0"));
    }

    // ---- Join partner at station -----------------------------------------------------------------

    static CoopTeleport.Station station(String where, float x, float y) {
        return new CoopTeleport.Station("jangala_station", where, x, y, 60f);
    }

    @Test
    void theHostJoinsAGuestDockedAtAShareableStationInsteadOfBeingRefused() {
        Game host = new Game();
        host.self = fleet("hyperspace", 5_000f, 5_000f);
        host.partner = fleet("corvus", 1_160f, 0f);
        host.partnerBusy = true; // the guest's dock dialog is a screen
        host.partnerStation = station("corvus", 1_000f, 0f);
        Wire wire = new Wire(true);
        CoopTeleport teleport = new CoopTeleport(host, wire);

        assertEquals(CoopTeleport.Outcome.JUMPED, teleport.press());

        assertTrue(host.jumps.isEmpty(), "no vanilla jump: it waits for time to run");
        assertEquals(List.of("jangala_station"), host.joinStations);
        CoopTeleport.Landing landing = host.joinLandings.get(0);
        assertEquals("corvus", landing.locationKey());
        assertEquals(60f + 40f + CoopTeleport.GAP, (float) Math.hypot(landing.x() - 1_000f, landing.y()), 0.01f);
        assertEquals(CoopTeleport.JOINING_TEXT, host.lastLine());
        assertTrue(wire.requests.isEmpty() && wire.results.isEmpty(), "the host's own press sends nothing");
    }

    @Test
    void aGuestInAnyOtherDialogStillRefusesTheHost() {
        Game host = new Game();
        host.self = fleet("hyperspace", 5_000f, 5_000f);
        host.partner = fleet("corvus", 0f, 0f);
        host.partnerBusy = true;
        CoopTeleport teleport = new CoopTeleport(host, new Wire(true));

        assertEquals(CoopTeleport.Outcome.REFUSED, teleport.press());
        assertEquals(CoopTeleport.Refusal.PARTNER_BUSY.text, host.lastLine());
        assertTrue(host.joinLandings.isEmpty());
    }

    @Test
    void aGuestJoinsTheHostDockedAtAStationEndToEnd() {
        Pair p = new Pair();
        p.hostGame.selfBusy = true; // the host's dock dialog
        p.hostGame.selfStation = station("askonia", 2_800f, 0f);

        assertEquals(CoopTeleport.Outcome.ASKED, p.guest.press());
        p.deliver();

        assertTrue(p.guestGame.jumps.isEmpty());
        assertEquals(List.of("jangala_station"), p.guestGame.joinStations);
        CoopTeleport.Landing landing = p.guestGame.joinLandings.get(0);
        assertEquals("askonia", landing.locationKey());
        assertEquals(60f + 40f + CoopTeleport.GAP, (float) Math.hypot(landing.x() - 2_800f, landing.y()), 0.01f);
        assertEquals(CoopTeleport.JOINING_TEXT, p.guestGame.lastLine());
        assertEquals(CoopTeleport.PARTNER_JOINING_TEXT, p.hostGame.lastLine());
        assertTrue(p.guest.canPress());
        assertEquals(0, p.guestGame.refunds);
    }

    @Test
    void aJoinStillWaitsOutABattleOrAJumpOrTheGuestsOwnScreen() {
        Pair p = new Pair();
        p.hostGame.selfBusy = true;
        p.hostGame.selfStation = station("askonia", 2_800f, 0f);

        p.hostGame.self = new CoopTeleport.Fleet("askonia", 3_000f, 0f, 0f, 0f, 40f, true);
        p.guest.press();
        p.deliver();
        assertEquals(CoopTeleport.Refusal.PARTNER_JUMPING.text, p.guestGame.lastLine());

        p.hostGame.self = fleet("askonia", 3_000f, 0f);
        p.hostGame.partnerBusy = true;
        p.guest.press();
        p.deliver();
        assertEquals(CoopTeleport.Refusal.BUSY.text, p.guestGame.lastLine());

        p.hostGame.partnerBusy = false;
        p.guestGame.selfBusy = false;
        p.guest.press();
        p.guestGame.selfBusy = true; // opened something while the answer was on its way
        p.deliver();
        assertEquals(CoopTeleport.Refusal.BUSY.text, p.guestGame.lastLine());
        assertTrue(p.guestGame.joinLandings.isEmpty());
        assertEquals(3, p.guestGame.refunds);
    }

    @Test
    void aFleetAlreadyAtTheStationDocksWhereItIs() {
        CoopTeleport.Station st = station("corvus", 0f, 0f);
        CoopTeleport.Fleet near = fleet("corvus", 60f + 40f + CoopTeleport.GAP + 20f, 0f);

        CoopTeleport.Landing landing = CoopTeleport.landingAtStation(st, near, null, List.of());

        assertEquals(new CoopTeleport.Landing("corvus", near.x(), near.y()), landing);
    }

    @Test
    void theJoinLandsAwayFromTheOrbitedPlanetAndClearOfThePartner() {
        CoopTeleport.Station st = station("corvus", 1_000f, 0f);
        List<CoopTeleport.Obstacle> around = List.of(
                new CoopTeleport.Obstacle(1_000f, 0f, 90f),  // the station itself
                new CoopTeleport.Obstacle(700f, 0f, 200f));  // the planet it orbits, to the west
        CoopTeleport.Fleet joiner = fleet("hyperspace", 0f, 0f);

        CoopTeleport.Landing alone = CoopTeleport.landingAtStation(st, joiner, null, around);
        assertTrue(alone.x() > 1_000f + 150f, "east of the station, away from the planet: " + alone);
        assertEquals(0f, alone.y(), 0.5f);

        // The partner sits exactly there: the landing turns aside instead of landing on them.
        CoopTeleport.Fleet partner = fleet("corvus", alone.x(), alone.y());
        CoopTeleport.Landing beside = CoopTeleport.landingAtStation(st, joiner, partner, around);
        float reach = 40f + CoopTeleport.GAP / 2f + 40f;
        assertTrue(Math.hypot(beside.x() - partner.x(), beside.y() - partner.y()) >= reach, beside.toString());
        assertEquals(60f + 40f + CoopTeleport.GAP, (float) Math.hypot(beside.x() - 1_000f, beside.y()), 0.01f);
    }

    @Test
    void theJoinAnswerRoundTripsAndAnOldBuildReadsItAsAFailure() {
        String body = CoopTeleport.encodeJoin("tp-3", "station|odd", new CoopTeleport.Landing("corvus", 1.5f, -2.5f));
        CoopTeleport.Result result = CoopTeleport.decodeResult(body);

        assertEquals("tp-3", result.id());
        assertEquals("station|odd", result.station());
        assertEquals(new CoopTeleport.Landing("corvus", 1.5f, -2.5f), result.landing());
        assertNull(result.refusal());
        assertNull(CoopTeleport.decodeResult(CoopTeleport.encodeResult("x",
                new CoopTeleport.Landing("corvus", 0f, 0f), null)).station(), "a plain jump docks nowhere");
        // A build without JOIN parses the third field as a refusal name it does not know.
        assertEquals(CoopTeleport.Refusal.FAILED, CoopTeleport.Refusal.parse(CoopTeleport.JOIN));
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeResult("1|r|JOIN|s|corvus|1.0"));
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeResult("1|r|JOIN||corvus|1|2"));
        assertThrows(IllegalArgumentException.class, () -> CoopTeleport.decodeResult("1|r|JOIN|s|corvus|NaN|2"));
    }
}
