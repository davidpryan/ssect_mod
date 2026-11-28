package coop.campaign;

import com.fs.starfarer.api.campaign.BattleAPI;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel;
import coop.combat.CoopBattleResult;
import coop.testing.FakeCreditEngine;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static coop.testing.ProxyDefaults.defaultValue;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared host bounties: the host's kill payout, vanilla's view of it, and the forward. */
class CoopBountyAuthorityTest {

    /** A live bounty as the kill check sees it; {@code pays} is what vanilla would pay. */
    private static final class FakeTarget implements CoopBountyAuthority.Target {
        final String id;
        final String fleetId;
        final int pays;
        int payCalls;
        boolean throwOnPay;

        FakeTarget(String id, String fleetId, int pays) {
            this.id = id;
            this.fleetId = fleetId;
            this.pays = pays;
        }

        @Override public String bountyId() { return id; }
        @Override public String coopFleetId() { return fleetId; }
        @Override public String personName() { return "Target " + id; }
        @Override public String flagshipKey() { return "h:eagle"; }
        @Override public List<String> hostKeys() { return List.of("h:eagle", "h:wolf"); }

        @Override
        public int payPartnerKill() {
            payCalls++;
            if (throwOnPay) {
                throw new IllegalStateException("engine refused");
            }
            return pays;
        }
    }

    private static CoopBattleResult destroyed(String... fleetIds) {
        return new CoopBattleResult("b1", "guest-1", "WON", 5, List.of(fleetIds), List.of());
    }

    @Test
    void onlyTheTargetsThePartnerKilledArePaid() {
        FakeTarget killed = new FakeTarget("a", "fleet-a", 90_000);
        FakeTarget elsewhere = new FakeTarget("b", "fleet-b", 50_000);
        List<CoopBountyAuthority.Credit> credits =
                CoopBountyAuthority.creditPartnerKills(List.of(killed, elsewhere), destroyed("fleet-a"));
        assertEquals(List.of(new CoopBountyAuthority.Credit("a", "Target a", 90_000)), credits);
        assertEquals(0, elsewhere.payCalls, "a bounty the battle did not touch is never asked to pay");
    }

    @Test
    void aBountyVanillaDidNotSettleIsNotReportedAsPaid() {
        FakeTarget unsettled = new FakeTarget("a", "fleet-a", -1);
        assertTrue(CoopBountyAuthority.creditPartnerKills(List.of(unsettled), destroyed("fleet-a")).isEmpty());
        assertEquals(1, unsettled.payCalls);
    }

    @Test
    void aCompletionWithNoRewardIsStillACompletion() {
        FakeTarget noReward = new FakeTarget("a", "fleet-a", 0);
        assertEquals(0, CoopBountyAuthority.creditPartnerKills(List.of(noReward), destroyed("fleet-a"))
                .get(0).payment());
    }

    @Test
    void oneTargetThatThrowsDoesNotStopTheOthers() {
        FakeTarget broken = new FakeTarget("a", "fleet-a", 10);
        broken.throwOnPay = true;
        FakeTarget fine = new FakeTarget("b", "fleet-b", 20);
        List<CoopBountyAuthority.Credit> credits =
                CoopBountyAuthority.creditPartnerKills(List.of(broken, fine), destroyed("fleet-a", "fleet-b"));
        assertEquals(1, credits.size());
        assertEquals("b", credits.get(0).bountyId());
        assertTrue(CoopBountyAuthority.creditPartnerKills(null, destroyed("fleet-a")).isEmpty());
        assertTrue(CoopBountyAuthority.creditPartnerKills(List.of(fine), null).isEmpty());
    }

    @Test
    void vanillasResultTypesLandOnTheFourStages() {
        assertEquals(CoopHostBounty.Stage.ACTIVE, CoopBountyAuthority.stageOf(null, false));
        assertEquals(CoopHostBounty.Stage.ENDED, CoopBountyAuthority.stageOf(null, true));
        for (PersonBountyIntel.BountyResultType type : PersonBountyIntel.BountyResultType.values()) {
            CoopHostBounty.Stage stage = CoopBountyAuthority.stageOf(
                    new PersonBountyIntel.BountyResult(type, 1, null), false);
            CoopHostBounty.Stage expected = switch (type) {
                case END_PLAYER_BOUNTY, END_PLAYER_NO_BOUNTY, END_PLAYER_NO_REWARD -> CoopHostBounty.Stage.COMPLETED;
                case END_TIME -> CoopHostBounty.Stage.EXPIRED;
                case END_OTHER -> CoopHostBounty.Stage.ENDED;
            };
            assertEquals(expected, stage, type.name());
        }
    }

    @Test
    void aFlagshipWithNoHullSpecHasNoText() {
        assertEquals("", CoopBountyAuthority.hullText(null));
    }

    @Test
    void whoCollectedIsRememberedUntilTheSessionEnds() {
        CoopBountyAuthority authority = new CoopBountyAuthority();
        authority.noteCollected("a", "guest-1");
        authority.noteCollected("", "guest-1");
        authority.noteCollected("b", null);
        authority.reset();
        // Nothing to read back directly; reset must not throw and must accept new notes afterwards.
        authority.noteCollected("a", "guest-1");
    }

    // ---- Vanilla's reading of the partner's battle -----------------------------------------

    private static CampaignFleetAPI fleet(String name) {
        return (CampaignFleetAPI) Proxy.newProxyInstance(CampaignFleetAPI.class.getClassLoader(),
                new Class<?>[]{CampaignFleetAPI.class}, (p, m, a) -> switch (m.getName()) {
                    case "getId" -> name;
                    case "toString" -> name;
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    default -> defaultValue(m.getReturnType());
                });
    }

    /**
     * {@code PersonBountyIntel.reportBattleOccurred} pays when the player is involved, the target is
     * involved, and the target is not on the player's side. Anything else and it returns without
     * paying, so these three answers are the whole contract.
     */
    @Test
    void thePartnersBattleReadsAsThePlayersSideAgainstTheTarget() {
        CampaignFleetAPI player = fleet("player");
        CampaignFleetAPI target = fleet("target");
        CampaignFleetAPI bystander = fleet("bystander");
        BattleAPI battle = new CoopPartnerKillBattle(player, target);
        assertTrue(battle.isPlayerInvolved());
        assertTrue(battle.isInvolved(target));
        assertFalse(battle.onPlayerSide(target));
        assertTrue(battle.onPlayerSide(player));
        assertFalse(battle.isInvolved(bystander));
        assertTrue(battle.wasFleetDefeated(target, player));
        assertEquals(List.of(player), battle.getPlayerSide());
        assertEquals(List.of(target), battle.getNonPlayerSide());
        assertEquals(1f, battle.getPlayerInvolvementFraction());
        // Changes nothing and throws nothing.
        battle.finish(BattleAPI.BattleSide.ONE);
        battle.leave(target, true);
        assertFalse(battle.join(bystander));
        assertEquals(List.of(target), battle.getNonPlayerSide(), "and the sides are what they were");
    }

    // ---- Separate wallets: the payout goes on to the partner --------------------------------

    private record Grant(String ledgerId, int amount, String reason) {
    }

    private static final class Link implements CoopCreditTransfer.Link {
        final List<Grant> sent = new ArrayList<>();
        int minted;

        @Override public boolean canSend() { return true; }
        @Override public String mintLedgerId() { return "ledger-" + (++minted); }
        @Override public void sendGrant(String ledgerId, int amount, String reason) {
            sent.add(new Grant(ledgerId, amount, reason));
        }
    }

    @Test
    void theForwardedPayoutDebitsTheHostAndReadsAsABountyOnThePartnersSide() {
        FakeCreditEngine host = new FakeCreditEngine(200_000L);
        Link link = new Link();
        CoopCreditTransfer transfer = new CoopCreditTransfer(host, link);
        assertEquals(CoopCreditTransfer.Result.SENT,
                transfer.forwardBountyPayout(90_000, CoopBountySync.grantReason("p1"), "Jaen Vorhees"));
        assertEquals(110_000L, host.credits, "the host keeps none of a kill it did not make");
        assertEquals(List.of(new Grant("ledger-1", 90_000, "bounty:p1")), link.sent);
        assertTrue(host.feed.get(host.feed.size() - 1).contains("Jaen Vorhees"));

        FakeCreditEngine guest = new FakeCreditEngine(0L);
        CoopCreditTransfer receiver = new CoopCreditTransfer(guest, new Link());
        assertTrue(receiver.receive("ledger-1", 90_000, "bounty:p1"));
        assertFalse(receiver.receive("ledger-1", 90_000, "bounty:p1"), "a resend pays once");
        assertEquals(90_000L, guest.credits);
        assertEquals("Bounty payout: 90,000 credits.", guest.feed.get(0));
    }

    @Test
    void aForwardWithAForeignReasonIsStillABounty() {
        FakeCreditEngine host = new FakeCreditEngine(10_000L);
        Link link = new Link();
        new CoopCreditTransfer(host, link).forwardBountyPayout(1_000, "gift", null);
        assertEquals("bounty", link.sent.get(0).reason(), "never a gift, whatever the caller passed");
    }

    @Test
    void theGiftPathIsUnchanged() {
        FakeCreditEngine host = new FakeCreditEngine(10_000L);
        Link link = new Link();
        new CoopCreditTransfer(host, link).send(1_000);
        assertEquals("gift", link.sent.get(0).reason());
        assertEquals("Sent 1,000 credits to Ayo.", host.feed.get(0));
    }
}
