package coop;

import com.fs.starfarer.api.BaseModPlugin;
import com.fs.starfarer.api.Global;
import com.thoughtworks.xstream.XStream;
import coop.campaign.CoopAllyToggleAbility;
import coop.campaign.CoopStoryChainGate;
import coop.campaign.CoopSlipstreamWorld;
import coop.campaign.CoopSensorGhostManager;
import coop.ambient.CoopSlipstreamFadeBridge;
import coop.ambient.CoopWreckBridge;
import coop.ambient.CoopLightBridge;
import coop.ambient.CoopEncounterReplayBridge;
import coop.storm.CoopStormBridge;
import coop.campaign.CoopAbyssalDespawner;
import coop.fleet.CoopFullFidelitySystemDriver;
import coop.fleet.CoopGuestMirrorHandle;
import coop.fleet.CoopGuestPresence;
import coop.fleet.CoopLocations;
import coop.fleet.CoopMirrorOrphanSweeper;
import coop.config.CoopOptionsRegistry;
import coop.debug.CoopAgentBridge;
import coop.handshake.CoopGameVersionCheck;
import coop.fleet.CoopSystemDriveFrameHook;
import coop.newgame.CoopWorldSettings;
import coop.net.CoopNetPump;
import coop.net.CoopNetPumpInstaller;
import coop.net.CoopNetService;
import coop.net.CoopNetStartupConfig;
import coop.net.CoopStallNotice;
import coop.ui.CoopSessionIntelFeed;
import coop.save.CoopGuestSnapshot;
import coop.save.CoopGuestSnapshotStore;
import coop.save.CoopCampaignGuard;
import coop.save.CoopSaveCheckpoint;
import coop.save.CoopSaveIndex;
import coop.seed.CoopSeedSync;
import coop.stats.CoopSessionStats;
import coop.stats.CoopSessionStatsStore;
import coop.ui.CoopCampaignNotice;
import coop.ui.CoopLinkHud;
import coop.ui.CoopSessionIntel;
import coop.config.CoopOptionsPolicy;
import coop.ui.CoopOptionsPage;
import coop.ui.CoopSessionStatsIntel;
import coop.util.CoopGuard;
import coop.util.CoopLog;

public class CoopModPlugin extends BaseModPlugin {
    private CoopNetService netService;
    /**
     * The previous game's pump, kept only so its router mapping can be released on the next load.
     * {@code onGameLoad} is the sole teardown hook the engine offers a mod — there is no quit or exit
     * callback — so a process that never loads another game leaves the mapping to expire on its own
     * one-hour lease. That is why the lease is short.
     */
    private CoopNetPump netPump;

    @Override
    public void onApplicationLoad() throws Exception {
        super.onApplicationLoad();
        CoopLog.info(CoopModPlugin.class, "CoopModPlugin loaded");
        publishLauncherProperties();
        publishStormRole();
        keepCoopLaunchRunningInBackground();
        checkGameVersion();
        warnAboutTestTools();
        String newGameSeed = CoopNetStartupConfig.newGameSeedFromSystemProperties();
        if (!newGameSeed.isEmpty()) {
            CoopLog.info(CoopModPlugin.class,
                    "Coop new-game seed override configured via "
                            + CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY
                            + "=" + newGameSeed);
            publishSeedForTheForks(newGameSeed);
        }
    }

    /**
     * A launch with a co-op role keeps running while its window is in the background, from the
     * title screen on: vanilla idles a paused game whose window is not active, and the co-op lobby is
     * paused by design (see {@link coop.ui.CoopBackgroundRun}). The pump repeats this when it takes a
     * role, which covers the launches whose role arrives with the save rather than the command line.
     */
    static void keepCoopLaunchRunningInBackground() {
        coop.net.CoopConnectionRole role;
        try {
            role = CoopNetStartupConfig.fromSystemProperties().role();
        } catch (RuntimeException | LinkageError ex) {
            return; // the pump reports bad role flags; this is only an early start on the same fix
        }
        if (role != coop.net.CoopConnectionRole.NONE) {
            coop.ui.CoopBackgroundRun.keepRunningInBackground("launched as " + role);
        }
    }

    /**
     * One WARN line on a launch with a test switch on ({@link coop.debug.CoopTestTools}): the copy a
     * person tests with is the copy they play with, so a log sent from real play should say at once
     * that the test bridge or the self-test was still on. Silent on every other launch.
     */
    static void warnAboutTestTools() {
        try {
            java.util.List<String> tools = coop.debug.CoopTestTools.activeInThisLaunch();
            if (!tools.isEmpty()) {
                CoopLog.warn(CoopModPlugin.class, "Coop test tools are on in this launch: "
                        + String.join(", ", tools) + ". They are for test runs only; take their -Dcoop"
                        + " flags off the launch line before playing for real (coop-mac.sh testoff,"
                        + " coop-win.bat bridge off)");
            }
        } catch (RuntimeException | LinkageError ex) {
            // Advisory only: a launch whose properties cannot be read loses the line, nothing else.
        }
    }

    /** Native storm readResolve runs before onGameLoad, so its role must come from launch config. */
    static void publishStormRole() {
        try {
            CoopStormBridge.configureGuest(CoopNetStartupConfig.fromSystemProperties().role()
                    == coop.net.CoopConnectionRole.GUEST);
        } catch (RuntimeException | LinkageError ex) {
            CoopStormBridge.configureGuest(false);
            CoopLog.warn(CoopModPlugin.class, "Coop could not resolve the storm launch role", ex);
        }
    }

    /**
     * Phase 31: every {@code -D}-only key the launcher wrote into the settings file becomes a real
     * system property, unless the command line already carries one (a real {@code -D} stays the top
     * of the stack). The debug hatches and kill switches ({@code coop.debug.*}, {@code coop.ff.disable},
     * {@code coop.clock.disable}, {@code coop.fullFidelityGuestSystem}, {@code coop.adoptCampaignId})
     * are read with {@code System.getProperty} by their owners and nothing else; this is the one
     * place that lets a launcher-written value reach them. The seed goes through
     * {@link #publishSeedForTheForks} instead, because it has to be validated first.
     */
    private static void publishLauncherProperties() {
        java.util.Map<String, String> overrides;
        try {
            overrides = coop.config.CoopOptionsStore.system().launcherOverrides();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopModPlugin.class, "Coop could not read the launcher overrides", ex);
            return;
        }
        for (java.util.Map.Entry<String, String> entry : overrides.entrySet()) {
            String key = entry.getKey();
            if (CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY.equals(key)) {
                continue;
            }
            if (System.getProperty(key) != null) {
                CoopLog.info(CoopModPlugin.class, "Coop keeps the command line's -D" + key
                        + "; the settings file's value is ignored");
                continue;
            }
            System.setProperty(key, entry.getValue());
            CoopLog.info(CoopModPlugin.class, "Coop published the settings-file flag -D" + key
                    + "=" + entry.getValue() + " for readers that only see system properties");
        }
        consumePublishedConsentKeys(overrides.keySet());
    }

    /**
     * The {@code dOnly} keys that are a one-time gesture rather than a setting.
     *
     * <p>The launcher cannot set a {@code -D}, so a ticked consent box is written into
     * {@code saves/common/coop_options.json.data} - and only a launcher-driven launch rewrites that
     * file. Started any other way (the desktop shortcut, {@code launch-guest.ps1}) the game would
     * inherit the previous launcher session's {@code true} and silently override the Phase 6b seed
     * lock again, which is the one thing typed consent exists to prevent: adopting an in-flight
     * campaign id throws the other player's progress away. So the key is published for this launch
     * like every other flag and then struck from the file. The launcher clears it too - on game exit
     * and at its own startup - and the two compose: whichever runs first, the next launch starts
     * clean.
     *
     * <p>{@code coop.expectedCampaignId} is here for the same reason, one step milder: it is the
     * campaign id an invite is for, and it makes the mod tell a player who loads a different save
     * that it is the wrong one ({@code coop.save.CoopCampaignGuard}). Left standing in the file it
     * would keep saying that on every unrelated launch afterwards, about an invite nobody is acting
     * on any more, which is precisely how a warning turns into something players learn to click past.
     */
    private static final java.util.Set<String> ONE_SHOT_CONSENT_KEYS =
            java.util.Set.of(CoopOptionsRegistry.ADOPT_CAMPAIGN_ID,
                    CoopOptionsRegistry.EXPECTED_CAMPAIGN_ID);

    /** Package-private for the test: the set above must never grow a standing setting. */
    static java.util.Set<String> oneShotConsentKeys() {
        return ONE_SHOT_CONSENT_KEYS;
    }

    /**
     * Strikes the consent keys just published out of the user file, so they apply to this launch and
     * no other. Total: a file that cannot be written leaves the flag where it was, which is exactly
     * today's behaviour, and says so once.
     */
    private static void consumePublishedConsentKeys(java.util.Set<String> published) {
        for (String key : ONE_SHOT_CONSENT_KEYS) {
            if (!published.contains(key)) {
                continue;
            }
            try {
                if (coop.config.CoopOptionsStore.system().consumeOneShot(key)) {
                    CoopLog.info(CoopModPlugin.class, "Coop consumed the one-shot consent flag "
                            + key + " from " + coop.config.CoopOptionsStore.COMMON_PATH
                            + ": it is a one-time gesture, so it will not apply to a later launch");
                }
            } catch (RuntimeException | LinkageError ex) {
                CoopLog.warn(CoopModPlugin.class, "Coop could not clear the one-shot consent flag "
                        + key + " from " + coop.config.CoopOptionsStore.COMMON_PATH
                        + "; it would apply again on the next launch", ex);
            }
        }
    }

    /**
     * Phase 31: is this the Starsector the mod was built for?
     *
     * <p>Runs right after {@link #publishLauncherProperties()} so a launcher-written
     * {@code coop.allowGameVersionMismatch} is already a system property by the time it is read
     * here. The verdict is remembered on {@link CoopGameVersionCheck} and enforced by the pump,
     * which is where sockets are opened; nothing is refused at load time, because a player who
     * cannot start a session still has a perfectly good single-player campaign to load.
     *
     * <p>Total. A settings API that will not answer, or a mod manager that does not know its own
     * spec, leaves the verdict {@link CoopGameVersionCheck.Verdict#UNKNOWN} and lets the session
     * run: refusing on the strength of a read that failed would be the mod breaking itself.
     */
    private static void checkGameVersion() {
        String gameVersion = "";
        String modGameVersion = "";
        try {
            gameVersion = Global.getSettings().getGameVersion();
            com.fs.starfarer.api.ModSpecAPI spec =
                    Global.getSettings().getModManager().getModSpec(COOP_MOD_ID);
            modGameVersion = spec == null ? "" : spec.getGameVersion();
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopModPlugin.class,
                    "Coop could not read the game version to compare against the mod's", ex);
        }
        boolean allowed = allowGameVersionMismatch();
        CoopGameVersionCheck.Result result =
                CoopGameVersionCheck.check(modGameVersion, gameVersion, allowed);
        CoopGameVersionCheck.remember(result);
        switch (result.verdict()) {
            case MATCH -> CoopLog.info(CoopModPlugin.class,
                    "Coop game version check: mod built for " + result.modGameVersion()
                            + ", game is " + result.gameVersion());
            case UNKNOWN -> CoopLog.warn(CoopModPlugin.class,
                    "Coop could not compare game versions (mod says \"" + result.modGameVersion()
                            + "\", game says \"" + result.gameVersion()
                            + "\"); co-op will run without the check");
            case ALLOWED -> {
                // The ERROR still goes out: the mismatch is a real fact about this install and the
                // one thing a support thread needs, whether or not a tester chose to run anyway.
                CoopLog.error(CoopModPlugin.class, result.mismatchMessage());
                CoopLog.warn(CoopModPlugin.class, "Coop is running on a mismatched game version"
                        + " because " + CoopOptionsRegistry.ALLOW_GAME_VERSION_MISMATCH
                        + " is set. The forks are compiled against "
                        + result.modGameVersion() + "; expect anything.");
            }
            case REFUSED -> CoopLog.error(CoopModPlugin.class, result.mismatchMessage());
        }
    }

    /** The mod id, which is also the folder name the install check enforces. */
    private static final String COOP_MOD_ID = "coop";

    /**
     * The developer escape hatch, read the way every other {@code dOnly} key is read: straight off
     * the system properties, which {@link #publishLauncherProperties()} has already topped up from
     * the settings file.
     */
    private static boolean allowGameVersionMismatch() {
        try {
            return Boolean.parseBoolean(
                    System.getProperty(CoopOptionsRegistry.ALLOW_GAME_VERSION_MISMATCH));
        } catch (RuntimeException | LinkageError ex) {
            return false;
        }
    }

    /**
     * Phase 31: republish the resolved seed as a JVM system property when it did not come from one.
     *
     * <p>{@code coop.rng.CoopRandom} lives in {@code coop-forks.jar}, which the JVM system
     * classloader owns; it cannot see {@code CoopOptionsStore} in the mod classloader, so it reads
     * {@code coop.newGameSeed} as a plain property and nothing else. Before the launcher existed
     * that was always true, because the only way to set the seed was a {@code -D} in
     * {@code vmparams}. The launcher writes the seed into
     * {@code saves/common/coop_options.json.data} instead, and without this bridge every forked
     * procgen path would fall back to {@code new Random()} and the two sectors would diverge in
     * exactly the places the Phase 6 audit added the fork for.
     *
     * <p>Runs in {@code onApplicationLoad}, which is long before any new game, and never overwrites
     * a real {@code -D}: the command line stays the top of the stack. It is <em>not</em> before every
     * fork, though - see {@link #rebindTheForkedSharedRandom()} for the one that reads the property
     * at class-init time and therefore has to be rebound rather than published to.
     */
    static void publishSeedForTheForks(String newGameSeed) {
        if (System.getProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY) != null) {
            return;
        }
        System.setProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY, newGameSeed);
        CoopLog.info(CoopModPlugin.class,
                "Coop published the settings-file seed as -D"
                        + CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY
                        + " so coop-forks.jar (system classloader) can see it");
        rebindTheForkedSharedRandom();
    }

    /**
     * Where the rebound shared {@link java.util.Random} goes. Production writes the forked
     * {@code Misc.random} field; a test swaps this, because merely touching {@code Misc} outside a
     * running game runs its {@code Global.getSettings()}-reading static initialiser.
     */
    static java.util.function.Consumer<java.util.Random> sharedRandomSink =
            random -> com.fs.starfarer.api.util.Misc.random = random;

    /**
     * The one fork the property bridge above cannot reach by setting a property: {@code Misc.random}
     * is a <em>static field initialiser</em> ({@code = CoopRandom.ofOrDefault("Misc.random")}) that
     * runs while the engine loads its data, some ten seconds before this plugin exists. A real
     * {@code -D} from a launch script is there in time; the Phase 31 launcher's settings-file seed is
     * not, so on a launcher-started game that field was built from "no seed" - a plain
     * {@code new Random()} - and every gen-time draw off it rolled differently on the two installs
     * while the log claimed the seed had been published. Rebinding it from the same
     * {@code CoopRandom} stream the fork would have used closes that, and only on the settings-file
     * path: {@link #publishSeedForTheForks} returns before this when a real {@code -D} is present,
     * and there the field is already right.
     *
     * <p>A plain public-field write, deliberately: the script classloader refuses
     * {@code java.lang.reflect}. The {@code [COOP-FORK] Misc fork active} probe line further up the
     * log was written before the seed existed and still reads {@code coopSession=false} on this path;
     * this line is the one that says the seed took.
     */
    private static void rebindTheForkedSharedRandom() {
        try {
            sharedRandomSink.accept(coop.rng.CoopRandom.ofOrDefault("Misc.random"));
            CoopLog.info(CoopModPlugin.class,
                    "Coop reseeded the forked Misc.random from the settings-file seed (the"
                            + " [COOP-FORK] probe line above was logged before the seed existed, so"
                            + " it reads coopSession=false on this path)");
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopModPlugin.class,
                    "Coop could not reseed the forked Misc.random, so gen-time RNG stays unseeded"
                            + " on this client; is coop-forks.jar on the JVM classpath?", ex);
        }
    }

    /**
     * Runs before the sector is generated, which is the only reason this override exists: the
     * process-wide statics cleared below are read by the forked spawners <em>during</em> procgen, and
     * {@code onGameLoad} is too late for a new game (the engine calls it after procgen and the
     * initial time pass).
     */
    @Override
    public void onNewGame() {
        beginGameSession();
    }

    @Override
    public void onGameLoad(boolean newGame) {
        beginGameSession();
        if (netService != null) {
            // Graceful session end: loading another game tears this session's transport down, so the
            // partner gets a last notice before the socket closes (the send is flushed inline). There
            // is no engine hook for quitting to the menu or exiting, so this is the only graceful end
            // the mod can observe in-process.
            //
            // It is a notice, not a save order. By the time this runs the engine has already replaced
            // the sector, and the campaign being left was never written - Starsector does not autosave
            // the current game when you load another one. The guest therefore does NOT autosave on a
            // "session end" checkpoint (CoopSaveCheckpoint.onCheckpointReceived): doing so would put
            // its save ahead of the host's last real one, and the guest rejoins by loading that file.
            step("load: session-end checkpoint", () -> CoopSaveCheckpoint.notifySessionEnding());
            // 0.1.1, after the checkpoint and before the shutdown, so the existing order is
            // untouched and the last thing the partner reads is why the silence is about to start.
            // The watchdog latches, so if it already spoke (a quit to the title screen on the way
            // here) this is a no-op rather than a second leave.
            CoopNetPump leaving = netPump;
            if (leaving != null) {
                step("load: session leave notice",
                        () -> leaving.sendSessionLeaveInline(coop.net.CoopMessages.LEAVE_REASON_MENU));
            }
            CoopNetService ending = netService;
            step("load: previous link shutdown", () -> ending.shutdown());
        }
        // Every load, pump or not (#58): a load whose pump could not start, or whose pump threw half
        // way through its constructor, can still have left static handles behind.
        tearDownPreviousPump(netPump);
        netPump = null;
        // The held guest snapshot belongs to the session that just ended; the copy already written
        // into the previous save is untouched, which is the point of it.
        step("load: guest snapshot clear", () -> CoopGuestSnapshotStore.clear());
        // Same shape: the previous session's tally belongs to the game that just ended. The copy
        // already written into that save is untouched; the new pump reads its own back.
        step("load: session stats clear", () -> CoopSessionStatsStore.clear());
        // Process-wide caches keyed to the game that just ended: the location id map (ids are only
        // unique within a campaign) and the handle on the previous session's mirror fleet.
        step("load: location cache clear", () -> CoopLocations.invalidate());
        step("load: mirror handle clear", () -> CoopGuestMirrorHandle.clear());
        // Phase 33: both players carry the ally toggle from the first co-op load, whether the save
        // predates 0.1.4 or not. Idempotent, and the toggle's own state persists with the fleet, so
        // this only ever adds the ability and never resets the player's answer.
        step("load: Fight Alongside ability", () -> ensureAllyAbility(Global.getSector()));
        step("load: Follow Partner ability", () -> ensureCoopAbility(Global.getSector(),
                coop.campaign.CoopFollowPartnerAbility.ABILITY_ID, "Follow Partner"));
        step("load: Partner Exchange ability", () -> ensureCoopAbility(Global.getSector(),
                coop.campaign.CoopExchangeAbility.ABILITY_ID, "Partner Exchange"));
        step("load: Teleport to Partner ability", () -> ensureCoopAbility(Global.getSector(),
                coop.campaign.CoopTeleportAbility.ABILITY_ID, "Teleport to Partner"));
        // Archon track: once this load's session goes live, a few feed lines say where the co-op
        // abilities and the shared rules are. A load that never goes live shows nothing.
        step("load: session tips", () -> coop.ui.CoopSessionTips.install(Global.getSector()));
        netService = null;
        step("load: link service", () -> netService = new CoopNetService());
        // Before the pump installs: no session can be active yet, so this only ever sees mirrors
        // orphaned by a previous session's save (see CoopMirrorOrphanSweeper).
        step("load: orphan mirror sweep", () -> CoopMirrorOrphanSweeper.sweep(Global.getSector()));
        // Tag saved native trail owners before replacing Guest's world-affecting ghost manager.
        Throwable forksFailure = prepareAmbientWorld(Global.getSector());
        // Before the pump, so it sits earlier in the transient script list and runs first each frame:
        // it captures the engine's per-frame delta for the full-fidelity guest-system drive and is the
        // always-on observer that releases the drive when the pump stops ticking it.
        step("load: system drive frame hook", () -> CoopSystemDriveFrameHook.install(Global.getSector()));
        // Issue #110: the two failures that mean no co-op this load. A wrong or missing coop-forks.jar
        // was a deliberate IllegalStateException that used to end the load; now the pump is simply
        // not installed, the player gets one message saying why, and the game carries on solo.
        Throwable startFailure = forksFailure;
        if (startFailure == null) {
            startFailure = stepFailure("load: co-op pump", () -> {
                if (netService == null) {
                    throw new IllegalStateException("the co-op link service could not be created");
                }
                netPump = CoopNetPumpInstaller.install(Global.getSector(), netService);
            });
        }
        CoopNetPump pump = netPump;
        if (pump == null) {
            showCouldNotStart(startFailure, forksFailure != null);
        } else {
            // Phase 20.6 milestone 0: the always-on link status line. Cosmetic and self-disabling, so
            // it goes in right after the pump it reads from and before anything that could fail on its
            // own.
            step("load: link HUD", () -> CoopLinkHud.install(Global.getSector(), pump));
            // Archon track: the partner helpers (HUD line, off-screen arrow, intel entry, arrival
            // notices). The watch reads the partner; the arrow and the HUD only draw what it read.
            step("load: partner watch", () -> coop.ui.CoopPartnerWatch.install(Global.getSector(), pump));
        }
        step("load: partner arrow", () -> coop.ui.CoopPartnerArrow.install(Global.getSector()));
        // Phase 20.6: the "Coop Session" intel page. Registered after the pump because the pump's
        // constructor installs the feed the page reads. Transient since Phase 21: removed before
        // every save and recreated here and after one, so no instance of it ever reaches XStream and
        // a solo load of a coop save has nothing to hide.
        step("load: session intel page", () -> CoopSessionIntel.ensureRegistered(Global.getSector()));
        // Phase 21: the "Coop Stats" page, on the same transient lifecycle. The counters themselves
        // live in the save under CoopSessionStats.PERSISTENT_KEY; only the page is recreated.
        step("load: stats intel page", () -> CoopSessionStatsIntel.ensureRegistered(Global.getSector()));
        // Phase 28 milestone 3: the "Coop Options" page, same transient lifecycle again. The values
        // it edits live in the campaign's persistent data (policy) and in saves/common (local
        // preferences); the page itself is pure UI and holds nothing.
        step("load: options intel page", () -> CoopOptionsPage.ensureRegistered(Global.getSector()));
        // Archon track: the "Coop Partner" entry, on the same transient lifecycle as the three pages.
        step("load: partner intel page", () -> coop.ui.CoopPartnerIntel.ensureRegistered(Global.getSector()));
        // Phase 30 dev tooling, dormant unless -Dcoop.debug.bridge=<port> is set: no socket, no log
        // line and no script when it is absent. Installed here rather than inside the pump because it
        // has to answer before and without a coop session, and always as a TRANSIENT script — it owns
        // live channels and XStream must never walk it into a save. Installed after the pump so the
        // scan that finds the pump's capture code has something to find on the first bridged frame.
        step("load: agent bridge", () -> CoopAgentBridge.install(Global.getSector()));
        // Test runs only (the bridge is installed): hold the campaign's help popups back, since no bridge
        // verb can close one and it blocks the run. Saves are bracketed below, so the file keeps them on.
        step("load: test help quiet", () -> coop.debug.CoopTestHelpQuiet.onLoad(Global.getSector()));
        // archon-coop/test-bot: dormant unless -Dcoop.selftest=record|script; a transient recorder that
        // writes this copy's state timeline into saves/common for the offline analyzer.
        step("load: self test", () -> coop.debug.CoopSelfTest.install(Global.getSector()));
        // Issue #132: record mode for real play (-Dcoop.record=1): debug logging, the state timeline and
        // a screenshot now and then into saves/common. Checks, drives and changes nothing; dormant when off.
        step("load: record mode", () -> coop.debug.CoopRecordMode.onGameLoad(Global.getSector()));
        // Archon track: the battle view's content check over every weapon, hull, wing and system.
        // Dormant unless -Dcoop.viewcheck=1; writes saves/common/coop_viewcheck.json once per launch.
        step("load: battle view check", () -> coop.joint.JointViewCheck.onGameLoad());
        step("load: sector fingerprint", () -> CoopSeedSync.storeCurrentSectorFingerprint());
        // Phase 31: "is this the save the invite is for?", answered here rather than at the seed lock
        // minutes later. Warns and proceeds - the check itself decides nothing, and the seed lock on
        // connect still has the final say. Last in the method because it is advisory: nothing below
        // depends on it, and it must not stand between a load and a working session.
        step("load: expected campaign notice", () -> installExpectedCampaignNotice(newGame));
        if (pump != null) {
            CoopLog.info(CoopModPlugin.class, "CoopNetPump registered");
        }
    }

    /**
     * @return null, or what the {@code coop-forks.jar} check threw: the one failure in here that means
     *         co-op cannot run on this load. The other two steps are guarded on their own and only
     *         logged.
     */
    static Throwable prepareAmbientWorld(com.fs.starfarer.api.campaign.SectorAPI sector) {
        if (sector == null) return null;
        // Throws IllegalStateException on purpose when coop-forks.jar is missing or from another build.
        Throwable forks = stepFailure("load: native trail marking (coop-forks.jar check)",
                () -> CoopSlipstreamFadeBridge.markExistingNativeTrails(sector));
        step("load: sensor ghost manager", () -> {
            boolean guest = CoopNetStartupConfig.fromSystemProperties().role() == coop.net.CoopConnectionRole.GUEST;
            CoopSensorGhostManager.install(sector, guest);
        });
        // Recreate transient terrain control before the first native or background terrain frame.
        step("load: slipstream world", () -> CoopSlipstreamWorld.prepareLoad(sector));
        return forks;
    }

    // ---- Issue #110: every engine hook here runs step by step ----------------------------------

    /** Test seam: sees every guarded step by name as it starts, and may throw to fail it. */
    interface StepProbe {
        void enter(String step);
    }

    static volatile StepProbe stepProbeForTest;

    /**
     * One step of an engine hook, behind {@link CoopGuard}: a failure costs that step and one
     * rate-limited WARN ("Coop load: ... failed"), and the hook goes on with the next step. A hook
     * that throws ends the load or blocks the save, and none of these steps is worth that.
     *
     * <p>Always a lambda, never a method reference ({@code X::y}): a method reference is linked where
     * it is written, outside the guard, so a class that will not load (coop-forks.jar missing) would
     * throw straight past it.
     *
     * @return true when the step finished
     */
    private static boolean step(String name, Runnable body) {
        return stepFailure(name, body) == null;
    }

    /** {@link #step} that hands back what failed, or null. */
    private static Throwable stepFailure(String name, Runnable body) {
        return CoopGuard.attempt(CoopModPlugin.class, name, () -> {
            StepProbe probe = stepProbeForTest;
            if (probe != null) {
                probe.enter(name);
            }
            body.run();
        });
    }

    /** The one message a load that cannot run co-op shows; package-private for the test. */
    static String couldNotStartMessage(boolean forks) {
        return forks
                ? "Co-op could not start for this load: coop-forks.jar is missing from the game's"
                        + " classpath or is from another version of the co-op mod. The Coop Launcher's"
                        + " checks offer a Fix for it. You can keep playing solo. Your save is fine."
                : "Co-op could not start for this load: the co-op link could not be set up"
                        + " (starsector.log has the details). You can keep playing solo. Your save is fine.";
    }

    private static void showCouldNotStart(Throwable failure, boolean forks) {
        CoopLog.warn(CoopModPlugin.class, "Coop could not start for this load; the game carries on solo",
                failure);
        step("load: could-not-start notice",
                () -> CoopCampaignNotice.install(Global.getSector(), couldNotStartMessage(forks)));
    }

    /**
     * Gives the local player the {@code coop_ally} toggle the way vanilla grants an ability
     * (Phase 33): through {@code CharacterDataAPI.addAbility}, which the engine mirrors onto the
     * player fleet, plus a free ability-bar slot so the toggle is visible without a trip through the
     * bar editor. The first build added it to the fleet only; the fleet held the ability, the bar
     * never showed it, and nobody could turn it on.
     *
     * <p>Every load rather than only a new game, because the ability has to appear in saves that
     * predate it, and because it is the only way a player who started the campaign solo, before
     * enabling the mod, ever gets the toggle. Each step is guarded by its own presence check: the
     * plugin instance on the fleet holds the player's on/off answer, and a slot the player moved
     * the toggle to is theirs to keep.
     *
     * <p>Total: a sector, character or fleet that cannot be read costs a log line. The snapshot
     * capture reads the toggle through {@code getAbility}, which answers null for an absent
     * ability, so the worst case of this failing is a player whose fleet is never pulled into their
     * partner's fights. A bar with no free slot leaves the ability known but unplaced; the log says
     * so, and the bar editor lists it.
     *
     * @return true when this call changed anything: the character list, the fleet or a bar slot
     *         (test seam)
     */
    static boolean ensureAllyAbility(com.fs.starfarer.api.campaign.SectorAPI sector) {
        return ensureCoopAbility(sector, CoopAllyToggleAbility.ABILITY_ID, "Fight Alongside");
    }

    /**
     * Grants one of this mod's own toggles to the player the way {@link #ensureAllyAbility} grants
     * {@code coop_ally}: known to the character, on the fleet, and on a free ability-bar slot.
     * Archon track's {@code coop_follow} goes through here too.
     */
    static boolean ensureCoopAbility(com.fs.starfarer.api.campaign.SectorAPI sector, String id,
                                     String label) {
        try {
            if (sector == null) {
                return false;
            }
            com.fs.starfarer.api.campaign.CampaignFleetAPI fleet = sector.getPlayerFleet();
            com.fs.starfarer.api.campaign.CharacterDataAPI character = sector.getCharacterData();
            if (fleet == null || character == null) {
                return false;
            }
            boolean changed = false;
            java.util.Set<String> known = character.getAbilities();
            if (known == null || !known.contains(id)) {
                character.addAbility(id);
                changed = true;
            }
            if (fleet.getAbility(id) == null) {
                fleet.addAbility(id);
                changed = true;
            }
            Placement placed = ensureAbilitySlot(sector.getUIData(), id);
            String slot = placed == null ? null : placed.slot();
            if (slot != null) {
                changed = true;
                if (placed.displacedId() != null) {
                    coop.ui.CoopAbilityBarHint.installMoved(sector, label,
                            abilityName(placed.displacedId()), placed.displacedBar());
                }
            }
            if (changed) {
                CoopLog.info(CoopModPlugin.class, "Coop gave the player the " + id + " toggle"
                        + (slot == null ? "" : " on ability bar slot " + slot)
                        + "; it is off until the player turns it on");
            }
            return changed;
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopModPlugin.class, "Coop could not add the " + label
                    + " toggle (" + id + ") to the player fleet", ex);
            return false;
        }
    }

    /** How many ability bars the campaign UI keeps; vanilla's {@code AddAbility} scans this many. */
    static final int ABILITY_BARS = 5;

    /**
     * Where {@link #ensureAbilitySlot} put an ability: "bar/slot" (0-based), and the vanilla ability
     * it moved off the first bar to make room, with the 1-based bar that ability went to.
     */
    record Placement(String slot, String displacedId, int displacedBar) {
    }

    /**
     * Puts {@code abilityId} on the first ability bar, which is the one a player sees.
     *
     * <p>A new character's first bar is full of vanilla abilities by the time the third co-op
     * ability is added, and placing it on the next free slot anywhere (vanilla {@code AddAbility}'s
     * rule) hid Partner Exchange on bar 2. So: already on bar 1, nothing happens. On another bar,
     * it is moved. Bar 1 full, the last vanilla ability on it moves to a free slot on a later bar
     * and the co-op ability takes its place; nothing is removed, and the player is told which
     * ability moved. Co-op abilities (ids starting {@code coop_}) are never the ones moved. With no
     * free slot on any bar it stays where it is, or warns when it is nowhere.
     *
     * @return the placement, or null when nothing was written
     */
    static Placement ensureAbilitySlot(com.fs.starfarer.api.campaign.PersistentUIDataAPI uiData,
                                       String abilityId) {
        if (uiData == null) {
            return null;
        }
        com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotsAPI slots = uiData.getAbilitySlotsAPI();
        if (slots == null) {
            return null;
        }
        int current = slots.getCurrBarIndex();
        try {
            java.util.List<java.util.List<com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI>> bars =
                    new java.util.ArrayList<>();
            for (int bar = 0; bar < ABILITY_BARS; bar++) {
                slots.setCurrBarIndex(bar);
                bars.add(slots.getCurrSlotsCopy());
            }
            com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI existing = null;
            for (int bar = 0; bar < bars.size(); bar++) {
                for (com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI slot : bars.get(bar)) {
                    if (abilityId.equals(slot.getAbilityId())) {
                        if (bar == 0) {
                            return null;
                        }
                        existing = slot;
                    }
                }
            }
            if (existing != null) {
                existing.setAbilityId(null);
            }
            for (com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI slot : bars.get(0)) {
                if (slot.getAbilityId() == null) {
                    slot.setAbilityId(abilityId);
                    return new Placement("0/" + slot.getSlotId(), null, 0);
                }
            }
            // Bar 1 is full: move its last vanilla ability to a free slot on a later bar.
            com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI victim = null;
            for (com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI slot : bars.get(0)) {
                String held = slot.getAbilityId();
                if (held != null && !held.startsWith("coop_")) {
                    victim = slot;
                }
            }
            if (victim != null) {
                for (int bar = 1; bar < bars.size(); bar++) {
                    for (com.fs.starfarer.api.campaign.PersistentUIDataAPI.AbilitySlotAPI slot : bars.get(bar)) {
                        if (slot.getAbilityId() == null) {
                            String moved = victim.getAbilityId();
                            slot.setAbilityId(moved);
                            victim.setAbilityId(abilityId);
                            return new Placement("0/" + victim.getSlotId(), moved, bar + 1);
                        }
                    }
                }
            }
            if (existing != null) {
                existing.setAbilityId(abilityId); // nowhere better; put it back
                return null;
            }
            CoopLog.warn(CoopModPlugin.class, "Coop found no free ability-bar slot for " + abilityId
                    + "; the player can place it from the ability bar editor");
            return null;
        } finally {
            slots.setCurrBarIndex(current);
        }
    }

    /** An ability's display name from its spec, or its id when the spec cannot be read. */
    static String abilityName(String id) {
        try {
            com.fs.starfarer.api.loading.AbilitySpecAPI spec = Global.getSettings().getAbilitySpec(id);
            if (spec != null && spec.getName() != null && !spec.getName().isBlank()) {
                return spec.getName();
            }
        } catch (RuntimeException | LinkageError ex) {
            // Fall through to the id: the message is still useful.
        }
        return id;
    }

    /**
     * Queues the wrong-campaign message when there is one. Total: a guard that cannot read anything
     * says nothing, and a notice that cannot be queued is already in the log.
     *
     * @param newGame the flag {@code onGameLoad} was handed; it picks which of the guard's two
     *                questions is asked
     */
    private static void installExpectedCampaignNotice(boolean newGame) {
        try {
            CoopCampaignGuard.Notice notice = CoopCampaignGuard.forGameLoad(newGame);
            if (notice.silent()) {
                return;
            }
            CoopCampaignNotice.install(Global.getSector(), notice.message());
        } catch (RuntimeException | LinkageError ex) {
            CoopLog.warn(CoopModPlugin.class,
                    "Coop could not check this game against the invite's campaign id", ex);
        }
    }

    /**
     * The prologue both campaign-entry hooks share. {@code onNewGame} runs before procgen and
     * {@code onGameLoad} runs after it (and is also the one the engine calls for a new game, with
     * {@code newGame} true), so this is the earliest point at which either kind of entry is known to
     * have a sector — and it is before the first campaign frame, which is what the rules engine needs
     * for {@link CoopStoryChainGate}: a rule fired against a stale flag would be reading the role of
     * the previous game.
     *
     * <p>Package-private and static so a test can run the whole prologue without an engine; both
     * halves of it are static for the same reason.
     */
    static void beginGameSession() {
        clearPreviousGameStatics();
        step("load: storm role", () -> CoopModPlugin.publishStormRole());
        step("load: story chain flag", () -> CoopStoryChainGate.publish(Global.getSector()));
        step("load: wreck guest mode", () -> CoopWreckBridge.setGuestMode(Global.getSector() != null
                && Global.getSector().getMemoryWithoutUpdate().getBoolean(CoopStoryChainGate.GUEST_MEMORY_FLAG)));
        step("load: light guest mode", () -> CoopLightBridge.setGuestMode(Global.getSector() != null
                && Global.getSector().getMemoryWithoutUpdate().getBoolean(CoopStoryChainGate.GUEST_MEMORY_FLAG)));
    }

    /**
     * Statics that belong to the game that just ended and that no engine hook clears on its own.
     *
     * <p>The guest-presence slot is the one that matters: it lives in {@code coop-forks.jar} on the
     * system classloader, the forked spawners read it every pass, and its only release is a frame
     * boundary that needs a campaign frame in which the pump did not tick. Quitting to the title
     * screen produces no such frame, so the previous sector's mirror fleet stayed published - through
     * the next game's procgen and its first frames - and route fleets materialised around a
     * hyperspace point belonging to a campaign that no longer exists. The full-fidelity drive is
     * cleared for the same reason: {@code saveInProgress} is a static that only {@code afterGameSave}
     * clears, and a failed save must not carry it into the next campaign.
     */
    static void clearPreviousGameStatics() {
        step("load: slipstream control release", () -> CoopSlipstreamWorld.releaseControlled());
        step("load: wreck bridge clear", () -> CoopWreckBridge.clear());
        step("load: Nexerelin outbox clear", () -> coop.compat.nex.CoopNexActions.clearOutbox());
        step("load: light bridge clear", () -> CoopLightBridge.clear());
        step("load: encounter replay clear", () -> CoopEncounterReplayBridge.clear());
        step("load: storm bridge clear", () -> CoopStormBridge.clear());
        step("load: guest presence clear", () -> CoopGuestPresence.clearForGameLoad());
        step("load: system drive reset", () -> CoopFullFidelitySystemDriver.reset());
        step("load: partner recovery clear", () -> coop.combat.CoopPartnerRecovery.clearForGameLoad());
        step("load: send-cargo room clear", () -> coop.campaign.CoopSendCargoRoom.clear());
    }

    /**
     * Everything the outgoing pump owns that the engine will not clean up for us. Package-private and
     * static so it can be tested: {@code onGameLoad} itself needs a live {@code Global.getSector()}.
     *
     * @param previous the pump being replaced; null is accepted so the static handles can be cleared
     *                 without one
     */
    static void tearDownPreviousPump(CoopNetPump previous) {
        if (previous != null) {
            // Releasing the router mapping for a port we are about to re-open would undo the new
            // session's own mapping (Phase 20.3), so this must run before the new pump is built.
            step("load: port mapper release", () -> previous.shutdownPortMapper());
            // 0.1.1: the outgoing pump's watchdog thread. Its work is done - onGameLoad has already
            // sent the leave - and a per-game-load thread leak is not a thing to ship.
            step("load: leave watchdog stop", () -> previous.shutdownSessionLeaveWatchdog());
            // The outgoing session forced toggle fast-forward and the shared speed; nothing else
            // gives them back once another game is loaded (another co-op mod lists the same leak).
            step("load: fast-forward defaults", () -> previous.restoreFastForwardDefaults());
        }
        // Red-team B6: the intel page's feed handle is installed by every pump and was never taken
        // down, so the page kept rendering the previous game's session - role, partner name, RTT and
        // all - over a save that has no coop session in it at all. The new pump installs its own
        // feed; this is the window between the two.
        step("load: intel feed uninstall", () -> CoopSessionIntelFeed.uninstall());
        // Phase 32 addition B: same window, same argument, and money makes it sharper — the options
        // page's Send button must not be live against the outgoing pump's session, and the pending
        // amount must not carry into the next campaign.
        step("load: credit transfer uninstall", () -> coop.campaign.CoopCreditTransfer.uninstall());
        // Same window, different failure: CoopStorageUnlock caches a MethodHandle onto vanilla's
        // private StoragePlugin.playerPaidToUnlock in a JVM-lifetime static, and a single failed
        // resolve (a classloader not ready during an early load) would otherwise pin every later
        // read to "not paid" for the rest of the process, warning about it exactly once. Between two
        // campaigns is the right place to let it try again.
        step("load: storage unlock reset", () -> coop.campaign.CoopStorageUnlock.resetHandlesForReload());
        // Phase 28: same window, same argument. The policy belongs to the campaign the outgoing pump
        // was playing, and the options page must not edit it into the next one.
        step("load: options policy uninstall", () -> CoopOptionsPolicy.uninstall());
        // Phase 21, same argument for the stats page: its source is a lambda closed over the outgoing
        // pump's tally, and leaving it installed would render the previous game's counters over a
        // save that has no coop session in it.
        step("load: stats source clear", () -> CoopSessionStatsIntel.clearSource());
        // Same shape for the stall hook: with no pump there is nothing to route beforeGameSave to.
        step("load: stall notice clear", () -> CoopStallNotice.setActive(null));
        // Listen in: the L key and the agent bridge reach the session's conversation share through
        // this static. The new pump installs its own on its first frame; until then the outgoing
        // pump's must not answer a key press with the previous game's partner.
        step("load: conversation share clear", () -> coop.convo.CoopConvo.install(null));
        // #58: the save hooks. Only a new pump replaces this handle, so a load whose pump cannot
        // start ran the dead pump's pair-tag minting and checkpoint on every solo save. After the
        // session-end checkpoint in onGameLoad, which still needs it.
        step("load: save checkpoint clear", () -> CoopSaveCheckpoint.setActive(null));
        // #58: the partner arrow and the partner intel entry are installed on every load and read the
        // watch's last reading, which outlives the title screen; only a started pump resets it.
        step("load: partner watch clear", () -> coop.ui.CoopPartnerWatch.clearForGameLoad());
    }

    @Override
    public void onNewGameAfterProcGen() {
        step("new game: sector fingerprint", () -> CoopSeedSync.storeCurrentSectorFingerprint());
        // Sector size and star age have no getter on a generated sector, so the pair the new-game
        // dialog pinned is written down here or lost. Nothing pending means nothing recorded.
        step("new game: world settings", () -> CoopWorldSettings.storePendingIntoCurrentSector());
        // Nexerelin keeps this game's new-game choices only in a static until the next new game, and
        // the seed lock needs them to explain a mismatch. Nothing without Nexerelin.
        step("new game: Nexerelin setup record",
                () -> coop.compat.nex.CoopNexSetupRecord.captureIntoSector(Global.getSector()));
    }

    /**
     * Aliases for the Phase 16 guest snapshot, so the entry the host save carries under
     * {@code coop.guestFleetSnapshot} is named rather than spelled as a package path — a rename would
     * otherwise make every existing save unreadable.
     */
    @Override
    public void configureXStream(XStream x) {
        super.configureXStream(x);
        x.alias("coopGuestSnap", CoopGuestSnapshot.class);
        x.alias("coopGuestSnapStack", CoopGuestSnapshot.CargoStack.class);
        x.alias("coopGuestSnapShip", CoopGuestSnapshot.Ship.class);
        x.alias("coopGuestSnapOfficer", CoopGuestSnapshot.Officer.class);
        // Phase 21 session stats, same argument: the tally rides the save under
        // CoopSessionStats.PERSISTENT_KEY, and a package rename without these aliases would make
        // every save carrying one unreadable.
        x.alias("coopStats", CoopSessionStats.class);
        x.alias("coopStatsPlayer", CoopSessionStats.PlayerStats.class);
        x.alias("coopStatsLoss", CoopSessionStats.ShipLoss.class);
        x.alias("coopAbyssalDespawner", CoopAbyssalDespawner.class);
    }

    /**
     * Belt and braces for the full-fidelity guest-system drive. The drive never removes anything from
     * the engine, so a save taken mid-drive is already correct; this just guarantees nothing of ours
     * reorders a list or advances a location while XStream is walking the sector.
     *
     * <p>Also the moment the guest's snapshot is folded into the host save (Phase 16) — write-only
     * disaster-recovery material, see {@link CoopGuestSnapshotStore}.
     *
     * <p>Issue #110: every step is guarded on its own, so no co-op failure ever blocks a save. A step
     * that fails is logged and skipped; the rest still run, and the save goes ahead.
     */
    @Override
    public void beforeGameSave() {
        // First, and cheap: a test session's held-back help popups go into the save as the player set them.
        step("save: test help popups", () -> coop.debug.CoopTestHelpQuiet.beforeSave());
        // The host's save pair tag goes in first, so it is inside the file this save writes; the
        // checkpoint that afterGameSave sends carries the same tag to the guest's autosave.
        step("save: pair tag", () -> CoopSaveCheckpoint.notifyBeforeLocalSave());
        step("save: system drive fence", () -> CoopFullFidelitySystemDriver.beginSave());
        step("save: sensor ghosts", () -> CoopSensorGhostManager.beforeSave(Global.getSector()));
        step("save: guest snapshot", () -> CoopGuestSnapshotStore.writeIntoCurrentSector());
        // Issue #114: when this save was written, by this machine's clock, so a guest that loads it
        // after a crash can tell whether the host's copy of its fleet is newer.
        step("save: save-time stamp", () -> CoopGuestSnapshotStore.stampSaveTimeIntoCurrentSector());
        // Phase 21: the tally goes in, the two intel pages come out. Both pages are transient by
        // design (see CoopSessionIntel) -- nothing of either class may reach XStream -- while the
        // counters they render are plain data and are exactly what has to survive.
        step("save: session stats", () -> CoopSessionStatsStore.writeIntoCurrentSector());
        step("save: session intel page out", () -> CoopSessionIntel.remove(Global.getSector()));
        step("save: stats intel page out", () -> CoopSessionStatsIntel.remove(Global.getSector()));
        step("save: options intel page out", () -> CoopOptionsPage.remove(Global.getSector()));
        step("save: partner intel page out", () -> coop.ui.CoopPartnerIntel.remove(Global.getSector()));
        // Red-team B4: both roles announce the stall a save is about to cause, flushed inline, so
        // the partner's link-death rule does not read a guest's manual save as a dead link. Last,
        // because the two calls above are what make the save correct and this one is courtesy.
        step("save: stall notice", () -> CoopStallNotice.notifyLocalStall(CoopStallNotice.REASON_LOCAL_SAVE,
                CoopStallNotice.SAVE_EXPECTED_MILLIS));
    }

    /**
     * Coordinated saves (Phase 16): every completed host save tells the guest to take its own
     * autosave. This fires on the guest too — the role gate lives in the pump's sender, so a guest's
     * coordinated autosave cannot echo a checkpoint back at the host.
     */
    /**
     * The other end of {@link #beforeGameSave()}, and the one the engine takes when the write throws
     * (out of memory, disk full): {@code afterGameSave} is on the success path only, so without this
     * a failed save left the three intel pages removed for the rest of the session and the
     * full-fidelity guest-system drive latched off for the rest of the <em>process</em> - a static
     * nothing else clears. Everything {@code afterGameSave} does except the checkpoint: no save was
     * written, so there is nothing to tell the partner to mirror.
     */
    @Override
    public void onGameSaveFailed() {
        restoreAfterSave("failed save");
        CoopLog.warn(CoopModPlugin.class, "The game reported a failed save; the coop intel pages and"
                + " the full-fidelity guest-system drive have been put back");
    }

    @Override
    public void afterGameSave() {
        // Phase 21: the transient pages go back in here, before anything else. The save is written;
        // from here the player is back in the campaign and expects the intel screen intact.
        restoreAfterSave("save");
        // Phase 31: the row that lets the launcher name this save for a co-op invite. Here rather than
        // in beforeGameSave because the folder exists by now, and because a save that threw took
        // onGameSaveFailed instead - no row ever claims a save that did not land. The folder name is
        // read inside this call and never cached: the engine has swapped CampaignEngine.saveDirName
        // to the folder being written and restores it as soon as the save routine returns.
        //
        // Issue #110: both guarded on their own, after the restore steps, so neither a failed restore
        // step nor a failed index row can cost the guest its SAVE_CHECKPOINT.
        step("after save: save index row", () -> CoopSaveIndex.recordCurrentSave());
        step("after save: checkpoint to the partner",
                () -> CoopSaveCheckpoint.notifyLocalGameSaved(CoopSaveCheckpoint.REASON_HOST_SAVE));
    }

    /**
     * What {@code afterGameSave} and {@code onGameSaveFailed} share: undo every step of
     * {@link #beforeGameSave()}. Each step on its own guard, so the intel pages always come back even
     * when the drive or the ghost manager throws.
     */
    private static void restoreAfterSave(String which) {
        step("after " + which + ": test help popups", () -> coop.debug.CoopTestHelpQuiet.afterSave());
        step("after " + which + ": system drive fence", () -> CoopFullFidelitySystemDriver.endSave());
        step("after " + which + ": sensor ghosts", () -> CoopSensorGhostManager.afterSave(Global.getSector()));
        step("after " + which + ": session intel page", () -> CoopSessionIntel.ensureRegistered(Global.getSector()));
        step("after " + which + ": stats intel page", () -> CoopSessionStatsIntel.ensureRegistered(Global.getSector()));
        step("after " + which + ": options intel page", () -> CoopOptionsPage.ensureRegistered(Global.getSector()));
        step("after " + which + ": partner intel page",
                () -> coop.ui.CoopPartnerIntel.ensureRegistered(Global.getSector()));
    }
}
