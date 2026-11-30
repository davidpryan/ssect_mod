package coop.campaign;

import com.fs.starfarer.api.combat.EngagementResultAPI;
import coop.util.CoopGuard;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Issue #110: the listener is a bare engine callback, so a sink that throws must cost a log line and
 * that one event, never an exception into the engine (which ends the game).
 */
class CoopCampaignEventListenerTest {

    @BeforeEach
    @AfterEach
    void resetGuard() {
        CoopGuard.resetForTest();
    }

    @Test
    void aThrowingSinkNeverEscapesAnyCallback() {
        List<String> reached = new ArrayList<>();
        CoopCampaignEventListener.Sink sink = (CoopCampaignEventListener.Sink) Proxy.newProxyInstance(
                CoopCampaignEventListener.Sink.class.getClassLoader(),
                new Class<?>[]{CoopCampaignEventListener.Sink.class},
                (proxy, method, args) -> {
                    reached.add(method.getName());
                    throw new IllegalStateException("test: sink failure in " + method.getName());
                });
        CoopCampaignEventListener listener = new CoopCampaignEventListener(sink);
        EngagementResultAPI result = (EngagementResultAPI) Proxy.newProxyInstance(
                EngagementResultAPI.class.getClassLoader(), new Class<?>[]{EngagementResultAPI.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? Boolean.FALSE : null);

        assertDoesNotThrow(() -> {
            listener.reportPlayerReputationChange("hegemony", 0.05f);
            listener.reportPlayerReputationChange((com.fs.starfarer.api.characters.PersonAPI) null, 0.05f);
            listener.reportPlayerOpenedMarket(null);
            listener.reportPlayerOpenedMarketAndCargoUpdated(null);
            listener.reportPlayerClosedMarket(null);
            listener.reportPlayerMarketTransaction(null);
            listener.reportPlayerActivatedAbility(null, null);
            listener.reportEconomyTick(3);
            listener.reportPlayerEngagement(result);
            listener.reportPlayerLeftCargoPods(null);
        });

        // Every callback still reached the sink: the guard swallows the failure, not the event.
        assertEquals(List.of("onPlayerReputationChange", "onPlayerReputationChange", "onPlayerOpenedMarket",
                "onPlayerOpenedMarket", "onPlayerClosedMarket", "onPlayerMarketTransaction",
                "onPlayerActivatedAbility", "onEconomyTick", "onPlayerEngagement", "onPlayerLeftCargoPods"),
                reached);
        assertEquals(10L, CoopGuard.failureCount(CoopCampaignEventListener.class));
        assertEquals(1L, CoopGuard.failureCount(CoopCampaignEventListener.class,
                "campaign listener market transaction"));
    }

    @Test
    void aLinkageErrorFromTheSinkIsContainedToo() {
        CoopCampaignEventListener.Sink sink = (CoopCampaignEventListener.Sink) Proxy.newProxyInstance(
                CoopCampaignEventListener.Sink.class.getClassLoader(),
                new Class<?>[]{CoopCampaignEventListener.Sink.class},
                (proxy, method, args) -> {
                    throw new NoSuchMethodError("test: a class from another build");
                });
        CoopCampaignEventListener listener = new CoopCampaignEventListener(sink);

        assertDoesNotThrow(() -> listener.reportEconomyTick(0));
        assertEquals(1L, CoopGuard.failureCount(CoopCampaignEventListener.class, "campaign listener economy tick"));
    }
}
