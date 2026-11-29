package coop.compat.nex;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import com.fs.starfarer.api.campaign.SectorAPI;

import coop.util.CoopLog;

/**
 * The Nexerelin new-game settings a co-op campaign was started with, written down so the two
 * computers can compare them.
 *
 * <p>Nexerelin replaces the vanilla new-game screens with its own, and it remembers the last
 * settings each computer used (its {@code nex_setupData} and {@code nex_questSkip} files in
 * {@code saves/common}). Two players who have each played Nexerelin before therefore start from
 * different defaults, and a random sector, a different number of systems, a different set of
 * factions or a different start faction gives two different sectors. The seed lock catches that
 * as a fingerprint mismatch, but the reason it gives is two hashes. With this record the guest can
 * say which Nexerelin settings differ.
 *
 * <p>Settings that do not change the generated sector but do change the shared game (hard mode,
 * the stipend, faction respawns, quest skips) cannot show up in the fingerprint at all, so the
 * guest warns about those even when the sectors match. Per-player choices (starting officers,
 * d-mods, care package, start location) are left out: they are allowed to differ.
 *
 * <p>Captured at {@code onNewGameAfterProcGen}, while Nexerelin's setup singleton still holds this
 * game's choices, into sector persistent data, so it rides the save. Read through
 * {@link MethodHandles}; nothing here links against Nexerelin.
 */
public final class CoopNexSetupRecord {

    /** Sector persistent data key. */
    public static final String PERSISTENT_KEY = "coop.nexSetup";

    /** Settings that shape the sector both computers generate, in display order. */
    static final List<String> WORLD = List.of(
            "corvusMode", "startScenario", "startingFaction", "freeStart",
            "numSystems", "numPlanets", "numStations", "maxPlanetsPerSystem", "maxMarketsPerSystem",
            "randomColonies", "randomColoniesMaxSize", "procGenColonySizeOffset",
            "prismMarketPresent", "randomAntiochEnabled", "factionsOff", "useFactionWeights",
            "randomFactionWeights", "homeworldPickMode", "homeworldAllowNeighbors");

    /** Settings that leave the sector alone but change how the shared campaign plays. */
    static final List<String> RULES = List.of(
            "hardMode", "enableStipend", "respawnFactions", "onlyRespawnStartingFactions",
            "startRelationsMode", "applyStartRelationsModeToPirates", "spacerObligation",
            "questSkips");

    private static final Map<String, String> LABELS = labels();

    private static final int MAX_LISTED = 6;

    private CoopNexSetupRecord() {
    }

    private static Map<String, String> labels() {
        Map<String, String> l = new LinkedHashMap<>();
        l.put("corvusMode", "Corvus mode (off = random sector)");
        l.put("startScenario", "start scenario");
        l.put("startingFaction", "starting faction");
        l.put("freeStart", "free start");
        l.put("numSystems", "number of systems");
        l.put("numPlanets", "number of planets");
        l.put("numStations", "number of stations");
        l.put("maxPlanetsPerSystem", "max planets per system");
        l.put("maxMarketsPerSystem", "max markets per system");
        l.put("randomColonies", "random colonies");
        l.put("randomColoniesMaxSize", "random colony max size");
        l.put("procGenColonySizeOffset", "colony size offset");
        l.put("prismMarketPresent", "Prism Freeport");
        l.put("randomAntiochEnabled", "Antioch in random sector");
        l.put("factionsOff", "factions turned off");
        l.put("useFactionWeights", "faction weights");
        l.put("randomFactionWeights", "random faction weights");
        l.put("homeworldPickMode", "homeworld pick mode");
        l.put("homeworldAllowNeighbors", "homeworld neighbours");
        l.put("hardMode", "hard mode");
        l.put("enableStipend", "stipend");
        l.put("respawnFactions", "faction respawns");
        l.put("onlyRespawnStartingFactions", "respawn starting factions only");
        l.put("startRelationsMode", "starting relations");
        l.put("applyStartRelationsModeToPirates", "starting relations for pirates");
        l.put("spacerObligation", "spacer obligation");
        l.put("questSkips", "quest skips");
        return l;
    }

    // ---- Encoding (pure) ------------------------------------------------------------------------

    /**
     * {@code key=value;key=value} in {@link #WORLD} then {@link #RULES} order; keys not in either are
     * dropped, missing keys are left out. Values lose any {@code ;} or {@code =}.
     */
    public static String encode(Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (String key : allKeys()) {
            String value = values.get(key);
            if (value == null) {
                continue;
            }
            if (out.length() > 0) {
                out.append(';');
            }
            out.append(key).append('=').append(value.replace(';', '_').replace('=', '_').trim());
        }
        return out.toString();
    }

    /** The inverse of {@link #encode}; never throws, ignores anything malformed. */
    public static Map<String, String> decode(String record) {
        Map<String, String> out = new LinkedHashMap<>();
        if (record == null || record.isBlank()) {
            return out;
        }
        for (String part : record.split(";")) {
            int eq = part.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            out.put(part.substring(0, eq).trim(), part.substring(eq + 1).trim());
        }
        return out;
    }

    /**
     * The keys whose values differ, world settings first. A key only one side has (an older build
     * on the other computer) is not a difference: nothing is known about it.
     */
    public static List<String> differences(String hostRecord, String guestRecord) {
        Map<String, String> host = decode(hostRecord);
        Map<String, String> guest = decode(guestRecord);
        List<String> out = new ArrayList<>();
        if (host.isEmpty() || guest.isEmpty()) {
            return out;
        }
        for (String key : allKeys()) {
            String h = host.get(key);
            String g = guest.get(key);
            if (h != null && g != null && !h.equals(g)) {
                out.add(key);
            }
        }
        return out;
    }

    /**
     * The line added to a seed-lock fingerprint mismatch, or {@code ""} when the records agree or
     * either side has none.
     */
    public static String mismatchLine(String hostRecord, String guestRecord) {
        List<String> diffs = differences(hostRecord, guestRecord);
        if (diffs.isEmpty()) {
            return "";
        }
        return "Nexerelin new-game settings differ: " + describe(diffs, hostRecord, guestRecord)
                + ". Start a new co-op game with the same Nexerelin settings on both computers.";
    }

    /**
     * The warning for sectors that match but settings that do not, or {@code ""}. Only the
     * {@link #RULES} keys count here: a world key that differs while the fingerprints match changed
     * nothing that was generated.
     */
    public static String warningLine(String hostRecord, String guestRecord) {
        List<String> diffs = new ArrayList<>(differences(hostRecord, guestRecord));
        diffs.retainAll(RULES);
        if (diffs.isEmpty()) {
            return "";
        }
        return "Co-op: your Nexerelin new-game settings differ from the host's ("
                + describe(diffs, hostRecord, guestRecord) + "). The host's rules apply to the"
                + " shared campaign; for the next new game use the same settings on both computers.";
    }

    private static String describe(List<String> diffs, String hostRecord, String guestRecord) {
        Map<String, String> host = decode(hostRecord);
        Map<String, String> guest = decode(guestRecord);
        List<String> parts = new ArrayList<>();
        for (int i = 0; i < diffs.size() && i < MAX_LISTED; i++) {
            String key = diffs.get(i);
            parts.add(LABELS.getOrDefault(key, key) + " host " + shown(host.get(key))
                    + ", here " + shown(guest.get(key)));
        }
        String text = String.join("; ", parts);
        if (diffs.size() > MAX_LISTED) {
            text += "; and " + (diffs.size() - MAX_LISTED) + " more";
        }
        return text;
    }

    private static String shown(String value) {
        if (value == null || value.isEmpty()) {
            return "none";
        }
        return value.replace(",", ", ");
    }

    private static List<String> allKeys() {
        List<String> keys = new ArrayList<>(WORLD);
        keys.addAll(RULES);
        return keys;
    }

    // ---- Save -----------------------------------------------------------------------------------

    /** The record this sector was started with, or {@code ""} (not a Nexerelin game, or older). */
    public static String stored(SectorAPI sector) {
        try {
            Object value = sector == null ? null : sector.getPersistentData().get(PERSISTENT_KEY);
            return value instanceof String s ? s : "";
        } catch (RuntimeException | LinkageError ex) {
            return "";
        }
    }

    /** New game: capture and store. Does nothing without Nexerelin. Never throws. */
    public static void captureIntoSector(SectorAPI sector) {
        if (sector == null || !CoopNexBridge.nexEnabled()) {
            return;
        }
        try {
            String record = encode(captureLive());
            if (record.isEmpty()) {
                return;
            }
            sector.getPersistentData().put(PERSISTENT_KEY, record);
            CoopLog.info(CoopNexSetupRecord.class, "Coop recorded Nexerelin new-game settings: " + record);
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopNexSetupRecord.class, "Could not record Nexerelin new-game settings", ex);
        }
    }

    // ---- Live read ------------------------------------------------------------------------------

    static final String SETUP_DATA = "exerelin.campaign.ExerelinSetupData";
    static final String FACTION_STORE = "exerelin.campaign.PlayerFactionStore";
    static final String QUEST_CHAIN = "exerelin.campaign.questskip.QuestChainSkipEntry";

    private static final String[] INT_FIELDS = {
            "numSystems", "numPlanets", "numStations", "maxPlanetsPerSystem", "maxMarketsPerSystem",
            "randomColonies", "randomColoniesMaxSize", "procGenColonySizeOffset"};
    private static final String[] BOOLEAN_FIELDS = {
            "corvusMode", "freeStart", "prismMarketPresent", "randomAntiochEnabled",
            "useFactionWeights", "randomFactionWeights", "homeworldAllowNeighbors", "hardMode",
            "enableStipend", "respawnFactions", "onlyRespawnStartingFactions",
            "applyStartRelationsModeToPirates", "spacerObligation"};

    /**
     * Reads Nexerelin's setup singleton. Each value on its own, so a field a later Nexerelin renames
     * costs that one entry, not the record.
     */
    static Map<String, String> captureLive() {
        Map<String, String> out = new LinkedHashMap<>();
        Class<?> setupClass = CoopNexBridge.findClass(SETUP_DATA);
        if (setupClass == null) {
            return out;
        }
        MethodHandles.Lookup lookup = MethodHandles.publicLookup();
        Object setup;
        try {
            MethodHandle getInstance = lookup.findStatic(setupClass, "getInstance",
                    MethodType.methodType(setupClass));
            setup = getInstance.invoke();
        } catch (Throwable ex) {
            CoopLog.warn(CoopNexSetupRecord.class, "Nexerelin setup data not readable", ex);
            return out;
        }
        if (setup == null) {
            return out;
        }
        for (String name : INT_FIELDS) {
            put(out, name, () -> lookup.findGetter(setupClass, name, int.class).invoke(setup));
        }
        for (String name : BOOLEAN_FIELDS) {
            put(out, name, () -> lookup.findGetter(setupClass, name, boolean.class).invoke(setup));
        }
        put(out, "startScenario", () -> lookup.findGetter(setupClass, "startScenario", String.class)
                .invoke(setup));
        putEnum(out, lookup, setupClass, setup, "startRelationsMode", SETUP_DATA + "$StartRelationsMode");
        putEnum(out, lookup, setupClass, setup, "homeworldPickMode", SETUP_DATA + "$HomeworldPickMode");
        put(out, "factionsOff", () -> {
            Object factions = lookup.findGetter(setupClass, "factions", Map.class).invoke(setup);
            Set<String> off = new TreeSet<>();
            if (factions instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    if (Boolean.FALSE.equals(e.getValue()) && e.getKey() != null) {
                        off.add(e.getKey().toString());
                    }
                }
            }
            return String.join(",", off);
        });
        Class<?> store = CoopNexBridge.findClass(FACTION_STORE);
        if (store != null) {
            put(out, "startingFaction", () -> lookup.findStatic(store, "getPlayerFactionIdNGC",
                    MethodType.methodType(String.class)).invoke());
        }
        Class<?> chain = CoopNexBridge.findClass(QUEST_CHAIN);
        if (chain != null) {
            put(out, "questSkips", () -> {
                Object entries = lookup.findStatic(chain, "getEntries",
                        MethodType.methodType(List.class)).invoke();
                MethodHandle enabled = lookup.findVirtual(chain, "getEnabledQuestSet",
                        MethodType.methodType(Set.class));
                Set<String> skipped = new TreeSet<>();
                if (entries instanceof List<?> list) {
                    for (Object entry : list) {
                        Object set = entry == null ? null : enabled.invoke(entry);
                        if (set instanceof Set<?> s) {
                            for (Object id : s) {
                                if (id != null) {
                                    skipped.add(id.toString());
                                }
                            }
                        }
                    }
                }
                return String.join(",", skipped);
            });
        }
        return out;
    }

    private interface Read {
        Object get() throws Throwable;
    }

    private static void put(Map<String, String> out, String key, Read read) {
        try {
            Object value = read.get();
            out.put(key, value == null ? "" : value.toString());
        } catch (Throwable ex) {
            CoopLog.warn(CoopNexSetupRecord.class, "Nexerelin setting " + key + " not readable: " + ex);
        }
    }

    private static void putEnum(Map<String, String> out, MethodHandles.Lookup lookup, Class<?> owner,
                                Object setup, String field, String enumClass) {
        Class<?> type = CoopNexBridge.findClass(enumClass);
        if (type == null) {
            return;
        }
        put(out, field, () -> lookup.findGetter(owner, field, type).invoke(setup));
    }
}
