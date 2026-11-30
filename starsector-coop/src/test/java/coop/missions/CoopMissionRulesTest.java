package coop.missions;

import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.missions.CoopSharedMission.Kind.BOUNTY;
import static coop.missions.CoopSharedMission.Kind.COMMISSION;
import static coop.missions.CoopSharedMission.Kind.MISSION;
import static coop.missions.CoopSharedMission.Kind.STORY;
import static coop.missions.CoopSharedMission.Stage.ACTIVE;
import static coop.missions.CoopSharedMission.Stage.COMPLETED;
import static coop.missions.CoopSharedMission.Stage.ENDED;
import static coop.missions.CoopSharedMission.Stage.EXPIRED;
import static coop.missions.CoopSharedMission.Stage.FAILED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared missions: every decision, without a game. */
class CoopMissionRulesTest {

    private static final String VANILLA = "com.fs.starfarer.api.impl.campaign.missions";

    static CoopMissionRules.IntelFacts facts(List<String> chain, String pkg, List<String> tags) {
        return new CoopMissionRules.IntelFacts(chain, pkg, tags, false, false, "");
    }

    // ---- classify ------------------------------------------------------------------------------

    @Test
    void everyVanillaMissionFamilyIsSharedUnderItsKind() {
        // Contact and bar missions (BaseHubMission), the intel-board jobs (BaseMissionIntel).
        assertEquals(MISSION, CoopMissionRules.classify(facts(
                List.of("CheapCommodityMission", "HubMissionWithBarEvent", "HubMissionWithSearch",
                        "HubMissionWithTriggers", "BaseHubMission"), VANILLA, List.of("Missions", "Accepted"))));
        assertEquals(MISSION, CoopMissionRules.classify(facts(
                List.of("ProcurementMissionIntel", "BaseMissionIntel"), VANILLA + ".intel", List.of())));
        // Contact bounties are BaseHubMissions under BaseCustomBounty and tagged as bounties.
        assertEquals(BOUNTY, CoopMissionRules.classify(facts(
                List.of("BaseCustomBountyCreator", "BaseCustomBounty", "BaseHubMission"), VANILLA,
                List.of("Bounties", "Missions"))));
        assertEquals(BOUNTY, CoopMissionRules.classify(facts(List.of("PersonBountyIntel"), VANILLA, List.of())));
        assertEquals(BOUNTY, CoopMissionRules.classify(facts(List.of("SystemBountyIntel"), VANILLA, List.of())));
        assertEquals(COMMISSION, CoopMissionRules.classify(facts(List.of("FactionCommissionIntel"), VANILLA,
                List.of("Missions"))));
        // The story line (Galatia Academy and the rest) carries vanilla's Story tag.
        assertEquals(STORY, CoopMissionRules.classify(facts(List.of("GADataFromChurch", "BaseHubMission"),
                VANILLA, List.of("Story", "Missions"))));
    }

    @Test
    void aModsMissionIsSharedByItsTagsAlone() {
        assertEquals(MISSION, CoopMissionRules.classify(facts(List.of("NexWarMission", "BaseIntelPlugin"),
                "exerelin.campaign.intel", List.of("Accepted"))));
        assertEquals(BOUNTY, CoopMissionRules.classify(facts(List.of("ModBounty", "BaseIntelPlugin"),
                "some.mod", List.of("Bounties"))));
        assertNull(CoopMissionRules.classify(facts(List.of("ModNews", "BaseIntelPlugin"), "some.mod",
                List.of("Fleet log"))));
    }

    @Test
    void whatIsNotAJobIsNeverShared() {
        assertNull(CoopMissionRules.classify(null));
        assertNull(CoopMissionRules.classify(new CoopMissionRules.IntelFacts(List.of("BaseHubMission"), VANILLA,
                List.of("Missions"), true, false, "")), "hidden");
        assertNull(CoopMissionRules.classify(new CoopMissionRules.IntelFacts(List.of("BaseHubMission"), VANILLA,
                List.of("Missions"), false, true, "")), "ended");
        assertNull(CoopMissionRules.classify(facts(List.of("ContactIntel"), VANILLA, List.of("Missions"))));
        assertNull(CoopMissionRules.classify(facts(List.of("HegemonyHostileActivityFactor", "BaseEventIntel"),
                VANILLA, List.of("Story"))), "a colony crisis meter is an event");
        assertNull(CoopMissionRules.classify(facts(List.of("PirateBaseIntel"), VANILLA, List.of("Bounties"))));
        assertNull(CoopMissionRules.classify(new CoopMissionRules.IntelFacts(
                List.of("ProcurementMissionIntel", "BaseMissionIntel"), VANILLA, List.of(), false, false, "POSTED")),
                "an intel-board job still on offer is not held by anyone");
        assertNull(CoopMissionRules.classify(facts(List.of("CoopSharedMissionIntel", "BaseIntelPlugin"),
                "coop.missions", List.of("Missions"))), "the partner's own entry would echo");
        assertNull(CoopMissionRules.classify(facts(List.of("CoopHostBountyIntel"), "coop", List.of("Bounties"))));
    }

    // ---- stageOf -------------------------------------------------------------------------------

    @Test
    void everyVanillaEndingCollapsesOntoOneStage() {
        assertEquals(ACTIVE, CoopMissionRules.stageOf(false, null, "", ""));
        assertEquals(ACTIVE, CoopMissionRules.stageOf(false, null, "ACCEPTED", ""));
        assertEquals(ENDED, CoopMissionRules.stageOf(true, null, "", ""));
        assertEquals(COMPLETED, CoopMissionRules.stageOf(true, true, "", ""));
        assertEquals(FAILED, CoopMissionRules.stageOf(true, false, "", ""));
        assertEquals(COMPLETED, CoopMissionRules.stageOf(false, null, "COMPLETED", ""));
        assertEquals(FAILED, CoopMissionRules.stageOf(false, null, "FAILED", ""));
        assertEquals(ENDED, CoopMissionRules.stageOf(false, null, "ABANDONED", ""));
        assertEquals(ENDED, CoopMissionRules.stageOf(false, null, "CANCELLED", ""));
        assertEquals(COMPLETED, CoopMissionRules.stageOf(true, null, "", "END_PLAYER_BOUNTY"));
        assertEquals(COMPLETED, CoopMissionRules.stageOf(true, null, "", "END_PLAYER_NO_BOUNTY"));
        assertEquals(EXPIRED, CoopMissionRules.stageOf(true, null, "", "END_TIME"));
        assertEquals(ENDED, CoopMissionRules.stageOf(true, null, "", "END_OTHER"));
    }

    // ---- ids and text --------------------------------------------------------------------------

    @Test
    void theIdIsTheClassAndTheVisibleMomentWithAnOrdinalForTwins() {
        assertEquals("a.B@42", CoopMissionRules.missionId("a.B", 42L, 0));
        assertEquals("a.B@42#2", CoopMissionRules.missionId("a.B", 42L, 1));
        assertEquals("intel@0", CoopMissionRules.missionId("", -5L, 0));
    }

    @Test
    void theFirstNonBulletLineIsTheTitle() {
        CoopMissionRules.ListText text = CoopMissionRules.splitListInfo(List.of(
                new CoopMissionLine(CoopMissionLine.Kind.PARA, "  Cheap commodity  ", List.of()),
                new CoopMissionLine(CoopMissionLine.Kind.BULLET, "12 days left", List.of("12")),
                new CoopMissionLine(CoopMissionLine.Kind.PARA, " ", List.of()),
                new CoopMissionLine(CoopMissionLine.Kind.BULLET, "30,000 reward", List.of())), "fallback");
        assertEquals("Cheap commodity", text.title());
        assertEquals(2, text.bullets().size());
        assertEquals("fallback", CoopMissionRules.splitListInfo(List.of(
                new CoopMissionLine(CoopMissionLine.Kind.BULLET, "only bullets", List.of())), "fallback").title());
        assertEquals("Mission", CoopMissionRules.splitListInfo(null, null).title());
    }

    // ---- one contract, one holder ----------------------------------------------------------------

    static CoopSharedMission contract(String giver, String spec, String place, CoopSharedMission.Stage stage,
                                      CoopSharedMission.Kind kind) {
        return new CoopSharedMission("x@1", "guest-1", kind, stage, "x", spec, giver, "Giver", "Job", "", "", false,
                place, "", 3, 50, 1000, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), 7L);
    }

    @Test
    void theSameContactsSameJobAtTheSamePlaceIsOneContract() {
        CoopSharedMission theirs = contract("p1", "cheapCom", "jangala", ACTIVE, MISSION);
        assertTrue(CoopMissionRules.sameContract("p1", "cheapCom", "jangala", theirs));
        assertTrue(CoopMissionRules.sameContract("p1", "cheapCom", "", theirs), "a place on one side only");
        assertFalse(CoopMissionRules.sameContract("p1", "cheapCom", "sindria", theirs), "two jobs, two places");
        assertFalse(CoopMissionRules.sameContract("p2", "cheapCom", "jangala", theirs));
        assertFalse(CoopMissionRules.sameContract("p1", "smuggle", "jangala", theirs));
        assertFalse(CoopMissionRules.sameContract("", "cheapCom", "jangala", theirs));
        assertFalse(CoopMissionRules.sameContract("p1", "", "jangala", theirs));
        assertFalse(CoopMissionRules.sameContract("p1", "cheapCom", "jangala",
                contract("p1", "cheapCom", "jangala", COMPLETED, MISSION)), "a finished one is no conflict");
        assertFalse(CoopMissionRules.sameContract("p1", "gaData", "jangala",
                contract("p1", "gaData", "jangala", ACTIVE, STORY)), "each player plays their own story");
        assertFalse(CoopMissionRules.sameContract("p1", "cheapCom", "jangala", null));
    }

    @Test
    void theSameGiverUnderAnotherEnginesPersonIdIsStillOneContract() {
        // #56: market people and contacts are minted per engine, so the same officer has a different
        // person id on each game; matching ids only let both players run and be paid for one job.
        CoopSharedMission theirs = contract("host-7f3a", "cheapCom", "jangala", ACTIVE, MISSION);
        assertTrue(CoopMissionRules.sameContract("guest-41c2", "Giver", "cheapCom", "jangala", theirs));
        assertTrue(CoopMissionRules.sameContract("guest-41c2", "  giver ", "cheapCom", "jangala", theirs),
                "case and spacing do not count");
        assertFalse(CoopMissionRules.sameContract("guest-41c2", "Someone Else", "cheapCom", "jangala", theirs));
        assertFalse(CoopMissionRules.sameContract("guest-41c2", "", "cheapCom", "jangala", theirs),
                "no name, no match by name");
        assertFalse(CoopMissionRules.sameContract("guest-41c2", "Giver", "smuggle", "jangala", theirs));
        assertFalse(CoopMissionRules.sameContract("guest-41c2", "Giver", "cheapCom", "sindria", theirs));
        assertTrue(CoopMissionRules.sameContract("host-7f3a", "Other", "cheapCom", "jangala", theirs),
                "the same id still matches");
    }

    @Test
    void exactlyOneSideKeepsAContractBothTook() {
        // The earlier acceptance keeps it, evaluated the same way on both games.
        assertTrue(CoopMissionRules.keepLocalCopy(10L, 20L, false));
        assertFalse(CoopMissionRules.keepLocalCopy(20L, 10L, true));
        for (long[] pair : new long[][]{{10L, 20L}, {20L, 10L}, {15L, 15L}, {0L, 15L}, {15L, 0L}}) {
            boolean hostKeeps = CoopMissionRules.keepLocalCopy(pair[0], pair[1], true);
            boolean guestKeeps = CoopMissionRules.keepLocalCopy(pair[1], pair[0], false);
            assertTrue(hostKeeps ^ guestKeeps, "exactly one keeps it for " + pair[0] + "/" + pair[1]);
        }
        assertTrue(CoopMissionRules.keepLocalCopy(15L, 15L, true), "a tie goes to the host");
        assertTrue(CoopMissionRules.keepLocalCopy(0L, 15L, true), "an unknown time goes to the host");
    }

    // ---- the partner's battle --------------------------------------------------------------------

    @Test
    void theIntelListenersThatPayAreToldAndNothingElse() {
        CoopMissionRules.ListenerScope fleet = CoopMissionRules.ListenerScope.ON_FLEET;
        CoopMissionRules.ListenerScope global = CoopMissionRules.ListenerScope.GLOBAL;
        assertTrue(CoopMissionRules.notifies(global, "com.fs.starfarer.api.impl.campaign.intel.SystemBountyIntel", true, false));
        assertTrue(CoopMissionRules.notifies(fleet, VANILLA + ".cb.BaseCustomBounty", true, false));
        assertTrue(CoopMissionRules.notifies(fleet, "some.mod.QuestLogic", false, true),
                "a mod's non-intel quest logic on its own quest fleet");
        assertFalse(CoopMissionRules.notifies(fleet, "some.mod.QuestLogic", false, false));
        assertFalse(CoopMissionRules.notifies(global, "some.mod.Tracker", false, true),
                "a global non-intel listener is not a mission");
        assertFalse(CoopMissionRules.notifies(global, "com.fs.starfarer.api.impl.campaign.intel.PersonBountyIntel", true, false),
                "the person bounty is paid by its own credit path first");
        assertFalse(CoopMissionRules.notifies(global,
                "com.fs.starfarer.api.impl.campaign.intel.events.HyperspaceTopographyEventIntel", true, false));
        assertFalse(CoopMissionRules.notifies(global, "exerelin.campaign.intel.MilestoneTracker", true, false),
                "Nexerelin's milestones: the partner's own tracker awards the story points");
        assertTrue(CoopMissionRules.notifies(global, "exerelin.campaign.intel.FactionBountyIntel", true, false),
                "Nexerelin's faction bounty pays the host for the partner's kills");
        assertFalse(CoopMissionRules.notifies(global, "coop.campaign.CoopSomething", true, false));
        assertFalse(CoopMissionRules.notifies(fleet, null, false, false));
    }

    @Test
    void theVanillaCrisisAndDealListenersHearThePartnersBattle() {
        CoopMissionRules.ListenerScope fleet = CoopMissionRules.ListenerScope.ON_FLEET;
        CoopMissionRules.ListenerScope global = CoopMissionRules.ListenerScope.GLOBAL;
        String tt = "com.fs.starfarer.api.impl.campaign.intel.events.TriTachyonHostileActivityFactor";
        String king = "com.fs.starfarer.api.impl.campaign.rulecmd.HA_CMD$StationKingScript";
        assertTrue(CoopMissionRules.notifies(global, tt, false, false),
                "fork issue #112: Tri-Tachyon raider and trader kills count toward the counter-raid");
        assertTrue(CoopMissionRules.notifies(global, king, false, false),
                "fork issue #112: attacking a protected pirate base's fleets ends the deal");
        assertFalse(CoopMissionRules.notifies(fleet, tt, false, false),
                "the list is for the global listeners; on a fleet the usual rule stands");
        assertFalse(CoopMissionRules.notifies(global,
                "com.fs.starfarer.api.impl.campaign.intel.events.PerseanLeagueHostileActivityFactor", false, false),
                "other non-intel globals still are not told");
        assertFalse(CoopMissionRules.notifies(global, "some.mod.TriTachyonHostileActivityFactor", false, false),
                "the full class name, not the simple one");
    }

    @Test
    void theAllowListNamesRealRc9Classes() throws Exception {
        for (String name : CoopMissionRules.GLOBAL_NON_INTEL_TOLD) {
            Class<?> type = Class.forName(name, false, getClass().getClassLoader());
            assertTrue(com.fs.starfarer.api.campaign.listeners.FleetEventListener.class.isAssignableFrom(type),
                    name + " is a fleet event listener");
            assertFalse(com.fs.starfarer.api.campaign.comm.IntelInfoPlugin.class.isAssignableFrom(type),
                    name + " is not intel (intel is told anyway)");
        }
    }

    @Test
    void onlyARealDefeatTriggerLocksAFleet() {
        assertFalse(CoopMissionRules.storyLocked(null));
        assertFalse(CoopMissionRules.storyLocked(List.of()));
        assertFalse(CoopMissionRules.storyLocked(List.of(CoopMissionRules.GO_AWAY_TRIGGER)),
                "sending a beaten fleet home advances nothing");
        assertTrue(CoopMissionRules.storyLocked(List.of(CoopMissionRules.GO_AWAY_TRIGGER, "GADefeatedPatherFleet")));
        assertTrue(CoopMissionRules.storyLocked(List.of("SDSevenSonsDefeated")));
    }

    @Test
    void theOutcomeWordsTheBattleBridgeSendsReadTheSameHere() {
        assertTrue(CoopMissionRules.partnerWon("WIN"));
        assertTrue(CoopMissionRules.partnerWon(" victory "));
        assertFalse(CoopMissionRules.partnerWon("LOSS"));
        assertFalse(CoopMissionRules.partnerWon("DISENGAGE_WIN"), "a disengage is not a win");
        assertFalse(CoopMissionRules.partnerWon(""));
        assertFalse(CoopMissionRules.partnerWon(null));
    }

    @Test
    void aFleetNeitherHostileNorMadeHostileFoughtBesideThePartner() {
        assertTrue(CoopMissionRules.onPartnerSide(false, false));
        assertFalse(CoopMissionRules.onPartnerSide(true, false));
        assertFalse(CoopMissionRules.onPartnerSide(false, true), "a mission target from a friendly faction");
        assertFalse(CoopMissionRules.onPartnerSide(true, true));
    }

    @Test
    void separateWalletsForwardWhatTheHostWasPaidAndSharedOnesDoNot() {
        assertTrue(CoopMissionRules.forwardsPayout(5_000L, false));
        assertFalse(CoopMissionRules.forwardsPayout(5_000L, true));
        assertFalse(CoopMissionRules.forwardsPayout(0L, false));
        assertFalse(CoopMissionRules.forwardsPayout(-200L, false), "a battle that cost the host is not a payout");
        assertEquals("mission:b-1", CoopMissionRules.grantReason("b-1"));
        assertEquals(64, CoopMissionRules.grantReason("b".repeat(200)).length());
        assertTrue(CoopMissionRules.grantReason(null).startsWith(coop.campaign.CoopCreditTransfer.REASON_MISSION));
    }
}
