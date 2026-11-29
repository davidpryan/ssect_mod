package coop.missions;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static coop.missions.CoopSharedMission.Stage.ACTIVE;
import static coop.missions.CoopSharedMission.Stage.COMPLETED;
import static coop.missions.CoopSharedMission.Stage.ENDED;
import static coop.missions.CoopSharedMission.Stage.EXPIRED;
import static coop.missions.CoopSharedMission.Stage.FAILED;
import static coop.missions.CoopSharedMissionTest.mission;
import static coop.missions.CoopSharedMissionTest.targeting;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Archon track, shared missions: the partner's read-only entry. */
class CoopSharedMissionIntelTest {

    private SectorAPI savedSector;

    @BeforeEach
    void noGlobalSector() {
        savedSector = Global.getSector();
        Global.setSector(null);
    }

    @AfterEach
    void restoreGlobalSector() {
        Global.setSector(savedSector);
    }

    @Test
    void theLineUnderTheTitleSaysWhoseItIsAndHowItEnded() {
        assertEquals("Your partner's mission", CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.MISSION, ACTIVE));
        assertEquals("Your partner's bounty", CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.BOUNTY, ACTIVE));
        assertEquals("Your partner's story mission", CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.STORY, ACTIVE));
        assertEquals("Your partner's commission", CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.COMMISSION, ACTIVE));
        assertEquals("Completed by your partner", CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.MISSION, COMPLETED));
        assertEquals("Failed on your partner's game", CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.MISSION, FAILED));
        assertEquals("Ran out of time on your partner's game",
                CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.MISSION, EXPIRED));
        assertEquals("Over on your partner's game", CoopSharedMissionIntel.ownerLine(CoopSharedMission.Kind.MISSION, ENDED));
    }

    @Test
    void theFooterTellsThisPlayerWhatTheyCanDoForIt() {
        CoopSharedMission locked = targeting("x@1", List.of(), List.of(), List.of("story_fleet"), ACTIVE);
        assertTrue(CoopSharedMissionIntel.footer(locked, false).contains("has to be started by your partner"));
        CoopSharedMission target = targeting("x@2", List.of("bounty_fleet"), List.of(), List.of(), ACTIVE);
        assertTrue(CoopSharedMissionIntel.footer(target, false).contains("by either of you counts"),
                "the guest's battle against a host target is credited on the host");
        assertTrue(CoopSharedMissionIntel.footer(target, true).contains("your partner starts that fight"),
                "the host cannot start a fight against the guest's targets");
        CoopSharedMission delivery = targeting("x@3", List.of(), List.of(), List.of(), ACTIVE);
        assertTrue(CoopSharedMissionIntel.footer(delivery, false).contains("partner's to take"));
        assertTrue(CoopSharedMissionIntel.footer(target.withStage(COMPLETED), false).contains("it is over there too"));
        for (CoopSharedMission r : List.of(locked, target, delivery)) {
            assertTrue(CoopSharedMissionIntel.footer(r, false).contains("paid once, there"));
        }
    }

    @Test
    void onlyTheMomentALiveMissionEndsIsNews() {
        assertTrue(CoopSharedMissionIntel.announcesResult(ACTIVE, COMPLETED));
        assertTrue(CoopSharedMissionIntel.announcesResult(ACTIVE, FAILED));
        assertFalse(CoopSharedMissionIntel.announcesResult(ACTIVE, ACTIVE), "new bullets are not news");
        assertFalse(CoopSharedMissionIntel.announcesResult(COMPLETED, ENDED), "said once");
        assertFalse(CoopSharedMissionIntel.announcesResult(ACTIVE, null));
    }

    @Test
    void anEntryNoSessionHasTouchedForTenDaysEndsItself() {
        assertFalse(CoopSharedMissionIntel.shouldSelfExpire(9.9f));
        assertTrue(CoopSharedMissionIntel.shouldSelfExpire(CoopSharedMissionIntel.STALE_DAYS));
    }

    @Test
    void anUpdateTakesTheOwnersValuesAndGoneEndsTheEntry() {
        CoopSharedMission live = mission("cls@1", ACTIVE, 1L);
        CoopSharedMissionIntel entry = new CoopSharedMissionIntel(live, "guest-1", false);
        assertEquals("cls@1", entry.missionId());
        assertEquals(live.title(), entry.getName());
        entry.update(live.withStage(COMPLETED));
        assertEquals(COMPLETED, entry.record().stage());
        entry.markGone();
        assertTrue(entry.isEnding());
        assertEquals(COMPLETED, entry.record().stage(), "gone after completing still reads as completed");

        CoopSharedMissionIntel vanished = new CoopSharedMissionIntel(live, "guest-1", false);
        vanished.markGone();
        assertEquals(ENDED, vanished.record().stage(), "gone while live reads as over, never as live");
        assertTrue(vanished.isEnding());
        assertEquals("cls@1", vanished.intelFacts().get("missionId"));
    }

    @Test
    void theMirrorIdOfAFleetThatIsNoMirrorIsEmpty() {
        assertEquals("", CoopSharedMissionIntel.mirrorId(null));
    }
}
