package coop.campaign;

import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import com.fs.starfarer.api.impl.campaign.intel.bases.PirateBaseIntel;
import coop.campaign.CoopBaseAuthority.BaseWorld;
import coop.campaign.CoopBaseAuthority.PartnerKill;
import coop.campaign.CoopBaseRecord.Kind;
import coop.net.CoopConnectionRole;
import coop.net.CoopMessages;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #95: a hidden base the guest destroys on its own game. The guest reports the kill under the host's
 * market id and holds the base back from its reconcile; the host runs the kill once, pays its bounty
 * once, and leaves the base out of its next set.
 */
class CoopBaseAuthorityGuestKillTest {

    private static final String HOST_ID = "market_HOST_P";

    private final AtomicLong now = new AtomicLong(1_000L);

    // ---- Guest --------------------------------------------------------------------------------

    @Test
    void theGuestReportsItsKillOnceUnderTheHostsMarketIdAndDoesNotRebuildTheBase() {
        GuestWorld world = new GuestWorld();
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopBaseAuthority authority = guest(service, world);
        authority.applySet(set(pirate("corvus", HOST_ID)));
        tick(authority);
        assertEquals(List.of("create:corvus"), world.calls);
        world.calls.clear();

        world.destroyLocally("corvus");
        tick(authority);
        tick(authority);

        List<CoopMessages.Message> kills = kills(service);
        assertEquals(1, kills.size(), "one report, however many passes see the dead base");
        assertEquals(HOST_ID, CoopMessages.requiredPayloadString(kills.get(0), "entityId"),
                "named by the host's market id, not the guest's");
        assertEquals("false", CoopMessages.requiredPayloadString(kills.get(0), "consumed"));
        assertEquals("guest-player", CoopMessages.requiredPayloadString(kills.get(0), "actingPlayerId"));
        assertTrue(world.calls.isEmpty(),
                "the host's set still names the base, and the guest must not build it again: " + world.calls);
        assertEquals(Set.of(HOST_ID), authority.guestKilledBaseMarketIds());
    }

    @Test
    void aHostSetThatStillNamesTheKilledBaseDoesNotBringItBack() {
        GuestWorld world = new GuestWorld();
        CoopBaseAuthority authority = guest(new RecordingNetService(CoopConnectionRole.GUEST), world);
        authority.applySet(set(pirate("corvus", HOST_ID)));
        tick(authority);
        world.destroyLocally("corvus");
        tick(authority);
        world.calls.clear();

        // A set the host sent before it ran the kill, arriving late.
        authority.applySet(set(pirate("corvus", HOST_ID)));
        tick(authority);

        assertTrue(world.calls.isEmpty(), world.calls.toString());
        assertEquals(Set.of(HOST_ID), authority.guestKilledBaseMarketIds());
    }

    @Test
    void theHostsSetWithoutTheBaseSettlesTheKillAndANewBaseInThatSystemIsBuiltAndNotReported() {
        GuestWorld world = new GuestWorld();
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        CoopBaseAuthority authority = guest(service, world);
        authority.applySet(set(pirate("corvus", HOST_ID)));
        tick(authority);
        world.destroyLocally("corvus");
        tick(authority);

        authority.applySet(set());
        assertTrue(authority.guestKilledBaseMarketIds().isEmpty(), "settled");

        // Months later the host's base manager puts a new base in the same system.
        world.calls.clear();
        authority.applySet(set(pirate("corvus", "market_HOST_Q")));
        tick(authority);

        assertEquals(List.of("create:corvus"), world.calls);
        assertEquals(1, kills(service).size(), "the dead base's old local copy never names the new one");
    }

    @Test
    void aDestroyedBaseThatWasNeverPairedIsNotReported() {
        // Guessing the host's base by system could name one the host built there later.
        CoopMarketIds ids = new CoopMarketIds();
        assertEquals(Map.of(), CoopBaseAuthority.guestKills(
                List.of(pirate("corvus", "local-9")), ids, Set.of()));

        ids.learn(HOST_ID, "local-9");
        assertEquals(Set.of(HOST_ID), CoopBaseAuthority.guestKills(
                List.of(pirate("corvus", "local-9")), ids, Set.of()).keySet());
        assertEquals(Map.of(), CoopBaseAuthority.guestKills(
                List.of(pirate("corvus", "local-9")), ids, Set.of(HOST_ID)), "already reported");
    }

    @Test
    void theKillFilterMatchesByMarketIdOnly() {
        List<CoopBaseRecord> kept = CoopBaseAuthority.withoutKilled(List.of(
                pirate("corvus", HOST_ID),
                pirate("magec", "market_OTHER"),
                pirate("askonia", "")), Set.of(HOST_ID));
        assertEquals(List.of("magec", "askonia"), kept.stream().map(CoopBaseRecord::systemId).toList());
    }

    @Test
    void theGuestClearsItsMirrorsOwnBountiesOnEveryPass() {
        GuestWorld world = new GuestWorld();
        CoopBaseAuthority authority = guest(new RecordingNetService(CoopConnectionRole.GUEST), world);
        authority.applySet(set(pirate("corvus", HOST_ID)));
        tick(authority);
        tick(authority);
        assertEquals(2, world.bountySweeps, "a mirror's own bounty would pay the guest a second time");
    }

    @Test
    void aSessionEdgeForgetsTheKillSoAHostThatNeverRanItWins() {
        GuestWorld world = new GuestWorld();
        CoopBaseAuthority authority = guest(new RecordingNetService(CoopConnectionRole.GUEST), world);
        authority.applySet(set(pirate("corvus", HOST_ID)));
        tick(authority);
        world.destroyLocally("corvus");
        tick(authority);
        world.destroyed.clear(); // the dead copy has left the intel list
        world.calls.clear();

        authority.reset();
        authority.applySet(set(pirate("corvus", HOST_ID)));
        tick(authority);

        assertTrue(authority.guestKilledBaseMarketIds().isEmpty());
        assertEquals(List.of("create:corvus"), world.calls, "the host's live base is canonical");
    }

    @Test
    void onlyAPlayerKillCountsAsTheGuestDestroyingTheBase() {
        assertTrue(CoopBaseAuthority.isPlayerKill(PersonBountyIntel.BountyResultType.END_PLAYER_BOUNTY));
        assertTrue(CoopBaseAuthority.isPlayerKill(PersonBountyIntel.BountyResultType.END_PLAYER_NO_REWARD));
        assertFalse(CoopBaseAuthority.isPlayerKill(PersonBountyIntel.BountyResultType.END_OTHER));
        assertFalse(CoopBaseAuthority.isPlayerKill(PersonBountyIntel.BountyResultType.END_TIME));
        assertFalse(CoopBaseAuthority.isPlayerKill(null));
    }

    // ---- Host ---------------------------------------------------------------------------------

    @Test
    void theHostRunsThePartnersKillOnceAndPaysItsBountyOnce() {
        HostWorld world = new HostWorld(pirate("corvus", HOST_ID));
        world.bounty = 30_000;
        CoopBaseAuthority authority = host(new RecordingNetService(CoopConnectionRole.HOST), world);

        PartnerKill first = authority.applyPartnerKill(HOST_ID);
        PartnerKill again = authority.applyPartnerKill(HOST_ID);

        assertTrue(first.destroyed());
        assertEquals(30_000, first.payment());
        assertFalse(again.destroyed(), "a duplicate or late report does nothing");
        assertEquals(0, again.payment());
        assertEquals(1, world.kills, "vanilla's kill path ran once");
        assertEquals(30_000, world.paid);
    }

    @Test
    void aPartnerKillForABaseTheHostAlreadyDestroyedPaysNothing() {
        HostWorld world = new HostWorld(pirate("corvus", HOST_ID));
        world.bounty = 30_000;
        world.destroyHere(HOST_ID); // the host's own fleet got there first
        CoopBaseAuthority authority = host(new RecordingNetService(CoopConnectionRole.HOST), world);

        PartnerKill kill = authority.applyPartnerKill(HOST_ID);

        assertFalse(kill.destroyed());
        assertEquals(0, world.paid);
    }

    @Test
    void aPartnerKillNamingAnUnknownOrBlankMarketDoesNothing() {
        HostWorld world = new HostWorld(pirate("corvus", HOST_ID));
        CoopBaseAuthority authority = host(new RecordingNetService(CoopConnectionRole.HOST), world);
        assertFalse(authority.applyPartnerKill("market_SOMEWHERE_ELSE").destroyed());
        assertFalse(authority.applyPartnerKill("").destroyed());
        assertFalse(authority.applyPartnerKill(null).destroyed());
        assertEquals(1, world.live.size());
    }

    @Test
    void theHostsNextBaseSetLeavesThePartnersKillOutAndGoesAtOnce() {
        HostWorld world = new HostWorld(pirate("corvus", HOST_ID), pirate("magec", "market_HOST_M"));
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        CoopBaseAuthority authority = host(service, world);
        authority.tickHost();
        assertEquals(2, lastSet(service).size());

        authority.applyPartnerKill(HOST_ID);
        authority.tickHost(); // same instant: the kill pulled the poll forward

        List<CoopBaseRecord> after = lastSet(service);
        assertEquals(List.of("magec"), after.stream().map(CoopBaseRecord::systemId).toList());
        assertEquals(2, sets(service).size());
    }

    // ---- Helpers ------------------------------------------------------------------------------

    private CoopBaseAuthority guest(RecordingNetService service, GuestWorld world) {
        CoopBaseAuthority authority = new CoopBaseAuthority(service, TestSessions.activeGuestSession(),
                now::get, new CoopMarketIds());
        authority.setBaseWorldForTest(() -> world);
        return authority;
    }

    private CoopBaseAuthority host(RecordingNetService service, HostWorld world) {
        CoopBaseAuthority authority = new CoopBaseAuthority(service, TestSessions.activeHostSession(),
                now::get, new CoopMarketIds());
        authority.setBaseWorldForTest(() -> world);
        authority.setHostScanForTest(world::scan);
        return authority;
    }

    private void tick(CoopBaseAuthority authority) {
        authority.tickGuest();
        now.addAndGet(CoopBaseAuthority.GUEST_RECONCILE_INTERVAL_MILLIS);
    }

    private static CoopBaseRecord pirate(String system, String marketId) {
        return CoopBaseRecord.pirate(system, "pirates", "TIER_2_1MODULE", marketId);
    }

    private static String set(CoopBaseRecord... records) {
        return CoopBaseRecord.encodeSet(List.of(records));
    }

    private static List<CoopMessages.Message> kills(RecordingNetService service) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.WORLD_DELTA && CoopWorldDelta.Kind.BASE_DESTROYED.name()
                    .equals(CoopMessages.requiredPayloadString(message, "kind"))) {
                out.add(message);
            }
        }
        return out;
    }

    private static List<CoopMessages.Message> sets(RecordingNetService service) {
        List<CoopMessages.Message> out = new ArrayList<>();
        for (CoopMessages.Message message : service.sent) {
            if (message.type() == CoopMessages.Type.BASE_SET) {
                out.add(message);
            }
        }
        return out;
    }

    private static List<CoopBaseRecord> lastSet(RecordingNetService service) {
        return CoopBaseRecord.decodeSet(CoopMessages.requiredPayloadString(
                service.lastOfType(CoopMessages.Type.BASE_SET), "bases"));
    }

    /**
     * The guest's engine: builds bases under its own minted market ids, and lets a test destroy one
     * the way the local player's battle does (the live intel ends with a player kill result).
     */
    private static final class GuestWorld implements BaseWorld {
        private final List<CoopBaseRecord> bases = new ArrayList<>();
        private final List<CoopBaseRecord> destroyed = new ArrayList<>();
        private final List<String> calls = new ArrayList<>();
        private int minted;
        private int bountySweeps;

        void destroyLocally(String system) {
            for (CoopBaseRecord base : new ArrayList<>(bases)) {
                if (base.systemId().equals(system)) {
                    bases.remove(base);
                    destroyed.add(base);
                }
            }
        }

        @Override
        public List<CoopBaseRecord> localBases() {
            return new ArrayList<>(bases);
        }

        @Override
        public List<CoopBaseRecord> locallyDestroyedBases() {
            return new ArrayList<>(destroyed);
        }

        @Override
        public int suppressLocalBounties() {
            bountySweeps++;
            return 0;
        }

        @Override
        public boolean create(CoopBaseRecord record) {
            calls.add("create:" + record.systemId());
            bases.add(new CoopBaseRecord(record.kind(), record.systemId(), record.factionId(),
                    record.attr(), "local-" + (++minted)));
            return true;
        }

        @Override
        public void remove(CoopBaseRecord record) {
            calls.add("remove:" + record.systemId());
            bases.removeIf(base -> base.sameIdentity(record));
        }

        @Override
        public boolean updateAttr(CoopBaseRecord record) {
            calls.add("updateAttr:" + record.systemId());
            return true;
        }

        @Override
        public void endDerivedActivityIntel() {
        }
    }

    /** The host's engine: its live bases, and vanilla's kill path reduced to "ends it and pays once". */
    private static final class HostWorld implements BaseWorld {
        private final List<CoopBaseRecord> live = new ArrayList<>();
        private int bounty;
        private int kills;
        private int paid;

        private HostWorld(CoopBaseRecord... initial) {
            live.addAll(List.of(initial));
        }

        void destroyHere(String marketId) {
            live.removeIf(base -> base.marketId().equals(marketId));
        }

        List<CoopBaseRecord> scan(Class<?> type) {
            Kind kind = type == PirateBaseIntel.class ? Kind.PIRATE : Kind.PATHER;
            return live.stream().filter(base -> base.kind() == kind).toList();
        }

        @Override
        public PartnerKill destroyForPartner(String hostMarketId) {
            for (CoopBaseRecord base : live) {
                if (base.marketId().equals(hostMarketId)) {
                    live.remove(base);
                    kills++;
                    paid += bounty;
                    return new PartnerKill(true, bounty, "Kanta's Den");
                }
            }
            return PartnerKill.NOT_LIVE;
        }

        @Override
        public List<CoopBaseRecord> localBases() {
            return new ArrayList<>(live);
        }

        @Override
        public boolean create(CoopBaseRecord record) {
            throw new AssertionError("the host never builds bases");
        }

        @Override
        public void remove(CoopBaseRecord record) {
            throw new AssertionError("the host never ends bases from a set");
        }

        @Override
        public boolean updateAttr(CoopBaseRecord record) {
            return false;
        }

        @Override
        public void endDerivedActivityIntel() {
        }
    }
}
