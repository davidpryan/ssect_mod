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
- **The guest's own agents** (covert ops) act on the guest only, and the host's relation copy
  overwrites their effect. Run agent missions from the host.
- **Play the campaign only together.** A host that plays alone moves markets the guest's save lacks,
  and the next reconnect is refused.
- **Nexerelin settings must match.** The handshake checks the version, not `exerelin_config.json` or
  LunaLib values. The content-fingerprint work in the build thread may close this.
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

Rough guesses, with no game run yet to calibrate them:

| Stage | What | Size |
| --- | --- | --- |
| Done | Prototype, tests, docs, bundle | this thread |
| Done | Merged into the Archon branch; full suite in the build thread: 4,754 pass, 6 Linux-only failures as before | |
| Next | Gradle build on the Mac, the five live checks, fixes they turn up | 1 to 2 weeks of evenings |
| Optional | Mirror Nexerelin's market-transfer and invasion intel to the guest | about 1 week |
| Optional | Hidden markets (respawn bases, outposts) and NPC-built industries | 2 to 3 weeks |
| Optional | Guest agents and alliances forwarded to the host | 2 to 3 weeks |
| Done | Port to 0.98.5a-RC9 and Nexerelin 0.12.3 (section 2a) | |

## 7. Choices for you

Two questions are yours to decide. Both are on cards in the thread.

1. **How Nexerelin ships.** As a supported, separately installed mod (recommended), required for
   every Archon campaign, or bundled into the download.
2. **The guest's role in Nexerelin's war.** The host runs it and the guest's own invasions count
   (recommended for this version, and what is built), or full parity later: the guest's agents,
   alliances and intel too (the optional rows above).
