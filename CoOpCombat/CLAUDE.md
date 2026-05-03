# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

---

## Project Overview

**Cooperative Combat** (`CoOpCombat`) is a Starsector mod (mod ID: `CoOpCombat`) that lets up to 3 players control different ships simultaneously in the same combat using separate keyboard sections. Player 1 uses the normal Starsector controls; Players 2 and 3 use configurable alternate key bindings defined in LunaLib.

- **Game version target**: Starsector 0.98a
- **Mod version**: 3.10.0
- **Required dependency**: LunaLib (for key binding configuration UI)
- **Entry point**: `data.scripts.coopcombat.CoOpCombatModPlugin`
- **JAR output**: `jars/StarSectorCoOpCombat.jar`
- **Deployed mod location**: `C:\dev\Starsector\mods\CoOpCombat\`
- **Source repo**: https://bitbucket.org/NickWWest/starsectorcoopcombat/

---

## Directory Structure

```
CoOpCombat/
├── src/data/scripts/coopcombat/      # All Java source
│   ├── CoOpCombatModPlugin.java      # Entry point, registers listeners
│   ├── CoOpEveryFrameCombatPlugin.java # Per-frame combat logic & UI
│   ├── CoOpShipAI.java               # Keyboard-driven ShipAIPlugin
│   ├── AimingReticle.java            # OpenGL reticle rendering
│   ├── TargetedShip.java             # OpenGL target box rendering
│   ├── CooldownRenderer.java         # Weapon/system cooldown UI
│   ├── ConsoleCampaignListener.java  # Campaign-phase message queue
│   ├── settings/
│   │   ├── CoOpConfig.java           # Singleton config gateway
│   │   ├── PlayerConfig.java         # Per-player key binding loader
│   │   ├── ActionKeyIndex.java       # (action name, LWJGL key code) pair
│   │   └── ConfigUtil.java           # JSON/LunaLib reading utilities
│   └── util/
│       ├── Helpers.java              # logCombatErrorMessage, getDistanceSquared
│       └── KeyToCommand.java         # Key press → ShipCommand with toggle/debounce
├── test/src/data/scripts/coopcombat/ # JUnit 4 tests
│   ├── CoOpShipAITest.java
│   ├── MockShip.java
│   └── MockShipVariant.java
├── test/lib/                         # junit-4.12.jar, hamcrest-core-1.3.jar
├── data/config/
│   ├── settings.json                 # Sprite/plugin registration, camera zoom
│   ├── LunaSettingsConfig.json       # LunaLib mod config metadata
│   └── LunaSettings.csv             # Key bindings & global settings (p2_/p3_ prefix)
├── text/
│   ├── mod_info.json                 # Mod metadata
│   ├── CoOpCombatSettings.json       # UI colors and logging level
│   ├── CoOpCombat.version            # Version check file
│   └── CoOpCombat.changelog          # Release history
├── graphics/CoOpCombat/icon/         # Digit sprites (0-9), UI element sprites
└── BuildRelease.ps1                  # Zips deployed mod folder into release archive
```

---

## Build & Deploy

**IDE**: IntelliJ IDEA, Java 12, module file `CoOpCombat.iml`.

**Classpath dependencies** (all jars are in `C:\dev\Starsector\starsector-core\` as a jar directory):
- `starfarer.api.jar` — Starsector game API
- `lwjgl.jar`, `lwjgl_util.jar` — keyboard input and OpenGL rendering
- `log4j-1.2.9.jar` — logging
- LunaLib — project-level library in IntelliJ (jar at `C:\dev\Starsector\mods\lunalib\jars\`)

**Compile command** (run from `CoOpCombat/` directory):
```powershell
javac -cp 'C:/dev/Starsector/starsector-core/starfarer.api.jar;C:/dev/Starsector/starsector-core/log4j-1.2.9.jar;C:/dev/Starsector/starsector-core/lwjgl.jar;C:/dev/Starsector/starsector-core/lwjgl_util.jar;C:/dev/Starsector/mods/lunalib/jars/lunalib.jar' -sourcepath src -d out/production src/data/scripts/coopcombat/CoOpCombatModPlugin.java
```

After compiling, IntelliJ (or a manual jar step) packages `out/production/` into `jars/StarSectorCoOpCombat.jar` which goes into `C:\dev\Starsector\mods\CoOpCombat\jars\`.

**Releasing**: `BuildRelease.ps1` zips `C:\dev\Starsector\mods\CoOpCombat\` to `C:\dev\src\coop\CoOpCombat.3.10.zip` using 7-Zip. Requires 7-Zip installed at `%ProgramFiles%\7-Zip\7z.exe`.

---

## Architecture

### Lifecycle

1. **`CoOpCombatModPlugin.onGameLoad`** — registers two transient objects:
   - `ReportPlayerEngagementCampaignEventListener` — calls `clearState()` on battle end, which invokes `CoOpShipAI.logAndReset()` and `CoOpEveryFrameCombatPlugin.logAndReset()`
   - `ConsoleCampaignListener` — drains a message queue to display in the campaign UI

2. **`CoOpEveryFrameCombatPlugin.init`** — called at combat start; reads `CoOpConfig.getPlayerConfigs()` to build a `PlayerAiData` list (one entry per configured, non-zero player)

3. **`CoOpEveryFrameCombatPlugin.renderInWorldCoords`** — called every frame; handles ship switching, target cycling, and all UI rendering (reticles, cooldown indicators, target boxes)

4. **`CoOpShipAI.advance`** — called every frame per controlled ship; polls LWJGL keyboard state and issues `ShipAPI.giveCommand()` calls

### Key Classes

| Class | Role |
| --- | --- |
| `CoOpCombatModPlugin` | `BaseModPlugin` entry point; holds the shared `Logger` instance (`getLogger()`) |
| `CoOpEveryFrameCombatPlugin` | `BaseEveryFrameCombatPlugin`; manages static `_playerAiData` list; ship selection and target cycling |
| `CoOpShipAI` | `ShipAIPlugin`; translates key presses to ship commands; manages weapon group state and shield AI |
| `PlayerConfig` | Loads all 18 key bindings from LunaLib for one player ID; validates none are missing |
| `CoOpConfig` | Static config gateway; returns `List<PlayerConfig>` for all active players |
| `KeyToCommand` | Wraps LWJGL key index; implements toggle/debounce so held keys don't repeat |
| `CooldownRenderer` | Draws colored circles with numbers for weapon/system readiness |
| `AimingReticle` | Draws aiming pips at weapon locations scaled to viewport zoom |
| `TargetedShip` | Draws a colored box around the targeted enemy ship |

---

## Configuration System

Key bindings are stored in LunaLib using the naming convention `p{playerId}_{ACTION}` (e.g., `p2_FIRE`, `p3_TURN_LEFT`). The CSV at `data/config/LunaSettings.csv` defines these with defaults; Player 3 defaults to all zeros (disabled).

**Active players**: `CoOpConfig.getPlayerConfigs()` iterates player IDs 2 and 3. A player is active if `PlayerConfig` construction succeeds — i.e., all 18 required actions have non-null LunaLib values. If any key is missing/zero, that player is skipped with a log warning.

**18 configurable actions per player** (from `PlayerConfig.ConfiguredActions`):
`TURN_LEFT`, `TURN_RIGHT`, `STRAFE_LEFT`, `STRAFE_RIGHT`, `ACCELERATE`, `ACCELERATE_BACKWARDS`, `DECELERATE`, `FIRE`, `SELECT_GROUP`, `TOGGLE_AUTOFIRE`, `VENT_FLUX`, `TOGGLE_SHIELD_OR_PHASE_CLOAK`, `HOLD_FIRE`, `USE_SYSTEM`, `NEXT_TARGET`, `PREV_TARGET`, `PULL_BACK_FIGHTERS`, `SELECT_SHIP`

**Global settings** (also via LunaLib, in `CoOpConfig`):
- `MaxCycleTargets` (default 12) — max enemies in target cycle list
- `MaxCycleTargetRange` (default 3500) — range limit for target cycling
- `ReticleDotSize` (default 6.0) — size of aiming reticle dots

**Colors and logging** (`text/CoOpCombatSettings.json`): UI colors for ready/almost/not-ready/unavailable states, and `CoOp_LoggingLevel` (INFO by default).

---

## Key Invariants

**Static state in `CoOpEveryFrameCombatPlugin`**: `_playerAiData` is a static list that survives across combat instances. It is re-initialized in `init()` and cleaned up in `logAndReset()` (called from `CoOpCombatModPlugin.ReportPlayerEngagementCampaignEventListener.clearState()`). Always call `logAndReset()` on combat end or the list carries stale data into the next battle.

**Ship persistence across battles**: The last ship each player controlled is persisted via `Global.getSector().getPersistentData()` under the key `"CoOpShipPlayer{playerId}"` (e.g., `"CoOpShipPlayer2"`). The value is the ship's *name* (not ID, which is not stable). On combat start (between t=1s and t=2s), the plugin tries to reassign the player to that ship.

**CoOp-capable ships**: `getCoOpCapableShips()` returns live, non-fighter, non-drone, non-shuttle ships on `owner == 0` (player's side) that have an AI. Ships are sorted by name so ordering is deterministic across frames.

**Ship uniqueness**: `getNextShip()` prevents two players from being assigned the same ship by maintaining an `inUseShipIds` list checked before assigning.

**Autofire state management**: `CoOpShipAI` captures the default autofire state of all weapon groups at construction time (`isWeaponGroupDefaultAutoFire[]`). When entering a weapon group, it queues a toggle-off if autofire is on. When leaving a ship or switching groups, it restores defaults. **Only one autofire toggle can execute per frame** — extra requests are queued in `autoFireCommandQueue` and drained one per `advance()` call. Call `restoreDefaultAutofire()` before calling `currentShip.resetDefaultAI()`.

**Weapons aim forward**: Every frame, `CoOpShipAI.advance()` calls `w.setCurrAngle(ship.getFacing())` on all weapons in the active group. This overrides weapon tracking because players have no mouse.

**Omni-shield AI**: If a ship has `ShieldType.OMNI`, `CoOpShipAI` uses `ship.getMouseTarget()` to aim the shield at the nearest non-allied ship (prioritizing non-fighters). It checks at 0.1–0.25s intervals (`shieldCheckInterval`). Shield toggle is still player-controlled.

**`COMMANDS_TO_TOGGLE`**: The following commands use toggle (debounce) behavior — the key must be released before it fires again: `SELECT_GROUP`, `TOGGLE_AUTOFIRE`, `VENT_FLUX`, `TOGGLE_SHIELD_OR_PHASE_CLOAK`, `HOLD_FIRE`, `USE_SYSTEM`, `PULL_BACK_FIGHTERS`, `NEXT_TARGET`, `PREV_TARGET`.

**System activation**: `ship.useSystem()` is used directly (not `giveCommand`) for `USE_SYSTEM`.

**Getting the `CoOpShipAI` from a ship**: The AI is wrapped by `Ship.ShipAIWrapper`. Cast pattern: `(CoOpShipAI)((Ship.ShipAIWrapper)s.getShipAI()).getAI()`. Helper: `CoOpEveryFrameCombatPlugin.getCoOpAi(ship)`.

**Player colors** (hardcoded in `PlayerConfig`):
- Player 2: cyan `(0, 242, 240)`
- Player 3: yellow `(251, 196, 0)`
- (If a 4th player were added: lime `(240, 255, 3)`)

---

## Testing

JUnit 4 tests live in `test/src/`. Currently only `CoOpShipAITest` tests `getLocationInFront()` (pure vector math). `MockShip` and `MockShipVariant` are stub implementations of `ShipAPI`/`ShipVariantAPI` for unit testing without the game runtime.

Run tests from IntelliJ; no Gradle or Maven build file exists.

---

## Known Issues / TODO

From `todo.txt`:
- **Autofire defaults on possession**: Should capture each ship's autofire settings at combat start, then apply defaults when a player takes possession (instead of inheriting whatever state the AI left them in).
- **Fighter wing targeting**: Fighters attached to module-ships don't obey the player's target — they still respond to attack/regroup commands but target independently.
- **Custom AI ships**: No special handling for ships that have custom AI plugins.
- **Player 2 flux/hull HUD**: No visual for player 2's own ship stats (the base game UI can be obscured in big fights).
- **Omni-shield control**: Current AI aims at nearest ship, ignores missiles, can chase harmless frigates. Possible improvements: lock to player's selected target, bindable shield facings, or manual rotation keys.
- **Controller/JoyToKey**: Works if Joy2Key maps to keyboard scancodes that LWJGL can read. No direct controller API support.

---

## General Instructions

Base starsector files are located in: `C:\dev\Starsector\starsector-core`    Read the contents of this location to understand what the base game is.

Other mod source code is located in the folder hierarchy: `C:\dev\StarsectorModSources`    When trying to understand how to use a method or API, look here for real usage examples from other mods. Claude may perform any read-only operation in this folder (searching, reading files, etc.) but must never write, modify, or delete anything in it.

After making code changes, verify the code compiles.  If it doesn't, try to fix it.

After making changes to files that have JSON in them, verify the JSON is valid.

---

## Starsector Mod Patterns

- **Persisted scripts** (survive save/load) extend `EveryFrameScript` and are added via `Global.getSector().addScript()`. Transient scripts use `addTransientScript()`.
- **Hull mods** that affect fleet-level stats use a companion `EveryFrameScript` (e.g., `FleetRepairOptimizationsBonusScript`) — or can inject a hidden `perma_mod` hullmod on each ship variant as an alternative approach (see `todo.txt`).
- **Ship systems** require both a `ShipSystemStatsScript` (declared in system CSV) and optionally a `SystemAI` class (registered in `pickShipAI` via `aiPlugin.setSystemAI()`).
- All Java class names referenced from CSV/JSON must use fully qualified package paths.
- **Custom portraits on PersonAPI**: always register the sprite in `data/config/settings.json` under the `"characters"` category, then set via `person.setPortraitSprite(Global.getSettings().getSpriteName("characters", "key"))`. Passing a bare file path directly to `setPortraitSprite` is unreliable — the game may not resolve it correctly at runtime.
- **Battle win/loss detection**: `BaseCampaignEventListener.reportBattleOccurred(CampaignFleetAPI primaryWinner, BattleAPI battle)` — the first parameter IS the primary winning fleet. To check if a specific fleet lost, use `battle.isInvolved(myFleet) && primaryWinner != myFleet`. No need for `wasFleetVictorious` or `getSideFor`.
- **Flagship**: set via `fleet.getFleetData().setFlagship(FleetMemberAPI)`.
- **`addShipToFleet`** returns the `FleetMemberAPI` so callers can immediately assign a captain or set the flagship.
