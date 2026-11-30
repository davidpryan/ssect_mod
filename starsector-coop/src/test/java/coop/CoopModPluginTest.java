package coop;

import com.fs.starfarer.api.Global;
import com.fs.starfarer.api.campaign.SectorEntityToken;
import com.thoughtworks.xstream.XStream;
import coop.campaign.CoopStoryChainGate;
import coop.config.CoopOptionsStore;
import coop.fleet.CoopFullFidelitySystemDriver;
import coop.net.CoopNetStartupConfig;
import coop.net.CoopStallNotice;
import coop.presence.CoopPresenceRegistry;
import coop.rng.CoopRandom;
import coop.stats.CoopSessionStats;
import coop.testing.ApiProxies;
import coop.ui.CoopSessionIntelFeed;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The mod-plugin teardown, which {@code onGameLoad} itself cannot be tested through: it needs a live
 * {@code Global.getSector()}. What is asserted here is the part that has no engine in it — the static
 * handles a replaced pump leaves behind.
 */
class CoopModPluginTest {

    @AfterEach
    void clearStatics() {
        CoopSessionIntelFeed.uninstall();
        CoopStallNotice.setActive(null);
        CoopFullFidelitySystemDriver.endSave();
        CoopPresenceRegistry.clear();
        coop.ambient.CoopLightBridge.clear();
        coop.storm.CoopStormBridge.clear();
        coop.storm.CoopStormBridge.configureGuest(false);
        Global.setSector(null);
        CoopModPlugin.stepProbeForTest = null;
        coop.util.CoopGuard.resetForTest();
        System.clearProperty(CoopNetStartupConfig.HOST_PORT_PROPERTY);
        System.clearProperty(CoopNetStartupConfig.CONNECT_HOST_PROPERTY);
        System.clearProperty(CoopNetStartupConfig.CONNECT_PORT_PROPERTY);
    }

    @Test
    void stormLaunchRoleExistsBeforeCampaignLoadAndSurvivesHandlerClear() {
        var baseSettings = ApiProxies.whiteSettings();
        Global.setSettings((com.fs.starfarer.api.SettingsAPI) Proxy.newProxyInstance(
                com.fs.starfarer.api.SettingsAPI.class.getClassLoader(),
                new Class<?>[]{com.fs.starfarer.api.SettingsAPI.class}, (proxy, method, args) ->
                        method.getName().equals("getVersionString") ? CoopPresenceRegistry.PINNED_VERSION
                                : method.invoke(baseSettings, args)));
        System.setProperty(CoopNetStartupConfig.CONNECT_HOST_PROPERTY, "127.0.0.1");
        System.setProperty(CoopNetStartupConfig.CONNECT_PORT_PROPERTY, "7777");
        CoopModPlugin.publishStormRole();
        assertTrue(coop.storm.CoopStormBridge.isGuest());
        CoopModPlugin.clearPreviousGameStatics();
        assertTrue(coop.storm.CoopStormBridge.isGuest(), "native readResolve cannot lose its launch role");
        System.clearProperty(CoopNetStartupConfig.CONNECT_HOST_PROPERTY);
        System.clearProperty(CoopNetStartupConfig.CONNECT_PORT_PROPERTY);
        System.setProperty(CoopNetStartupConfig.HOST_PORT_PROPERTY, "7777");
        CoopModPlugin.publishStormRole();
        assertFalse(coop.storm.CoopStormBridge.isGuest(), "role comes from this launch, never saved Guest memory");
    }

    // ---- config-plugin-1: the save that failed -------------------------------------------------

    @Test
    void aFailedSaveGivesTheFullFidelityDriveBack() {
        CoopFullFidelitySystemDriver.beginSave();
        assertTrue(CoopFullFidelitySystemDriver.isSaveInProgress());

        // No sector here, so the three intel pages are no-ops; what is asserted is the static that
        // outlives the campaign. Pre-fix the engine called onGameSaveFailed into BaseModPlugin's
        // empty default, afterGameSave never ran, and the guest-system drive stayed off for the rest
        // of the JVM process - across campaign loads, with only a successful save able to clear it.
        new CoopModPlugin().onGameSaveFailed();

        assertFalse(CoopFullFidelitySystemDriver.isSaveInProgress());
    }

    @Test
    void aStuckSaveFlagCannotOutliveTheCampaignThatSetIt() {
        CoopFullFidelitySystemDriver.beginSave();

        CoopModPlugin.clearPreviousGameStatics();

        assertFalse(CoopFullFidelitySystemDriver.isSaveInProgress());
    }

    // ---- config-plugin-5: the guest-presence slot ----------------------------------------------

    @Test
    void loadingAnotherGameDropsThePreviousSectorsGuestPresence() {
        CoopPresenceRegistry.set(dummyEntity());
        assertNotNull(CoopPresenceRegistry.get());

        CoopModPlugin.clearPreviousGameStatics();

        // Pre-fix the only release was a frame boundary that needs a campaign frame the pump did not
        // tick, and quitting to the title screen produces no campaign frame at all: the dead sector's
        // mirror stayed published to the forked spawners through the next game's procgen.
        assertNull(CoopPresenceRegistry.get());
    }

    // ---- Archon track: the ship recovery offer -------------------------------------------------

    @Test
    void loadingAnotherGameDropsTheUnansweredRecoveryOffer() {
        com.fs.starfarer.api.fleet.FleetMemberAPI member = (com.fs.starfarer.api.fleet.FleetMemberAPI)
                java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                        new Class<?>[]{com.fs.starfarer.api.fleet.FleetMemberAPI.class},
                        (proxy, method, args) -> switch (method.getName()) {
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> coop.testing.ProxyDefaults.defaultValue(method.getReturnType());
                        });
        coop.combat.CoopPartnerRecoveryTestSupport.hold(member, "partner");
        assertEquals(1, coop.combat.CoopPartnerRecovery.heldCount());

        CoopModPlugin.clearPreviousGameStatics();

        // Pre-fix the pen was a JVM static nothing cleared: the offer came up in the next save
        // loaded, and recovering there added the previous campaign's ships to it.
        assertEquals(0, coop.combat.CoopPartnerRecovery.heldCount());
    }

    // ---- the shared new-game/load prologue -----------------------------------------------------

    @Test
    void theLoadPathPublishesTheStoryChainFlagBeforeAnythingElseRuns() {
        // onGameLoad opens sockets and installs frame scripts, so what is exercised here is the whole
        // of what it does before any of that: the prologue it shares with onNewGame.
        Map<String, Object> memory = new HashMap<>();
        Global.setSector(ApiProxies.sectorWithMemory(ApiProxies.memory(memory)));
        System.setProperty(CoopNetStartupConfig.CONNECT_HOST_PROPERTY, "127.0.0.1");
        System.setProperty(CoopNetStartupConfig.CONNECT_PORT_PROPERTY, "7777");

        CoopModPlugin.beginGameSession();

        assertEquals(Boolean.TRUE, memory.get(CoopStoryChainGate.GUEST_MEMORY_FLAG));
    }

    @Test
    void loadingASaveAsTheHostClearsAGuestFlagThatSaveCarried() {
        // The guest rejoins by loading the host's coordinated autosave, and the host loads the same
        // file. Whichever role opens it, the flag has to describe the client opening it.
        Map<String, Object> memory = new HashMap<>();
        memory.put(CoopStoryChainGate.GUEST_MEMORY_FLAG, Boolean.TRUE);
        Global.setSector(ApiProxies.sectorWithMemory(ApiProxies.memory(memory)));
        System.setProperty(CoopNetStartupConfig.HOST_PORT_PROPERTY, "7777");

        CoopModPlugin.beginGameSession();

        assertFalse(memory.containsKey(CoopStoryChainGate.GUEST_MEMORY_FLAG));
    }

    @Test
    void thePrologueStillClearsTheStaticsItAlwaysDid() {
        // Publishing the flag was added to the prologue, not put in place of it.
        CoopFullFidelitySystemDriver.beginSave();

        CoopModPlugin.beginGameSession();

        assertFalse(CoopFullFidelitySystemDriver.isSaveInProgress());
    }

    @Test
    void lightRoleIsPublishedBeforeNativeFramesAndPreviousCampaignCallbacksAreDiscarded() {
        var previousSettings = Global.getSettings();
        try {
            Global.setSettings((com.fs.starfarer.api.SettingsAPI) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[]{com.fs.starfarer.api.SettingsAPI.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "getVersionString" -> coop.presence.CoopPresenceRegistry.PINNED_VERSION;
                        case "getColor" -> java.awt.Color.WHITE;
                        default -> coop.testing.ProxyDefaults.defaultValue(m.getReturnType());
                    }));
            Map<String, Object> memory = new HashMap<>();
            Global.setSector(ApiProxies.sectorWithMemory(ApiProxies.memory(memory)));
            var location = (com.fs.starfarer.api.campaign.LocationAPI) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[]{com.fs.starfarer.api.campaign.LocationAPI.class},
                    (p, m, a) -> m.getName().equals("isHyperspace") ? true
                            : coop.testing.ProxyDefaults.defaultValue(m.getReturnType()));
            var plugin = new com.fs.starfarer.api.impl.campaign.AbyssalLightEntityPlugin();
            var lightMemory = ApiProxies.memory(new HashMap<>(Map.of(coop.ambient.CoopLightBridge.LIGHT_ID_KEY,
                    "light:00000000-0000-0000-0000-000000000001")));
            SectorEntityToken light = (SectorEntityToken) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[]{com.fs.starfarer.api.campaign.CustomCampaignEntityAPI.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "getCustomPlugin" -> plugin;
                        case "getContainingLocation" -> location;
                        case "getMemoryWithoutUpdate" -> lightMemory;
                        default -> coop.testing.ProxyDefaults.defaultValue(m.getReturnType());
                    });
            AtomicInteger oldEffects = new AtomicInteger();
            coop.ambient.CoopLightBridge.install(false, new coop.ambient.CoopLightBridge.Handler() {
                public void requestPulse(SectorEntityToken entity, boolean burst) { oldEffects.incrementAndGet(); }
                public void requestDwellerConsumption(SectorEntityToken entity) { oldEffects.incrementAndGet(); }
                public boolean allowDwellerDialog(SectorEntityToken entity) { oldEffects.incrementAndGet(); return true; }
            });
            System.setProperty(CoopNetStartupConfig.CONNECT_HOST_PROPERTY, "127.0.0.1");
            System.setProperty(CoopNetStartupConfig.CONNECT_PORT_PROPERTY, "7777");
            CoopModPlugin.beginGameSession();
            assertTrue(coop.ambient.CoopLightBridge.holdsGuestLifetime(light));
            assertFalse(coop.ambient.CoopLightBridge.allowDwellerDialog(light, null));
            assertEquals(0, oldEffects.get());

            System.clearProperty(CoopNetStartupConfig.CONNECT_HOST_PROPERTY);
            System.clearProperty(CoopNetStartupConfig.CONNECT_PORT_PROPERTY);
            System.setProperty(CoopNetStartupConfig.HOST_PORT_PROPERTY, "7777");
            CoopModPlugin.beginGameSession();
            assertFalse(coop.ambient.CoopLightBridge.holdsGuestLifetime(light));
            assertTrue(coop.ambient.CoopLightBridge.allowDwellerDialog(light, null));
            assertEquals(0, oldEffects.get());
        } finally {
            Global.setSettings(previousSettings);
        }
    }

    // ---- save-seed-handshake-1 / forks-1: the forked Misc.random -------------------------------

    @Test
    void aSettingsFileSeedRebindsTheForkedSharedRandom() {
        String seed = "MN-1234567890123456789";
        Consumer<Random> previousSink = CoopModPlugin.sharedRandomSink;
        String previousSeed = System.getProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY);
        AtomicReference<Random> bound = new AtomicReference<>();
        CoopModPlugin.sharedRandomSink = bound::set;
        System.clearProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY);
        try {
            CoopModPlugin.publishSeedForTheForks(seed);

            assertEquals(seed, System.getProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY));
            // Misc.random is a static field initialiser bound during data loading, ~10 s before this
            // plugin exists, so a seed that arrives through the launcher's settings file rather than
            // a -D used to leave it a plain unseeded new Random() on both clients.
            assertNotNull(bound.get(), "the fork's shared Random was never rebound");
            assertEquals(CoopRandom.ofOrDefault("Misc.random").nextLong(), bound.get().nextLong(),
                    "the rebound stream must be the one the fork would have built from a -D");
        } finally {
            CoopModPlugin.sharedRandomSink = previousSink;
            if (previousSeed == null) {
                System.clearProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY);
            } else {
                System.setProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY, previousSeed);
            }
        }
    }

    @Test
    void aCommandLineSeedLeavesTheForkedSharedRandomAlone() {
        Consumer<Random> previousSink = CoopModPlugin.sharedRandomSink;
        String previousSeed = System.getProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY);
        AtomicInteger rebinds = new AtomicInteger();
        CoopModPlugin.sharedRandomSink = random -> rebinds.incrementAndGet();
        System.setProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY, "MN-1234567890123456789");
        try {
            CoopModPlugin.publishSeedForTheForks("MN-1234567890123456789");

            // The command line is the top of the stack and was there before Misc initialised, so the
            // field is already correct; rebinding it would throw away draws the fork has made.
            assertEquals(0, rebinds.get());
        } finally {
            CoopModPlugin.sharedRandomSink = previousSink;
            if (previousSeed == null) {
                System.clearProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY);
            } else {
                System.setProperty(CoopNetStartupConfig.NEW_GAME_SEED_PROPERTY, previousSeed);
            }
        }
    }

    // ---- config-plugin-4: the one-shot consent flag --------------------------------------------

    @Test
    void everyConsentKeyThePluginConsumesIsAOneShotKey() {
        assertTrue(CoopModPlugin.oneShotConsentKeys()
                .contains(coop.config.CoopOptionsRegistry.ADOPT_CAMPAIGN_ID));
        // The invite's campaign id is consumed for the same reason: left in the file it would warn
        // about an invite nobody is acting on any more, on every launch, forever.
        assertTrue(CoopModPlugin.oneShotConsentKeys()
                .contains(coop.config.CoopOptionsRegistry.EXPECTED_CAMPAIGN_ID));
        for (String key : CoopModPlugin.oneShotConsentKeys()) {
            // Consuming a key that is not -D-only would delete a standing setting out of the user's
            // file; CoopOptionsStore.consumeOneShot refuses one, and this is the same rule stated
            // where the set is chosen.
            assertTrue(CoopOptionsStore.ONE_SHOT_KEYS.contains(key), key);
        }
    }

    // ---- Issue #110: one throwing step never stops a hook ---------------------------------------

    /** Records every guarded step as it starts and fails the one named {@code failing}. */
    private static List<String> probeFailing(String failing) {
        List<String> entered = new ArrayList<>();
        CoopModPlugin.stepProbeForTest = step -> {
            entered.add(step);
            if (step.equals(failing)) {
                throw new IllegalStateException("test: " + step + " fails");
            }
        };
        return entered;
    }

    @Test
    void aThrowingStepInBeforeGameSaveNeverBlocksTheSaveAndTheLaterStepsStillRun() {
        List<String> entered = probeFailing("save: test help popups");

        assertDoesNotThrow(() -> new CoopModPlugin().beforeGameSave());

        // The fence after the failed step still went up, and every intel page was still taken out.
        assertTrue(CoopFullFidelitySystemDriver.isSaveInProgress());
        assertTrue(entered.containsAll(List.of("save: session intel page out", "save: stats intel page out",
                "save: options intel page out", "save: partner intel page out")));
        assertEquals("save: stall notice", entered.get(entered.size() - 1));
        assertEquals(1L, coop.util.CoopGuard.failureCount(CoopModPlugin.class, "save: test help popups"));
    }

    @Test
    void aThrowingStepInAfterGameSaveStillRestoresThePagesAndSendsTheCheckpoint() {
        CoopFullFidelitySystemDriver.beginSave();
        List<String> entered = probeFailing("after save: sensor ghosts");

        assertDoesNotThrow(() -> new CoopModPlugin().afterGameSave());

        assertFalse(CoopFullFidelitySystemDriver.isSaveInProgress());
        assertTrue(entered.containsAll(List.of("after save: session intel page", "after save: stats intel page",
                "after save: options intel page", "after save: partner intel page")));
        assertEquals(List.of("after save: save index row", "after save: checkpoint to the partner"),
                entered.subList(entered.size() - 2, entered.size()));
    }

    @Test
    void aThrowingSaveIndexRowCannotCostTheGuestItsCheckpoint() {
        List<String> entered = probeFailing("after save: save index row");

        assertDoesNotThrow(() -> new CoopModPlugin().afterGameSave());

        assertEquals("after save: checkpoint to the partner", entered.get(entered.size() - 1));
    }

    @Test
    void aThrowingStepInOnGameSaveFailedStillPutsEverythingBack() {
        CoopFullFidelitySystemDriver.beginSave();
        List<String> entered = probeFailing("after failed save: test help popups");

        assertDoesNotThrow(() -> new CoopModPlugin().onGameSaveFailed());

        assertFalse(CoopFullFidelitySystemDriver.isSaveInProgress());
        assertTrue(entered.contains("after failed save: partner intel page"));
        assertFalse(entered.contains("after save: checkpoint to the partner"), "no save, no checkpoint");
    }

    @Test
    void aThrowingStepInOnGameLoadNeverEndsTheLoadAndTheLaterStepsStillRun() {
        List<String> entered = probeFailing("load: orphan mirror sweep");

        // No sector here, so the pump cannot install either: the load must still finish, with the
        // could-not-start notice in place of a crash.
        assertDoesNotThrow(() -> new CoopModPlugin().onGameLoad(false));

        int failed = entered.indexOf("load: orphan mirror sweep");
        assertTrue(failed >= 0);
        List<String> after = entered.subList(failed + 1, entered.size());
        assertTrue(after.containsAll(List.of("load: system drive frame hook", "load: co-op pump",
                "load: could-not-start notice", "load: partner arrow", "load: session intel page",
                "load: partner intel page", "load: sector fingerprint")), after.toString());
        assertEquals("load: expected campaign notice", entered.get(entered.size() - 1));
    }

    @Test
    void aThrowingStepInTheSessionPrologueStillPublishesTheStoryChainFlag() {
        Map<String, Object> memory = new HashMap<>();
        memory.put(CoopStoryChainGate.GUEST_MEMORY_FLAG, true);
        Global.setSector(ApiProxies.sectorWithMemory(ApiProxies.memory(memory)));
        System.setProperty(CoopNetStartupConfig.HOST_PORT_PROPERTY, "7777");
        List<String> entered = probeFailing("load: slipstream control release");

        assertDoesNotThrow(CoopModPlugin::beginGameSession);

        // The first step failed, and the host still had the saved guest flag cleared.
        assertFalse(memory.containsKey(CoopStoryChainGate.GUEST_MEMORY_FLAG));
        assertTrue(entered.containsAll(List.of("load: wreck bridge clear", "load: partner recovery clear",
                "load: storm role", "load: story chain flag", "load: light guest mode")));
    }

    @Test
    void aFailedForksCheckIsHandedBackAndTheOtherAmbientStepsStillRun() {
        Global.setSector(ApiProxies.sectorWithMemory(ApiProxies.memory(new HashMap<>())));
        List<String> entered = probeFailing("load: native trail marking (coop-forks.jar check)");

        Throwable forks = CoopModPlugin.prepareAmbientWorld(Global.getSector());

        assertNotNull(forks, "the load hook needs it to show the could-not-start notice");
        assertTrue(entered.containsAll(List.of("load: sensor ghost manager", "load: slipstream world")));
    }

    @Test
    void theCouldNotStartMessageSaysTheSaveIsFine() {
        assertTrue(CoopModPlugin.couldNotStartMessage(true).startsWith("Co-op could not start for this load: "));
        assertTrue(CoopModPlugin.couldNotStartMessage(true).contains("coop-forks.jar"));
        assertTrue(CoopModPlugin.couldNotStartMessage(false).endsWith("Your save is fine."));
        assertTrue(CoopModPlugin.couldNotStartMessage(true).endsWith("Your save is fine."));
    }

    /** A do-nothing {@link SectorEntityToken}; the registry slot only ever needs identity. */
    private static SectorEntityToken dummyEntity() {
        return (SectorEntityToken) Proxy.newProxyInstance(
                CoopModPluginTest.class.getClassLoader(),
                new Class<?>[]{SectorEntityToken.class},
                (proxy, method, args) -> null);
    }

    @Test
    void b6_theIntelFeedAndStallHookAreClearedWhenAPumpIsReplaced() {
        CoopSessionIntelFeed feed = new CoopSessionIntelFeed(() -> 1_000L);
        CoopSessionIntelFeed.install(feed);
        AtomicInteger stalls = new AtomicInteger();
        CoopStallNotice.setActive((reason, expected) -> stalls.incrementAndGet());
        coop.convo.CoopConvo.install(new coop.convo.CoopConvo(null, null, "test"));
        assertNotNull(CoopSessionIntelFeed.active());

        CoopModPlugin.tearDownPreviousPump(null);

        assertNull(coop.convo.CoopConvo.current(), "the outgoing game's conversation share is taken down");

        // Pre-fix nothing ever uninstalled the feed, so loading a solo save after a coop session left
        // the "Coop Session" intel page rendering the previous game's role, partner and RTT.
        assertNull(CoopSessionIntelFeed.active());
        CoopStallNotice.notifyLocalStall(CoopStallNotice.REASON_LOCAL_SAVE, 1L);
        assertEquals(0, stalls.get(), "a replaced pump must not still be receiving save callbacks");
    }

    /**
     * #58: a load whose pump cannot start gets no new checkpoint, so the outgoing one must not keep
     * receiving that solo game's save hooks.
     */
    @Test
    void theOutgoingPumpsSaveHooksAreTakenDownWithIt() {
        AtomicInteger mints = new AtomicInteger();
        AtomicInteger saves = new AtomicInteger();
        coop.save.CoopSaveCheckpoint outgoing = new coop.save.CoopSaveCheckpoint();
        outgoing.setPairTags(new coop.save.CoopSaveCheckpoint.PairTags() {
            @Override
            public boolean mintsOnSave() {
                return true;
            }

            @Override
            public void mint() {
                mints.incrementAndGet();
            }

            @Override
            public String currentTag() {
                return "";
            }

            @Override
            public void adopt(String tag, long tagClock) {
            }
        });
        outgoing.setLocalSaveListener(saves::incrementAndGet);
        coop.save.CoopSaveCheckpoint.setActive(outgoing);
        try {
            coop.save.CoopSaveCheckpoint.notifyBeforeLocalSave();
            assertEquals(1, mints.get(), "precondition: the registered checkpoint receives the hooks");

            CoopModPlugin.tearDownPreviousPump(null);

            coop.save.CoopSaveCheckpoint.notifyBeforeLocalSave();
            coop.save.CoopSaveCheckpoint.notifyLocalGameSaved(coop.save.CoopSaveCheckpoint.REASON_HOST_SAVE);
            assertEquals(1, mints.get(), "no pair tag minted by the outgoing pump into the next game");
            assertEquals(0, saves.get(), "no save reported to the outgoing pump's safety save");
        } finally {
            coop.save.CoopSaveCheckpoint.setActive(null);
        }
    }

    @Test
    void theSessionStatsClassesAreAliasedSoARenameCannotBreakExistingSaves() {
        RecordingXStream x = new RecordingXStream();

        new CoopModPlugin().configureXStream(x);

        // The tally rides the save under CoopSessionStats.PERSISTENT_KEY. Without these three, the
        // save spells the package path and moving the class makes every save carrying one unreadable.
        assertTrue(x.aliases().containsKey("coopStats"));
        assertEquals(CoopSessionStats.class, x.aliases().get("coopStats"));
        assertEquals(CoopSessionStats.PlayerStats.class, x.aliases().get("coopStatsPlayer"));
        assertEquals(CoopSessionStats.ShipLoss.class, x.aliases().get("coopStatsLoss"));
        assertEquals(coop.campaign.CoopAbyssalDespawner.class,
                x.aliases().get("coopAbyssalDespawner"));
    }

    /** Records the alias calls; {@code XStream.alias} is the only method the plugin uses. */
    private static final class RecordingXStream extends XStream {
        /**
         * Not a field initialiser: {@code XStream}'s own constructor registers ~40 built-in aliases
         * through {@link #alias}, and it does that before this subclass's initialisers run.
         */
        private java.util.Map<String, Class<?>> aliases;

        private java.util.Map<String, Class<?>> aliases() {
            if (aliases == null) {
                aliases = new java.util.HashMap<>();
            }
            return aliases;
        }

        /**
         * The no-arg XStream constructor reaches for an xmlpull parser that is not on the test
         * classpath (the game ships it, the build does not). DomDriver uses the JDK's own parser and
         * needs nothing extra; nothing here parses XML anyway.
         */
        private RecordingXStream() {
            super(new com.thoughtworks.xstream.io.xml.DomDriver());
        }

        @Override
        public void alias(String name, Class type) {
            aliases().put(name, type);
        }
    }
}
