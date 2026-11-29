package coop.convo;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.CoreUITabId;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.InteractionDialogPlugin;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.input.InputEventAPI;
import com.fs.starfarer.api.ui.ButtonAPI;
import com.fs.starfarer.api.ui.UIComponentAPI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import static coop.convo.ConvoFakes.opts;
import static coop.convo.ConvoFakes.paras;
import static coop.convo.ConvoFakes.snap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopConvoLiveTest {

    /** What the fake campaign UI shows. */
    private InteractionDialogAPI current;
    private CoreUITabId tab;
    private boolean menu;

    @AfterEach
    void reset() {
        Global.setSector(null);
        CoopConvo.install(null);
    }

    private void installSector() {
        CampaignUIAPI ui = ConvoUi.proxy(CampaignUIAPI.class, new Class<?>[0], (name, args) -> switch (name) {
            case "getCurrentInteractionDialog" -> current;
            case "getCurrentCoreTab" -> tab;
            case "isShowingDialog" -> current != null;
            case "isShowingMenu" -> menu;
            default -> ConvoUi.NONE;
        });
        SectorAPI sector = ConvoUi.proxy(SectorAPI.class, new Class<?>[0], (name, args) ->
                "getCampaignUI".equals(name) ? ui : ConvoUi.NONE);
        Global.setSector(sector);
    }

    private static InteractionDialogPlugin vanillaPlugin() {
        return ConvoUi.proxy(InteractionDialogPlugin.class, new Class<?>[0], (name, args) -> ConvoUi.NONE);
    }

    /** A vanilla-shaped dialog: paragraphs two levels down in the text panel, buttons in the option panel. */
    private InteractionDialogAPI dialog(InteractionDialogPlugin plugin, List<String> flashes) {
        List<UIComponentAPI> scroller = new ArrayList<>(List.of(
                ConvoUi.label("You enter the bar.", new Color(200, 160, 80)),
                ConvoUi.label("   ", null),
                ConvoUi.button("tooltip button", true, flashes),
                ConvoUi.label("A man waves.", null)));
        UIComponentAPI inner = ConvoUi.panelOf(List.of(ConvoUi.panelOf(scroller)));
        Object text = ConvoUi.proxy(com.fs.starfarer.api.campaign.TextPanelAPI.class,
                new Class<?>[]{com.fs.starfarer.api.ui.UIPanelAPI.class},
                (name, args) -> "getChildrenCopy2".equals(name) ? new ArrayList<>(List.of(inner)) : ConvoUi.NONE);
        Object options = ConvoUi.proxy(com.fs.starfarer.api.campaign.OptionPanelAPI.class,
                new Class<?>[]{com.fs.starfarer.api.ui.UIPanelAPI.class},
                (name, args) -> "getChildrenCopy2".equals(name) ? new ArrayList<>(List.<UIComponentAPI>of(
                        ConvoUi.button("1. Ask about work", true, flashes),
                        ConvoUi.button("Pay 500 credits", false, flashes),
                        ConvoUi.button("Leave", true, flashes))) : ConvoUi.NONE);
        return ConvoUi.proxy(InteractionDialogAPI.class, new Class<?>[0], (name, args) -> switch (name) {
            case "getPlugin" -> plugin;
            case "getTextPanel" -> text;
            case "getOptionPanel" -> options;
            default -> ConvoUi.NONE;
        });
    }

    @Test
    void readsTheOpenDialogsTextAndOptions() {
        installSector();
        current = dialog(vanillaPlugin(), new ArrayList<>());
        CoopConvoSpeaker.Snapshot snap = new CoopConvoLive(() -> 0L).readDialog(true);
        assertSame(current, snap.identity());
        assertEquals(List.of(new CoopConvoView.Para("You enter the bar.", 0xC8A050),
                new CoopConvoView.Para("A man waves.", -1)), snap.paras());
        assertEquals(List.of(new CoopConvoView.Opt("Ask about work", true),
                new CoopConvoView.Opt("Pay 500 credits", false), new CoopConvoView.Opt("Leave", true)),
                snap.options());
        assertEquals("", snap.screen());
    }

    @Test
    void withoutTextOnlyTheHeaderIsRead() {
        installSector();
        current = dialog(vanillaPlugin(), new ArrayList<>());
        tab = CoreUITabId.CARGO;
        CoopConvoSpeaker.Snapshot snap = new CoopConvoLive(() -> 0L).readDialog(false);
        assertTrue(snap.paras().isEmpty());
        assertTrue(snap.options().isEmpty());
        assertEquals("trading", snap.screen());
    }

    @Test
    void theModsOwnDialogsAreNeverStreamed() {
        installSector();
        ConvoFakes.Pair pair = new ConvoFakes.Pair();
        current = dialog(new CoopConvoMirrorDialog(pair.b, () -> 0L), new ArrayList<>());
        assertNull(new CoopConvoLive(() -> 0L).readDialog(true));
        current = null;
        assertNull(new CoopConvoLive(() -> 0L).readDialog(true));
    }

    @Test
    void aSuggestionFlashesTheMatchingButton() {
        installSector();
        List<String> flashes = new ArrayList<>();
        current = dialog(vanillaPlugin(), flashes);
        CoopConvoLive live = new CoopConvoLive(() -> 0L);
        assertTrue(live.flashOption(2, "Leave"));
        assertTrue(live.flashOption(0, "Leave"), "found by text when the index moved");
        assertFalse(live.flashOption(0, "Fly away"));
        assertEquals(List.of("Leave", "Leave"), flashes);
    }

    @Test
    void localFreeMeansNothingOfThisPlayersOwnIsOpen() {
        assertFalse(CoopConvoLive.isLocalFree(), "no sector");
        installSector();
        assertTrue(CoopConvoLive.isLocalFree());
        tab = CoreUITabId.FLEET;
        assertFalse(CoopConvoLive.isLocalFree());
        tab = null;
        menu = true;
        assertFalse(CoopConvoLive.isLocalFree());
        menu = false;
        current = dialog(vanillaPlugin(), new ArrayList<>());
        assertFalse(CoopConvoLive.isLocalFree());
    }

    @Test
    void helpers() {
        assertEquals("Leave", CoopConvoLive.stripNumber("3. Leave", 3));
        assertEquals("3. Leave", CoopConvoLive.stripNumber("3. Leave", 2));
        assertEquals("", CoopConvoLive.stripNumber(null, 1));
        assertEquals("refitting", CoopConvoLive.screenName(CoreUITabId.REFIT));
        assertEquals(-1, CoopConvoLive.rgb(null));
        assertTrue(CoopConvoLive.isOwnDialog(new CoopConvoMirrorDialog(null, null)));
        assertFalse(CoopConvoLive.isOwnDialog(vanillaPlugin()));
        assertFalse(CoopConvoLive.isOwnDialog(null));
        List<ButtonAPI> none = List.of();
        assertNull(CoopConvoLive.pick(none, 0, "Leave"));
    }

    // ---- the key ---------------------------------------------------------------------------------

    private static final class Key {
        boolean consumed;
        final boolean down;
        final boolean repeat;
        final int code;

        Key(boolean down, boolean repeat, int code) {
            this.down = down;
            this.repeat = repeat;
            this.code = code;
        }

        InputEventAPI api() {
            return ConvoUi.proxy(InputEventAPI.class, new Class<?>[0], (name, args) -> switch (name) {
                case "isConsumed" -> consumed;
                case "consume" -> {
                    consumed = true;
                    yield null;
                }
                case "isKeyDownEvent" -> down;
                case "isRepeat" -> repeat;
                case "getEventValue" -> code;
                default -> ConvoUi.NONE;
            });
        }
    }

    private static CoopConvoKey l() {
        return CoopConvoKey.resolve("L", name -> 38);
    }

    /** Ash talks; Bea's convo hears the header. */
    private static ConvoFakes.Pair partnerTalking() {
        ConvoFakes.Pair pair = new ConvoFakes.Pair();
        pair.gameA.dialog = snap(new Object(), "Jangala", paras("a"), opts("Leave"));
        pair.step(500);
        return pair;
    }

    @Test
    void theKeyIsTakenOnlyWhileItMeansSomething() {
        installSector();
        ConvoFakes.Pair pair = partnerTalking();
        CoopConvo.install(pair.b);
        Key press = new Key(true, false, 38);
        l().processCampaignInputPreCore(List.of(press.api()));
        assertTrue(press.consumed);
        assertTrue(pair.b.listening());
        assertEquals(1, pair.gameB.opens);
    }

    @Test
    void otherwiseTheKeyGoesOnToTheGame() {
        installSector();
        ConvoFakes.Pair quiet = new ConvoFakes.Pair();
        CoopConvo.install(quiet.b);
        Key press = new Key(true, false, 38);
        l().processCampaignInputPreCore(List.of(press.api()));
        assertFalse(press.consumed, "no partner conversation");

        ConvoFakes.Pair pair = partnerTalking();
        CoopConvo.install(pair.b);
        Key repeat = new Key(true, true, 38);
        Key up = new Key(false, false, 38);
        Key other = new Key(true, false, 39);
        l().processCampaignInputPreCore(List.of(repeat.api(), up.api(), other.api()));
        assertFalse(repeat.consumed || up.consumed || other.consumed);

        tab = CoreUITabId.CARGO;
        Key busy = new Key(true, false, 38);
        l().processCampaignInputPreCore(List.of(busy.api()));
        assertFalse(busy.consumed, "this player is trading");
        assertFalse(pair.b.listening());
    }
}
