# Community notes: Starsector co-op (research pass, 2026-11-28)

Access notes: WebFetch reached the first page of fractalsoftworks forum threads (topic=N.0) and wiki.gg pages, but deep links (msg anchors) and most other threads came back client_error. GitHub API/gh search was blocked (no linked account); raw.githubusercontent and the Bitbucket API worked.

## 1. Mods that command ALLIED ships / give orders programmatically
- CombatTweaks by garretreichenbach is a **StarMade** mod, not a Starsector one. Its README opens "A StarMade mod that adds real-time, RTS-style tactical fleet command". Its "Fleet AI Orders" (Attack/Defend/Move To/Mine/Repair/Idle via a radial menu) are StarMade fleet orders and do not apply to Starsector. https://raw.githubusercontent.com/garretreichenbach/CombatTweaks/master/README.md , https://garretreichenbach.github.io/CombatTweaks/features/fleet-orders/
- Vanilla design: in multi-fleet battles "you have no control over the behavior of your allied ships". Allied ships follow their own commander's orders and make their own deployment and retreat decisions. https://fractalsoftworks.com/2015/10/02/expanded-battles/
- Cooperative Combat shows how to take control of a ship: it installs a custom `ShipAIPlugin` (CoOpShipAI) on the chosen ship, which polls LWJGL keys and calls `ShipAPI.giveCommand()`. It uses `ship.useSystem()` for the system, and `resetDefaultAI()` hands the ship back. Ships it can take are filtered to `owner == 0`, alive, not fighter/drone/shuttle, and having an AI. Whether it excludes `isAlly()` ships is not stated, so allied-fleet ships may be selectable (unconfirmed). https://bitbucket.org/NickWWest/starsectorcoopcombat (CoOpCombat/CLAUDE.md)
- I found no Starsector mod that gives the player orders over allied-fleet ships, using `CombatTaskManagerAPI.getTaskManager(true)`, flipping `setAlly(false)`, or a custom AdmiralAIPlugin, in any source I could reach (unconfirmed / not found). Forum threads asking about "dumb friendlies" exist but could not be fetched. https://fractalsoftworks.com/forum/index.php?topic=18658.0 , https://fractalsoftworks.com/forum/index.php?topic=16063.0
- Possibly relevant mod for combat AI: gomarz/SS-armaa (custom strikecraft combat AI; no fleet orders mentioned). https://www.github.com/topics/starsector

## 2. Cooperative Combat (Nick XR) and other multiplayer attempts
- The current thread title is "[0.98a] Cooperative Multiplayer Combat v3.10 (2026-05-02)". https://fractalsoftworks.com/forum/index.php?topic=11598.0
- mod_info: id `CoOpCombat`, author "Nick XR", version 3.10.0, gameVersion "0.98a-RC7", depends on LunaLib, modPlugin `data.scripts.coopcombat.CoOpCombatModPlugin`. https://bitbucket.org/NickWWest/starsectorcoopcombat (CoOpCombat/text/mod_info.json)
- The repo has a CLAUDE.md and a .claude dir, so the author develops it with Claude Code. Last commit 2026-05-03. https://bitbucket.org/NickWWest/starsectorcoopcombat
- Combat plugin is registered via the settings.json `"plugins": {"CoOpEveryFrameCombatPlugin": "data.scripts.coopcombat.CoOpEveryFrameCombatPlugin"}`. The same file raises `maxCombatZoom` to 5.0 so both ships stay on screen. https://bitbucket.org/NickWWest/starsectorcoopcombat (CoOpCombat/data/config/settings.json)
- Up to 3 players (P2/P3 on extra keys). There are 18 bindable actions per player in LunaLib (`p2_FIRE` and so on). A player is enabled only if all 18 keys are bound. P2's default SELECT_SHIP key is Insert. https://bitbucket.org/NickWWest/starsectorcoopcombat (CLAUDE.md) , https://fractalsoftworks.com/forum/index.php?topic=11598.0
- Known limits listed by the author:
  - Weapons only fire straight ahead (`w.setCurrAngle(ship.getFacing())` every frame).
  - Omni shields are aimed by an AI at the nearest non-ally, ignore missiles, and get distracted by frigates.
  - There is no mouse targeting, only cycle-target keys.
  - The camera stays centred on P1.
  - Fighters from module ships ignore the player's target.
  - Ships with custom AIs get no special handling.
  - The author states it is not an MMO and gives no separate campaign fleets.
  https://fractalsoftworks.com/forum/index.php?topic=11598.0 , https://bitbucket.org/NickWWest/starsectorcoopcombat (CLAUDE.md / todo.txt)
- Pitfalls in its design:
  - It keeps static `_playerAiData` that must be reset on battle end. It does this through a transient CampaignEventListener added in onGameLoad, from `reportPlayerEngagement`.
  - Only one autofire toggle can execute per frame, so it queues them.
  - It persists the last ship per player in `Global.getSector().getPersistentData()` under "CoOpShipPlayer{N}", keyed by ship *name*, because "ID ... is not stable". It reassigns at t=1–2 s into combat.
  - To reach its AI it casts through `Ship.ShipAIWrapper` (an obfuscated internal class).
  https://bitbucket.org/NickWWest/starsectorcoopcombat (CLAUDE.md)
- User reports (from todo.txt):
  - Parsec + JoyToKey: the game registered no joystick input, traced to a missing `PlayerConfig#.json`.
  - Controllers work only if Joy2Key emits keyboard scancodes that LWJGL reads.
  - Requests: a P2 flux/hull HUD (added in 3.10), a fighter attack/regroup indicator, omni-shield control.
  - Stream latency makes pausing disruptive for P2.
  - Bug: Doom mines spawn at map centre (fixed in 3.10 by setting the system target to the ship's target).
  https://bitbucket.org/NickWWest/starsectorcoopcombat (CoOpCombat/todo.txt, text/CoOpCombat.changelog) ; bug post https://fractalsoftworks.com/forum/index.php?topic=11598.msg302196#msg302196 (not fetchable)
- The changelog says "Tested with Nexerelin" and that it works with mods that don't assign very-high-priority AIs, because AI pick priority conflicts matter. https://fractalsoftworks.com/forum/index.php?topic=11598.0
- A deterministic-lockstep networked multiplayer attempt was discussed. The plan: Java instrumentation for a deterministic sim, a fixed timestep, input relay/buffering at about a 100 ms sim rate, and "symmetric AI" still uninvestigated. Rollback was judged impractical without source access. Artificial input latency stayed playable above 200 ms, though manual aiming suffered while AI-aimed weapons were unaffected. Injecting menu options into the in-house UI was "the hardest part". This was on the page returned for topic=11598.15; the author and whether it is the same thread are unconfirmed. https://fractalsoftworks.com/forum/index.php?topic=11598.15
- automatopaste "Multiplayer" mod: repo not found under the guessed names (starsector-multiplayer, multiplayer, ssmp), and GitHub search was blocked (unconfirmed). automatopaste does publish other Starsector mods, e.g. https://www.github.com/automatopaste/pearson_exotronics
- AyoKeito/starsector-coop is listed on the GitHub "starsector" topic as "CO-OP multiplayer for Starsector". It is the only Starsector co-op repo in that listing. https://www.github.com/topics/starsector

## 3. Modder pitfalls relevant to multiplayer
- EveryFrameCombatPlugins are registered in the `"plugins"` section of data/config/settings.json with a unique ID, and are "added automatically to every battle". Loose scripts in data/scripts/plugins auto-register, but the wiki says you "probably won't want to go" that route. The Modding Plugins page is "last verified for 0.9" and flagged as needing an update "for version 0.98.5a". https://starsector.wiki.gg/wiki/Modding_Plugins , https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- Settings-registered combat plugins also run on the main menu / title battle, so guard with `if (engine == null) return`. Using `Global.getCombatEngine().isInCampaign()` / `isSimulation()` / `isMission()` checks to separate contexts is also advisable (my addition, unconfirmed). https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- ModPlugin picks ShipAI/AutofireAI/MissileAI "using a priority picker system that lets mods override vanilla's picks". Another mod returning a higher priority can override a co-op AI. https://starsector.wiki.gg/wiki/Modding_Plugins
- BaseModPlugin order: onNewGame -> onNewGameAfterProcGen -> onNewGameAfterEconomyLoad -> onEnabled -> onNewGameAfterTimePass -> onGameLoad. https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- Statics:
  - Avoid `static` in plugins. Statics other than primitives/strings cause leaks and save bloat.
  - A static ShipAPI keeps the whole CombatEngine alive in the campaign.
  - An old Omnifactory version leaked every loaded campaign through a never-cleared static list.
  - Log4j loggers should be static.
  https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- For shared non-primitive state use `SectorAPI.getPersistentData()` (saved) or `CombatEngineAPI.getCustomData()` (per-combat), keyed by a unique string. https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- Game logic is single-threaded, so concurrency problems only come from your own threads. This matters for a network thread: marshal onto the game thread. https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- Persistent vs transient: `Global.getSector().addScript()` is saved; `addTransientScript()` is not. Listeners for per-session things (network) should be transient and re-added in onGameLoad. https://bitbucket.org/NickWWest/starsectorcoopcombat (CLAUDE.md "Starsector Mod Patterns")
- Refit-screen ships have `getOriginalOwner() == -1`, so exclude them from any ship-selection logic. https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- I found no community page on XStream `configureXStream` aliasing, campaign EveryFrameScripts during combat, or seeded randomness / determinism (unconfirmed). General knowledge, not verified: campaign scripts don't advance while a battle runs, since the campaign is paused during combat. Vanilla uses `Misc.random`, and many impl classes take a `Random` seeded from the entity or memory. Lockstep would need every `Math.random()` / `new Random()` call path controlled, which the topic=11598.15 poster planned to do via instrumentation.
- 0.98a runs on **Java 17** ("should substantially improve performance"). That is the main mod-breaking change: old JDK8-targeted jars, reflection into internals and Janino scripts. Hotfixes came 04/02/25 and 04/18/25 (the latter a "shield AI issue"). https://fractalsoftworks.com/2025/03/27/starsector-0-98a-release

## 4. Shared fleets / cargo / ship transfer / allied fleets joining battles
- Vanilla multi-fleet battles:
  - AI battles last days, and fleets join if they are friendly to one side or hostile to the other.
  - The player joins via "Join battle".
  - Allies decide whether to fight or escape, then the player chooses.
  - The player has no control over allied ships.
  https://fractalsoftworks.com/2015/10/02/expanded-battles/
- Forum thread "Fix ally fleets letting enemy go when joining battle" discusses allied fleets disengaging or letting enemies go on join, which is relevant to MEMORY_KEY_MAKE_ALLOW_DISENGAGE-style flags. The content could not be fetched (unconfirmed). https://fractalsoftworks.com/forum/index.php?topic=17553.0
- Nexerelin's thread is at v0.11.3 "Planet Tales" for 0.97a. Its handling of allied and player-faction fleets joining battles is in its source (Histidine91/Nexerelin), not checked here (unconfirmed). https://fractalsoftworks.com/forum/index.php?topic=9175.1590 , https://github.com/Histidine91/Nexerelin/wiki/Changelog
- Cooperative Combat pattern notes:
  - Win/loss via `reportBattleOccurred(primaryWinner, battle)`: the first arg is the winning fleet; `battle.isInvolved(fleet) && primaryWinner != fleet` means that fleet lost.
  - `fleet.getFleetData().setFlagship(member)`.
  - `addShipToFleet` returns the FleetMemberAPI.
  https://bitbucket.org/NickWWest/starsectorcoopcombat (CLAUDE.md)
- I found no community write-up on moving ships between fleets programmatically or on shared cargo (unconfirmed). The usual route is `FleetDataAPI.removeFleetMember` / `addFleetMember` plus `fleet.getCargo()`. Check that the CR/repair state and the captain go with the ship.

## 5. Latest version and javadoc
- 0.98a was released 2025-03-27, with hotfixes 2025-04-02 and 2025-04-18. https://fractalsoftworks.com/2025/03/27/starsector-0-98a-release
- Latest RC seen: the AUR package is "starsector 0.98a_RC8-2" (search-result title; the page itself was bot-blocked). Cooperative Combat targets "0.98a-RC7". https://aur.archlinux.org/packages/starsector?O=0
- wiki.gg mentions "0.98.5a" as the version pages need updating for. That suggests a 0.98.5a exists or is in development, but I found no release post (unconfirmed). https://starsector.wiki.gg/wiki/Modding_Plugins
- Wikipedia cites the "Starsector 0.98a (Released) Patch Notes"; there is no newer version on its page. https://en.wikipedia.org/wiki/Starsector
- Official javadoc: https://www.fractalsoftworks.com/starfarer.api/ (e.g. https://www.fractalsoftworks.com/starfarer.api/com/fs/starfarer/api/impl/combat/GenericCombatPlugin.html ; it includes 0.98a classes like DwellerCombatStrategyForBothSidesPlugin https://www.fractalsoftworks.com/starfarer.api/com/fs/starfarer/api/impl/combat/dweller/DwellerCombatStrategyForBothSidesPlugin.html). Community doxygen mirror: https://jaghaimo.github.io/starsector-api/

## Coordinator extras
- (A) XP/loot/bounty sharing with allied fleets: I found no forum or wiki guidance; the searches returned nothing Starsector-specific (unconfirmed). Pointer, unverified: vanilla computes this in `com.fs.starfarer.api.impl.campaign.FleetEncounterContext`, so grep it for "contrib", "involvement" or "FractionOfPlayer". Bounty intel (`PersonBountyIntel`, `MilitaryResponse`/`BaseBountyIntel`) checks `battle.isPlayerInvolved()`. Check the API source rather than trusting this.
- (B) `graphics/icons/abilities/sustained_burn.png`: I could not confirm it. No vanilla data mirror was reachable (jnxyp/Starsector-Translation paths 404), and no web hit for the path. Verify with `grep sustained_burn starsector-core/data/campaign/abilities.csv` and `ls starsector-core/graphics/icons/abilities/` in the local install (unconfirmed).
- I found no reports of player mouse input fighting a mod that calls `CampaignFleetAPI.setMoveDestination` every frame on the player fleet (unconfirmed). Expectation, unverified: the campaign UI re-applies mouse-driven movement every frame while the button is held, so the two fight. Mods usually skip their override while `Mouse.isButtonDown(0)`, or use `setMoveDestinationOverride` (if present in 0.98a) or the autopilot / `setInteractionTarget` route.
