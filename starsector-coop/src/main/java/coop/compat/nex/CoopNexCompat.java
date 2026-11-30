package coop.compat.nex;

import com.fs.starfarer.api.campaign.CampaignEventListener;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.listeners.ListenerManagerAPI;
import coop.config.CoopArchonMode;
import coop.config.CoopOptionsPolicy;
import coop.config.CoopOptionsRegistry;
import coop.ui.CoopFeed;
import coop.util.CoopLog;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Nexerelin support (Archon track, {@code coop.nexerelinCompat}): the switch, the guest-side removal
 * of Nexerelin's world sims, and the per-frame pieces the pump ticks.
 *
 * <p>The parts, all behind the one host policy, which Archon mode (on by default) turns on:
 * <ol>
 *   <li>{@link CoopMarketOwnershipSync} (ticked by the campaign replicator): market owners, sizes and new NPC
 *       colonies copied host&rarr;guest, guest captures for the player kept.</li>
 *   <li>{@link #removeGuestSims} (called by {@code CoopNpcFleetSuppressor}): the guest stops running
 *       the Nexerelin scripts in {@link CoopNexGuestScripts#REMOVED}.</li>
 *   <li>{@link CoopMirrorBattleGuard} (ticked here): mirrors pulled into a battle are put back out.</li>
 *   <li>{@link CoopNexActions} (ticked by the campaign replicator): a guest's Nexerelin action is
 *       carried out once, on the host's game, and the host's alliances and governed colonies are
 *       copied back. The flag the guest's rules rows read is set here
 *       ({@link #publishForwardFlag}).</li>
 * </ol>
 *
 * <p>Nothing here links against Nexerelin. With the policy on and Nexerelin absent, the market sync
 * still runs through plain market calls, which is harmless and covers any other mod that moves
 * markets; the guest-side removal finds nothing to remove.
 */
public final class CoopNexCompat {

    public static final String KEY = CoopOptionsRegistry.NEXERELIN_COMPAT;

    private final CoopMirrorBattleGuard guard = new CoopMirrorBattleGuard();
    private boolean warnedThisSession;

    /**
     * Whether the host policy is on, by its own switch or Archon mode. The guest reads the host's
     * values once the snapshot lands.
     */
    public static boolean enabled() {
        CoopOptionsPolicy policy = CoopOptionsPolicy.active();
        try {
            return CoopArchonMode.on(policy, KEY);
        } catch (RuntimeException ex) {
            return false;
        }
    }

    /** One pump frame, either role, while the session streams. Never throws. */
    public void tick(SectorAPI sector, boolean host) {
        boolean on = enabled();
        if (!on && host && !warnedThisSession) {
            warnedThisSession = true;
            if (CoopNexBridge.nexEnabled()) {
                CoopLog.warn(CoopNexCompat.class, "Coop: Nexerelin is enabled but " + KEY + " is off."
                        + " Markets the host's Nexerelin changes will not reach the guest, and the guest"
                        + " will not be able to reconnect once one has.");
                CoopFeed.post("Nexerelin is on but co-op's Nexerelin support is off. Turn it on in"
                        + " Coop Options before playing on.", new Color(255, 170, 0));
            }
        }
        publishForwardFlag(sector, on && !host);
        if (on) {
            guard.tick(sector);
        }
    }

    /**
     * Sets {@code $global.coopNexForward} on a guest with the policy on, and clears it everywhere
     * else. The guest-only rows in the mod's {@code data/campaign/rules.csv} check it: with it set, a
     * guest's Nexerelin choice (and a commission) goes to the host's game through
     * {@link CoopNexActions} instead of running on the guest's own.
     */
    static void publishForwardFlag(SectorAPI sector, boolean forward) {
        try {
            com.fs.starfarer.api.campaign.rules.MemoryAPI memory = sector == null ? null
                    : sector.getMemoryWithoutUpdate();
            if (memory == null) {
                return;
            }
            boolean set = memory.getBoolean(CoopNexDialogRequests.FORWARD_FLAG);
            if (forward && !set) {
                memory.set(CoopNexDialogRequests.FORWARD_FLAG, true);
                CoopLog.info(CoopNexCompat.class, "Coop guest: Nexerelin actions and commissions go to the"
                        + " host's game");
            } else if (!forward && set) {
                memory.unset(CoopNexDialogRequests.FORWARD_FLAG);
            }
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexCompat.class, "Coop could not set " + CoopNexDialogRequests.FORWARD_FLAG, ex);
        }
    }

    /** Session start. */
    public void reset() {
        warnedThisSession = false;
    }

    public CoopMirrorBattleGuard guard() {
        return guard;
    }

    // ---- Guest-side removal -----------------------------------------------------------------

    /**
     * The name the guest should remove this script under, or {@code null} to keep it: Nexerelin's
     * listed sims, plus any class whose ancestor is one of the vanilla managers
     * {@code knownVanilla} names. Only consulted with the policy on.
     */
    public static String suppressionName(Object script, Predicate<String> knownVanilla) {
        if (script == null) {
            return null;
        }
        return CoopNexGuestScripts.matchedName(ancestry(script.getClass()), knownVanilla);
    }

    /** The class and its superclasses, by full name, stopping before {@code java.lang.Object}. */
    static List<String> ancestry(Class<?> type) {
        List<String> out = new ArrayList<>();
        for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
            out.add(c.getName());
        }
        return out;
    }

    /**
     * Guest, once per session after the frame scripts are gone: takes the Nexerelin listeners in
     * {@link CoopNexGuestScripts#REMOVED} off the sector. Returns how many registrations it removed.
     */
    public static int removeGuestSims(SectorAPI sector) {
        if (sector == null || !CoopNexBridge.nexEnabled()) {
            return 0;
        }
        int removed = 0;
        for (Map.Entry<String, CoopNexGuestScripts.Removal> entry : CoopNexGuestScripts.REMOVED.entrySet()) {
            CoopNexGuestScripts.Removal removal = entry.getValue();
            if (removal.listeners()) {
                removed += removeManagedListeners(sector, entry.getKey());
            }
            if (removal.campaignEvents()) {
                removed += removeCampaignEventListeners(sector, entry.getKey());
            }
        }
        CoopLog.info(CoopNexCompat.class, "Coop guest removed " + removed
                + " Nexerelin listener registration(s)");
        int restored = restoreKeptListeners(sector.getPersistentData(), sector.getAllListeners(),
                sector::addListener);
        if (restored > 0) {
            CoopLog.info(CoopNexCompat.class, "Coop guest registered " + restored
                    + " Nexerelin listener(s) again (agent salaries)");
        }
        return removed;
    }

    /**
     * Guest: registers each listener in {@link CoopNexGuestScripts#KEPT_LISTENERS} that Nexerelin
     * keeps in persistent data but that is not a campaign event listener any more (an earlier co-op
     * build removed it, and the removal is in the save). Returns how many it registered. Never throws.
     */
    static int restoreKeptListeners(Map<String, Object> persistentData, List<CampaignEventListener> listeners,
                                    java.util.function.Consumer<CampaignEventListener> add) {
        if (persistentData == null || add == null) {
            return 0;
        }
        int restored = 0;
        for (Map.Entry<String, String> kept : CoopNexGuestScripts.KEPT_LISTENERS.entrySet()) {
            try {
                Object manager = persistentData.get(kept.getValue());
                if (!(manager instanceof CampaignEventListener listener)) {
                    continue;
                }
                boolean registered = false;
                for (CampaignEventListener existing : listeners == null ? List.<CampaignEventListener>of() : listeners) {
                    if (existing == listener) {
                        registered = true;
                        break;
                    }
                }
                if (!registered) {
                    add.accept(listener);
                    restored++;
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopNexCompat.class, "Coop could not register " + kept.getKey() + " again", ex);
            }
        }
        return restored;
    }

    private static int removeManagedListeners(SectorAPI sector, String fqcn) {
        try {
            ListenerManagerAPI manager = sector.getListenerManager();
            Class<?> type = CoopNexBridge.findClass(fqcn);
            if (manager == null || type == null || !manager.hasListenerOfClass(type)) {
                return 0;
            }
            manager.removeListenerOfClass(type);
            return 1;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexCompat.class, "Coop failed to remove listener " + fqcn, ex);
            return 0;
        }
    }

    private static int removeCampaignEventListeners(SectorAPI sector, String fqcn) {
        try {
            List<CampaignEventListener> all = sector.getAllListeners();
            if (all == null) {
                return 0;
            }
            int removed = 0;
            for (CampaignEventListener listener : new ArrayList<>(all)) {
                if (listener != null && fqcn.equals(listener.getClass().getName())) {
                    sector.removeListener(listener);
                    removed++;
                }
            }
            return removed;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexCompat.class, "Coop failed to remove event listener " + fqcn, ex);
            return 0;
        }
    }

}
