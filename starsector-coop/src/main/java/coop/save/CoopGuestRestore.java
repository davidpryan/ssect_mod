package coop.save;

import coop.campaign.CoopShipDetail;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Issue #114: a guest whose game crashed gets back what its fleet gained since its last save.
 *
 * <p><b>The gap.</b> A crashed guest rejoins from its newest save. The host kept running, so the
 * shared wallet, XP and standings are current, but the guest's fleet, cargo and officers go back to
 * the save: with the shared wallet on, a purchase made after the save is gone while its credits stay
 * spent, and a sale reappears in the hold while its credits stay earned.
 *
 * <p><b>The fix.</b> The guest already sends the host a {@link CoopGuestSnapshot} every 30 seconds.
 * When a guest finishes the seed lock and the host holds a snapshot of that guest, the host offers it
 * ({@code GUEST_RESTORE_OFFER}, reliable). The guest checks that the snapshot is newer than the save
 * it loaded and differs from its fleet, and only then asks the player: restore the fleet as the host
 * last saw it, or keep the save's fleet. Never without asking.
 *
 * <p><b>When the host offers</b> ({@link #decide}): its live snapshot (the store is cleared on every
 * game load, so it was captured by this host process in this loaded game), the same campaign, the
 * same guest player id, and an offer for that snapshot not already answered.
 *
 * <p><b>When the guest asks</b> ({@link #newerThanSave}, then {@link Plan#isEmpty}): "newer" is decided
 * on the guest's own wall clock, not the campaign clock. The snapshot's {@code capturedAtMillis} and
 * the save's {@code coop.savedAtMillis} stamp ({@code CoopGuestSnapshotStore#stampSaveTime}) are both
 * read off the guest's machine, so they compare across its restart. The campaign clock cannot do
 * this: trading happens docked, with the clock paused, so the crash this exists for usually has the
 * same campaign date as the save. A save without the stamp (written before issue #114) is never
 * offered over: an older snapshot cannot then be told from a newer one.
 *
 * <p><b>Why the host stops taking snapshots while an offer is out</b> ({@link HostState}). The guest's
 * first snapshot after a rejoin describes the save's fleet. Taken as the newest, it would replace the
 * very copy being offered, and a host save made while the guest decides would write the save's fleet
 * into the host save. So from the offer until the guest's answer arrives the host keeps the old copy;
 * the guest holds its snapshots while it decides and then names the offer it answered on every later
 * snapshot of the session, so a lost answer cannot wedge the host.
 *
 * <p><b>What a restore covers</b> ({@link #plan}): ships added or removed since the save (rebuilt from
 * their refit detail), ships refitted since the save, cargo, officers (added, removed, level and
 * skills), and credits only when the shared wallet is off (with it on the wallet is already right,
 * and writing it would be mirrored to the host as a spend). Not covered: hull and CR of ships still
 * in the fleet, fleet position, missions, contacts, storage, story points, the player's own skills.
 *
 * <p>Pure: no engine types, so every branch is unit-tested with no game.
 * {@code CoopGuestRestoreApplier} is the engine side.
 */
public final class CoopGuestRestore {

    /** Wire field names on {@code GUEST_SNAPSHOT}: the offer this guest answered, and how. */
    public static final String FIELD_ANSWER_OFFER = "restoreAnswerOffer";
    public static final String FIELD_ANSWER_OUTCOME = "restoreAnswerOutcome";

    /** Cargo differences smaller than this are float noise, not a stack. */
    static final double CARGO_EPSILON = 1e-3;
    /** Credit differences smaller than this are rounding. */
    static final double CREDITS_EPSILON = 1d;

    private CoopGuestRestore() {
    }

    /** Why the host did or did not offer. Only {@link #OFFER} sends anything. */
    public enum Decision {
        OFFER,
        NO_SNAPSHOT,
        OTHER_CAMPAIGN,
        OTHER_PLAYER,
        ALREADY_ANSWERED
    }

    /** How the guest answered. */
    public enum Outcome {
        APPLIED,
        KEPT,
        /** The offer matched the guest's fleet; no question was asked. */
        NOTHING_TO_RESTORE,
        /** The guest's save is as new as the snapshot or newer (a normal rejoin); no question. */
        NOT_NEWER,
        /** The offer did not belong to this guest's campaign or could not be read. */
        REFUSED;

        public String wire() {
            return name().toLowerCase(Locale.ROOT);
        }

        public static Outcome fromWire(String value) {
            if (value == null) {
                return null;
            }
            for (Outcome outcome : values()) {
                if (outcome.wire().equals(value.trim())) {
                    return outcome;
                }
            }
            return null;
        }
    }

    /** The id of an offer: one per snapshot, stable across a resend. */
    public static String offerId(CoopGuestSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        return snapshot.getPlayerId() + "@" + snapshot.getCapturedAtMillis();
    }

    /**
     * Host: whether to offer {@code latest} to a guest that has just passed the seed lock.
     *
     * @param answered offer ids already answered in this host process
     */
    public static Decision decide(CoopGuestSnapshot latest, String hostCampaignId, String guestPlayerId,
                                  Set<String> answered) {
        if (latest == null) {
            return Decision.NO_SNAPSHOT;
        }
        String campaign = trim(hostCampaignId);
        if (campaign.isEmpty() || !campaign.equals(trim(latest.getCampaignId()))) {
            return Decision.OTHER_CAMPAIGN;
        }
        String player = trim(guestPlayerId);
        if (player.isEmpty() || !player.equals(trim(latest.getPlayerId()))) {
            return Decision.OTHER_PLAYER;
        }
        if (answered != null && answered.contains(offerId(latest))) {
            return Decision.ALREADY_ANSWERED;
        }
        return Decision.OFFER;
    }

    /** One greppable log line for a decision. */
    public static String decisionLine(Decision decision, CoopGuestSnapshot latest) {
        return "Coop guest restore decision=" + decision
                + (latest == null ? "" : " snapshotClock=" + latest.getCampaignClock()
                        + " offerId=" + offerId(latest) + " " + latest.summary());
    }

    /**
     * Guest: whether {@code snapshot} was captured after the save this game loaded. Both times are
     * this machine's wall clock; {@code savedAtMillis <= 0} (a save from before the stamp) is never
     * "older", because nothing can then rule out offering an older fleet over a newer one.
     */
    public static boolean newerThanSave(CoopGuestSnapshot snapshot, long savedAtMillis) {
        return snapshot != null && savedAtMillis > 0L && snapshot.getCapturedAtMillis() > savedAtMillis;
    }

    // ---- Host side -----------------------------------------------------------------------------

    /**
     * The host's half: the offer it has made this session and whether it is still waiting for the
     * answer. Lives in the pump; {@link #endSession()} is called at session end.
     */
    public static final class HostState {
        private CoopGuestSnapshot stashed;
        private String outstanding;
        private boolean sent;
        private final Set<String> answered = new LinkedHashSet<>();

        /** Records an offer to send. From now until the answer, guest snapshots are not taken. */
        public void stash(CoopGuestSnapshot snapshot) {
            stashed = Objects.requireNonNull(snapshot, "snapshot");
            outstanding = offerId(snapshot);
            sent = false;
        }

        /** The offer still to be put on the wire, or null. */
        public CoopGuestSnapshot toSend() {
            return sent ? null : stashed;
        }

        public void markSent() {
            sent = true;
        }

        /** The offer awaiting an answer, or null. */
        public String outstandingOfferId() {
            return outstanding;
        }

        /**
         * Whether a guest snapshot that names {@code answerOfferId} (or {@code ""}) may replace the
         * host's copy. True with no offer out, or when it carries the answer to the one that is out;
         * the answer also retires the offer for good.
         */
        public boolean acceptSnapshot(String answerOfferId) {
            if (outstanding == null) {
                return true;
            }
            if (outstanding.equals(trim(answerOfferId))) {
                answered.add(outstanding);
                outstanding = null;
                stashed = null;
                sent = false;
                return true;
            }
            return false;
        }

        /** Offer ids answered in this host process; read by {@link #decide}. */
        public Set<String> answered() {
            return Collections.unmodifiableSet(answered);
        }

        /**
         * Session over: an unanswered offer is dropped, not marked answered, so the same snapshot can
         * be offered when the guest comes back.
         */
        public void endSession() {
            stashed = null;
            outstanding = null;
            sent = false;
        }
    }

    // ---- Guest side ----------------------------------------------------------------------------

    /** The guest's half: the offer on screen, and the answer every later snapshot carries. */
    public static final class GuestState {
        private String pendingId;
        private CoopGuestSnapshot pending;
        private final Set<String> answered = new LinkedHashSet<>();
        /** How each answered offer was answered, so a re-offer in a later session can be told again. */
        private final Map<String, Outcome> outcomes = new LinkedHashMap<>();
        private String lastAnswerId = "";
        private Outcome lastOutcome;

        /**
         * An offer arrived. False for one already answered or already pending (a reliable replay),
         * which the caller ignores.
         *
         * <p>An offer answered in an earlier session that comes again before anything has been
         * answered in this one is the host saying it never heard that answer (it reached no snapshot
         * before the session ended). It is still never asked again, but its answer is re-armed, so the
         * next snapshot names it and the host stops holding snapshots back.
         */
        public boolean receive(String offerId, CoopGuestSnapshot snapshot) {
            String id = trim(offerId);
            if (!id.isEmpty() && answered.contains(id) && lastAnswerId.isEmpty() && outcomes.containsKey(id)) {
                lastAnswerId = id;
                lastOutcome = outcomes.get(id);
                return false;
            }
            if (id.isEmpty() || snapshot == null || answered.contains(id) || id.equals(pendingId)) {
                return false;
            }
            pendingId = id;
            pending = snapshot;
            return true;
        }

        public CoopGuestSnapshot pending() {
            return pending;
        }

        public String pendingOfferId() {
            return pendingId;
        }

        /** While an offer is undecided the guest sends no snapshots; see {@link CoopGuestRestore}. */
        public boolean holdsSnapshots() {
            return pending != null;
        }

        /**
         * An offer that could not even be read is answered without being pending, so the host stops
         * waiting for it. No-op for an empty id.
         */
        public void answerUnread(String offerId, Outcome outcome) {
            String id = trim(offerId);
            if (id.isEmpty()) {
                return;
            }
            if (id.equals(pendingId)) {
                answer(outcome);
                return;
            }
            answered.add(id);
            lastAnswerId = id;
            lastOutcome = Objects.requireNonNull(outcome, "outcome");
            outcomes.put(id, outcome);
        }

        /** The pending offer is answered. No-op without one. */
        public void answer(Outcome outcome) {
            if (pendingId == null) {
                return;
            }
            answered.add(pendingId);
            lastAnswerId = pendingId;
            lastOutcome = Objects.requireNonNull(outcome, "outcome");
            outcomes.put(pendingId, outcome);
            pendingId = null;
            pending = null;
        }

        /** The offer id every later snapshot names, or {@code ""}. */
        public String lastAnswerOfferId() {
            return lastAnswerId;
        }

        public Outcome lastOutcome() {
            return lastOutcome;
        }

        /**
         * Session over: an undecided offer goes with it (the host drops its side too). Answered offers
         * stay answered, with their outcomes, so a re-offer next session is told again, not asked.
         */
        public void endSession() {
            pendingId = null;
            pending = null;
            lastAnswerId = "";
            lastOutcome = null;
        }
    }

    // ---- The plan ------------------------------------------------------------------------------

    /** One ship in the guest's fleet now. */
    public record CurrentShip(String memberId, String detail, boolean flagship) {
        public CurrentShip {
            memberId = trim(memberId);
            detail = detail == null ? "" : detail;
        }
    }

    /** One officer in the guest's fleet now. */
    public record CurrentOfficer(String name, int level, String skills) {
        public CurrentOfficer {
            name = trim(name);
            skills = normalizeSkills(skills);
        }
    }

    /** The guest's fleet now, read by the applier. */
    public record Current(List<CurrentShip> ships, List<CoopGuestSnapshot.CargoStack> cargo,
                          List<CurrentOfficer> officers, double credits) {
        public Current {
            ships = ships == null ? List.of() : List.copyOf(ships);
            cargo = cargo == null ? List.of() : List.copyOf(cargo);
            officers = officers == null ? List.of() : List.copyOf(officers);
        }
    }

    /** One cargo change: {@code delta} > 0 adds, < 0 removes. */
    public record CargoDelta(String type, String id, double delta) {
    }

    /** Everything a restore changes. */
    public record Plan(List<String> removeShips, List<CoopGuestSnapshot.Ship> addShips,
                       List<CoopGuestSnapshot.Ship> refitShips, List<String> keptFlagship,
                       List<CargoDelta> cargo, List<String> removeOfficers,
                       List<CoopGuestSnapshot.Officer> addOfficers,
                       List<CoopGuestSnapshot.Officer> updateOfficers,
                       double creditsDelta) {
        public Plan {
            removeShips = List.copyOf(removeShips);
            addShips = List.copyOf(addShips);
            refitShips = List.copyOf(refitShips);
            keptFlagship = List.copyOf(keptFlagship);
            cargo = List.copyOf(cargo);
            removeOfficers = List.copyOf(removeOfficers);
            addOfficers = List.copyOf(addOfficers);
            updateOfficers = List.copyOf(updateOfficers);
        }

        /** True when the restore would change nothing, so no question is asked. */
        public boolean isEmpty() {
            return removeShips.isEmpty() && addShips.isEmpty() && refitShips.isEmpty()
                    && cargo.isEmpty() && removeOfficers.isEmpty() && addOfficers.isEmpty()
                    && updateOfficers.isEmpty() && creditsDelta == 0d;
        }

        /** What the dialog lists, one plain line each (ASCII only: the campaign font). */
        public List<String> describe() {
            List<String> lines = new ArrayList<>();
            if (!addShips.isEmpty()) {
                lines.add(addShips.size() + " ship(s) back in the fleet: " + shipNames(addShips));
            }
            if (!removeShips.isEmpty()) {
                lines.add(removeShips.size() + " ship(s) leave the fleet (sold or lost after your save)");
            }
            if (!refitShips.isEmpty()) {
                lines.add(refitShips.size() + " ship(s) get their newer refit: " + shipNames(refitShips));
            }
            if (!cargo.isEmpty()) {
                lines.add(cargo.size() + " cargo stack(s) change");
            }
            int officerChanges = addOfficers.size() + removeOfficers.size() + updateOfficers.size();
            if (officerChanges > 0) {
                lines.add(officerChanges + " officer change(s)");
            }
            if (creditsDelta != 0d) {
                lines.add("credits " + (creditsDelta > 0 ? "+" : "") + Math.round(creditsDelta));
            }
            return lines;
        }

        /** One greppable log line. */
        public String summary() {
            return "addShips=" + addShips.size() + " removeShips=" + removeShips.size()
                    + " refitShips=" + refitShips.size() + " keptFlagship=" + keptFlagship.size()
                    + " cargoDeltas=" + cargo.size() + " addOfficers=" + addOfficers.size()
                    + " removeOfficers=" + removeOfficers.size()
                    + " updateOfficers=" + updateOfficers.size()
                    + " creditsDelta=" + Math.round(creditsDelta);
        }

        private static String shipNames(List<CoopGuestSnapshot.Ship> ships) {
            StringBuilder out = new StringBuilder();
            int shown = 0;
            for (CoopGuestSnapshot.Ship ship : ships) {
                if (shown == 4) {
                    out.append(", ...");
                    break;
                }
                if (shown > 0) {
                    out.append(", ");
                }
                String name = ship.getShipName().isEmpty() ? ship.getHullId() : ship.getShipName();
                out.append(name);
                shown++;
            }
            return out.toString();
        }
    }

    /**
     * What restoring {@code snapshot} over {@code current} changes.
     *
     * <p>Ships pair by fleet member id, which a save keeps. A ship in the fleet and not in the
     * snapshot leaves, except the flagship the player captains (a fleet without it has no player
     * ship; it is listed in {@link Plan#keptFlagship}). A ship in both is rebuilt only when its refit
     * differs; hull and CR alone never count (they move every frame, and are not restored). Officers
     * pair by name. Cargo pairs by item type and id.
     *
     * @param restoreCredits false while the shared wallet runs: its balance is already current
     */
    public static Plan plan(CoopGuestSnapshot snapshot, Current current, boolean restoreCredits) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(current, "current");

        Map<String, CurrentShip> now = new LinkedHashMap<>();
        for (CurrentShip ship : current.ships()) {
            if (!ship.memberId().isEmpty()) {
                now.put(ship.memberId(), ship);
            }
        }
        Set<String> wanted = new LinkedHashSet<>();
        List<CoopGuestSnapshot.Ship> add = new ArrayList<>();
        List<CoopGuestSnapshot.Ship> refit = new ArrayList<>();
        for (CoopGuestSnapshot.Ship ship : snapshot.getShips()) {
            String id = trim(ship.getFleetMemberId());
            if (!id.isEmpty()) {
                wanted.add(id);
            }
            CurrentShip have = id.isEmpty() ? null : now.get(id);
            if (have == null) {
                add.add(ship);
            } else if (!sameFit(have.detail(), ship.getDetail())) {
                refit.add(ship);
            }
        }
        List<String> remove = new ArrayList<>();
        List<String> keptFlagship = new ArrayList<>();
        for (CurrentShip ship : now.values()) {
            if (wanted.contains(ship.memberId())) {
                continue;
            }
            if (ship.flagship()) {
                keptFlagship.add(ship.memberId());
            } else {
                remove.add(ship.memberId());
            }
        }

        List<CargoDelta> cargo = new ArrayList<>();
        Map<String, Double> target = cargoTotals(snapshot.getCargo());
        Map<String, Double> have = cargoTotals(current.cargo());
        Set<String> keys = new LinkedHashSet<>(target.keySet());
        keys.addAll(have.keySet());
        for (String key : keys) {
            double delta = target.getOrDefault(key, 0d) - have.getOrDefault(key, 0d);
            if (Math.abs(delta) < CARGO_EPSILON) {
                continue;
            }
            int split = key.indexOf('\u0000');
            cargo.add(new CargoDelta(key.substring(0, split), key.substring(split + 1), delta));
        }

        Map<String, List<CurrentOfficer>> officersNow = new LinkedHashMap<>();
        for (CurrentOfficer officer : current.officers()) {
            officersNow.computeIfAbsent(officer.name(), k -> new ArrayList<>()).add(officer);
        }
        List<CoopGuestSnapshot.Officer> addOfficers = new ArrayList<>();
        List<CoopGuestSnapshot.Officer> updateOfficers = new ArrayList<>();
        for (CoopGuestSnapshot.Officer officer : snapshot.getOfficers()) {
            List<CurrentOfficer> sameName = officersNow.get(trim(officer.getName()));
            if (sameName == null || sameName.isEmpty()) {
                addOfficers.add(officer);
                continue;
            }
            CurrentOfficer match = sameName.remove(0);
            if (match.level() != officer.getLevel()
                    || !match.skills().equals(normalizeSkills(officer.getSkills()))) {
                updateOfficers.add(officer);
            }
        }
        List<String> removeOfficers = new ArrayList<>();
        for (List<CurrentOfficer> left : officersNow.values()) {
            for (CurrentOfficer officer : left) {
                removeOfficers.add(officer.name());
            }
        }

        double creditsDelta = 0d;
        if (restoreCredits) {
            double delta = snapshot.getCredits() - current.credits();
            if (Math.abs(delta) >= CREDITS_EPSILON) {
                creditsDelta = delta;
            }
        }
        return new Plan(remove, add, refit, keptFlagship, cargo, removeOfficers, addOfficers,
                updateOfficers, creditsDelta);
    }

    /**
     * Whether two encoded ship details are the same fit: everything but member id, CR and hull
     * damage (recursively through modules), compared order-free by {@link CoopShipDetail#sameShip}.
     * An empty or unreadable side counts as the same, because
     * a rebuild from nothing would be a downgrade, not a restore.
     */
    static boolean sameFit(String a, String b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty() || a.equals(b)) {
            return true;
        }
        try {
            return fitKey(CoopShipDetail.decode(a)).sameShip(fitKey(CoopShipDetail.decode(b)));
        } catch (RuntimeException ex) {
            return true;
        }
    }

    private static CoopShipDetail fitKey(CoopShipDetail detail) {
        Map<String, CoopShipDetail> modules = new TreeMap<>();
        for (Map.Entry<String, CoopShipDetail> entry : detail.modules().entrySet()) {
            modules.put(entry.getKey(), fitKey(entry.getValue()));
        }
        return new CoopShipDetail("", detail.shipName(), detail.baseVariantId(), detail.hullSpecId(),
                0f, detail.vents(), detail.caps(), detail.permaMods(), detail.sMods(),
                detail.sModdedBuiltIns(), detail.refitMods(), detail.suppressedMods(),
                detail.weapons(), detail.wings(), detail.weaponGroups(), 1f, detail.displayName(),
                modules);
    }

    private static Map<String, Double> cargoTotals(List<CoopGuestSnapshot.CargoStack> stacks) {
        Map<String, Double> totals = new LinkedHashMap<>();
        for (CoopGuestSnapshot.CargoStack stack : stacks) {
            String type = trim(stack.getType());
            String id = trim(stack.getId());
            if (type.isEmpty() || "NULL".equals(type) || id.isEmpty()) {
                continue;
            }
            totals.merge(type + '\u0000' + id, stack.getQuantity(), Double::sum);
        }
        return totals;
    }

    /** Skill lists compare as sets of {@code id:level}, order and float spelling aside. */
    static String normalizeSkills(String skills) {
        if (skills == null || skills.isBlank()) {
            return "";
        }
        TreeMap<String, Float> byId = new TreeMap<>();
        for (String part : skills.split(",")) {
            String entry = part.trim();
            int colon = entry.lastIndexOf(':');
            if (colon <= 0) {
                continue;
            }
            try {
                byId.put(entry.substring(0, colon), Float.parseFloat(entry.substring(colon + 1)));
            } catch (NumberFormatException ignored) {
                // A skill row we cannot read is left out of both sides alike.
            }
        }
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, Float> entry : byId.entrySet()) {
            if (entry.getValue() <= 0f) {
                continue;
            }
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(entry.getKey()).append(':').append(entry.getValue());
        }
        return out.toString();
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
