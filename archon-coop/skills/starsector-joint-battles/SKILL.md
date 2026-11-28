---
name: starsector-joint-battles
description: Build or check anything inside a shared Starsector battle: the Cooperative Combat pairing, partner orders to allied ships, combat plugins and LunaLib settings.
---

# Joint battles: Cooperative Combat pairing and shared fleet command

In this stack each battle runs on one machine. The partner's fleet joins it as an AI ally, and the
partner takes part in one of two ways: flying a ship through a stream of the fighting player's
screen (built in the first pass), or giving orders to their own ships from their paused campaign
(designed upstream as Phase 22, not built). This skill covers both, plus the rules every combat-side
change follows. Campaign features are `starsector-coop-shared-feature`; compiling and installing is
`starsector-mod-build-test`.

## How a joint battle works today

1. The partner turns on the `coop_ally` toggle (Phase 33) and stays close; when the other player
   engages, the partner's fleet mirror joins the battle on side 0 as an ally (`isAlly()` members).
2. The fighting machine runs the whole battle. The partner's campaign is held paused; the fighting
   side sends `BATTLE_STATUS` (about every 400 ms) and the result comes back as
   `ALLY_BATTLE_RESULT`, applied to the partner's real fleet by the ally reconciler.
3. starsector-coop's `CoopPartnerPilotCombatPlugin` tags the partner's ships, deploys the partner's
   flagship once if the allied admiral held it back (4 to 15 s in), and shows the stream hint.
4. The partner streams the fighting screen (Parsec or Steam Remote Play). Their keys reach that game
   as local keys, so Cooperative Combat's player 2 bindings fly a ship. The fork's options narrow
   "Pilot Next Ship" to partner ships and hand over the flagship automatically.

## The contract between the two mods

| Item | Value | Pinned by |
| --- | --- | --- |
| Mod id that switches the pairing on | `CoOpCombat` | `CoopPartnerPilotTest.keysMatchTheCooperativeCombatFork` |
| Ship custom data, every partner ship | `coop.partnerShip` = `Boolean.TRUE` | same test, and the fork's `PartnerShipsTest` |
| Ship custom data, partner flagship only | `coop.partnerFlagship` = `Boolean.TRUE` | same |
| LunaLib, per player | `pN_PARTNER_SHIPS_ONLY`, `pN_AUTO_PILOT_PARTNER_FLAGSHIP`, Boolean, default `false` | `LunaSettings.csv` |

- Neither mod depends on the other at compile time, and each behaves exactly as shipped without
  the other. Keep it that way: the contract is literals only.
- Changing or adding a contract item means changing both mods, both pin tests,
  `CoOpCombat/STARSECTOR_COOP_PAIRING.md` and `docs/ARCHON_TRACK.md` in one pass, and delivering both
  bundles together.

## Rules for a combat plugin in starsector-coop

- Register it in `data/config/settings.json` under `"plugins"`. No comments inside that map: the
  loader instantiates every value as a class. Put the note in a sibling `"comment_<name>"` key.
- Gate at the top of `advance`: engine missing, not a campaign battle (`isInCampaign`), a sim
  (`isInCampaignSim`, `isSimulation`), Cooperative Combat not enabled (check once and cache), no
  coop session (`CoopBattleBridge.active()`), no partner mirror in the battle. Past any failed gate
  the plugin does nothing at all.
- Decide deliberately whether it acts while combat is paused. Orders given from a tactical map
  happen during pause; tagging and deploying do not need to.
- Wrap the whole frame in `catch (RuntimeException | LinkageError)`: an exception escaping a combat
  plugin ends the player's battle.
- Poll with `IntervalUtil`, not every frame, and keep one-shot actions behind a flag.
- Campaign `EveryFrameScript`s do not run during combat; the combat plugin is the only mod code in
  the battle, and the campaign pump (and its inbound queue) is frozen.

## Rules for the Cooperative Combat fork

- **A player exists only if all 18 key actions load.** `PlayerConfig` skips a player whose bindings
  are incomplete. Never add an optional setting to `ConfiguredActions`; read it with a getter that
  catches `Throwable` and defaults to `false` (the `PlayerConfig.getBool` pattern).
- `LunaSettings.csv` columns: `fieldID,fieldName,fieldType,defaultValue,secondaryValue,fieldDescription,minValue,maxValue,tab`.
  Add the `p2_` and `p3_` rows together; quote any description containing a comma.
- `_playerAiData` in `CoOpEveryFrameCombatPlugin` is static and survives between battles; it is
  rebuilt in `init` and cleared in `logAndReset`. New per-battle state goes on `PlayerAiData`.
- `getCoOpCapableShips` returns side-0 ships (allies included) sorted by name; `inUseShipIds`
  keeps two players off one ship; the AI is reached through the `ShipAIWrapper` cast in `getCoOpAi`.
  The last-flown ship persists by name under `CoOpShipPlayer{id}`.
- Inherent shared-screen limits, not bugs: one camera on player 1, weapons aim straight ahead, omni
  shields aimed by AI, cycled targeting. LWJGL drops keyboard state when its window loses focus, so
  "two windows on one machine" is not a route; streaming keys into the focused host window is.
- Keep the fork's diff small and marked `starsector-coop pairing` so it can be offered upstream
  (MIT, credit Nick XR).

## Shared fleet command: the partner orders their own ships

This is the route to jointly commanding fleets, and the upstream design is in
`docs/PHASE22_TACTICAL_FEASIBILITY.md` (source-based, nothing run live). Read it before starting.
The engine facts it relies on:

- Side 0 has a second task manager, `getFleetManager(0).getTaskManager(true)`, governing exactly the
  deployed `isAlly()` members. Every `CombatAssignmentType` works except `IGNORE`; stations cannot be
  ordered. Vanilla's war room binds only the player-side manager, so in vanilla nobody can order
  allied ships: every partner order is mod-issued.
- The allied admiral skips members holding a direct order. `getAdmiralAI().setNoOrders(true)`
  silences it, but only after deployment: set before `preCombat`, it kills allied initial deployment.
- Allies have their own command-point pool. `createAssignment(..., false)` is free; a paid order on
  an empty pool fails silently, so read back `getAssignmentFor` and report accepted or rejected.
- Key orders on the owner's `fleetMemberId` from the snapshot, and freeze mirror rebuilds for the
  battle (`CoopFleetMirror.builtMemberIds` is positional and a rebuild mints new ids).
- Transport: outbound from the combat frame already works. Inbound needs new work: call
  `service.beginFrame()` from the combat frame (otherwise the inbound budget is spent once for the
  whole fight), then drain `CoopNetPump.deferredInbound` for a whitelist (orders, `PING`, `PONG`)
  and re-queue the rest with its connection-generation stamp. New message types need the eight
  policy-table rows.
- Observation: append `x|y|facing` to `BATTLE_STATUS` ship lines and raise the rate to 100 to 200 ms.
- The partner's map is a GL panel (`CustomUIPanelPlugin` inside an interaction dialog; vanilla's
  `DuelPanel` is the precedent). It must be opt-in and dismissable, and a reconnect dialog must win
  the dialog slot over it.
- Traps it will hit: if combat plugins do not advance while combat is paused, the partner's
  `maybeExpireRemoteBattle` declares the battle over after 30 s of pause; the after-battle backlog
  is drained in one frame.

Suggested order: observer map with positions and fog, then one order (engage or cancel) with
accepted/rejected feedback, then escort, defend, retreat, multi-select and a command-point policy.
An unexplored alternative is letting player 1 order allied ships through a mod hotkey or by moving
partner ships onto the player-side manager for the battle; check losses, recovery and XP in the API
source before proposing it.

## Live checks: make one play session settle several

Keep a table in `docs/ARCHON_TRACK.md` of every engine behaviour the code assumes but nobody has
seen, each with the log line that proves it, and put that log line in the code. Open now: the
`spawnFleetMember` burn argument, allied members in fleet manager 0's reserves, `addMessage`
showing a line, and Phase 22's seven checks (ally-mode admiral present, plugin advancing while
paused, ally command points at frame 1, combat ship mapping back to the owner's member id,
full-screen custom dialog, ally fog of war, the 700 su ally pull-in landing a mirror in the fight).

## Test every change against the whole matrix

| Cooperative Combat | Coop session | Partner fleet in battle | Fork options | Expected |
| --- | --- | --- | --- | --- |
| not installed | any | any | n/a | nothing tagged, no banner, no deploy |
| installed | none | n/a | any | Cooperative Combat exactly as shipped |
| installed | live | no | any | nothing tagged, no banner |
| installed | live | yes | both off | tags, one banner, flagship deployed if held back; player 2 cycle as shipped |
| installed | live | yes | partner ships only | player 2 cycles only partner ships |
| installed | live | yes | auto-pilot | player 2 gets the flagship in the first seconds, once |

Plus: mismatched mod lists between the two players are refused at connect. Pure rules (windows,
filters, wording) get unit tests in both mods; everything else gets a row in the two-player test
plan in `/mnt/project-files/archon-coop/INSTALL_AND_TEST.md`.

## References

- `docs/PHASE22_TACTICAL_FEASIBILITY.md`, `docs/ARCHON_TRACK.md`, `docs/CODEBASE_MAP.md` (`coop.combat`)
- Cooperative Combat: https://bitbucket.org/NickWWest/starsectorcoopcombat (fork branch
  `coop-partner-pilot`, its `CoOpCombat/CLAUDE.md`)
- Combat API javadoc: https://fractalsoftworks.com/starfarer.api/com/fs/starfarer/api/combat/CombatFleetManagerAPI.html
- LunaLib: https://github.com/Lukas22041/LunaLib
- Split-screen and input notes: https://github.com/cranebeaker/coop-anything `playbook/split-screen.md`
