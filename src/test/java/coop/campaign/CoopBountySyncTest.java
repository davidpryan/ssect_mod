package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import coop.combat.CoopBattleResult;
import coop.fleet.CoopFleetSnapshot;
import coop.fleet.CoopMirrorTags;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static coop.campaign.CoopHostBountyTest.bounty;
import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared host bounties: the kill rule, the guest reconcile and the target styling. */
class CoopBountySyncTest {

    private static final String PERSON = "Jaen Vorhees";
    private static final String EAGLE = "h:eagle";
    private static final String WOLF = "h:wolf";

    private static CoopFleetSnapshot.Member ship(String hull, String captain) {
        return new CoopFleetSnapshot.Member("m-" + hull, hull, "", "Ship", captain, 0.7f, 1f);
    }

    private static CoopBattleResult survived(String fleetId, CoopFleetSnapshot.Member... members) {
        return new CoopBattleResult("b1", "guest-1", "WON", 5, List.of(),
                List.of(new CoopBattleResult.SurvivingFleet(fleetId, List.of(members))));
    }

    // ---- The kill rule ----------------------------------------------------------------------

    @Test
    void aDestroyedTargetIsAKill() {
        CoopBattleResult result = new CoopBattleResult("b1", "guest-1", "WON", 5, List.of("fleet-1"), List.of());
        assertTrue(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE, WOLF), result));
    }

    @Test
    void aSurvivorWithNoShipsLeftIsAKill() {
        assertTrue(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE),
                survived("fleet-1")));
    }

    @Test
    void theFlagshipCameBackWithTheTargetAboardSoItIsNotAKill() {
        assertFalse(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE, WOLF),
                survived("fleet-1", ship("eagle", "  jaen  VORHEES "))),
                "names compare loosely: case and spacing are not a different person");
    }

    @Test
    void theFlagshipsKindIsShortAndNobodyCarriesTheNameSoItIsAKill() {
        assertTrue(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE, WOLF),
                survived("fleet-1", ship("wolf", ""))));
    }

    @Test
    void anEscortTwinDiedAndTheNamedFlagshipLivedSoItIsNotAKill() {
        assertFalse(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE, EAGLE),
                survived("fleet-1", ship("eagle", PERSON))));
    }

    @Test
    void theFlagshipDiedAndItsTwinLivedSoItIsAKill() {
        assertTrue(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE, EAGLE),
                survived("fleet-1", ship("eagle", ""))));
    }

    @Test
    void aNameThatFailedToRoundTripNeverPaysForAFlagshipThatIsStillFlying() {
        // Nothing died of the flagship's kind; the survivors just carry no names.
        assertFalse(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE, WOLF),
                survived("fleet-1", ship("eagle", ""), ship("wolf", ""))));
    }

    @Test
    void aBattleThatDidNotInvolveTheTargetIsNotAKill() {
        assertFalse(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE),
                survived("fleet-2")));
        assertFalse(CoopBountySync.partnerKilledTarget("", PERSON, EAGLE, List.of(EAGLE),
                new CoopBattleResult("b1", "g", "WON", 1, List.of(""), List.of())));
        assertFalse(CoopBountySync.partnerKilledTarget("fleet-1", PERSON, EAGLE, List.of(EAGLE), null));
    }

    @Test
    void theGrantReasonIsTheTransfersBountyWordInsideTheCap() {
        assertEquals("bounty:p1", CoopBountySync.grantReason("p1"));
        assertTrue(CoopBountySync.grantReason("x".repeat(200)).length() <= 64);
        assertTrue(CoopBountySync.grantReason(null).startsWith(CoopCreditTransfer.REASON_BOUNTY + ":"));
    }

    @Test
    void aPayoutGoesOnToThePartnerOnlyWithSeparateWallets() {
        assertTrue(CoopBountySync.forwardsPayout(90_000, false));
        assertFalse(CoopBountySync.forwardsPayout(90_000, true), "the shared wallet already has it");
        assertFalse(CoopBountySync.forwardsPayout(0, false), "nothing to forward");
    }

    // ---- The guest reconcile ----------------------------------------------------------------

    /** The guest's entries, by id, with a log of what was done to them. */
    static final class FakeWorld implements CoopBountySync.BountyWorld {
        final Map<String, CoopHostBounty> entries = new LinkedHashMap<>();
        final List<String> log = new ArrayList<>();
        int touches;

        @Override
        public List<CoopHostBounty> localBounties() {
            return new ArrayList<>(entries.values());
        }

        @Override
        public void add(CoopHostBounty record) {
            entries.put(record.bountyId(), record);
            log.add("add " + record.bountyId());
        }

        @Override
        public void update(CoopHostBounty record) {
            CoopHostBounty before = entries.put(record.bountyId(), record);
            log.add("update " + record.bountyId()
                    + (CoopPersonBountyIntel.announcesResult(before.stage(), record.stage()) ? " announce" : ""));
        }

        @Override
        public void remove(CoopHostBounty record) {
            entries.remove(record.bountyId());
            log.add("remove " + record.bountyId());
        }

        @Override
        public void touchAll() {
            touches++;
        }
    }

    @Test
    void theGuestFollowsTheHostsSetAndApplyingItTwiceDoesNothing() {
        FakeWorld world = new FakeWorld();
        List<CoopHostBounty> host = List.of(bounty("a", "fa", CoopHostBounty.Stage.ACTIVE),
                bounty("b", "fb", CoopHostBounty.Stage.ACTIVE));
        assertEquals(new CoopBountySync.Summary(2, 0, 0), CoopBountySync.apply(world, host));
        assertTrue(CoopBountySync.apply(world, host).isNoOp());
        assertEquals(2, world.touches, "every pass refreshes the staleness timer, even a no-op one");
    }

    @Test
    void removalsComeFirstThenUpdatesThenAdds() {
        FakeWorld world = new FakeWorld();
        CoopBountySync.apply(world, List.of(bounty("a", "fa", CoopHostBounty.Stage.ACTIVE),
                bounty("b", "fb", CoopHostBounty.Stage.ACTIVE)));
        world.log.clear();
        CoopBountySync.apply(world, List.of(bounty("b", "fb", CoopHostBounty.Stage.COMPLETED),
                bounty("c", "fc", CoopHostBounty.Stage.ACTIVE)));
        assertEquals(List.of("remove a", "update b announce", "add c"), world.log);
    }

    /** Both halves: the host's records through the codec into the guest's world. */
    @Test
    void aBountyThePartnerCollectedReachesTheGuestAsCompletedAndIsAnnouncedOnce() {
        FakeWorld guest = new FakeWorld();
        List<CoopHostBounty> posted = List.of(bounty("a", "fa", CoopHostBounty.Stage.ACTIVE));
        CoopBountySync.apply(guest, CoopHostBounty.decodeSet(CoopHostBounty.encodeSet(posted)));

        List<CoopHostBounty> paid = List.of(bounty("a", "", CoopHostBounty.Stage.COMPLETED));
        assertTrue(!CoopHostBounty.setHash(posted).equals(CoopHostBounty.setHash(paid)), "the host resends");
        CoopBountySync.apply(guest, CoopHostBounty.decodeSet(CoopHostBounty.encodeSet(paid)));
        CoopBountySync.apply(guest, CoopHostBounty.decodeSet(CoopHostBounty.encodeSet(paid)));
        assertEquals(List.of("add a", "update a announce"), guest.log, "announced once, on the change");
        assertEquals(120_000, guest.entries.get("a").payment());

        CoopBountySync.apply(guest, List.of());
        assertTrue(guest.entries.isEmpty(), "the host's ending delay ran out: the entry goes");
    }

    @Test
    void onlyLiveBountiesWithATargetAreStyled() {
        Set<String> ids = CoopBountySync.activeTargetIds(List.of(
                bounty("a", "fa", CoopHostBounty.Stage.ACTIVE),
                bounty("b", "fb", CoopHostBounty.Stage.COMPLETED),
                bounty("c", "", CoopHostBounty.Stage.ACTIVE)));
        assertEquals(Set.of("fa"), ids);
    }

    // ---- The guest's target looks the way vanilla makes it look -----------------------------

    private static final class Fleet {
        final Map<String, Object> memory = new HashMap<>();
        String faction;
        int factionWrites;
        final CampaignFleetAPI proxy;

        Fleet(String mirrorOf, String faction) {
            this.faction = faction;
            if (mirrorOf != null) {
                memory.put(CoopMirrorTags.NPC_MIRROR_TAG, mirrorOf);
            }
            MemoryAPI mem = (MemoryAPI) Proxy.newProxyInstance(MemoryAPI.class.getClassLoader(),
                    new Class<?>[]{MemoryAPI.class}, (p, m, a) -> switch (m.getName()) {
                        case "contains" -> memory.containsKey(String.valueOf(a[0]));
                        case "get" -> memory.get(String.valueOf(a[0]));
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> defaultValue(m.getReturnType());
                    });
            proxy = (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                    new Class<?>[]{CampaignFleetAPI.class}, (p, m, a) -> switch (m.getName()) {
                        case "getMemoryWithoutUpdate" -> mem;
                        case "getFaction" -> faction(this.faction);
                        case "setFaction" -> {
                            this.faction = String.valueOf(a[0]);
                            factionWrites++;
                            yield null;
                        }
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> defaultValue(m.getReturnType());
                    });
        }

        private static FactionAPI faction(String id) {
            return (FactionAPI) Proxy.newProxyInstance(FactionAPI.class.getClassLoader(),
                    new Class<?>[]{FactionAPI.class}, (p, m, a) -> switch (m.getName()) {
                        case "getId" -> id;
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> defaultValue(m.getReturnType());
                    });
        }
    }

    private static LocationAPI here(Fleet... fleets) {
        List<CampaignFleetAPI> list = new ArrayList<>();
        for (Fleet fleet : fleets) {
            list.add(fleet.proxy);
        }
        return (LocationAPI) Proxy.newProxyInstance(LocationAPI.class.getClassLoader(),
                new Class<?>[]{LocationAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getFleets" -> list;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    @Test
    void aNeutralTargetMirrorWithTheGuestBecomesAPirateAndNothingElseIsTouched() {
        Fleet target = new Fleet("fa", "neutral");
        Fleet otherMirror = new Fleet("fz", "neutral");
        Fleet guestsOwn = new Fleet(null, "neutral");
        Fleet alreadyPirate = new Fleet("fb", "pirates");
        int changed = CoopBountySync.styleTargets(here(target, otherMirror, guestsOwn, alreadyPirate),
                Set.of("fa", "fb"));
        assertEquals(1, changed);
        assertEquals("pirates", target.faction);
        assertEquals("neutral", otherMirror.faction);
        assertEquals("neutral", guestsOwn.faction);
        assertEquals(0, alreadyPirate.factionWrites, "a pirate already is left alone");
        assertEquals(0, CoopBountySync.styleTargets(null, Set.of("fa")));
        assertEquals(0, CoopBountySync.styleTargets(here(target), Set.of()));
    }
}
