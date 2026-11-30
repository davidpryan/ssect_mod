package coop.compat.nex;

import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Which of Nexerelin's sector scripts and listeners the guest must not run, and how a script is
 * recognised. Pure: the live remover in {@link CoopNexCompat} supplies class names.
 *
 * <p><b>Why the guest removes them.</b> Each one changes the shared world on its own clock and its own
 * random numbers: who owns a market, how big it is, which colonies exist, how factions feel about each
 * other, which fleets spawn. The host runs them and the results are copied; a guest that ran them too
 * would invent a second, different war. The suffix rules in {@code CoopNpcFleetSuppressor} already
 * catch Nexerelin's {@code ...FleetManager} classes ({@code InvasionFleetManager},
 * {@code MiningFleetManagerV2}, {@code VultureFleetManager}) and {@code NexRouteManager}; this list
 * covers the rest.
 *
 * <p><b>What stays.</b> Scripts that serve the guest's own play: {@code StatsTracker},
 * {@code MilestoneTracker}, the mercenary and mission managers, and {@code SectorManager}'s event
 * listener, which adds prisoners to the guest's own battle loot. Only {@code SectorManager}'s
 * frame script goes, because that is where faction respawns (new markets) are rolled.
 *
 * <p><b>Ancestry.</b> Nexerelin replaces four vanilla managers the suppressor already knows with
 * subclasses under other names ({@code Nex_PirateBaseManager}, {@code Nex_LuddicPathBaseManager},
 * {@code NexHostileActivityManager}, {@code Nex_PunitiveExpeditionManager}), which a simple-name match
 * misses. {@link #matchedName(List, Predicate)} walks the class's ancestry so the vanilla name still
 * matches, and the suppressor's memory-handle policy then keys on that vanilla name.
 *
 * <p>Class names checked against Nexerelin 0.12.3 (master 5d9e073): {@code ExerelinModPlugin.addScripts}
 * and {@code applyToExistingSave}, and each class's {@code init()} / {@code create()}.
 */
public final class CoopNexGuestScripts {

    private CoopNexGuestScripts() {
    }

    /** What the guest takes away from one Nexerelin class. */
    public record Removal(boolean script, boolean listeners, boolean campaignEvents) {
    }

    private static final Removal SCRIPT_ONLY = new Removal(true, false, false);
    private static final Removal EVERYTHING = new Removal(true, true, true);

    /**
     * Fully qualified class name to what is removed. "listeners" means the
     * {@code ListenerManagerAPI} registration (economy ticks, colony and invasion reports);
     * "campaignEvents" means the {@code CampaignEventListener} registration every
     * {@code BaseCampaignEventListener(true)} makes in its constructor.
     */
    public static final Map<String, Removal> REMOVED = Map.ofEntries(
            // Faction respawns (which create markets) and the live-faction recheck. Its event listener
            // stays: prisoners in the guest's own loot.
            Map.entry("exerelin.campaign.SectorManager", SCRIPT_ONLY),
            // Random diplomacy events, war weariness, and relation changes after battles.
            Map.entry("exerelin.campaign.DiplomacyManager", EVERYTHING),
            // Alliance formation and votes.
            Map.entry("exerelin.campaign.AllianceManager", EVERYTHING),
            // NPC agent actions: destabilise, sabotage, relation changes (its frame script). Its
            // event listener stays: its economy tick charges the guest's own agents' salaries.
            Map.entry("exerelin.campaign.CovertOpsManager", SCRIPT_ONLY),
            // NPC colony expeditions (new markets) from the script, NPC market growth and construction
            // from the economy tick. Its CampaignEventListener half stays: it handles the guest's own
            // market screens (open, close, transactions).
            Map.entry("exerelin.campaign.ColonyManager", new Removal(true, true, false)),
            // Vengeance points and vengeance fleets. A listener only, no frame script.
            Map.entry("exerelin.campaign.RevengeanceManager", new Removal(false, true, true)),
            // Special task groups (route-spawned fleets).
            Map.entry("exerelin.campaign.intel.specialforces.SpecialForcesManager", SCRIPT_ONLY),
            // Rebellions: the creator rolls them, each running rebellion can hand a market back.
            Map.entry("exerelin.campaign.intel.rebellion.RebellionCreator", SCRIPT_ONLY),
            Map.entry("exerelin.campaign.intel.rebellion.RebellionIntel", SCRIPT_ONLY),
            // Vassal relationships, rolled on the economy tick.
            Map.entry("exerelin.campaign.diplomacy.VassalManager", new Removal(false, true, false)),
            // The strategic AI: one per faction, deciding invasions, diplomacy and economy.
            Map.entry("exerelin.campaign.ai.StrategicAI", SCRIPT_ONLY));

    /**
     * Event listeners the guest keeps, by class name, to the persistent-data key Nexerelin stores the
     * instance under. Each was removed by an earlier co-op build; a perma-registered listener stays
     * removed in the guest's save, so {@code CoopNexCompat.restoreKeptListeners} registers it again.
     * {@code CovertOpsManager.MANAGER_MAP_KEY} in Nexerelin 0.12.3.
     */
    public static final Map<String, String> KEPT_LISTENERS = Map.of(
            "exerelin.campaign.CovertOpsManager", "exerelin_covertWarfareManager");

    /**
     * The name that makes this class one the guest removes, walking from the class itself up through
     * its ancestors: a Nexerelin class from {@link #REMOVED} (by full name), or any ancestor whose
     * simple name {@code knownSimpleName} accepts (the suppressor's own vanilla rule). Returns the
     * matching simple name, or {@code null} when nothing in the chain matches.
     *
     * @param ancestry fully qualified names, the class first, then its superclass, and so on;
     *                 {@code java.lang.Object} may be included or not
     */
    public static String matchedName(List<String> ancestry, Predicate<String> knownSimpleName) {
        if (ancestry == null || ancestry.isEmpty()) {
            return null;
        }
        Removal own = REMOVED.get(ancestry.get(0));
        if (own != null && own.script()) {
            return simpleName(ancestry.get(0));
        }
        for (String fqcn : ancestry) {
            if (fqcn == null || "java.lang.Object".equals(fqcn)) {
                continue;
            }
            String simple = simpleName(fqcn);
            if (knownSimpleName != null && knownSimpleName.test(simple)) {
                return simple;
            }
        }
        return null;
    }

    /** The part after the last dot, and after the last {@code $} for a nested class. */
    public static String simpleName(String fqcn) {
        if (fqcn == null) {
            return "";
        }
        int cut = Math.max(fqcn.lastIndexOf('.'), fqcn.lastIndexOf('$'));
        return cut < 0 ? fqcn : fqcn.substring(cut + 1);
    }
}
