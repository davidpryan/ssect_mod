package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.impl.campaign.intel.misc.SupportFleetIntel;
import com.fs.starfarer.api.impl.campaign.rulecmd.salvage.MiscCMD;
import com.fs.starfarer.api.ui.SectorMapAPI;
import com.fs.starfarer.api.ui.TooltipMakerAPI;

import java.util.List;

/**
 * The guest's stand-in for one support fleet on the host's game (Archon track,
 * {@code coop.guestSupportFleets}; {@link CoopSupportFleets}).
 *
 * <p>It is a {@link SupportFleetIntel} so the game's own code finds it: {@code MiscCMD}'s follow, hold
 * and extend commands look the conversation's fleet up with {@code SupportFleetIntel.getFleetIntel},
 * which walks every intel of that class and compares {@link #getFleet()}, here the guest's mirror of
 * the host's fleet. Those orders are queued for the host ({@link CoopSupportFleets#queueOrder}) instead
 * of steering the mirror, which only shows where the host's fleet is. Everything the vanilla intel
 * reads from its route comes from the host's entry instead, and {@link #advance} does nothing: the
 * host's game runs the fleet.
 *
 * <p>The guest's save keeps it with the last entry the host sent; the next set from the host updates
 * or ends it.
 */
public class CoopRemoteSupportFleetIntel extends SupportFleetIntel {

    private String coopId;
    private String entryLine = "";
    private transient CoopSupportFleetEntry entry;
    private transient CampaignFleetAPI mirror;

    public CoopRemoteSupportFleetIntel(StarSystemAPI dest, MiscCMD.SupportFleetType type,
                                       MiscCMD.SupportFleetSize size, CoopSupportFleetEntry first) {
        super(null, dest, type, size);
        this.coopId = first == null ? "" : first.id();
        update(first);
    }

    public String coopId() {
        return coopId == null ? "" : coopId;
    }

    /** The host's latest entry for this fleet. */
    public CoopSupportFleetEntry entry() {
        if (entry == null) {
            entry = CoopSupportFleetEntry.decode(entryLine);
            if (entry == null) {
                entry = new CoopSupportFleetEntry(coopId(), false, "", "", CoopSupportFleetEntry.Phase.IDLE, "",
                        0f, 0f, 0f, "", "", "", "", false, null);
            }
        }
        return entry;
    }

    void update(CoopSupportFleetEntry next) {
        if (next == null) {
            return;
        }
        entry = next;
        entryLine = next.encode();
    }

    void setMirror(CampaignFleetAPI fleet) {
        mirror = fleet;
    }

    CampaignFleetAPI mirror() {
        return mirror;
    }

    private CoopSupportFleetEntry.Phase phase() {
        return entry().phase();
    }

    @Override
    public void advance(float amount) {
        // The host's game runs the fleet; the host's next set updates this entry.
    }

    @Override
    public boolean intelIsInControl() {
        return phase().inControl() && mirror != null;
    }

    @Override
    public void extendOpTime() {
        CoopSupportFleets.queueOrder(coopId(), CoopSupportFleets.Order.EXTEND);
    }

    @Override
    public void giveFollowAssignment() {
        CoopSupportFleets.queueOrder(coopId(), CoopSupportFleets.Order.FOLLOW);
        // Until the host's set comes back, answer the conversation as the host's game will.
        update(withFollow(entry().withPhase(CoopSupportFleetEntry.Phase.FOLLOWING)));
    }

    @Override
    public void giveStayAssignment() {
        CoopSupportFleets.queueOrder(coopId(), CoopSupportFleets.Order.STAY);
        update(entry().withPhase(CoopSupportFleetEntry.Phase.STAYING));
    }

    private static CoopSupportFleetEntry withFollow(CoopSupportFleetEntry e) {
        return new CoopSupportFleetEntry(e.id(), e.guestOwned(), e.type(), e.size(), e.phase(), e.fleetId(),
                e.etaDays(), e.waitDays(), e.opDays(), e.destSystemId(), e.destName(), e.sourceMarketId(),
                e.sourceName(), true, e.memory());
    }

    @Override
    protected void cleanUpSupportFleetRoute(CampaignFleetAPI fleet) {
        // There is no route on this game.
    }

    @Override
    public float getETA() {
        return entry().etaDays();
    }

    @Override
    public float getWaitTimeRemaining() {
        return entry().waitDays();
    }

    @Override
    public boolean isOrganizing() {
        return phase() == CoopSupportFleetEntry.Phase.ORGANIZING;
    }

    @Override
    public boolean isTraveling() {
        return phase() == CoopSupportFleetEntry.Phase.TRAVELING;
    }

    @Override
    public boolean isWaiting() {
        return phase() == CoopSupportFleetEntry.Phase.WAITING;
    }

    @Override
    public boolean isReturning() {
        return phase() == CoopSupportFleetEntry.Phase.RETURNING;
    }

    @Override
    public boolean isFollowing() {
        return phase() == CoopSupportFleetEntry.Phase.FOLLOWING;
    }

    @Override
    public boolean isStaying() {
        return phase() == CoopSupportFleetEntry.Phase.STAYING;
    }

    @Override
    public CampaignFleetAPI getFleet() {
        return mirror;
    }

    @Override
    protected void addBulletPoints(TooltipMakerAPI info, IntelInfoPlugin.ListInfoMode mode) {
        List<String> lines = CoopSupportFleets.describe(entry());
        if (lines.isEmpty()) {
            return;
        }
        bullet(info);
        info.addPara(lines.get(0), 3f);
        unindent(info);
    }

    @Override
    public void createSmallDescription(TooltipMakerAPI info, float width, float height) {
        float pad = 10f;
        for (String line : CoopSupportFleets.describe(entry())) {
            info.addPara(line, pad);
        }
        info.addPara("This fleet runs on the host's game. Its orders and its resupply come from its own"
                + " conversation, as in single player.", pad);
    }

    @Override
    public SectorEntityToken getMapLocation(SectorMapAPI map) {
        if (mirror != null) {
            return mirror;
        }
        return dest == null ? null : dest.getCenter();
    }
}
