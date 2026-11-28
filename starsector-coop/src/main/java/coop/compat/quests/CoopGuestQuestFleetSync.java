package coop.compat.quests;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.listeners.FleetEventListener;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import coop.config.CoopOptionsPolicy;
import coop.fleet.CoopFleetMirror;
import coop.fleet.CoopFleetMirrorRegistry;
import coop.fleet.CoopFleetSnapshotFactory;
import coop.fleet.CoopLocations;
import coop.fleet.CoopMirrorTags;
import coop.fleet.CoopNpcFleetSetSnapshot;
import coop.fleet.CoopNpcFleetSnapshot;
import coop.fleet.CoopNpcMirror;
import coop.fleet.CoopSensorSync;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Engine half of the guest's own quests and bounties ({@link CoopGuestQuestFleets} holds the rules).
 *
 * <ul>
 *   <li><b>Guest sweep:</b> {@link #keepLocal} is the suppressor's exception. A fleet it keeps is
 *       stamped {@link CoopGuestQuestFleets#OWNED_FLAG}.</li>
 *   <li><b>Guest publish:</b> {@link #tickGuest} sends the owned fleets once a second as an
 *       {@code NPC_FLEET_SET} going the other way, ids prefixed {@code guest:}, built from the same
 *       snapshot pieces the host's replicator uses.</li>
 *   <li><b>Host:</b> {@link #applyFromGuest} keeps a second mirror registry, separate from anything
 *       the host simulates. Its mirrors carry the NPC mirror tag, so the host's own replicator skips
 *       them (no echo back to the guest) and the load-time orphan sweep removes any a save caught.
 *       {@link #tickHost} keeps every one of them unengageable: the target passed to the shield pass
 *       is always null, so the host can neither attack a guest's quest fleet nor be pulled into a
 *       fight with it. The guest's own battle is where the quest is decided; the host joins it with
 *       Fight Alongside.</li>
 * </ul>
 */
public final class CoopGuestQuestFleetSync {

    /** Sends one encoded set to the host (the pump stamps it with session, seq and stream time). */
    public interface Wire {
        void sendSet(String encodedSet);
    }

    private final CoopGuestQuestFleets core = new CoopGuestQuestFleets();
    private final CoopFleetMirrorRegistry hostMirrors;
    private final LongSupplier clockMillis;
    private double newestSampleSeconds = Double.NaN;
    private long newestReceivedAtMillis;

    public CoopGuestQuestFleetSync(LongSupplier clockMillis) {
        this(CoopFleetMirror::new, clockMillis);
    }

    /** Tests: headless mirrors, since a real one spawns an engine fleet. */
    public CoopGuestQuestFleetSync(Supplier<? extends CoopNpcMirror> mirrorFactory, LongSupplier clockMillis) {
        this.clockMillis = clockMillis;
        this.hostMirrors = new CoopFleetMirrorRegistry(mirrorFactory, clockMillis);
    }

    public static boolean enabled() {
        try {
            return coop.config.CoopArchonMode.on(CoopOptionsPolicy.active(), CoopGuestQuestFleets.KEY);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    // ---- Guest ------------------------------------------------------------------------------

    /** The suppressor's exception: true keeps a fleet the sweep would otherwise remove. */
    public boolean keepLocal(CampaignFleetAPI fleet, CampaignFleetAPI player) {
        if (fleet == null || !enabled()) {
            return false;
        }
        if (fleet != player && core.owns(fleet.getId())) {
            // Sweep fast path: an owned fleet is asked about four times a second.
            return true;
        }
        CoopGuestQuestFleets.FleetFacts facts;
        try {
            facts = factsOf(fleet, player);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
        CoopGuestQuestFleets.Verdict verdict = core.judge(facts);
        if (verdict == CoopGuestQuestFleets.Verdict.NEWLY_OWNED) {
            try {
                fleet.getMemoryWithoutUpdate().set(CoopGuestQuestFleets.OWNED_FLAG, true);
            } catch (RuntimeException ignored) {
                // Still owned for this session; only the stamp across a reload is lost.
            }
            CoopLog.info(CoopGuestQuestFleetSync.class, "Coop guest quest fleet kept: " + fleet.getName()
                    + " (" + fleet.getId() + ", " + (fleet.getFaction() == null ? "?" : fleet.getFaction().getId())
                    + (facts.missionImportant() ? ", mission-important" : "")
                    + (facts.listenedByIntel() ? ", watched by intel" : "") + ")");
        }
        return verdict != CoopGuestQuestFleets.Verdict.NOT_OWNED;
    }

    static CoopGuestQuestFleets.FleetFacts factsOf(CampaignFleetAPI fleet, CampaignFleetAPI player) {
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        boolean mirror = memory != null && (memory.getBoolean(CoopMirrorTags.PLAYER_MIRROR_TAG)
                || memory.contains(CoopMirrorTags.NPC_MIRROR_TAG));
        boolean important = memory != null && memory.getBoolean(MemFlags.ENTITY_MISSION_IMPORTANT);
        boolean marked = memory != null && (memory.getBoolean(CoopGuestQuestFleets.OWNED_FLAG)
                || memory.getBoolean(CoopGuestQuestFleets.OPT_IN_FLAG));
        return new CoopGuestQuestFleets.FleetFacts(fleet.getId(), fleet == player, fleet.isStationMode(),
                mirror, coop.ambient.CoopLightBridge.isEncounterFleet(fleet), important,
                listenedByIntel(fleet), marked);
    }

    private static boolean listenedByIntel(CampaignFleetAPI fleet) {
        List<FleetEventListener> listeners = fleet.getEventListeners();
        if (listeners == null) {
            return false;
        }
        for (FleetEventListener listener : listeners) {
            if (listener instanceof IntelInfoPlugin) {
                return true;
            }
        }
        return false;
    }

    /** Guest, every frame while the session streams: sends the owned fleets when it is time. */
    public void tickGuest(SectorAPI sector, Wire wire) {
        if (sector == null || wire == null || !enabled()) {
            return;
        }
        long now = clockMillis.getAsLong();
        if (!core.shouldSend(!core.owned().isEmpty(), now)) {
            return;
        }
        List<CoopNpcFleetSnapshot> fleets = new ArrayList<>();
        Set<String> present = new HashSet<>();
        CoopLocations.forEach(sector, loc -> collectOwned(loc, fleets, present));
        core.retainPresent(present);
        CoopNpcFleetSetSnapshot set = CoopNpcFleetSetSnapshot.create(fleets);
        wire.sendSet(set.encode());
        core.noteSent(!fleets.isEmpty(), now);
    }

    private void collectOwned(LocationAPI loc, List<CoopNpcFleetSnapshot> out, Set<String> present) {
        List<CampaignFleetAPI> fleets = loc.getFleets();
        if (fleets == null) {
            return;
        }
        for (CampaignFleetAPI fleet : fleets) {
            if (fleet == null || !core.owns(fleet.getId())) {
                continue;
            }
            present.add(fleet.getId());
            try {
                out.add(snapshot(fleet, loc));
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopGuestQuestFleetSync.class, "Coop could not capture guest quest fleet "
                        + fleet.getId(), ex);
            }
        }
    }

    private static CoopNpcFleetSnapshot snapshot(CampaignFleetAPI fleet, LocationAPI loc) {
        return CoopNpcFleetSnapshot.create(
                CoopGuestQuestFleets.wireId(fleet.getId()),
                fleet.getFaction() == null ? "" : fleet.getFaction().getId(),
                fleet.getName() == null ? "" : fleet.getName(),
                CoopLocations.keyOf(loc),
                fleet.getLocation().x, fleet.getLocation().y,
                fleet.getVelocity() == null ? 0f : fleet.getVelocity().x,
                fleet.getVelocity() == null ? 0f : fleet.getVelocity().y,
                fleet.isTransponderOn(),
                CoopSensorSync.capture(fleet),
                // The host's tooltip line: the guest's AI state is not on the wire, so name the owner.
                "the partner's quest",
                CoopFleetSnapshotFactory.captureMembersWithoutOfficers(fleet));
    }

    // ---- Host -------------------------------------------------------------------------------

    /** Host: one set from the guest. {@code sampleSeconds} is the guest's stream time at capture. */
    public void applyFromGuest(String encodedSet, double sampleSeconds) {
        if (!enabled()) {
            if (hostMirrors.size() > 0) {
                hostMirrors.disposeAll();
            }
            return;
        }
        CoopNpcFleetSetSnapshot set = CoopGuestQuestFleets.acceptedFromGuest(
                CoopNpcFleetSetSnapshot.decode(encodedSet == null ? "" : encodedSet));
        int before = hostMirrors.size();
        hostMirrors.applySet(set, sampleSeconds);
        newestSampleSeconds = sampleSeconds;
        newestReceivedAtMillis = clockMillis.getAsLong();
        if (hostMirrors.size() != before) {
            CoopLog.info(CoopGuestQuestFleetSync.class, "Coop guest quest fleets on the host: "
                    + hostMirrors.size() + " " + hostMirrors.fleetIds());
        }
    }

    /** Host, every frame while the session streams: draws the mirrors and keeps them unengageable. */
    public void tickHost() {
        if (hostMirrors.size() == 0) {
            return;
        }
        if (!enabled()) {
            // Policy turned off mid-session: the guest stops sending, so nothing else would clear them.
            hostMirrors.disposeAll();
            return;
        }
        long now = clockMillis.getAsLong();
        hostMirrors.advanceMotion(CoopGuestQuestFleets.hostCursorSeconds(newestSampleSeconds,
                newestReceivedAtMillis, now));
        // Null target: unlike the guest's pass over the host's mirrors, no shield is ever lowered.
        hostMirrors.assertEngagementShields(null, now);
    }

    // ---- Session edges ----------------------------------------------------------------------

    /** Fresh session or resume: the guest sends its set at once. Owned fleets stay the guest's. */
    public void sessionStarted() {
        core.rearm();
    }

    /** The transport discarded a queued set: send the next one at once rather than on the timer. */
    public void forceResend() {
        core.rearm();
    }

    /** Session really over: the host drops its mirrors; the guest keeps its fleets. */
    public void sessionEnded() {
        hostMirrors.disposeAll();
        newestSampleSeconds = Double.NaN;
        core.rearm();
    }

    public int hostMirrorCountForTest() {
        return hostMirrors.size();
    }

    CoopGuestQuestFleets coreForTest() {
        return core;
    }
}
