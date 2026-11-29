package coop.debug;

import com.fs.starfarer.api.combat.BaseEveryFrameCombatPlugin;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import com.fs.starfarer.api.input.InputEventAPI;

import java.util.List;

/**
 * Record mode's shot timer inside a battle (campaign scripts do not advance there). Inert unless
 * {@code -Dcoop.record=1}; see {@link CoopRecordMode}.
 */
public final class CoopRecordCombatPlugin extends BaseEveryFrameCombatPlugin {

    @Override
    public void init(CombatEngineAPI engine) {
        CoopRecordMode.battleStarted();
    }

    @Override
    public void advance(float amount, List<InputEventAPI> events) {
        if (CoopRecordMode.on()) {
            CoopRecordMode.tick("battle", true);
        }
    }
}
