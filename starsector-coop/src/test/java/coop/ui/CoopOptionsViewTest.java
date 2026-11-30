package coop.ui;

import coop.config.CoopOptionsRegistry;
import coop.net.CoopConnectionRole;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Phase 28 milestone 3: the page's whole decision surface, with no engine anywhere near it. */
class CoopOptionsViewTest {

    private static final String PAUSE = CoopOptionsRegistry.PAUSE_PARTNER_MENUS;

    /** Reader over plain maps: policy values, pending flags, the local stack, and -D. */
    private static final class FakeReader implements CoopOptionsView.Reader {
        private final Map<String, String> policy = new HashMap<>();
        private final Map<String, String> local = new HashMap<>();
        private final Set<String> pending = new HashSet<>();
        private final Set<String> commandLine = new HashSet<>();
        private final Set<String> userFile = new HashSet<>();
        private boolean policyInstalled = true;

        @Override
        public String policyValue(String key) {
            if (!policyInstalled) {
                return null;
            }
            String value = policy.get(key);
            return value == null ? CoopOptionsRegistry.require(key).defaultValue() : value;
        }

        @Override
        public boolean policyPending(String key) {
            return pending.contains(key);
        }

        @Override
        public String localValue(String key) {
            String value = local.get(key);
            return value == null ? CoopOptionsRegistry.require(key).defaultValue() : value;
        }

        @Override
        public boolean commandLine(String key) {
            return commandLine.contains(key);
        }

        @Override
        public boolean userFile(String key) {
            return userFile.contains(key);
        }
    }

    private static CoopOptionsView.Row row(CoopOptionsView view, String key) {
        for (CoopOptionsView.Section section : view.sections()) {
            for (CoopOptionsView.Row row : section.rows()) {
                if (row.key().equals(key)) {
                    return row;
                }
            }
        }
        return null;
    }

    // ---- Archon mode -------------------------------------------------------------------------------

    @Test
    void archonModeAndEachRuleUnderItHaveTheirOwnSectionAndSwitch() {
        FakeReader reader = new FakeReader();
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, true, reader);
        CoopOptionsView.Section archon = view.sections().get(1);
        assertEquals(CoopOptionsView.SECTION_ARCHON, archon.title());
        assertEquals(CoopOptionsView.ARCHON_SECTION_ORDER,
                archon.rows().stream().map(CoopOptionsView.Row::key).toList(),
                "the one switch first, then a switch per rule below it");
        for (CoopOptionsView.Row row : view.sections().get(0).rows()) {
            assertFalse(CoopOptionsView.ARCHON_SECTION_ORDER.contains(row.key()), row.key() + " is listed once");
        }
        for (String key : coop.config.CoopArchonMode.COVERED) {
            CoopOptionsView.Row row = row(view, key);
            assertEquals("on", row.valueText(), key + " is on by default");
            assertEquals(CoopOptionsView.Control.TOGGLE, row.control(), key);
            assertTrue(row.editable(), key + " can be turned off alone while Archon mode is on");
        }
        assertEquals("CO_ADMIRALS", row(view, CoopOptionsRegistry.JOINT_MODE).valueText());
        assertEquals("off", row(view, CoopOptionsRegistry.JOINT_COMMAND).valueText(), "experimental, never covered");

        reader.policy.put(CoopOptionsRegistry.SHARED_XP, "false");
        assertEquals("off", row(CoopOptionsView.of(CoopConnectionRole.HOST, true, reader),
                CoopOptionsRegistry.SHARED_XP).valueText());
    }

    @Test
    void withArchonModeOffARuleThatIsSwitchedOnSaysItWaits() {
        FakeReader reader = new FakeReader();
        reader.policy.put(CoopOptionsRegistry.ARCHON_MODE, "false");
        reader.policy.put(CoopOptionsRegistry.GUEST_QUESTS, "false");
        CoopOptionsView off = CoopOptionsView.of(CoopConnectionRole.HOST, true, reader);
        assertEquals("on" + CoopOptionsView.WAITS_FOR_ARCHON, row(off, CoopOptionsRegistry.SHARED_TREASURY).valueText());
        assertEquals("true", row(off, CoopOptionsRegistry.SHARED_TREASURY).rawValue(), "the toggle flips its own switch");
        assertEquals("off", row(off, CoopOptionsRegistry.GUEST_QUESTS).valueText());
        assertEquals("CO_ADMIRALS" + CoopOptionsView.WAITS_FOR_ARCHON,
                row(off, CoopOptionsRegistry.JOINT_MODE).valueText());
        assertEquals("off", row(off, CoopOptionsRegistry.ARCHON_MODE).valueText());
        assertEquals("off", row(off, CoopOptionsRegistry.JOINT_COMMAND).valueText());
    }

    // ---- Issue #146: the pause section ------------------------------------------------------------

    @Test
    void thePauseSwitchesHaveTheirOwnSectionWithTheMasterFirst() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, true, new FakeReader());
        CoopOptionsView.Section pause = null;
        for (CoopOptionsView.Section section : view.sections()) {
            if (section.title().equals(CoopOptionsView.SECTION_PAUSE)) {
                pause = section;
            } else {
                for (CoopOptionsView.Row row : section.rows()) {
                    assertFalse(CoopOptionsView.PAUSE_SECTION_ORDER.contains(row.key()), row.key() + " is listed once");
                }
            }
        }
        assertTrue(pause != null, "the pause section is on the page");
        assertEquals(CoopOptionsView.PAUSE_SECTION_ORDER,
                pause.rows().stream().map(CoopOptionsView.Row::key).toList());
        assertEquals("on", row(view, CoopOptionsRegistry.PAUSE_PARTNER_MENUS).valueText());
        assertEquals("off", row(view, CoopOptionsRegistry.PAUSE_PERSONAL_SCREENS).valueText());
        assertEquals("off", row(view, CoopOptionsRegistry.PAUSE_QUICK_ACTIONS).valueText());
        assertEquals("on", row(view, CoopOptionsRegistry.PAUSE_ENTITY_DIALOGS).valueText());
        for (String key : CoopOptionsView.PAUSE_SECTION_ORDER) {
            assertTrue(row(view, key).editable(), key);
            assertEquals(CoopOptionsView.Control.TOGGLE, row(view, key).control(), key);
        }
    }

    @Test
    void theGuestSeesThePauseSectionReadOnly() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.GUEST, true, new FakeReader());
        for (String key : CoopOptionsView.PAUSE_SECTION_ORDER) {
            assertFalse(row(view, key).editable(), key);
            assertEquals(CoopOptionsView.TAG_HOST_SETTING, row(view, key).sourceTag(), key);
        }
    }

    @Test
    void withTheMasterOffASwitchThatIsOnSaysItIsNotInForce() {
        FakeReader reader = new FakeReader();
        reader.policy.put(CoopOptionsRegistry.PAUSE_PARTNER_MENUS, "false");
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, true, reader);
        assertEquals("on" + CoopOptionsView.WAITS_FOR_PAUSE_MASTER,
                row(view, CoopOptionsRegistry.PAUSE_ENTITY_DIALOGS).valueText());
        assertEquals("true", row(view, CoopOptionsRegistry.PAUSE_ENTITY_DIALOGS).rawValue(),
                "the toggle still flips its own switch");
        assertEquals("off", row(view, CoopOptionsRegistry.PAUSE_PERSONAL_SCREENS).valueText());
        assertEquals("off", row(view, CoopOptionsRegistry.PAUSE_PARTNER_MENUS).valueText());
    }

    @Test
    void theGuestSeesTheArchonSectionReadOnly() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.GUEST, true, new FakeReader());
        for (String key : CoopOptionsView.ARCHON_SECTION_ORDER) {
            assertFalse(row(view, key).editable(), key);
            assertEquals(CoopOptionsView.TAG_HOST_SETTING, row(view, key).sourceTag(), key);
        }
    }

    // ---- rows per role ---------------------------------------------------------------------------

    @Test
    void everyFileBackedKeyGetsARowAndNoCommandLineOnlyKeyDoes() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, true, new FakeReader());

        for (CoopOptionsRegistry.Option option : CoopOptionsRegistry.options()) {
            CoopOptionsView.Row row = row(view, option.key());
            if (option.dOnly()) {
                assertNull(row, option.key() + " is -D only and must not be offered as a setting");
            } else {
                assertNotNull(row, option.key() + " has no row");
            }
        }
    }

    @Test
    void theHostEditsPolicyAndTheGuestReadsIt() {
        CoopOptionsView hostView = CoopOptionsView.of(CoopConnectionRole.HOST, true, new FakeReader());
        CoopOptionsView guestView = CoopOptionsView.of(CoopConnectionRole.GUEST, true, new FakeReader());

        CoopOptionsView.Row hostRow = row(hostView, PAUSE);
        assertTrue(hostRow.editable());
        assertEquals(CoopOptionsView.Control.TOGGLE, hostRow.control());
        assertEquals(CoopOptionsView.TAG_CAMPAIGN, hostRow.sourceTag());

        CoopOptionsView.Row guestRow = row(guestView, PAUSE);
        assertFalse(guestRow.editable(), "the button is absent, not an error");
        assertEquals(CoopOptionsView.Control.NONE, guestRow.control());
        assertEquals(CoopOptionsView.TAG_HOST_SETTING, guestRow.sourceTag());
    }

    @Test
    void aClientThatHasNotStartedHostingStillOwnsItsOwnCampaignsRules() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.NONE, false, new FakeReader());

        assertTrue(row(view, PAUSE).editable(),
                "setting the rules before opening the session is the normal path");
    }

    @Test
    void aGuestStillEditsItsOwnLocalPreferences() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.GUEST, true, new FakeReader());

        assertTrue(row(view, CoopOptionsRegistry.HUD_CORNER).editable());
        assertEquals(CoopOptionsView.Control.CYCLE, row(view, CoopOptionsRegistry.HUD_CORNER).control());
    }

    @Test
    void launchRowsAreEditableOnlyWhileNoSessionIsRunning() {
        FakeReader reader = new FakeReader();

        assertFalse(row(CoopOptionsView.of(CoopConnectionRole.HOST, true, reader),
                CoopOptionsRegistry.PORT_MAPPING).editable());
        assertEquals(CoopOptionsView.NOTE_NEXT_LAUNCH,
                row(CoopOptionsView.of(CoopConnectionRole.HOST, true, reader),
                        CoopOptionsRegistry.PORT_MAPPING).note());
        assertTrue(row(CoopOptionsView.of(CoopConnectionRole.NONE, false, reader),
                CoopOptionsRegistry.PORT_MAPPING).editable());
    }

    @Test
    void aCommandLineValueIsReadOnlyWhereItIsTheValueInForce() {
        FakeReader reader = new FakeReader();
        reader.policyInstalled = false;
        reader.commandLine.add(PAUSE);
        reader.commandLine.add(CoopOptionsRegistry.HUD_CORNER);

        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, false, reader);

        assertEquals(CoopOptionsView.TAG_COMMAND_LINE, row(view, PAUSE).sourceTag());
        assertFalse(row(view, PAUSE).editable());
        assertEquals(CoopOptionsView.TAG_COMMAND_LINE, row(view, CoopOptionsRegistry.HUD_CORNER).sourceTag());
        assertFalse(row(view, CoopOptionsRegistry.HUD_CORNER).editable());
    }

    /**
     * The -D is consulted once, when the campaign is seeded; from then on the campaign's own value
     * wins. Tagging the row "(command line)" named a source that did not supply the number on screen,
     * and locking it left the host unable to change a rule it owns.
     */
    @Test
    void aSeededPolicyRowIgnoresACommandLineThatNoLongerRulesIt() {
        FakeReader reader = new FakeReader();
        reader.policy.put(PAUSE, "true");
        reader.local.put(PAUSE, "false");
        reader.commandLine.add(PAUSE);
        reader.commandLine.add(CoopOptionsRegistry.HUD_CORNER);

        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, false, reader);

        assertEquals("true", row(view, PAUSE).rawValue(), "the campaign's value is the one in force");
        assertEquals(CoopOptionsView.TAG_CAMPAIGN, row(view, PAUSE).sourceTag());
        assertTrue(row(view, PAUSE).editable(), "the host owns its campaign's rules");
        // Client tier is unchanged: there the command line really is the top of the stack.
        assertEquals(CoopOptionsView.TAG_COMMAND_LINE, row(view, CoopOptionsRegistry.HUD_CORNER).sourceTag());
        assertFalse(row(view, CoopOptionsRegistry.HUD_CORNER).editable());
    }

    @Test
    void aLocalOverrideIsTaggedAsTheUsersOwn() {
        FakeReader reader = new FakeReader();
        reader.userFile.add(CoopOptionsRegistry.HUD_CORNER);
        reader.local.put(CoopOptionsRegistry.HUD_CORNER, "BL");

        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.NONE, false, reader);

        assertEquals(CoopOptionsView.TAG_LOCAL, row(view, CoopOptionsRegistry.HUD_CORNER).sourceTag());
        assertEquals("BL", row(view, CoopOptionsRegistry.HUD_CORNER).valueText());
        assertEquals(CoopOptionsView.TAG_DEFAULT,
                row(view, CoopOptionsRegistry.FEED_VERBOSITY).sourceTag());
    }

    // ---- notes -----------------------------------------------------------------------------------

    @Test
    void aPendingPolicyChangeSaysWhenItWillApply() {
        FakeReader reader = new FakeReader();
        reader.policy.put(PAUSE, "false");
        reader.pending.add(PAUSE);

        CoopOptionsView.Row row = row(CoopOptionsView.of(CoopConnectionRole.HOST, true, reader), PAUSE);

        assertTrue(row.pendingNote().startsWith("pending"), row.pendingNote());
        assertTrue(row.pendingNote().contains("next screen open/close"), row.pendingNote());
    }

    @Test
    void inertKeysSayThatNothingReadsThemYet() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, false, new FakeReader());

        for (String key : CoopOptionsView.INERT_KEYS) {
            CoopOptionsView.Row row = row(view, key);
            assertTrue(row.note().startsWith("no effect in this build"), key + ": " + row.note());
        }
        assertEquals("", row(view, PAUSE).note(), "the one wired policy key has no caveat");
    }

    @Test
    void theTwoLaunchReadPolicyKeysSayWhereTheyAreActuallyRead() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, false, new FakeReader());

        for (String key : CoopOptionsView.LAUNCH_READ_POLICY_KEYS) {
            assertTrue(row(view, key).note().contains("at launch"), key);
        }
    }

    @Test
    void freeTextRowsPointAtTheSettingsFileInsteadOfPretendingToBeEditable() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.NONE, false, new FakeReader());

        CoopOptionsView.Row name = row(view, CoopOptionsRegistry.PLAYER_NAME);
        assertEquals(CoopOptionsView.Control.NONE, name.control());
        assertEquals(CoopOptionsView.NOTE_FILE_ONLY, name.note());
    }

    @Test
    void thePasswordIsNeverPrintedAndCanOnlyBeCleared() {
        FakeReader reader = new FakeReader();
        reader.local.put(CoopOptionsRegistry.PASSWORD, "hunter2");

        CoopOptionsView.Row row = row(CoopOptionsView.of(CoopConnectionRole.NONE, false, reader),
                CoopOptionsRegistry.PASSWORD);

        assertEquals("set", row.valueText());
        assertFalse(row.valueText().contains("hunter2"));
        assertEquals(CoopOptionsView.Control.CLEAR, row.control());
    }

    @Test
    void maxGuestsHasNoStepperBecauseItsBoundsLeaveNothingToChoose() {
        CoopOptionsView.Row row = row(CoopOptionsView.of(CoopConnectionRole.HOST, false,
                new FakeReader()), CoopOptionsRegistry.MAX_GUESTS);

        assertEquals(CoopOptionsView.Control.NONE, row.control());
    }

    // ---- button maths ----------------------------------------------------------------------------

    @Test
    void toggleCycleAndStepperProduceTheExpectedNextValue() {
        assertEquals("false", CoopOptionsView.nextValue(PAUSE, "true", 1));
        assertEquals("true", CoopOptionsView.nextValue(PAUSE, "false", 1));

        assertEquals("TL", CoopOptionsView.nextValue(CoopOptionsRegistry.HUD_CORNER, "TR", 1));
        assertEquals("BL", CoopOptionsView.nextValue(CoopOptionsRegistry.HUD_CORNER, "TR", -1));

        assertEquals("75", CoopOptionsView.nextValue(
                CoopOptionsRegistry.RECONNECT_GRACE_SECONDS, "60", 1));
        assertEquals("45", CoopOptionsView.nextValue(
                CoopOptionsRegistry.RECONNECT_GRACE_SECONDS, "60", -1));
    }

    @Test
    void theStepperStopsAtTheRegistryBounds() {
        assertNull(CoopOptionsView.nextValue(CoopOptionsRegistry.RECONNECT_GRACE_SECONDS, "0", -1));
        assertNull(CoopOptionsView.nextValue(CoopOptionsRegistry.RECONNECT_GRACE_SECONDS, "3600", 1));
        assertEquals("3600", CoopOptionsView.nextValue(
                CoopOptionsRegistry.RECONNECT_GRACE_SECONDS, "3590", 1));
    }

    @Test
    void theSafetySaveStepsInFiveMinutesDownToOffAndReadsInMinutes() {
        String key = CoopOptionsRegistry.SAFETY_SAVE_MINUTES;
        assertEquals("15", CoopOptionsView.nextValue(key, "10", 1));
        assertEquals("0", CoopOptionsView.nextValue(key, "5", -1));
        assertNull(CoopOptionsView.nextValue(key, "0", -1));
        assertNull(CoopOptionsView.nextValue(key, "60", 1));
        CoopOptionsRegistry.Option option = CoopOptionsRegistry.require(key);
        assertEquals("10 min", CoopOptionsView.valueText(option, "10"));
        assertEquals("off", CoopOptionsView.valueText(option, "0"));
    }

    @Test
    void aSingleValueEnumHasNothingToCycleTo() {
        assertNull(CoopOptionsView.nextValue(CoopOptionsRegistry.LOOT_SPLIT, "equal", 1));
    }

    // ---- confirmation ----------------------------------------------------------------------------

    @Test
    void exactlyTwoKeysAskForConfirmationAndEachNamesTheTradeOff() {
        assertEquals(Set.of(CoopOptionsRegistry.PAUSE_PARTNER_MENUS, CoopOptionsRegistry.PASSWORD),
                CoopOptionsView.CONFIRM_REQUIRED);

        assertTrue(CoopOptionsView.confirmPrompt(PAUSE, "true")
                .contains("Market dialogs and battles still pause"));
        assertTrue(CoopOptionsView.confirmPrompt(CoopOptionsRegistry.PASSWORD, "x")
                .contains("Anyone who can reach your host port"));
        assertEquals("", CoopOptionsView.confirmPrompt(CoopOptionsRegistry.HUD_CORNER, "TR"));
    }

    // ---- review item 6: the two launch-read policy keys are display-only -------------------------

    @Test
    void theLaunchReadPolicyKeysHaveNoControlAndNoConfirm() {
        CoopOptionsView view = CoopOptionsView.of(CoopConnectionRole.HOST, false, new FakeReader());

        for (String key : CoopOptionsView.LAUNCH_READ_POLICY_KEYS) {
            CoopOptionsView.Row row = row(view, key);
            assertEquals(CoopOptionsView.Control.NONE, row.control(),
                    key + " renders read-only: nothing reads the synced value");
            assertFalse(row.editable(), key);
            assertFalse(CoopOptionsView.CONFIRM_REQUIRED.contains(key),
                    key + " has no control left to confirm");
            assertTrue(row.note().contains("at launch"), key + ": " + row.note());
        }
    }

    // ---- review item 4: what Reset actually touches -----------------------------------------------

    @Test
    void resetSweepsTheClientPreferencesAndLeavesTheConnectionSettingsAlone() {
        Set<String> keys = new HashSet<>(CoopOptionsView.resetKeys());

        assertEquals(Set.of(CoopOptionsRegistry.HUD_DISABLE, CoopOptionsRegistry.HUD_CORNER,
                CoopOptionsRegistry.FEED_VERBOSITY, CoopOptionsRegistry.PARTNER_COLOR,
                CoopOptionsRegistry.MARK_KEY,
                // Archon track: per-player preferences like the HUD rows.
                CoopOptionsRegistry.FOLLOW_DISTANCE, CoopOptionsRegistry.PARTNER_HUD_LINE,
                CoopOptionsRegistry.PARTNER_ARROW, CoopOptionsRegistry.PARTNER_INTEL,
                CoopOptionsRegistry.PARTNER_NOTICES, CoopOptionsRegistry.LISTEN_KEY,
                CoopOptionsRegistry.WALLET_FEED_THRESHOLD), keys);
        for (CoopOptionsRegistry.Option option
                : CoopOptionsRegistry.byTier(CoopOptionsRegistry.Tier.LAUNCH)) {
            assertFalse(keys.contains(option.key()),
                    option.key() + " is how this install reaches its partner and must survive a reset");
        }
    }

    @Test
    void theResetPromptNamesWhatMovesAndWhatDoesNot() {
        String guest = CoopOptionsView.resetPrompt(true);
        String host = CoopOptionsView.resetPrompt(false);

        for (String prompt : new String[]{guest, host}) {
            assertTrue(prompt.contains("link hud corner"), prompt);
            assertTrue(prompt.contains("session password"), prompt);
            assertTrue(prompt.contains("are not touched"), prompt);
        }
        assertTrue(guest.contains("session rules belong to the host"), guest);
        assertTrue(host.contains("session rule in the first section"), host);
    }

    // ---- feed lines ------------------------------------------------------------------------------

    @Test
    void theFeedLineReadsDifferentlyOnEachSide() {
        assertEquals("Co-op: Menus can pause the partner (switches below) set to off.",
                CoopOptionsView.changeLine(PAUSE, "false", true));
        assertEquals("Co-op: the host set Menus can pause the partner (switches below) to off.",
                CoopOptionsView.changeLine(PAUSE, "false", false));
    }

    @Test
    void aResetGetsOneLineWithTheSameWordingOnBothSides() {
        assertEquals("Co-op: the host reset the session rules.", CoopOptionsView.RESET_LINE);
    }

    @Test
    void everyFileBackedKeyHasAPlayerFacingLabel() {
        for (CoopOptionsRegistry.Option option : CoopOptionsRegistry.fileBackedOptions()) {
            assertFalse(CoopOptionsView.label(option.key()).equals(option.key()),
                    option.key() + " has no label");
        }
    }
    // ---- design J8: the shared doctrine, which either player changes -----------------------------

    @Test
    void theSharedDoctrineRowReadsAsASentenceAndPointsAtItsOwnBlock() {
        FakeReader reader = new FakeReader();
        reader.policy.put(CoopOptionsRegistry.JOINT_DOCTRINE,
                new coop.joint.JointDoctrine(0.3f, 0f, "steady", true, true).encode());
        CoopOptionsView.Row host = row(CoopOptionsView.of(CoopConnectionRole.HOST, true, reader),
                CoopOptionsRegistry.JOINT_DOCTRINE);
        CoopOptionsView.Row guest = row(CoopOptionsView.of(CoopConnectionRole.GUEST, true, reader),
                CoopOptionsRegistry.JOINT_DOCTRINE);
        assertEquals("retreat below 30% hull, steady stance, both fleets", host.valueText());
        assertEquals(CoopOptionsView.Control.NONE, host.control(), "the block has the buttons");
        assertEquals(CoopOptionsView.NOTE_DOCTRINE_BLOCK, host.note());
        assertEquals(CoopOptionsView.TAG_SHARED, guest.sourceTag(), "not a host-only setting");
        assertEquals("off", row(CoopOptionsView.of(CoopConnectionRole.HOST, true, new FakeReader()),
                CoopOptionsRegistry.JOINT_DOCTRINE).valueText());
    }

    @Test
    void aDoctrineChangeDoesNotClaimTheHostMadeIt() {
        String line = new coop.joint.JointDoctrine(0.2f, 0f, "", true, true).encode();
        assertEquals("Co-op: the shared doctrine is now retreat below 20% hull, both fleets.",
                CoopOptionsView.changeLine(CoopOptionsRegistry.JOINT_DOCTRINE, line, false));
        assertEquals(CoopOptionsView.changeLine(CoopOptionsRegistry.JOINT_DOCTRINE, line, false),
                CoopOptionsView.changeLine(CoopOptionsRegistry.JOINT_DOCTRINE, line, true));
    }

    @Test
    void theRegistryKeyIsTheOneTheJointModuleReads() {
        assertEquals(coop.joint.JointDoctrine.KEY, CoopOptionsRegistry.JOINT_DOCTRINE);
        assertEquals(CoopOptionsRegistry.Tier.POLICY,
                CoopOptionsRegistry.require(CoopOptionsRegistry.JOINT_DOCTRINE).tier());
    }
}
