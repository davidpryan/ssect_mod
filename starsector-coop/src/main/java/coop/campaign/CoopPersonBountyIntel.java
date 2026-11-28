package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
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
 * Archon track, shared host bounties: the guest's entry for one person bounty the host posted, fed
 * by {@code BOUNTY_SET}. Rendered like vanilla's {@code PersonBountyIntel} (same title words, same
 * bullets, same map marker on the hideout's constellation) so the guest reads it as the bounty it is.
 *
 * <p>No vanilla bounty object exists on the guest: the host runs the bounty, its target fleet is the
 * host's own fleet mirrored to the guest, and a kill by either player is paid by the host's bounty.
 *
 * <p><b>Save shape and lifecycle</b> are {@code CoopExpeditionWarningIntel}'s, for the same reasons:
 * primitive and {@code String} fields only (XStream runs no constructor on load), the stage stored
 * by name, and a {@link #STALE_DAYS} self-expire so an entry left in a save that is loaded solo goes
 * away by itself. Session teardown removes the entries outright.
 */
public class CoopPersonBountyIntel extends BaseIntelPlugin implements CoopIntelFacts {

    /** In-game days without a coop update before the entry ends itself. */
    public static final float STALE_DAYS = 10f;

    /** {@code listInfoParam} marker for the "bounty is over" update. Identity only. */
    public static final Object RESULT_UPDATE = new Object();

    private String bountyId;
    private String coopFleetId;
    private String personName;
    private String portrait;
    private String factionId;
    private String bountyType;
    private int credits;
    private int level;
    private int daysLeft;
    private String hideoutEntityId;
    private String hideoutName;
    private String systemName;
    private String flagshipHull;
    private String stageName;
    private int payment;
    private String collectedBy;
    /** This guest's own player id, so "you" and "your partner" read the right way round. */
    private String localPlayerId;
    private long lastTouchedTimestamp;

    public CoopPersonBountyIntel(CoopHostBounty record, String localPlayerId) {
        this.localPlayerId = localPlayerId == null ? "" : localPlayerId;
        assign(record);
        // BaseIntelPlugin is not a script by itself; without this the self-expire never runs.
        SectorAPI sector = Global.getSector();
        if (sector != null) {
            sector.addScript(this);
        }
    }

    /** Takes the host's values and, when the bounty has just ended, tells the player how. */
    public final void update(CoopHostBounty record) {
        if (record == null) {
            return;
        }
        CoopHostBounty.Stage before = stage();
        assign(record);
        if (announcesResult(before, stage())) {
            try {
                sendUpdateIfPlayerHasIntel(RESULT_UPDATE, false);
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopPersonBountyIntel.class, "Failed to announce a shared bounty result", ex);
            }
        }
    }

    /** Only the moment a live bounty ends is news; a countdown ticking is not. */
    static boolean announcesResult(CoopHostBounty.Stage before, CoopHostBounty.Stage after) {
        return before == CoopHostBounty.Stage.ACTIVE && after != null && after.isOver();
    }

    public final void touch() {
        lastTouchedTimestamp = clockTimestamp();
    }

    private void assign(CoopHostBounty r) {
        if (r == null) {
            return;
        }
        bountyId = r.bountyId();
        coopFleetId = r.coopFleetId();
        personName = r.personName();
        portrait = r.portrait();
        factionId = r.factionId();
        bountyType = r.bountyType();
        credits = r.credits();
        level = r.level();
        daysLeft = r.daysLeft();
        hideoutEntityId = r.hideoutEntityId();
        hideoutName = r.hideoutName();
        systemName = r.systemName();
        flagshipHull = r.flagshipHull();
        stageName = r.stage().name();
        payment = r.payment();
        collectedBy = r.collectedBy();
        lastTouchedTimestamp = clockTimestamp();
    }

    /** The record this entry mirrors, for the reconcile's local read. */
    public CoopHostBounty toRecord() {
        return new CoopHostBounty(bountyId(), text(coopFleetId), text(personName), text(portrait),
                text(factionId), text(bountyType), credits, level, daysLeft, text(hideoutEntityId),
                text(hideoutName), text(systemName), text(flagshipHull), stage(), payment,
                text(collectedBy));
    }

    public String bountyId() {
        return bountyId == null || bountyId.isEmpty() ? "?" : bountyId;
    }

    public CoopHostBounty.Stage stage() {
        return stageName == null ? CoopHostBounty.Stage.ACTIVE : CoopHostBounty.parseStage(stageName);
    }

    /** Whether this guest's own player collected it, as opposed to the partner. */
    boolean collectedHere() {
        return !text(collectedBy).isEmpty() && text(collectedBy).equals(text(localPlayerId));
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }

    @Override
    public Map<String, Object> intelFacts() {
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("bountyId", bountyId());
        facts.put("coopFleetId", text(coopFleetId));
        facts.put("person", text(personName));
        facts.put("factionId", text(factionId));
        facts.put("credits", credits);
        facts.put("daysLeft", daysLeft);
        facts.put("stage", stage().name());
        facts.put("payment", payment);
        facts.put("collectedBy", text(collectedBy));
        return facts;
    }

    // ---- Self-expire -------------------------------------------------------------------------

    public static boolean shouldSelfExpire(float daysSinceTouch) {
        return daysSinceTouch >= STALE_DAYS;
    }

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
                    && shouldSelfExpire(sector.getClock().getElapsedDaysSince(lastTouchedTimestamp))) {
                CoopLog.info(CoopPersonBountyIntel.class, "Coop shared bounty " + bountyId()
                        + " expired: no session update in " + STALE_DAYS + " days");
                endImmediately();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopPersonBountyIntel.class, "Failed to advance a shared bounty; ending it", ex);
            endImmediately();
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
    protected void notifyEnded() {
        SectorAPI sector = Global.getSector();
        if (sector != null) {
            sector.removeScript(this);
        }
    }

    // ---- Rendering: vanilla's words ----------------------------------------------------------

    @Override
    public String getName() {
        return titleFor(stage(), text(personName));
    }

    /** {@code PersonBountyIntel.getName}'s three titles. */
    static String titleFor(CoopHostBounty.Stage stage, String name) {
        return switch (stage) {
            case COMPLETED -> "Bounty Completed - " + name;
            case ENDED, EXPIRED -> "Bounty Ended - " + name;
            case ACTIVE -> "Personal Bounty - " + name;
        };
    }

    @Override
    protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc,
                                   float initPad) {
        Color h = Misc.getHighlightColor();
        switch (stage()) {
            case ACTIVE -> {
                if (mode == ListInfoMode.IN_DESC) {
                    info.addPara("%s reward", initPad, tc, h, Misc.getDGSCredits(credits));
                    info.addPara("%s " + dayWord(daysLeft) + " remaining", 0f, tc, h, "" + shownDays(daysLeft));
                } else {
                    String faction = factionDisplayName();
                    info.addPara("Faction: " + faction, initPad, tc, factionColor(), faction);
                    info.addPara("%s reward, %s " + dayWord(daysLeft) + " remaining", 0f, tc, h,
                            Misc.getDGSCredits(credits), "" + shownDays(daysLeft));
                }
            }
            case COMPLETED -> {
                if (payment > 0) {
                    info.addPara("%s received", initPad, tc, h, Misc.getDGSCredits(payment));
                    info.addPara(collectedHere() ? "Collected by you" : "Collected by your partner", tc, 0f);
                } else {
                    info.addPara(collectedHere() ? "Completed by you" : "Completed by your partner", tc, initPad);
                }
            }
            case ENDED, EXPIRED -> {
                // Vanilla shows no bullets for an ended bounty either.
            }
        }
    }

    /** Vanilla never shows "0 days": the last day reads as 1. */
    static int shownDays(int days) {
        return Math.max(1, days);
    }

    static String dayWord(int days) {
        return shownDays(days) == 1 ? "day" : "days";
    }

    @Override
    public String getSmallDescriptionTitle() {
        return getName();
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        float opad = 10f;
        String sprite = text(portrait);
        if (!sprite.isEmpty()) {
            try {
                info.addImage(sprite, width, 128, opad);
            } catch (RuntimeException | LinkageError ignored) {
                // A missing portrait is not a reason to lose the description.
            }
        }
        String type = "DESERTER".equalsIgnoreCase(text(bountyType)) ? "a deserter" : "a notorious pirate";
        FactionAPI faction = faction();
        if (faction != null) {
            info.addPara(Misc.ucFirst(faction.getDisplayNameWithArticle()) + " "
                            + faction.getDisplayNameHasOrHave() + " posted a bounty for bringing "
                            + text(personName) + ", " + type + ", to justice.",
                    opad, factionColor(), faction.getDisplayNameWithArticleWithoutArticle());
        } else {
            info.addPara("A bounty has been posted for bringing " + text(personName) + ", " + type
                    + ", to justice.", opad);
        }
        switch (stage()) {
            case COMPLETED -> info.addPara(payment > 0
                    ? (collectedHere() ? "You have successfully completed this bounty."
                    : "Your partner has successfully completed this bounty.")
                    : "This bounty was completed, but paid no credit reward because of your standing"
                    + " with " + factionDisplayName() + ".", opad);
            case ENDED, EXPIRED -> info.addPara("This bounty is no longer on offer.", opad);
            case ACTIVE -> {
            }
        }
        addBulletPoints(info, ListInfoMode.IN_DESC);
        if (stage() == CoopHostBounty.Stage.ACTIVE) {
            String where = hideoutLine();
            if (!where.isEmpty()) {
                info.addPara(where, opad);
            }
            if (!text(flagshipHull).isEmpty()) {
                info.addPara("The target commands the fleet from a %s.", opad, Misc.getHighlightColor(),
                        text(flagshipHull));
            }
            info.addPara("This bounty was posted on your partner's game. The target's fleet is the one on"
                    + " your map, and a kill by either of you pays the bounty.", Misc.getGrayColor(), opad);
        }
    }

    /** "The target is rumored to be hiding out near X in the Y." from the host's names. */
    String hideoutLine() {
        String near = text(hideoutName);
        String in = text(systemName);
        if (near.isEmpty() && in.isEmpty()) {
            return "";
        }
        if (near.isEmpty()) {
            return "The target is rumored to be hiding out in the " + in + ".";
        }
        if (in.isEmpty()) {
            return "The target is rumored to be hiding out near " + near + ".";
        }
        return "The target is rumored to be hiding out near " + near + " in the " + in + ".";
    }

    @Override
    public String getSortString() {
        return "Personal Bounty";
    }

    @Override
    public String getIcon() {
        String sprite = text(portrait);
        return sprite.isEmpty() ? null : sprite;
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        tags.add(Tags.INTEL_BOUNTY);
        tags.add(coop.ui.CoopSessionIntel.TAG_COOP);
        if (!text(factionId).isEmpty()) {
            tags.add(factionId);
        }
        return tags;
    }

    @Override
    public FactionAPI getFactionForUIColors() {
        FactionAPI faction = faction();
        return faction == null ? super.getFactionForUIColors() : faction;
    }

    /** The hideout's constellation, as vanilla marks it, or the hideout itself. */
    @Override
    public SectorEntityToken getMapLocation(SectorMapAPI map) {
        try {
            SectorAPI sector = Global.getSector();
            if (sector == null || text(hideoutEntityId).isEmpty()) {
                return null;
            }
            SectorEntityToken hideout = sector.getEntityById(hideoutEntityId);
            if (hideout == null) {
                return null;
            }
            if (map != null && hideout.getConstellation() != null) {
                SectorEntityToken label = map.getConstellationLabelEntity(hideout.getConstellation());
                if (label != null) {
                    return label;
                }
            }
            return hideout;
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private FactionAPI faction() {
        try {
            SectorAPI sector = Global.getSector();
            return sector == null || text(factionId).isEmpty() ? null : sector.getFaction(factionId);
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    private String factionDisplayName() {
        FactionAPI faction = faction();
        String name = faction == null ? null : faction.getDisplayName();
        return name == null || name.isEmpty() ? text(factionId) : name;
    }

    private Color factionColor() {
        try {
            FactionAPI faction = faction();
            Color color = faction == null ? null : faction.getBaseUIColor();
            return color == null ? Misc.getHighlightColor() : color;
        } catch (RuntimeException | LinkageError ex) {
            return Misc.getHighlightColor();
        }
    }
}
