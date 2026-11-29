package com.fs.starfarer.api.impl.campaign.rulecmd;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.util.Misc.Token;
import coop.compat.nex.CoopNexDialogRequests;
import coop.util.CoopLog;

import java.util.List;
import java.util.Map;

/**
 * Co-op's one rules command (Archon track, {@code coop.nexerelinCompat}), used only by the
 * guest-only rows in the mod's {@code data/campaign/rules.csv}. It lives in this package because
 * the rules engine looks commands up here by name, as it does Nexerelin's.
 *
 * <ul>
 *   <li>{@code CoopNexAction startsWith <prefix>}: a condition, true when the chosen option starts
 *       with the prefix. Co-op's own, so the rows load and do nothing in a game without
 *       Nexerelin.</li>
 *   <li>{@code CoopNexAction confirm <optionId> "<text>"}: adds a yes/no confirmation.</li>
 *   <li>{@code CoopNexAction <action>}: sends the guest's choice to the host's game
 *       ({@code coop.compat.nex.CoopNexActions}); false when it could not.</li>
 * </ul>
 */
public class CoopNexAction extends BaseCommandPlugin {

    @Override
    public boolean execute(String ruleId, InteractionDialogAPI dialog, List<Token> params,
                           Map<String, MemoryAPI> memoryMap) {
        if (params == null || params.isEmpty()) {
            return false;
        }
        try {
            String command = params.get(0).getString(memoryMap);
            switch (command) {
                case "startsWith":
                    return params.size() > 1
                            && CoopNexDialogRequests.optionStartsWith(memoryMap, params.get(1).getString(memoryMap));
                case "confirm":
                    if (params.size() > 2) {
                        CoopNexDialogRequests.confirm(dialog, params.get(1).getString(memoryMap),
                                params.get(2).getString(memoryMap));
                    }
                    return true;
                default:
                    return CoopNexDialogRequests.request(command, dialog, memoryMap);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexAction.class, "Coop rules command failed in " + ruleId, ex);
            return false;
        }
    }
}
