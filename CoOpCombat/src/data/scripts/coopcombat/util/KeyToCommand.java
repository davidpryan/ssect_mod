package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import org.lwjgl.input.Keyboard;

// simple wrapper simplifies checking for keypress events
public class KeyToCommand{
    public final int keyIndex;
    public final ShipCommand shipCommand;

    private boolean wasPressed;
    private final boolean toggleBehavior;

    public KeyToCommand(int keyIndex, ShipCommand shipCommand, boolean isToggle) {
        this.keyIndex = keyIndex;
        this.shipCommand = shipCommand;
        this.toggleBehavior = isToggle;
    }

    public KeyToCommand(int keyIndex, boolean isToggle) {
        this.keyIndex = keyIndex;
        this.shipCommand = null;
        this.toggleBehavior = isToggle;
    }

    public String toString(){
        return String.format("Key: '%1$s'  Command: '%2$s'", keyIndex, shipCommand == null ? "" : shipCommand.toString());
    }

    public boolean shouldGiveCommand(){
        boolean keyDown = Keyboard.isKeyDown(keyIndex);
        // starsector-coop pairing: while one of its order modifiers is held these keys give fleet orders,
        // so the ship ignores them. Remembering the press keeps a toggle from firing on release.
        if (orderModifierHeld()) {
            wasPressed = keyDown;
            return false;
        }
        boolean ret = keyDown;

        // toggle behavior means we only care the first time we see you pressed (you have to be depressed before you cna be active again)
        if(toggleBehavior && keyDown && wasPressed){
            ret = false;
        }

        wasPressed = keyDown;
        return ret;
    }

    private static boolean orderModifierHeld() {
        try {
            CombatEngineAPI engine = Global.getCombatEngine();
            if (engine == null) {
                return false;
            }
            java.util.Map<String, Object> data = engine.getCustomData();
            return PartnerShips.orderModifierHeld(data.get(PartnerShips.ORDER_MODIFIER_KEYS),
                    data.get(PartnerShips.ORDER_MODIFIER_KEY), Keyboard::isKeyDown);
        } catch (Throwable t) {
            return false;
        }
    }

}
