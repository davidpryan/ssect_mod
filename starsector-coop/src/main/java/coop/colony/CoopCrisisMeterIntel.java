package coop.colony;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import coop.util.CoopIntelFacts;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Archon track ({@code coop.sharedCrisisMeter}): the guest's read-only page for the host's colony
 * crisis meter, fed by {@link CoopCrisisMeterSync}.
 *
 * <p><b>Read-only by construction.</b> This is a plain {@link BaseIntelPlugin}, not a
 * {@code BaseEventIntel}: it has no factors, no economy listener and no stage callbacks, so nothing on
 * the guest can move the meter, roll a crisis or spend a story point on it. It only prints the
 * host's numbers. The crises run in the host's game; the attacks they launch reach the guest as
 * expedition warnings and replicated fleets.
 *
 * <p><b>Save shape.</b> One {@code String} (the blob as it came off the wire), a timestamp and a
 * cached decode that is {@code transient}. XStream runs no constructors on load, so anything richer
 * would be one refactor away from breaking a save. The same staleness rule as the expedition
 * warnings ends the page when no session has touched it for {@link #STALE_DAYS} days, and session end
 * removes it outright.
 */
public class CoopCrisisMeterIntel extends BaseIntelPlugin implements CoopIntelFacts {

    /** In-game days without a session update before the page ends itself. */
    public static final float STALE_DAYS = 10f;

    private String blob;
    private long lastTouchedTimestamp;
    private transient CoopCrisisMeter decoded;
    private transient String decodedFrom;

    public CoopCrisisMeterIntel(String blob) {
        this.blob = blob == null ? "" : blob;
        this.lastTouchedTimestamp = clockTimestamp();
        // Without a script, advanceImpl never runs and the staleness rule never fires (the same
        // reason CoopExpeditionWarningIntel registers itself).
        SectorAPI sector = Global.getSector();
        if (sector != null) {
            sector.addScript(this);
        }
    }

    public String blob() {
        return blob == null ? "" : blob;
    }

    public final void update(String newBlob) {
        this.blob = newBlob == null ? "" : newBlob;
        touch();
    }

    public final void touch() {
        lastTouchedTimestamp = clockTimestamp();
    }

    /** The meter, or {@code null} when the blob does not decode (logged once per blob). */
    CoopCrisisMeter meter() {
        String current = blob();
        if (current.equals(decodedFrom)) {
            return decoded;
        }
        decodedFrom = current;
        try {
            decoded = CoopCrisisMeter.decode(current);
        } catch (RuntimeException ex) {
            CoopLog.warn(CoopCrisisMeterIntel.class, "Coop crisis meter: could not read the host's meter", ex);
            decoded = null;
        }
        return decoded;
    }

    @Override
    public Map<String, Object> intelFacts() {
        Map<String, Object> facts = new LinkedHashMap<>();
        CoopCrisisMeter meter = meter();
        facts.put("progress", meter == null ? -1 : meter.progress());
        facts.put("maxProgress", meter == null ? -1 : meter.maxProgress());
        facts.put("monthly", meter == null ? 0 : meter.monthly());
        facts.put("upcoming", meter == null ? List.of() : meter.upcomingLines());
        facts.put("systems", meter == null ? List.of() : meter.systemLines());
        return facts;
    }

    // ---- Self-expire -------------------------------------------------------------------------------

    @Override
    protected void advanceImpl(float amount) {
        if (isEnding() || isEnded()) {
            return;
        }
        try {
            if (lastTouchedTimestamp == 0L) {
                lastTouchedTimestamp = clockTimestamp();
                return;
            }
            SectorAPI sector = Global.getSector();
            if (sector != null && sector.getClock() != null
                    && sector.getClock().getElapsedDaysSince(lastTouchedTimestamp) >= STALE_DAYS) {
                CoopLog.info(CoopCrisisMeterIntel.class,
                        "Coop crisis meter page expired: no session update in " + STALE_DAYS + " days");
                endImmediately();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopCrisisMeterIntel.class, "Coop crisis meter page failed to advance; ending it", ex);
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

    // ---- Rendering ---------------------------------------------------------------------------------

    @Override
    public String getName() {
        return "Colony Crises (host's meter)";
    }

    @Override
    protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc,
                                   float initPad) {
        CoopCrisisMeter meter = meter();
        if (meter == null) {
            info.addPara("Waiting for the host's meter.", tc, initPad);
            return;
        }
        info.addPara("Progress: %s of %s", initPad, tc, Misc.getHighlightColor(),
                String.valueOf(meter.progress()), String.valueOf(meter.maxProgress()));
        List<String> upcoming = meter.upcomingLines();
        if (!upcoming.isEmpty()) {
            // Host text goes in as an argument, never as the format, so a "%" in it cannot break it.
            info.addPara("Next: %s", 0f, tc, tc, lowerFirst(upcoming.get(0)));
        }
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        float pad = 10f;
        float small = 3f;
        info.addPara("A read-only copy of the host's colony crisis meter for the colonies you share."
                + " The crises run in the host's game, and their attacks show up here as their own"
                + " warnings. Nothing on this page can change the meter.", pad);
        CoopCrisisMeter meter = meter();
        if (meter == null) {
            info.addPara("Waiting for the host's meter.", pad);
            return;
        }
        info.addPara("Progress: %s of %s. %s", pad, Misc.getHighlightColor(),
                String.valueOf(meter.progress()), String.valueOf(meter.maxProgress()), meter.monthlyLine());
        section(info, "Coming up", meter.upcomingLines(), pad, small);
        section(info, "Monthly factors", meter.factorLines(false), pad, small);
        section(info, "Recent events", meter.factorLines(true), pad, small);
        section(info, "Hardest-hit systems", meter.systemLines(), pad, small);
    }

    private static void section(TooltipMakerAPI info, String heading, List<String> lines, float pad, float small) {
        if (lines.isEmpty()) {
            return;
        }
        info.addSectionHeading(heading, Alignment.MID, pad);
        float linePad = small;
        Color text = Misc.getTextColor();
        for (String line : lines) {
            // The host's text is an argument, not the format: a "%" in a description stays text.
            info.addPara("%s", linePad, text, text, line);
        }
    }

    private static String lowerFirst(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        tags.add(Tags.INTEL_COLONIES);
        tags.add(coop.ui.CoopSessionIntel.TAG_COOP);
        return tags;
    }

    @Override
    public String getSortString() {
        return "Colony Crises";
    }

    /** Vanilla's own crisis icon; {@code null} (no icon, which the intel contract allows) if absent. */
    @Override
    public String getIcon() {
        try {
            return Global.getSettings().getSpriteName("events", "hostile_activity");
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    @Override
    public boolean hasSmallDescription() {
        return true;
    }
}
