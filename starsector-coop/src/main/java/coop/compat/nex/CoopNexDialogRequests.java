package coop.compat.nex;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.InteractionDialogAPI;
import com.fs.starfarer.api.campaign.OptionPanelAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.TextPanelAPI;
import com.fs.starfarer.api.campaign.econ.MarketAPI;
import com.fs.starfarer.api.campaign.rules.MemKeys;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.characters.AdminData;
import com.fs.starfarer.api.characters.PersonAPI;
import com.fs.starfarer.api.util.Misc;
import coop.util.CoopLog;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static coop.compat.nex.CoopNexActions.*;

/**
 * Guest side: what the co-op rules rows ({@code CoopNexAction} in {@code data/campaign/rules.csv})
 * do when the guest picks a Nexerelin option the host's game carries out. Reads what the guest
 * chose from the open dialog (the market, the faction, the option, Nexerelin's own fleet-request
 * memory keys), queues one {@link CoopNexActions} request, and says so in the dialog.
 */
public final class CoopNexDialogRequests {

    /** The sector-memory flag the rules rows check: {@code $global.coopNexForward}. */
    public static final String FORWARD_FLAG = "$coopNexForward";

    /** Option prefixes Nexerelin builds its paginated choices from. */
    public static final String TRANSFER_PREFIX = "nex_transferMarket_";
    public static final String SUSPEND_REMOTE_PREFIX = "nex_suspendAutonomyRemote_";
    public static final String DONATE_ADMIN_PREFIX = "nex_donateAdmin_select_";

    /** The line the guest's dialog shows for a sent request. */
    public static final String SENT_LINE = "Co-op: sent to the host's game, which carries this out once"
            + " for both of you. The result reaches you in a moment.";

    /**
     * Issue #116: the line instead of {@link #SENT_LINE} while the host's game is not reachable (a
     * drop, the reconnect window). The request is held (outbox, then the reliable replay on a resume).
     */
    public static final String HELD_LINE = "Co-op: the host's game is not connected right now. This"
            + " request waits for the link to come back; check the result once you are reconnected.";

    /** Which line a queued request gets. Pure, for tests. */
    static String queuedLine(boolean hostReachable) {
        return hostReachable ? SENT_LINE : HELD_LINE;
    }

    /** Guest market ids to the host's (hidden bases differ). Set by the campaign replicator. */
    private static volatile UnaryOperator<String> wireIds = UnaryOperator.identity();

    private CoopNexDialogRequests() {
    }

    static void setWireIds(UnaryOperator<String> mapper) {
        wireIds = mapper == null ? UnaryOperator.identity() : mapper;
    }

    /** This game's market id as the host's game knows it. */
    static String wireId(String marketId) {
        return marketId == null ? "" : wireIds.apply(marketId);
    }

    /** {@code CoopNexAction startsWith <prefix>}: whether the chosen option starts with it. */
    public static boolean optionStartsWith(Map<String, MemoryAPI> memoryMap, String prefix) {
        String option = option(memoryMap);
        return option != null && prefix != null && !prefix.isEmpty() && option.startsWith(prefix);
    }

    /** {@code CoopNexAction confirm <optionId> "<text>"}: a yes/no confirmation on an option. */
    public static void confirm(InteractionDialogAPI dialog, String optionId, String text) {
        OptionPanelAPI options = dialog == null ? null : dialog.getOptionPanel();
        if (options != null && optionId != null && options.hasOption(optionId)) {
            options.addOptionConfirmation(optionId, text, "Yes", "No");
        }
    }

    /**
     * {@code CoopNexAction <action>}: queue the guest's request. Returns false (and queues nothing)
     * when the dialog does not hold what the request needs.
     */
    public static boolean request(String action, InteractionDialogAPI dialog, Map<String, MemoryAPI> memoryMap) {
        if (dialog == null || !ACTIONS.contains(action)) {
            CoopLog.warn(CoopNexDialogRequests.class, "Coop guest: no dialog request for " + action);
            return false;
        }
        if (TASKGROUP_CREATE.equals(action)) {
            try {
                return CoopNexTaskGroupsLive.guestCreate(dialog, memoryMap);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopNexDialogRequests.class, "Coop guest could not send the task group", ex);
                CoopNexTaskGroupsLive.say(dialog.getTextPanel(), "Co-op could not send this task group; the game"
                        + " log has the details.", false);
                return false;
            }
        }
        Map<String, String> fields = new LinkedHashMap<>();
        String problem;
        try {
            problem = fill(action, dialog, memoryMap, fields);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexDialogRequests.class, "Coop guest could not read the dialog for " + action, ex);
            problem = "Co-op could not read this choice; nothing was sent. The game log has the details.";
        }
        TextPanelAPI text = dialog.getTextPanel();
        if (problem != null) {
            if (!problem.isEmpty() && text != null) {
                para(text, problem, Misc.getNegativeHighlightColor());
            }
            return false;
        }
        CoopNexActions.queue(action, fields);
        if (text != null && !RUN_ON_BOTH.contains(action)) {
            para(text, queuedLine(coop.ui.CoopLinkScreens.partnerLive()), Misc.getHighlightColor());
        }
        return true;
    }

    private static void para(TextPanelAPI text, String line, java.awt.Color color) {
        text.setFontSmallInsignia();
        text.addPara(line, color);
        text.setFontInsignia();
    }

    /** Fills the request's fields. Returns null when it may be sent, else the line to show ("" for none). */
    static String fill(String action, InteractionDialogAPI dialog, Map<String, MemoryAPI> memoryMap,
                       Map<String, String> fields) {
        SectorEntityToken target = dialog.getInteractionTarget();
        MarketAPI market = target == null ? null : target.getMarket();
        String option = option(memoryMap);
        switch (action) {
            case ALLIANCE_JOIN, ALLIANCE_INVITE, ALLIANCE_FORM, ALLIANCE_MERGE, ALLIANCE_MERGE_REVERSE,
                    ALLIANCE_LEAVE -> {
                fields.put(F_FACTION, target == null || target.getFaction() == null ? "" : target.getFaction().getId());
                putMarket(fields, market);
            }
            case COLONY_TRANSFER -> {
                if (option == null || !option.startsWith(TRANSFER_PREFIX)) {
                    return "Co-op could not tell which faction to hand this to; nothing was sent.";
                }
                fields.put(F_FACTION, option.substring(TRANSFER_PREFIX.length()));
                fields.put(F_ENTITY, target == null ? "" : target.getId());
                putMarket(fields, market);
            }
            case COLONY_TRANSFER_AND_GOVERN -> {
                fields.put(F_ENTITY, target == null ? "" : target.getId());
                putMarket(fields, market);
            }
            case AUTONOMY_SUSPEND -> {
                MarketAPI chosen = market;
                if (option != null && option.startsWith(SUSPEND_REMOTE_PREFIX)) {
                    chosen = CoopNexHostLive.market(option.substring(SUSPEND_REMOTE_PREFIX.length()));
                }
                putMarket(fields, chosen);
            }
            case ADMIN_DONATE -> {
                PersonAPI admin = donatedAdmin(option);
                if (admin == null) {
                    return "";
                }
                fields.put(F_ADMIN, admin.getId());
                fields.put(F_ADMIN_NAME, admin.getNameString());
                putMarket(fields, market);
            }
            case STABILIZE -> {
                // Runs after Nexerelin's own delivery: send only if it delivered (it sets the cooldown).
                if (market == null || !market.getMemoryWithoutUpdate().contains("$nex_stabilizePackage_cooldown")) {
                    return "";
                }
                putMarket(fields, market);
            }
            case FLEET_REQUEST -> {
                return fillFleetRequest(memoryMap, fields);
            }
            case COMMISSION_ACCEPT -> {
                PersonAPI person = target == null ? null : target.getActivePerson();
                if (person == null || person.getFaction() == null) {
                    return "Co-op could not tell which faction offers this commission; nothing was sent.";
                }
                fields.put(F_FACTION, person.getFaction().getId());
            }
            case COMMISSION_RESIGN -> {
                // Nothing to name: there is one commission.
            }
            default -> putMarket(fields, market);
        }
        if (needsMarket(action) && fields.getOrDefault(F_MARKET, "").isEmpty()) {
            return "Co-op could not tell which market this is for; nothing was sent.";
        }
        return null;
    }

    private static boolean needsMarket(String action) {
        return !action.startsWith("alliance.") && !action.startsWith("commission.") && !FLEET_REQUEST.equals(action);
    }

    private static String fillFleetRequest(Map<String, MemoryAPI> memoryMap, Map<String, String> fields) {
        MemoryAPI local = memoryMap == null ? null : memoryMap.get(MemKeys.LOCAL);
        if (local == null) {
            return "Co-op could not read the fleet request; nothing was sent.";
        }
        Object type = local.get("$nex_fleetRequest_type");
        String source = local.getString("$nex_fleetRequest_source");
        Object targetValue = local.get("$nex_fleetRequest_target");
        String target = targetValue instanceof MarketAPI m ? m.getId() : targetValue instanceof String s ? s : null;
        if (type == null || source == null || source.isEmpty() || target == null || target.isEmpty()) {
            return "Pick a source and a target first.";
        }
        int cost = number(local.get("$nex_fleetRequest_cost"));
        float credits = Global.getSector().getPlayerFleet().getCargo().getCredits().get();
        if (cost > credits && !Global.getSettings().isDevMode()) {
            return "Not enough credits for this fleet.";
        }
        fields.put(F_TYPE, type instanceof Enum<?> e ? e.name() : type.toString());
        fields.put(F_FACTION, local.contains("$nex_fleetRequest_faction")
                ? local.getString("$nex_fleetRequest_faction") : "player");
        fields.put(F_SOURCE, wireIds.apply(source));
        fields.put(F_TARGET, wireIds.apply(target));
        fields.put(F_FP, Integer.toString(number(local.get("$nex_fleetRequest_fp"))));
        fields.put(F_MARINES, Integer.toString(number(local.get("$nex_fleetRequest_marines"))));
        fields.put(F_COST, Integer.toString(cost));
        return null;
    }

    /** The administrator behind {@code nex_donateAdmin_select_<index>} (Nex_DonateAdmin transfer). */
    private static PersonAPI donatedAdmin(String option) {
        if (option == null || !option.startsWith(DONATE_ADMIN_PREFIX)) {
            return null;
        }
        try {
            int index = Integer.parseInt(option.substring(DONATE_ADMIN_PREFIX.length()));
            List<AdminData> admins = Global.getSector().getCharacterData().getAdmins();
            return index >= 0 && index < admins.size() ? admins.get(index).getPerson() : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static void putMarket(Map<String, String> fields, MarketAPI market) {
        fields.put(F_MARKET, market == null || market.getId() == null ? "" : wireIds.apply(market.getId()));
    }

    private static int number(Object value) {
        return value instanceof Number n ? Math.round(n.floatValue()) : 0;
    }

    private static String option(Map<String, MemoryAPI> memoryMap) {
        MemoryAPI local = memoryMap == null ? null : memoryMap.get(MemKeys.LOCAL);
        Object option = local == null ? null : local.get("$option");
        return option == null ? null : option.toString();
    }
}
