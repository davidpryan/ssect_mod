package coop.combat;

import java.util.ArrayList;
import java.util.List;

/**
 * Archon track: the ships this player lost in the partner's battle, held until the player has seen
 * the recovery offer. Pure and generic so the bookkeeping is unit-tested; the game half is
 * {@link CoopPartnerRecovery}.
 *
 * <p>Transient by design: an offer the player has not answered is gone after a reload, the same as
 * vanilla's recovery screen, which also exists only until you leave it.
 *
 * @param <M> the ship type ({@code FleetMemberAPI} in game)
 */
public final class CoopRecoveryPen<M> {

    /** More than any real battle loses; stops a peer's long list from building an endless dialog. */
    public static final int MAX_HELD = 40;

    private final List<M> held = new ArrayList<>();
    private String partnerName = "";

    public synchronized void hold(M member, String partner) {
        if (member == null || held.contains(member) || held.size() >= MAX_HELD) {
            return;
        }
        held.add(member);
        if (partner != null && !partner.isBlank()) {
            partnerName = partner.trim();
        }
    }

    public synchronized boolean isEmpty() {
        return held.isEmpty();
    }

    public synchronized List<M> heldCopy() {
        return new ArrayList<>(held);
    }

    /** Takes one ship out (recovered or let go). */
    public synchronized boolean release(M member) {
        return held.remove(member);
    }

    /** Lets every remaining ship go; returns them. */
    public synchronized List<M> releaseAll() {
        List<M> out = new ArrayList<>(held);
        held.clear();
        return out;
    }

    public synchronized String partnerName() {
        return partnerName.isEmpty() ? "your partner" : partnerName;
    }
}
