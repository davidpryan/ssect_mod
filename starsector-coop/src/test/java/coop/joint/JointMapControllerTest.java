package coop.joint;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JointMapControllerTest {

    private final AtomicLong now = new AtomicLong(1_000L);

    @AfterEach
    void reset() {
        JointHooks.reset();
    }

    private JointMapController controller(String mode) {
        JointHooks.setSettingsSource(() -> Map.of(JointCommandSettings.KEY_MODE, mode));
        return new JointMapController(now::get);
    }

    @Test
    void requestsTheMapDialogWhileThePartnersBattleRuns() {
        JointMapController map = controller("CO_ADMIRALS");
        map.onPartnerBattleJoined("Ayo");
        map.tick(true, false);
        assertTrue(map.isRequested());
        assertInstanceOf(JointMapDialog.class, map.dialogs().pending());
        map.tick(false, false);
        assertFalse(map.isRequested());
    }

    @Test
    void staysAwayWhenJointCommandIsOff() {
        JointMapController map = controller("OFF");
        map.onPartnerBattleJoined("Ayo");
        map.tick(true, false);
        assertFalse(map.isRequested());
    }

    @Test
    void anyOtherCoopDialogTakesTheSlot() {
        JointMapController map = controller("OWN_SHIPS");
        map.onPartnerBattleJoined("Ayo");
        map.tick(true, false);
        assertTrue(map.isRequested());
        map.tick(true, true);
        assertFalse(map.isRequested());
        map.tick(true, false);
        assertTrue(map.isRequested());
    }

    @Test
    void mapFitsTheScreenWithAMarginAndCaps() {
        assertArrayEquals(new float[]{1520f, 920f}, JointMapDialog.mapSize(1600f, 1000f));
        assertArrayEquals(new float[]{1600f, 1000f}, JointMapDialog.mapSize(3840f, 2160f));
        assertArrayEquals(new float[]{1024f, 700f}, JointMapDialog.mapSize(0f, Float.NaN));
        assertArrayEquals(new float[]{400f, 300f}, JointMapDialog.mapSize(200f, 200f));
    }

    // ---- issue #116 ---------------------------------------------------------------------------------

    @Test
    void aDropClosesTheMapAndAResumeBringsItBack() {
        JointMapController map = controller("OWN_SHIPS");
        map.onPartnerBattleJoined("Ayo");
        map.tick(true, false);
        assertTrue(map.isRequested());

        String did = map.linkScreen().onLinkChanged(new coop.ui.CoopLinkScreens.Change(
                coop.ui.CoopLinkScreens.State.LIVE, coop.ui.CoopLinkScreens.State.RECONNECTING, "Ayo"));
        org.junit.jupiter.api.Assertions.assertEquals("closed the battle map", did);
        assertFalse(map.isRequested());
        map.tick(true, false);
        assertFalse(map.isRequested(), "stays shut while the link is down");

        map.linkScreen().onLinkChanged(new coop.ui.CoopLinkScreens.Change(
                coop.ui.CoopLinkScreens.State.RECONNECTING, coop.ui.CoopLinkScreens.State.LIVE, "Ayo"));
        map.tick(true, false);
        assertTrue(map.isRequested());
    }
}
