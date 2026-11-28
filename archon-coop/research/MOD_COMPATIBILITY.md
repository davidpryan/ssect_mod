# Content mods with the Archon coop stack

Research pass, 2026-11-28. Nothing here was run in-game; every claim comes from reading source, and the
ones that still need a live check are marked **(check in game)**. Sources are pinned:
starsector-coop `main` at [`18d93b9`][sc] (the archon branch's base), Cooperative Combat at
[`734daac`][cc], Nexerelin `master` at [`5d9e073`][nex].

## Short answer

Yes for **ship, weapon and library mods**, as long as both PCs have exactly the same set. starsector-coop
already enforces that at connect time. **No for Nexerelin** and for any other mod that changes who owns
NPC markets, grows NPC markets or founds new ones while the game runs. The coop mod does not copy those
changes from the host to the guest, so the next reconnect is refused and the campaign can't be resumed.
Faction mods fall in between. They should work, but anything they spawn on the guest's own game (quest
fleets, bounty targets, raids) gets deleted by the guest's NPC sweep.

| Kind of mod | Examples | Verdict |
|---|---|---|
| Libraries | LazyLib, MagicLib (combat side), GraphicsLib, LunaLib, Console Commands | Expected to work when identical on both PCs |
| Ship and weapon packs with no campaign scripts | most "ship pack" mods | Expected to work |
| Faction mods that add systems, fleets and events | Tahlan, Diable, Interstellar Imperium and similar | Should work. First connect proves the sector matches, but guest-side quests and bounties break (see 3.3) **(check in game)** |
| Campaign overhauls that move markets | **Nexerelin** | Not compatible on the current build; a prototype fix exists, untested in game (see 4 and `NEXERELIN_COMPAT.md`) |
| Mods that set `newGameSectorProcGen` or `newGameDialogPlugin` | random-sector or new-game overhauls | Conflict with coop's own entries (see 3.4) |
| Mods that put their own copies of vanilla classes on the JVM classpath | rare "engine patch" mods | Conflict with `coop-forks.jar` (see 3.4) |

The upstream issue tracker could not be read (GitHub rate-limited the fetch), and no forum or repo report
about content mods with starsector-coop turned up. Cooperative Combat's forum post says it "should work
with any mod that doesn't assign very high priority AIs" and was "Tested with nexerlin, lots of ships &
factions" ([forum][ccforum]).

## 1. What must match on both PCs

starsector-coop sends a manifest during the handshake, and the host **refuses the guest on any
difference** ([CoopNetPump:5961][pump]). The guest then stops retrying, because only a relaunch can fix
it. The manifest ([CoopHandshakeManifest][manifest], [CoopHandshakeDiff][diff]) holds:

- The game version, coop build version, git commit and `coop-forks.jar` stamp.
- Every enabled mod's **id, name, version, gameVersion, folder path and jar list**. A mod enabled on
  only one side counts as a difference.
- A SHA-256 of each mod's **`mod_info.json`**.

Practical consequences:

- **Folder names must match.** `mods/Nexerelin` and `mods/Nexerelin-0.12.3` are a mismatch
  ([diff:71][diff71]). Unzip into identical folder names.
- **Hand edits to `mod_info.json` count.** Bumping `gameVersion` so an older mod loads on a newer game
  RC is a common trick. Both players then have to make byte-identical edits (line endings are
  normalised).
- **Cooperative Combat and LunaLib must be installed and enabled on the guest too**, even though only
  the host's copy does anything in a Parsec battle.
- **Game version is an exact pin.** This branch is built on `main`, which pins 0.98a-RC8. Upstream
  v0.2.1 moved to 0.98.5a-RC5, and the open community PR [#7][pr7] moves to 0.98.5a-RC9. Current mod
  releases already target 0.98.5a (Nexerelin 0.12.3 declares `0.98.5a-RC8`, MagicLib master
  `0.98.5a-RC4`). On the 0.98a-RC8 base, both players would have to find the older 0.98a builds of
  every content mod.

What the handshake **does not** check:

- **Jar contents.** Every jar's checksum is the literal `UNAVAILABLE:script-sandbox` on both sides
  ([manifest:133][manifest133]), so two different jars behind the same `mod_info.json` pass. A
  partial download or a hotfix that didn't bump the version gets through.
- **Data files.** `ship_data.csv`, `.variant`, `rules.csv`, faction files and `settings.json` edits are
  not hashed.
- **Mod settings.** LunaLib settings, Nexerelin's config, MagicLib's settings and anything else kept
  per install are not compared. Settings that change the campaign (difficulty, spawn rates, growth)
  have to be matched by hand.
- **New-game choices made inside a mod's own setup dialog** (Nexerelin's random sector, start options,
  faction list). The sector fingerprint (below) catches the ones that change the map, but not the rest.

The second line of defence is the **seed lock and sector fingerprint**, re-checked at every session
start ([runtime limitations, Seed lock][seed]). It covers each permanent system id plus each visible
market's id, size, faction and rounded hyperspace position. A faction mod that places its systems with
unseeded randomness would be refused at first connect. That's safe, but the only fix is to drop the mod.

## 2. How synced data behaves with modded content

The coop mod moves almost everything by **string id**, resolved against the receiver's own spec store.
That works for modded content because the handshake guarantees identical ids.

- **Ships.** Mirrors are built from a *stock* variant id plus d-mod and s-mod ids and the captain's
  skills ([CoopFleetSnapshot.Member][member], [streamableVariantId][svid]). The receiver checks that an
  id exists before using it. A ship it can't resolve is skipped with a warning
  ([CoopFleetMirror.createMember][createMember]) rather than becoming the engine's placeholder
  "Nebula".
- **Storage and market ships** carry the full refit: weapons, wings, groups, hullmods, perma-mods,
  modules ([CoopShipDetail][shipdetail]). An unresolvable weapon slot is dropped with a warning.
- **Things that do not travel with a ship**, modded or not:
  - Variant tags and custom data.
  - Data a mod keeps about a ship in sector persistent data. Per-ship upgrade or mastery systems in the
    Exotica style are the usual case (that's the pattern, not a checked mod).
  - Permanent hullmods that are neither d-mods nor s-mods. The capture assumes vanilla's rule that
    perma-mods are always one or the other ([CoopShipMods][shipmods]).

  Those ships arrive without their bonuses on the other PC, and without them in the host's battle.
- **Cargo and special items** move as id plus data string ([CoopWreckCodec:521][wreck]). Fine with
  identical mods.
- **Factions.** The player faction's standings are copied host to guest every few seconds
  ([CoopCampaignReplicator:868][rep]). NPC-to-NPC relations are copied too: the host diffs every
  faction pair on each economy tick and sends the changes as `FACTION_REL_DELTA`
  (`CoopCampaignReplicator.captureFactionRelationChanges`). That diff starts silently each session, so
  a change made while the guest was away is not resent. A diplomacy mod that also runs on the guest
  still fights that copy between ticks.
- **Markets.** Stock is shared. Ownership, size and existence of NPC markets are **not** replicated.
  The only market lifecycle changes the coop mod copies are player colonies founded or abandoned
  ([CoopColonySync][colsync]) and decivilization ([CoopWorldDelta][wdelta]). Its own docs say any
  feature that changes market size, owner or existence must replicate it, "or the next reconnect
  hard-rejects with no heal path" ([runtime limitations][mut]).

## 3. Campaign plugins and scripts

### 3.1 The guest runs every mod script, and coop removes only some of them

On the guest, `CoopNpcFleetSuppressor` removes sector scripts **by simple class name**: a fixed list of
vanilla names, plus anything ending in `FleetManager`, `RouteManager` or `BountyManager`
([suppressor:62-414][supp]). Every other script a mod adds keeps running on the guest, against the
guest's copy of the world.

### 3.2 The guest deletes any fleet that isn't a mirror

Every 250 ms the guest removes every fleet that is not its own fleet, a station or a coop mirror
([shouldRemoveFleet][supp399]). This is what keeps the NPC population host-owned. Its side effects:

- **Any mod quest that spawns a fleet on the guest's game can't be finished by the guest.** That covers
  MagicLib bounties, faction mod missions and scripted encounters: the target is deleted within a
  quarter second. The same quest taken by the **host** works, and the guest sees the fleet as a mirror.
- **Stations survive the sweep.** A guest-side mod script that builds a station (a base, an outpost)
  leaves a guest-only object in the world.
- Other entities a mod creates at runtime (custom terrain, derelicts, objects) are not swept or
  replicated. They exist on whichever PC made them. The coop docs already list custom terrain, wreck
  and light plugins as out of scope.

### 3.3 Faction mods

Expect them to work, with these limits:

- Their gen-time systems have to be seeded. The fingerprint proves that at first connect.
- Their raid and patrol managers are mostly removed on the guest by the name suffixes above, and the
  host's fleets are mirrored.
- Their quests and bounties behave as in 3.2.
- Their monthly or event scripts run on both PCs with different results (intel posts, market
  conditions). Anything that changes a market's owner or size is a reconnect breaker (2, Markets).

### 3.4 Plugin and classpath collisions

- coop registers `newGameSectorProcGen` and `newGameDialogPlugin` in `data/config/settings.json`.
  Another mod that sets either key overrides one of them. If the other mod wins, coop's seed pinning is
  gone and the sector won't match. The archon branch also adds three combat plugins under unique
  keys; those are fine.
- `coop-forks.jar` sits first on the `-classpath` and replaces 21 vanilla classes (`Misc`,
  `RouteManager`, several fleet managers, slipstream and hyperspace terrain and others, listed in
  `forks/`). A mod that ships its own copies of the same classes the same way conflicts. Whichever jar
  is first wins. Mods that *subclass* those classes (like `NexRouteManager`) are fine if they call
  `super`.

## 4. Nexerelin: not compatible today

Checked against Nexerelin source. Five independent problems, any one of which breaks a long campaign:

1. **Invasions change market owners only on the host.**
   [`SectorManager.transferMarket`][nextransfer] calls `market.setFactionId`, and the coop mod doesn't
   replicate it. The guest keeps the old owner, so docking, patrol hostility and commission markets
   disagree. The next session start fails the fingerprint (`COOP-SEED`), and the coop docs say there is
   no repair.
2. **NPC colony growth and expansion change market size and create markets.** `ColonyManager`
   upsizes NPC markets when `allowNPCColonyGrowth` is on ([ColonyManager:225-246][nexgrow]). Colony
   expeditions found new markets ([ColonyExpeditionIntel:380-443][nexcolony]). Both trip the
   fingerprint for the same reason.
3. **Nexerelin swaps in its own versions of the vanilla managers coop removes on the guest.** It
   installs `Nex_PirateBaseManager`, `Nex_LuddicPathBaseManager`, `NexHostileActivityManager` and
   `Nex_PunitiveExpeditionManager` ([ExerelinModPlugin:170-187][nexreplace]). The suppressor matches
   the exact vanilla names, and none of these end in a removed suffix, so all four keep running on the
   guest. The result is guest-only pirate and Pather bases (stations survive the sweep), a guest
   colony-crisis meter, and guest punitive-expedition intel.
4. **Its diplomacy, alliance, covert ops and colony scripts run on both PCs.** That's
   `DiplomacyManager`, `AllianceManager`, `CovertOpsManager`, `ColonyManager`, `RevengeanceManager`
   and more ([ExerelinModPlugin:274-299][nexscripts]). Wars and alliances between NPC factions diverge
   within days. The host's relations are copied over the guest's on each economy tick
   (`FACTION_REL_DELTA`), but the guest's own sims keep changing them in between, and alliances and
   agent actions are not copied at all.
5. **Its fleet dialog ignores the flag coop uses to keep mirrors out of battles.** Nexerelin picks its
   own fleet dialog for every fleet encounter ([ExerelinCampaignPlugin:146-148][nexpick]) with modified
   pull-in always on ([NexFIDPI:38][nexmod]). Its `shouldPullInFleet` returns *true* for any fleet with
   no current assignment **before** it checks `FLEET_IGNORES_OTHER_FLEETS`
   ([NexFIDPI:390-446][nexpull]). Coop mirrors are created with no assignments and rely on that flag as
   their only pull-in shield ([CoopFleetMirror:475][stamp]).
   - NPC mirrors would likely be dragged into the guest's battles.
   - The partner's mirror would be dragged into the host's battles even with the ally toggle off.
   - The host has a per-frame eject for the partner's mirror. NPC mirrors on the guest have none.

   **(check in game)**

One thing that checked out fine: Nexerelin's `NexRouteManager` replaces vanilla's `RouteManager` but
calls `super.shouldSpawn` / `super.shouldDespawn` ([NexRouteManager.kt:225-238][nexroute]), which is
where all four coop fork edits live. The coop presence hooks keep working. Nexerelin's own seed parse
(`NexUtils.getStartingSeed`) also accepts the launcher's `MN-<digits>` seeds.

Making Nexerelin work needs host-to-guest replication of market owner, size and creation,
suppression of Nexerelin's sim scripts on the guest, and a mirror guard against Nexerelin's pull-in.
A prototype of all three now exists behind the host policy `coop.nexerelinCompat`: see
`NEXERELIN_COMPAT.md` next to this file and `features/nexerelin-compat/`.

*Corrected 2026-11-28: an earlier version of this report said NPC-to-NPC relations are not copied.
They are, through `FACTION_REL_DELTA`.*

## 5. Parsec battles (Cooperative Combat)

The battle runs only on the host, so **only the host's mods and mod settings are in play**. The guest's
game is paused behind the stream. Specifics:

- Any modded ship works if it's on the player's side, not a fighter, drone or shuttle, and alive
  ([CC filter][ccfilter]). Cooperative Combat's own limits apply to every ship: weapons aim straight
  ahead, and an AI aims the shield. Ships that depend on turret aim or omni shields are harder to fly.
- **Mods that swap a ship's AI mid-battle** are the known conflict. Cooperative Combat casts the inner
  AI of any wrapped ship AI straight to its own class, with no type check ([CC:112-123][ccast]). If
  another mod calls `setShipAI` on the ship the partner flies, that throws every frame. It's caught,
  so the result is a combat error banner and lost control of that ship, not a crash. This matches the
  forum's "very high priority AIs" warning.
- **The partner's ships in the host's battle are rebuilt from the mirror** (2, Ships). They fly their
  *stock* variant with the partner's d-mods, s-mods and officers, not the partner's own refit. Modded
  per-ship bonuses kept outside the variant are missing. This isn't specific to modded ships, but the
  difference shows more with heavily refitted modded ships **(check in game)**.
- MagicLib and GraphicsLib combat plugins run on the host as in solo play. GraphicsLib costs host GPU
  time, which matters while it's also encoding the Parsec stream.

PR [#7][pr7] adds an alternative, two-PC battles through a separate mod, "The Wingman Project". There
the battle runs on both machines, so combat mods would matter on both sides too. How it syncs, and how
it copes with modded ship scripts, wasn't checked.

## 6. Recommended mitigations

For players, now:

1. Pick the game RC the coop build pins, then the content-mod builds for that RC. Install from the same
   archives into the same folder names, and don't hand-edit `mod_info.json` unless both do it
   identically.
2. Start with libraries plus ship and weapon packs. Add one faction mod at a time, and check that the
   first connect passes the fingerprint.
3. Leave Nexerelin out.
4. Take mod quests and bounties on the host only.
5. Match LunaLib and other mod settings by hand. Copying the host's `saves/common` LunaSettings files
   to the guest is the simple way **(check the exact files in game)**.

For the code (suggested to the integration thread; no edits made here):

1. **Content fingerprint in the handshake.** Hash sorted id lists from `getAllShipHullSpecs`,
   `getAllVariantIds`, `getAllWeaponSpecs`, `getAllHullModSpecs`, `getAllFighterWingSpecs`,
   `getAllCommoditySpecs`, `getAllSpecialItemSpecs`, `getAllIndustrySpecs` and `getAllFactionSpecs`
   (all on SettingsAPI in 0.98a, [SettingsAPI][settingsapi]). Add one or two stats per hull (OP,
   hitpoints) so a changed jar or CSV shows up even when `mod_info.json` doesn't. No file I/O, so it's
   sandbox-safe.
2. **Suppress by class hierarchy, not simple name.** Walk `getClass().getSuperclass()` in
   `isSpawnerScriptName` so `Nex_PirateBaseManager extends PirateBaseManager` and similar subclasses
   are caught. Apply the memory-handle policy by the matched superclass name.
3. **A known-incompatible list in the handshake.** Refuse with a clear `COOP-MODS` line when
   `nexerelin` is enabled, unless a developer flag is set. That beats a campaign that dies at its first
   reconnect after an invasion.
4. **Log sweep removals the first time per fleet**, with fleet name, faction and memory keys. A guest
   whose mod quest vanished then has something in the log to search for.
5. **A mirror pull-in guard that doesn't depend on vanilla's dialog.** For example, an
   `EveryFrameScript` on both roles that ejects any NPC mirror from a battle it didn't join through
   coop. That also covers future dialog-replacing mods.
6. **Rebase the archon branch onto the 0.98.5a line** (upstream v0.2.1 or PR #7's RC9 port) before any
   content-mod testing. That's where current mod releases are.

[sc]: https://github.com/AyoKeito/starsector-coop/tree/18d93b95cb21715f7a8b95d700a84c44be39d711
[cc]: https://bitbucket.org/NickWWest/starsectorcoopcombat/src/734daac3894868da1dc30c8692be83df645cd84c/
[nex]: https://github.com/Histidine91/Nexerelin/tree/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7
[ccforum]: https://fractalsoftworks.com/forum/index.php?topic=11598.0
[pr7]: https://github.com/AyoKeito/starsector-coop/pull/7
[pump]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/net/CoopNetPump.java#L5949-L5980
[manifest]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/handshake/CoopHandshakeManifest.java
[manifest133]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/handshake/CoopHandshakeManifest.java#L124-L144
[diff]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/handshake/CoopHandshakeDiff.java
[diff71]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/handshake/CoopHandshakeDiff.java#L66-L73
[seed]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/docs/starsector-runtime-limitations.md#seed-lock-and-sector-fingerprint
[mut]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/docs/starsector-runtime-limitations.md?plain=1#L72
[member]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/fleet/CoopFleetSnapshot.java#L95-L132
[svid]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/fleet/CoopFleetSnapshotFactory.java#L532-L585
[createMember]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/fleet/CoopFleetMirror.java#L1694-L1780
[shipdetail]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/campaign/CoopShipDetail.java#L76-L93
[shipmods]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/fleet/CoopShipMods.java
[wreck]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/campaign/CoopWreckCodec.java#L521
[rep]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/campaign/CoopCampaignReplicator.java#L855-L880
[colsync]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/colony/CoopColonySync.java
[wdelta]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/campaign/CoopWorldDelta.java#L85-L171
[supp]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/fleet/CoopNpcFleetSuppressor.java#L62-L414
[supp399]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/fleet/CoopNpcFleetSuppressor.java#L346-L402
[stamp]: https://github.com/AyoKeito/starsector-coop/blob/18d93b95cb21715f7a8b95d700a84c44be39d711/src/main/java/coop/fleet/CoopFleetMirror.java#L469-L481
[nextransfer]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/campaign/SectorManager.java#L1066-L1108
[nexgrow]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/campaign/ColonyManager.java#L225-L246
[nexcolony]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/campaign/intel/colony/ColonyExpeditionIntel.java#L380-L443
[nexreplace]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/plugins/ExerelinModPlugin.java#L164-L187
[nexscripts]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/plugins/ExerelinModPlugin.java#L274-L299
[nexpick]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/plugins/ExerelinCampaignPlugin.java#L145-L155
[nexmod]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/campaign/battle/NexFleetInteractionDialogPluginImpl.java#L38
[nexpull]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/campaign/battle/NexFleetInteractionDialogPluginImpl.java#L365-L446
[nexroute]: https://github.com/Histidine91/Nexerelin/blob/5d9e0734afaf1a06794f1b7ccf9727d5e0ce4bc7/jars/sources/ExerelinCore/exerelin/campaign/fleets/NexRouteManager.kt#L225-L238
[ccfilter]: https://bitbucket.org/NickWWest/starsectorcoopcombat/src/734daac3894868da1dc30c8692be83df645cd84c/CoOpCombat/src/data/scripts/coopcombat/CoOpEveryFrameCombatPlugin.java#lines-184-192
[ccast]: https://bitbucket.org/NickWWest/starsectorcoopcombat/src/734daac3894868da1dc30c8692be83df645cd84c/CoOpCombat/src/data/scripts/coopcombat/CoOpEveryFrameCombatPlugin.java#lines-112-123
[settingsapi]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/SettingsAPI.java#L278-L546
