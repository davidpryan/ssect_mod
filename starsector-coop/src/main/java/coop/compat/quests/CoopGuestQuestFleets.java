package coop.compat.quests;

import coop.fleet.CoopNpcFleetSetSnapshot;
import coop.fleet.CoopNpcFleetSnapshot;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure decision half of the guest's own quests and bounties (Archon track, host policy
 * {@code coop.guestQuests}).
 *
 * <p><b>The problem.</b> The guest's game removes every NPC fleet it did not get from the host, a
 * quarter second after it appears ({@code CoopNpcFleetSuppressor}'s sweep). That is what keeps one
 * world, but it also deletes the target of any quest or bounty the guest takes on its own game: a
 * contact mission, a MagicLib bounty, a faction mod's quest.
 *
 * <p><b>The rule.</b> With the policy on, a fleet the guest's own game made is the guest's when it is
 * flagged as a quest fleet the way vanilla and MagicLib flag them ({@code $missionImportant}, which
 * {@code Misc.makeImportant} sets and HubMission, {@code PersonBountyIntel} and MagicLib's
 * {@code ActiveBounty} all use), when an intel object listens to it (how bounty and quest intels
 * watch their target), or when a mod set {@link #OPT_IN_FLAG} on it. The guest keeps such a fleet and
 * simulates it, so its quest completes in a real local battle; the host shows it as a mirror under
 * an id with {@link #ID_PREFIX}, which no host fleet id can collide with. Ownership is sticky: the
 * fleet is stamped {@link #OWNED_FLAG}, so it stays the guest's through a lapsed quest flag, a save
 * and a reload, until it is gone.
 *
 * <p>Ordinary world fleets (traders, patrols, raiders) carry none of these marks and are still swept,
 * so the guest's removed world spawners cannot leak back through this door.
 */
public final class CoopGuestQuestFleets {

    /** Host policy key; see {@code CoopOptionsRegistry.GUEST_QUESTS}. */
    public static final String KEY = "coop.guestQuests";
    /** Prefix of every guest-owned fleet id on the wire and on the host's mirrors. */
    public static final String ID_PREFIX = "guest:";
    /** Stamped on a guest fleet when it becomes the guest's; read back so ownership is sticky. */
    public static final String OWNED_FLAG = "$coopGuestQuestFleet";
    /** A mod can set this on a fleet it spawns to make it the guest's whatever else it carries. */
    public static final String OPT_IN_FLAG = "$coopGuestOwned";
    /** How often the guest sends its owned fleets while it has any. */
    static final long SEND_INTERVAL_MILLIS = 1000L;

    /** What the sweep knows about one fleet on the guest's game. */
    public record FleetFacts(String fleetId, boolean playerFleet, boolean station, boolean coopMirror,
                             boolean localEncounter, boolean missionImportant, boolean listenedByIntel,
                             boolean stampedOrOptedIn) {
    }

    /** What the guest's sweep should do with one fleet. */
    public enum Verdict {
        /** Not the guest's: the old rule decides. */
        NOT_OWNED,
        /** The guest's from before. */
        OWNED,
        /** The guest's from this pass on: stamp it and say so in the log. */
        NEWLY_OWNED
    }

    private final Set<String> owned = new LinkedHashSet<>();
    private boolean everSent;
    private boolean lastSentNonEmpty;
    private long lastSentAtMillis;
    private boolean forceSend = true;

    /** A real NPC fleet of this game: not the player, a station, a co-op mirror or a staged encounter. */
    public static boolean isLocalNpc(FleetFacts facts) {
        return facts != null && facts.fleetId() != null && !facts.fleetId().isBlank()
                && !facts.playerFleet() && !facts.station() && !facts.coopMirror() && !facts.localEncounter();
    }

    /** The quest marks, on a local NPC fleet. */
    public static boolean isQuestFleet(FleetFacts facts) {
        return isLocalNpc(facts)
                && (facts.stampedOrOptedIn() || facts.missionImportant() || facts.listenedByIntel());
    }

    /** Guest sweep: whether this fleet is the guest's, recording a new owner. */
    public Verdict judge(FleetFacts facts) {
        if (!isLocalNpc(facts)) {
            return Verdict.NOT_OWNED;
        }
        if (owned.contains(facts.fleetId())) {
            return Verdict.OWNED;
        }
        if (!isQuestFleet(facts)) {
            return Verdict.NOT_OWNED;
        }
        owned.add(facts.fleetId());
        return facts.stampedOrOptedIn() ? Verdict.OWNED : Verdict.NEWLY_OWNED;
    }

    /** Forgets owned fleets that are no longer in the game (destroyed, despawned). */
    public void retainPresent(Collection<String> presentIds) {
        owned.retainAll(presentIds == null ? Set.of() : new java.util.HashSet<>(presentIds));
    }

    public Set<String> owned() {
        return Collections.unmodifiableSet(owned);
    }

    public boolean owns(String fleetId) {
        return fleetId != null && owned.contains(fleetId);
    }

    /**
     * Guest: whether to send the owned set now. Every {@link #SEND_INTERVAL_MILLIS} while there is
     * anything to send; once more when the set becomes empty, so the host drops its last mirror; and at
     * once after {@link #rearm()} (session start or resume), so a host that lost its mirrors gets them
     * back.
     */
    public boolean shouldSend(boolean nonEmpty, long nowMillis) {
        if (forceSend || !everSent) {
            return true;
        }
        if (!nonEmpty && !lastSentNonEmpty) {
            return false;
        }
        if (!nonEmpty) {
            return true;
        }
        return nowMillis - lastSentAtMillis >= SEND_INTERVAL_MILLIS;
    }

    public void noteSent(boolean nonEmpty, long nowMillis) {
        everSent = true;
        forceSend = false;
        lastSentNonEmpty = nonEmpty;
        lastSentAtMillis = nowMillis;
    }

    /** Session start or resume: send the set on the next tick even if nothing changed. */
    public void rearm() {
        forceSend = true;
    }

    public static String wireId(String guestFleetId) {
        return ID_PREFIX + guestFleetId;
    }

    public static boolean isGuestOwnedId(String coopFleetId) {
        return coopFleetId != null && coopFleetId.startsWith(ID_PREFIX)
                && coopFleetId.length() > ID_PREFIX.length();
    }

    /**
     * Host: the part of a guest's set it accepts. Anything without the prefix is dropped, so a guest
     * can never address, replace or delete one of the host's own fleets through this channel.
     */
    public static CoopNpcFleetSetSnapshot acceptedFromGuest(CoopNpcFleetSetSnapshot set) {
        List<CoopNpcFleetSnapshot> kept = new ArrayList<>();
        if (set != null) {
            for (CoopNpcFleetSnapshot fleet : set.fleets()) {
                if (fleet != null && isGuestOwnedId(fleet.coopFleetId())) {
                    kept.add(fleet);
                }
            }
        }
        return CoopNpcFleetSetSnapshot.create(kept);
    }

    /**
     * Host: where the mirrors are drawn, in the guest's stream time. One send interval behind the
     * newest sample, advanced by wall time since it arrived, so a mirror glides between the 1 Hz
     * samples instead of jumping; never past the newest sample (a paused guest sends no new time).
     */
    public static double hostCursorSeconds(double newestSampleSeconds, long receivedAtMillis, long nowMillis) {
        if (Double.isNaN(newestSampleSeconds)) {
            return Double.NaN;
        }
        double behind = newestSampleSeconds - SEND_INTERVAL_MILLIS / 1000.0;
        double advanced = behind + Math.max(0L, nowMillis - receivedAtMillis) / 1000.0;
        return Math.min(newestSampleSeconds, advanced);
    }
}
