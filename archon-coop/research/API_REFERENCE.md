# Starsector API reference for Archon coop

Research pass, 2026-11-28. Target game version: **Starsector 0.98a** (RC7 is what Cooperative
Combat targets; RC8 is the newest build seen). Nothing here was run in a live game.

Contents: [1 Verdicts on first-pass calls](#1-verdicts-on-the-first-passs-game-calls) ·
[2 Second pilot](#2-second-controller-flies-a-ship-the-cooperative-combat-model) ·
[3 Joint fleet command](#3-jointly-commanding-fleets-in-combat) ·
[4 Allies: join, loot, XP, bounties](#4-allied-fleets-in-a-battle-joining-loot-xp-bounties) ·
[5 Shared credits, cargo, ships](#5-campaign-apis-for-shared-resources) ·
[6 Pitfalls](#6-multiplayer-pitfalls) · [7 Other mods](#7-how-other-mods-do-it) ·
[8 Integration answers](#8-answers-for-the-integration-thread) · [9 Live checks](#9-live-checks-still-owed) ·
[10 Design questions](#10-design-questions-this-research-raises)

## How this was checked

- **Signatures and behaviour** were read from the game's own API source (the `starfarer.api.zip`
  that ships in `starsector-core`), through the community mirror
  [jaghaimo/starsector-api](https://github.com/jaghaimo/starsector-api) (`master`, which contains
  0.98a-only classes such as `impl/combat/threat/`). Every link below points at a file and line in
  that mirror. The official javadoc is <https://fractalsoftworks.com/starfarer.api/>; it was not
  reachable from the cloud container, so the mirror was used instead.
- **Behaviour the source does not settle** is marked *live check* and listed again in
  [section 9](#9-live-checks-still-owed).
- **Community material** (forum, wiki, mod source) is cited by URL. Forum reply pages mostly did not
  load, so user bug reports beyond first pages are not covered.
- Verdicts: **Confirmed** (the source says so), **Supported** (vanilla code depends on it, but no
  doc line says it), **Unconfirmed** (needs a run).

---

## 1. Verdicts on the first pass's game calls

These are every engine call added by the two first-pass patches, plus the three assumptions
`docs/ARCHON_TRACK.md` lists as unverified.

| Call (where used) | Verdict | Evidence | Action |
| --- | --- | --- | --- |
| `CombatFleetManagerAPI.spawnFleetMember(member, loc, facing, initialBurnDur)`, 4th arg is a burn time (`CoopPartnerPilotCombatPlugin`) | **Confirmed** | Declared at [CombatFleetManagerAPI:55-63][cfm63]; the same parameter on `spawnShipOrWing` is documented "amount of time travel drive should be on (in seconds)" ([:50][cfm51]). The doc also says "member does not actually have to be in the reserves". Vanilla burn lengths: initial deployment 1 s, reinforcements 6 s, escape 1.5 s ([BattleCreationContext:15-17][bcc15]). | Keep 1.5 s, or use 6 s to match a normal reinforcement. Only spawn real members of the battle's fleets: LazyLib warns that ships in no fleet crash the after-battle code (section 7); the partner flagship is a real member, so this is fine. **New:** after spawning, check `getReservesCopy()` and call `removeFromReserves(member)` ([:85][cfm83]) if it is still listed, so the allied admiral cannot deploy a second copy (*live check*). |
| Allied members sit in fleet manager 0's reserves | **Supported** | `BattleCreationPluginImpl` adds every combat-ready member of the *combined* player-side fleet to `FleetSide.PLAYER` ([:142-148][bcpi142]); the engine exposes `playerHasAllyReserves()` and `playerHasNonAllyReserves()` ([CombatEngineAPI:277-279][ce277]); allied members answer `isAlly()` ([FleetMemberAPI:137][fm137]). | Filter `getReservesCopy()` by `isAlly()` and `battle.getSourceFleet(member)`. Only combat-ready members are added (all members when escaping), so a mothballed or 0 CR flagship is in neither list: that explains the plugin's "neither deployed nor in reserve" branch. |
| `CombatUIAPI.addMessage(int, Object...)` shows a line (`showBanner`) | **Confirmed** | Doc at [CombatUIAPI:9-22][cui8]: params are message segments (`String`, `Color` for following text, `FleetMemberAPI`/`ShipAPI` for icons, `BattleObjectiveAPI`); the int is the indent after a wrap, in segments. | `addMessage(1, color, text)` is valid. |
| `CombatEntityAPI.setCustomData(key, value)` / `getCustomData()` (ship tags, both mods) | **Confirmed** | [CombatEntityAPI:76-86][cea76]. The doc says never `put()` into the returned map. | Both mods only read the map and write through `setCustomData`; correct. |
| `BattleAPI.getSourceFleet(member)`, `getSideFor(fleet)` | **Confirmed** | [BattleAPI:30-31][bat30]; also `getMemberSourceMap()` ([:95][bat95]). | — |
| `ModManagerAPI.isModEnabled("CoOpCombat")` | **Confirmed** | [ModManagerAPI:8][mm8]; Cooperative Combat's `mod_info.json` id is `CoOpCombat` (see section 2). | — |
| `CombatEngineAPI.isInCampaign()`, `isInCampaignSim()`, `isSimulation()`, `isPaused()`, `getTotalElapsedTime(boolean)`, `getMapHeight()`, `getShips()`, `getFleetManager(int)`, `getCombatUI()` | **Confirmed** | [CombatEngineAPI][ce]. `isInCampaign()` is documented as false for missions and simulations, including in-campaign sims ([:27-30][ce27]), so the `isInCampaignSim()` check is redundant but harmless. | — |
| `ShipAPI.getOwner()`, `isFighter()`, `isDrone()`, `isShuttlePod()`, `getFleetMember()` | **Confirmed** | [ShipAPI][ship] and [CombatEntityAPI:21][cea21]. | — |
| `FleetMemberAPI.getId()`, `getShipName()` | **Confirmed** | [FleetMemberAPI:24-31][fm24]. `setId(String)` also exists ([:182][fm182]). | Key on `FleetMemberAPI.getId()` / `ShipAPI.getFleetMemberId()`, never `ShipAPI.getId()`, which is per battle. |
| `CampaignFleetAPI.getMemoryWithoutUpdate().getBoolean(key)` | **Confirmed** | [MemoryAPI:37][mem37]. | — |
| `CargoAPI.getCredits()` read and written by the treasury | **Confirmed, with a trap** | Returns `MutableValue` ([CargoAPI:118][cargo118]), which is a plain **`float`** ([MutableValue:6][mv6]) with `get/set/add/subtract`. | See [section 5.1](#51-credits): a float holds every whole credit only up to 16,777,216. |
| `SectorAPI.getPersistentData()` for `coop.sharedTreasury.seeded` | **Confirmed** | [SectorAPI:46][sec46]; saved with the game. A `Boolean` value is save-safe. | — |
| `Global.getSoundPlayer().playUISound(id, pitch, volume)` (fork) | **Confirmed** | [SoundPlayerAPI:17][snd17]. | — |
| `ShipAPI.setShipAI(...)` (fork) | **Confirmed** | [ShipAPI:216-220][ship216]; doc: use it only to change AI dynamically, otherwise `ModPlugin.pickShipAI`. `getShipAI()` returns a wrapper, usable to save and restore ([:222-227][ship222]); `resetDefaultAI()` restores core AI ([:233][ship233]). | — |
| `IntervalUtil(min, max)`, `advance`, `intervalElapsed` | **Confirmed** | [IntervalUtil:16-74][iu16]. | — |
| Registering the combat plugin in `data/config/settings.json` `"plugins"` | **Confirmed (community + existing use)** | The wiki says combat plugins in the `plugins` map are "added automatically to every battle" ([wiki: Modding Plugins](https://starsector.wiki.gg/wiki/Modding_Plugins)); Cooperative Combat registers `CoOpEveryFrameCombatPlugin` the same way; starsector-coop's own `coopBattleStatusPlugin` already runs this way. | They also run in the title-screen battle: keep the `engine == null` / `isInCampaign()` gate first ([wiki: tidbits](https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits)). |
| Deploy position `(0, -mapHeight/2 + 1200)`, facing 90 | **Supported** | The map spans `-h/2..h/2` ([BattleCreationPluginImpl:291][bcpi291]); vanilla's escape plugin reveals the player's escape start at the bottom centre `(0, -h/2)` ([EscapeRevealPlugin:24-33][erp24]), so side 0 enters from the bottom facing up. Console Commands spawns side 1 at `y = +mapHeight/2` facing 270, the mirror image (section 7). | Escape/pursuit battles and side deployments (`setSideDeploymentOverrideSide`, [CombatEngineAPI:261][ce261]) enter elsewhere. Safer: spawn a few hundred units behind the partner's or the player's deployed ships, and skip the spawn when either goal is `ESCAPE` (*live check*). |

---

## 2. Second controller flies a ship (the Cooperative Combat model)

Cooperative Combat ([Bitbucket](https://bitbucket.org/NickWWest/starsectorcoopcombat), MIT; forum
[topic 11598](https://fractalsoftworks.com/forum/index.php?topic=11598.0), v3.10 of 2026-05-02,
`gameVersion` 0.98a-RC7, needs LunaLib). How it works, in API terms:

- **Taking a ship:** replace its AI with a custom `ShipAIPlugin` (`CoOpShipAI`) through
  `ShipAPI.setShipAI` ([ShipAPI:220][ship216]). Each frame that AI reads LWJGL key state and drives
  the ship with `ShipAPI.giveCommand(ShipCommand, Object param, int group)` ([:213][ship213]).
  Commands available ([ShipCommand][shipcmd]): `TURN_LEFT/RIGHT`, `STRAFE_LEFT/RIGHT`,
  `ACCELERATE`, `ACCELERATE_BACKWARDS`, `DECELERATE`, `SELECT_GROUP`, `USE_SELECTED_GROUP`,
  `TOGGLE_AUTOFIRE`, `FIRE`, `VENT_FLUX`, `TOGGLE_SHIELD_OR_PHASE_CLOAK`, `HOLD_FIRE`,
  `PULL_BACK_FIGHTERS`, `USE_SYSTEM`. The `ShipAIPlugin` contract is in [ShipAIPlugin][shipai].
- **Giving it back:** `resetDefaultAI()` ([ShipAPI:233][ship233]).
- **Only one human ship per engine:** `CombatEngineAPI.setPlayerShipExternal(ship)`
  ([:247][ce247]) moves the *real* player's control; there is no second "player ship". Every
  extra pilot is an AI plugin fed by input.
- **Which ships:** side 0 (`getOwner() == 0`), alive, not fighter/drone/shuttle, with an AI. Allied
  ships are on side 0 too, so player 2 can already pick them. Refit-screen ships report
  `getOriginalOwner() == -1`; exclude them ([wiki: tidbits](https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits)).
- **Known limits** (author's list, forum and `CLAUDE.md`): weapons fire straight ahead, omni shields
  aimed by an AI, no mouse targeting (cycle keys), camera stays on player 1 (`maxCombatZoom` raised
  to 5 in its `settings.json`), three players at most.
- **Remote play:** Parsec / Steam Remote Play inject OS-level input into the focused host window,
  which LWJGL reads as local keys. LWJGL drops key state when its window loses focus, so two game
  windows on one machine is not a route. One user report: Parsec plus JoyToKey gave no joystick
  input until the keys mapped to keyboard scancodes (repo `todo.txt`).
- **AI priority:** other mods can override AI picks through `ModPlugin.pickShipAI`
  ([ModPlugin:102][mp102]) with a higher `PickPriority`; Cooperative Combat notes it works with mods
  that do not use very high priorities ([forum](https://fractalsoftworks.com/forum/index.php?topic=11598.0)).

More from its source (commit `734daac`, v3.10.0; links are to
`https://bitbucket.org/NickWWest/starsectorcoopcombat/src/734daac3894868da1dc30c8692be83df645cd84c/CoOpCombat/`):

- `CoOpShipAI.advance` gives every command against a point 1000 units ahead of the nose, forces the
  active group's weapons to the ship's facing with `setCurrAngle`, aims omni shields by moving
  `getMouseTarget()` to the nearest threat, and queues autofire toggles because the engine accepts
  only one `TOGGLE_AUTOFIRE` per frame (`src/data/scripts/coopcombat/CoOpShipAI.java`, lines 126-219).
- A code comment there says commands cannot be given while combat is paused (a `giveCommand`
  limit). Player 2 therefore does nothing while player 1 sits in the paused tactical map.
- Keys are polled with LWJGL `Keyboard.isKeyDown`, not `InputEventAPI`; key codes come from
  `LunaSettings.getInt("CoOpCombat", "p2_<ACTION>")` (`settings/PlayerConfig.java`, lines 61-64).
- Ship selection keeps side-0 ships that are alive, not fighter/drone/shuttle and still AI-driven
  (`getAI() != null`, which leaves out player 1's ship). There is **no `isAlly()` filter**, so the
  partner's allied ships are selectable today (`CoOpEveryFrameCombatPlugin.java`, lines 184-205).
- It reads its own AI back by casting `getShipAI()` to the core class
  `com.fs.starfarer.combat.entities.Ship.ShipAIWrapper` (lines 112-123). That is not API and can
  break on a game update.
- It hands ships back with `resetDefaultAI()` on a switch and at battle end; the reset is driven by a
  transient `BaseCampaignEventListener` (`reportBattleOccurred`, `reportBattleFinished`,
  `reportPlayerEngagement`) added in `CoOpCombatModPlugin`.
- The last ship each player flew is saved by **name** in `getPersistentData()` under
  `CoOpShipPlayer<id>` and re-grabbed 1 to 2 s into the next battle.
- Other mods that wrap ship AI (for example Advanced Gunnery Control,
  [README](https://github.com/DesperatePeter/starsector-advanced-weapon-control/blob/master/README.md))
  also call `setShipAI`; which wrapper wins when both touch a ship is unconfirmed.

---

## 3. Jointly commanding fleets in combat

### 3.1 What vanilla gives you

- In vanilla nobody can order allied ships. The developer's post on multi-fleet battles: "you have
  no control over the behavior of your allied ships"
  ([Expanded battles](https://fractalsoftworks.com/2015/10/02/expanded-battles/)). Every partner
  order has to be issued by a mod.
- Side 0 has **two task managers**: `getFleetManager(0).getTaskManager(false)` for the player's own
  ships and `getTaskManager(true)` for allies ([CombatFleetManagerAPI:87][cfm87]).
- **Allies have their own command points.** The battle loader takes a separate ally rating:
  `initFleet(side, prefix, goal, useDefaultAI, commandRating, allyCommandRating)`
  ([MissionDefinitionAPI:215-216][mda215]), and `BattleCreationPluginImpl` sizes it from the commander of the
  *combined* player-side fleet ([:136-138][bcpi136]). That commander is most likely the fighting
  player, so the partner's own command skills probably do not size it (*live check*). Read the pool
  with `getCommandPointsLeft()` ([CombatTaskManagerAPI:52][ctm52]).

### 3.2 The order API ([CombatTaskManagerAPI][ctm])

| Call | Use |
| --- | --- |
| `createAssignment(CombatAssignmentType type, AssignmentTargetAPI target, boolean useCommandPoint)` ([:34][ctm34]) | Make an order. Target is a `BattleObjectiveAPI`, a `DeployedFleetMemberAPI`, or a waypoint. `false` costs no CP. |
| `giveAssignment(DeployedFleetMemberAPI member, AssignmentInfo a, boolean useCPIfNeeded)` ([:36][ctm36]) | Put one ship on it. |
| `orderRetreat(member, useCP, direct)`, `orderSearchAndDestroy(member, useCP)`, `orderSearchAndDestroy()`, `orderFullRetreat()` ([:37-48][ctm37]) | Retreat or cancel. Full retreat cannot be aborted. |
| `setFullAssault`, `setPreventFullRetreat`, `removeAssignment`, `reassign`, `clearTasks`, `setAssignmentWeight` ([:54-69][ctm51]) | Fleet-wide stance and clean-up. |
| `getAssignmentFor(ship)`, `getAllAssignments()`, `getAssignmentTargetFor(ship)` ([:19-20][ctm19]) | Read back, to report "accepted" or "rejected". |
| `CombatFleetManagerAPI.createWaypoint(Vector2f, boolean ally)` ([:80][cfm80]) and `CombatTaskManagerAPI.createWaypoint2(loc, ally)` | A point target. Pass `ally = true` for ally orders. |
| `getDeployedFleetMember(ship)`, `getDeployedCopyDFM()` ([:78][cfm78]) | Ship to `DeployedFleetMemberAPI`. Check `canBeGivenOrders()` and `isAlly()` ([DeployedFleetMemberAPI:25-29][dfm25]). |
| `CombatAssignmentType` ([enum][cat]) | `RECON, CAPTURE, CONTROL, ASSAULT, ENGAGE, AVOID, IGNORE, DEFEND, RALLY_*, STRIKE, INTERCEPT, HARASS, LIGHT/MEDIUM/HEAVY_ESCORT, RETREAT, REPAIR_AND_REFIT, SEARCH_AND_DESTROY`. |
| `getAdmiralAI()` / `setAdmiralAI(AdmiralAIPlugin)` ([:155-156][cfm155]); `AdmiralAIPlugin.preCombat/advance/setNoOrders` ([AdmiralAIPlugin][adm]) | Quiet or replace the AI admiral. `setNoOrders` is a default no-op on the interface, so only implementations that override it react. |
| `spawnFleetMember`, `addToReserves`, `removeFromReserves`, `getMaxStrength`, `getCurrStrength`, `setSuppressDeploymentMessages` ([CombatFleetManagerAPI][cfm]) | Partner-chosen deployment: allies are deployed only by their admiral, so a partner "deploy this ship" button is a mod spawn. Check the deployment-point budget yourself. |

The Phase 22 design in starsector-coop (`docs/PHASE22_TACTICAL_FEASIBILITY.md`, summarised in the
`starsector-joint-battles` skill) already relies on these and adds: the allied admiral skips members
holding a direct order; `setNoOrders(true)` must come after initial deployment; a paid order on an
empty pool fails silently. Those three are *live checks*.

### 3.3 Routes to joint command, by what the API allows

| Route | How | API cost | Risks |
| --- | --- | --- | --- |
| **A. Remote admiral** (Phase 22) | Partner's own machine draws a map from `BATTLE_STATUS`; orders go over the network; the host's combat plugin calls the ally task manager. | Uses only 3.2. New wire messages and an inbound drain in the combat frame. | Latency (orders land 100 to 400 ms late); needs ship positions in `BATTLE_STATUS`; paused-combat handling (section 6). |
| **B. Stream admiral hotkeys** | Partner, already streaming for Cooperative Combat, presses extra LunaLib keys: "my ships engage my target", "escort me", "retreat", "deploy next". The host plugin turns them into ally-task-manager orders. | Same calls as A; no network work, no map UI. | Only coarse orders; keys must not clash with player 1's. Cheapest step toward joint command. |
| **C. One commander for both fleets** | For the battle, flip partner members and ships to non-ally (`FleetMemberAPI.setAlly(false)` [:143][fm143], `ShipAPI.setAlly(false)` [:360][ship360]) so they join the player's war room and CP pool. | Two calls, but timing matters (before `startBattle`, through the dialog delegate in section 4.1). | Vanilla treats non-ally side-0 losses as the player's: recovery, CR and XP logic changes (section 4.3); the partner's disabled ships may be offered to the host for recovery. Orders then go through `getTaskManager(false)`, since a direct order is refused when the ship's ally flag does not match the manager (Phase 22 notes). Needs a live run before anyone relies on it. |
| **D. Shared mouse over Parsec** | Partner uses the host's tactical map directly. | None. | One cursor; the two players fight over it. Only useful while the host is idle. |

---

## 4. Allied fleets in a battle: joining, loot, XP, bounties

### 4.1 Joining

- Vanilla pulls nearby fleets in through `FleetInteractionDialogPluginImpl.pullInNearbyFleets()`
  ([:439][fid439]): a fleet joins when it is within `battleJoinRange` (`Misc.getBattleJoinRange()`,
  [Misc:2227][misc2227]), plus `battleJoinRangePlayerFactionBonus` if it is a player-faction fleet
  ([:534][fid534]); when it is visible or inside sensor range; and when its AI `wantsToJoin`
  ([:538][fid538]). `MemFlags.FLEET_IGNORES_OTHER_FLEETS` (`$cfai_ignoreOtherFleets`,
  [MemFlags:84][mf84]) opts a fleet out. After pull-in the dialog calls `genCombined()` and
  `takeSnapshots()`.
- A mod can force it with `BattleAPI.join(fleet)` or `join(fleet, BattleSide)` ([BattleAPI:103][bat103]),
  checking `canJoin` / `pickSide` first ([:23-24][bat22]).
- `FIDConfig.pullInAllies` ([:103][fid103]) turns pull-in off. `FIDConfig.delegate.battleContextCreated(dialog, bcc)`
  ([:138][fid138]) is the vanilla hook to change the `BattleCreationContext` (for example the ally
  CP, or route C's ally flip) just before `startBattle`. The combat itself runs on the *combined*
  fleets ([:1177-1184][fid1183]).
- Replacing the whole flow: `CampaignPlugin.pickInteractionDialogPlugin`, `pickBattleCreationPlugin`,
  `pickBattleAutoresolverPlugin` ([CampaignPlugin:97-133][cp97]), registered with
  `SectorAPI.registerPlugin`.

### 4.2 Loot, XP and bounties (this answers the "who gets paid" question)

- **Allies of the player faction count as the player.** When an ally's ship damages an enemy,
  `FleetEncounterContext` counts it as the player's damage if the ally's source fleet faction
  `isPlayerFaction()` ([:2005-2016][fec2005]). The player's share of loot and XP is
  `computePlayerContribFraction()` = player damage / all friendly damage, but only when the battle
  started with allies ([:2039-2058][fec2039]). So: **if the partner's mirror fleet carries the
  player faction, the fighting player gets the full share**; otherwise the partner's damage shrinks it.
  starsector-coop's mirror is already a player-faction fleet (section 7), so today the fighting player
  keeps the whole share and the partner gets nothing.
- **Officer XP** goes only to officers whose source fleet `isPlayerFleet()` ([:1947][fec1947]): the
  partner's officers learn nothing from a battle on the other machine.
- **Bounties:** person bounties pay in full whoever was involved ([PersonBountyIntel:518][pbi518]);
  system bounties pay `bounty × battle.getPlayerInvolvementFraction()` ([SystemBountyIntel:254][sbi254]),
  which the encounter sets from the same contribution fraction ([FleetEncounterContext:816][fec816]).
  Either way the credits land in the **fighting player's** wallet, so they are shared only with the
  shared treasury on.

### 4.3 Losses and recovery

- The fighting player is never offered recovery of an ally's own disabled ships
  ([FleetEncounterContext:1520][fec1520]), and ally losses are skipped in several post-battle passes
  ([:2151][fec2151], [:2272][fec2272]). The partner's disabled ships are therefore lost unless
  starsector-coop's ally reconciler restores them. Decide whether it should (see the design questions).
- Under route C those skips stop applying, which is exactly why route C needs a run first.

---

## 5. Campaign APIs for shared resources

### 5.1 Credits

- `CargoAPI.getCredits()` returns a `MutableValue` ([CargoAPI:118][cargo118]): `get()`, `set(f)`,
  `add(f)`, `subtract(f)` on a **`float`** ([MutableValue][mv6]). Above 16,777,216 credits a float can
  no longer hold every whole credit (from 2^24 to 2^25 it steps by 2, and so on). Late-game wallets
  pass that. The treasury mirrors integer deltas, so above that size small changes round away and the
  two wallets can drift by a few credits per change. Options: keep a `long` canonical balance in the
  treasury and `set()` it, or resync the absolute balance at a quiet moment.
- **Month end** (`CoreScript.reportEconomyMonthEnd`, [:1065][cs1065]): the game sets credits to
  `(int) credits + monthlyTotal`; if that is negative it sets **0** and records the debt in the
  report ([:1112-1121][cs1114]). Each machine runs this for its own report. With mirrored wallets
  both clamps happen, so a shared negative month can be recorded as debt twice.
- **Storage fees** are part of that monthly total: every non-player market where the player has
  storage access charges `storageFreeFraction` of the stored value ([:1272-1290][cs1272]). Each
  machine bills its own player, so the shared pot pays twice. Fix on one side only, for example by
  skipping the fee on the guest.
- **Fleet wipe:** the respawn flow is replaceable with `CampaignPlugin.pickRespawnPlugin()`
  ([:218][cp218]), which is where the 20% credit loss could be skipped or halved.
- Market purchases: `CampaignEventListener.reportPlayerMarketTransaction(PlayerMarketTransaction)`
  ([:48][cel48]) carries `getCreditValue()`, `getBought()`, `getSold()`, line items and the
  submarket ([PlayerMarketTransaction][pmt]).

### 5.2 Cargo and storage

- `CargoAPI`: `addCommodity`, `removeCommodity`, `addItems(type, data, qty)`, `removeItems`,
  `addAll(other[, includeMothballedShips])`, `getStacksCopy()`, `initMothballedShips(factionId)` and
  `getMothballedShips()` (ships kept as cargo) ([CargoAPI][cargo]). New cargo:
  `Global.getFactory().createCargo(unlimitedStacks)` ([FactoryAPI:32][fac32]).
- Station storage: `Misc.getStorageCargo(market)`, `Misc.getStorage(market)` (a `StoragePlugin`),
  `Misc.playerHasStorageAccess(market)` ([Misc:4262-4311][misc4262]);
  `StoragePlugin.setPlayerPaidToUnlock` ([:90][sp90]). Ships in storage are its cargo's
  mothballed-ships list.

### 5.3 Moving a ship between the two players

- Same machine: `FleetDataAPI.removeFleetMember` / `addFleetMember` ([:24-25][fd24]), then
  `setFlagship` if needed ([:60][fd60]), officers with `removeOfficer` / `addOfficer` ([:90-93][fd90]),
  and `syncIfNeeded()` ([:102][fd102]).
- Across machines (the member object cannot travel): rebuild it with
  `Global.getFactory().createFleetMember(FleetMemberType.SHIP, variant)` ([FactoryAPI:63][fac63]) and
  copy state: `setShipName`, `getRepairTracker().setCR` ([RepairTrackerAPI:51][rt51]),
  `getStatus().setHullFraction` ([FleetMemberStatusAPI:67][fms67]), `setCaptain`, then
  `updateStats()`. `FleetMemberAPI.setId(id)` ([:182][fm182]) lets the copy keep the original id, so
  both machines agree on it. starsector-coop's fleet mirror already serialises fleets; reuse it.

### 5.4 Listeners, scripts and UI

- Campaign listeners: `SectorAPI.addListener` / `addTransientListener` for `CampaignEventListener`
  ([:157-158][sec157]); `SectorAPI.getListenerManager().addListener(obj, isTransient)` for the
  typed listeners in `campaign/listeners` ([ListenerManagerAPI][lm]).
- Battle hooks: `reportBattleOccurred(primaryWinner, battle)`, `reportBattleFinished`,
  `reportPlayerEngagement` ([CampaignEventListener:56-59][cel56]).
- Feed line: `CampaignUIAPI.addMessage(String, Color)` ([:29][cui29]).
- **Moving the player fleet from code** (integration question 1): `setMoveDestination` is "used by
  the AI ... it will be calling this method every frame", so it is not reliable; for the player fleet
  mouse input writes the same destination, and the two will fight frame to frame.
  `setMoveDestinationOverride(x, y)` "overrides AI and player input" ([CampaignFleetAPI:112-125][cf112]).
  For a "follow my partner" toggle use the override, and stop calling it while the player holds a
  mouse button so a click still steers (*live check* on whether the override lasts one frame).

---

## 6. Multiplayer pitfalls

| Pitfall | Detail | Source |
| --- | --- | --- |
| No lockstep combat | Combat uses unseeded randomness (`Math.random`, the shared static `Misc.random`, [Misc:241][misc241]); there is no engine seed. Running each battle on one machine, as now, is the right model. Map layout does follow a seed, built from the enemy fleet's salvage seed ([BattleCreationPluginImpl:79][bcpi79]). A deterministic-lockstep plan on the forum needed bytecode instrumentation of every random call. | [forum p2](https://fractalsoftworks.com/forum/index.php?topic=11598.15) |
| Campaign scripts stop in combat | `EveryFrameScript`s and the campaign pump do not run during a battle; only combat plugins do. `runWhilePaused()` governs campaign pause, not combat ([EveryFrameScript:12][efs12]). | existing coop notes |
| Combat plugins run while combat is paused | Vanilla's `EscapeRevealPlugin` re-reveals fog every frame and adds time only `if (!engine.isPaused())` ([:24-33][erp24]), so `advance` is called on paused frames. Gate one-shot work on `isPaused()`; let order handling run. `ShipAPI.giveCommand` does nothing while paused (Cooperative Combat comment), but vanilla's own tactical map gives task-manager orders during pause, so order calls should work then. | **Supported** |
| Plugins in every battle | `settings.json` plugins also join the title-screen and mission battles. Gate on `engine != null && engine.isInCampaign()`. | [wiki tidbits](https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits) |
| Statics | A static `ShipAPI` keeps the whole combat engine alive; reset per-battle statics at battle end. | same |
| Threads | Game logic is single-threaded. Network threads must hand work to the game thread. | same |
| Save hooks | `ModPlugin.beforeGameSave`, `afterGameSave`, `onGameSaveFailed`, `onGameLoad(newGame)` ([ModPlugin][mp]); `addScript` is saved, `addTransientScript` is not ([SectorAPI:87-91][sec87]); `getPersistentData()` is saved. Anything saved must stay loadable: never save network objects, and alias saved classes with `configureXStream(XStream)` ([:132][mp132]) so renames do not break saves. | API source |
| Fast-forward | `SectorAPI.isFastForwardIteration()` ([:345][sec345]) and `isInNewGameAdvance()` are true during skipped time; per-frame mirrors should batch, not send per iteration. | API source |
| Ids | `ShipAPI.getId()` changes every battle; Cooperative Combat keys its "last ship" by name because ids are "not stable". Use the fleet member id, and keep mirror fleets from re-minting ids during a battle. | Cooperative Combat `CLAUDE.md` |
| Float wallet | See 5.1. | API source |
| AI pick priority | A higher-priority `pickShipAI` from another mod replaces the co-op AI. | [wiki: Modding Plugins](https://starsector.wiki.gg/wiki/Modding_Plugins) |
| Java 17 | 0.98a moved to Java 17; old reflection into internals and JDK 8 jars break. | [0.98a release](https://fractalsoftworks.com/2025/03/27/starsector-0-98a-release) |

## 7. How other mods do it

| Need | Pattern | Source |
| --- | --- | --- |
| Register combat plugins from a jar | `"plugins"` map in `data/config/settings.json`; MagicLib registers about ten this way. `#` comments are fine inside the map, but any extra key inside it is instantiated as a class and crashes the loader. | [MagicLib settings.json](https://github.com/MagicLibStarsector/MagicLib/blob/master/data/config/settings.json#L2-L14), [Nexerelin settings.json](https://github.com/Histidine91/Nexerelin/blob/master/data/config/settings.json#L198-L202) |
| Spawn reserves mid-battle | `cfm.spawnFleetMember(member, loc, 270f, 3f)` for side 1, placed at `y = +mapHeight/2` (the mirror of side 0's `-mapHeight/2`, facing 90). | [Console Commands ForceDeployAll](https://github.com/LazyWizard/console-commands/blob/master/src/org/lazywizard/console/commands/ForceDeployAll.java#L27-L71) |
| Spawn a ship that is in no fleet | LazyLib's `spawnShipOrWingDirectly` warns that in campaign battles such ships **crash the after-battle encounter code**, because they are not registered with a fleet. Only spawn real members of the battle's fleets (the partner flagship qualifies). | [LazyLib CombatUtils](https://github.com/LazyWizard/lazylib/blob/master/src/org/lazywizard/lazylib/combat/CombatUtils.java#L362-L395) |
| Ship to fleet member | `getFleetManager(ship.getOriginalOwner()).getDeployedFleetMemberEvenIfDisabled(ship).getMember()` | [LazyLib CombatUtils](https://github.com/LazyWizard/lazylib/blob/master/src/org/lazywizard/lazylib/combat/CombatUtils.java#L45-L55) |
| Fleet-wide order | `getFleetManager(side).getTaskManager(false).orderFullRetreat()` | [Console Commands Rout](https://github.com/LazyWizard/console-commands/blob/master/src/org/lazywizard/console/commands/Rout.java#L29-L38) |
| Save and restore a ship's AI | keep `getShipAI()` in `engine.getCustomData()`, later `setShipAI(saved)` or `resetDefaultAI()`, then `getShipAI().forceCircumstanceEvaluation()` | [Console Commands ToggleAI](https://github.com/LazyWizard/console-commands/blob/master/src/org/lazywizard/console/commands/ToggleAI.java#L40-L58) |
| Move a ship to the other side | `setOwner(n)`, `setOriginalOwner(n)`, then `forceCircumstanceEvaluation()` | [Console Commands Traitor](https://github.com/LazyWizard/console-commands/blob/master/src/org/lazywizard/console/commands/Traitor.java#L17-L23) |
| Re-centre the camera | `engine.getViewport().set(x - w/2, y - h/2, w, h)` | [LazyLib CombatUtils](https://github.com/LazyWizard/lazylib/blob/master/src/org/lazywizard/lazylib/combat/CombatUtils.java#L404-L408) |
| Pull fleets into a battle | Override `pullInNearbyFleets()`: `b.join(fleet)` per fleet, then `genCombined()`, `takeSnapshots()`, `getPlayerCombined()`; respect `FLEET_IGNORES_OTHER_FLEETS` and `wantsToJoin(battle, true)` | [Nexerelin NexFleetInteractionDialogPluginImpl](https://github.com/Histidine91/Nexerelin/blob/master/jars/sources/ExerelinCore/exerelin/campaign/battle/NexFleetInteractionDialogPluginImpl.java#L473-L562) |
| Move a ship between fleets | `from.getFleetData().removeFleetMember(m); to.getFleetData().addFleetMember(m); m.getRepairTracker().setCR(...)` | [Nexerelin MercContractIntel](https://github.com/Histidine91/Nexerelin/blob/master/jars/sources/ExerelinCore/exerelin/campaign/intel/merc/MercContractIntel.java#L186-L191) |
| Ship into or out of storage | `market.getSubmarket(Submarkets.SUBMARKET_STORAGE).getCargo().getMothballedShips().addFleetMember(m)`; clear the captain unless `Misc.isUnremovable`; move officers with `addOfficer` | [Nexerelin PlayerSpecialForcesIntel](https://github.com/Histidine91/Nexerelin/blob/master/jars/sources/ExerelinCore/exerelin/campaign/intel/specialforces/PlayerSpecialForcesIntel.java#L336-L360) |
| Charge the player | `getCargo().getCredits().subtract(cost)` | [Nexerelin MercContractIntel](https://github.com/Histidine91/Nexerelin/blob/master/jars/sources/ExerelinCore/exerelin/campaign/intel/merc/MercContractIntel.java#L414-L421) |
| LunaLib settings | `LunaSettings.getBoolean(modId, fieldId)` returns a nullable `Boolean` (null when missing); also `getInt`, `getFloat`, `getDouble`, `getString`, `getColor`; `addSettingsListener(LunaSettingsListener)` whose `settingsChanged(modID)` fires on save. CSV header: `fieldID,fieldName,fieldType,defaultValue,secondaryValue,fieldDescription,minValue,maxValue,tab`. | [LunaSettings.kt](https://github.com/Lukas22041/LunaLib/blob/master/src/lunalib/lunaSettings/LunaSettings.kt#L30-L171), [LunaSettings.csv](https://github.com/Lukas22041/LunaLib/blob/master/data/config/LunaSettings.csv) |

What starsector-coop already does (from its `main` branch):

- The partner's fleet on the fighting machine is a **mirror**: a real `CampaignFleetAPI` in the
  player faction carrying the owner's variants, hull, CR, officers and skills. Because it is player
  faction, its damage already counts as the fighting player's for loot and XP (section 4.2).
- Phase 33 does no forced join. The `coop_ally` toggle clears `FLEET_IGNORES_OTHER_FLEETS` and sets
  `$coopAllyAllowed` on the mirror (`CoopFleetMirror.writePlayerMirrorPosture`), and vanilla
  pull-in brings it in (700 units for a player-faction fleet, only against a side it is hostile to).
  `CoopNpcThreatWatcher` skips its usual `battle.leave(mirror)` eject for it.
- `CoopAllyBattleTracker` freezes the mirror during the fight so the owner's 10 Hz snapshots do not
  erase losses, then reports survivors' hull and CR and treats missing ships as destroyed
  (`ALLY_BATTLE_JOIN`, `ALLY_BATTLE_RESULT`). `CoopAllyLossApplier` applies them on the owner's
  side with `removeFleetMember`, `setHullFraction`, `setCR`, `setSyncNeeded()` and `forceSync()`.
  No spoils are shared and allied wrecks cannot be recovered.
- Inbound network traffic is not drained during combat yet; Phase 22 lists that as a prerequisite
  for in-battle orders. Its notes (`docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md`, around lines
  2254-2320) add that a direct order is silently refused when the ship's ally flag does not match the
  task manager, which matters for route C.
- Agent tooling in that repo: `CLAUDE.md` (script-classloader bans on `java.io`, `java.nio.file.Files`
  and reflection; no threads; exact `InputEventAPI` names) and the `tools/starsector-mcp` server
  (`ss_status`, `ss_dump`, `ss_diff`, `ss_act`, `ss_align_clocks`, `ss_advance_days`) that drives
  both running games through `coop.debug.CoopAgentBridge`. No `.claude/agents` or `.claude/skills`
  folders were found.

---

## 8. Answers for the integration thread

1. **Does player input fight a per-frame `setMoveDestination`?** Almost certainly yes. The doc says
   the fleet's controller rewrites that destination every frame, and it names
   `setMoveDestinationOverride` as the call that "overrides AI and player input". Use the override,
   and yield while the mouse is held. See 5.4 (*live check*).
2. **Does `graphics/icons/abilities/sustained_burn.png` exist in vanilla 0.98a?** Not settled from
   here: the source mirror carries code, not graphics, and no copy of vanilla `abilities.csv` was
   reachable. Vanilla code once looked the icon up by id as `getSpriteName("abilities", "sustained_burn")`
   (commented out in [SustainedBurnAbility:26-27][sba26]), and ability icons now come from the spec
   (`spec.getIconName()`, [BaseAbilityPlugin:217][bap217]). Safest: ship the icon inside the mod
   (`graphics/icons/abilities/coop_ally.png`) or check with
   `grep sustained_burn starsector-core/data/campaign/abilities.csv` on the build machine.
3. **Are allied members in `getFleetManager(0).getReservesCopy()`?** Supported, see section 1.
4. **XP, loot and bounties for allied fleets:** see 4.2. No forum or wiki guidance turned up; the
   source is clear.

## 9. Live checks still owed

Each line should get a log line in code so one play session settles several.

Answered from the 0.98.5a-RC9 game code (bytecode read on 2026-11-28; a run should still log them):
**1** yes, `spawnFleetMember` removes the member from the reserves and adds its deployment points.
**6** yes, combat plugins advance while combat is paused. **8** not through `ShipAPI.setAlly`: a
deployed member's ally flag comes from its `FleetMemberAPI`, so flipping the ship moves nothing into
the war room; whether `FleetMemberAPI.setAlly(false)` before `startBattle` works is still open. Also
settled: side 0 keeps two separate task managers, `orderFullRetreat` on the fleet manager retreats
the ships of both, and `ShipAIConfig.personalityOverride` is read live by vanilla ship AI. In RC9,
spacer's obligation and corruption run only in Survival ("extended") mode, which coop refuses.

| # | Check | Expected | Why it matters |
| --- | --- | --- | --- |
| 1 | `spawnFleetMember` on an allied reserve member removes it from `getReservesCopy()` | gone from reserves; no second copy deployed later | double deployment |
| 2 | Spawned flagship enters from the bottom edge, burning in | visible entry near `y = -h/2` | escape and side deployments differ |
| 3 | `getTaskManager(true).getCommandPointsLeft()` at frame 1 with allies | > 0 | ally CP pool exists |
| 4 | Ally order with `useCommandPoint=false` sticks against the allied admiral | `getAssignmentFor` still set 10 s later | Phase 22 premise |
| 5 | `getAdmiralAI()` on side 0 is non-null and reacts to `setNoOrders(true)` after deployment | allied ships keep mod orders only | Phase 22 premise |
| 6 | Combat plugin `advance` on paused frames | log line with `isPaused()==true` | orders from a paused map |
| 7 | Partner ships deal most of the damage in a joint battle | fighting player still gets the full loot share | 4.2 |
| 11 | Ally CP pool size with and without the partner's command skills | tells whose skills size it | 3.1 |
| 8 | Route C: `setAlly(false)` on partner members before `startBattle` | partner ships appear in the host's deployment dialog and war room | joint command |
| 9 | Treasury above 16.8M credits | wallets equal after a 1-credit change | 5.1 |
| 10 | `setMoveDestinationOverride` on the player fleet | fleet follows, click still steers when yielding | follow toggle |

## 10. Design questions this research raises

Each has a recommended option first, for the integration thread to merge into its list.

1. **How should the partner command their own ships in battle?**
   (a) Hotkeys over the stream (route B) first, then a remote map (route A) later. *Recommended:
   cheapest real joint command, reuses the stream they already need.*
   (b) Remote map only (route A). (c) Hand all ships to the fighting player (route C).
   (d) Flying only, no orders.
2. **What happens to the partner's ships disabled in someone else's battle?**
   (a) The owner gets the usual recovery offer for them after the battle. *Recommended: matches
   solo play, where you can recover your own disabled ships.*
   (b) They are lost, as now. (c) They come back automatically, damaged.
3. **Who gets the loot and the salvage screen?**
   (a) The fighting player picks loot; credits are shared by the treasury. *Recommended: no new
   UI.* (b) Loot is split 50/50 into each player's cargo. (c) Loot goes to shared storage.
4. **Should the partner's officers gain XP from battles they fought in?**
   (a) Yes: send the XP to the owner's machine and apply it there. *Recommended.* (b) No, as now.
5. **Storage fees with one wallet.**
   (a) Charge once, on the host. *Recommended.* (b) Charge on both (today, double). (c) Waive them.
6. **Month-end debt with one wallet.**
   (a) Settle on the host only and mirror the result. *Recommended.* (b) Each machine settles (today).
7. **Fleet wipe (vanilla 20% credit loss).**
   (a) Keep vanilla but take it once from the shared wallet. *Recommended.* (b) Halve it.
   (c) No credit loss in coop.
8. **Big balances (over about 16.8 million credits).**
   (a) Keep a whole-number shared balance and write it to both wallets. *Recommended.*
   (b) Resync at month end. (c) Accept a few credits of drift.
9. **Which partner ships deploy?**
   (a) The allied admiral picks, the flagship is always added, and a partner hotkey deploys the next
   ship. *Recommended.* (b) The allied admiral picks everything. (c) The partner picks all ships
   before the battle.
10. **Command points for partner orders.**
    (a) Orders are free (`useCommandPoint=false`). *Recommended: the ally pool is probably sized from
    the fighting player, not the partner, and silent failures on an empty pool are confusing.*
    (b) Spend the ally pool. (c) Both players share the player pool.
11. **A "follow my partner" toggle on the campaign map?**
    (a) Yes, with `setMoveDestinationOverride`, released when the player clicks. *Recommended: keeps
    the partner in battle-join range.* (b) No.

## Sources

- API source mirror: <https://github.com/jaghaimo/starsector-api> (doxygen at <https://jaghaimo.github.io/starsector-api/>)
- Official javadoc: <https://fractalsoftworks.com/starfarer.api/>
- 0.98a release notes: <https://fractalsoftworks.com/2025/03/27/starsector-0-98a-release>
- Multi-fleet battles design post: <https://fractalsoftworks.com/2015/10/02/expanded-battles/>
- Cooperative Combat: <https://bitbucket.org/NickWWest/starsectorcoopcombat>, forum <https://fractalsoftworks.com/forum/index.php?topic=11598.0>
- Wiki: <https://starsector.wiki.gg/wiki/Modding_Plugins>, <https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits>
- starsector-coop: <https://github.com/AyoKeito/starsector-coop>
- Console Commands: <https://github.com/LazyWizard/console-commands>
- LazyLib: <https://github.com/LazyWizard/lazylib>
- MagicLib: <https://github.com/MagicLibStarsector/MagicLib>
- LunaLib: <https://github.com/Lukas22041/LunaLib>
- Nexerelin: <https://github.com/Histidine91/Nexerelin>

[adm]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/AdmiralAIPlugin.java
[bap217]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/abilities/BaseAbilityPlugin.java#L217
[bat103]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/BattleAPI.java#L103
[bat22]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/BattleAPI.java#L23-L24
[bat30]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/BattleAPI.java#L30-L31
[bat95]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/BattleAPI.java#L95
[bcc15]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/BattleCreationContext.java#L15-L17
[bcpi136]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/combat/BattleCreationPluginImpl.java#L136-L138
[bcpi142]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/combat/BattleCreationPluginImpl.java#L142-L148
[bcpi79]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/combat/BattleCreationPluginImpl.java#L79-L80
[bcpi291]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/combat/BattleCreationPluginImpl.java#L291
[cargo]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CargoAPI.java
[cargo118]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CargoAPI.java#L118
[cat]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatAssignmentType.java
[ce]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatEngineAPI.java
[ce247]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatEngineAPI.java#L247
[ce261]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatEngineAPI.java#L261
[ce27]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatEngineAPI.java#L26-L30
[ce277]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatEngineAPI.java#L277-L279
[cea21]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatEntityAPI.java#L21
[cea76]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatEntityAPI.java#L76-L86
[cel48]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CampaignEventListener.java#L48
[cel56]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CampaignEventListener.java#L56-L59
[cf112]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CampaignFleetAPI.java#L112-L125
[cfm]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java
[cfm155]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java#L155-L156
[cfm51]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java#L50
[cfm63]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java#L55-L63
[cfm78]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java#L78
[cfm80]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java#L80
[cfm83]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java#L84-L85
[cfm87]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatFleetManagerAPI.java#L87
[cp218]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CampaignPlugin.java#L218
[cp97]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CampaignPlugin.java#L97-L133
[cs1065]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/CoreScript.java#L1065
[cs1114]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/CoreScript.java#L1112-L1121
[cs1272]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/CoreScript.java#L1272-L1290
[ctm]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatTaskManagerAPI.java
[ctm19]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatTaskManagerAPI.java#L19-L20
[ctm34]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatTaskManagerAPI.java#L34
[ctm36]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatTaskManagerAPI.java#L36
[ctm37]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatTaskManagerAPI.java#L37-L48
[ctm51]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatTaskManagerAPI.java#L54-L69
[ctm52]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatTaskManagerAPI.java#L52
[cui29]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/CampaignUIAPI.java#L29
[cui8]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/CombatUIAPI.java#L9-L22
[dfm25]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/DeployedFleetMemberAPI.java#L25-L29
[efs12]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/EveryFrameScript.java#L12
[erp24]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/combat/EscapeRevealPlugin.java#L24-L33
[fac32]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/FactoryAPI.java#L32
[fac63]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/FactoryAPI.java#L63
[fd102]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/FleetDataAPI.java#L102
[fd24]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/FleetDataAPI.java#L24-L25
[fd60]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/FleetDataAPI.java#L60
[fd90]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/FleetDataAPI.java#L90-L93
[fec1520]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetEncounterContext.java#L1520
[fec1947]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetEncounterContext.java#L1947
[fec2005]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetEncounterContext.java#L2005-L2016
[fec2039]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetEncounterContext.java#L2039-L2058
[fec2151]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetEncounterContext.java#L2151
[fec2272]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetEncounterContext.java#L2272
[fec816]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetEncounterContext.java#L816
[fid103]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetInteractionDialogPluginImpl.java#L103
[fid1183]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetInteractionDialogPluginImpl.java#L1177-L1184
[fid138]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetInteractionDialogPluginImpl.java#L136-L139
[fid439]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetInteractionDialogPluginImpl.java#L439
[fid534]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetInteractionDialogPluginImpl.java#L533-L534
[fid538]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/FleetInteractionDialogPluginImpl.java#L536-L538
[fm137]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/fleet/FleetMemberAPI.java#L137
[fm143]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/fleet/FleetMemberAPI.java#L143
[fm182]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/fleet/FleetMemberAPI.java#L182
[fm24]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/fleet/FleetMemberAPI.java#L24-L31
[fms67]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/fleet/FleetMemberStatusAPI.java#L67
[iu16]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/util/IntervalUtil.java#L16-L74
[lm]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/listeners/ListenerManagerAPI.java
[mda215]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/mission/MissionDefinitionAPI.java#L215-L216
[mem37]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/rules/MemoryAPI.java#L37
[mf84]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/ids/MemFlags.java#L84
[misc2227]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/util/Misc.java#L2227-L2229
[misc241]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/util/Misc.java#L241
[misc4262]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/util/Misc.java#L4262-L4311
[mm8]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/ModManagerAPI.java#L8
[mp]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/ModPlugin.java
[mp102]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/ModPlugin.java#L102
[mp132]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/ModPlugin.java#L132
[mv6]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/util/MutableValue.java#L6
[pbi518]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/intel/PersonBountyIntel.java#L517-L518
[pmt]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/PlayerMarketTransaction.java
[rt51]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/fleet/RepairTrackerAPI.java#L51
[sba26]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/abilities/SustainedBurnAbility.java#L26-L27
[sbi254]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/intel/SystemBountyIntel.java#L254
[sec157]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/SectorAPI.java#L157-L158
[sec345]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/SectorAPI.java#L345
[sec46]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/SectorAPI.java#L46
[sec87]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/campaign/SectorAPI.java#L87-L91
[ship]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipAPI.java
[ship213]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipAPI.java#L207-L213
[ship216]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipAPI.java#L215-L220
[ship222]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipAPI.java#L222-L227
[ship233]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipAPI.java#L230-L233
[ship360]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipAPI.java#L360
[shipai]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipAIPlugin.java
[shipcmd]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/combat/ShipCommand.java
[snd17]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/SoundPlayerAPI.java#L17
[sp90]: https://github.com/jaghaimo/starsector-api/blob/master/src/com/fs/starfarer/api/impl/campaign/submarkets/StoragePlugin.java#L90
