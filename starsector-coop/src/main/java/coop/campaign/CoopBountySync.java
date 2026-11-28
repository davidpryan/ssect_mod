package coop.campaign;

import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.LocationAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.campaign.rules.MemoryAPI;
import com.fs.starfarer.api.impl.campaign.ids.Factions;
import coop.combat.CoopBattleResult;
import coop.fleet.CoopFleetSnapshot;
import coop.fleet.CoopMirrorTags;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Archon track, shared host bounties (the Phase 34 design): the rules both halves run, kept free of
 * the engine so every one of them is unit-tested.
 *
 * <ul>
 *   <li><b>Guest reconcile.</b> The host's {@code BOUNTY_SET} is the whole truth. The guest turns it
 *       into its own {@link CoopPersonBountyIntel} entries by add, update and remove, the same set
 *       reconciliation {@code CoopExpeditionWarningSync} does for colony threats. No vanilla
 *       {@code PersonBountyIntel} is ever made on the guest: it would spawn a fleet and run a timer of
 *       its own.</li>
 *   <li><b>Host kill credit.</b> When the partner's battle result says the target died, the host pays
 *       through the bounty's own vanilla code. {@link #partnerKilledTarget} is the decision.</li>
 *   <li><b>Guest target styling.</b> Vanilla makes a bounty fleet a pirate only while the player is in
 *       its location and neutral elsewhere, so the host's copy is neutral whenever the host is
 *       somewhere else, and so is the guest's mirror. {@link #styleTargets} makes the guest's mirror a
 *       pirate while the guest is with it, which is what vanilla would do for the guest.</li>
 * </ul>
 */
public final class CoopBountySync {

    /** How often the host reads its bounty intel. */
    public static final long HOST_POLL_INTERVAL_MILLIS = 2000L;
    /** How often the guest reconciles its entries and refreshes their staleness timer. */
    public static final long GUEST_RECONCILE_INTERVAL_MILLIS = 3000L;
    /** How often the guest checks the targets in its own location. */
    public static final long GUEST_STYLE_INTERVAL_MILLIS = 1000L;
    /** The {@code CREDITS_GRANT} reason prefix of a forwarded payout, {@code CoopCreditTransfer}'s word. */
    public static final String GRANT_REASON_PREFIX = CoopCreditTransfer.REASON_BOUNTY + ":";

    private CoopBountySync() {
    }

    // ---- Host: did the partner's battle kill the target? ---------------------------------------

    /**
     * Whether the partner's battle killed this bounty's target, which is what vanilla pays for: the
     * fleet gone, or the flagship with the bounty's person aboard gone.
     *
     * @param coopFleetId  the host's target fleet id
     * @param personName   the bounty person's full name
     * @param flagshipKey  the host flagship's roster key ({@code CoopBattleResultReconciler.memberKey})
     * @param hostKeys     the host fleet's roster keys, flagship included
     */
    public static boolean partnerKilledTarget(String coopFleetId, String personName, String flagshipKey,
                                              List<String> hostKeys, CoopBattleResult result) {
        if (coopFleetId == null || coopFleetId.isEmpty() || result == null) {
            return false;
        }
        if (result.destroyedFleetIds().contains(coopFleetId)) {
            return true;
        }
        for (CoopBattleResult.SurvivingFleet survivor : result.survivingFleets()) {
            if (coopFleetId.equals(survivor.coopFleetId())) {
                return survivor.members().isEmpty()
                        || flagshipLost(personName, flagshipKey, hostKeys, survivor.members());
            }
        }
        return false;
    }

    /**
     * Whether a fleet that survived the partner's battle lost its bounty flagship.
     *
     * <p>Survivors are the partner's mirror ships, so their member ids mean nothing here. Two facts do
     * travel: the officer's name, which the mirror rebuilds on every ship, and the ship's roster key.
     * The flagship is alive if any survivor still carries the bounty person's name. Otherwise it is
     * lost only if fewer ships of its kind came back than the host has, so a name that failed to
     * round-trip can never pay out for a flagship that is still flying.
     */
    public static boolean flagshipLost(String personName, String flagshipKey, List<String> hostKeys,
                                       List<CoopFleetSnapshot.Member> survivors) {
        String name = normalizeName(personName);
        int survivingOfKind = 0;
        if (survivors != null) {
            for (CoopFleetSnapshot.Member member : survivors) {
                if (member == null) {
                    continue;
                }
                if (!name.isEmpty() && name.equals(normalizeName(member.captainName()))) {
                    return false;
                }
                if (Objects.equals(flagshipKey,
                        coop.combat.CoopBattleResultReconciler.memberKey(member.hullId(), member.variantId()))) {
                    survivingOfKind++;
                }
            }
        }
        int hostOfKind = 0;
        if (hostKeys != null) {
            for (String key : hostKeys) {
                if (Objects.equals(flagshipKey, key)) {
                    hostOfKind++;
                }
            }
        }
        return survivingOfKind < hostOfKind;
    }

    static String normalizeName(String name) {
        return name == null ? "" : name.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /**
     * The {@code CREDITS_GRANT} reason for a payout forwarded to the partner, inside the codec's 64
     * character cap. The id after the colon is never shown to anybody.
     */
    public static String grantReason(String bountyId) {
        String reason = GRANT_REASON_PREFIX + (bountyId == null ? "" : bountyId);
        return reason.length() <= 64 ? reason : reason.substring(0, 64);
    }

    /**
     * Whether the host sends a partner's bounty payout on as a grant. With the shared treasury on, the
     * host's vanilla payout already reaches the shared wallet, so forwarding it would pay twice. With
     * separate wallets, the player who made the kill is the one paid.
     */
    public static boolean forwardsPayout(int payment, boolean treasuryShared) {
        return payment > 0 && !treasuryShared;
    }

    // ---- Guest: reconcile ----------------------------------------------------------------------

    public enum ActionType { REMOVE, UPDATE, ADD }

    /** One reconcile step; {@link #record()} carries the host's values. */
    public record Action(ActionType type, CoopHostBounty record) {
        public Action {
            type = Objects.requireNonNull(type, "type");
            record = Objects.requireNonNull(record, "record");
        }
    }

    /** Removes first, then updates, then adds; duplicates collapse last-wins. */
    public static List<Action> plan(Collection<CoopHostBounty> desired, Collection<CoopHostBounty> local) {
        Map<String, CoopHostBounty> want = byId(desired);
        Map<String, CoopHostBounty> have = byId(local);
        List<Action> plan = new ArrayList<>();
        for (Map.Entry<String, CoopHostBounty> entry : have.entrySet()) {
            if (!want.containsKey(entry.getKey())) {
                plan.add(new Action(ActionType.REMOVE, entry.getValue()));
            }
        }
        List<Action> adds = new ArrayList<>();
        for (Map.Entry<String, CoopHostBounty> entry : want.entrySet()) {
            CoopHostBounty mine = have.get(entry.getKey());
            if (mine == null) {
                adds.add(new Action(ActionType.ADD, entry.getValue()));
            } else if (!mine.equals(entry.getValue())) {
                plan.add(new Action(ActionType.UPDATE, entry.getValue()));
            }
        }
        plan.addAll(adds);
        return plan;
    }

    private static Map<String, CoopHostBounty> byId(Collection<CoopHostBounty> records) {
        Map<String, CoopHostBounty> byId = new LinkedHashMap<>();
        if (records != null) {
            for (CoopHostBounty record : records) {
                if (record != null) {
                    byId.put(record.bountyId(), record);
                }
            }
        }
        return byId;
    }

    /** What one pass did. */
    public record Summary(int added, int updated, int removed) {
        public boolean isNoOp() {
            return added == 0 && updated == 0 && removed == 0;
        }

        @Override
        public String toString() {
            return "added=" + added + " updated=" + updated + " removed=" + removed;
        }
    }

    /** The guest's entries, behind a seam so {@link #apply} is a pure decision. */
    public interface BountyWorld {
        List<CoopHostBounty> localBounties();

        void add(CoopHostBounty record);

        void update(CoopHostBounty record);

        void remove(CoopHostBounty record);

        /** Refreshes every entry's staleness timer, on every pass. */
        void touchAll();
    }

    /** Executes {@link #plan}. Applying the same set twice plans nothing. */
    public static Summary apply(BountyWorld world, Collection<CoopHostBounty> desired) {
        Objects.requireNonNull(world, "world");
        int added = 0;
        int updated = 0;
        int removed = 0;
        for (Action action : plan(desired, world.localBounties())) {
            switch (action.type()) {
                case REMOVE -> {
                    world.remove(action.record());
                    removed++;
                }
                case UPDATE -> {
                    world.update(action.record());
                    updated++;
                }
                case ADD -> {
                    world.add(action.record());
                    added++;
                }
            }
        }
        world.touchAll();
        return new Summary(added, updated, removed);
    }

    /** The guest's live entries in its intel manager. Read fresh on every call; no tracking map. */
    public static final class SectorBountyWorld implements BountyWorld {
        private final IntelManagerAPI intel;
        private final String localPlayerId;

        public SectorBountyWorld(IntelManagerAPI intel, String localPlayerId) {
            this.intel = Objects.requireNonNull(intel, "intel");
            this.localPlayerId = localPlayerId == null ? "" : localPlayerId;
        }

        private List<CoopPersonBountyIntel> entries() {
            List<CoopPersonBountyIntel> found = new ArrayList<>();
            List<IntelInfoPlugin> items = intel.getIntel(CoopPersonBountyIntel.class);
            if (items == null) {
                return found;
            }
            for (IntelInfoPlugin item : items) {
                if (item instanceof CoopPersonBountyIntel bounty && !bounty.isEnding() && !bounty.isEnded()) {
                    found.add(bounty);
                }
            }
            return found;
        }

        @Override
        public List<CoopHostBounty> localBounties() {
            List<CoopHostBounty> records = new ArrayList<>();
            for (CoopPersonBountyIntel entry : entries()) {
                records.add(entry.toRecord());
            }
            return records;
        }

        @Override
        public void add(CoopHostBounty record) {
            // forceNoMessage=false: a new bounty is news, the same notification vanilla gives.
            intel.addIntel(new CoopPersonBountyIntel(record, localPlayerId), false);
        }

        @Override
        public void update(CoopHostBounty record) {
            for (CoopPersonBountyIntel entry : entries()) {
                if (entry.bountyId().equals(record.bountyId())) {
                    entry.update(record);
                }
            }
        }

        @Override
        public void remove(CoopHostBounty record) {
            for (CoopPersonBountyIntel entry : entries()) {
                if (entry.bountyId().equals(record.bountyId())) {
                    entry.endImmediately();
                    intel.removeIntel(entry);
                }
            }
        }

        @Override
        public void touchAll() {
            for (CoopPersonBountyIntel entry : entries()) {
                entry.touch();
            }
        }

        /** Session teardown: no shared bounty survives into a solo load. */
        public int clearAll() {
            int cleared = 0;
            for (CoopPersonBountyIntel entry : entries()) {
                entry.endImmediately();
                intel.removeIntel(entry);
                cleared++;
            }
            return cleared;
        }
    }

    // ---- Guest: the target looks the way vanilla would make it look -----------------------------

    /**
     * The fleet ids of the targets that should be hostile pirates on the guest: live bounties only.
     * A completed bounty's fleet is going home and is left as the host has it.
     */
    public static Set<String> activeTargetIds(Collection<CoopHostBounty> desired) {
        Set<String> ids = new java.util.LinkedHashSet<>();
        if (desired != null) {
            for (CoopHostBounty record : desired) {
                if (record != null && record.isActive() && !record.coopFleetId().isEmpty()) {
                    ids.add(record.coopFleetId());
                }
            }
        }
        return ids;
    }

    /**
     * Makes every live bounty target in the guest's own location a pirate, the faction vanilla gives
     * the fleet while the player is near it ({@code PersonBountyIntel.advanceImpl}). Only the guest's
     * current location is read, so this costs one fleet list a second. Returns how many it changed.
     *
     * <p>The mirror re-applies the host's faction only when the host's value changes, so this sticks
     * until the host's own copy flips (the host arriving or leaving), and the next pass puts it back.
     */
    public static int styleTargets(LocationAPI here, Set<String> targetIds) {
        if (here == null || targetIds == null || targetIds.isEmpty()) {
            return 0;
        }
        int changed = 0;
        List<CampaignFleetAPI> fleets;
        try {
            fleets = here.getFleets();
        } catch (RuntimeException | LinkageError ex) {
            return 0;
        }
        if (fleets == null) {
            return 0;
        }
        for (CampaignFleetAPI fleet : fleets) {
            try {
                if (fleet == null || !targetIds.contains(mirrorId(fleet))) {
                    continue;
                }
                if (fleet.getFaction() != null && Factions.PIRATES.equals(fleet.getFaction().getId())) {
                    continue;
                }
                fleet.setFaction(Factions.PIRATES, true);
                changed++;
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopBountySync.class, "Coop could not make a bounty target hostile", ex);
            }
        }
        return changed;
    }

    private static String mirrorId(CampaignFleetAPI fleet) {
        MemoryAPI memory = fleet.getMemoryWithoutUpdate();
        if (memory == null || !memory.contains(CoopMirrorTags.NPC_MIRROR_TAG)) {
            return "";
        }
        Object value = memory.get(CoopMirrorTags.NPC_MIRROR_TAG);
        return value == null ? "" : String.valueOf(value);
    }
}
