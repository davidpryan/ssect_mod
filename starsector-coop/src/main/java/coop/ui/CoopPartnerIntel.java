package coop.ui;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Archon track: the "Coop Partner" intel entry, under Intel, Coop. Selecting it shows where the
 * partner is on the map (with an arrow from your fleet), what they are doing, their fleet, and their
 * last few moves from {@link CoopPartnerLog}. Starred, so the partner's marker also shows on the
 * sector map while the entry exists.
 *
 * <p>Same lifecycle as {@link CoopSessionIntel}: transient, removed in {@code beforeGameSave} and
 * recreated after every save and load, so no instance ever reaches XStream. Every value is read live
 * from {@link CoopPartnerWatch}; the entry has no state of its own. Hidden with no live session and
 * when {@code coop.partner.intel} is off. Every engine-facing method is wrapped, because a throwable
 * out of an intel method takes the intel screen down with it.
 */
public class CoopPartnerIntel extends BaseIntelPlugin {

    /** The entry's sort string; the title adds the partner's name. */
    public static final String NAME = "Coop Partner";

    private static boolean renderFailureLogged;

    // ---- registration ------------------------------------------------------------------------------

    /** Sweeps every existing instance and adds exactly one fresh one, as {@link CoopSessionIntel} does. */
    public static CoopPartnerIntel ensureRegistered(SectorAPI sector) {
        try {
            if (sector == null || sector.getIntelManager() == null) {
                return null;
            }
            IntelManagerAPI manager = sector.getIntelManager();
            removeAll(manager);
            CoopPartnerIntel intel = new CoopPartnerIntel();
            // forceNoMessage: this runs on every load and after every save.
            manager.addIntel(intel, true);
            return intel;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPartnerIntel.class, "Could not register the coop partner intel entry", ex);
            return null;
        }
    }

    /** Drops the entry; called from {@code beforeGameSave}. */
    public static boolean remove(SectorAPI sector) {
        try {
            if (sector == null || sector.getIntelManager() == null) {
                return false;
            }
            return removeAll(sector.getIntelManager()) > 0;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPartnerIntel.class, "Could not remove the coop partner intel entry", ex);
            return false;
        }
    }

    private static int removeAll(IntelManagerAPI manager) {
        List<IntelInfoPlugin> found = manager.getIntel(CoopPartnerIntel.class);
        if (found == null || found.isEmpty()) {
            return 0;
        }
        int removed = 0;
        for (IntelInfoPlugin plugin : new ArrayList<>(found)) {
            manager.removeIntel(plugin);
            removed++;
        }
        return removed;
    }

    // ---- lifecycle flags ---------------------------------------------------------------------------

    @Override
    public boolean isEnded() {
        return false;
    }

    @Override
    public boolean isEnding() {
        return false;
    }

    @Override
    public boolean shouldRemoveIntel() {
        return false;
    }

    /** Shown only with a live session and with {@code coop.partner.intel} on. */
    @Override
    public boolean isHidden() {
        try {
            return !CoopPartnerWatch.toggles().intel() || CoopPartnerWatch.current() == null;
        } catch (RuntimeException | LinkageError ex) {
            return true;
        }
    }

    @Override
    public boolean autoAddCampaignMessage() {
        return false;
    }

    @Override
    public String getCommMessageSound() {
        return null;
    }

    /**
     * Always starred, with no star button: the star is what puts the partner's marker on the sector
     * map, and a star the player turned off would come back after the next save anyway (the entry is
     * recreated). The Coop Options switch is the way to turn it off.
     */
    @Override
    public boolean hasImportantButton() {
        return false;
    }

    @Override
    public boolean isImportant() {
        return true;
    }

    @Override
    public boolean isNew() {
        return false;
    }

    @Override
    public IntelSortTier getSortTier() {
        return IntelSortTier.TIER_0;
    }

    @Override
    public String getSortString() {
        return NAME;
    }

    @Override
    public String getName() {
        CoopPartnerStatus status = CoopPartnerWatch.current();
        return status == null ? NAME : "Partner: " + status.name();
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        tags.add(CoopSessionIntel.TAG_COOP);
        return tags;
    }

    /** The player faction's crest: the partner flies under the same flag. */
    @Override
    public String getIcon() {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || sector.getPlayerFaction() == null) {
                return null;
            }
            return sector.getPlayerFaction().getCrest();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    // ---- map ---------------------------------------------------------------------------------------

    /** The partner's mirror fleet, live; null while it is not located. */
    @Override
    public SectorEntityToken getMapLocation(SectorMapAPI map) {
        try {
            return CoopPartnerWatch.currentFleet();
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /** An arrow from your fleet to the partner's, unless they are beside you. */
    @Override
    public List<ArrowData> getArrowData(SectorMapAPI map) {
        try {
            CoopPartnerStatus status = CoopPartnerWatch.current();
            CampaignFleetAPI partner = CoopPartnerWatch.currentFleet();
            SectorAPI sector = Global.getSector();
            CampaignFleetAPI me = sector == null ? null : sector.getPlayerFleet();
            if (status == null || partner == null || me == null || status.beside()) {
                return null;
            }
            List<ArrowData> arrows = new ArrayList<>();
            ArrowData arrow = new ArrowData(me, partner);
            arrow.color = CoopPartnerArrow.ARROW_COLOR;
            arrows.add(arrow);
            return arrows;
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    // ---- list row and page -------------------------------------------------------------------------

    @Override
    public void createIntelInfo(TooltipMakerAPI info, ListInfoMode mode) {
        try {
            info.addPara(getName(), getTitleColor(mode), 0f);
            CoopPartnerStatus status = CoopPartnerWatch.current();
            if (status != null) {
                String doing = status.activityText();
                info.addPara(status.whereText() + (doing.isEmpty() ? "" : ", " + doing),
                        getBulletColorForMode(mode), 0f);
            }
        } catch (RuntimeException | LinkageError ex) {
            logRenderFailureOnce(ex);
        }
    }

    @Override
    public String getSmallDescriptionTitle() {
        return getName();
    }

    @Override
    public boolean hasSmallDescription() {
        return true;
    }

    @Override
    public boolean hasLargeDescription() {
        return false;
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        try {
            render(info);
        } catch (RuntimeException | LinkageError ex) {
            logRenderFailureOnce(ex);
            try {
                info.addPara("Partner details are unavailable.", Misc.getNegativeHighlightColor(), 10f);
            } catch (RuntimeException | LinkageError ignored) {
                // nothing left to degrade to
            }
        }
    }

    private void render(TooltipMakerAPI info) {
        Color gray = Misc.getGrayColor();
        Color highlight = Misc.getHighlightColor();
        CoopPartnerStatus status = CoopPartnerWatch.current();
        if (status == null) {
            info.addPara("No co-op session is live.", gray, 10f);
            return;
        }
        info.addPara("Where: %s", 10f, highlight, status.whereSentence());
        info.addPara("Doing: %s", 3f, status.activity() == CoopPartnerStatus.Activity.IN_BATTLE
                ? Misc.getNegativeHighlightColor() : highlight, status.activitySentence());
        String fleet = status.fleetSentence();
        if (!fleet.isEmpty()) {
            info.addPara("Fleet: %s", 3f, highlight, fleet);
        }

        List<CoopPartnerLog.Entry> entries = CoopPartnerWatch.log();
        info.addPara("Recent", Misc.getBasePlayerColor(), 12f);
        if (entries.isEmpty()) {
            info.addPara("Nothing yet this session.", gray, 3f);
        } else {
            float pad = 3f;
            for (CoopPartnerLog.Entry entry : entries) {
                String date = entry.date().isEmpty() ? "" : entry.date() + ": ";
                info.addPara(date + entry.line(), pad);
                pad = 1f;
            }
        }
        info.addPara("Follow Partner and Teleport to Partner are on your ability bar. These notes are"
                + " switched on and off on the Coop Options page.", gray, 12f);
    }

    private static void logRenderFailureOnce(Throwable ex) {
        if (renderFailureLogged) {
            return;
        }
        renderFailureLogged = true;
        CoopLog.warn(CoopPartnerIntel.class, "Coop partner intel entry failed to render", ex);
    }
}
