package testfixtures.missions;

import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;

import java.awt.Color;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * An intel entry that is not a job (a report or a discovery), for the shared intel tests (#140). It
 * counts how often its words are drawn and lives outside {@code coop.}, like {@link TestJob}.
 */
public final class TestReport extends BaseIntelPlugin {
    private final String title;
    public int draws;
    /** What its owner's game pays when the entry's own logic runs; the partner's copy never runs it. */
    public int paid;

    public TestReport(String title, long visibleAt) {
        this.title = title;
        setPlayerVisibleTimestamp(visibleAt);
    }

    @Override
    public boolean isHidden() {
        return false;
    }

    @Override
    public String getName() {
        return title;
    }

    @Override
    public String getSmallDescriptionTitle() {
        return title;
    }

    @Override
    public FactionAPI getFactionForUIColors() {
        return null;
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = new LinkedHashSet<>();
        tags.add("Exploration");
        return tags;
    }

    @Override
    public void createIntelInfo(TooltipMakerAPI info, ListInfoMode mode) {
        draws++;
        info.addPara(title, Color.WHITE, 0f);
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        info.addPara("Found near %s.", 0f, Color.YELLOW, "Corvus");
    }

    /** The owner's own reward, as an entry with a payout would run it. */
    public void payOut() {
        paid++;
    }
}
