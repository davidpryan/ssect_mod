package coop.colony;

import coop.campaign.CoopDelimited;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;

/**
 * Archon track ({@code coop.sharedAdmins}): one roster of colony administrators for the shared
 * faction, and one answer to who governs each colony.
 *
 * <h2>The gap this closes</h2>
 *
 * <p>Vanilla keeps hired administrators on the player's character data
 * ({@code CharacterDataAPI.getAdmins()}), so each player had their own: an administrator the guest
 * hired could not be put in charge of a colony from the host's game, and the colony's governor was
 * whatever each game last set. Both games also charged each player every salary on their own roster.
 *
 * <h2>Model</h2>
 *
 * <ul>
 *   <li>{@code roster}, {@link CoopFactionShare.Merge#MERGE}: every hired administrator (id and the
 *   {@code CoopPersonDetail} to rebuild them), plus a list of those let go. A two-phase set: an
 *   administrator hired on either side is hired on both, one let go on either side is let go on
 *   both and never comes back from an old copy. Letting go is seen as an id that was on the local
 *   roster at the last poll and is not now; the let-go ids are kept in the save
 *   ({@code coop.sharedAdmins.dismissed}) so a reload cannot bring one back.</li>
 *   <li>{@code gov}, {@link CoopFactionShare.Merge#LATEST}: per colony, who governs it: the player
 *   ({@code @self}, each game's own player character, which is what vanilla does), a rostered
 *   administrator ({@code p:id}) or an AI core ({@code core:id}, rebuilt from the core's own admin
 *   plugin on the other game; the core item itself left the cargo of whoever installed it).</li>
 * </ul>
 *
 * <p>Salaries: both games now hold the same roster, so each charges its player every salary. The
 * month-end colony split counts the {@code ADMIN} node while this rule is on
 * ({@link CoopColonyIncome#settledColonyTotals(com.fs.starfarer.api.campaign.econ.MonthlyReport, boolean)}),
 * which makes each player pay half, and the shared treasury then pays it once.
 */
public final class CoopAdminShare implements CoopFactionShare.Source {

    /** Wire id. */
    public static final String ID = "admin";
    public static final String ROSTER = "roster";
    public static final String GOVERNORS = "gov";
    /** The player governs the colony. */
    public static final String SELF = "@self";
    public static final String PERSON_PREFIX = "p:";
    public static final String CORE_PREFIX = "core:";

    /** Everything this reads and writes on the engine. */
    public interface Engine {
        /** Hired administrators, id to an encoded {@code CoopPersonDetail}. Null when unreadable. */
        Map<String, String> roster();

        boolean hire(String personId, String detail);

        /** Lets one go; a colony they governed falls back to the player. */
        boolean dismiss(String personId);

        /** The ids let go in this campaign (saved). */
        Set<String> dismissed();

        void markDismissed(String personId);

        /** Every player colony, market id to a governor token. Null when unreadable. */
        Map<String, String> governors();

        /** Sets the governors that differ. False when one of them could not be set. */
        boolean setGovernors(Map<String, String> wanted);
    }

    private final Engine engine;
    private final BooleanSupplier enabled;
    private Set<String> lastSeen;

    public CoopAdminShare(Engine engine, BooleanSupplier enabled) {
        this.engine = Objects.requireNonNull(engine, "engine");
        this.enabled = Objects.requireNonNull(enabled, "enabled");
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public boolean enabled() {
        boolean on = enabled.getAsBoolean();
        if (!on) {
            lastSeen = null;
        }
        return on;
    }

    @Override
    public CoopFactionShare.Merge merge(String key) {
        return ROSTER.equals(key) ? CoopFactionShare.Merge.MERGE : CoopFactionShare.Merge.LATEST;
    }

    @Override
    public Map<String, String> read() {
        Map<String, String> roster = engine.roster();
        Map<String, String> governors = engine.governors();
        if (roster == null || governors == null) {
            return null;
        }
        noteLocalDismissals(roster.keySet());
        Map<String, String> out = new LinkedHashMap<>();
        out.put(ROSTER, rosterBody(roster));
        out.put(GOVERNORS, governorsBody(governors));
        return out;
    }

    @Override
    public String apply(String key, String body) {
        if (ROSTER.equals(key)) {
            return applyRoster(body);
        }
        if (GOVERNORS.equals(key)) {
            return applyGovernors(body);
        }
        return null;
    }

    /** Session edge: forget the last poll, so nothing is read as let go. */
    @Override
    public void reset() {
        lastSeen = null;
    }

    private void noteLocalDismissals(Set<String> nowIds) {
        if (lastSeen != null) {
            Set<String> dismissed = engine.dismissed();
            for (String id : lastSeen) {
                if (!nowIds.contains(id) && !dismissed.contains(id)) {
                    engine.markDismissed(id);
                }
            }
        }
        lastSeen = new LinkedHashSet<>(nowIds);
    }

    private String rosterBody(Map<String, String> roster) {
        Set<String> dismissed = engine.dismissed();
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, String> admin : new TreeMap<>(roster).entrySet()) {
            if (admin.getKey() == null || admin.getKey().isEmpty() || dismissed.contains(admin.getKey())) {
                continue;
            }
            lines.add(CoopFactionShare.line("a", admin.getKey(), admin.getValue()));
        }
        for (String id : new TreeSet<>(dismissed)) {
            lines.add(CoopFactionShare.line("x", id));
        }
        return String.join("\n", lines);
    }

    private static String governorsBody(Map<String, String> governors) {
        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, String> entry : new TreeMap<>(governors).entrySet()) {
            if (entry.getKey() == null || entry.getKey().isEmpty() || entry.getValue() == null
                    || entry.getValue().isEmpty()) {
                continue;
            }
            lines.add(CoopFactionShare.line(entry.getKey(), entry.getValue()));
        }
        return String.join("\n", lines);
    }

    private String applyRoster(String body) {
        Map<String, String> adds = new LinkedHashMap<>();
        Set<String> gone = new LinkedHashSet<>();
        for (String line : CoopFactionShare.lines(body)) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() == 3 && "a".equals(fields.get(0)) && !fields.get(1).isEmpty()) {
                adds.put(fields.get(1), fields.get(2));
            } else if (fields.size() == 2 && "x".equals(fields.get(0)) && !fields.get(1).isEmpty()) {
                gone.add(fields.get(1));
            }
        }
        Map<String, String> roster = engine.roster();
        if (roster == null) {
            return null;
        }
        // Local lettings-go first, so the merge below cannot mistake one for a peer's re-hire.
        noteLocalDismissals(roster.keySet());
        Set<String> dismissed = engine.dismissed();
        for (String id : gone) {
            if (!dismissed.contains(id)) {
                engine.markDismissed(id);
            }
        }
        dismissed = engine.dismissed();
        boolean ok = true;
        for (String id : new ArrayList<>(roster.keySet())) {
            if (dismissed.contains(id)) {
                ok &= engine.dismiss(id);
            }
        }
        for (Map.Entry<String, String> add : adds.entrySet()) {
            if (!dismissed.contains(add.getKey()) && !roster.containsKey(add.getKey())) {
                ok &= engine.hire(add.getKey(), add.getValue());
            }
        }
        Map<String, String> after = engine.roster();
        if (after == null || !ok) {
            if (after != null) {
                lastSeen = new LinkedHashSet<>(after.keySet());
            }
            return null;
        }
        // What this apply did is not the local player letting anyone go.
        lastSeen = new LinkedHashSet<>(after.keySet());
        return rosterBody(after);
    }

    private String applyGovernors(String body) {
        Map<String, String> wanted = new LinkedHashMap<>();
        for (String line : CoopFactionShare.lines(body)) {
            List<String> fields = CoopDelimited.split(line);
            if (fields.size() == 2 && !fields.get(0).isEmpty() && !fields.get(1).isEmpty()) {
                wanted.put(fields.get(0), fields.get(1));
            }
        }
        Map<String, String> current = engine.governors();
        if (current == null) {
            return null;
        }
        Map<String, String> changed = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : wanted.entrySet()) {
            // A colony this game does not have is skipped: the colony set is the colony lifecycle's
            // business, and holding the whole section back for it would stall every other colony.
            if (current.containsKey(entry.getKey()) && !entry.getValue().equals(current.get(entry.getKey()))) {
                changed.put(entry.getKey(), entry.getValue());
            }
        }
        if (!changed.isEmpty() && !engine.setGovernors(changed)) {
            return null;
        }
        Map<String, String> after = engine.governors();
        return after == null ? null : governorsBody(after);
    }
}
