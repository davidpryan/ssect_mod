package testfixtures.missions;

import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.impl.campaign.intel.BaseMissionIntel;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;

import java.awt.Color;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * An intel-board job as vanilla's {@code BaseMissionIntel} subclasses write one, for the shared
 * missions tests. It lives outside {@code coop.} because the capture never shares the mod's own intel.
 */
public final class TestJob extends BaseMissionIntel {
    public TestJob(long visibleAt) {
        setPlayerVisibleTimestamp(visibleAt);
        setMissionState(MissionState.ACCEPTED);
        setDuration(30f);
        setElapsedDays(17.5f);
    }

    @Override
    public void endMission() {
        endAfterDelay();
    }

    @Override
    public void advanceMission(float amount) {
    }

    @Override
    public void missionAccepted() {
    }

    @Override
    protected MissionResult createTimeRanOutFailedResult() {
        return null;
    }

    @Override
    protected MissionResult createAbandonedResult(boolean withPenalty) {
        return null;
    }

    @Override
    public boolean isHidden() {
        return false;
    }

    @Override
    public FactionAPI getFactionForUIColors() {
        return null;
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = new LinkedHashSet<>();
        tags.add("Missions");
        if (!isPosted()) {
            tags.add("Accepted");
        }
        return tags;
    }

    @Override
    public void createIntelInfo(TooltipMakerAPI info, ListInfoMode mode) {
        info.addPara("Procurement: 400 metals", Color.WHITE, 0f);
        info.setBulletedListMode("    - ");
        info.addPara("%s days left", 0f, Color.YELLOW, "13");
        info.setBulletedListMode(null);
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        info.addPara("Bring %s to %s.", 0f, Color.YELLOW, "400 metals", "Jangala");
    }

    public void complete() {
        setMissionState(MissionState.COMPLETED);
        endAfterDelay(3f);
    }
}
