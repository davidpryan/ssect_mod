package coop.missions;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import coop.combat.CoopBattleResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import testfixtures.missions.TestJob;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track, shared missions: two games, each with its own intel manager, wired through a fake
 * link. A job one player holds shows on the other's intel screen, follows the owner's copy to its
 * ending, and leaves when the owner's does.
 */
class CoopSharedMissionsTest {

    private SectorAPI savedSector;

    @BeforeEach
    void noGlobalSector() {
        savedSector = Global.getSector();
        Global.setSector(null);
    }

    @AfterEach
    void restoreGlobalSector() {
        Global.setSector(savedSector);
    }

    /** One game's intel manager, in a list. */
    static final class Game {
        final List<IntelInfoPlugin> intel = new ArrayList<>();
        final SectorAPI sector;

        Game() {
            IntelManagerAPI manager = (IntelManagerAPI) Proxy.newProxyInstance(IntelManagerAPI.class.getClassLoader(),
                    new Class<?>[]{IntelManagerAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getIntel" -> {
                            if (args == null || args.length == 0) {
                                yield new ArrayList<>(intel);
                            }
                            Class<?> cls = (Class<?>) args[0];
                            List<IntelInfoPlugin> found = new ArrayList<>();
                            for (IntelInfoPlugin item : intel) {
                                if (cls.isInstance(item)) {
                                    found.add(item);
                                }
                            }
                            yield found;
                        }
                        case "addIntel" -> {
                            intel.add((IntelInfoPlugin) args[0]);
                            yield null;
                        }
                        case "removeIntel" -> {
                            intel.remove(args[0]);
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> defaultValue(method.getReturnType());
                    });
            sector = (SectorAPI) Proxy.newProxyInstance(SectorAPI.class.getClassLoader(),
                    new Class<?>[]{SectorAPI.class}, (proxy, method, args) -> switch (method.getName()) {
                        case "getIntelManager" -> manager;
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        default -> defaultValue(method.getReturnType());
                    });
        }

        List<CoopSharedMissionIntel> entries() {
            List<CoopSharedMissionIntel> found = new ArrayList<>();
            for (IntelInfoPlugin item : intel) {
                if (item instanceof CoopSharedMissionIntel entry) {
                    found.add(entry);
                }
            }
            return found;
        }
    }

    /** The session as one side sees it; {@code to} is the other side's coordinator. */
    static final class FakeLink implements CoopSharedMissions.Link {
        final boolean host;
        final List<String> sent = new ArrayList<>();
        final List<String> feed = new ArrayList<>();
        final List<String> forwarded = new ArrayList<>();
        boolean active = true;
        boolean policy = true;
        long now = 1_000L;
        CoopSharedMissions to;

        FakeLink(boolean host) {
            this.host = host;
        }

        @Override
        public boolean active() {
            return active;
        }

        @Override
        public boolean isHost() {
            return host;
        }

        @Override
        public String localPlayerId() {
            return host ? "host-1" : "guest-1";
        }

        @Override
        public long nowMillis() {
            return now;
        }

        @Override
        public void send(String encodedSet) {
            sent.add(encodedSet);
            if (to != null) {
                to.handle(encodedSet);
            }
        }

        @Override
        public void feed(String line) {
            feed.add(line);
        }

        @Override
        public boolean policyOn() {
            return policy;
        }

        @Override
        public boolean bountiesShared() {
            return true;
        }

        @Override
        public boolean treasuryShared() {
            return true;
        }

        @Override
        public void forwardPayout(int amount, String reason) {
            forwarded.add(amount + " " + reason);
        }

        @Override
        public void guarded(Runnable change) {
            change.run();
        }
    }

    private final Game hostGame = new Game();
    private final Game guestGame = new Game();
    private final CoopSharedMissions hostSide = new CoopSharedMissions();
    private final CoopSharedMissions guestSide = new CoopSharedMissions();
    private final FakeLink hostLink = new FakeLink(true);
    private final FakeLink guestLink = new FakeLink(false);

    private void wire() {
        hostLink.to = guestSide;
        guestLink.to = hostSide;
        hostSide.sessionStart();
        guestSide.sessionStart();
    }

    private void step(long millis) {
        hostLink.now += millis;
        guestLink.now += millis;
        hostSide.tick(hostLink, hostGame.sector);
        guestSide.tick(guestLink, guestGame.sector);
    }

    @Test
    void aJobTheHostHoldsShowsOnTheGuestInTheHostsWordsAndEndsThereWhenItEndsHere() {
        wire();
        TestJob job = new TestJob(500L);
        hostGame.intel.add(job);
        step(0L);
        List<CoopSharedMissionIntel> shown = guestGame.entries();
        assertEquals(1, shown.size(), "both players see it at the same time");
        CoopSharedMission seen = shown.get(0).record();
        assertEquals("Procurement: 400 metals", seen.title());
        assertEquals(CoopSharedMission.Kind.MISSION, seen.kind());
        assertEquals(CoopSharedMission.Stage.ACTIVE, seen.stage());
        assertEquals("host-1", seen.ownerId());
        assertEquals(13, seen.daysLeft());
        assertEquals("13 days left", seen.bullets().get(0).text());
        assertEquals(CoopMissionLine.Kind.BULLET, seen.bullets().get(0).kind());
        assertEquals("Bring 400 metals to Jangala.", seen.description().get(0).text());
        assertEquals(seen, hostSide.ownMissions().get(0));
        assertTrue(hostGame.entries().isEmpty(), "the owner's game shows its own copy, not a mirror");

        job.complete();
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        assertEquals(CoopSharedMission.Stage.COMPLETED, guestGame.entries().get(0).record().stage(),
                "it completes for both");
        assertEquals(-1, guestGame.entries().get(0).record().daysLeft(), "a finished job has no timer");

        // Vanilla ends it and the intel manager drops it.
        hostGame.intel.remove(job);
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        CoopSharedMissionIntel gone = guestGame.entries().get(0);
        assertTrue(gone.isEnding(), "no orphaned copy: it fades out the way vanilla's do");
        assertEquals(CoopSharedMission.Stage.COMPLETED, gone.record().stage(), "and still says how it ended");
    }

    @Test
    void theStateCheckDigestMatchesOnBothGamesOnceEachSetHasLanded() {
        wire();
        assertEquals("", hostSide.checkDigest(true, true), "nothing to compare before the partner's first set");
        hostGame.intel.add(new TestJob(500L));
        guestGame.intel.add(new TestJob(700L));
        step(0L);

        String onHost = hostSide.checkDigest(true, true);
        String onGuest = guestSide.checkDigest(false, true);
        assertFalse(onHost.isEmpty());
        assertEquals(onHost, onGuest, "host's set then guest's, on both games");
        assertEquals("", hostSide.checkDigest(true, false), "rule off: not compared");

        // The guest's next set is lost on the way: the two disagree until the repair resends it.
        TestJob second = new TestJob(900L);
        guestGame.intel.add(second);
        guestLink.to = null;
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        assertFalse(hostSide.checkDigest(true, true).equals(guestSide.checkDigest(false, true)));
        guestLink.to = hostSide;
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        assertFalse(hostSide.checkDigest(true, true).equals(guestSide.checkDigest(false, true)),
                "an unchanged set is not sent again by itself");
        int sentBefore = guestLink.sent.size();
        guestSide.resend();
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        assertEquals(sentBefore + 1, guestLink.sent.size(), "the repair sends the whole set again");
        assertEquals(hostSide.checkDigest(true, true), guestSide.checkDigest(false, true));
    }

    @Test
    void theGuestsJobsShowOnTheHostTheSameWay() {
        wire();
        guestGame.intel.add(new TestJob(700L));
        step(0L);
        step(CoopSharedMissionSync.RECONCILE_INTERVAL_MILLIS);
        assertEquals(1, hostGame.entries().size());
        assertEquals("guest-1", hostGame.entries().get(0).record().ownerId());
        assertTrue(guestGame.entries().isEmpty());
    }

    @Test
    void aQuietSetIsSentOnceAndASessionStartSendsItAgain() {
        wire();
        hostGame.intel.add(new TestJob(500L));
        step(0L);
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        assertEquals(1, hostLink.sent.size(), "hash-gated: nothing changed, nothing resent");
        hostSide.sessionStart();
        step(0L);
        assertEquals(2, hostLink.sent.size(), "a reconnect resends the whole set");
        assertEquals(hostLink.sent.get(0), hostLink.sent.get(1));
        assertEquals(1, guestGame.entries().size(), "and the partner's entry is updated, not doubled");
    }

    @Test
    void withTheRuleOffNothingIsSentAndTurningItOffClearsThePartnerOnce() {
        wire();
        hostLink.policy = false;
        hostGame.intel.add(new TestJob(500L));
        step(0L);
        assertTrue(hostLink.sent.isEmpty(), "a campaign with the rule off sends nothing");
        assertTrue(guestGame.entries().isEmpty());

        hostLink.policy = true;
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        assertEquals(1, guestGame.entries().size());

        hostLink.policy = false;
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        step(CoopSharedMissionSync.POLL_INTERVAL_MILLIS);
        assertEquals(List.of(hostLink.sent.get(0), ""), hostLink.sent, "one empty set, then quiet");
        assertTrue(guestGame.entries().get(0).isEnding(), "what the partner showed is cleared");
    }

    @Test
    void anInactiveSessionDoesNothing() {
        wire();
        hostLink.active = false;
        hostGame.intel.add(new TestJob(500L));
        step(0L);
        assertTrue(hostLink.sent.isEmpty());
    }

    @Test
    void sessionEndClearsEveryPartnerEntry() {
        wire();
        hostGame.intel.add(new TestJob(500L));
        step(0L);
        assertEquals(1, guestGame.entries().size());
        guestSide.dispose(guestGame.sector, "guest-1");
        assertTrue(guestGame.entries().isEmpty(), "no partner mission survives into a solo load");
        assertFalse(guestSide.partnerReceived());
    }

    @Test
    void onlyTheHostCreditsAndOnlyThePartnersBattles() {
        wire();
        CoopBattleResult partners = new CoopBattleResult("b-1", "guest-1", "WIN", 2, List.of("f1"), List.of());
        CoopBattleResult own = new CoopBattleResult("b-2", "host-1", "WIN", 2, List.of("f1"), List.of());
        assertNull(guestSide.creditPartnerBattle(guestLink, partners, () -> guestGame.sector), "the guest never credits");
        assertNull(hostSide.creditPartnerBattle(hostLink, own, () -> hostGame.sector), "the host's own battle is vanilla's");
        hostLink.policy = false;
        assertNull(hostSide.creditPartnerBattle(hostLink, partners, () -> hostGame.sector));
        hostLink.policy = true;
        CoopPartnerBattleCredit.Outcome outcome = hostSide.creditPartnerBattle(hostLink, partners, () -> hostGame.sector);
        assertFalse(outcome.credited(), "no such fleet on this game: nothing to credit, and nothing remembered");
        assertEquals(0, hostSide.credit().creditedCount());
    }

    @Test
    void aFleetNotLockedByAStoryIsNeverHeldBack() {
        wire();
        assertFalse(guestSide.storyLocked(null, guestLink));
        assertFalse(guestSide.storyLocked("not a fleet", guestLink));
        assertTrue(guestLink.feed.isEmpty());
    }
}
