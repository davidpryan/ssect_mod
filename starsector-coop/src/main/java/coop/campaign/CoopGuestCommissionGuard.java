package coop.campaign;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.MemFlags;
import com.fs.starfarer.api.impl.campaign.intel.FactionCommissionIntel;

import coop.util.CoopLog;

/**
 * Guest backstop: retires any faction commission the guest's own engine is running.
 *
 * <p>In co-op the commission belongs to the host. The host's {@code FactionCommissionIntel} pays
 * the salary into the shared wallet and settles commission bounties for both players, and
 * {@link CoopCommissionSync} mirrors the one key the guest's engine reads ({@code $fcm_faction}).
 * The mod's {@code rules.csv} removes the sign and resign options on the guest, which closes every
 * dialog path. It does not close the one path that is not a dialog: a Nexerelin new game with a
 * faction start calls {@code NexUtilsFaction.grantCommission} during sector setup, on both
 * computers. Left alone, the guest would run a second commission: a second salary that the shared
 * wallet copies to the host, its own commission bounties on top of the host's, and its own
 * reputation clean-up when it ends. Old saves made before the dialog gate existed can carry one too.
 *
 * <p>So on a guest, every few seconds, any commission intel that is still live is taken down
 * quietly: its listener and script are removed, the intel is ended and dropped from the intel
 * screen, and {@code $fcm_event} is cleared if it points at it. Deliberately <em>not</em> done:
 * {@code endMission}, {@code undoAllRepChanges} and {@code ListenerUtil.reportCommissionEnded}.
 * Reputation is the host's (the guest's own changes are forwarded to it and the host's snapshot
 * overwrites the guest's), so a local "undo" would only send noise. {@code $fcm_faction} is then put
 * back to whatever the host last sent, or cleared if nothing has arrived yet: the host's
 * once-per-session baseline will set it when it lands.
 *
 * <p>The decision is here and testable; {@link #liveEngine()} is the only part that touches the game.
 */
public final class CoopGuestCommissionGuard {

    /** How often the guest looks. Cheap, but a commission can only appear at a new game or a load. */
    public static final long POLL_INTERVAL_MILLIS = 2000L;

    /** What the guard reads and writes, so the decision logic runs in tests without a sector. */
    public interface Engine {

        /** Every commission intel this engine is running and that has not ended. */
        List<Object> liveCommissions();

        /** The commission's faction id, for the log and the notice. */
        String factionIdOf(Object commission);

        /** The faction's display name for the notice, or the id when there is none. */
        String factionNameOf(String factionId);

        /** Removes the commission's listener and script, ends it, clears {@code $fcm_event}. */
        void retire(Object commission);

        /** Puts {@code $fcm_faction} back to the host's value (empty clears it). */
        void restoreHostCommission(String hostFactionId);

        /** One line in the campaign feed. */
        void notice(String text);
    }

    private final Engine engine;
    private long lastPollMillis;
    private boolean pollSeeded;
    /** Commissions already retired this session, by identity, so a lingering one is not retold. */
    private final Map<Object, Boolean> retired = new IdentityHashMap<>();

    public CoopGuestCommissionGuard(Engine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /** Session teardown. */
    public void reset() {
        lastPollMillis = 0L;
        pollSeeded = false;
        retired.clear();
    }

    /**
     * The guest's poll. Does nothing on the host or between polls.
     *
     * @param guest          true when this engine is the guest of an active session
     * @param hostFactionId  the commission faction the host last sent, or null/empty for none
     * @return how many commissions were retired by this call
     */
    public int tick(boolean guest, String hostFactionId, long nowMillis) {
        if (!guest) {
            return 0;
        }
        if (pollSeeded && nowMillis - lastPollMillis < POLL_INTERVAL_MILLIS) {
            return 0;
        }
        pollSeeded = true;
        lastPollMillis = nowMillis;
        List<Object> live = engine.liveCommissions();
        if (live == null || live.isEmpty()) {
            return 0;
        }
        int count = 0;
        List<String> told = new ArrayList<>();
        for (Object commission : live) {
            if (commission == null) {
                continue;
            }
            String factionId = engine.factionIdOf(commission);
            engine.retire(commission);
            count++;
            boolean firstTime = retired.put(commission, Boolean.TRUE) == null;
            CoopLog.info(CoopGuestCommissionGuard.class, "Coop retired the guest's own commission"
                    + " faction=" + CoopCommissionSync.describe(factionId)
                    + " host=" + CoopCommissionSync.describe(hostFactionId)
                    + (firstTime ? "" : " (again)"));
            if (firstTime && factionId != null && !told.contains(factionId)) {
                told.add(factionId);
                engine.notice(noticeText(engine.factionNameOf(factionId), hostFactionId));
            }
        }
        engine.restoreHostCommission(hostFactionId == null ? "" : hostFactionId.trim());
        return count;
    }

    /** The feed line. Public for the tests and the docs. */
    public static String noticeText(String factionName, String hostFactionId) {
        String name = factionName == null || factionName.isEmpty() ? "faction" : factionName;
        boolean hostHasOne = hostFactionId != null && !hostFactionId.trim().isEmpty();
        return "Co-op: commissions belong to the host. Your own " + name
                + " commission was ended (no salary, no reputation change)"
                + (hostHasOne ? "; you share the host's commission." : ".");
    }

    /** The engine seam wired to {@code Global}. */
    public static Engine liveEngine() {
        return new Engine() {
            @Override
            public List<Object> liveCommissions() {
                List<Object> out = new ArrayList<>();
                try {
                    SectorAPI sector = Global.getSector();
                    if (sector == null || sector.getIntelManager() == null) {
                        return out;
                    }
                    // The whole list with instanceof, not getIntel(Class): that one is keyed by the
                    // repository's classifier, and Nexerelin's commission is a subclass
                    // (Nex_FactionCommissionIntel). A few hundred instanceof checks every 2 s.
                    for (IntelInfoPlugin intel : sector.getIntelManager().getIntel()) {
                        if (intel instanceof FactionCommissionIntel && !intel.isEnded()
                                && !out.contains(intel)) {
                            out.add(intel);
                        }
                    }
                    MemoryAPI memory = CoopCommissionSync.characterMemory();
                    Object event = memory == null ? null : memory.get(MemFlags.FCM_EVENT);
                    if (event instanceof FactionCommissionIntel
                            && !((FactionCommissionIntel) event).isEnded() && !out.contains(event)) {
                        out.add(event);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopGuestCommissionGuard.class, "Could not list commissions", ex);
                }
                return out;
            }

            @Override
            public String factionIdOf(Object commission) {
                try {
                    FactionCommissionIntel intel = (FactionCommissionIntel) commission;
                    return intel.getFaction() == null ? null : intel.getFaction().getId();
                } catch (RuntimeException | LinkageError ex) {
                    return null;
                }
            }

            @Override
            public String factionNameOf(String factionId) {
                try {
                    SectorAPI sector = Global.getSector();
                    if (factionId == null || sector == null || sector.getFaction(factionId) == null) {
                        return factionId;
                    }
                    return sector.getFaction(factionId).getDisplayName();
                } catch (RuntimeException | LinkageError ex) {
                    return factionId;
                }
            }

            @Override
            public void retire(Object commission) {
                FactionCommissionIntel intel = (FactionCommissionIntel) commission;
                SectorAPI sector = Global.getSector();
                if (sector == null) {
                    return;
                }
                // Each step on its own: one failing must not leave the salary script running.
                try {
                    sector.getListenerManager().removeListener(intel);
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopGuestCommissionGuard.class, "Commission listener not removed", ex);
                }
                try {
                    sector.removeScript(intel);
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopGuestCommissionGuard.class, "Commission script not removed", ex);
                }
                try {
                    MemoryAPI memory = CoopCommissionSync.characterMemory();
                    if (memory != null && memory.get(MemFlags.FCM_EVENT) == intel) {
                        memory.unset(MemFlags.FCM_EVENT);
                    }
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopGuestCommissionGuard.class, "Commission event key not cleared", ex);
                }
                try {
                    intel.endImmediately();
                    sector.getIntelManager().removeIntel(intel);
                } catch (RuntimeException | LinkageError ex) {
                    CoopLog.warn(CoopGuestCommissionGuard.class, "Commission intel not removed", ex);
                }
            }

            @Override
            public void restoreHostCommission(String hostFactionId) {
                CoopCommissionSync.liveEngine().writeCommissionFactionId(hostFactionId);
            }

            @Override
            public void notice(String text) {
                coop.ui.CoopFeed.post(text, null);
            }
        };
    }
}
