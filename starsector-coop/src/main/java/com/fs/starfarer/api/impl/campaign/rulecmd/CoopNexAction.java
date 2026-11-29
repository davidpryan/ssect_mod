package com.fs.starfarer.api.impl.campaign.rulecmd;

import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.util.Misc.Token;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.rules.CommandPlugin;
import coop.compat.nex.CoopNexDialogRequests;
import coop.util.CoopLog;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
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
 *   <li>{@code CoopNexAction nex <Nex_Command> <args...>}: runs Nexerelin's own rules command by
 *       name, looked up only when the row fires. The game resolves every command named in
 *       rules.csv when it loads, so a bare {@code Nex_*} command crashes the game at launch when
 *       Nexerelin is off; through here it loads and does nothing (false) without Nexerelin.</li>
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
                case "nex":
                    return params.size() > 1 && runNexCommand(ruleId, dialog,
                            params.get(1).getString(memoryMap), params.subList(2, params.size()), memoryMap);
                default:
                    return CoopNexDialogRequests.request(command, dialog, memoryMap);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexAction.class, "Coop rules command failed in " + ruleId, ex);
            return false;
        }
    }

    /** Nexerelin's rules commands live in this package, like co-op's. */
    static final String NEX_COMMAND_PACKAGE = "com.fs.starfarer.api.impl.campaign.rulecmd.";

    private static boolean runNexCommand(String ruleId, InteractionDialogAPI dialog, String name,
                                         List<Token> args, Map<String, MemoryAPI> memoryMap) {
        if (name == null || !name.startsWith("Nex_")) {
            return false;
        }
        Object command = newNexCommand(name);
        if (!(command instanceof CommandPlugin)) {
            CoopLog.warn(CoopNexAction.class, "Nexerelin command " + name + " not found for " + ruleId, null);
            return false;
        }
        return ((CommandPlugin) command).execute(ruleId, dialog, new ArrayList<>(args), memoryMap);
    }

    /** A new instance of Nexerelin's command, or {@code null} without Nexerelin. No java.lang.reflect. */
    public static Object newNexCommand(String name) {
        try {
            ClassLoader loader = Global.getSettings() == null ? null : Global.getSettings().getScriptClassLoader();
            if (loader == null) {
                loader = CoopNexAction.class.getClassLoader();
            }
            Class<?> type = Class.forName(NEX_COMMAND_PACKAGE + name, true, loader);
            return MethodHandles.publicLookup().findConstructor(type, MethodType.methodType(void.class)).invoke();
        } catch (Throwable ex) {
            return null;
        }
    }
}
