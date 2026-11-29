package coop.campaign;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.FactionAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.campaign.comm.IntelInfoPlugin;
import com.fs.starfarer.api.campaign.comm.IntelManagerAPI;
import com.fs.starfarer.api.impl.campaign.intel.FactionHostilityIntel;
import coop.handshake.CoopChecksum;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * The host's NPC wars on the guest's intel screen.
 *
 * <p><b>Why.</b> Vanilla's {@code FactionHostilityManager} starts and ends wars between two NPC
 * factions and posts a "Hostilities" entry for each ({@code FactionHostilityIntel}). The guest's copy
 * of the manager is on the suppressor's list, so its game never posts one. The war itself reaches the
 * guest (relations travel as {@code FACTION_REL_SET}), only the entry was missing: the guest saw two
 * factions turn hostile with no word of why.
 *
 * <p><b>How.</b> The same set shape as the expedition warnings, and on the same message: the host's
 * one-second warning poll reads its live {@code FactionHostilityIntel} entries into {@link Hostility}
 * records, and {@code EXPEDITION_WARNING} carries the set under {@code hostilities} whenever its hash
 * changes. The guest's five-second pass reconciles its {@link CoopHostilitiesIntel} entries to it.
 * The vanilla class cannot be built on the guest: its constructor sets the relation itself.
 *
 * <p>Pure apart from the engine-backed {@link #captureHost()} and {@link SectorWorld}; the decision
 * is {@link #plan}, unit-tested without a game.
 */
public final class CoopHostilities {

    private CoopHostilities() {
    }

    /**
     * One war. {@code oneId} and {@code twoId} in vanilla's order (by display name); identity ignores
     * the order. {@code ended} is the host's "Hostilities (Ended)" stage, the few days vanilla keeps
     * the entry after peace.
     */
    public record Hostility(String oneId, String twoId, boolean ended) {
        public Hostility {
            oneId = CoopDelimited.normalize(oneId);
            twoId = CoopDelimited.normalize(twoId);
        }

        /** The two factions, in a fixed order, so either way round names the same war. */
        public String identityKey() {
            return oneId.compareTo(twoId) <= 0 ? oneId + "\u001f" + twoId : twoId + "\u001f" + oneId;
        }

        String encode() {
            return CoopDelimited.field(oneId) + "|" + CoopDelimited.field(twoId) + "|" + (ended ? "1" : "0");
        }

        static Hostility decode(String line) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() != 3) {
                throw new IllegalArgumentException("Expected 3 hostility fields, got " + fields.size());
            }
            return new Hostility(fields.get(0), fields.get(1), "1".equals(fields.get(2).trim()));
        }
    }

    // ---- Codec ---------------------------------------------------------------------------------

    /** One record per line, sorted, so a set has one encoding. Empty is the empty set. */
    public static String encodeSet(Collection<Hostility> records) {
        return String.join("\n", lines(records));
    }

    public static List<Hostility> decodeSet(String encoded) {
        List<Hostility> records = new ArrayList<>();
        if (encoded == null || encoded.isEmpty()) {
            return records;
        }
        for (String line : encoded.split("\n", -1)) {
            records.add(Hostility.decode(line));
        }
        return records;
    }

    public static String setHash(Collection<Hostility> records) {
        return CoopChecksum.sha256Text(encodeSet(records));
    }

    private static List<String> lines(Collection<Hostility> records) {
        List<String> lines = new ArrayList<>();
        if (records != null) {
            for (Hostility record : records) {
                if (record != null) {
                    lines.add(record.encode());
                }
            }
        }
        lines.sort(null);
        return lines;
    }

    // ---- Host capture --------------------------------------------------------------------------

    /**
     * The host's wars, or {@code null} when this poll could not read them (no sector, no intel
     * manager), which is not the same as "no wars": the caller keeps the last set.
     */
    public static List<Hostility> captureHost() {
        try {
            SectorAPI sector = Global.getSector();
            IntelManagerAPI manager = sector == null ? null : sector.getIntelManager();
            if (manager == null) {
                return null;
            }
            List<IntelInfoPlugin> items = manager.getIntel(FactionHostilityIntel.class);
            Map<String, Hostility> byKey = new LinkedHashMap<>();
            if (items != null) {
                for (IntelInfoPlugin item : items) {
                    if (item instanceof FactionHostilityIntel war && !war.isEnded()) {
                        collapse(byKey, new Hostility(factionId(war.getOne()), factionId(war.getTwo()),
                                war.isEnding()));
                    }
                }
            }
            return new ArrayList<>(byKey.values());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopHostilities.class, "Failed to read the host's NPC wars", ex);
            return null;
        }
    }

    /**
     * A new war between two factions whose last one is still in its ended days is two entries on the
     * host; the guest shows one, the live one.
     */
    static void collapse(Map<String, Hostility> byKey, Hostility record) {
        if (record.oneId().isEmpty() || record.twoId().isEmpty()) {
            return;
        }
        Hostility existing = byKey.get(record.identityKey());
        if (existing == null || (existing.ended() && !record.ended())) {
            byKey.put(record.identityKey(), record);
        }
    }

    private static String factionId(FactionAPI faction) {
        return faction == null || faction.getId() == null ? "" : faction.getId();
    }

    // ---- Guest reconcile -----------------------------------------------------------------------

    public enum ActionType {
        /** Shown here, gone from the host's set: end the entry now. */
        REMOVE,
        /** Peace on the host: show "Hostilities Ended" and let the entry run out like vanilla's. */
        MARK_ENDED,
        /** A war this game does not show yet. */
        ADD
    }

    public record Action(ActionType type, Hostility record) {
        public Action {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(record, "record");
        }
    }

    /**
     * Removals first. A record the host already shows as ended is never added: a guest entry that
     * ran out its ended days a little before the host's must not come back.
     */
    public static List<Action> plan(Collection<Hostility> desired, Collection<Hostility> local) {
        Map<String, Hostility> want = new LinkedHashMap<>();
        if (desired != null) {
            for (Hostility record : desired) {
                if (record != null) {
                    collapse(want, record);
                }
            }
        }
        Map<String, Hostility> have = new LinkedHashMap<>();
        if (local != null) {
            for (Hostility record : local) {
                if (record != null) {
                    collapse(have, record);
                }
            }
        }
        List<Action> removes = new ArrayList<>();
        List<Action> others = new ArrayList<>();
        for (Map.Entry<String, Hostility> entry : have.entrySet()) {
            Hostility wanted = want.get(entry.getKey());
            Hostility mine = entry.getValue();
            if (wanted == null || (mine.ended() && !wanted.ended())) {
                // Gone, or a new war after a peace this game is still showing: the old entry goes.
                removes.add(new Action(ActionType.REMOVE, mine));
                if (wanted != null) {
                    others.add(new Action(ActionType.ADD, wanted));
                }
            } else if (wanted.ended() && !mine.ended()) {
                others.add(new Action(ActionType.MARK_ENDED, wanted));
            }
        }
        for (Map.Entry<String, Hostility> entry : want.entrySet()) {
            if (!have.containsKey(entry.getKey()) && !entry.getValue().ended()) {
                others.add(new Action(ActionType.ADD, entry.getValue()));
            }
        }
        List<Action> plan = new ArrayList<>(removes);
        plan.addAll(others);
        return plan;
    }

    /** What the guest's reconcile touches. */
    public interface World {
        /** The entries this game shows, an ended-stage entry as {@code ended}; ended ones left out. */
        List<Hostility> local();

        /** Shows a war; {@code announce} false adds it without a message (a session's first set). */
        void add(Hostility record, boolean announce);

        void markEnded(Hostility record);

        void remove(Hostility record);

        /** Refreshes every entry's staleness timer. */
        void touchAll();

        /**
         * Ends and removes this game's own vanilla entries; returns how many. Its manager is held
         * back, so they never advance or end, and vanilla's {@code addScriptsIfNeeded} starts its
         * three opening wars again on every load of a save that lacks the manager, which is every
         * guest save after a session.
         */
        int endLocalVanilla();
    }

    /** Applies the plan; returns how many steps it took, the guest's own entries ended included. */
    public static int apply(World world, Collection<Hostility> desired, boolean announce) {
        int ended = 0;
        try {
            ended = world.endLocalVanilla();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopHostilities.class, "Failed to end this game's own war entries", ex);
        }
        List<Action> plan = plan(desired, world.local());
        for (Action action : plan) {
            try {
                switch (action.type()) {
                    case REMOVE -> world.remove(action.record());
                    case MARK_ENDED -> world.markEnded(action.record());
                    case ADD -> world.add(action.record(), announce);
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopHostilities.class, "Failed to " + action.type() + " the war "
                        + action.record().oneId() + " / " + action.record().twoId(), ex);
            }
        }
        world.touchAll();
        return ended + plan.size();
    }

    /** The engine-backed world: the guest's {@link CoopHostilitiesIntel} entries. */
    public static final class SectorWorld implements World {
        private final IntelManagerAPI manager;

        public SectorWorld(IntelManagerAPI manager) {
            this.manager = Objects.requireNonNull(manager, "manager");
        }

        private List<CoopHostilitiesIntel> mirrors() {
            List<CoopHostilitiesIntel> out = new ArrayList<>();
            List<IntelInfoPlugin> items = manager.getIntel(CoopHostilitiesIntel.class);
            if (items != null) {
                for (IntelInfoPlugin item : items) {
                    if (item instanceof CoopHostilitiesIntel mirror && !mirror.isEnded()) {
                        out.add(mirror);
                    }
                }
            }
            return out;
        }

        private CoopHostilitiesIntel find(Hostility record) {
            for (CoopHostilitiesIntel mirror : mirrors()) {
                if (mirror.toRecord().identityKey().equals(record.identityKey())) {
                    return mirror;
                }
            }
            return null;
        }

        @Override
        public List<Hostility> local() {
            List<Hostility> out = new ArrayList<>();
            for (CoopHostilitiesIntel mirror : mirrors()) {
                out.add(mirror.toRecord());
            }
            return out;
        }

        @Override
        public void add(Hostility record, boolean announce) {
            manager.addIntel(new CoopHostilitiesIntel(record.oneId(), record.twoId()), !announce);
        }

        @Override
        public void markEnded(Hostility record) {
            CoopHostilitiesIntel mirror = find(record);
            if (mirror != null) {
                mirror.markEnded();
            }
        }

        @Override
        public void remove(Hostility record) {
            CoopHostilitiesIntel mirror = find(record);
            if (mirror != null) {
                mirror.endImmediately();
            }
        }

        @Override
        public void touchAll() {
            for (CoopHostilitiesIntel mirror : mirrors()) {
                mirror.touch();
            }
        }

        @Override
        public int endLocalVanilla() {
            List<IntelInfoPlugin> items = manager.getIntel(FactionHostilityIntel.class);
            if (items == null || items.isEmpty()) {
                return 0;
            }
            int ended = 0;
            for (IntelInfoPlugin item : new ArrayList<>(items)) {
                if (item instanceof FactionHostilityIntel war) {
                    // endImmediately, not endHostilties: the relation is the host's, and vanilla's
                    // own end would put back the one this game had before the war.
                    if (!war.isEnded()) {
                        war.endImmediately();
                    }
                    manager.removeIntel(war);
                    ended++;
                }
            }
            return ended;
        }

        /** Session end: every entry goes, as the expedition warnings do. */
        public int clearAll() {
            int cleared = 0;
            for (CoopHostilitiesIntel mirror : mirrors()) {
                mirror.endImmediately();
                cleared++;
            }
            return cleared;
        }
    }
}
