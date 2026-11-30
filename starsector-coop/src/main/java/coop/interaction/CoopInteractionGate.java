package coop.interaction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static coop.util.CoopText.requireText;

/**
 * Host-authoritative arbiter for shared campaign interactions (Phase 9, COOP_MP_DESIGN.md 8.5).
 *
 * <p>The host calls {@link #arbitrate(String, String, String, boolean)} for every interaction either
 * player tries to open. The first claim on an entity wins and is held until {@link #release(String,
 * String)}; later claims by a different player are rejected with {@code already_claimed_by:<id>}.
 * Because {@code arbitrate} assigns a strictly increasing {@code hostSeq} in call order, "first
 * click wins" is decided by host receive sequence, not by sender wall-clock time.
 *
 * <p><b>Shared stations.</b> A claim made with {@code shared} set (a station dock, under
 * {@code coop.shareStations}) is accepted beside another player's shared claim on the same entity, so
 * both players can stand in one station's dialog. Every other pairing is still one player at a time,
 * and the station's shop is its own never-shared entity ({@link CoopSharedStation}).
 *
 * <p>Non-authoritative clients (the guest) do not arbitrate; they mirror the host's decisions by
 * recording {@code INTERACTION_ACCEPT} via {@link #applyAccepted(CoopInteractionClaim)} and
 * dropping released entities via {@link #release(String, String)}. Both sides then ask
 * {@link #blockingClaimFor(String)} whether the local player is currently locked out because the
 * remote player holds an interaction.
 */
public final class CoopInteractionGate {
    /** Entity id to its holders, by player id, in the order they claimed it. */
    private final Map<String, Map<String, CoopInteractionClaim>> claimsByEntity = new LinkedHashMap<>();
    private long hostSeqCounter;

    /** An exclusive claim; see {@link #arbitrate(String, String, String, boolean)}. */
    public synchronized ClaimResult arbitrate(String entityId, String playerId, String entityName) {
        return arbitrate(entityId, playerId, entityName, false);
    }

    /**
     * Host-side arbitration. Assigns the next host receive sequence and accepts the claim unless the
     * entity is already held by a different player, or, when both claims are {@code shared}, accepts
     * it beside that player's.
     */
    public synchronized ClaimResult arbitrate(String entityId, String playerId, String entityName,
                                              boolean shared) {
        String normEntity = requireText(entityId, "entityId");
        String normPlayer = requireText(playerId, "playerId");
        long hostSeq = ++hostSeqCounter;
        Map<String, CoopInteractionClaim> holders = claimsByEntity.get(normEntity);
        if (holders != null) {
            CoopInteractionClaim own = holders.get(normPlayer);
            if (own != null) {
                // Same player re-claiming an entity it already holds keeps the original claim (and its
                // earlier hostSeq); the bumped counter is discarded so re-clicks never reset ordering.
                return ClaimResult.accepted(own);
            }
            CoopInteractionClaim blocker = earliestOther(holders, normPlayer, shared);
            if (blocker != null) {
                return ClaimResult.rejected(blocker.playerId(), hostSeq);
            }
        }
        CoopInteractionClaim claim = new CoopInteractionClaim(normEntity, normPlayer, entityName, hostSeq, shared);
        claimsByEntity.computeIfAbsent(normEntity, k -> new LinkedHashMap<>()).put(normPlayer, claim);
        return ClaimResult.accepted(claim);
    }

    /**
     * The other player's claim that keeps {@code playerId} out: the earliest one, unless both it and
     * the new claim are shared.
     */
    private static CoopInteractionClaim earliestOther(Map<String, CoopInteractionClaim> holders,
                                                      String playerId, boolean shared) {
        CoopInteractionClaim earliest = null;
        for (CoopInteractionClaim claim : holders.values()) {
            if (claim.playerId().equals(playerId) || (shared && claim.shared())) {
                continue;
            }
            if (earliest == null || claim.hostSeq() < earliest.hostSeq()) {
                earliest = claim;
            }
        }
        return earliest;
    }

    /** Record a host-accepted claim on a non-authoritative client. Idempotent. */
    public synchronized void applyAccepted(CoopInteractionClaim claim) {
        Objects.requireNonNull(claim, "claim");
        Map<String, CoopInteractionClaim> holders =
                claimsByEntity.computeIfAbsent(claim.entityId(), k -> new LinkedHashMap<>());
        if (!claim.shared()) {
            // The host only accepts an exclusive claim on an entity nobody else holds, so any other
            // holder recorded here is one whose release this client has not seen yet.
            holders.keySet().removeIf(player -> !player.equals(claim.playerId()));
        }
        holders.put(claim.playerId(), claim);
    }

    /** Release the entity's claim only if it is held by {@code playerId}. Returns true if released. */
    public synchronized boolean release(String entityId, String playerId) {
        String normEntity = requireText(entityId, "entityId");
        String normPlayer = requireText(playerId, "playerId");
        Map<String, CoopInteractionClaim> holders = claimsByEntity.get(normEntity);
        if (holders == null || holders.remove(normPlayer) == null) {
            return false;
        }
        if (holders.isEmpty()) {
            claimsByEntity.remove(normEntity);
        }
        return true;
    }

    public synchronized void clear() {
        claimsByEntity.clear();
    }

    /**
     * Whether no claim is held at all. The session-edge reset asks this rather than inferring it
     * from its own bookkeeping: a claim accepted in the same frame the session died is in here and
     * in none of the pump's side flags yet.
     */
    public synchronized boolean isEmpty() {
        return claimsByEntity.isEmpty();
    }

    /** The entity's first holder (lowest {@code hostSeq}), or null when nobody holds it. */
    public synchronized String holderOf(String entityId) {
        Map<String, CoopInteractionClaim> holders = claimsByEntity.get(requireText(entityId, "entityId"));
        if (holders == null) {
            return null;
        }
        CoopInteractionClaim earliest = null;
        for (CoopInteractionClaim claim : holders.values()) {
            if (earliest == null || claim.hostSeq() < earliest.hostSeq()) {
                earliest = claim;
            }
        }
        return earliest == null ? null : earliest.playerId();
    }

    /** Whether {@code playerId} holds a claim on the entity, alone or beside the other player. */
    public synchronized boolean holds(String entityId, String playerId) {
        Map<String, CoopInteractionClaim> holders = claimsByEntity.get(requireText(entityId, "entityId"));
        return holders != null && holders.containsKey(requireText(playerId, "playerId"));
    }

    /**
     * The claim that currently locks {@code localPlayerId} out: the earliest (lowest {@code hostSeq})
     * active claim held by any other player, or null if the local player is free to interact.
     */
    public synchronized CoopInteractionClaim blockingClaimFor(String localPlayerId) {
        String normPlayer = requireText(localPlayerId, "localPlayerId");
        CoopInteractionClaim earliest = null;
        for (Map<String, CoopInteractionClaim> holders : claimsByEntity.values()) {
            for (CoopInteractionClaim claim : holders.values()) {
                if (claim.playerId().equals(normPlayer)) {
                    continue;
                }
                if (earliest == null || claim.hostSeq() < earliest.hostSeq()) {
                    earliest = claim;
                }
            }
        }
        return earliest;
    }

    public synchronized boolean isBlockedFor(String localPlayerId) {
        return blockingClaimFor(localPlayerId) != null;
    }

    /** Every claim held now, by entity then player, in claim order (issue #80's recheck reads it). */
    public synchronized List<CoopInteractionClaim> snapshot() {
        List<CoopInteractionClaim> claims = new ArrayList<>();
        for (Map<String, CoopInteractionClaim> holders : claimsByEntity.values()) {
            claims.addAll(holders.values());
        }
        return claims;
    }

    /**
     * The shareable station {@code playerId} is docked at (a shared dock, or that station's shop
     * counter), or null when it is at none.
     */
    public synchronized String sharedStationOf(String playerId) {
        String normPlayer = requireText(playerId, "playerId");
        for (Map<String, CoopInteractionClaim> holders : claimsByEntity.values()) {
            String station = CoopSharedStation.stationOf(holders.get(normPlayer));
            if (station != null) {
                return station;
            }
        }
        return null;
    }

    /**
     * The shareable station some player other than {@code localPlayerId} is docked at, or null. This is
     * where Join partner at station takes the local player.
     */
    public synchronized String partnerSharedStation(String localPlayerId) {
        String normPlayer = requireText(localPlayerId, "localPlayerId");
        for (Map<String, CoopInteractionClaim> holders : claimsByEntity.values()) {
            for (CoopInteractionClaim claim : holders.values()) {
                if (claim.playerId().equals(normPlayer)) {
                    continue;
                }
                String station = CoopSharedStation.stationOf(claim);
                if (station != null) {
                    return station;
                }
            }
        }
        return null;
    }

    /** Whether a player other than {@code localPlayerId} is at that station's shop counter. */
    public synchronized boolean partnerAtShop(String stationKey, String localPlayerId) {
        if (stationKey == null || stationKey.isEmpty()) {
            return false;
        }
        return partnerHolds(CoopSharedStation.shopIdFor(stationKey), localPlayerId);
    }

    /**
     * Whether a player other than {@code localPlayerId} is at that station's comm-directory hire desk
     * (issue #86).
     */
    public synchronized boolean partnerAtComm(String stationKey, String localPlayerId) {
        if (stationKey == null || stationKey.isEmpty()) {
            return false;
        }
        return partnerHolds(CoopSharedStation.commIdFor(stationKey), localPlayerId);
    }

    private boolean partnerHolds(String entityId, String localPlayerId) {
        String normPlayer = requireText(localPlayerId, "localPlayerId");
        Map<String, CoopInteractionClaim> holders = claimsByEntity.get(entityId);
        if (holders == null) {
            return false;
        }
        for (String player : holders.keySet()) {
            if (!player.equals(normPlayer)) {
                return true;
            }
        }
        return false;
    }
    /** Outcome of {@link CoopInteractionGate#arbitrate}. */
    public record ClaimResult(boolean accepted, CoopInteractionClaim claim,
                              String rejectedByPlayerId, long hostSeq) {
        public static ClaimResult accepted(CoopInteractionClaim claim) {
            Objects.requireNonNull(claim, "claim");
            return new ClaimResult(true, claim, null, claim.hostSeq());
        }

        public static ClaimResult rejected(String holderPlayerId, long hostSeq) {
            return new ClaimResult(false, null, requireText(holderPlayerId, "holderPlayerId"), hostSeq);
        }

        /** Rejection reason string sent back to a losing claimant. */
        public String rejectReason() {
            return "already_claimed_by:" + rejectedByPlayerId;
        }
    }
}
