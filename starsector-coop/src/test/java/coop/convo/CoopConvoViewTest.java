package coop.convo;

import coop.convo.CoopConvoView.Opt;
import coop.convo.CoopConvoView.Para;
import coop.convo.CoopConvoView.State;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static coop.convo.ConvoFakes.o;
import static coop.convo.ConvoFakes.off;
import static coop.convo.ConvoFakes.priest;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoopConvoViewTest {

    private static CoopConvoView full() {
        return new CoopConvoView("a-3", 7, State.OPEN, true, "Jangala | Hegemony", "", "jangala", priest(),
                2, 5, List.of(new Para("\"Brother,\" he says.\nA pause.", 0xC8A050), new Para("Plain \\ line", -1)),
                List.of(o("Ask about the Pather cells"), off("Pay 5,000 credits (not enough)"), o("Leave")),
                3, 1, 6, "Ask about | rumours");
    }

    @Test
    void aFullViewRoundTripsWithEveryFieldIntact() {
        CoopConvoView view = full();
        assertEquals(view, CoopConvoView.decode(view.encode()));
    }

    @Test
    void aHeaderCarriesNoTextOrOptions() {
        CoopConvoView header = full().asHeader();
        assertFalse(header.full());
        assertTrue(header.paras().isEmpty());
        assertTrue(header.options().isEmpty());
        CoopConvoView back = CoopConvoView.decode(header.encode());
        assertEquals(header, back);
        assertEquals("Jangala | Hegemony", back.title());
        assertEquals(priest(), back.person());
    }

    @Test
    void anEndedViewIsNotLive() {
        CoopConvoView ended = CoopConvoView.decode(CoopConvoView.ended("a-3", 9).encode());
        assertEquals(State.ENDED, ended.state());
        assertFalse(ended.live());
        assertTrue(full().live());
    }

    @Test
    void panelIndexesCountFromTheBase() {
        CoopConvoView view = full();
        assertEquals(7, view.paraCount());
        assertNull(view.paraAt(4));
        assertEquals("Plain \\ line", view.paraAt(6).text());
        assertNull(view.paraAt(7));
    }

    @Test
    void unreadableBodiesAreDropped() {
        assertNull(CoopConvoView.decode(null));
        assertNull(CoopConvoView.decode(""));
        assertNull(CoopConvoView.decode("CV9|a-1|1|OPEN|0||||0|0|0|-1|-1|"));
        assertNull(CoopConvoView.decode("CV1|a-1|x|OPEN|0||||0|0|0|-1|-1|"));
        assertNull(CoopConvoView.decode("CV1|a-1|1"));
    }

    @Test
    void aLineKindFromANewerBuildIsSkipped() {
        String body = full().encode() + "\nZ|something new";
        assertEquals(full(), CoopConvoView.decode(body));
    }

    @Test
    void anUnknownStateReadsAsEnded() {
        String body = full().asHeader().encode().replace("|OPEN|", "|PAUSED|");
        assertEquals(State.ENDED, CoopConvoView.decode(body).state());
    }

    @Test
    void longTextIsClippedAndListsAreCappedOnRead() {
        String huge = "x".repeat(CoopConvoView.MAX_PARA_CHARS + 50);
        assertEquals(CoopConvoView.MAX_PARA_CHARS, new Para(huge, -1).text().length());
        assertEquals(CoopConvoView.MAX_LINE_CHARS, new Opt(huge, true).text().length());

        StringBuilder body = new StringBuilder(new CoopConvoView("a-3", 1, State.OPEN, true, "t", "", "", null,
                0, 0, List.of(), List.of(), 0, -1, -1, "").encode());
        for (int i = 0; i < CoopConvoView.MAX_PARAS + 10; i++) {
            body.append("\nP|-|line ").append(i);
        }
        for (int i = 0; i < CoopConvoView.MAX_OPTIONS + 10; i++) {
            body.append("\nO|1|option ").append(i);
        }
        CoopConvoView view = CoopConvoView.decode(body.toString());
        assertEquals(CoopConvoView.MAX_PARAS, view.paras().size());
        assertEquals(CoopConvoView.MAX_OPTIONS, view.options().size());
    }

    @Test
    void listenAndSuggestRoundTrip() {
        CoopConvoView.Listen listen = CoopConvoView.decodeListen(CoopConvoView.encodeListen("b|7", true));
        assertEquals(new CoopConvoView.Listen("b|7", true), listen);
        assertEquals(new CoopConvoView.Listen("b-7", false),
                CoopConvoView.decodeListen(CoopConvoView.encodeListen("b-7", false)));
        assertEquals(new CoopConvoView.Suggest("b-7", 2, "Leave | now"),
                CoopConvoView.decodeSuggest(CoopConvoView.encodeSuggest("b-7", 2, "Leave | now")));
        assertNull(CoopConvoView.decodeListen("CX1|b-7|1"));
        assertNull(CoopConvoView.decodeListen(null));
        assertNull(CoopConvoView.decodeSuggest("CS1|b-7|two|Leave"));
        assertNull(CoopConvoView.decodeSuggest(""));
    }

    @Test
    void foldDropsTheShortcutNumberAndCase() {
        assertEquals("leave", CoopConvoView.fold("3. Leave"));
        assertEquals("leave", CoopConvoView.fold("  LEAVE "));
        assertEquals("12. pay the toll", CoopConvoView.fold("12. 12. Pay the toll"));
        assertEquals("2024. a year", CoopConvoView.fold("2024. A year"));
        assertEquals("", CoopConvoView.fold(null));
    }

    @Test
    void aNullDialogIdReadsAsNotLive() {
        CoopConvoView view = CoopConvoView.header(null, 1, State.OPEN, "x", "", "", null);
        assertEquals("", view.dialogId());
        assertFalse(view.live());
        List<Para> none = new ArrayList<>();
        assertEquals(0, new CoopConvoView("a", 1, null, true, null, null, null, null, 0, -4, none, null, 0, -1, -1,
                null).textBase());
    }
}
