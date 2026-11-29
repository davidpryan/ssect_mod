# Nexerelin with the Archon coop build

2026-11-28, updated for **Starsector 0.98.5a-RC9**. Read against starsector-coop branch `archon/rc9`
(`45557e0`, in github.com/whryan/ssect_mod) and Nexerelin's source (`v0.12.3`, `5d9e073`, the newest
release, 22 Nov 2026). The code compiles and passes its tests outside the game, against the
0.98.5a-RC8 API source. **Nothing here has been run in a live game.**

## Short answer

- **Bundling Nexerelin into the coop mod** is legally possible but not worth doing. A supported,
  separately installed Nexerelin is the better route (section 1).
- **Making the two work together** is feasible, and a first version is built: a host option,
  *Nexerelin support* (`coop.nexerelinCompat`; on by default through Archon mode since 2026-11-28). With it on, the host runs Nexerelin's
  war and the guest sees the results that a reconnect checks: market owners, market sizes and new NPC
  colonies. A market the guest invades for the player is kept. (Sections 2 and 3.)
- **Which Nexerelin:** use **0.12.3**, the release for Starsector 0.98.5a. It declares 0.98.5a-RC8;
  RC9 is a hotfix of the same release. Every class name and method the support relies on is the same
  as in 0.12.2d (section 2a).
- **Left to do:** one or two evenings of two-PC testing (six checks below), then fixes. Some
  Nexerelin features stay host-only in this version (section 4).
- **Two-player audit (2026-11-29, section 8):** every Nexerelin system checked for what breaks
  with two players. Six fixes on the branch after PR #42: the commission, host-only actions on the
  guest, new-game settings, difficulty and milestone story points.

## 1. Bundling Nexerelin

**Licence.** Nexerelin's README says its code is MIT except where marked, its art is CC0 except
where marked, and Prism Freeport (code and art from Scy Nation) is CC BY-NC-SA 4.0. The repo also
ships a GPL v2 text that no file I searched points to, and several icon folders carry their own
`licenses.txt` (not read). The coop mod is CC BY-NC 4.0. Shipping Nexerelin unchanged next to coop,
as a separate mod folder in one download, would be allowed with its notices kept. Modifying and
merging it into coop's jar would make the result share-alike for the Prism Freeport parts.

**Why not anyway:**

- It pins a Nexerelin version to a coop version. Nexerelin updates often (four releases since
  0.12.2), and a bundled copy goes stale or forces a coop release for each one.
- It drags in LazyLib and MagicLib, which also have to match on both PCs.
- Not everyone wants a 4X campaign; bundling makes it the default for every coop player.
- Community practice for large mods is to ask the author (Histidine) before redistributing.

**What to do instead:** treat it as a supported optional mod. The handshake already refuses a
different Nexerelin version on the two PCs. The option warns the host once a session if Nexerelin
is on and support is off.

## 2. What made Nexerelin incompatible, and the fix for each

| Problem (from `MOD_COMPATIBILITY.md` section 4) | Fix in the prototype |
| --- | --- |
| Invasions, rebellions and diplomacy move market owners on the host only. The next reconnect fails the sector fingerprint | The host polls every fingerprinted market every 5 s and sends owner changes (`WORLD_DELTA(MARKET_OWNER)`). The guest applies them through Nexerelin's own `SectorManager.transferMarket`, quietly and as a hand-over, so conquest side effects (rebellion roll, credits lost) run once, on the host |
| NPC market growth changes sizes; colony expeditions create markets | `MARKET_SIZE` and `MARKET_CREATED`, host-only. A new colony arrives as the same record a player colony uses and is built the same way, then given to its NPC owner |
| Nexerelin's renamed copies of vanilla managers escape the guest's script remover | The remover follows each script's class ancestry, so `Nex_PirateBaseManager` and the other three are removed under the vanilla names |
| Nexerelin's diplomacy, alliance, covert ops, colony, vengeance, special forces, rebellion, vassal and strategic AI scripts run on the guest too | The guest removes them (11 classes), plus their listeners where they are world sims. The guest keeps `SectorManager`'s prisoner loot and `ColonyManager`'s market screens |
| Nexerelin's battle dialog pulls mirrors in, past coop's shield | A guard puts any mirror back out of the local battle unless it is the fleet you engaged or a partner fleet that was invited (Fight Alongside) |
| (new) A guest's own invasion has to reach the host | The guest reports owner changes too. The host keeps one when the new owner is the player's faction or commission, sends its own size back, and answers any other guest change with the owner it holds |
| (new) Changes during a dropped connection are lost | On a resume the host resends every market's owner and size |

### 2a. Re-check for RC9 and Nexerelin 0.12.3

- **Nexerelin 0.12.2d to 0.12.3:** 77 source files changed. The eleven classes the guest removes,
  `SectorManager.transferMarket` and the battle dialog's pull-in rule are unchanged. The one new
  manager, `DummyFactionHostilityManager`, is created but never added to the sector, so nothing
  runs. New-game and world-generation changes are fixed edits with no new randomness, so seeded
  worlds still match.
- **Game API 0.98a to 0.98.5a:** the whole `archon/rc9` tree compiles against the community copy of
  the 0.98.5a-RC8 API source. Of the calls this support makes, only
  `CoreImmigrationPluginImpl.getWeightForMarketSizeStatic` changed: it multiplies by a Survival-mode
  setting. Co-op refuses Survival campaigns, so it reads the same on both machines.
- **One gap fixed** (it was in the 0.12.2d version too): Nexerelin's mining fleet manager,
  `MiningFleetManagerV2`, extends vanilla's `DisposableFleetManager`. Neither name matched the
  guest's removal list, so it kept spawning mining fleets on the guest for the sweep to delete. The
  guest now matches a parent class by the same name rule as the class itself. Commit `42ddc35` on
  `archon/rc9-nexerelin`, in `archon-coop/features/nexerelin-rc9/`.
- **Tests:** the full suite compiled against 0.98.5a: 4,513 tests, 4,489 pass. The 21 that fail are
  the same XStream and debug-bridge tests that fail in this container on the untouched original. The
  new test fails when the fix is reverted.

NPC-to-NPC relations were already copied (`FACTION_REL_DELTA`); my first report said they were not,
and is now corrected.

## 3. How it is built

- One host option, `coop.nexerelinCompat`, default off. With it off nothing new runs.
- No new message types: three new kinds on the existing `WORLD_DELTA` channel, so acks, resend and
  dedup come for free.
- Nothing links against Nexerelin. The one call into it (`transferMarket`) is looked up by name and
  falls back to a plain hand-over if it is missing or has changed.
- Package `coop.compat.nex`, 7 classes. Small edits to the guest script remover, the campaign
  replicator, the network pump, `CoopWorldDelta` and the options files.
- Merged into the main Archon branch (`archon/shared-treasury-coopcombat`) as `30675cb`, so it is in
  `starsector-coop-archon.bundle`. The original commit `92cb6da` is still in
  `archon-coop/features/nexerelin-compat/` (bundle and patch).

**Tests run for the first version (in the cloud, outside Gradle, against the public 0.98a API source):**

- The whole mod and test tree compile.
- 44 new tests, all pass.
- Each rule has a mutation twin: break the line and a test fails (7 of 7).
- The whole suite (launcher excluded): 4,448 tests, 4,424 pass. The 21 that fail, fail identically on
  untouched `01b177f` in this container. They are XStream save tests and debug-bridge commands, not
  this change.
- Not built with Gradle against the game and not run in game. Report it as "unit-tested against
  stubs, not built against the game".

## 4. What it does not cover yet

- **Nexerelin's intel stays on the host.** The guest sees the map change but gets no "market
  captured" or invasion intel.
- **Not copied:** alliances, NPC agent actions, and industries an NPC builds after founding a colony.
- **Hidden markets are not copied:** Nexerelin's faction respawn bases and the player outpost. They
  are not in the fingerprint, so they don't break reconnects, but the guest doesn't have them.
- **The guest's own agents** (covert ops) keep only the actions that work for one player: travel,
  raising or lowering relations (forwarded to the host), procuring ships and equipment, finding a
  pirate base and recruiting. The five that act on a market the host owns are greyed on the guest
  (section 8).
- **Play the campaign only together.** A host that plays alone moves markets the guest's save lacks,
  and the next reconnect is refused.
- **Nexerelin settings must match.** The handshake checks the version, not `exerelin_config.json` or
  LunaLib values. New-game settings are now compared at connect (section 8), config files are not.
- A rebellion created on the guest by its own capture runs until the next session; anything it does
  to ownership is undone by the host.

## 5. Live checks

These are rows 21 to 25 in `INSTALL_AND_TEST.md` and 19 to 24 in the repo's `docs/ARCHON_TRACK.md`:

- the guest's Nexerelin pass log line;
- a host invasion reaching the guest, then a save, quit and reconnect that is accepted;
- a guest invasion kept by the host, with matching sizes;
- a guest battle with a second NPC fleet nearby: one enemy fleet;
- the warning with the option off.

## 6. Effort

Estimates are for Claude doing the work in a project thread, calibrated on this project's own pace:
the two-player audit in section 8 (every system read, seven fixes, tests and docs) took one thread
about 45 minutes. Usage is a rough multiple of that thread's. Live checks need two people at the
game, so they are your time, not a thread's.

| Stage | What | Estimate |
| --- | --- | --- |
| Done | Prototype, tests, docs, bundle; merged into the Archon branch; port to 0.98.5a-RC9 and Nexerelin 0.12.3 (section 2a) | |
| Done | Two-player audit and seven fixes (section 8) | one thread, about 45 minutes |
| Being built | Every Nexerelin action for both players: the guest's choice is carried out once on the host's game (fleet requests, task groups, alliances, colony deals, autonomy, stabilization, donating an admin, agents, commission) | one thread, about 2 to 4 hours; about 3 to 5 times the audit's usage |
| Next | Live checks on two computers (ARCHON_TRACK NX1 onward), then fixes for what they turn up | your play session; then about 30 to 60 minutes of a thread per batch of reports |
| Optional | Mirror Nexerelin's market-transfer and invasion intel to the guest | about 1 to 2 hours of a thread |
| Optional | Hidden markets (respawn bases, outposts) and NPC-built industries | about 2 to 3 hours of a thread |

## 7. Choices for you

Two questions are yours to decide. Both are on cards in the thread.

1. **How Nexerelin ships.** As a supported, separately installed mod (recommended), required for
   every Archon campaign, or bundled into the download.
2. **The guest's role in Nexerelin's war.** The host runs it and the guest's own invasions count.
   On 2026-11-29 william chose that both players can do every Nexerelin action, with the guest's
   choice carried out once on the host's game (being built, section 6).

## 8. Two-player audit (2026-11-29)

Read against Nexerelin 0.12.3 source and the starsector-coop tree after PR #42 (PRs #33 to #42).
For each system: what runs where with two players, and what that does to the shared rules (wallet,
experience and story points, missions, colonies, factions; the commission is the host's). Fixes
are on the branch after #42; compiled and unit-tested against the RC9 game jars, not run in a game.

### Fixed in this pass

| # | Problem | Fix |
| --- | --- | --- |
| 1 | **Commission rows clash.** Nexerelin ships `cmsn_askForCommissionOpt` and `cmsn_resignCommissionOpt` under the vanilla ids with its own checks (`Nex_Commission`). Co-op replaced those rows to hide them on the guest, and co-op loads after Nexerelin, so the host lost Nexerelin's commission checks | The replacement rows are gone. One new guest-only row (`coopGuestNoCommissionOpts`) removes the two options instead, so whichever version loaded runs unchanged on the host |
| 2 | **A Nexerelin faction start commissions the guest.** `NexUtilsFaction.grantCommission` runs during sector setup on both computers. The guest would pay a second salary into the shared wallet and settle its own commission bounties | `CoopGuestCommissionGuard` ends any commission running on the guest within 2 s: listener, script and intel gone, no reputation undo, `$fcm_faction` put back to the host's value, one feed line |
| 3 | **Guest actions that need the host's sims.** Fleet requests, player task groups, alliances, market transfers, buy or cede a colony, autonomy, stabilization packages and donating an administrator either call a manager the guest does not run, or make a change the host refuses or nobody mirrors. Each cost shared credits and did nothing, or did something on one screen | `CoopNexHostOnlyOptions` greys out those 17 options on the guest with the tooltip "Co-op: only the host can do this..." |
| 4 | **Different new-game settings.** Nexerelin remembers each computer's last new-game settings, so two players' first co-op game usually starts from different ones (random sector, system count, factions, start faction). The reconnect is refused with two fingerprint hashes | `CoopNexSetupRecord` records the settings at new game; the host sends them on `SEED_LOCK_REQUEST`; a fingerprint reject now names the settings that differ. Hard mode, stipend, respawns and quest skips (which no fingerprint sees) are warned about on connect |
| 5 | **Easy mode.** Co-op forces Normal on the vanilla start path. Nexerelin's new-game screens replace that path, and its easy-mode box sets the difficulty directly | The new-game dialog pins Normal every frame and after every option |
| 6 | **Milestone story points twice.** `MilestoneTracker` is an intel that listens to battles. The host's copy heard the guest's battle through the partner-battle credit, and the guest's own copy awarded the same milestone, with story points shared | The tracker is excluded from the partner-battle credit |
| 7 | **Guest agent actions on the host's markets.** Destabilize, sabotage, destroy commodities, instigate rebellion and infiltrate cell change the stability, industries, stock or Pather cell of an NPC market that only the host's game owns. On the guest they cost shared credits and changed only the guest's copy | `CoopNexHostOnlyOptions` also greys those five in Nexerelin's agent orders dialog, with "Co-op: this agent action would change only your game...". Travel, relations, procurement, finding a pirate base and recruiting stay open |

### System by system

| System | With two players | Verdict |
| --- | --- | --- |
| NPC invasions, raids, colony expeditions, respawns | Host only (guest removes the sims); results reach the guest as market owners, sizes and new colonies | works, no intel on the guest |
| Diplomacy, war weariness, strategic AI, vassals | Host only; relations reach the guest through `FACTION_REL_DELTA` | works, no intel on the guest; Nexerelin's war weariness and vengeance fleets hear only the host's own battles |
| Alliances | Host only; the guest's alliance options are now greyed | works for the host; no alliance intel on the guest |
| Player invasions (ground battles) | Each player's own ground battle runs on their own game; a capture for the player or commission faction is kept by the host | works; the guest cannot join the host's NPC ground battles; a guest capture for any other faction is undone |
| Market transfer, buy or cede colony, autonomy | Host only (guest options greyed) | works for the host |
| Rebellions | Host only; a rebellion a guest capture starts runs until the next session | as before |
| Starting options | Each computer runs its own new game from its own remembered settings | now named on a mismatch (fix 4); difficulty forced (fix 5); a faction start's commission ends on the guest (fix 2); an own-faction start must be picked on both, or the homeworld differs |
| Agents (covert ops) | Guest can hire agents; relation results are forwarded to the host; destabilize, sabotage, destroy commodities, instigate rebellion and infiltrate cell would change only the guest's game, so they are greyed on the guest (fix 7) | works for travel, relations, procurement, pirate bases and recruiting; the five market actions are host only (open decision, see below) |
| Prisoners | Per player; ransoms and sales go to the shared wallet once | works |
| Insurance | Per player, for their own losses | works |
| Mining | Per player; Nexerelin's mining fleets are removed on the guest | works |
| Mercenaries, fleet requests | Mercenary hire is per player; fleet requests are host only now | works |
| Player outposts, respawn bases | Hidden markets, not fingerprinted, not copied | limitation (as before) |
| Prism Freeport | An ordinary market in the fingerprint; its stock is per game | works; only owner and size are shared |
| Nexerelin faction bounties | Guest's bounty manager removed; the host's `FactionBountyIntel` pays for the partner's kills through the partner-battle credit | works |
| Commission bounties and salary | Host's commission only; pays for the partner's kills | works |
| Conquest missions | Each player gets their own; a guest's for a faction other than the commission's cannot complete, because the host refuses that capture | limitation |
| Milestones | Per player; the host no longer counts the guest's battles (fix 6), but each player can still earn the same milestone once | small limitation, story points for a milestone can be paid twice over a campaign |
| Stipend | Nexerelin pays it on each game; with the shared wallet it is paid twice | small limitation |
| Colony manager | Its tick is removed on the guest; storage rebate and hard mode income multiplier for new colonies are host only | minor |
| Nexerelin config files and LunaLib values | Not compared | must match by hand |

### Open decision

**Guest agents.** Relation changes from a guest's agent reach the host, but destabilize, sabotage,
destroy commodities, instigate rebellion and infiltrate cell would change only the guest's game.
Built for now (the recommended option, easy to undo): the guest keeps agents and the actions that
work for one player, and those five are greyed in the agent orders dialog with a co-op tooltip. william's
answer (2026-11-29): both players can do every action, and either may decide, so the five (and the
options in fix 3) are being forwarded to the host's game instead (section 6).

### Check first in a live game

1. Both start a new co-op game with Nexerelin's own screens and their own remembered settings,
   then connect. If refused, the reason should name the Nexerelin settings that differ.
2. Pick the same faction start on both. The guest's feed should say its own commission was ended,
   and only the host's intel screen should have a commission.
3. On the guest, talk to a faction official and open Nexerelin's alliance and fleet request options:
   no commission options, and the Nexerelin ones greyed with the co-op tooltip.
4. On the host, the same official should show Nexerelin's commission conversation, with its
   requirements check.
5. Let a Nexerelin invasion take a market, save, quit and reconnect (check 22 above).
6. Guest wins its first battle: shared story points rise once.
7. On the guest, order a new action for a hired agent at an NPC market: sabotage and the other
   market actions are greyed; travel and raise relations still work.

