package coop.missions;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Tags;
import com.fs.starfarer.api.impl.campaign.intel.BaseIntelPlugin;
import com.fs.starfarer.api.ui.Alignment;
import com.fs.starfarer.api.ui.LabelAPI;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;
import com.fs.starfarer.api.util.Misc;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopIntelFacts;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Archon track, shared missions: this player's entry for one mission the partner's game holds, fed by
 * {@code MISSION_SET}. It shows the partner's own words for it (title, bullets and description as
 * the owner's intel drew them, see {@link CoopTextTooltip}), sits on the same intel tabs, marks the
 * same place on the map and ends when the owner's copy ends.
 *
 * <p>Nothing here runs the mission. The mission lives on the owner's game; this entry is read-only,
 * and what the partner can do for it (fight its targets, which the host credits) is described in its
 * last line.
 *
 * <p>The same class shows the partner's shared intel ({@link CoopSharedMission.Kind#INTEL},
 * {@code coop.sharedIntel}): a report, event or discovery in the owner's words, on the owner's
 * tabs, with no mission tags, no result notice and no buttons. It pays and changes nothing.
 *
 * <p><b>Save shape</b> is {@code CoopPersonBountyIntel}'s: primitive and {@code String} fields only
 * (the whole record is kept as its one-line encoding), and a {@link #STALE_DAYS} self-expire so an
 * entry left in a save that is loaded solo goes away by itself. Session teardown removes it outright.
 */
public class CoopSharedMissionIntel extends BaseIntelPlugin implements CoopIntelFacts {

    /** In-game days without a coop update before the entry ends itself. */
    public static final float STALE_DAYS = 10f;

    /** {@code listInfoParam} marker for the "the mission is over" update. Identity only. */
    public static final Object RESULT_UPDATE = new Object();

    /** The record, as {@link CoopSharedMission#encode()} wrote it. */
    private String encoded;
    private String localPlayerId;
    /** Whether this game is the host: the host cannot start a fight against the guest's targets. */
    private boolean localIsHost;
    private long lastTouchedTimestamp;
    /** Decoded {@link #encoded}; rebuilt after a load. */
    private transient CoopSharedMission record;

    public CoopSharedMissionIntel(CoopSharedMission record, String localPlayerId, boolean localIsHost) {
        this.localPlayerId = localPlayerId == null ? "" : localPlayerId;
        this.localIsHost = localIsHost;
        assign(record);
        SectorAPI sector = Global.getSector();
        if (sector != null) {
            sector.addScript(this);
        }
    }

    /** Takes the owner's values and, when the mission has just ended, tells the player how. */
    public final void update(CoopSharedMission next) {
        if (next == null) {
            return;
        }
        CoopSharedMission.Stage before = record().stage();
        assign(next);
        if (next.kind() != CoopSharedMission.Kind.INTEL && announcesResult(before, next.stage())) {
            announce();
        }
    }

    /**
     * The owner's copy left its intel without an ending this player saw (it ended and was removed
     * between two updates): the entry reads as over and fades out the way vanilla's do.
     */
    public final void markGone() {
        CoopSharedMission current = record();
        if (current.isActive()) {
            assign(current.withStage(CoopSharedMission.Stage.ENDED));
            announce();
        }
        endAfterDelay();
    }

    private void announce() {
        try {
            sendUpdateIfPlayerHasIntel(RESULT_UPDATE, false);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedMissionIntel.class, "Failed to announce a shared mission result", ex);
        }
    }

    /** Only the moment a live mission ends is news; its bullets changing are not. */
    static boolean announcesResult(CoopSharedMission.Stage before, CoopSharedMission.Stage after) {
        return before == CoopSharedMission.Stage.ACTIVE && after != null && after.isOver();
    }

    public final void touch() {
        lastTouchedTimestamp = clockTimestamp();
    }

    private void assign(CoopSharedMission next) {
        if (next == null) {
            return;
        }
        record = next;
        encoded = next.encode();
        lastTouchedTimestamp = clockTimestamp();
    }

    /** The owner's record this entry shows. */
    public final CoopSharedMission record() {
        if (record == null) {
            try {
                record = CoopSharedMission.decode(encoded == null ? "" : encoded);
            } catch (RuntimeException ex) {
                record = new CoopSharedMission("broken", "", CoopSharedMission.Kind.MISSION,
                        CoopSharedMission.Stage.ENDED, "", "", "", "", "Partner's mission", "", "", false, "", "",
                        -1, -1, 0, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), 0L);
            }
        }
        return record;
    }

    public final String missionId() {
        return record().id();
    }

    @Override
    public Map<String, Object> intelFacts() {
        CoopSharedMission r = record();
        Map<String, Object> facts = new LinkedHashMap<>();
        facts.put("missionId", r.id());
        facts.put("owner", r.ownerId());
        facts.put("kind", r.kind().name());
        facts.put("stage", r.stage().name());
        facts.put("class", r.className());
        facts.put("title", r.title());
        facts.put("daysLeft", r.daysLeft());
        facts.put("reward", r.reward());
        facts.put("targets", String.join(",", r.targetFleetIds()));
        facts.put("locked", String.join(",", r.lockedFleetIds()));
        facts.put("lines", r.bullets().size() + r.description().size());
        facts.put("subject", r.subject());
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
                CoopLog.info(CoopSharedMissionIntel.class, "Coop shared mission " + missionId()
                        + " expired: no session update in " + STALE_DAYS + " days");
                endImmediately();
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedMissionIntel.class, "Failed to advance a shared mission; ending it", ex);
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

    // ---- Rendering: the owner's words ----------------------------------------------------------

    @Override
    public String getName() {
        return record().title();
    }

    /** What the line under the title says about who holds it and where it stands. */
    static String ownerLine(CoopSharedMission.Kind kind, CoopSharedMission.Stage stage) {
        String noun = noun(kind);
        if (kind == CoopSharedMission.Kind.INTEL) {
            return stage == CoopSharedMission.Stage.ACTIVE ? "From your partner's intel" : "Over on your partner's game";
        }
        return switch (stage) {
            case ACTIVE -> "Your partner's " + noun;
            case COMPLETED -> "Completed by your partner";
            case FAILED -> "Failed on your partner's game";
            case EXPIRED -> "Ran out of time on your partner's game";
            case ENDED -> "Over on your partner's game";
        };
    }

    static String noun(CoopSharedMission.Kind kind) {
        return switch (kind) {
            case BOUNTY -> "bounty";
            case STORY -> "story mission";
            case COMMISSION -> "commission";
            case MISSION -> "mission";
            case INTEL -> "entry";
        };
    }

    @Override
    protected void addBulletPoints(TooltipMakerAPI info, ListInfoMode mode, boolean isUpdate, Color tc,
                                   float initPad) {
        CoopSharedMission r = record();
        float pad = initPad;
        if (mode != ListInfoMode.IN_DESC) {
            bullet(info);
            info.addPara(ownerLine(r.kind(), r.stage()), Misc.getGrayColor(), pad);
            pad = 0f;
            unindent(info);
        }
        if (isUpdate && getListInfoParam() == RESULT_UPDATE) {
            return;
        }
        for (CoopMissionLine line : r.bullets()) {
            drawLine(info, line, pad, tc);
            pad = 0f;
        }
    }

    @Override
    public String getSmallDescriptionTitle() {
        return getName();
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        CoopSharedMission r = record();
        float opad = 10f;
        float pad = 0f;
        if (r.description().isEmpty()) {
            for (CoopMissionLine line : r.bullets()) {
                drawLine(info, line, pad, Misc.getTextColor());
                pad = 3f;
            }
        }
        for (CoopMissionLine line : r.description()) {
            drawLine(info, line, line.kind() == CoopMissionLine.Kind.BULLET ? 0f : pad, Misc.getTextColor());
            pad = opad;
        }
        info.addPara(footer(r, localIsHost), Misc.getGrayColor(), opad);
    }

    /**
     * The last, gray line: whose it is, and what this player can do for it. The guest can fight the
     * host's targets (the host credits the battle); the host cannot start a fight against the
     * guest's, because no battle result travels from the host to the guest, so it joins the guest's.
     */
    static String footer(CoopSharedMission r, boolean localIsHost) {
        String noun = noun(r.kind());
        if (r.kind() == CoopSharedMission.Kind.INTEL) {
            return r.stage().isOver()
                    ? "A copy of your partner's intel. It is over on their game too."
                    : "A copy of your partner's intel. It runs on their game, so anything it pays or changes"
                    + " happens once, there.";
        }
        if (r.stage().isOver()) {
            return "This " + noun + " ran on your partner's game, and it is over there too.";
        }
        String base = "This " + noun + " runs on your partner's game, so its rewards are paid once, there.";
        if (!r.lockedFleetIds().isEmpty()) {
            return base + " Its story fight has to be started by your partner; join them when they do.";
        }
        if (!r.targetFleetIds().isEmpty()) {
            return localIsHost
                    ? base + " Its target is on your map; your partner starts that fight, and you can join it."
                    : base + " Its target is on your map, and a battle against it by either of you counts.";
        }
        return base + " Its other steps (talking to people, delivering cargo, going places) are your"
                + " partner's to take.";
    }

    /** One owner line the way vanilla drew it: bullets as bullets, headings as headings. */
    private void drawLine(TooltipMakerAPI info, CoopMissionLine line, float pad, Color tc) {
        try {
            LabelAPI label;
            switch (line.kind()) {
                case TITLE, HEADING -> {
                    FactionAPI faction = getFactionForUIColors();
                    label = faction == null
                            ? info.addSectionHeading(line.text(), Alignment.MID, pad)
                            : info.addSectionHeading(line.text(), faction.getBaseUIColor(), faction.getDarkUIColor(),
                            Alignment.MID, pad);
                }
                case BULLET -> {
                    bullet(info);
                    label = info.addPara(line.text(), tc, pad);
                    unindent(info);
                }
                default -> label = info.addPara(line.text(), tc, pad);
            }
            if (label != null && !line.highlights().isEmpty() && line.kind() != CoopMissionLine.Kind.HEADING
                    && line.kind() != CoopMissionLine.Kind.TITLE) {
                label.setHighlight(line.highlights().toArray(new String[0]));
                label.setHighlightColor(Misc.getHighlightColor());
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopSharedMissionIntel.class, "Failed to draw one shared mission line", ex);
        }
    }

    @Override
    public String getSortString() {
        return record().title();
    }

    @Override
    public String getIcon() {
        String icon = record().icon();
        if (!icon.isEmpty()) {
            return icon;
        }
        try {
            return Global.getSettings().getSpriteName("intel", "fleet_log");
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    @Override
    public float getTimeRemainingFraction() {
        int percent = record().timeLeftPercent();
        return percent < 0 ? super.getTimeRemainingFraction() : percent / 100f;
    }

    @Override
    public Set<String> getIntelTags(SectorMapAPI map) {
        Set<String> tags = super.getIntelTags(map);
        CoopSharedMission r = record();
        for (String tag : r.tags()) {
            if (!Tags.INTEL_NEW.equals(tag) && !Tags.INTEL_IMPORTANT.equals(tag)) {
                tags.add(tag);
            }
        }
        switch (r.kind()) {
            case BOUNTY -> tags.add(Tags.INTEL_BOUNTY);
            case STORY -> tags.add(Tags.INTEL_STORY);
            case COMMISSION -> tags.add(Tags.INTEL_COMMISSION);
            case MISSION -> {
                tags.add(Tags.INTEL_MISSIONS);
                tags.add(Tags.INTEL_ACCEPTED);
            }
            case INTEL -> {
                // The owner's own tabs (copied above) are where it belongs; never a mission tab.
                tags.remove(Tags.INTEL_MISSIONS);
                tags.remove(Tags.INTEL_ACCEPTED);
                tags.remove(Tags.INTEL_BOUNTY);
                tags.remove(Tags.INTEL_STORY);
                tags.remove(Tags.INTEL_COMMISSION);
            }
        }
        tags.add(coop.ui.CoopSessionIntel.TAG_COOP);
        if (!r.factionId().isEmpty()) {
            tags.add(r.factionId());
        }
        return tags;
    }

    @Override
    public FactionAPI getFactionForUIColors() {
        try {
            SectorAPI sector = Global.getSector();
            String id = record().factionId();
            FactionAPI faction = sector == null || id.isEmpty() ? null : sector.getFaction(id);
            return faction == null ? super.getFactionForUIColors() : faction;
        } catch (RuntimeException | LinkageError ex) {
            return super.getFactionForUIColors();
        }
    }

    /**
     * The owner's map marker: the same entity (markets, planets and stations share ids across the two
     * games), the partner fleet's mirror when it was a fleet, or the system it was in.
     */
    @Override
    public SectorEntityToken getMapLocation(SectorMapAPI map) {
        try {
            SectorAPI sector = Global.getSector();
            CoopSharedMission r = record();
            if (sector == null || r.mapEntityId().isEmpty()) {
                return null;
            }
            SectorEntityToken entity = sector.getEntityById(r.mapEntityId());
            if (entity != null) {
                return entity;
            }
            SectorEntityToken center = r.mapLocationId().isEmpty() ? null : sector.getEntityById(r.mapLocationId());
            CampaignFleetAPI mirror = findMirror(center == null ? null : center.getContainingLocation(), r.mapEntityId());
            if (mirror != null) {
                return mirror;
            }
            return center;
        } catch (RuntimeException | LinkageError ex) {
            return null;
        }
    }

    /**
     * The local copy of one of the owner's fleets: the host's fleets are mirrored on the guest under
     * their own id, the guest's on the host under {@code guest:<id>}.
     */
    static CampaignFleetAPI findMirror(LocationAPI where, String ownerFleetId) {
        if (where == null || ownerFleetId == null || ownerFleetId.isEmpty()) {
            return null;
        }
        String guestId = coop.compat.quests.CoopGuestQuestFleets.ID_PREFIX + ownerFleetId;
        for (CampaignFleetAPI fleet : where.getFleets()) {
            String tag = mirrorId(fleet);
            if (ownerFleetId.equals(tag) || guestId.equals(tag)) {
                return fleet;
            }
        }
        return null;
    }

    static String mirrorId(CampaignFleetAPI fleet) {
        if (fleet == null) {
            return "";
        }
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        if (memory == null || !memory.contains(CoopMirrorTags.NPC_MIRROR_TAG)) {
            return "";
        }
        Object value = memory.get(CoopMirrorTags.NPC_MIRROR_TAG);
        return value == null ? "" : String.valueOf(value);
    }
}
