# How real mods use the Starsector API: notes for coop + Cooperative Combat

Sources were downloaded to `/tmp/claude-0/-home-claude/cd2eecb2-d2aa-5efe-be7b-c43f693bcd05/scratchpad/modsrc/` and read only, never run.
Link shorthands used below:
- `CC/` = https://bitbucket.org/NickWWest/starsectorcoopcombat/src/734daac3894868da1dc30c8692be83df645cd84c/CoOpCombat/ (2026-05-03 head commit, mod 3.10.0, gameVersion 0.98a-RC7)
- `SC/` = https://github.com/AyoKeito/starsector-coop/blob/main/
- `NEX/` = https://github.com/Histidine91/Nexerelin/blob/master/jars/sources/ExerelinCore/exerelin/

---

## 1. Cooperative Combat (Nick XR)

**Taking control of a ship**
- The mod replaces the ship's AI with a keyboard-driven `ShipAIPlugin`: `newShip.setShipAI(new CoOpShipAI(ship, playerConfig, defaultAutofire))`. See `CC/src/data/scripts/coopcombat/CoOpEveryFrameCombatPlugin.java#lines-144-147`, and line 160 for the automatic re-grab of the previous ship.
- To read its own AI back it unwraps an obfuscated core class. Bitbucket links: `CoOpEveryFrameCombatPlugin.java#lines-112-123` and `CLAUDE.md#lines-150`.
  ```java
  ShipAIPlugin p = s.getShipAI();
  if(!(p instanceof Ship.ShipAIWrapper)) return null;   // com.fs.starfarer.combat.entities.Ship
  return (CoOpShipAI)((Ship.ShipAIWrapper)s.getShipAI()).getAI();
  ```
  This is a plain cast, not reflection, but it depends on a non-API class name.
- Per-frame control in `CoOpShipAI.advance`, at `CC/src/data/scripts/coopcombat/CoOpShipAI.java#lines-126-204`:
  ```java
  Vector2f inFront = getLocationInFront(1000, ship.getLocation(), ship.getFacing());
  for (KeyToCommand ktc : keysToCommand)
      if (ktc.shouldGiveCommand()) ship.giveCommand(ktc.shipCommand, inFront, weaponGroupIndex);
  if (system != null && system.shouldGiveCommand()) {
      Vector2f t = ship.getShipTarget()!=null ? ship.getShipTarget().getLocation() : inFront;
      ship.getMouseTarget().set(t.getX(), t.getY()); ship.useSystem(); }
  if (shield != null && shield.shouldGiveCommand())
      ship.giveCommand(ShipCommand.TOGGLE_SHIELD_OR_PHASE_CLOAK, null, 0);
  ```
- `FIRE`, `TURN_*`, `STRAFE_*`, `ACCELERATE*`, `DECELERATE`, `VENT_FLUX`, `HOLD_FIRE` and `PULL_BACK_FIGHTERS` all go through `giveCommand`. Toggle-type commands fire once per key press (`COMMANDS_TO_TOGGLE`, lines 30-40).
- Comment at line 135: commands cannot be given while the game is paused ("limitation of ShipAPI.giveCommand").

**Aiming and shield limits** (class comment, `CoOpShipAI.java#lines-17-26`)
- Weapons point forward only. Each frame the active group's weapons are forced to the ship's facing with `w.setCurrAngle(ship.getFacing())` (lines 153-157).
- An omni shield is aimed by an AI: every 0.1-0.25 s it calls `ship.getMouseTarget().set(nearestThreat)` (lines 184-194, `getNearestPrimaryThreat` at lines 310-354). Front shields are not aimed.
- The engine allows only one `TOGGLE_AUTOFIRE` per frame, so autofire toggles go through a queue (lines 206-219). Autofire is turned off on the selected group so the player can fire it manually.
- Targeting uses `ship.setShipTarget(...)` to cycle through the nearest N enemies (defaults 12 ships within 3500 su). Enemies are filtered with `getOwner()!=own && !isAlly() && !fighter/drone/shuttle`. See `CoOpEveryFrameCombatPlugin.java#lines-244-309`.

**Key input**
- The mod polls `org.lwjgl.input.Keyboard.isKeyDown(keyIndex)` directly and does not use `InputEventAPI`. Edge detection for toggles is in `CC/src/data/scripts/coopcombat/util/KeyToCommand.java#lines-30-41`.
- Key codes are LWJGL codes read from LunaLib: `LunaSettings.getInt("CoOpCombat", "p"+id+"_"+ACTION)` (`settings/PlayerConfig.java#lines-61-64`). The defaults are numpad keys.
- Players 2 and 3 only (`MaxPlayerCount = 3`, `settings/CoOpConfig.java#lines-15,28-40`).

**Which ships player 2 can select** (`CoOpEveryFrameCombatPlugin.java#lines-184-205`)
  ```java
  if(s != null && s.getName() != null && !s.isShuttlePod() && s.getId() != null && !s.isFighter()
     && !s.isDrone() && s.isAlive() && s.getOwner() == 0 && s.getAI() != null) ships.add(s);
  ```
- There is no `isAlly()` filter, so allied ships on side 0 can be selected. That would include Phase 33 partner-mirror ships. This is inferred from the code and untested.
- `getAI() != null` leaves out player 1's own ship. Ships already held by another coop player are skipped (lines 222-239).
- The list is sorted by ship name so the order stays the same between frames.
- The last-used ship name is kept in `Global.getSector().getPersistentData()` under the key `"CoOpShipPlayer<id>"`. Between 1 and 2 s into the next battle the mod re-acquires that ship by name (lines 152-163, 349-361).

**Camera**
- The camera is never moved. `data/config/settings.json` only widens the zoom range: `"minCombatZoom":0.5`, `"maxCombatZoom":5.0`, with the comment "so you can see both ships". See `CC/data/config/settings.json#lines-1-3`.
- On-screen UI (reticles, flux bars, cooldowns, target boxes) is drawn in `renderInWorldCoords` with raw GL and `engine.getViewport()`. See `AimingReticle.java#lines-31-40` and `PlayerShip.java`.

**Registering the combat plugin**
- Registered in `CC/data/config/settings.json#lines-25-27`:
  ```json
  "plugins":{
    "CoOpEveryFrameCombatPlugin":"data.scripts.coopcombat.CoOpEveryFrameCombatPlugin"
  }
  ```
- `mod_info.json`: `"modPlugin":"data.scripts.coopcombat.CoOpCombatModPlugin"`, `"jars":["jars/StarSectorCoOpCombat.jar"]`, dependency `lunalib` (`CC/text/mod_info.json`).

**Restoring the AI**
- On a ship switch the mod calls `currentShip.resetDefaultAI()` (line 141).
- At battle end, `logAndReset()` calls `aiData.currentShip.resetDefaultAI()` "defensive" (lines 25-48).
- `logAndReset()` is triggered from a transient `BaseCampaignEventListener` on `reportBattleOccurred`, `reportBattleFinished` and `reportPlayerEngagement` (`CoOpCombatModPlugin.java#lines-31-66`).
- Before handing a ship back, autofire is restored to the state saved when the ship was first seen (`restoreDefaultAutofire`, lines 225-234).
- Stub `ShipAIPlugin` members: `getAIFlags()` returns `new ShipwideAIFlags()`, `getConfig()` returns `new ShipAIConfig()`, `needsRefit()` returns false (lines 271-300).

---

## 2. Mods that issue fleet orders in combat

- **CombatTweaks (garretreichenbach) is not a Starsector mod.** Its README begins "A StarMade mod that adds real-time, RTS-style tactical fleet command" (https://github.com/garretreichenbach/CombatTweaks/blob/main/README.md#L3). It is no use here.
- **Console Commands, Rout** (https://github.com/LazyWizard/console-commands/blob/master/src/org/lazywizard/console/commands/Rout.java#L29-L38):
  ```java
  final CombatTaskManagerAPI manager = engine.getFleetManager(FleetSide.ENEMY).getTaskManager(false);
  if (manager.isInFullRetreat()) ...
  manager.orderFullRetreat();
  ```
- **Console Commands, ForceDeployAll** (`.../ForceDeployAll.java#L67-L71`, placement at L27-L45):
  ```java
  final CombatFleetManagerAPI cfm = Global.getCombatEngine().getFleetManager(FleetSide.ENEMY);
  for (FleetMemberAPI member : cfm.getReservesCopy())
      deployed.add(cfm.spawnFleetMember(member, new Vector2f(0f, 0f), 270f, 3f));
  // then moved to spawnLoc = (-mapWidth*0.2, +mapHeight/2), stepping along x
  ```
- **Console Commands, ToggleAI** shows how to save and restore an AI (`.../ToggleAI.java#L40-L58`):
  - It stores the old AI in `engine.getCustomData()`, then calls `target.setShipAI(new NullAI(target))`.
  - To restore it calls `setShipAI(saved)` or `resetDefaultAI()`, then `getShipAI().forceCircumstanceEvaluation()`.
  - `NullAI implements ShipAIPlugin` (L140).
- **Console Commands, Traitor** switches a ship's side (`.../Traitor.java#L17-L23`): `ship.setOwner(n); ship.setOriginalOwner(n); ship.getShipAI().forceCircumstanceEvaluation();`, and drones are switched the same way.
- **Console Commands, Reveal** gets the fog of war with `engine.getFogOfWar(FleetSide.PLAYER.ordinal())` (`.../Reveal.java#L65`).
- **LazyLib, combat ship to fleet member** (https://github.com/LazyWizard/lazylib/blob/master/src/org/lazywizard/lazylib/combat/CombatUtils.java#L45-L55): `engine.getFleetManager(ship.getOriginalOwner()).getDeployedFleetMemberEvenIfDisabled(ship).getMember()`. Ships spawned directly fall back to `ship.getFleetMemberId()`.
- **Advanced Gunnery Control (DesperatePeter)** replaces the ship AI with a delegating wrapper for its "ship modes". Other mods can opt in or out through ship custom data such as `ship.setCustomData("AGC_ApplyCustomShipModes", ...)` and a block key. See https://github.com/DesperatePeter/starsector-advanced-weapon-control/blob/master/README.md#L271-L301.
  - Possible conflict: AGC, CoOpCombat and the vanilla wrapper all touch `setShipAI`. Which one wins is (unconfirmed).
- **starsector-coop Phase 22 plan.** This is the only source found that describes ordering allied ships. It cites engine facts from its own decompile (`SC/docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md#L2254-L2320`):
  - Allies are governed by `getFleetManager(0).getTaskManager(true)`.
  - `giveDirectOrder` silently refuses a ship whose ally flag does not match the manager.
  - Waypoints are created with `createWaypoint2(loc, true)`.
  - Command points are bypassed with `useCommandPoint=false`.
  - Retreat is `orderRetreat(member, false, direct)`.
  - Deployment is shaped with `getAdmiralAI().setDelegate`.
  - `BattleAPI.getSourceFleet` and `getMemberSourceMap` map a combat ship back to its campaign fleet.
  - `IGNORE` is guarded out for allies. Stations and modules cannot be ordered.
  - These facts come from their notes. None of it has been built yet.
- (unconfirmed) I found no third-party Starsector mod source using `createAssignment`, `giveAssignment` or `AdmiralAIPlugin` within the budget. GitHub code search and Sourcegraph were both unavailable.

---

## 3. Nexerelin

**Pulling fleets into a battle on the player's side**
- `NEX/campaign/battle/NexFleetInteractionDialogPluginImpl.java#L473-L562` overrides `pullInNearbyFleets()`:
  ```java
  BattleAPI b = context.getBattle();
  if (!ongoingBattle) b.join(Global.getSector().getPlayerFleet());
  BattleSide playerSide = b.pickSide(Global.getSector().getPlayerFleet());
  for (CampaignFleetAPI fleet : actualPlayer.getContainingLocation().getFleets()) {
      if (shouldPullInFleet(b, fleet, actualPlayer, actualOther)) {
          BattleSide joiningSide = b.pickSide(fleet, true);
          b.join(fleet); pulledIn.add(fleet); } }
  for (CampaignFleetAPI curr : pulledIn) curr.inflateIfNeeded();
  if (!ongoingBattle) { b.genCombined(); b.takeSnapshots(); playerFleet = b.getPlayerCombined(); }
  ```
- `shouldPullInFleet` respects `MemFlags.FLEET_IGNORES_OTHER_FLEETS` (L392) and finally asks `fleet.getAI().wantsToJoin(battle, true)` (L446).
- For some fleets it forces hostility with `MemFlags.MEMORY_KEY_MAKE_HOSTILE`, `MEMORY_KEY_MAKE_HOSTILE_WHILE_TOFF` and `MEMORY_KEY_LOW_REP_IMPACT` (L433-L435).
- The ally message comes from `b.getSide(playerSide) == b.getSideFor(fleet)` (L455).
- Player special-forces fleets check `fleet.getBattle()` and `bat.isPlayerInvolved()` (`NEX/campaign/intel/specialforces/PlayerSpecialForcesIntel.java#L661-L662`).

**Moving ships between fleets and storage**
- Mercenaries join the player fleet (`NEX/campaign/intel/merc/MercContractIntel.java#L186-L191`):
  ```java
  offeredFleet.getFleetData().removeFleetMember(member);
  player.getFleetData().addFleetMember(member);
  member.getRepairTracker().setCR(member.getRepairTracker().getMaxCR());
  ```
- At contract end they are removed from the fleet and from storage (L284-L297): `data.removeFleetMember(member); member.setCaptain(null); cargo.getMothballedShips().removeFleetMember(member);`. A check before removal is at L132: `cargo.getMothballedShips().getMembersListCopy().contains(ship)`.
- Buying a ship back from a submarket (L414-L421):
  ```java
  transact.getSubmarket().getCargo().getMothballedShips().removeFleetMember(sold);
  Global.getSector().getPlayerFleet().getFleetData().addFleetMember(sold);
  sold.getRepairTracker().setMothballed(false);
  Global.getSector().getPlayerFleet().getCargo().getCredits().subtract(salePriceRecalc);
  ```
- Disbanding a fleet into storage (`PlayerSpecialForcesIntel.java#L336-L360`):
  - Storage cargo comes from `market.getSubmarket(Submarkets.SUBMARKET_STORAGE).getCargo()`, then `.getMothballedShips().addFleetMember(member)`.
  - Captains are cleared with `if (!Misc.isUnremovable(member.getCaptain())) member.setCaptain(null);`.
  - Officers move with `player.getFleetData().addOfficer(officer)`.
- (unconfirmed) `Misc.getStorageCargo` did not appear in the Nex files I read. Nex goes through `getSubmarket(SUBMARKET_STORAGE)`.

**Credits**
- `getCargo().getCredits().subtract(cost)` appears at `PlayerSpecialForcesIntel.java#L498` and `NEX/campaign/SectorManager.java#L1252`.
- (unconfirmed) `getCredits().add(...)` did not appear in the files read.

**Settings**
- Nex's `data/config/settings.json` `"plugins"` map contains a `#`-commented line (https://github.com/Histidine91/Nexerelin/blob/master/data/config/settings.json#L198-L202), so `#` comments are fine there.
- starsector-coop's warning is about `"comment_*"` keys inside `plugins`: every value is instantiated as a class (`SC/data/config/settings.json`).

---

## 4. MagicLib and LazyLib

**MagicLib registers combat plugins from its jar** (https://github.com/MagicLibStarsector/MagicLib/blob/master/data/config/settings.json#L2-L14):
  ```json
  "plugins": {
    "CombatTaskScheduler": "org.magiclib.util.taskscheduler.CombatTaskScheduler",
    "ML_fakeBeamPlugin": "org.magiclib.plugins.MagicFakeBeamPlugin",
    "ML_spriteRenderManager": "org.magiclib.plugins.MagicRenderPlugin",
    "MagicTrailPlugin": "org.magiclib.plugins.MagicTrailPlugin",
    "MagicSubsystemsCombatPlugin":"org.magiclib.subsystems.MagicSubsystemsCombatPlugin",
  ```
- MagicLib's own `mod_info.json` declares `"jars": ["jars/MagicLib.jar"]` and `"gameVersion": "0.98.5a-RC4"`. MagicLib master is now on a newer game build than coop's 0.98a-RC8.

**starsector-coop does the same.** `SC/data/config/settings.json` registers `"coopBattleStatusPlugin":"coop.combat.CoopBattleStatusCombatPlugin"`.

**LazyLib, spawning a ship mid-combat** (https://github.com/LazyWizard/lazylib/blob/master/src/org/lazywizard/lazylib/combat/CombatUtils.java#L380-L395):
  ```java
  FleetMemberAPI member = Global.getFactory().createFleetMember(type, variantId);
  member.setOwner(side.ordinal());
  member.getCrewComposition().addCrew(member.getNeededCrew());
  ShipAPI ship = Global.getCombatEngine().getFleetManager(side).spawnFleetMember(member, location, facing, 0f);
  ship.setCRAtDeployment(combatReadiness); ship.setCurrentCR(combatReadiness);
  ship.setOwner(side.ordinal()); ship.getShipAI().forceCircumstanceEvaluation();
  ```
- Its Javadoc warns that in the campaign, ships spawned directly crash the after-battle `FleetEncounterContextPlugin` because they are not registered with the fleet (L362-L366). For campaign battles, spawn real `FleetMemberAPI`s from reserves instead.

**LazyLib, moving the camera** (`CombatUtils.java#L404-L408`):
  ```java
  final ViewportAPI view = Global.getCombatEngine().getViewport();
  view.set(newCenter.x - (width / 2f), newCenter.y - (height / 2f), width, height);
  ```

**Deploy-edge convention**
- Console Commands places ENEMY ships at `y = +mapHeight/2` facing `270f` (ForceDeployAll L27-L28, L71).
- By symmetry the player edge would be `y = -mapHeight/2` facing `90f`. That is (unconfirmed): it is inferred and no source shows it.
- (unconfirmed) LazyLib's `data/config/settings.json` was not found at the guessed path (one 429, one 404), so how LazyLib registers its plugins is not confirmed.

---

## 5. LunaLib settings API (https://github.com/Lukas22041/LunaLib, `master`)

- **Getters:** `object LunaSettings` has `@JvmStatic fun getBoolean(ModID: String, FieldID: String): Boolean?`. It returns null and logs an error if the mod or field is missing (`src/lunalib/lunaSettings/LunaSettings.kt#L149-L171`). Siblings: `getInt` (L180), `getDouble` (L90), `getFloat` (L120), `getString` (L210), `getColor` (L240).
- **Calling from Java:** `LunaSettings.getInt("CoOpCombat", "p2_FIRE")` returns an `Integer` that may be null (CoOpCombat `ConfigUtil.java#lines-15-35`).
- **Listener:** `LunaSettings.addSettingsListener(listener)` (L30-L33), plus `removeSettingsListener`, `hasSettingsListenerOfClass` and `reportSettingsChanged(modID)`. The interface is in `src/lunalib/lunaSettings/LunaSettingsListener.kt`:
  ```kotlin
  interface LunaSettingsListener { abstract fun settingsChanged(modID: String) }  // called whenever settings are saved
  ```
- **CSV header** (`data/config/LunaSettings.csv#L1`): `fieldID,fieldName,fieldType,defaultValue,secondaryValue,fieldDescription,minValue,maxValue,tab`.
- **fieldType values seen:** `Boolean, Color, Double, Header, Int, Keycode, Radio, String, Text`, plus `Enum` through `SettingsCreator.addEnum`.
  - For `Radio`, `secondaryValue` is a comma-separated list of choices (L372-L378).
  - `Keycode` defaults are LWJGL key codes.
- **Optional icon config:** `data/config/LunaSettingsConfig.json` takes `{"<modId>":{"iconPath":"..."}}` (CoOpCombat example at `CC/data/config/LunaSettingsConfig.json`).
- **Runtime settings:** `LunaSettings.SettingsCreator.addInt/addDouble/addRadio/addEnum/...` can add settings at runtime (L284-L378).

---

## 6. AyoKeito/starsector-coop (`main`)

- **Shape:** host-authoritative, two machines. One player pilots each battle and the other waits on a paused campaign. Two players piloting the same battle is explicitly unsupported (`SC/README.md`).
- **Order of work:** Phase 33 (ally join) is step 1 of the "Phase 22 track". Phase 22 (tactical orders from a paused remote map) is step 2 and not yet built. Remote piloting with a vendored CoOpCombat was moved to "Maybe" (`SC/docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md#L3463-L3553` and `#L2254-L2260`).

**How Phase 33 ally join works**
- **The partner's fleet as a local fleet.** The partner's fleet is a mirror: a real `CampaignFleetAPI` in the player faction, carrying the owner's variants, hull, CR, officers and commander skills.
- **The toggle.** The `coop_ally` toggle ability (`SC/src/main/java/coop/campaign/CoopAllyToggleAbility.java`, a `BaseToggleAbility` with no effect) is granted in `CoopModPlugin.ensureAllyAbility` (`SC/src/main/java/coop/CoopModPlugin.java#L433-L510`). It uses `sector.getCharacterData().addAbility(id)` + `fleet.addAbility(id)` + the first free `PersistentUIDataAPI.AbilitySlotAPI.setAbilityId(id)`. Using only `fleet.addAbility` made the toggle invisible.
- **The ally bit.** The toggle's state rides the fleet snapshot. On the engine that hosts the mirror, `CoopFleetMirror.writePlayerMirrorPosture` (`SC/src/main/java/coop/fleet/CoopFleetMirror.java#L547-L565`) applies it:
  ```java
  if (ignoresOthers) memory.set(MemFlags.FLEET_IGNORES_OTHER_FLEETS, true);
  else memory.unset(MemFlags.FLEET_IGNORES_OTHER_FLEETS);
  memory.set(CoopMirrorTags.ALLY_ALLOWED_FLAG /* "$coopAllyAllowed" */, allyAllowed);
  ```
- **Joining the battle.** No mod-side join happens. Vanilla `FleetInteractionDialogPluginImpl.pullInNearbyFleets` pulls the mirror in: there is a 700 su radius for player-faction fleets, and `fleet.getAI().wantsToJoin(battle,true)` means it only joins against a side it is hostile to.
  - No forced `battle.join` (decision of 2026-09-20).
  - `Battle.genCombined` marks the mirror's ships as `isAlly()` on side 0.
- **Threat-watcher eject.** `CoopNpcThreatWatcher` normally calls `battle.leave(mirror, false)`. It skips that when `$coopAllyAllowed` is set (`SC/src/main/java/coop/combat/CoopNpcThreatWatcher.java#L894-L940`).
- **Freezing the mirror during the fight.** `CoopAllyBattleTracker.poll` keys on `mirror.getBattle()` going non-null and then null (`SC/src/main/java/coop/fleet/CoopAllyBattleTracker.java#L63-L96`).
  - While frozen, `CoopFleetMirror` skips `updateMemberState`/`refreshRosterIfChanged`. Otherwise the owner's 10 Hz snapshots would erase the engine's losses.
  - At the end it reads survivors' `getStatus().getHullFraction()` and `getRepairTracker().getCR()`, and treats missing members as destroyed (L180-L215).
  - It sends `ALLY_BATTLE_JOIN` and `ALLY_BATTLE_RESULT` over TCP.
- **Applying losses on the owner's side.** `CoopAllyLossApplier` (`SC/src/main/java/coop/combat/CoopAllyLossApplier.java#L272-L332`) is the only writer to the real fleet:
  ```java
  fleet.getFleetData().removeFleetMember(member);           // destroyed
  member.getStatus().setHullFraction(value);                // survivors
  member.getRepairTracker().setCR(value); member.setStatUpdateNeeded(true);
  fleet.getFleetData().setSyncNeeded(); fleet.forceSync();  // finish()
  ```
  - Taking the outcome nulls the mirror's hash latch, which forces a roster rebuild.
  - No spoils are shared, and allied wrecks cannot be recovered.
- **The only coop code that runs in a battle** is `coop.combat.CoopBattleStatusCombatPlugin`, registered in `SC/data/config/settings.json`.
  - Campaign `EveryFrameScript`s do not advance in the combat state.
  - Inbound network traffic is not drained mid-combat. The Phase 22 plan lists `beginFrame` and `CoopStreamClock` bugs that must be fixed before in-battle orders can work.

**Agents and skills the repo defines**
- No `.claude/agents/`, `.claude/skills/`, `AGENTS.md`, `.mcp.json` or `.claude/settings*.json` exist at any guessed path (all 404). Tree listing is blocked: api.github.com, the github.com tree HTML and the GitHub MCP are all denied.
- What the repo does define:
  - `CLAUDE.md`: session rules covering canonical docs, the build/deploy/launch scripts, script-classloader bans (`java.io`, `java.nio.file.Files`, `java.lang.reflect`), no threads, `InputEventAPI` enum names, and fork re-apply rules.
  - `tools/starsector-mcp`: a Node stdio MCP server over the in-game `coop.debug.CoopAgentBridge` (`-Dcoop.debug.bridge=<port>`, host 7801, guest 7802; `SC/tools/starsector-mcp/README.md`). Its tools:
    - `ss_status`: session and state summary for one instance.
    - `ss_dump(what)`: fleets, cargo, market(s), barpool, survey, visibility, colonizable, hirable, landmarks, streams, ghosts, lights, storms, screen.
    - `ss_diff`: structural host-vs-guest JSON diff with tolerance and ignore options.
    - `ss_act(verb)`: test setup verbs teleport, pause, clockalign, ability, setcr, give, addship, objective, surveyset, expedition, stream and light verbs.
    - `ss_align_clocks`: align the two game clocks.
    - `ss_advance_days`: advance time on both instances.
    - It deliberately has no buy/sell, hire, screenshot or input-injection verbs.
  - `README_DEV.md#L3` points agents at external skills `superpowers:subagent-driven-development` and `superpowers:executing-plans`.
  - The CoOpCombat repo holds only `.claude/settings.local.json` (permissions) and `CoOpCombat/CLAUDE.md` (architecture notes).
