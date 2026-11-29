package coop.ui;

import com.fs.starfarer.api.EveryFrameScript;
import com.fs.starfarer.api.GameState;
import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.CampaignFleetAPI;
import com.fs.starfarer.api.campaign.CampaignUIAPI;
import com.fs.starfarer.api.campaign.SectorAPI;
import com.fs.starfarer.api.loading.AbilitySpecAPI;
import coop.net.CoopConnectionRole;
import coop.util.CoopLog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * Archon track: a few lines in the campaign message feed when a co-op session goes live, saying where
 * the co-op abilities are and where the shared rules are set.
 *
 * <p>The first live session showed why: both players had the abilities and the rules page, and
 * neither knew where to look. The lines go out once per game load, a few seconds after the session
 * first reads {@code session active} (so a guest has the host's rules by then), and only on a
 * campaign frame with no dialog over the map. A load that never goes live never shows them.
 *
 * <p>When a test tool is on in this launch (the test bridge, the self-test recorder or script, and
 * the other {@code -D} test switches, see {@link coop.debug.CoopTestTools}), two more lines in orange
 * name them and say how to turn them off before playing for real. A campaign the full test run marked
 * as a test campaign ({@link coop.debug.CoopTestSeed}) gets one more orange line, on every session.
 *
 * <p>The ability list is read off the player's fleet (every ability whose id starts {@code coop_}, in
 * the abilities.csv sort order), so an ability added later is named without touching this class.
 * Transient: installed on every load, never written into a save. Every engine call is wrapped.
 */
public final class CoopSessionTips implements EveryFrameScript {

    /** How long the session must have been live before the lines go out. */
    static final long SETTLE_MILLIS = 3_000L;

    /** The "test tools are on" lines: the feed's warning orange, so they do not read as a tip. */
    static final java.awt.Color TEST_TOOLS_COLOR = new java.awt.Color(255, 150, 60);

    private final LongSupplier clock;
    private long liveSinceMillis = -1L;
    private boolean done;

    CoopSessionTips(LongSupplier clock) {
        this.clock = clock;
    }

    /** Installs one tip script for this load, replacing any earlier one. */
    public static void install(SectorAPI sector) {
        if (sector == null) {
            return;
        }
        try {
            sector.removeTransientScriptsOfClass(CoopSessionTips.class);
            sector.addTransientScript(new CoopSessionTips(System::currentTimeMillis));
        } catch (Exception | LinkageError ex) {
            CoopLog.warn(CoopSessionTips.class, "Coop could not queue the session tips", ex);
        }
    }

    /** True while the session page reads a live session with a role. */
    static boolean live(CoopSessionIntelModel model) {
        return model != null && model.roleActive()
                && CoopHudState.STATUS_SESSION_ACTIVE.equals(model.sessionState());
    }

    /**
     * Whether the lines are due on this frame: the session has read live for {@link #SETTLE_MILLIS}
     * without a break. A drop back out of {@code session active} starts the wait again.
     */
    boolean due(CoopSessionIntelModel model, long nowMillis) {
        if (done) {
            return false;
        }
        if (!live(model)) {
            liveSinceMillis = -1L;
            return false;
        }
        if (liveSinceMillis < 0L) {
            liveSinceMillis = nowMillis;
        }
        return nowMillis - liveSinceMillis >= SETTLE_MILLIS;
    }

    /**
     * The feed lines.
     *
     * @param role         this side's role
     * @param partnerName  the partner's display name, or blank
     * @param abilityNames the co-op abilities on this player's fleet, in bar order
     * @param archonOn     Archon mode is in force
     * @param shared       what the players share under it, from the rules in force ("one wallet",
     *                     "experience", "story points"); a rule switched off on its own is left out
     */
    static List<String> lines(CoopConnectionRole role, String partnerName, List<String> abilityNames,
                              boolean archonOn, List<String> shared) {
        List<String> out = new ArrayList<>();
        String who = partnerName == null || partnerName.trim().isEmpty() ? "your partner" : partnerName.trim();
        String archon = "";
        if (archonOn) {
            archon = shared == null || shared.isEmpty() ? " Archon mode is on."
                    : " Archon mode is on: you share " + join(shared) + ".";
        }
        out.add("Co-op is live with " + who + "." + archon);
        if (abilityNames != null && !abilityNames.isEmpty()) {
            out.add("Co-op abilities on your ability bar: " + join(abilityNames)
                    + ". Hover over one to see what it does.");
        }
        out.add(role == CoopConnectionRole.HOST
                ? "You set the shared rules: Intel (E), the Coop tag, then Coop Options."
                : "The host sets the shared rules; read them under Intel (E), the Coop tag, then Coop Options.");
        return out;
    }

    @Override
    public boolean isDone() {
        return done;
    }

    @Override
    public boolean runWhilePaused() {
        return true;
    }

    @Override
    public void advance(float amount) {
        CoopSessionIntelModel model;
        try {
            model = CoopSessionIntelFeed.currentModel();
        } catch (RuntimeException | LinkageError ex) {
            return;
        }
        if (!due(model, clock.getAsLong())) {
            return;
        }
        try {
            if (Global.getCurrentState() != GameState.CAMPAIGN) {
                return;
            }
            CampaignUIAPI ui = Global.getSector().getCampaignUI();
            if (ui == null || ui.isShowingDialog()) {
                return;
            }
            for (String line : lines(model.localRole(), model.partnerName(), coopAbilityNames(), archonOn(),
                    sharedInForce())) {
                ui.addMessage(line);
            }
            // A test flag left on the launch line after a test run is the one way test tooling reaches
            // real play, so a session that has one says so, in the warning colour, every time.
            for (String line : coop.debug.CoopTestTools.noticeLines(coop.debug.CoopTestTools.activeInThisLaunch())) {
                ui.addMessage(line, TEST_TOOLS_COLOR);
            }
            // A campaign the full test run marked (and may have seeded with credits) says so on every
            // session, flags or no flags, so it is never mistaken for a real one.
            for (String line : coop.debug.CoopTestSeed.noticeLines(Global.getSector())) {
                ui.addMessage(line, TEST_TOOLS_COLOR);
            }
            CoopLog.info(CoopSessionTips.class, "Coop session tips shown");
        } catch (Exception | LinkageError ex) {
            CoopLog.warn(CoopSessionTips.class, "Coop could not show the session tips", ex);
        }
        done = true;
    }

    private static boolean archonOn() {
        try {
            return coop.config.CoopArchonMode.on(coop.config.CoopOptionsRegistry.ARCHON_MODE);
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /** The tip's words for the shared wallet, experience and story points, where each is in force. */
    private static List<String> sharedInForce() {
        List<String> out = new ArrayList<>();
        try {
            if (coop.config.CoopArchonMode.on(coop.config.CoopOptionsRegistry.SHARED_TREASURY)) {
                out.add("one wallet");
            }
            if (coop.config.CoopArchonMode.on(coop.config.CoopOptionsRegistry.SHARED_XP)) {
                out.add("experience");
            }
            if (coop.config.CoopArchonMode.on(coop.config.CoopOptionsRegistry.SHARED_STORY_POINTS)) {
                out.add("story points");
            }
        } catch (RuntimeException | LinkageError ex) {
            out.clear();
        }
        return out;
    }

    /** Names of the player's {@code coop_} abilities, in the abilities.csv sort order. */
    private static List<String> coopAbilityNames() {
        List<AbilitySpecAPI> specs = new ArrayList<>();
        try {
            CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
            if (fleet == null || fleet.getAbilities() == null) {
                return List.of();
            }
            for (String id : fleet.getAbilities().keySet()) {
                if (id == null || !id.startsWith("coop_")) {
                    continue;
                }
                AbilitySpecAPI spec = Global.getSettings().getAbilitySpec(id);
                if (spec != null && spec.getName() != null && !spec.getName().isBlank()) {
                    specs.add(spec);
                }
            }
        } catch (RuntimeException | LinkageError ex) {
            return List.of();
        }
        specs.sort(Comparator.comparingInt(AbilitySpecAPI::getSortOrder));
        List<String> names = new ArrayList<>();
        for (AbilitySpecAPI spec : specs) {
            names.add(spec.getName());
        }
        return names;
    }

    private static String join(List<String> parts) {
        if (parts.size() == 1) {
            return parts.get(0);
        }
        return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
    }
}
