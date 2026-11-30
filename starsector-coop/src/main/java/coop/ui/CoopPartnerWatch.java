package coop.ui;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.StarSystemAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.util.Misc;
import coop.combat.CoopBattleBridge;
import coop.combat.CoopBattleStatus;
import coop.config.CoopOptionsRegistry;
import coop.config.CoopOptionsStore;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopLocations;
import coop.fleet.CoopMirrorTags;
import coop.net.CoopNetPump;
import coop.util.CoopLog;
import org.json.JSONException;
import org.json.JSONObject;
import org.lwjgl.util.vector.Vector2f;

import java.awt.Color;
import java.util.List;

/**
 * Archon track: watches the partner a few times a second for the small campaign helpers - the
 * partner line under the link HUD ({@link CoopLinkHud}), the off-screen arrow
 * ({@link CoopPartnerArrow}), the "Coop Partner" intel entry ({@link CoopPartnerIntel}) - and posts
 * the two arrival notices {@link CoopPartnerLog} allows.
 *
 * <p>Everything the helpers draw comes from here, read on one 400 ms tick: the partner's mirror fleet
 * (found through {@link CoopGuestMirrorHandle}, which holds the mirror of the other player on either
 * role, with a throttled scan behind it), the battle bridge's view of the partner's battle, and the
 * pump's {@link CoopPartnerSignals}. Readers get the last {@link #current()} snapshot and the fleet it
 * was read from; nothing on a render path ever searches the sector.
 *
 * <p>Transient (installed on every load, never saved) and cosmetic: the first throwable switches the
 * watch off for the session after one log line, and the helpers then simply show nothing.
 */
public final class CoopPartnerWatch implements EveryFrameScript {

    /** How often the partner is re-read, wall clock. */
    static final long REFRESH_MILLIS = 400L;
    /** How often a missing mirror is searched for across the sector. */
    static final long RESCAN_MILLIS = 2_000L;

    /** The arrival notices' colour: the HUD's acknowledgement blue, not a warning colour. */
    static final Color NOTICE_COLOR = new Color(150, 200, 255);

    /**
     * Which helpers are on, from the four client options (all default on). Re-read on every tick, so
     * a change on the Coop Options page applies within half a second.
     */
    public record Toggles(boolean line, boolean arrow, boolean intel, boolean notices) {
        public static final Toggles ALL_ON = new Toggles(true, true, true, true);
    }

    private static volatile CoopPartnerStatus current;
    private static volatile CampaignFleetAPI currentFleet;
    private static volatile Toggles toggles = Toggles.ALL_ON;
    private static final CoopPartnerLog LOG = new CoopPartnerLog();

    private final CoopNetPump pump;
    private long nextRefreshAtMillis;
    private long nextScanAtMillis;
    private CampaignFleetAPI cachedMirror;
    /** The last reading that located the partner: the "before" of a jump. */
    private CoopPartnerStatus lastLocated;
    private CoopPartnerStatus.Activity lastActivity = CoopPartnerStatus.Activity.NONE;
    /** The enemy of the partner's battle while it runs, for the log line when it ends. */
    private String lastBattleEnemy = "";
    /** False until the first live reading, which sets the baseline and announces nothing. */
    private boolean primed;
    private boolean disabled;

    private CoopPartnerWatch(CoopNetPump pump) {
        this.pump = pump;
    }

    /** Installs one watch for this load, replacing any earlier one, and empties the log. */
    public static void install(SectorAPI sector, CoopNetPump pump) {
        if (sector == null || pump == null) {
            return;
        }
        resetShared();
        try {
            sector.removeTransientScriptsOfClass(CoopPartnerWatch.class);
            sector.addTransientScript(new CoopPartnerWatch(pump));
        } catch (Exception | LinkageError ex) {
            CoopLog.warn(CoopPartnerWatch.class, "Coop could not install the partner watch", ex);
        }
    }

    /** The newest reading, or null with no live session (or before the first tick). */
    public static CoopPartnerStatus current() {
        return current;
    }

    /** The partner's mirror fleet behind {@link #current()}, or null when it is not located. */
    public static CampaignFleetAPI currentFleet() {
        CampaignFleetAPI fleet = currentFleet;
        CoopPartnerStatus status = current;
        return status == null || !status.located() ? null : fleet;
    }

    public static Toggles toggles() {
        return toggles;
    }

    /** The partner's recent moves, newest first. */
    public static List<CoopPartnerLog.Entry> log() {
        return LOG.entries();
    }

    /** What the test bridge's {@code archon} verb reports, so a run can assert the helpers' input. */
    public static JSONObject bridgeJson() throws JSONException {
        JSONObject out = new JSONObject();
        Toggles on = toggles;
        out.put("line", on.line());
        out.put("arrow", on.arrow());
        out.put("intel", on.intel());
        out.put("notices", on.notices());
        CoopPartnerStatus status = current;
        out.put("live", status != null);
        if (status != null) {
            out.put("name", status.name());
            out.put("located", status.located());
            out.put("location", status.locationName());
            out.put("sameLocation", status.sameLocation());
            out.put("distance", status.distance());
            out.put("bearing", status.bearingDegrees());
            out.put("activity", status.activity().name());
            out.put("travel", status.travel());
            out.put("hudLine", status.hudLine(CoopHudState.SEPARATOR_PIPE));
            out.put("arrowLabel", status.arrowLabel(CoopHudState.SEPARATOR_PIPE));
        }
        out.put("logSize", LOG.entries().size());
        return out;
    }

    /**
     * Game load (#58): the reading belongs to the game that just ended. {@link #install} resets it
     * too, but only runs when the new load's pump starts, while the partner arrow and the partner
     * intel entry are installed on every load and read this. Never throws.
     */
    public static void clearForGameLoad() {
        resetShared();
    }

    /** Test seam: a reading as a tick would leave it. */
    static void setReadingForTest(CoopPartnerStatus status, CampaignFleetAPI fleet) {
        current = status;
        currentFleet = fleet;
    }

    static void resetShared() {
        current = null;
        currentFleet = null;
        toggles = Toggles.ALL_ON;
        LOG.clear();
    }

    @Override
    public boolean isDone() {
        return false;
    }

    @Override
    public boolean runWhilePaused() {
        return true;
    }

    @Override
    public void advance(float amount) {
        if (disabled) {
            return;
        }
        try {
            tick(System.currentTimeMillis());
        } catch (Throwable ex) {
            disabled = true;
            current = null;
            currentFleet = null;
            CoopLog.warn(CoopPartnerWatch.class, "Coop partner watch failed and is off for this session", ex);
        }
    }

    private void tick(long now) {
        if (now < nextRefreshAtMillis) {
            return;
        }
        nextRefreshAtMillis = now + REFRESH_MILLIS;
        toggles = readToggles();
        if (Global.getCurrentState() != GameState.CAMPAIGN) {
            // A battle or the title screen: keep the last reading, the campaign is not drawn anyway.
            return;
        }
        SectorAPI sector = Global.getSector();
        if (sector == null) {
            endSession();
            return;
        }
        CoopPartnerSignals signals = pump.partnerSignals(sector.isPaused());
        if (signals == null || !signals.live()) {
            endSession();
            return;
        }
        CampaignFleetAPI me = sector.getPlayerFleet();
        CampaignFleetAPI partner = findMirror(sector, me, now);
        CoopPartnerStatus status = read(signals, me, partner);

        if (primed) {
            LocationAPI mine = me == null ? null : me.getContainingLocation();
            String myKey = mine == null ? "" : String.valueOf(CoopLocations.keyOf(mine));
            boolean myInSystem = mine != null && !mine.isHyperspace();
            List<CoopPartnerLog.Event> events = CoopPartnerLog.diff(lastLocated, status, lastActivity,
                    lastBattleEnemy, battleOutcome(), myKey, myInSystem);
            if (!events.isEmpty()) {
                String date = dateString(sector);
                for (CoopPartnerLog.Event event : events) {
                    LOG.add(date, event.line());
                    if (toggles.notices() && !event.feedLine().isEmpty() && LOG.allowFeed(event.feedLine(), now)) {
                        CoopFeed.post(event.feedLine(), NOTICE_COLOR);
                    }
                }
            }
        }
        primed = true;
        if (status.located()) {
            lastLocated = status;
        }
        lastActivity = status.activity();
        if (status.activity() == CoopPartnerStatus.Activity.IN_BATTLE) {
            if (!status.activityDetail().isEmpty()) {
                lastBattleEnemy = status.activityDetail();
            }
        } else {
            lastBattleEnemy = "";
        }
        currentFleet = status.located() ? partner : null;
        current = status;
    }

    private void endSession() {
        current = null;
        currentFleet = null;
        cachedMirror = null;
        lastLocated = null;
        lastActivity = CoopPartnerStatus.Activity.NONE;
        lastBattleEnemy = "";
        primed = false;
    }

    // ---- reading the partner -----------------------------------------------------------------------

    private static CoopPartnerStatus read(CoopPartnerSignals signals, CampaignFleetAPI me,
                                          CampaignFleetAPI partner) {
        String name = signals.partnerName();
        CoopPartnerStatus.Activity activity = CoopPartnerStatus.Activity.NONE;
        String detail = "";
        String score = "";
        CoopBattleBridge bridge = CoopBattleBridge.active();
        if (bridge != null && bridge.isRemoteBattleActive()) {
            activity = CoopPartnerStatus.Activity.IN_BATTLE;
            detail = bridge.remoteBattleEnemy();
            score = score(bridge.remoteStatus());
        } else if (!signals.interaction().isEmpty()) {
            activity = CoopPartnerStatus.dialogActivity(signals.interactionId());
            detail = signals.interaction();
        } else {
            activity = CoopPartnerStatus.activityFromPauseHolder(signals.role(), signals.pauseHolder());
        }

        LocationAPI theirs = partner == null ? null : partner.getContainingLocation();
        LocationAPI mine = me == null ? null : me.getContainingLocation();
        if (theirs == null || mine == null) {
            return CoopPartnerStatus.unlocated(name, activity, detail, score);
        }
        boolean same = theirs == mine;
        Vector2f from = same ? me.getLocation() : me.getLocationInHyperspace();
        Vector2f to = same ? partner.getLocation() : partner.getLocationInHyperspace();
        float distance = 0f;
        float bearing = 0f;
        if (from != null && to != null) {
            float dx = to.x - from.x;
            float dy = to.y - from.y;
            distance = (float) Math.sqrt(dx * dx + dy * dy);
            bearing = CoopPartnerStatus.bearing(from.x, from.y, to.x, to.y);
            if (!same) {
                distance /= unitsPerLightYear();
            }
        }
        int ships = 0;
        int points = 0;
        if (partner.getFleetData() != null) {
            ships = partner.getFleetData().getNumMembers();
        }
        points = partner.getFleetPoints();
        return new CoopPartnerStatus(name, true, String.valueOf(CoopLocations.keyOf(theirs)),
                locationName(theirs), theirs.isHyperspace(), same, distance, bearing, activity, detail,
                score, ships, points, coop.fleet.CoopPartnerTravel.describe(signals.travel()));
    }

    /** How the partner's last battle ended, as the bridge words it, or "". */
    private static String battleOutcome() {
        CoopBattleBridge bridge = CoopBattleBridge.active();
        return bridge == null ? "" : bridge.lastRemoteBattleOutcome();
    }

    static String locationName(LocationAPI location) {
        if (location == null) {
            return "";
        }
        if (location.isHyperspace()) {
            return "hyperspace";
        }
        if (location instanceof StarSystemAPI system) {
            String base = system.getBaseName();
            if (base != null && !base.isBlank()) {
                return base.trim();
            }
        }
        String name = location.getName();
        return name == null ? "" : name.trim();
    }

    private static String score(CoopBattleStatus status) {
        if (status == null) {
            return "";
        }
        List<CoopBattleStatus.ShipRecord> own = status.ownShips();
        List<CoopBattleStatus.ShipRecord> enemy = status.enemyShips();
        return CoopPartnerStatus.battleScore(alive(own), own.size(), alive(enemy), enemy.size());
    }

    private static int alive(List<CoopBattleStatus.ShipRecord> ships) {
        int count = 0;
        for (CoopBattleStatus.ShipRecord ship : ships) {
            if (ship.state() == CoopBattleStatus.ShipState.ALIVE) {
                count++;
            }
        }
        return count;
    }

    private static float unitsPerLightYear() {
        try {
            float units = Misc.getUnitsPerLightYear();
            return units > 0f ? units : 2000f;
        } catch (RuntimeException | LinkageError ex) {
            return 2000f;
        }
    }

    private static String dateString(SectorAPI sector) {
        try {
            return sector.getClock() == null ? "" : sector.getClock().getShortDate();
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    // ---- finding the mirror ------------------------------------------------------------------------

    /**
     * The partner's mirror fleet: the cached one while it is still in the world, else the published
     * handle, else (at most every {@link #RESCAN_MILLIS}) one scan of every location.
     */
    private CampaignFleetAPI findMirror(SectorAPI sector, CampaignFleetAPI me, long now) {
        if (isLiveMirror(cachedMirror, me)) {
            return cachedMirror;
        }
        cachedMirror = null;
        CampaignFleetAPI published = CoopGuestMirrorHandle.current();
        if (isLiveMirror(published, me)) {
            cachedMirror = published;
            return published;
        }
        if (now < nextScanAtMillis) {
            return null;
        }
        nextScanAtMillis = now + RESCAN_MILLIS;
        for (LocationAPI location : CoopLocations.all(sector)) {
            if (location == null || location.getFleets() == null) {
                continue;
            }
            for (CampaignFleetAPI fleet : location.getFleets()) {
                if (isLiveMirror(fleet, me)) {
                    cachedMirror = fleet;
                    return fleet;
                }
            }
        }
        return null;
    }

    private static boolean isLiveMirror(CampaignFleetAPI fleet, CampaignFleetAPI me) {
        if (fleet == null || fleet == me || !fleet.isAlive() || fleet.getContainingLocation() == null) {
            return false;
        }
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        return memory != null && memory.getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG);
    }

    // ---- options -----------------------------------------------------------------------------------

    static Toggles readToggles() {
        return readToggles(CoopOptionsStore.system());
    }

    /** The four switches; a store that cannot be read leaves every helper on. */
    static Toggles readToggles(CoopOptionsStore store) {
        try {
            return new Toggles(store.bool(CoopOptionsRegistry.PARTNER_HUD_LINE),
                    store.bool(CoopOptionsRegistry.PARTNER_ARROW),
                    store.bool(CoopOptionsRegistry.PARTNER_INTEL),
                    store.bool(CoopOptionsRegistry.PARTNER_NOTICES));
        } catch (Exception | LinkageError ex) {
            return Toggles.ALL_ON;
        }
    }
}
