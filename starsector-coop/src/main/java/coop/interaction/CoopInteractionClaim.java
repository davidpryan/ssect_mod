package coop.interaction;

import static coop.util.CoopText.requireText;

/**
 * One held interaction on a shared campaign entity (Phase 9, COOP_MP_DESIGN.md 8.5).
 *
 * <p>A claim records who is interacting ({@code playerId}) with which world entity
 * ({@code entityId}), the human-readable entity label for the "partner is busy at X"
 * status text ({@code entityName}), and the host receive sequence ({@code hostSeq}) the host
 * assigned when it arbitrated the claim. {@code hostSeq} is the authoritative first-come ordering
 * key: the lowest sequence for a given entity wins.
 *
 * <p>{@code shared} marks a station dock both players may hold at once ({@code coop.shareStations}):
 * a second shared claim on the same entity is accepted beside the first. The station's shop is a
 * separate, never-shared claim ({@link CoopSharedStation#shopIdFor}), so only one player trades at a
 * time.
 */
public record CoopInteractionClaim(String entityId, String playerId, String entityName, long hostSeq,
                                   boolean shared) {
    public CoopInteractionClaim {
        entityId = requireText(entityId, "entityId");
        playerId = requireText(playerId, "playerId");
        entityName = entityName == null ? "" : entityName;
        if (hostSeq < 0) {
            throw new IllegalArgumentException("hostSeq must be >= 0");
        }
    }

    /** An exclusive claim: one player at a time. */
    public CoopInteractionClaim(String entityId, String playerId, String entityName, long hostSeq) {
        this(entityId, playerId, entityName, hostSeq, false);
    }
}
