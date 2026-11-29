package coop.net;

import coop.campaign.CoopGift;
import coop.campaign.CoopPartnerInventory;
import coop.testing.RecordingNetService;
import coop.testing.TestSessions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Archon track {@code coop.partnerInventory} on the wire: the pump sends {@code CARGO_VIEW} once a
 * session is live, keeps one that arrives, and sends nothing with the rule off. The rules themselves
 * are {@code CoopPartnerInventoryTest}.
 */
class CoopPartnerInventoryPumpTest {

    @AfterEach
    void forgetTheLiveInstance() {
        CoopPartnerInventory.install(null);
    }

    @Test
    void theHostSendsItsCargoOnceTheSessionIsLive() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, TestSessions.activeHostSession(), now::get);
        pump.installPartnerInventoryForTest(new CoopPartnerInventory(new Hold(true)));

        pump.advance(0f);

        List<CoopMessages.Message> views = cargoViews(service);
        assertEquals(1, views.size(), "one whole picture at the session's start");
        assertEquals("session-a", views.get(0).sessionId());
        CoopPartnerInventory.Hold sent = CoopPartnerInventory.Hold.decode(CoopMessages.parseBody(views.get(0)));
        assertEquals(450f, sent.commodity("fuel"));
    }

    @Test
    void theGuestKeepsTheHostsCargo() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, TestSessions.activeGuestSession(), now::get);
        CoopPartnerInventory inventory = new CoopPartnerInventory(new Hold(true));
        pump.installPartnerInventoryForTest(inventory);
        String hostBody = new Hold(true).localHold().encode();
        service.inbound.add(CoopMessages.bodyMessage(CoopMessages.Type.CARGO_VIEW, "session-a", 5L, 1_000L,
                hostBody));

        pump.advance(0f);

        assertNotNull(inventory.received(), "the host's picture is kept");
        assertEquals(450f, inventory.received().hold().commodity("fuel"));
        assertEquals(1_000L, inventory.received().receivedAtMillis());
    }

    @Test
    void aBrokenCargoViewIsDroppedWithoutStoppingThePump() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.GUEST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, TestSessions.activeGuestSession(), now::get);
        CoopPartnerInventory inventory = new CoopPartnerInventory(new Hold(true));
        pump.installPartnerInventoryForTest(inventory);
        service.inbound.add(CoopMessages.bodyMessage(CoopMessages.Type.CARGO_VIEW, "session-a", 5L, 1_000L,
                "INV1|not a number"));

        pump.advance(0f);

        assertNull(inventory.received());
        assertEquals(1, cargoViews(service).size(), "this side's own picture still went out");
    }

    @Test
    void withTheRuleOffNoCargoGoesOut() {
        RecordingNetService service = new RecordingNetService(CoopConnectionRole.HOST);
        AtomicLong now = new AtomicLong(1_000L);
        CoopNetPump pump = new CoopNetPump(service, TestSessions.activeHostSession(), now::get);
        pump.installPartnerInventoryForTest(new CoopPartnerInventory(new Hold(false)));

        pump.advance(0f);
        now.addAndGet(CoopPartnerInventory.RESEND_MILLIS * 2);
        pump.advance(0f);

        assertTrue(cargoViews(service).isEmpty());
    }

    private static List<CoopMessages.Message> cargoViews(RecordingNetService service) {
        return service.sent.stream().filter(m -> m.type() == CoopMessages.Type.CARGO_VIEW).toList();
    }

    private static final class Hold implements CoopPartnerInventory.Engine {
        private final boolean rule;

        Hold(boolean rule) {
            this.rule = rule;
        }

        @Override
        public boolean ruleOn() {
            return rule;
        }

        @Override
        public CoopPartnerInventory.Hold localHold() {
            return new CoopPartnerInventory.Hold(1_000L, 10, 100, 500, 5, 50,
                    List.of(new CoopGift.Stack("RESOURCES", "fuel", "", 450f)), 0);
        }
    }
}
