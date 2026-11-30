package coop.save;

import coop.campaign.CoopShipDetail;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Issue #114: when a returning guest is offered its last-seen fleet, what a restore changes, and the
 * two halves of the offer's life (held back, answered once, withdrawn at session end).
 */
class CoopGuestRestoreTest {

    private static final String CAMPAIGN = "campaign-1";
    private static final String GUEST = "guest-1";

    private static String detail(String memberId, String weapon, float cr, float hull) {
        return new CoopShipDetail(memberId, "ISS Wolf", "wolf_Assault", "wolf", cr, 10, 5,
                List.of(), List.of(), List.of(), List.of("heavyarmor"), List.of(),
                Map.of("WS0001", weapon), Map.of(), List.of(), hull, "", Map.of()).encode();
    }

    private static CoopGuestSnapshot snapshot(long capturedAt) {
        CoopGuestSnapshot snapshot = new CoopGuestSnapshot();
        snapshot.setCampaignId(CAMPAIGN);
        snapshot.setPlayerId(GUEST);
        snapshot.setCapturedAtMillis(capturedAt);
        snapshot.setCampaignClock(5_000L);
        snapshot.setCredits(10_000d);
        snapshot.setShips(List.of(
                ship("flag", ""), ship("bought", detail("bought", "lightmg", 0.7f, 1f))));
        snapshot.setCargo(List.of(new CoopGuestSnapshot.CargoStack("RESOURCES", "supplies", 100d)));
        snapshot.setOfficers(List.of(new CoopGuestSnapshot.Officer("Vela Ko", "aggressive", 3,
                "helmsmanship:1.0")));
        return snapshot;
    }

    private static CoopGuestSnapshot.Ship ship(String id, String detail) {
        return new CoopGuestSnapshot.Ship(id, "wolf", "wolf_Assault", "ISS " + id, "", 0.7f, 1f,
                "", "", "", detail);
    }

    private static CoopGuestRestore.Current current(List<CoopGuestRestore.CurrentShip> ships,
                                                    double supplies, double credits) {
        return new CoopGuestRestore.Current(ships,
                List.of(new CoopGuestSnapshot.CargoStack("RESOURCES", "supplies", supplies)),
                List.of(new CoopGuestRestore.CurrentOfficer("Vela Ko", 3, "helmsmanship:1")),
                credits);
    }

    // ---- the host's decision -------------------------------------------------------------------

    @Test
    void offerIsMadeForThisCampaignsGuest() {
        assertEquals(CoopGuestRestore.Decision.OFFER,
                CoopGuestRestore.decide(snapshot(10L), CAMPAIGN, GUEST, Set.of()));
    }

    @Test
    void noOfferWithoutASnapshotOrForAnotherCampaignOrPlayer() {
        assertEquals(CoopGuestRestore.Decision.NO_SNAPSHOT,
                CoopGuestRestore.decide(null, CAMPAIGN, GUEST, Set.of()));
        assertEquals(CoopGuestRestore.Decision.OTHER_CAMPAIGN,
                CoopGuestRestore.decide(snapshot(10L), "campaign-2", GUEST, Set.of()));
        assertEquals(CoopGuestRestore.Decision.OTHER_CAMPAIGN,
                CoopGuestRestore.decide(snapshot(10L), "", GUEST, Set.of()));
        assertEquals(CoopGuestRestore.Decision.OTHER_PLAYER,
                CoopGuestRestore.decide(snapshot(10L), CAMPAIGN, "guest-2", Set.of()));
    }

    @Test
    void anAnsweredOfferIsNotMadeAgain() {
        CoopGuestSnapshot latest = snapshot(10L);
        assertEquals(CoopGuestRestore.Decision.ALREADY_ANSWERED, CoopGuestRestore.decide(latest,
                CAMPAIGN, GUEST, Set.of(CoopGuestRestore.offerId(latest))));
    }

    // ---- the guest's "newer than my save" ------------------------------------------------------

    @Test
    void onlyASnapshotCapturedAfterTheSaveIsNewer() {
        assertTrue(CoopGuestRestore.newerThanSave(snapshot(2_000L), 1_000L));
        assertFalse(CoopGuestRestore.newerThanSave(snapshot(1_000L), 1_000L), "a normal rejoin");
        assertFalse(CoopGuestRestore.newerThanSave(snapshot(500L), 1_000L), "a stale snapshot");
        assertFalse(CoopGuestRestore.newerThanSave(snapshot(2_000L), 0L),
                "a save without the stamp cannot rule out an older snapshot");
        assertFalse(CoopGuestRestore.newerThanSave(null, 1_000L));
    }

    // ---- the plan ------------------------------------------------------------------------------

    @Test
    void identicalFleetPlansNothing() {
        CoopGuestRestore.Plan plan = CoopGuestRestore.plan(snapshot(10L), current(List.of(
                new CoopGuestRestore.CurrentShip("flag", "", true),
                new CoopGuestRestore.CurrentShip("bought", detail("bought", "lightmg", 0.2f, 0.4f), false)),
                100d, 10_000d), true);
        assertTrue(plan.isEmpty(), "hull and CR differences alone are not a restore: " + plan.summary());
        assertTrue(plan.describe().isEmpty());
    }

    @Test
    void aShipBoughtAfterTheSaveComesBackAndOneSoldLeaves() {
        CoopGuestRestore.Plan plan = CoopGuestRestore.plan(snapshot(10L), current(List.of(
                new CoopGuestRestore.CurrentShip("flag", "", true),
                new CoopGuestRestore.CurrentShip("sold", "", false)),
                100d, 10_000d), true);
        assertEquals(List.of("bought"), plan.addShips().stream()
                .map(CoopGuestSnapshot.Ship::getFleetMemberId).toList());
        assertEquals(List.of("sold"), plan.removeShips());
        assertTrue(plan.keptFlagship().isEmpty());
        assertFalse(plan.isEmpty());
    }

    @Test
    void theFlagshipIsNeverRemoved() {
        CoopGuestSnapshot snap = snapshot(10L);
        snap.setShips(List.of(ship("other", "")));
        CoopGuestRestore.Plan plan = CoopGuestRestore.plan(snap, current(List.of(
                new CoopGuestRestore.CurrentShip("flag", "", true),
                new CoopGuestRestore.CurrentShip("other", "", false)), 100d, 10_000d), true);
        assertTrue(plan.removeShips().isEmpty());
        assertEquals(List.of("flag"), plan.keptFlagship());
    }

    @Test
    void aRefitAfterTheSaveIsRebuilt() {
        CoopGuestRestore.Plan plan = CoopGuestRestore.plan(snapshot(10L), current(List.of(
                new CoopGuestRestore.CurrentShip("flag", "", true),
                new CoopGuestRestore.CurrentShip("bought", detail("bought", "heavymg", 0.7f, 1f), false)),
                100d, 10_000d), true);
        assertEquals(1, plan.refitShips().size());
        assertEquals("bought", plan.refitShips().get(0).getFleetMemberId());
        assertTrue(plan.addShips().isEmpty());
    }

    @Test
    void cargoAndCreditsDeltas() {
        CoopGuestRestore.Plan plan = CoopGuestRestore.plan(snapshot(10L), new CoopGuestRestore.Current(
                List.of(new CoopGuestRestore.CurrentShip("flag", "", true),
                        new CoopGuestRestore.CurrentShip("bought", "", false)),
                List.of(new CoopGuestSnapshot.CargoStack("RESOURCES", "supplies", 40d),
                        new CoopGuestSnapshot.CargoStack("RESOURCES", "supplies", 20d),
                        new CoopGuestSnapshot.CargoStack("WEAPONS", "lightmg", 2d)),
                List.of(new CoopGuestRestore.CurrentOfficer("Vela Ko", 3, "helmsmanship:1")),
                12_500d), true);
        assertEquals(2, plan.cargo().size());
        CoopGuestRestore.CargoDelta supplies = plan.cargo().get(0);
        assertEquals("RESOURCES", supplies.type());
        assertEquals("supplies", supplies.id());
        assertEquals(40d, supplies.delta(), 1e-9, "stacks of one item are summed before comparing");
        CoopGuestRestore.CargoDelta weapons = plan.cargo().get(1);
        assertEquals("lightmg", weapons.id());
        assertEquals(-2d, weapons.delta(), 1e-9, "sold-after-save items leave the hold");
        assertEquals(-2_500d, plan.creditsDelta(), 1e-9);
    }

    @Test
    void creditsAreLeftAloneWhileTheSharedWalletRuns() {
        CoopGuestRestore.Plan plan = CoopGuestRestore.plan(snapshot(10L), current(List.of(
                new CoopGuestRestore.CurrentShip("flag", "", true),
                new CoopGuestRestore.CurrentShip("bought", "", false)), 100d, 12_500d), false);
        assertEquals(0d, plan.creditsDelta());
        assertTrue(plan.isEmpty());
    }

    @Test
    void officersAreAddedRemovedAndUpdatedByName() {
        CoopGuestSnapshot snap = snapshot(10L);
        snap.setOfficers(List.of(
                new CoopGuestSnapshot.Officer("Vela Ko", "aggressive", 4, "helmsmanship:2.0"),
                new CoopGuestSnapshot.Officer("New Hire", "steady", 1, "")));
        CoopGuestRestore.Plan plan = CoopGuestRestore.plan(snap, new CoopGuestRestore.Current(
                List.of(new CoopGuestRestore.CurrentShip("flag", "", true),
                        new CoopGuestRestore.CurrentShip("bought", "", false)),
                List.of(new CoopGuestSnapshot.CargoStack("RESOURCES", "supplies", 100d)),
                List.of(new CoopGuestRestore.CurrentOfficer("Vela Ko", 3, "helmsmanship:1"),
                        new CoopGuestRestore.CurrentOfficer("Dismissed Later", 2, "")),
                10_000d), true);
        assertEquals(List.of("New Hire"), plan.addOfficers().stream()
                .map(CoopGuestSnapshot.Officer::getName).toList());
        assertEquals(List.of("Vela Ko"), plan.updateOfficers().stream()
                .map(CoopGuestSnapshot.Officer::getName).toList());
        assertEquals(List.of("Dismissed Later"), plan.removeOfficers());
    }

    @Test
    void skillListsCompareOrderFree() {
        assertEquals(CoopGuestRestore.normalizeSkills("b:1,a:2.0"), CoopGuestRestore.normalizeSkills("a:2,b:1.0"));
        assertEquals("", CoopGuestRestore.normalizeSkills("a:0"));
    }

    @Test
    void anUnreadableDetailNeverForcesARebuild() {
        assertTrue(CoopGuestRestore.sameFit("", detail("x", "lightmg", 1f, 1f)));
        assertTrue(CoopGuestRestore.sameFit("garbage", detail("x", "lightmg", 1f, 1f)));
        assertFalse(CoopGuestRestore.sameFit(detail("x", "heavymg", 1f, 1f), detail("x", "lightmg", 1f, 1f)));
    }

    // ---- host state ----------------------------------------------------------------------------

    @Test
    void hostHoldsBackGuestSnapshotsUntilTheAnswerAndThenRetiresTheOffer() {
        CoopGuestRestore.HostState host = new CoopGuestRestore.HostState();
        assertTrue(host.acceptSnapshot(""), "no offer out: every snapshot is taken");
        CoopGuestSnapshot offered = snapshot(10L);
        host.stash(offered);
        String id = CoopGuestRestore.offerId(offered);
        assertSame(offered, host.toSend());
        host.markSent();
        assertNull(host.toSend(), "sent once");
        assertFalse(host.acceptSnapshot(""), "the save's fleet must not replace the offered copy");
        assertFalse(host.acceptSnapshot("guest-1@9"), "an answer to another offer does not release it");
        assertTrue(host.acceptSnapshot(id));
        assertNull(host.outstandingOfferId());
        assertTrue(host.answered().contains(id));
        assertEquals(CoopGuestRestore.Decision.ALREADY_ANSWERED,
                CoopGuestRestore.decide(offered, CAMPAIGN, GUEST, host.answered()));
        assertTrue(host.acceptSnapshot(id), "later snapshots naming the old answer are taken");
    }

    @Test
    void anUnansweredOfferEndsWithTheSessionAndMayBeMadeAgain() {
        CoopGuestRestore.HostState host = new CoopGuestRestore.HostState();
        CoopGuestSnapshot offered = snapshot(10L);
        host.stash(offered);
        host.markSent();
        host.endSession();
        assertNull(host.outstandingOfferId());
        assertTrue(host.acceptSnapshot(""));
        assertEquals(CoopGuestRestore.Decision.OFFER,
                CoopGuestRestore.decide(offered, CAMPAIGN, GUEST, host.answered()));
    }

    // ---- guest state ---------------------------------------------------------------------------

    @Test
    void guestAnswersAnOfferOnceAndIgnoresReplays() {
        CoopGuestRestore.GuestState guest = new CoopGuestRestore.GuestState();
        CoopGuestSnapshot offered = snapshot(10L);
        assertTrue(guest.receive("o1", offered));
        assertFalse(guest.receive("o1", offered), "a reliable replay while pending");
        assertTrue(guest.holdsSnapshots());
        guest.answer(CoopGuestRestore.Outcome.KEPT);
        assertFalse(guest.holdsSnapshots());
        assertEquals("o1", guest.lastAnswerOfferId());
        assertEquals(CoopGuestRestore.Outcome.KEPT, guest.lastOutcome());
        assertFalse(guest.receive("o1", offered), "declined: no second offer");
        guest.answer(CoopGuestRestore.Outcome.APPLIED);
        assertEquals(CoopGuestRestore.Outcome.KEPT, guest.lastOutcome(), "no pending offer: no-op");
    }

    @Test
    void anAnswerLostAtASessionEndIsRepeatedWhenTheHostOffersAgain() {
        CoopGuestRestore.HostState host = new CoopGuestRestore.HostState();
        CoopGuestRestore.GuestState guest = new CoopGuestRestore.GuestState();
        CoopGuestSnapshot offered = snapshot(10L);
        String id = CoopGuestRestore.offerId(offered);
        host.stash(offered);
        host.markSent();
        assertTrue(guest.receive(id, offered));
        guest.answer(CoopGuestRestore.Outcome.APPLIED);
        // The session ends before the snapshot carrying the answer reaches the host.
        host.endSession();
        guest.endSession();
        assertEquals("", guest.lastAnswerOfferId());

        // Next session: the host still holds the same copy and offers it again.
        assertEquals(CoopGuestRestore.Decision.OFFER,
                CoopGuestRestore.decide(offered, CAMPAIGN, GUEST, host.answered()));
        host.stash(offered);
        assertFalse(guest.receive(id, offered), "never asked, nor applied, a second time");
        assertFalse(guest.holdsSnapshots());
        assertEquals(id, guest.lastAnswerOfferId(), "the old answer is named again");
        assertEquals(CoopGuestRestore.Outcome.APPLIED, guest.lastOutcome());
        assertTrue(host.acceptSnapshot(guest.lastAnswerOfferId()),
                "the host's hold on guest snapshots is released");
        assertNull(host.outstandingOfferId());
    }

    @Test
    void aReplayOfAnOlderOfferDoesNotDisplaceThisSessionsAnswer() {
        CoopGuestRestore.GuestState guest = new CoopGuestRestore.GuestState();
        assertTrue(guest.receive("o1", snapshot(10L)));
        guest.answer(CoopGuestRestore.Outcome.KEPT);
        guest.endSession();
        assertTrue(guest.receive("o2", snapshot(20L)));
        guest.answer(CoopGuestRestore.Outcome.NOT_NEWER);
        assertFalse(guest.receive("o1", snapshot(10L)));
        assertEquals("o2", guest.lastAnswerOfferId());
        assertEquals(CoopGuestRestore.Outcome.NOT_NEWER, guest.lastOutcome());
    }

    @Test
    void anUnreadableOfferIsStillAnswered() {
        CoopGuestRestore.GuestState guest = new CoopGuestRestore.GuestState();
        guest.answerUnread("bad", CoopGuestRestore.Outcome.REFUSED);
        assertEquals("bad", guest.lastAnswerOfferId());
        assertFalse(guest.holdsSnapshots());
        assertFalse(guest.receive("bad", snapshot(1L)));
    }

    @Test
    void outcomesRoundTripTheirWireNames() {
        for (CoopGuestRestore.Outcome outcome : CoopGuestRestore.Outcome.values()) {
            assertEquals(outcome, CoopGuestRestore.Outcome.fromWire(outcome.wire()));
        }
        assertNull(CoopGuestRestore.Outcome.fromWire("nope"));
    }

    // ---- the snapshot codec, format 2 ----------------------------------------------------------

    @Test
    void shipDetailRidesTheWireAndFormatOneLinesStillDecode() {
        CoopGuestSnapshot snap = snapshot(10L);
        CoopGuestSnapshot back = CoopGuestSnapshot.decodeBody(snap.encodeBody());
        assertEquals(snap.getShips().get(1).getDetail(), back.getShips().get(1).getDetail());
        assertEquals("", back.getShips().get(0).getDetail());
        assertEquals(0L, back.getCampaignClock(), "the host's clock is never on the wire");

        String v1 = "1|10|s|guest-1|Bob|campaign-1|seed|loc|player|5.0|0|1|0\n"
                + "m1|wolf|wolf_Assault|ISS Wolf||0.7|1.0|||";
        CoopGuestSnapshot old = CoopGuestSnapshot.decodeBody(v1);
        assertEquals(1, old.getShips().size());
        assertEquals("", old.getShips().get(0).getDetail());
    }

    @Test
    void savedAtStampRoundTrips() {
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        assertEquals(0L, CoopGuestSnapshotStore.savedAtMillis(data));
        CoopGuestSnapshotStore.stampSaveTime(data, 1234L);
        assertEquals(1234L, CoopGuestSnapshotStore.savedAtMillis(data));
        assertEquals(0L, CoopGuestSnapshotStore.savedAtMillis(null));
    }
}
