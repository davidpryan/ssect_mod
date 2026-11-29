package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import coop.util.CoopIntelFacts;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * The guest's copy of one of the host's "Hostilities" entries ({@link CoopHostilities}). Drawn the
 * way vanilla's {@code FactionHostilityIntel} draws, under the same tab, but it only shows: the war
 * itself, the relation, comes from the host.
 *
 * <p>Save shape: two faction ids and a timestamp, nothing richer, for the reason
 * {@code CoopExpeditionWarningIntel} gives. It ends itself after {@link #STALE_DAYS} without a
 * session touching it, so a guest save loaded alone does not keep a war nobody updates.
 */
public class CoopHostilitiesIntel extends BaseIntelPlugin implements CoopIntelFacts {

    /** In-game days without a coop update before the entry ends itself. */
    public static final float STALE_DAYS = 10f;

    private String oneId;
    private String twoId;
    private long lastTouchedTimestamp;

    public CoopHostilitiesIntel(String oneId, String twoId) {
        this.oneId = oneId == null ? "" : oneId;
        this.twoId = twoId == null ? "" : twoId;
        this.lastTouchedTimestamp = clockTimestamp();
        // Without a script the ended days never count down and the self-expire never runs.
        SectorAPI sector = Global.getSector();
        if (sector != null) {
            sector.addScript(this);
        }
    }

    public CoopHostilities.Hostility toRecord() {
        return new CoopHostilities.Hostility(oneId, twoId, isEnding());
    }

    /** Peace on the host: vanilla's own ending, "Hostilities Ended" in the feed, then the ended days. */
    public void markEnded() {
        if (isEnding() || isEnded()) {
            return;
        }
        endAfterDelay();
        try {
            sendUpdateIfPlayerHasIntel(new Object(), false);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopHostilitiesIntel.class, "Failed to announce the end of a mirrored war", ex);
        }
    }

    public void touch() {
        lastTouchedTimestamp = clockTimestamp();
    }

    @Override
    protected void advanceImpl(float amount) {
        try {
            if (lastTouchedTimestamp == 0L) {
                lastTouchedTimestamp = clockTimestamp();
                return;
            }
            SectorAPI sector = Global.getSector();
            if (sector != null && sector.getClock() != null
                    && sector.getClock().getElapsedDaysSince(lastTouchedTimestamp) >= STALE_DAYS) {
                endImmediately();
            }
        } catch (RuntimeException | LinkageError ex) {
            endImmediately();
        }
    }

    @Override
    protected void notifyEnded() {
        SectorAPI sector = Global.getSector();
        if (sector != null) {
            sector.removeScript(this);
        }
    }

    private static long clockTimestamp() {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null || sector.getClock() == null ? 0L : sector.getClock().getTimestamp();
        } catch (RuntimeException | LinkageError ex) {
            return 0L;
        }
    }

    @Override
    public Map<String, Object> intelFacts() {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("one", oneId == null ? "" : oneId);
        facts.put("two", twoId == null ? "" : twoId);
        facts.put("ended", isEnding());
        return facts;
    }

    // ---- Rendering, after FactionHostilityIntel ------------------------------------------------

    @Override
    public String getName() {
        String base = "Hostilities";
        if (isEnding()) {
            return isSendingUpdate() ? base + " Ended" : base + " (Ended)";
        }
        return base;
    }

    @Override
    public void createIntelInfo(TooltipMakerAPI info, ListInfoMode mode) {
        info.addPara(getName(), getTitleColor(mode), 0f);
        Color tc = getBulletColorForMode(mode);
        bullet(info);
        FactionAPI one = faction(oneId);
        FactionAPI two = faction(twoId);
        info.addPara(name(one, oneId), 0f, tc, color(one), name(one, oneId));
        info.addPara(name(two, twoId), 0f, tc, color(two), name(two, twoId));
        unindent(info);
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        float opad = 10f;
        FactionAPI one = faction(oneId);
        FactionAPI two = faction(twoId);
        if (one != null && two != null && one.getCrest() != null && two.getCrest() != null) {
            info.addImages(width, 128, opad, opad, one.getCrest(), two.getCrest());
        }
        String a = withArticle(one, oneId);
        String b = withArticle(two, twoId);
        String text = isEnding()
                ? "Open conflict between " + a + " and " + b + " has recently ended."
                : "Simmering tensions between " + a + " and " + b + " have broken out into open conflict.";
        LabelAPI label = info.addPara(text, opad);
        label.setHighlight(withoutArticle(one, oneId), withoutArticle(two, twoId));
        label.setHighlightColors(color(one), color(two));
    }

    @Override
    public String getSortString() {
        return "Hostilities";
    }

    @Override
    public String getSmallDescriptionTitle() {
        return getName();
    }

    @Override
    public FactionAPI getFactionForUIColors() {
        return Global.getSector().getPlayerFaction();
    }

    @Override
    public String getIcon() {
        try {
            return Global.getSettings().getSpriteName("intel", "hostilities");
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        tags.add(Tags.INTEL_HOSTILITIES);
        if (oneId != null && !oneId.isEmpty()) {
            tags.add(oneId);
        }
        if (twoId != null && !twoId.isEmpty()) {
            tags.add(twoId);
        }
        return tags;
    }

    @Override
    public SectorEntityToken getMapLocation(SectorMapAPI map) {
        return null;
    }

    private static FactionAPI faction(String id) {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null || id == null || id.isEmpty() ? null : sector.getFaction(id);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private static String name(FactionAPI faction, String id) {
        String name = faction == null ? null : faction.getDisplayName();
        return name == null || name.isEmpty() ? (id == null ? "" : id) : name;
    }

    private static String withArticle(FactionAPI faction, String id) {
        String name = faction == null ? null : faction.getDisplayNameWithArticle();
        return name == null || name.isEmpty() ? name(faction, id) : name;
    }

    private static String withoutArticle(FactionAPI faction, String id) {
        String name = faction == null ? null : faction.getDisplayNameWithArticleWithoutArticle();
        return name == null || name.isEmpty() ? name(faction, id) : name;
    }

    private static Color color(FactionAPI faction) {
        Color color = faction == null ? null : faction.getBaseUIColor();
        return color == null ? Misc.getHighlightColor() : color;
    }
}
