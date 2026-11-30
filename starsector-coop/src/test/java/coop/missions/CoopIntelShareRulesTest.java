package coop.missions;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Issue #140, shared intel: which entries are shared, and that each shows once. */
class CoopIntelShareRulesTest {

    private static final String VANILLA = "com.fs.starfarer.api.impl.campaign.intel";

    static CoopMissionRules.IntelFacts facts(String pkg, List<String> chain, List<String> tags) {
        return new CoopMissionRules.IntelFacts(chain, pkg, tags, false, false, "");
    }

    static CoopSharedMission intel(String id, String subject) {
        return new CoopSharedMission(id, "host-1", CoopSharedMission.Kind.INTEL, CoopSharedMission.Stage.ACTIVE,
                VANILLA + ".misc.HypershuntIntel", "", "", "", "Coronal hypershunt", "", "", false, "tia_shunt", "",
                -1, -1, 0, List.of("Exploration"), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                5L, subject);
    }

    @Test
    void reportsEventsAndDiscoveriesAreSharedFromEitherSide() {
        for (List<String> chain : List.of(
                List.of("HypershuntIntel", "FleetLogIntel", "BaseIntelPlugin"),
                List.of("SurveyDataForPlanetIntel", "FleetLogIntel", "BaseIntelPlugin"),
                List.of("ProductionReportIntel", "FleetLogIntel", "BaseIntelPlugin"),
                List.of("TriTachyonDeal", "BaseIntelPlugin"),
                List.of("CommSnifferIntel", "BaseIntelPlugin"))) {
            assertEquals(CoopIntelShareRules.Verdict.SHARE,
                    CoopIntelShareRules.classify(facts(VANILLA, chain, List.of("Exploration")), true, false), chain.toString());
            assertEquals(CoopIntelShareRules.Verdict.SHARE,
                    CoopIntelShareRules.classify(facts(VANILLA, chain, List.of("Exploration")), false, false), chain.toString());
        }
    }

    @Test
    void missionsAndBountiesNeverTakeThisPathInAnyStateSoTheirRewardHandlingIsUntouched() {
        // An intel-board job still on offer is not a mission the shared missions carry, and it is
        // not a report either: the mission pool owns it.
        CoopMissionRules.IntelFacts posted = new CoopMissionRules.IntelFacts(
                List.of("SurveyPlanetMissionIntel", "BaseMissionIntel", "BaseIntelPlugin"), VANILLA, List.of("Missions"),
                false, false, "POSTED");
        assertEquals(CoopIntelShareRules.Verdict.MISSION_PATH, CoopIntelShareRules.classify(posted, true, false));
        assertEquals(CoopIntelShareRules.Verdict.MISSION_PATH, CoopIntelShareRules.classify(
                facts(VANILLA, List.of("PersonBountyIntel", "BaseIntelPlugin"), List.of()), true, false));
        assertEquals(CoopIntelShareRules.Verdict.MISSION_PATH, CoopIntelShareRules.classify(
                facts("some.mod", List.of("ModQuest", "BaseIntelPlugin"), List.of("Story")), true, false),
                "a mod's story step is a mission by its tag (#81 owns story outcomes)");
        assertEquals(CoopIntelShareRules.Verdict.MISSION_PATH, CoopIntelShareRules.classify(
                facts("exerelin.campaign.intel", List.of("FactionBountyIntel", "BaseIntelPlugin"), List.of("Bounties")),
                true, false));
    }

    @Test
    void kindsAnotherCoopPathSharesAreLeftToItSoTheyNeverShowTwice() {
        for (String covered : List.of("ContactIntel", "HostileActivityEventIntel", "HyperspaceTopographyEventIntel",
                "PirateBaseIntel", "LuddicPathBaseIntel", "LuddicPathCellsIntel", "FactionHostilityIntel",
                "SupportFleetIntel", "WarningBeaconIntel", "Nex_FactionCommissionIntel")) {
            List<String> chain = covered.endsWith("EventIntel")
                    ? List.of(covered, "BaseEventIntel", "BaseIntelPlugin")
                    : covered.startsWith("Nex_") ? List.of(covered, "FactionCommissionIntel", "BaseIntelPlugin")
                    : List.of(covered, "BaseIntelPlugin");
            CoopIntelShareRules.Verdict verdict = CoopIntelShareRules.classify(facts(VANILLA, chain, List.of()), true, false);
            assertFalse(verdict.shares(), covered);
        }
        assertEquals(CoopIntelShareRules.Verdict.COVERED_ELSEWHERE, CoopIntelShareRules.classify(
                facts(VANILLA, List.of("PunitiveExpeditionIntel", "RaidIntel", "BaseIntelPlugin"), List.of()), true, true),
                "a raid on a player colony is already the guest's expedition warning");
        assertEquals(CoopIntelShareRules.Verdict.SHARE, CoopIntelShareRules.classify(
                facts(VANILLA, List.of("PunitiveExpeditionIntel", "RaidIntel", "BaseIntelPlugin"), List.of()), true, false),
                "a raid on another faction is not");
    }

    @Test
    void theModsOwnEntriesHiddenOnesAndOneInstallsOwnPagesAreNeverShared() {
        assertEquals(CoopIntelShareRules.Verdict.MOD_OWN, CoopIntelShareRules.classify(
                facts("coop.missions", List.of("CoopSharedMissionIntel", "BaseIntelPlugin"), List.of()), true, false),
                "a partner copy is never sent back, so nothing echoes");
        assertEquals(CoopIntelShareRules.Verdict.HIDDEN, CoopIntelShareRules.classify(
                new CoopMissionRules.IntelFacts(List.of("X"), VANILLA, List.of(), true, false, ""), true, false));
        assertEquals(CoopIntelShareRules.Verdict.HIDDEN, CoopIntelShareRules.classify(
                new CoopMissionRules.IntelFacts(List.of("X"), VANILLA, List.of(), false, true, ""), true, false));
        for (String local : List.of("MessageIntel", "CodexUpdateIntel", "SimUpdateIntel", "PromoteOfficerIntel",
                "PersonalConfigIntel", "MilestoneTracker")) {
            assertEquals(CoopIntelShareRules.Verdict.LOCAL_ONLY, CoopIntelShareRules.classify(
                    facts(VANILLA, List.of(local, "BaseIntelPlugin"), List.of()), true, false), local);
        }
    }

    @Test
    void theHostsWorldEventsGoFromTheHostOnly() {
        CoopMissionRules.IntelFacts raid = facts(VANILLA, List.of("GenericRaidFGI", "FleetGroupIntel", "BaseIntelPlugin"),
                List.of());
        assertEquals(CoopIntelShareRules.Verdict.SHARE, CoopIntelShareRules.classify(raid, true, false));
        assertEquals(CoopIntelShareRules.Verdict.HOST_WORLD, CoopIntelShareRules.classify(raid, false, false),
                "the guest's spawners are suppressed: its copy is a diverged leftover");
        CoopMissionRules.IntelFacts invasion = facts("exerelin.campaign.intel.invasion",
                List.of("InvasionIntel", "OffensiveFleetIntel", "BaseIntelPlugin"), List.of());
        assertEquals(CoopIntelShareRules.Verdict.SHARE, CoopIntelShareRules.classify(invasion, true, false));
        assertEquals(CoopIntelShareRules.Verdict.HOST_WORLD, CoopIntelShareRules.classify(invasion, false, false));
        CoopMissionRules.IntelFacts agent = facts("exerelin.campaign.intel.agents", List.of("AgentIntel", "BaseIntelPlugin"),
                List.of());
        assertEquals(CoopIntelShareRules.Verdict.SHARE, CoopIntelShareRules.classify(agent, false, false),
                "the guest's own agents are the guest's to share");
    }

    @Test
    void anEntryThisGameHoldsItselfShowsOnceNotTwice() {
        String subject = CoopIntelShareRules.subjectKey("x.HypershuntIntel", "Coronal hypershunt", "tia_shunt");
        CoopSharedMission theirs = intel("x.HypershuntIntel@5", subject);
        CoopSharedMission other = intel("x.HypershuntIntel@6",
                CoopIntelShareRules.subjectKey("x.HypershuntIntel", "Coronal hypershunt", "other_shunt"));
        assertEquals(List.of(other), CoopIntelShareRules.visibleHere(List.of(theirs, other), Set.of(subject)));
        assertEquals(List.of(theirs, other), CoopIntelShareRules.visibleHere(List.of(theirs, other), Set.of()));
        assertEquals(List.of(theirs), CoopIntelShareRules.visibleHere(List.of(theirs, theirs), Set.of()),
                "one id, one entry");
    }

    @Test
    void theSubjectIgnoresCaseAndSpacingButNotTheThingItIsAbout() {
        assertEquals(CoopIntelShareRules.subjectKey("a.B", " Coronal  hypershunt ", "tia"),
                CoopIntelShareRules.subjectKey("a.B", "coronal hypershunt", "tia"));
        assertFalse(CoopIntelShareRules.subjectKey("a.B", "x", "tia").equals(CoopIntelShareRules.subjectKey("a.C", "x", "tia")));
        assertFalse(CoopIntelShareRules.subjectKey("a.B", "x", "tia").equals(CoopIntelShareRules.subjectKey("a.B", "x", "")));
    }

    @Test
    void anIntelSetCannotCarryAMissionAndAMissionSetCannotCarryIntel() {
        CoopSharedMission mission = CoopSharedMissionTest.mission("job@1", CoopSharedMission.Stage.ACTIVE, 1L);
        CoopSharedMission report = intel("r@1", "s");
        assertEquals(List.of(report), CoopIntelShareRules.visibleHere(List.of(mission, report), Set.of()));
        assertEquals(List.of(mission), CoopIntelShareRules.onlyMissions(List.of(mission, report)));
    }

    @Test
    void onlyFreshNewsArrivesWithANotification() {
        assertTrue(CoopIntelShareRules.announcesOnAdd(true, 0.2f));
        assertFalse(CoopIntelShareRules.announcesOnAdd(true, 3f), "an old report on a session start is quiet");
        assertFalse(CoopIntelShareRules.announcesOnAdd(true, -1f), "unknown age is quiet");
        assertFalse(CoopIntelShareRules.announcesOnAdd(false, 0.2f));
    }

    @Test
    void theSubjectTravelsAndARecordFromBeforeItReadsAsNone() {
        CoopSharedMission record = intel("r@1", "a.b|title|tia");
        assertEquals(record, CoopSharedMission.decode(record.encode()));
        CoopSharedMission old = CoopSharedMissionTest.mission("job@1", CoopSharedMission.Stage.ACTIVE, 1L);
        String encoded = old.encode();
        String withoutSubject = encoded.substring(0, encoded.lastIndexOf('|'));
        assertEquals("", CoopSharedMission.decode(withoutSubject).subject());
        assertEquals(old, CoopSharedMission.decode(withoutSubject));
        assertEquals(CoopSharedMission.Kind.INTEL, CoopSharedMission.Kind.parse("INTEL"));
    }

    @Test
    void theIntelSetHasItsOwnLargerRecordCap() {
        List<CoopSharedMission> many = new java.util.ArrayList<>();
        for (int i = 0; i < CoopIntelShareRules.MAX_RECORDS + 10; i++) {
            many.add(intel("r@" + i, "s" + i));
        }
        assertEquals(CoopSharedMission.MAX_MISSIONS, CoopSharedMission.fitToBudget(many, Integer.MAX_VALUE).size());
        assertEquals(CoopIntelShareRules.MAX_RECORDS,
                CoopSharedMission.fitToBudget(many, Integer.MAX_VALUE, CoopIntelShareRules.MAX_RECORDS).size());
    }

    @Test
    void theIntelRidesMissionSetAsAnOptionalFieldThatAnOlderMessageSimplyLacks() {
        String missions = CoopSharedMission.encodeSet(List.of(
                CoopSharedMissionTest.mission("job@1", CoopSharedMission.Stage.ACTIVE, 1L)));
        String intel = CoopSharedMission.encodeSet(List.of(intel("r@1", "a|\"b\"|c")));
        coop.net.CoopMessages.Payload both = coop.net.CoopMessages.payload(
                coop.net.CoopMessages.missionSet("s-1", 1L, 2L, missions, intel));
        assertEquals(missions, both.requiredString("missions"));
        assertEquals(intel, both.optionalString("intel", ""));
        coop.net.CoopMessages.Payload old = coop.net.CoopMessages.payload(
                coop.net.CoopMessages.missionSet("s-1", 1L, 2L, missions, null));
        assertEquals(missions, old.requiredString("missions"));
        assertEquals("", old.optionalString("intel", ""), "no field is the empty set");
    }
}
