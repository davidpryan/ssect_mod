package coop.compat.nex;

import coop.campaign.CoopWorldDelta;
import coop.util.CoopLog;

import java.util.Map;
import java.util.Objects;

/**
 * Keeps market owners, market sizes and NPC-founded colonies the same on both engines (Archon track,
 * {@code coop.nexerelinCompat}). Vanilla never changes these for NPC markets outside decivilization,
 * which is why the reconnect fingerprint can hash them; Nexerelin changes all three constantly, on
 * the host, and before this every change was a guest that could no longer reconnect.
 *
 * <p><b>Who owns what.</b> The host owns every market. It polls its fingerprinted markets and sends
 * each owner change, size change and new NPC colony as a {@code WORLD_DELTA}. The guest polls owners
 * only, so a capture the guest makes in its own invasion dialog reaches the host; the host keeps it
 * when the new owner is the player's faction or the player's commission
 * ({@link #judgeGuestOwner}), and otherwise answers with the owner it holds, which undoes whatever
 * guest-local script made the change.
 *
 * <p><b>Dedup.</b> Everything goes through the replicator's world-delta ledger
 * ({@link Wire#emit}), which is latest-wins for the three market kinds: the side that applies a
 * delta records it first, so its own next poll reads back a value the ledger already holds and sends
 * nothing.
 *
 * <p><b>Resume.</b> A reconnect grace keeps the session alive with nobody listening, so a change made
 * inside one is recorded and lost. {@link #rearm} has the host send every market's owner and size
 * again as a baseline; the guest's appliers are no-ops for a market that already matches.
 *
 * <p>Pure apart from {@link CoopLog}: the game is behind {@link Engine}, the network behind
 * {@link Wire}.
 */
public final class CoopMarketOwnershipSync {

    /** What this class needs from the game. The live one is {@code CoopLiveMarketEngine}. */
    public interface Engine {
        /** Every fingerprinted market (not hidden, in a permanent system), by market id. */
        Map<String, CoopMarketStateWatcher.MarketState> markets();

        /** The player faction's id ({@code "player"} in vanilla). */
        String playerFactionId();

        /** The player's commission faction id, or {@code null}/empty for none. */
        String commissionFactionId();

        /**
         * Gives a market to a faction. {@code playerCapture} is true only on the host, applying a
         * guest's capture, so the host's Nexerelin records it as the player's. Returns whether the
         * market changed.
         */
        boolean transferOwner(String marketId, String factionId, boolean playerCapture);

        /** Sets a market's size, population condition included. Returns whether it changed. */
        boolean setSize(String marketId, int size);

        /** The host's description of a new market, or {@code null} when it cannot be read. */
        String captureCreated(String marketId, String eventId);

        /** Builds a market the host described. Returns whether anything was applied. */
        boolean applyCreated(String encodedEvent);

        /** The campaign clock, for unique founding ids. */
        long timestamp();
    }

    /** The replicator's world-delta plumbing. */
    public interface Wire {
        /** Records in the ledger and sends; false (and nothing sent) when the ledger already had it. */
        boolean emit(CoopWorldDelta.Kind kind, String marketId, String payload);

        /** Records in the ledger and sends whatever the ledger held (baselines, corrections). */
        void emitBaseline(CoopWorldDelta.Kind kind, String marketId, String payload);
    }

    /** The host's answer to a guest's ownership change. */
    public enum Verdict {
        /** Keep it: the player's faction or commission took the market. */
        ACCEPT,
        /** The host already has that owner: nothing to do, and nothing to correct. */
        ALREADY,
        /** Undo it: the guest has a change no player made. The host sends its own owner back. */
        REFUSE
    }

    private final Engine engine;
    private final Wire wire;
    private final CoopMarketStateWatcher watcher = new CoopMarketStateWatcher();
    private int created;
    private int refused;

    public CoopMarketOwnershipSync(Engine engine, Wire wire) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.wire = Objects.requireNonNull(wire, "wire");
    }

    /**
     * One poll. The host reports owners, sizes and new NPC colonies; the guest reports owners only.
     * A new player colony is skipped: {@code COLONY_FOUNDED} already carries it.
     */
    public void poll(boolean host) {
        for (CoopMarketStateWatcher.Change change : watcher.diff(engine.markets())) {
            switch (change.kind()) {
                case OWNER -> {
                    if (wire.emit(CoopWorldDelta.Kind.MARKET_OWNER, change.marketId(), change.state())) {
                        CoopLog.info(CoopMarketOwnershipSync.class, "Coop market owner " + change.marketId()
                                + " -> " + change.state() + (host ? "" : " (guest capture, reported)"));
                    }
                }
                case SIZE -> {
                    if (host) {
                        wire.emit(CoopWorldDelta.Kind.MARKET_SIZE, change.marketId(), change.state());
                    }
                }
                case CREATED -> {
                    if (host) {
                        reportCreated(change.marketId());
                    }
                }
            }
        }
    }

    private void reportCreated(String marketId) {
        CoopMarketStateWatcher.MarketState state = watcher.last(marketId);
        if (state == null || state.playerOwned()
                || Objects.equals(state.factionId(), engine.playerFactionId())) {
            return;
        }
        String eventId = "npc:" + marketId + ":" + engine.timestamp() + ":" + (++created);
        String payload = engine.captureCreated(marketId, eventId);
        if (payload == null || payload.isEmpty()) {
            CoopLog.warn(CoopMarketOwnershipSync.class, "Coop could not read new NPC market " + marketId
                    + "; the guest will not have it and a reconnect will be refused");
            return;
        }
        wire.emit(CoopWorldDelta.Kind.MARKET_CREATED, marketId, payload);
        CoopLog.info(CoopMarketOwnershipSync.class, "Coop new NPC market " + marketId + " owner="
                + state.factionId() + " size=" + state.size());
    }

    /**
     * Host, before the ledger: decide a guest's ownership change. Returns whether the replicator
     * should go on to record, apply and rebroadcast it. A refusal sends the host's owner back.
     */
    public boolean admitGuestOwner(String marketId, String newOwner) {
        CoopMarketStateWatcher.MarketState hostState = engine.markets().get(marketId);
        if (hostState == null) {
            CoopLog.warn(CoopMarketOwnershipSync.class, "Coop guest reported owner " + newOwner + " for market "
                    + marketId + ", which the host does not have; dropped");
            return false;
        }
        Verdict verdict = judgeGuestOwner(newOwner, hostState.factionId(), engine.playerFactionId(),
                engine.commissionFactionId());
        switch (verdict) {
            case ACCEPT, ALREADY -> {
                return true;
            }
            default -> {
                refused++;
                CoopLog.warn(CoopMarketOwnershipSync.class, "Coop refused guest market owner " + marketId + " -> "
                        + newOwner + ": no player made that change; sending the host's owner "
                        + hostState.factionId() + " back");
                wire.emitBaseline(CoopWorldDelta.Kind.MARKET_OWNER, marketId, hostState.factionId());
                return false;
            }
        }
    }

    /**
     * The rule for a guest's ownership change. The guest's own invasions give a market to the
     * player's faction, or to the faction the player holds a commission with (Nexerelin's default
     * when commissioned); nothing else a guest runs should move a market.
     */
    public static Verdict judgeGuestOwner(String newOwner, String hostOwner, String playerFactionId,
                                          String commissionFactionId) {
        if (newOwner == null || newOwner.isEmpty()) {
            return Verdict.REFUSE;
        }
        if (newOwner.equals(hostOwner)) {
            return Verdict.ALREADY;
        }
        if (newOwner.equals(playerFactionId)) {
            return Verdict.ACCEPT;
        }
        if (commissionFactionId != null && !commissionFactionId.isEmpty()
                && newOwner.equals(commissionFactionId)) {
            return Verdict.ACCEPT;
        }
        return Verdict.REFUSE;
    }

    /**
     * Applies a market delta that passed the ledger. On the host that is only ever an admitted guest
     * capture ({@code MARKET_SIZE} and {@code MARKET_CREATED} are host-only and refused before here);
     * the host follows it with its own size for that market, because Nexerelin's invasion may have
     * shrunk the guest's copy and the host's transfer does not.
     */
    public void apply(CoopWorldDelta delta, boolean host) {
        Objects.requireNonNull(delta, "delta");
        switch (delta.kind()) {
            case MARKET_OWNER -> {
                engine.transferOwner(delta.entityId(), delta.newStateJson(), host);
                if (host) {
                    CoopMarketStateWatcher.MarketState state = engine.markets().get(delta.entityId());
                    if (state != null) {
                        wire.emitBaseline(CoopWorldDelta.Kind.MARKET_SIZE, delta.entityId(),
                                Integer.toString(state.size()));
                    }
                }
            }
            case MARKET_SIZE -> {
                int size = parseSize(delta.newStateJson());
                if (size > 0) {
                    engine.setSize(delta.entityId(), size);
                } else {
                    CoopLog.warn(CoopMarketOwnershipSync.class, "Coop MARKET_SIZE for " + delta.entityId()
                            + " carries no size: '" + delta.newStateJson() + "'");
                }
            }
            case MARKET_CREATED -> engine.applyCreated(delta.newStateJson());
            default -> {
                // Not a market kind: the replicator never routes one here.
            }
        }
    }

    /** Host, on a resume: every market's owner and size again, ledger or not. */
    public void rearm(boolean host) {
        if (!host) {
            return;
        }
        int sent = 0;
        for (Map.Entry<String, CoopMarketStateWatcher.MarketState> entry : engine.markets().entrySet()) {
            wire.emitBaseline(CoopWorldDelta.Kind.MARKET_OWNER, entry.getKey(), entry.getValue().factionId());
            wire.emitBaseline(CoopWorldDelta.Kind.MARKET_SIZE, entry.getKey(),
                    Integer.toString(entry.getValue().size()));
            sent++;
        }
        CoopLog.info(CoopMarketOwnershipSync.class, "Coop resent " + sent + " market owner/size baselines on resume");
    }

    /** Session end: the next poll re-seeds silently. */
    public void clear() {
        watcher.clear();
    }

    /** Guest owner changes the host refused this process (tests, diagnostics). */
    public int refusedCount() {
        return refused;
    }

    static int parseSize(String text) {
        if (text == null) {
            return -1;
        }
        try {
            int size = Integer.parseInt(text.trim());
            return size >= 1 && size <= 20 ? size : -1;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }
}
