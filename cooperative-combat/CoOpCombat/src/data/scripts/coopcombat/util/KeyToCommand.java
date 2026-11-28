package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.combat.ShipCommand;
import org.lwjgl.input.Keyboard;

// simple wrapper simplifies checking for keypress events
public class KeyToCommand{
    public final int keyIndex;
    public final ShipCommand shipCommand;
    /** starsector-coop pairing: the player seat and action name a remote pilot may hold (0/null: none). */
    public final int playerId;
    public final String action;

    private boolean wasPressed;
    private final boolean toggleBehavior;

    public KeyToCommand(int keyIndex, ShipCommand shipCommand, boolean isToggle) {
        this(keyIndex, shipCommand, isToggle, 0);
    }

    public KeyToCommand(int keyIndex, boolean isToggle) {
        this(keyIndex, isToggle, 0, null);
    }

    /** A ship command that a remote pilot in seat {@code playerId} can also hold. */
    public KeyToCommand(int keyIndex, ShipCommand shipCommand, boolean isToggle, int playerId) {
        this.keyIndex = keyIndex;
        this.shipCommand = shipCommand;
        this.toggleBehavior = isToggle;
        this.playerId = playerId;
        this.action = shipCommand == null ? null : shipCommand.name();
    }

    /** A non-ship action (SELECT_SHIP, NEXT_TARGET, PREV_TARGET) a remote pilot can also hold. */
    public KeyToCommand(int keyIndex, boolean isToggle, int playerId, String action) {
        this.keyIndex = keyIndex;
        this.shipCommand = null;
        this.toggleBehavior = isToggle;
        this.playerId = playerId;
        this.action = action;
    }

    public String toString(){
        return String.format("Key: '%1$s'  Command: '%2$s'", keyIndex, shipCommand == null ? (action == null ? "" : action) : shipCommand.toString());
    }

    public boolean shouldGiveCommand(){
        boolean localDown = Keyboard.isKeyDown(keyIndex);
        // starsector-coop pairing: a player flying from another computer holds the action remotely.
        boolean remoteDown = RemotePilot.heldNow(playerId, action);
        // starsector-coop pairing: while one of its order modifiers is held these keys give fleet orders,
        // so the ship ignores them. Remembering the press keeps a toggle from firing on release. A
        // remote press is not a local key, so the modifier on this keyboard does not swallow it.
        if (!remoteDown && orderModifierHeld()) {
            wasPressed = localDown;
            return false;
        }
        boolean keyDown = localDown || remoteDown;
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
