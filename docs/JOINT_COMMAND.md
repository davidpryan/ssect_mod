# Joint fleet command

Archon track add-on, package `coop.joint`, 2026-11-28. Lets both players command the two fleets in a
shared battle and steer each other's fleets on the campaign map. **Not yet run in a live game.** All
code compiles against the 0.98a-RC7 API source (github.com/jaghaimo/starsector-api) and 90 unit
tests pass; engine behaviour behind the calls is unverified until the probe below runs.

Design answers (2026-11-28) this follows: partner commands through hotkeys over the
stream first, then a remote map (Q1); the allied admiral picks deployments, the flagship is always
added, and a partner hotkey deploys the next ship (Q9); partner orders are free (Q10, so
`coop.joint.cp` defaults to `FREE`); a "follow my partner" toggle (Q11, built in the main mod as
`coop_follow`; partner FOLLOW_ME requests drive it).

Wiring for the main mod is in [JOINT_COMMAND_HOOKS.md](JOINT_COMMAND_HOOKS.md). Everything is off
until host policy `coop.joint.mode` is set, and inert in any battle without the partner's fleet.

## What it adds

| Feature | Who uses it | How it reaches the engine | Needs network work |
| --- | --- | --- | --- |
| Wingman hotkeys: escort me, engage my target, rally on me, defend nearest objective, cancel, retreat damaged, all-out attack, cycle stance | the partner over Parsec (keys arrive as local keys), optionally the fighter | ally task manager for partner ships, player manager for the fighter's | none |
| Deploy-next hotkey (Left arrow): flagship first, then combat ships in fleet order, then civilians, within side 0's deployment points, 2 s apart | the partner over Parsec | `spawnFleetMember` on the real mirror member, tagged for Cooperative Combat | none |
| Remote tactical map: offered once per battle in a small dialog on the partner's machine. It draws the live battle, showing enemies only where side 0's fog reveals them, as the fighter sees them. The partner selects ships and gives right-click or armed orders, with accepted or refused feedback | the partner, in their paused campaign | same | `JOINT_ORDER` drained during combat, `JOINT_ORDER_ACK`, `JOINT_TACTICAL` |
| Command modes: own ships, co-admirals, fighter admiral, partner admiral | host policy | `JointCommandMode.canCommand` | none |
| Command points: free, vanilla pools, or a mod ledger (shared pot or one each) | host policy | `useCommandPoint` flag, or `JointCommandPoints` | none |
| Shared doctrine: automatic retreat under a hull or CR line, a fleet stance, for either or both fleets | host policy `coop.joint.doctrine` | retreat orders; `ShipAIConfig.personalityOverride` | none |
| Shared full retreat: the fighter's full retreat also pulls the partner's ships | host policy | per-ship `orderRetreat` on the ally manager | none |
| Transfer-of-command guard if a partner ship ever becomes selectable in the war room | host policy | `setPlayerShipExternal` (block) or a warning | none |
| Quiet allied admiral once the partner takes command | host policy, off by default | `AdmiralAIPlugin.setNoOrders(true)` after deployment | none |
| Campaign: follow my partner | each player | the main mod's `coop_follow` when wired (`JointHooks.setFollowToggle`); otherwise a built-in follow that keeps station, pauses when you steer and follows across jumps | none for the toggle |
| Campaign: requests to the partner (follow me, stop, come to me, go to a point or place, intercept, hold) under the receiver's consent: never, ask, always | each player | same, on the receiver's client | `JOINT_FLEET_REQUEST`, `JOINT_FLEET_REPLY` |
| Probe: one battle that answers the open engine questions | developer | logging only, plus three opt-in experiments | none |

## Engine facts it relies on

From the API source and the repo's own Phase 22 decompile notes:

- Side 0 has two task managers. `getTaskManager(true)` governs exactly the deployed members whose
  `DeployedFleetMemberAPI.isAlly()` is true; the war room binds only `getTaskManager(false)`. Vanilla
  code branches on the DFM flag (`NeuralLinkScript:316`, `DwellerCombatStrategyAI:60-102`,
  `ThreatCombatStrategyAI:71-146`), never on `ShipAPI.isAlly`. So every order is routed per ship to the
  manager its DFM flag names (`JointOrderPlan`), and one order touching both fleets becomes two steps.
- A paid order on an empty pool fails silently. `JointEngineTaskPort` reads every order back
  (`getAssignmentFor`, `isRetreating`) and the count it returns is what the engine confirmed.
- `IGNORE` is not offered (guarded out for allies); stations are never subjects; ships a person flies
  (the player ship, a Cooperative Combat pilot) are dropped from subjects.
- `FleetEncounterContext` keys recovery, XP and loot on `FleetMemberAPI.isAlly`; joint command never
  touches that flag (the probe's `flipMember` experiment does, and restores it).

## How an order flows

```text
hotkey (JointWingman)  ─┐
remote map (JOINT_ORDER)├─> JointOrderAuthority ──accepted──> JointOrderPlan ──> JointOrderExecutor ──> JointEngineTaskPort
doctrine (DOCTRINE seat)┘     mode, seq, rate,                one step per          catches per step     create/give, read back
                              subjects, target, CP            task manager
                                   │refused                                              │nothing took: refund CP
                                   └──────────── combat message (local) or JOINT_ORDER_ACK (remote) ◄──┘
```

Seats are relative to the battle: the fighter is whoever's machine runs it, the partner is the
other player. Remote orders carry increasing seqs and replays are dropped; hotkey orders use seq -1.
Queued remote orders are discarded when a battle starts, so nothing meant for an earlier battle is
replayed.

## Live checks (run the probe)

Launch the fighting machine with `-Dcoop.joint.probe=read,order` for the first ally battle,
`read,flipShip` for the second and, on a throwaway save, `read,flipMember` for the third. Every line
starts with `Coop joint probe` in `starsector.log`.

| # | Question | Log line that answers it | Changes |
| --- | --- | --- | --- |
| 1 | Is there an allied admiral on side 0, and of what class? | `side-0 admiral <class>` | whether quiet-admiral works |
| 2 | Do combat plugins advance while paused? | `advance runs while combat is paused`. A no shows as `Coop combat plugins are not advanced while combat is paused` | whether the render-pass fallback is ever used |
| 3 | Ally command-point pool at frame 1, and whether it is a separate object | `frame 1 CP player ..., ally ..., same manager object false` | default CP mode |
| 4 | Which ally flags partner ships carry, and which manager reports their assignment | `ship p:... ship.isAlly=... member.isAlly=... dfm.isAlly=... playerMgr=... allyMgr=...` | routing |
| 5 | Does an ally-manager ENGAGE stick against the allied admiral? | `order read-back after 2s` and `after 5s` still `allyMgr=ENGAGE` | whether to quiet the admiral |
| 6 | Does `ShipAPI.setAlly(false)` move a ship into the war room? | `flipShip ... after ... dfm.isAlly=...`, then try to select it on the tactical map | the integration thread's `coop.jointCommand` |
| 7 | Does `FleetMemberAPI.setAlly(false)` before deployment put partner reserves in your deploy list? | `flipMember: cleared ...`, then look at the deploy dialog | "one commander" route |
| 8 | Enemies visible to side 0 | `enemies N, visible to side 0 M` | that the map's fog filter hides some and shows the rest |
| 9 | Combat member ids map to the owner's ids | `memberId=...` against the owner's roster | `JointHooks.setIdentity` |

Then, with `-Dcoop.joint.mode=OWN_SHIPS` (no other wiring needed, the defaults read `-D` flags):

| Do this (partner, over Parsec) | Pass | Fail |
| --- | --- | --- |
| Fly the flagship, three wingmen alive, press Home | log `Coop joint order PARTNER ESCORT ... applied to 3`; three ships form on you; "3 escorting you" on screen | `refused (ENGINE_REFUSED)` or no log line |
| Target an enemy, press Page Up | wingmen turn on it; `ENGAGE ... applied to N` | refused |
| With ships held in reserve, press Left arrow | a partner ship enters from the bottom edge; `Coop joint deploy: <name> spawned true, dfm.isAlly=true` | `spawned false`, or `dfm.isAlly=false` (it joined the fighter's war room) |
| Press Left arrow twice quickly | second press says "one ship at a time" | two ships |
| Press Page Down | wingmen back on the allied admiral's orders | refused |
| Battle with no partner fleet | `Coop joint command idle: no partner fleet here`, keys do nothing | anything else |

Then the partner's map. It needs the `JOINT_*` messages on the wire (HOOKS step 4):

| Do this | Pass | Fail |
| --- | --- | --- |
| Joint command on. The partner's fleet joins the other player's battle | the partner's machine shows "Open tactical map" or "Close", and the log has `Coop joint map will be offered for this battle` | no dialog |
| Open tactical map | the battle draws with own, partner and visible enemy ships, and `Coop joint map opened WxH` is logged | blank panel, or the game errors out |
| Select own ships, right-click an enemy | `Coop joint order PARTNER ENGAGE ... applied to N` on the fighter's log, and "accepted" on the map's status line | `refused`, or no answer within 3 s |
| Fighter pauses combat for a minute while the partner gives orders | the orders still apply, and no `no BATTLE_STATUS for` warning appears on the partner's log | the partner's world unfreezes or shows a battle-over banner |
| Esc twice, then Close | the map closes, then the dialog closes, and no second offer comes this battle | it reopens |
| Battle ends with the map open | the map and dialog close by themselves | they stay up |

## Known limits

- The hotkey defaults (Home, End, Page Up, Page Down, Delete, arrow keys) are believed unbound in
  vanilla combat and do not overlap Cooperative Combat's player 2 keys; check on first run.
- Partner-side remote orders arrive only if the main mod drains `JOINT_ORDER` from the combat frame
  (Phase 22's inbound gap). Until then, use the hotkeys.
- Stance writes `ShipAIConfig.personalityOverride` and asks for a re-evaluation; whether the ship
  AI reads it live is unverified. Stances are restored at combat end.
- The tactical map panel is plain GL11 and has never been drawn. The mouse button number for middle
  drag is assumed. Its dialog has not been opened in game either. The log shows
  `Coop joint map opened WxH` when it does.
- After "Close", the map is not offered again until the next battle.
- Follow uses `setMoveDestination`, so a click always wins; it pauses six seconds and resumes.
