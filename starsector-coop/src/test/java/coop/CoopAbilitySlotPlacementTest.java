package coop;

import com.fs.starfarer.api.campaign.PersistentUIDataAPI;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class CoopAbilitySlotPlacementTest {

    /** A slot that remembers its ability, as the engine's live slot objects do. */
    static final class Slot implements PersistentUIDataAPI.AbilitySlotAPI {
        final int id;
        String ability;
        Slot(int id, String ability) { this.id = id; this.ability = ability; }
        @Override public int getSlotId() { return id; }
        @Override public String getAbilityId() { return ability; }
        @Override public void setAbilityId(String abilityId) { ability = abilityId; }
        @Override public String getInHyperAbilityId() { return null; }
        @Override public void setInHyperAbilityId(String id) { }
    }

    static final class Bars implements PersistentUIDataAPI.AbilitySlotsAPI {
        final List<List<PersistentUIDataAPI.AbilitySlotAPI>> bars = new ArrayList<>();
        int curr;
        Bars(String[]... content) {
            for (String[] bar : content) {
                List<PersistentUIDataAPI.AbilitySlotAPI> slots = new ArrayList<>();
                for (int i = 0; i < 10; i++) {
                    slots.add(new Slot(i, i < bar.length ? bar[i] : null));
                }
                bars.add(slots);
            }
        }
        @Override public List<PersistentUIDataAPI.AbilitySlotAPI> getCurrSlotsCopy() { return new ArrayList<>(bars.get(curr)); }
        @Override public int getCurrBarIndex() { return curr; }
        @Override public void setCurrBarIndex(int i) { curr = i; }
        @Override public boolean isLocked() { return false; }
        @Override public void setLocked(boolean locked) { }
        String at(int bar, int slot) { return bars.get(bar).get(slot).getAbilityId(); }
    }

    static PersistentUIDataAPI ui(Bars bars) {
        return (PersistentUIDataAPI) Proxy.newProxyInstance(PersistentUIDataAPI.class.getClassLoader(),
                new Class<?>[]{PersistentUIDataAPI.class},
                (proxy, method, args) -> method.getName().equals("getAbilitySlotsAPI") ? bars : null);
    }

    static String[] full(String... tail) {
        String[] out = new String[10];
        for (int i = 0; i < 10; i++) {
            out[i] = i < 10 - tail.length ? "v" + i : tail[i - (10 - tail.length)];
        }
        return out;
    }

    @Test
    void aFreeFirstBarSlotIsUsed() {
        Bars bars = new Bars(new String[]{"a", "b"}, new String[0], new String[0], new String[0], new String[0]);
        CoopModPlugin.Placement p = CoopModPlugin.ensureAbilitySlot(ui(bars), "coop_exchange");
        assertEquals("0/2", p.slot());
        assertNull(p.displacedId());
        assertEquals("coop_exchange", bars.at(0, 2));
    }

    @Test
    void aFullFirstBarMovesItsLastVanillaAbilityToTheNextBar() {
        Bars bars = new Bars(full("coop_ally", "coop_follow"), new String[0], new String[0], new String[0], new String[0]);
        CoopModPlugin.Placement p = CoopModPlugin.ensureAbilitySlot(ui(bars), "coop_exchange");
        assertEquals("0/7", p.slot(), "the last slot not holding a co-op ability");
        assertEquals("v7", p.displacedId());
        assertEquals(2, p.displacedBar());
        assertEquals("coop_exchange", bars.at(0, 7));
        assertEquals("v7", bars.at(1, 0));
    }

    @Test
    void anAbilityOnALaterBarIsBroughtToTheFirst() {
        Bars bars = new Bars(full(), new String[]{"coop_exchange"}, new String[0], new String[0], new String[0]);
        CoopModPlugin.Placement p = CoopModPlugin.ensureAbilitySlot(ui(bars), "coop_exchange");
        assertEquals("0/9", p.slot());
        assertEquals("v9", p.displacedId());
        assertEquals("v9", bars.at(1, 0), "into the slot the co-op ability left");
        assertEquals("coop_exchange", bars.at(0, 9));
    }

    @Test
    void alreadyOnTheFirstBarChangesNothingAndTheCurrentBarIsRestored() {
        Bars bars = new Bars(new String[]{"coop_exchange"}, new String[0], new String[0], new String[0], new String[0]);
        bars.curr = 3;
        assertNull(CoopModPlugin.ensureAbilitySlot(ui(bars), "coop_exchange"));
        assertEquals(3, bars.curr);
    }
}
