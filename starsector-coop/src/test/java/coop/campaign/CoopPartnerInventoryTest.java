package coop.campaign;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track {@code coop.partnerInventory}: each player's look-only picture of the other's cargo.
 * The codec, when a picture goes out, what the receiver keeps, and the two-sided wiring.
 */
class CoopPartnerInventoryTest {

    private static final String SESSION = "session-a";

    @AfterEach
    void forgetTheLiveInstance() {
        CoopPartnerInventory.install(null);
    }

    // ---- a fake hold ----------------------------------------------------------------------------

    private static final class FakeEngine implements CoopPartnerInventory.Engine {
        boolean rule = true;
        boolean fleet = true;
        final List<CoopGift.Stack> stacks = new ArrayList<>();
        int holdReads;

        FakeEngine with(String type, String id, String data, float quantity) {
            stacks.add(new CoopGift.Stack(type, id, data, quantity));
            return this;
        }

        void set(String id, float quantity) {
            if (quantity <= 0f) {
                stacks.removeIf(stack -> stack.id().equals(id));
                return;
            }
            for (int i = 0; i < stacks.size(); i++) {
                if (stacks.get(i).id().equals(id)) {
                    stacks.set(i, new CoopGift.Stack(stacks.get(i).type(), id, stacks.get(i).data(), quantity));
                    return;
                }
            }
            stacks.add(new CoopGift.Stack("RESOURCES", id, "", quantity));
        }

        @Override
        public boolean ruleOn() {
            return rule;
        }

        @Override
        public CoopPartnerInventory.Hold localHold() {
            holdReads++;
            if (!fleet) {
                return null;
            }
            int[] cut = new int[1];
            List<CoopGift.Stack> kept = CoopPartnerInventory.prepare(stacks, cut);
            return new CoopPartnerInventory.Hold(25_000L, 300, 1_200, 600, 260, 400, kept, cut[0]);
        }
    }

    private static FakeEngine typicalHold() {
        return new FakeEngine()
                .with("RESOURCES", "fuel", "", 450f)
                .with("RESOURCES", "supplies", "", 320f)
                .with("RESOURCES", "crew", "", 210f)
                .with("RESOURCES", "marines", "", 50f)
                .with("WEAPONS", "heavymauler", "", 2f)
                .with("FIGHTER_CHIP", "broadsword_wing", "", 1f)
                .with("SPECIAL", "modspec", "hardenedshieldemitter", 1f)
                .with("SPECIAL", "industry_bp", "orbitalworks|odd:data", 1f);
    }

    // ---- codec ----------------------------------------------------------------------------------

    @Test
    void aHoldRoundTripsWithEveryKindOfStack() {
        CoopPartnerInventory.Hold hold = typicalHold().localHold();
        String body = hold.encode();
        assertTrue(body.startsWith(CoopPartnerInventory.HEADER + "|"), body);

        CoopPartnerInventory.Hold back = CoopPartnerInventory.Hold.decode(body);

        assertEquals(hold, back);
        assertEquals("orbitalworks|odd:data", back.stacks().get(7).data(), "special data with a | survives");
        assertEquals(450f, back.commodity("fuel"));
        assertEquals(0f, back.commodity("volatiles"), "a commodity the hold lacks reads as none");
    }

    @Test
    void anEmptyHoldRoundTrips() {
        CoopPartnerInventory.Hold empty = new CoopPartnerInventory.Hold(0L, 0, 100, 50, 0, 20, List.of(), 0);
        assertEquals(empty, CoopPartnerInventory.Hold.decode(empty.encode()));
        assertFalse(empty.encode().contains("\n"), "no stack lines at all");
    }

    @Test
    void aMalformedBodyIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> CoopPartnerInventory.Hold.decode("KS1|1|2"));
        assertThrows(IllegalArgumentException.class, () -> CoopPartnerInventory.Hold.decode("INV1|1|2|3"));
        assertThrows(IllegalArgumentException.class,
                () -> CoopPartnerInventory.Hold.decode("INV1|x|0|0|0|0|0|0"));
        assertThrows(IllegalArgumentException.class,
                () -> CoopPartnerInventory.Hold.decode("INV1|1|0|0|0|0|0|0\nRESOURCES|fuel"));
    }

    // ---- what goes out --------------------------------------------------------------------------

    @Test
    void theFirstPollOfASessionSendsAtOnce() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(typicalHold());
        String body = inventory.tick(1_000L, SESSION);
        assertNotNull(body);
        assertEquals(1, inventory.sentCount());
        assertEquals(1_000L, inventory.lastSentAt());
    }

    @Test
    void anUnchangedHoldWaitsForTheResend() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(typicalHold());
        assertNotNull(inventory.tick(0L, SESSION));
        assertNull(inventory.tick(CoopPartnerInventory.POLL_MILLIS, SESSION), "nothing changed");
        assertNull(inventory.tick(CoopPartnerInventory.RESEND_MILLIS - 1, SESSION));
        assertNotNull(inventory.tick(CoopPartnerInventory.RESEND_MILLIS + CoopPartnerInventory.POLL_MILLIS, SESSION),
                "a full resend heals a lost copy");
    }

    @Test
    void aChangeGoesOutOnTheNextPollAndNotBefore() {
        FakeEngine engine = typicalHold();
        CoopPartnerInventory inventory = new CoopPartnerInventory(engine);
        assertNotNull(inventory.tick(0L, SESSION));
        engine.set("supplies", 300f);
        assertNull(inventory.tick(CoopPartnerInventory.POLL_MILLIS - 1, SESSION), "throttled to the poll");
        String body = inventory.tick(CoopPartnerInventory.POLL_MILLIS, SESSION);
        assertNotNull(body);
        assertEquals(300f, CoopPartnerInventory.Hold.decode(body).commodity("supplies"));
    }

    @Test
    void fuelBurningOffBelowAWholeUnitIsNotAChange() {
        FakeEngine engine = typicalHold();
        engine.set("fuel", 449.7f);
        CoopPartnerInventory inventory = new CoopPartnerInventory(engine);
        assertNotNull(inventory.tick(0L, SESSION));
        engine.set("fuel", 449.6f);
        assertNull(inventory.tick(CoopPartnerInventory.POLL_MILLIS, SESSION), "both round to 450");
        engine.set("fuel", 449.4f);
        assertNotNull(inventory.tick(2 * CoopPartnerInventory.POLL_MILLIS, SESSION), "449 is a change");
    }

    @Test
    void withTheRuleOffNothingIsSentAndTheHoldIsNotRead() {
        FakeEngine engine = typicalHold();
        engine.rule = false;
        CoopPartnerInventory inventory = new CoopPartnerInventory(engine);
        assertNull(inventory.tick(0L, SESSION));
        assertNull(inventory.tick(CoopPartnerInventory.RESEND_MILLIS * 3, SESSION));
        assertEquals(0, inventory.sentCount());
        assertEquals(0, engine.holdReads, "an off rule never reads the hold");
    }

    @Test
    void turningTheRuleBackOnSendsAtOnceEvenUnchanged() {
        FakeEngine engine = typicalHold();
        CoopPartnerInventory inventory = new CoopPartnerInventory(engine);
        assertNotNull(inventory.tick(0L, SESSION));
        engine.rule = false;
        assertNull(inventory.tick(CoopPartnerInventory.POLL_MILLIS, SESSION));
        engine.rule = true;
        assertNotNull(inventory.tick(2 * CoopPartnerInventory.POLL_MILLIS, SESSION),
                "the partner dropped its picture while the rule was off");
    }

    @Test
    void aResumeSendsTheWholePictureAtOnce() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(typicalHold());
        assertNotNull(inventory.tick(0L, SESSION));
        inventory.rearm();
        assertNotNull(inventory.tick(1L, SESSION), "rearm skips the poll throttle and the change check");
    }

    @Test
    void noFleetMeansNothingToSendAndTheFirstRealHoldGoesAtOnce() {
        FakeEngine engine = typicalHold();
        engine.fleet = false;
        CoopPartnerInventory inventory = new CoopPartnerInventory(engine);
        assertNull(inventory.tick(0L, SESSION));
        engine.fleet = true;
        assertNotNull(inventory.tick(CoopPartnerInventory.POLL_MILLIS, SESSION));
    }

    // ---- what comes in --------------------------------------------------------------------------

    @Test
    void theReceiverKeepsThePartnersLatestPicture() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(typicalHold());
        CoopPartnerInventory.Hold first = new CoopPartnerInventory.Hold(1L, 1, 10, 5, 1, 5,
                List.of(new CoopGift.Stack("RESOURCES", "food", "", 10f)), 0);
        CoopPartnerInventory.Hold second = new CoopPartnerInventory.Hold(1L, 2, 10, 5, 1, 5,
                List.of(new CoopGift.Stack("RESOURCES", "food", "", 20f)), 0);
        inventory.receive(first.encode(), 100L, SESSION);
        inventory.receive(second.encode(), 200L, SESSION);
        assertEquals(second, inventory.received().hold());
        assertEquals(200L, inventory.received().receivedAtMillis());
    }

    @Test
    void aBrokenBodyKeepsThePreviousPicture() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(typicalHold());
        CoopPartnerInventory.Hold good = typicalHold().localHold();
        inventory.receive(good.encode(), 100L, SESSION);
        assertThrows(IllegalArgumentException.class, () -> inventory.receive("INV1|garbage", 200L, SESSION));
        assertEquals(good, inventory.received().hold());
    }

    @Test
    void aNewSessionForgetsTheOldPartnersPicture() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(typicalHold());
        inventory.tick(0L, SESSION);
        inventory.receive(typicalHold().localHold().encode(), 10L, SESSION);
        assertNotNull(inventory.received());
        assertNotNull(inventory.tick(20L, "session-b"), "a new session sends at once");
        assertNull(inventory.received(), "the last session's partner is not this one's");
    }

    /** The pump drains inbound before it ticks, so a session's first picture can beat its first tick. */
    @Test
    void aPictureThatArrivesBeforeTheSessionsFirstTickIsKept() {
        CoopPartnerInventory inventory = new CoopPartnerInventory(typicalHold());
        inventory.receive(typicalHold().localHold().encode(), 10L, SESSION);
        assertNotNull(inventory.tick(20L, SESSION));
        assertNotNull(inventory.received(), "same session: kept");

        inventory.receive(typicalHold().localHold().encode(), 30L, "session-b");
        inventory.tick(40L, "session-b");
        assertNotNull(inventory.received(), "the new session's own first picture is kept too");
    }

    @Test
    void theScreensSeeThePictureOnlyWhileTheRuleIsInForce() {
        FakeEngine engine = typicalHold();
        CoopPartnerInventory inventory = new CoopPartnerInventory(engine);
        CoopPartnerInventory.install(inventory);
        assertNull(CoopPartnerInventory.partnerView(), "nothing received yet");
        assertTrue(CoopPartnerInventory.viewOn());

        inventory.receive(typicalHold().localHold().encode(), 10L, SESSION);
        assertNotNull(CoopPartnerInventory.partnerView());

        engine.rule = false;
        assertNull(CoopPartnerInventory.partnerView(), "rule off: the views hide");
        assertFalse(CoopPartnerInventory.viewOn());
    }

    @Test
    void withNoLiveInstanceTheViewsAreOff() {
        CoopPartnerInventory.install(null);
        assertFalse(CoopPartnerInventory.viewOn());
        assertNull(CoopPartnerInventory.partnerView());
    }

    /**
     * The look-only promise, pinned: the engine this feature talks to can read a rule and a hold and
     * nothing else, so no path through it can add, remove or move an item on either side.
     */
    @Test
    void theEngineCanOnlyRead() {
        Set<String> methods = Arrays.stream(CoopPartnerInventory.Engine.class.getDeclaredMethods())
                .map(Method::getName).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(Set.of("localHold", "ruleOn"), methods);
    }

    // ---- two sides --------------------------------------------------------------------------------

    /** Both directions through a link that can drop messages. */
    @Test
    void bothPlayersSeeEachOthersHoldAndALostCopyHeals() {
        FakeEngine hostHold = typicalHold();
        FakeEngine guestHold = new FakeEngine().with("RESOURCES", "fuel", "", 90f)
                .with("WEAPONS", "lightmg", "", 4f);
        CoopPartnerInventory host = new CoopPartnerInventory(hostHold);
        CoopPartnerInventory guest = new CoopPartnerInventory(guestHold);

        long now = 0L;
        pass(host, guest, now, false);
        assertEquals(450f, guest.received().hold().commodity("fuel"));
        assertEquals("lightmg", host.received().hold().stacks().get(1).id());

        // The host sells supplies; the copy is lost on the way.
        hostHold.set("supplies", 0f);
        now += CoopPartnerInventory.POLL_MILLIS;
        pass(host, guest, now, true);
        assertEquals(320f, guest.received().hold().commodity("supplies"), "the lost copy never arrived");

        // Nothing changes again; the half-minute resend carries the sale across.
        for (int i = 0; i < 7; i++) {
            now += CoopPartnerInventory.POLL_MILLIS;
            pass(host, guest, now, false);
        }
        assertEquals(0f, guest.received().hold().commodity("supplies"));

        // A link drop and resume: both send at once.
        host.rearm();
        guest.rearm();
        guestHold.set("fuel", 80f);
        now += 1L;
        pass(host, guest, now, false);
        assertEquals(80f, host.received().hold().commodity("fuel"));
    }

    private static void pass(CoopPartnerInventory host, CoopPartnerInventory guest, long now, boolean dropHostCopy) {
        String fromHost = host.tick(now, SESSION);
        String fromGuest = guest.tick(now, SESSION);
        if (fromHost != null && !dropHostCopy) {
            guest.receive(fromHost, now, SESSION);
        }
        if (fromGuest != null) {
            host.receive(fromGuest, now, SESSION);
        }
    }

    // ---- helpers ----------------------------------------------------------------------------------

    @Test
    void prepareRoundsDropsEmptiesAndCutsAtTheLimit() {
        List<CoopGift.Stack> stacks = new ArrayList<>();
        stacks.add(new CoopGift.Stack("RESOURCES", "fuel", "", 449.6f));
        stacks.add(new CoopGift.Stack("RESOURCES", "dust", "", 0.3f));
        for (int i = 0; i < CoopPartnerInventory.MAX_STACKS + 5; i++) {
            stacks.add(new CoopGift.Stack("WEAPONS", "w" + i, "", 1f));
        }
        int[] cut = new int[1];
        List<CoopGift.Stack> kept = CoopPartnerInventory.prepare(stacks, cut);
        assertEquals(CoopPartnerInventory.MAX_STACKS, kept.size());
        assertEquals(450f, kept.get(0).quantity());
        assertEquals("w0", kept.get(1).id(), "a stack that rounds to nothing is left out");
        assertEquals(6, cut[0]);
    }

    @Test
    void theSummaryReadsLikeTheCargoScreen() {
        assertEquals("Fuel 450 of 600, supplies 320, crew 210, marines 50 (260 of 400 berths),"
                        + " cargo 300 of 1,200 used.",
                CoopPartnerInventory.summary(typicalHold().localHold()));
        assertEquals("", CoopPartnerInventory.summary(null));
        CoopPartnerInventory.Hold bare = new CoopPartnerInventory.Hold(0L, 0, 0, 0, 0, 0, List.of(), 0);
        assertEquals("Fuel 0, supplies 0, crew 0, marines 0, cargo 0 used.", CoopPartnerInventory.summary(bare));
    }

    // ---- prompt pictures after a request, an answer or a gift (fork #75) ---------------------------

    /** An inventory that has just sent its first picture at {@code 1_000}. */
    private static CoopPartnerInventory sentOnce(FakeEngine engine) {
        CoopPartnerInventory inventory = new CoopPartnerInventory(engine);
        assertNotNull(inventory.tick(1_000L, SESSION));
        return inventory;
    }

    @Test
    void anUnchangedHoldStillWaitsForThePoll() {
        FakeEngine engine = typicalHold();
        CoopPartnerInventory inventory = sentOnce(engine);
        engine.set("supplies", 10f);
        assertNull(inventory.tick(1_500L, SESSION), "a hold change alone waits for the 5 s poll, as before");
        assertNotNull(inventory.tick(1_000L + CoopPartnerInventory.POLL_MILLIS, SESSION));
    }

    @Test
    void aRequestGoesOutOnTheNextTick() {
        CoopPartnerInventory inventory = sentOnce(typicalHold());
        String id = inventory.requests().ask(new CoopGift.Stack("RESOURCES", "fuel", "", 50f), 1_100L);
        assertNotNull(id);
        String body = inventory.tick(1_200L, SESSION);
        assertNotNull(body, "the request does not wait out the poll");
        assertTrue(body.contains("\nR|"), body);
        assertNull(inventory.tick(1_300L, SESSION), "nothing new: nothing sent");

        assertTrue(inventory.requests().withdraw(id));
        String withdrawn = inventory.tick(1_400L, SESSION);
        assertNotNull(withdrawn, "a withdrawal goes out at once too");
        assertFalse(withdrawn.contains("\nR|"));
        assertFalse(inventory.requests().withdraw(id), "a second withdrawal changes nothing");
        assertNull(inventory.tick(1_500L, SESSION));
    }

    @Test
    void anAnswerGoesOutOnTheNextTick() {
        CoopPartnerInventory asker = sentOnce(typicalHold());
        CoopPartnerInventory owner = sentOnce(typicalHold());
        String id = asker.requests().ask(new CoopGift.Stack("RESOURCES", "fuel", "", 50f), 1_100L);
        owner.receive(asker.tick(1_200L, SESSION), 1_200L, SESSION);
        assertEquals(1, owner.requests().incoming().size());

        assertTrue(owner.requests().answer(id, CoopPartnerRequests.Outcome.DECLINED, 0f));
        String answer = owner.tick(1_300L, SESSION);
        assertNotNull(answer, "the answer does not wait out the poll");
        assertTrue(answer.contains("\nA|"), answer);
    }

    @Test
    void aGiftThatLeavesOrLandsReadsTheHoldOnTheNextTick() {
        FakeEngine giverHold = typicalHold();
        CoopPartnerInventory giverView = sentOnce(giverHold);
        CoopPartnerInventory.install(giverView);
        CoopGiftTest.Wire wire = new CoopGiftTest.Wire();
        CoopGift giver = new CoopGift(new CoopGiftTest.Fleet(), wire);
        assertTrue(giver.giveCargo(List.of(new CoopGift.Stack("RESOURCES", "supplies", "", 100f)),
                () -> giverHold.set("supplies", 220f)));
        String sent = giverView.tick(1_200L, SESSION);
        assertNotNull(sent, "the giver's picture goes out without waiting out the poll");
        assertEquals(220f, CoopPartnerInventory.Hold.decode(sent).commodity("supplies"));

        FakeEngine receiverHold = typicalHold();
        CoopPartnerInventory receiverView = sentOnce(receiverHold);
        CoopPartnerInventory.install(receiverView);
        CoopGift receiver = new CoopGift(new CoopGiftTest.Fleet() {
            @Override
            public boolean addCargo(List<CoopGift.Stack> stacks) {
                receiverHold.set("supplies", 420f);
                return true;
            }
        }, new CoopGiftTest.Wire());
        assertTrue(receiver.receive(wire.sent.get(0)));
        String landed = receiverView.tick(1_200L, SESSION);
        assertNotNull(landed, "the receiver's picture goes out at once too");
        assertEquals(420f, CoopPartnerInventory.Hold.decode(landed).commodity("supplies"));
        assertNull(receiverView.tick(1_300L, SESSION), "the refresh is one read, not a stream");
    }

    @Test
    void aRefreshWithNoChangeSendsNothing() {
        CoopPartnerInventory inventory = sentOnce(typicalHold());
        CoopPartnerInventory.install(inventory);
        CoopPartnerInventory.refreshSoon();
        assertNull(inventory.tick(1_200L, SESSION), "the hold is read, but an unchanged one is not sent");
        CoopPartnerInventory.install(null);
        CoopPartnerInventory.refreshSoon();
    }

    // ---- the sender's logistics (fork #41) ----------------------------------------------------------

    private static CoopPartnerInventory.Hold withLogistics(CoopPartnerInventory.Logistics logistics) {
        CoopPartnerInventory.Hold typical = typicalHold().localHold();
        return new CoopPartnerInventory.Hold(typical.credits(), typical.cargoUsed(), typical.cargoMax(),
                typical.fuelMax(), typical.personnelUsed(), typical.personnelMax(), typical.stacks(),
                typical.truncated(), List.of(), List.of(), logistics);
    }

    @Test
    void theLogisticsLineRoundTripsAndIsRounded() {
        CoopPartnerInventory.Hold hold = withLogistics(new CoopPartnerInventory.Logistics(8.04f, 20.46f, 180, true));
        assertEquals(8.0f, hold.logistics().suppliesPerDay());
        assertEquals(20.5f, hold.logistics().fuelPerLightYear());
        CoopPartnerInventory.Hold back = CoopPartnerInventory.Hold.decode(hold.encode());
        assertEquals(hold, back);
        assertEquals(new CoopPartnerInventory.Logistics(8f, 20.5f, 180, true), back.logistics());
    }

    @Test
    void aPictureWithoutTheLogisticsLineHasNone() {
        CoopPartnerInventory.Hold old = typicalHold().localHold();
        assertNull(CoopPartnerInventory.Hold.decode(old.encode()).logistics(),
                "an older sender's picture still reads, with no logistics");
        assertFalse(old.encode().contains("\nF|"));
    }

    @Test
    void aLaterBuildsLongerLogisticsLineStillReads() {
        String body = typicalHold().localHold().encode() + "\nF|8.0|20.5|180|0|something new";
        CoopPartnerInventory.Logistics read = CoopPartnerInventory.Hold.decode(body).logistics();
        assertEquals(new CoopPartnerInventory.Logistics(8f, 20.5f, 180, false), read);
        assertThrows(IllegalArgumentException.class,
                () -> CoopPartnerInventory.Hold.decode(typicalHold().localHold().encode() + "\nF|8.0|20.5"));
    }

    @Test
    void nonsenseLogisticsReadAsNothingUsed() {
        CoopPartnerInventory.Logistics odd = new CoopPartnerInventory.Logistics(Float.NaN, -3f, -1, false);
        assertEquals(0f, odd.suppliesPerDay());
        assertEquals(0f, odd.fuelPerLightYear());
        assertEquals(0, odd.crewNeeded());
        assertEquals("Fuel 450 of 600, supplies 320, crew 210, marines 50 (260 of 400 berths),"
                + " cargo 300 of 1,200 used.", CoopPartnerInventory.summary(withLogistics(odd)),
                "nothing to divide by: the plain summary");
    }

    @Test
    void theSummarySaysHowLongTheSuppliesAndFuelLast() {
        assertEquals("Fuel 450 of 600 (about 22 light-years), supplies 320 (about 40 days),"
                        + " crew 210 (180 needed), marines 50 (260 of 400 berths), cargo 300 of 1,200 used."
                        + " Ships repairing.",
                CoopPartnerInventory.summary(withLogistics(new CoopPartnerInventory.Logistics(8f, 20f, 180, true))));
        assertEquals("Fuel 450 of 600 (about 1 light-year), supplies 320 (less than a day),"
                        + " crew 210 (180 needed), marines 50 (260 of 400 berths), cargo 300 of 1,200 used.",
                CoopPartnerInventory.summary(withLogistics(new CoopPartnerInventory.Logistics(400f, 450f, 180, false))));
    }

    @Test
    void lastsIsWrittenForAPerson() {
        assertEquals("less than a day", CoopPartnerInventory.lasts(0.6f, "day"));
        assertEquals("about 1 day", CoopPartnerInventory.lasts(1.9f, "day"));
        assertEquals("about 1,250 days", CoopPartnerInventory.lasts(1250.2f, "day"));
        assertEquals("less than a light-year", CoopPartnerInventory.lasts(Float.POSITIVE_INFINITY, "light-year"));
    }

    @Test
    void theAgeIsWrittenForAPerson() {
        assertEquals("just now", CoopPartnerInventory.age(1_000L, 5_000L));
        assertEquals("40 seconds ago", CoopPartnerInventory.age(0L, 40_000L));
        assertEquals("3 minutes ago", CoopPartnerInventory.age(0L, 200_000L));
        assertEquals("just now", CoopPartnerInventory.age(10_000L, 0L), "a clock step back is not negative");
    }

    // ---- storage and spare officers (#84) ----------------------------------------------------------

    private static CoopPartnerInventory.Hold holdWithStorageAndOfficers() {
        CoopPartnerInventory.Locker jangala = CoopPartnerInventory.prepareLocker("jangala", "Jangala",
                List.of(new CoopGift.Stack("RESOURCES", "supplies", "", 120.4f),
                        new CoopGift.Stack("SPECIAL", "industry_bp", "orbital|works", 1f)),
                List.of("ISS Hammer (Enforcer-class)"));
        CoopPartnerInventory.Locker corvus = CoopPartnerInventory.prepareLocker("corvus_abandoned_station",
                "Abandoned Terraforming Platform", List.of(), List.of("Pipe | Dream (Kite)"));
        CoopPartnerInventory.Officer jane = new CoopPartnerInventory.Officer("Jane Doe", 5, "Steady",
                List.of(new CoopPartnerInventory.Skill("Helmsmanship", true),
                        new CoopPartnerInventory.Skill("Target Analysis", false)));
        CoopPartnerInventory.Officer bare = new CoopPartnerInventory.Officer("New | Hire", 1, "", List.of());
        return new CoopPartnerInventory.Hold(25_000L, 300, 1_200, 600, 260, 400,
                typicalHold().localHold().stacks(), 0,
                CoopPartnerInventory.prepareStorage(List.of(jangala, corvus)),
                CoopPartnerInventory.prepareOfficers(List.of(bare, jane)));
    }

    @Test
    void storageAndSpareOfficersRoundTrip() {
        CoopPartnerInventory.Hold hold = holdWithStorageAndOfficers();
        CoopPartnerInventory.Hold back = CoopPartnerInventory.Hold.decode(hold.encode());
        assertEquals(hold, back);
        assertEquals(2, back.storage().size());
        assertEquals("Abandoned Terraforming Platform", back.storage().get(0).marketName(), "sorted by name");
        assertEquals("Pipe | Dream (Kite)", back.storage().get(0).ships().get(0));
        assertEquals(120f, back.storage().get(1).stacks().get(0).quantity(), "locker stacks are rounded too");
        assertEquals("orbital|works", back.storage().get(1).stacks().get(1).data());
        assertEquals("Jane Doe", back.officers().get(0).name(), "highest level first");
        assertTrue(back.officers().get(0).skills().get(0).elite());
        assertEquals("New | Hire", back.officers().get(1).name());
        assertTrue(back.officers().get(1).skills().isEmpty());
    }

    @Test
    void aFirstFormatBodyStillReads() {
        String v1 = "INV1|5|1|10|5|1|5|0\nRESOURCES|food||10.0";
        CoopPartnerInventory.Hold back = CoopPartnerInventory.Hold.decode(v1);
        assertEquals(10f, back.commodity("food"));
        assertTrue(back.storage().isEmpty());
        assertTrue(back.officers().isEmpty());
    }

    @Test
    void aSecondFormatBodyWithBrokenLinesIsRefused() {
        assertThrows(IllegalArgumentException.class,
                () -> CoopPartnerInventory.Hold.decode("INV2|1|0|0|0|0|0|0\nl|RESOURCES|food||1.0"),
                "a locker stack before its locker");
        assertThrows(IllegalArgumentException.class,
                () -> CoopPartnerInventory.Hold.decode("INV2|1|0|0|0|0|0|0\nO|Jane|five|Steady|"));
        assertThrows(IllegalArgumentException.class,
                () -> CoopPartnerInventory.Hold.decode("INV2|1|0|0|0|0|0|0\nO|Jane|5|Steady|Helmsmanship"),
                "a skill without its elite mark");
        assertThrows(IllegalArgumentException.class,
                () -> CoopPartnerInventory.Hold.decode("INV2|1|0|0|0|0|0|0\nC|RESOURCES|food|1.0"));
    }

    @Test
    void aLaterBuildsLineIsSkipped() {
        CoopPartnerInventory.Hold back = CoopPartnerInventory.Hold.decode(
                "INV2|1|0|0|0|0|0|0\nC|RESOURCES|food||3.0\nZ|something|new");
        assertEquals(3f, back.commodity("food"));
    }

    @Test
    void anEmptyLockerIsLeftOutAndABigOneIsCut() {
        assertNull(CoopPartnerInventory.prepareLocker("m", "M",
                List.of(new CoopGift.Stack("RESOURCES", "dust", "", 0.2f)), List.of(" ")));
        List<CoopGift.Stack> many = new ArrayList<>();
        for (int i = 0; i < CoopPartnerInventory.MAX_LOCKER_STACKS + 3; i++) {
            many.add(new CoopGift.Stack("WEAPONS", "w" + i, "", 1f));
        }
        List<String> ships = new ArrayList<>();
        for (int i = 0; i < CoopPartnerInventory.MAX_LOCKER_SHIPS + 2; i++) {
            ships.add("Ship " + i);
        }
        CoopPartnerInventory.Locker locker = CoopPartnerInventory.prepareLocker("m", "", many, ships);
        assertEquals(CoopPartnerInventory.MAX_LOCKER_STACKS, locker.stacks().size());
        assertEquals(CoopPartnerInventory.MAX_LOCKER_SHIPS, locker.ships().size());
        assertEquals(5, locker.truncated());
        assertEquals("m", locker.marketName(), "no name: the id stands in");
    }

    @Test
    void storageAndOfficersAreCapped() {
        List<CoopPartnerInventory.Locker> lockers = new ArrayList<>();
        for (int i = 0; i < CoopPartnerInventory.MAX_LOCKERS + 4; i++) {
            lockers.add(CoopPartnerInventory.prepareLocker("m" + i, String.format("Market %02d", i),
                    List.of(new CoopGift.Stack("RESOURCES", "food", "", 1f)), List.of()));
        }
        lockers.add(null);
        List<CoopPartnerInventory.Locker> kept = CoopPartnerInventory.prepareStorage(lockers);
        assertEquals(CoopPartnerInventory.MAX_LOCKERS, kept.size());
        assertEquals("Market 00", kept.get(0).marketName());

        List<CoopPartnerInventory.Officer> officers = new ArrayList<>();
        for (int i = 0; i < CoopPartnerInventory.MAX_OFFICERS + 4; i++) {
            officers.add(new CoopPartnerInventory.Officer("Officer " + i, i % 7, "Steady", List.of()));
        }
        List<CoopPartnerInventory.Officer> sorted = CoopPartnerInventory.prepareOfficers(officers);
        assertEquals(CoopPartnerInventory.MAX_OFFICERS, sorted.size());
        assertEquals(6, sorted.get(0).level());
    }

    @Test
    void aNewLockerOrOfficerIsAChangeAndGoesOut() {
        final CoopPartnerInventory.Hold[] now = {typicalHold().localHold()};
        CoopPartnerInventory inventory = new CoopPartnerInventory(new CoopPartnerInventory.Engine() {
            @Override
            public boolean ruleOn() {
                return true;
            }

            @Override
            public CoopPartnerInventory.Hold localHold() {
                return now[0];
            }
        });
        assertNotNull(inventory.tick(0L, SESSION));
        assertNull(inventory.tick(CoopPartnerInventory.POLL_MILLIS, SESSION));
        now[0] = holdWithStorageAndOfficers();
        String body = inventory.tick(2 * CoopPartnerInventory.POLL_MILLIS, SESSION);
        assertNotNull(body);
        assertEquals(2, CoopPartnerInventory.Hold.decode(body).storage().size());
    }

    @Test
    void lockerAndOfficerLinesReadForAPerson() {
        CoopPartnerInventory.Hold hold = holdWithStorageAndOfficers();
        assertEquals("Jangala: 120 Supplies and 1 Orbital Works; 1 ship: ISS Hammer (Enforcer-class).",
                CoopPartnerInventory.lockerLine(hold.storage().get(1),
                        stack -> stack.id().equals("supplies") ? "Supplies" : "Orbital Works"));
        assertEquals("Abandoned Terraforming Platform: no cargo; 1 ship: Pipe | Dream (Kite).",
                CoopPartnerInventory.lockerLine(hold.storage().get(0), null));
        assertEquals("Jane Doe, level 5, steady: Helmsmanship (elite), Target Analysis.",
                CoopPartnerInventory.officerLine(hold.officers().get(0)));
        assertEquals("New | Hire, level 1, no skills yet.",
                CoopPartnerInventory.officerLine(hold.officers().get(1)));
        CoopPartnerInventory.Locker cut = new CoopPartnerInventory.Locker("x", "X",
                List.of(new CoopGift.Stack("RESOURCES", "food", "", 2f)),
                List.of("A", "B", "C", "D", "E", "F"), 3);
        assertEquals("X: 2 food; 6 ships: A, B, C, D and 2 more (3 more not listed).",
                CoopPartnerInventory.lockerLine(cut, stack -> null));
    }
}
