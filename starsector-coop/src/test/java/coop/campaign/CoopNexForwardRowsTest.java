package coop.campaign;

import coop.compat.nex.CoopNexActions;
import coop.compat.nex.CoopNexDialogRequests;
import coop.net.CoopMessages;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The guest-only rows that send a Nexerelin choice (and a commission) to the host's game, section
 * (6) of the mod's {@code data/campaign/rules.csv}. A row that fired on the host, or that named an
 * action the host does not know, would run an action twice or not at all; a row that lost its
 * score would lose to Nexerelin's own row and run the action on the guest's game alone.
 */
class CoopNexForwardRowsTest {

    private static final String GUEST = "$global.coopIsGuest";
    private static final String FORWARD = "$global.coopNexForward";

    /**
     * The final choice in each Nexerelin (0.12.3) and vanilla flow, as Nexerelin's rows match it, to
     * the action co-op sends for it. Prefixed ids are Nexerelin's paginated choices.
     */
    private static final Map<String, String> CHOICES = new LinkedHashMap<>();

    static {
        CHOICES.put("$option == exerelinJoinAlliance", CoopNexActions.ALLIANCE_JOIN);
        CHOICES.put("$option == exerelinInviteToAlliance", CoopNexActions.ALLIANCE_INVITE);
        CHOICES.put("$option == exerelinMergeAlliance", CoopNexActions.ALLIANCE_MERGE);
        CHOICES.put("$option == exerelinMergeAllianceReverse", CoopNexActions.ALLIANCE_MERGE_REVERSE);
        CHOICES.put("$option == exerelinFormAlliance", CoopNexActions.ALLIANCE_FORM);
        CHOICES.put("$option == exerelinLeaveAlliance", CoopNexActions.ALLIANCE_LEAVE);
        CHOICES.put("$option == nex_buyColony_confirm", CoopNexActions.COLONY_BUY);
        CHOICES.put("$option == nex_cedeColony_confirm", CoopNexActions.COLONY_CEDE);
        CHOICES.put("CoopNexAction startsWith " + CoopNexDialogRequests.TRANSFER_PREFIX, CoopNexActions.COLONY_TRANSFER);
        CHOICES.put("$option == nex_transferMarketAndGovern", CoopNexActions.COLONY_TRANSFER_AND_GOVERN);
        CHOICES.put("$option == nex_grantAutonomy_confirm", CoopNexActions.AUTONOMY_GRANT);
        CHOICES.put("$option == nex_revokeAutonomy_confirm", CoopNexActions.AUTONOMY_REVOKE);
        CHOICES.put("$option == nex_suspendAutonomy", CoopNexActions.AUTONOMY_SUSPEND);
        CHOICES.put("CoopNexAction startsWith " + CoopNexDialogRequests.SUSPEND_REMOTE_PREFIX,
                CoopNexActions.AUTONOMY_SUSPEND);
        CHOICES.put("CoopNexAction startsWith " + CoopNexDialogRequests.DONATE_ADMIN_PREFIX, CoopNexActions.ADMIN_DONATE);
        CHOICES.put("$option == nex_stabilizePackage_proceed", CoopNexActions.STABILIZE);
        CHOICES.put("$option == nex_fleetRequest_proceed", CoopNexActions.FLEET_REQUEST);
        CHOICES.put("$option == nex_configSF_createFinish", CoopNexActions.TASKGROUP_CREATE);
        CHOICES.put("$option == cmsn_accept", CoopNexActions.COMMISSION_ACCEPT);
        CHOICES.put("$option == cmsn_resignCommission", CoopNexActions.COMMISSION_RESIGN);
    }

    private static List<List<String>> forwardRows() throws IOException {
        List<List<String>> out = new ArrayList<>();
        for (List<String> row : CoopRulesFileTest.rows()) {
            if (row.get(0).startsWith("coopNex") && "DialogOptionSelected".equals(row.get(1))) {
                out.add(row);
            }
        }
        return out;
    }

    private static List<String> lines(String cell) {
        return cell.lines().map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    @Test
    void everyChoiceHasExactlyOneRowSendingTheRightAction() throws IOException {
        Map<String, String> found = new LinkedHashMap<>();
        for (List<String> row : forwardRows()) {
            List<String> conditions = lines(row.get(2));
            String choice = conditions.get(conditions.size() - 1);
            String action = null;
            for (String line : lines(row.get(3))) {
                if (line.startsWith("CoopNexAction ") && !line.startsWith("CoopNexAction nex ")) {
                    action = line.substring("CoopNexAction ".length());
                }
            }
            assertFalse(found.containsKey(choice), "two rows for " + choice);
            found.put(choice, action);
        }
        assertEquals(CHOICES, found);
    }

    @Test
    void everyRowIsGuestOnlyAndOutscoresNexerelinsOwn() throws IOException {
        for (List<String> row : forwardRows()) {
            List<String> conditions = lines(row.get(2));
            // The guest flag first, so the host stops at it and never calls the command.
            assertEquals(GUEST, conditions.get(0), row.get(0));
            assertEquals(FORWARD + " score:100", conditions.get(1), row.get(0));
            for (String condition : conditions) {
                assertFalse(condition.contains("Nex_"), row.get(0)
                        + ": a Nexerelin condition would fail to load without Nexerelin");
            }
        }
    }

    @Test
    void everyActionTheRowsSendIsOneTheHostKnows() throws IOException {
        Set<String> sent = new LinkedHashSet<>();
        for (List<String> row : forwardRows()) {
            for (String line : lines(row.get(3))) {
                if (line.startsWith("CoopNexAction ") && !line.startsWith("CoopNexAction nex ")) {
                    sent.add(line.substring("CoopNexAction ".length()));
                }
            }
        }
        assertTrue(CoopNexActions.ACTIONS.containsAll(sent), sent.toString());
        Set<String> notFromRows = new LinkedHashSet<>(CoopNexActions.ACTIONS);
        notFromRows.removeAll(sent);
        for (String action : notFromRows) {
            // Agent results come from CoopNexAgentWatcher; task group orders from the guest's
            // stand-in intel (CoopNexTaskGroupIntel), not from a Nexerelin dialog.
            assertTrue(action.startsWith("agent.") || action.equals(CoopNexActions.TASKGROUP_ORDER)
                    || action.equals(CoopNexActions.TASKGROUP_DISBAND), action + " has no row");
        }
    }

    @Test
    void theRowsThatAlsoRunOnTheGuestRunNexerelinsCommandFirst() throws IOException {
        // The host applies only the market part of these, so the guest's own game must run them.
        Map<String, String> firstLine = new LinkedHashMap<>();
        for (List<String> row : forwardRows()) {
            firstLine.put(row.get(0), lines(row.get(3)).get(0));
        }
        assertEquals("CoopNexAction nex Nex_StabilizePackage proceed", firstLine.get("coopNexStabilize"));
        assertEquals("CoopNexAction nex Nex_GrantAutonomy suspend", firstLine.get("coopNexSuspendAutonomy"));
        // These two read the option before Nexerelin's command changes what it points at.
        assertEquals("CoopNexAction admin.donate", firstLine.get("coopNexDonateAdmin"));
        assertEquals("CoopNexAction autonomy.suspend", firstLine.get("coopNexSuspendAutonomyRemote"));
        assertTrue(CoopNexActions.RUN_ON_BOTH.contains(CoopNexActions.ADMIN_DONATE));
    }

    @Test
    void noRowRunsABareNexerelinCommand() throws IOException {
        // The game resolves every command in rules.csv at launch; a bare Nex_ command crashes it
        // without Nexerelin ("Command [Nex_GrantAutonomy] not found in packages").
        for (List<String> row : CoopRulesFileTest.rows()) {
            if (row.size() < 4 || row.get(0).startsWith("#")) {
                continue;
            }
            for (String line : lines(row.get(3))) {
                assertFalse(line.startsWith("Nex_"), row.get(0) + ": " + line);
            }
        }
    }

    @Test
    void withoutNexerelinTheNexCommandIsNotFound() {
        assertNull(com.fs.starfarer.api.impl.campaign.rulecmd.CoopNexAction.newNexCommand("Nex_GrantAutonomy"));
    }

    @Test
    void theFlagIsSpeltTheWayItIsPublished() {
        assertEquals(FORWARD, "$global." + CoopNexDialogRequests.FORWARD_FLAG.substring(1));
    }

    @Test
    void withoutForwardingTheGuestStillLosesTheCommissionOptions() throws IOException {
        List<String> remover = CoopRulesFileTest.rows().stream()
                .filter(r -> "coopGuestNoCommissionOpts".equals(r.get(0))).findFirst().orElseThrow();
        assertTrue(lines(remover.get(2)).contains("!" + FORWARD));

        List<String> confirm = CoopRulesFileTest.rows().stream()
                .filter(r -> "coopNexCommissionResignConfirm".equals(r.get(0))).findFirst().orElseThrow();
        assertEquals("PopulateOptions", confirm.get(1));
        assertEquals(List.of("$isPerson", GUEST, FORWARD), lines(confirm.get(2)));
        assertTrue(confirm.get(3).startsWith("CoopNexAction confirm cmsn_resignCommission \""));
    }

    @Test
    void theRulesCommandIsWhereTheEngineLooksForIt() throws ClassNotFoundException {
        Class<?> command = Class.forName("com.fs.starfarer.api.impl.campaign.rulecmd.CoopNexAction");
        assertTrue(com.fs.starfarer.api.impl.campaign.rulecmd.BaseCommandPlugin.class.isAssignableFrom(command));
    }

    @Test
    void theRecordRidesColonyManagementUnderItsOwnField() {
        String record = "req|g-1|alliance.join\nfaction|hegemony \"quoted\" \\ back";

        CoopMessages.Message message = CoopMessages.nexAction("s1", 4L, 0L, record);

        assertEquals(CoopMessages.Type.COLONY_MGMT, message.type());
        assertEquals("nex", CoopMessages.NEX_ACTION_FIELD);
        assertEquals(record, CoopMessages.optionalPayloadString(message, CoopMessages.NEX_ACTION_FIELD, null));
        assertNull(CoopMessages.optionalPayloadString(message, CoopMessages.FACTION_SHARE_FIELD, null));
        assertNull(CoopMessages.optionalPayloadString(message, "mgmt", null), "never read as a colony edit");
    }
}
