package coop.colony;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.EnumMap;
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
 * The four shared-faction sources against fake engines: blueprints, saved designs, the custom
 * production book and the administrator roster.
 */
class CoopFactionSourcesTest {

    // ---- Blueprints ----------------------------------------------------------------------------

    @Test
    void blueprintsAreAUnionAndUnknownIdsAreSkipped() {
        FakeBlueprints engine = new FakeBlueprints();
        engine.known(CoopBlueprintShare.Kind.WEAPON).add("hvd");
        engine.installed.addAll(Set.of("gauss", "onslaught", "hvd"));
        CoopBlueprintShare share = new CoopBlueprintShare(engine, () -> true);

        String after = share.apply(CoopBlueprintShare.KNOWN, "w|gauss\ns|onslaught\nw|modded_gun\nzz|junk\nw|");

        assertEquals(Set.of("gauss", "hvd"), engine.known(CoopBlueprintShare.Kind.WEAPON));
        assertEquals(Set.of("onslaught"), engine.known(CoopBlueprintShare.Kind.SHIP));
        assertEquals("s|onslaught\nw|gauss\nw|hvd", after);
        assertEquals(CoopFactionShare.Merge.MERGE, share.merge(CoopBlueprintShare.KNOWN));
    }

    @Test
    void blueprintsAreNeverForgottenByASync() {
        FakeBlueprints engine = new FakeBlueprints();
        engine.known(CoopBlueprintShare.Kind.WEAPON).add("hvd");
        CoopBlueprintShare share = new CoopBlueprintShare(engine, () -> true);

        share.apply(CoopBlueprintShare.KNOWN, "");

        assertEquals(Set.of("hvd"), engine.known(CoopBlueprintShare.Kind.WEAPON));
    }

    @Test
    void prioritiesAndAutoEnableTakeThePeersCopy() {
        FakeBlueprints engine = new FakeBlueprints();
        engine.priority(CoopBlueprintShare.Kind.SHIP).add("lasher");
        CoopBlueprintShare share = new CoopBlueprintShare(engine, () -> true);

        String after = share.apply(CoopBlueprintShare.PRIORITY, "auto|s|1\ns|onslaught\nauto|w|0\nw|hvd\ni|junk");

        assertEquals(Set.of("onslaught"), engine.priority(CoopBlueprintShare.Kind.SHIP));
        assertEquals(Set.of("hvd"), engine.priority(CoopBlueprintShare.Kind.WEAPON));
        assertTrue(engine.auto.get(CoopBlueprintShare.Kind.SHIP));
        assertEquals("auto|s|1\ns|onslaught\nauto|w|0\nw|hvd\nauto|f|0\nauto|m|0", after);
        assertEquals(CoopFactionShare.Merge.LATEST, share.merge(CoopBlueprintShare.PRIORITY));
        assertEquals(after, share.read().get(CoopBlueprintShare.PRIORITY), "read and apply agree");
    }

    @Test
    void noPlayerFactionReadsAsUnreadableNotAsEmpty() {
        FakeBlueprints engine = new FakeBlueprints();
        engine.unreadable = true;
        CoopBlueprintShare share = new CoopBlueprintShare(engine, () -> true);

        assertNull(share.read(), "an empty priority list sent now would wipe the partner's");
        assertNull(share.apply(CoopBlueprintShare.PRIORITY, "auto|s|1"));
        assertNull(share.apply(CoopBlueprintShare.KNOWN, "w|hvd"));
    }

    // ---- Saved designs -------------------------------------------------------------------------

    @Test
    void designSlotsRoundTripThroughTheirBody() {
        List<CoopDesignShare.Slot> slots = List.of(
                CoopDesignShare.Slot.stock("onslaught_Elite"),
                CoopDesignShare.Slot.custom("svd_onslaught_1", "detail|with\nescapes"),
                CoopDesignShare.Slot.EMPTY);

        String body = CoopDesignShare.encode(slots);

        assertEquals("0|stock|onslaught_Elite\n1|custom|svd_onslaught_1|detail\\|with\\nescapes\n2|empty\n3|empty",
                body);
        List<CoopDesignShare.Slot> back = CoopDesignShare.decode(body);
        assertEquals(CoopDesignShare.SLOTS, back.size());
        assertEquals(slots.get(1), back.get(1));
        assertEquals(CoopDesignShare.Slot.EMPTY, back.get(3));
    }

    @Test
    void aMalformedDesignLineReadsAsEmpty() {
        List<CoopDesignShare.Slot> back = CoopDesignShare.decode("0|custom|svd_x\n9|stock|far\nx|stock|y\n1|stock|\n2|alien|z");

        assertEquals(List.of(CoopDesignShare.Slot.EMPTY, CoopDesignShare.Slot.EMPTY, CoopDesignShare.Slot.EMPTY,
                CoopDesignShare.Slot.EMPTY), back);
    }

    @Test
    void aHullStillOnItsStockSlotsIsNotSentUntilSomeoneChangesIt() {
        FakeDesigns engine = new FakeDesigns();
        engine.slots.put("onslaught", stockSlots("onslaught"));
        engine.slots.put("lasher", stockSlots("lasher"));
        CoopDesignShare share = new CoopDesignShare(engine, () -> true);

        assertTrue(share.read().isEmpty(), "untouched hulls stay off the wire");

        engine.slots.get("lasher").set(0, CoopDesignShare.Slot.custom("svd_lasher_1", "d"));
        assertEquals(Set.of("lasher"), share.read().keySet());

        engine.slots.put("lasher", stockSlots("lasher"));
        assertEquals(Set.of("lasher"), share.read().keySet(), "going back to stock is a change too");

        share.reset();
        assertTrue(share.read().isEmpty(), "a new session starts from the changed hulls again");
    }

    @Test
    void aDesignApplyWritesOnlyWhenTheSlotsDiffer() {
        FakeDesigns engine = new FakeDesigns();
        engine.slots.put("lasher", stockSlots("lasher"));
        CoopDesignShare share = new CoopDesignShare(engine, () -> true);
        String same = CoopDesignShare.encode(stockSlots("lasher"));

        assertEquals(same, share.apply("lasher", same));
        assertEquals(0, engine.writes);

        String wanted = CoopDesignShare.encode(List.of(CoopDesignShare.Slot.custom("svd_lasher_9", "d")));
        assertEquals(wanted, share.apply("lasher", wanted));
        assertEquals(1, engine.writes);
        assertEquals(Set.of("lasher"), share.read().keySet(), "a taken hull is reported from now on");

        engine.refuse = true;
        assertNull(share.apply("lasher", same), "a refused write is retried by the core");
    }

    @Test
    void aHullTakenFromThePartnerIsReportedEvenOnItsStockSlots() {
        FakeDesigns engine = new FakeDesigns();
        engine.slots.put("lasher", stockSlots("lasher"));
        CoopDesignShare share = new CoopDesignShare(engine, () -> true);

        share.apply("lasher", CoopDesignShare.encode(stockSlots("lasher")));

        assertEquals(Set.of("lasher"), share.read().keySet(),
                "the partner reverted it; this side's later edits of it must compare against that");
    }

    @Test
    void aDesignForAHullThisGameHasNotLookedUpIsWritten() {
        FakeDesigns engine = new FakeDesigns();
        CoopDesignShare share = new CoopDesignShare(engine, () -> true);
        String wanted = CoopDesignShare.encode(List.of(CoopDesignShare.Slot.custom("svd_paragon_1", "d")));

        assertEquals(wanted, share.apply("paragon", wanted));
        assertEquals(1, engine.writes);
    }

    // ---- Custom production ---------------------------------------------------------------------

    @Test
    void theOrderBookRoundTripsAndSkipsBadLines() {
        CoopProductionShare.Book book = new CoopProductionShare.Book("market_eos", List.of(
                new CoopProductionShare.Order("SHIP", "onslaught_Elite", 2),
                new CoopProductionShare.Order("WEAPON", "hvd", 0)));

        String body = CoopProductionShare.encode(book);

        assertEquals("gp|market_eos\no|SHIP|onslaught_Elite|2", body);
        CoopProductionShare.Book back = CoopProductionShare.decode(body + "\no|SHIP|x|lots\no|SHIP||3\nzz");
        assertEquals("market_eos", back.gatheringPointId());
        assertEquals(List.of(new CoopProductionShare.Order("SHIP", "onslaught_Elite", 2)), back.orders());
    }

    @Test
    void theOrderBookTakesThePeersCopy() {
        FakeProduction engine = new FakeProduction();
        CoopProductionShare share = new CoopProductionShare(engine, () -> true);
        String wanted = "gp|market_eos\no|FIGHTER|wasp_wing|3";

        assertEquals(wanted, share.apply(CoopProductionShare.ORDERS, wanted));
        assertEquals(1, engine.writes);
        assertEquals(wanted, share.apply(CoopProductionShare.ORDERS, wanted));
        assertEquals(1, engine.writes, "an equal book is not rewritten");
        assertNull(share.apply("other", wanted));

        engine.book = null;
        assertNull(share.read(), "no faction, nothing to read");
    }

    // ---- Administrators ------------------------------------------------------------------------

    @Test
    void anAdministratorHiredOnEitherSideIsHiredOnBoth() {
        FakeAdmins host = new FakeAdmins();
        FakeAdmins guest = new FakeAdmins();
        host.roster.put("admin_a", "detail-a");
        guest.roster.put("admin_b", "detail-b");
        CoopAdminShare hostShare = new CoopAdminShare(host, () -> true);
        CoopAdminShare guestShare = new CoopAdminShare(guest, () -> true);

        String hostBody = hostShare.read().get(CoopAdminShare.ROSTER);
        String guestAfter = guestShare.apply(CoopAdminShare.ROSTER, hostBody);
        hostShare.apply(CoopAdminShare.ROSTER, guestAfter);

        assertEquals(Set.of("admin_a", "admin_b"), host.roster.keySet());
        assertEquals(host.roster, guest.roster);
        assertEquals("a|admin_a|detail-a\na|admin_b|detail-b", guestAfter);
    }

    @Test
    void anAdministratorLetGoOnOneSideIsLetGoOnBothAndNeverReturns() {
        FakeAdmins host = new FakeAdmins();
        FakeAdmins guest = new FakeAdmins();
        host.roster.put("admin_a", "detail-a");
        guest.roster.put("admin_a", "detail-a");
        CoopAdminShare hostShare = new CoopAdminShare(host, () -> true);
        CoopAdminShare guestShare = new CoopAdminShare(guest, () -> true);
        hostShare.read();
        String staleGuestCopy = guestShare.read().get(CoopAdminShare.ROSTER);

        host.roster.remove("admin_a");
        String hostBody = hostShare.read().get(CoopAdminShare.ROSTER);
        assertEquals("x|admin_a", hostBody, "the host saw its player let them go");
        assertTrue(host.dismissed.contains("admin_a"));

        guestShare.apply(CoopAdminShare.ROSTER, hostBody);
        assertTrue(guest.roster.isEmpty());

        hostShare.apply(CoopAdminShare.ROSTER, staleGuestCopy);
        assertTrue(host.roster.isEmpty(), "an old copy cannot bring them back");
    }

    @Test
    void lettingSomeoneGoByApplyIsNotReadAsTheLocalPlayersChoice() {
        FakeAdmins guest = new FakeAdmins();
        guest.roster.put("admin_a", "detail-a");
        CoopAdminShare share = new CoopAdminShare(guest, () -> true);
        share.read();

        share.apply(CoopAdminShare.ROSTER, "x|admin_b");

        assertEquals(Set.of("admin_b"), guest.dismissed);
        assertEquals(1, guest.markCalls);
        share.read();
        assertEquals(1, guest.markCalls, "the next poll marks nothing new");
    }

    @Test
    void aSessionEdgeDoesNotReadTheRosterAsLetGo() {
        FakeAdmins engine = new FakeAdmins();
        engine.roster.put("admin_a", "detail-a");
        CoopAdminShare share = new CoopAdminShare(engine, () -> true);
        share.read();

        share.reset();
        engine.roster.clear();
        share.read();

        assertTrue(engine.dismissed.isEmpty(), "a roster that reloads empty is not a dismissal");
    }

    @Test
    void governorsTakeThePeersCopyAndSkipColoniesThisGameLacks() {
        FakeAdmins engine = new FakeAdmins();
        engine.governors.put("market_eos", CoopAdminShare.SELF);
        engine.governors.put("market_yama", "p:admin_a");
        CoopAdminShare share = new CoopAdminShare(engine, () -> true);

        String after = share.apply(CoopAdminShare.GOVERNORS,
                "market_eos|core:alpha_core\nmarket_yama|p:admin_a\nmarket_gone|@self\nbad");

        assertEquals(Map.of("market_eos", "core:alpha_core"), engine.lastSet);
        assertEquals("market_eos|core:alpha_core\nmarket_yama|p:admin_a", after);
        assertEquals(CoopFactionShare.Merge.LATEST, share.merge(CoopAdminShare.GOVERNORS));
        assertEquals(CoopFactionShare.Merge.MERGE, share.merge(CoopAdminShare.ROSTER));
    }

    @Test
    void aGovernorTheEngineRefusesIsRetried() {
        FakeAdmins engine = new FakeAdmins();
        engine.governors.put("market_eos", CoopAdminShare.SELF);
        engine.refuseGovernors = true;
        CoopAdminShare share = new CoopAdminShare(engine, () -> true);

        assertNull(share.apply(CoopAdminShare.GOVERNORS, "market_eos|p:admin_a"));
    }

    // ---- Fakes ---------------------------------------------------------------------------------

    private static List<CoopDesignShare.Slot> stockSlots(String hull) {
        List<CoopDesignShare.Slot> out = new ArrayList<>();
        for (int i = 0; i < CoopDesignShare.SLOTS; i++) {
            out.add(CoopDesignShare.Slot.stock(hull + "_v" + i));
        }
        return out;
    }

    private static final class FakeBlueprints implements CoopBlueprintShare.Engine {
        final Map<CoopBlueprintShare.Kind, Set<String>> known = new EnumMap<>(CoopBlueprintShare.Kind.class);
        final Map<CoopBlueprintShare.Kind, Set<String>> priority = new EnumMap<>(CoopBlueprintShare.Kind.class);
        final Map<CoopBlueprintShare.Kind, Boolean> auto = new EnumMap<>(CoopBlueprintShare.Kind.class);
        final Set<String> installed = new LinkedHashSet<>();
        boolean unreadable;

        @Override
        public Set<String> known(CoopBlueprintShare.Kind kind) {
            if (unreadable) {
                return null;
            }
            return known.computeIfAbsent(kind, k -> new LinkedHashSet<>());
        }

        @Override
        public boolean learn(CoopBlueprintShare.Kind kind, String id) {
            if (!installed.contains(id)) {
                return false;
            }
            return known(kind).add(id);
        }

        @Override
        public Set<String> priority(CoopBlueprintShare.Kind kind) {
            if (unreadable) {
                return null;
            }
            return priority.computeIfAbsent(kind, k -> new LinkedHashSet<>());
        }

        @Override
        public void setPriority(CoopBlueprintShare.Kind kind, String id, boolean on) {
            if (on) {
                priority(kind).add(id);
            } else {
                priority(kind).remove(id);
            }
        }

        @Override
        public boolean autoEnable(CoopBlueprintShare.Kind kind) {
            return auto.getOrDefault(kind, false);
        }

        @Override
        public void setAutoEnable(CoopBlueprintShare.Kind kind, boolean on) {
            auto.put(kind, on);
        }
    }

    private static final class FakeDesigns implements CoopDesignShare.Engine {
        final Map<String, List<CoopDesignShare.Slot>> slots = new TreeMap<>();
        int writes;
        boolean refuse;

        @Override
        public Map<String, List<CoopDesignShare.Slot>> designs() {
            Map<String, List<CoopDesignShare.Slot>> out = new TreeMap<>();
            for (Map.Entry<String, List<CoopDesignShare.Slot>> entry : slots.entrySet()) {
                out.put(entry.getKey(), new ArrayList<>(entry.getValue()));
            }
            return out;
        }

        @Override
        public List<CoopDesignShare.Slot> defaults(String baseHullId) {
            return stockSlots(baseHullId);
        }

        @Override
        public boolean setDesigns(String baseHullId, List<CoopDesignShare.Slot> wanted) {
            if (refuse) {
                return false;
            }
            writes++;
            slots.put(baseHullId, new ArrayList<>(wanted));
            return true;
        }
    }

    private static final class FakeProduction implements CoopProductionShare.Engine {
        CoopProductionShare.Book book = new CoopProductionShare.Book("", List.of());
        int writes;

        @Override
        public CoopProductionShare.Book book() {
            return book;
        }

        @Override
        public boolean setBook(CoopProductionShare.Book wanted) {
            writes++;
            book = wanted;
            return true;
        }
    }

    private static final class FakeAdmins implements CoopAdminShare.Engine {
        final Map<String, String> roster = new TreeMap<>();
        final Set<String> dismissed = new LinkedHashSet<>();
        final Map<String, String> governors = new LinkedHashMap<>();
        Map<String, String> lastSet;
        boolean refuseGovernors;
        int markCalls;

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
            markCalls++;
            dismissed.add(personId);
        }

        @Override
        public Map<String, String> governors() {
            return new LinkedHashMap<>(governors);
        }

        @Override
        public boolean setGovernors(Map<String, String> wanted) {
            if (refuseGovernors) {
                return false;
            }
            lastSet = new LinkedHashMap<>(wanted);
            governors.putAll(wanted);
            return true;
        }
    }

    @Test
    void everySourceHasItsOwnWireId() {
        Set<String> ids = new LinkedHashSet<>(List.of(CoopBlueprintShare.ID, CoopDesignShare.ID,
                CoopProductionShare.ID, CoopAdminShare.ID));
        assertEquals(4, ids.size());
        assertEquals(List.of("bp", "design", "prod", "admin"), new ArrayList<>(ids), "wire ids are pinned");
        assertFalse(ids.contains(""));
    }
}
