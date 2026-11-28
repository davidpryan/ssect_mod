package data.scripts.coopcombat.util;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.combat.CombatEngineAPI;
import org.lwjgl.util.vector.Vector2f;

import java.util.Collection;
import java.util.Map;

/**
 * starsector-coop pairing: a player flying from another computer. starsector-coop receives the
 * partner's keys and mouse over its own network link and writes them into engine custom data each
 * frame; this reads them, so that player's actions count as held exactly as if their keys were down
 * on this keyboard, and their mouse gives an aim point.
 *
 * <pre>
 * engine.getCustomData()["coop.remotePilot.p" + playerId] = Map {
 *   "actions"  : Collection&lt;String&gt;  action names held now (TURN_LEFT, FIRE, ...)
 *   "aim"      : float[2]           world point to aim at, absent when not aiming
 *   "atMillis" : Number             wall clock when starsector-coop received it
 * }
 * </pre>
 *
 * Anything older than {@link #STALE_MILLIS}, or of the wrong shape, counts as nothing held.
 *
 * <p>Test runs only: while starsector-coop's test bridge is on it also writes
 * {@code coop.remotePilot.testAiWhenAway = Boolean.TRUE}. Then a seat that had live input in this
 * battle and none for {@link #AWAY_AFTER_MILLIS} is {@link #away}, and the ship's AI flies it until
 * the next input, so a test battle keeps moving while the runner has the other window in front (the
 * fork's own {@code coop.remotePilot.seenAt.p<N>} key remembers when the seat last had input;
 * starsector-coop never reads it). In a normal game the key is never written and an idle partner's
 * ship waits for them. Only
 * plain JDK types cross between the two mods. Which ship each player flies goes back to
 * starsector-coop as {@code coop.pilotedShip.p<N>} ({@link PartnerShips#PILOTED_SHIP_PREFIX}), so it can
 * centre the partner's view on it.
 */
public final class RemotePilot {

    public static final String KEY_PREFIX = "coop.remotePilot.p";
    /**
     * A little longer than starsector-coop's own 600 ms, so the two limits never fight. Long enough to
     * ride out a TCP retransmit on an internet link without letting go of held keys.
     */
    public static final long STALE_MILLIS = 700L;
    /** starsector-coop writes {@code Boolean.TRUE} here only in a test run (its test bridge on). */
    public static final String KEY_TEST_AI_WHEN_AWAY = "coop.remotePilot.testAiWhenAway";
    /** Fork-internal: the wall clock when this seat last had live remote input in this battle. */
    public static final String SEEN_PREFIX = "coop.remotePilot.seenAt.p";
    /**
     * In a test run, after live input this battle, this long with none and the AI flies the seat's
     * ship. Long enough that a moment's alt-tab or a lost packet never hands the ship over.
     */
    public static final long AWAY_AFTER_MILLIS = 3_000L;

    private RemotePilot() {
    }

    /** The live entry for a player, or null if there is none or it is stale or malformed. */
    static Map<?, ?> entry(Map<String, Object> customData, int playerId, long nowMillis) {
        if (customData == null) {
            return null;
        }
        Object value = customData.get(KEY_PREFIX + playerId);
        if (!(value instanceof Map)) {
            return null;
        }
        Map<?, ?> entry = (Map<?, ?>) value;
        Object at = entry.get("atMillis");
        if (!(at instanceof Number)) {
            return null;
        }
        long age = nowMillis - ((Number) at).longValue();
        if (age > STALE_MILLIS || age < -STALE_MILLIS) {
            return null;
        }
        return entry;
    }

    public static boolean held(Map<String, Object> customData, int playerId, String action, long nowMillis) {
        if (action == null) {
            return false;
        }
        Map<?, ?> entry = entry(customData, playerId, nowMillis);
        if (entry == null) {
            return false;
        }
        Object actions = entry.get("actions");
        return actions instanceof Collection && ((Collection<?>) actions).contains(action);
    }

    /** The world point the remote player aims at, or null. A new vector each call. */
    public static Vector2f aim(Map<String, Object> customData, int playerId, long nowMillis) {
        Map<?, ?> entry = entry(customData, playerId, nowMillis);
        if (entry == null) {
            return null;
        }
        Object aim = entry.get("aim");
        if (!(aim instanceof float[]) || ((float[]) aim).length < 2) {
            return null;
        }
        float[] xy = (float[]) aim;
        if (!Float.isFinite(xy[0]) || !Float.isFinite(xy[1])) {
            return null;
        }
        return new Vector2f(xy[0], xy[1]);
    }

    /** True while a remote player is sending input for this seat. */
    public static boolean active(Map<String, Object> customData, int playerId, long nowMillis) {
        return entry(customData, playerId, nowMillis) != null;
    }

    /**
     * Whether, in a test run ({@link #KEY_TEST_AI_WHEN_AWAY}), a remote player flew this seat in this
     * battle and has sent nothing for {@link #AWAY_AFTER_MILLIS}. Never in a normal game, and never for
     * a seat nobody flew from another computer, so players on this keyboard keep exactly the shipped
     * behaviour. Records live input as it goes.
     */
    public static boolean away(Map<String, Object> customData, int playerId, long nowMillis) {
        if (customData == null || playerId <= 1 || !Boolean.TRUE.equals(customData.get(KEY_TEST_AI_WHEN_AWAY))) {
            return false;
        }
        if (entry(customData, playerId, nowMillis) != null) {
            customData.put(SEEN_PREFIX + playerId, nowMillis);
            return false;
        }
        Object seen = customData.get(SEEN_PREFIX + playerId);
        if (!(seen instanceof Number)) {
            return false;
        }
        long since = nowMillis - ((Number) seen).longValue();
        return since >= AWAY_AFTER_MILLIS || since <= -AWAY_AFTER_MILLIS;
    }

    // ---- against the live engine -----------------------------------------------------------------

    private static Map<String, Object> liveData() {
        try {
            CombatEngineAPI engine = Global.getCombatEngine();
            return engine == null ? null : engine.getCustomData();
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean heldNow(int playerId, String action) {
        if (playerId <= 1) {
            return false;
        }
        return held(liveData(), playerId, action, System.currentTimeMillis());
    }

    public static boolean awayNow(int playerId) {
        if (playerId <= 1) {
            return false;
        }
        return away(liveData(), playerId, System.currentTimeMillis());
    }

    public static Vector2f aimNow(int playerId) {
        if (playerId <= 1) {
            return null;
        }
        return aim(liveData(), playerId, System.currentTimeMillis());
    }
}
