# Joint fleet command

Archon track add-on, package `coop.joint`, 2026-11-28. Lets both players command the two fleets in a
shared battle and steer each other's fleets on the campaign map. **Not yet run in a live game.** All
code compiles against the 0.98a-RC7 API source (github.com/jaghaimo/starsector-api) and 154 unit
tests pass; engine behaviour behind the calls is unverified until the probe below runs.

Design answers (2026-11-28) this follows: partner commands through hotkeys over the
stream first, then a remote map (Q1); the allied admiral picks deployments, the flagship is always
added, and a partner hotkey deploys the next ship (Q9); partner orders are free (Q10, so
`coop.joint.cp` defaults to `FREE`); a "follow my partner" toggle (Q11, built in the main mod as
`coop_follow`; partner FOLLOW_ME requests drive it). Later answers: co-admirals under Archon mode
(J1); the fighting player orders the partner's ships from the war room if probe check 6 passes, with
modifier hotkeys as the fallback (J2); order keys are Right Ctrl or Right Option plus your
Cooperative Combat keys (J4), with Mac defaults on a Mac; either player's full retreat pulls both fleets (J9); either player edits the shared doctrine,
which the host's campaign keeps (J8).

Wiring for the main mod is in [JOINT_COMMAND_HOOKS.md](JOINT_COMMAND_HOOKS.md). Everything is off
until host policy `coop.joint.mode` is set, and inert in any battle without the partner's fleet.

## What it adds

| Feature | Who uses it | How it reaches the engine | Needs network work |
| --- | --- | --- | --- |
| Wingman hotkeys (Right Ctrl or Right Option plus a key, see "Keys"): escort me, engage my target, rally on me, defend nearest objective, cancel, retreat damaged, all-out attack, cycle stance | the partner over Parsec (keys arrive as local keys) for their own ships; the fighter for the partner's ships, as the fallback while the war room cannot show them | the task manager each ship's DFM flag names (the ally manager for partner ships) | none |
| Deploy-next hotkey (the modifier plus your Pilot Next Ship key, Insert on a PC and N on a Mac by default): flagship first, then combat ships in fleet order, then civilians, within side 0's deployment points, 2 s apart | the partner over Parsec | `spawnFleetMember` on the real mirror member, tagged for Cooperative Combat | none |
| Remote tactical map: offered once per battle in a small dialog on the partner's machine. It draws the live battle, showing enemies only where side 0's fog reveals them, as the fighter sees them. The partner selects ships and gives right-click or armed orders, with accepted or refused feedback | the partner, in their paused campaign | same | `JOINT_ORDER` drained during combat, `JOINT_ORDER_ACK`, `JOINT_TACTICAL` |
| Battle view: "Fly your ship (battle view)" in the same dialog, or "Fly it from here (battle view)" on the join any battle prompt once a ship is picked, draws the fighter's battle on the partner's own screen with the game's sprites, centred on the partner's ship, and the partner's WASD and mouse fly that ship as Cooperative Combat player 2 (mouse aim included). Tab switches between it and the map (from the map dialog). See `archon-coop/features/battle-view/README.md` | the partner, in their paused campaign, instead of Parsec | Cooperative Combat player 2 reads engine custom data `coop.remotePilot.p2` | `JOINT_VIEW`; `JW1` and `JK1` lines inside `JOINT_ORDER` |
| Join any battle: when either player fights, the other picks one ship of that battle to fly as Cooperative Combat player 2, their fleet there or not (see `docs/ARCHON_TRACK.md` "Join any battle") | the other player, in their paused campaign, then with Watch and fly (`archon-coop/BATTLE_STREAM.md`) or over Parsec | `spawnFleetMember` for a reserve; Cooperative Combat through engine custom data | join lines in `BATTLE_STATUS`, `JP1` lines in `JOINT_ORDER` |
| Command modes: own ships, co-admirals, fighter admiral, partner admiral | host policy | `JointCommandMode.canCommand` | none |
| Command points: free, vanilla pools, or a mod ledger (shared pot or one each) | host policy | `useCommandPoint` flag, or `JointCommandPoints` | none |
| Shared doctrine: automatic retreat under a hull or CR line, a fleet stance, for either or both fleets. Either player sets it in the "Shared doctrine" block on the Coop Options page (J8) | host policy `coop.joint.doctrine`, saved with the campaign | retreat orders; `ShipAIConfig.personalityOverride` | `JOINT_DOCTRINE` carries a guest's edit to the host |
| Shared full retreat: the fighter's full retreat also pulls the partner's ships, including any that deploy afterwards, and deploy-next is refused while it lasts (on by default) | host policy | per-ship `orderRetreat` on the ally manager | none |
| Transfer-of-command guard if a partner ship ever becomes selectable in the war room | host policy | `setPlayerShipExternal` (block) or a warning | none |
| Quiet allied admiral once the partner takes command | host policy, off by default | `AdmiralAIPlugin.setNoOrders(true)` after deployment | none |
| Campaign: follow my partner | each player | the main mod's `coop_follow` when wired (`JointHooks.setFollowToggle`); otherwise a built-in follow that keeps station, pauses when you steer and follows across jumps | none for the toggle |
| Campaign: requests to the partner (follow me, stop, come to me, go to a point or place, intercept, hold) under the receiver's consent: never, ask, always | each player | same, on the receiver's client | `JOINT_FLEET_REQUEST`, `JOINT_FLEET_REPLY` |
| Probe: one battle that answers the open engine questions | developer | logging only, plus three opt-in experiments | none |

## Keys

Hold **Right Ctrl or Right Option** (Right Alt on a PC) and press a key (design J4). Either modifier
works on every computer: a Mac keyboard has no Right Ctrl, and a partner on a Mac typing over Parsec
into a PC arrives as Right Alt. The computer the game runs on (`JointPlatform`, from `os.name`) only
decides which one messages name and which one an older fork is told about.

The partner's keys are their own Cooperative Combat player 2 keys: the Cooperative Combat fork
publishes them at combat start (`coop.ccKeys.p2`), so the orders follow whatever the player bound
there. While a modifier is held the fork ignores its keys (`coop.orderModifierKeys`, and
`coop.orderModifierKey` for an older fork, which then knows only the first modifier), so an order
press never also fires, turns or vents the ship. Without the updated fork the orders sit on
Cooperative Combat's default keys and a press also reaches the ship.

Cooperative Combat's player 2 keys are on the numpad, which a Mac keyboard lacks. The fork's
**Keyboard layout** choice (LunaLib, Player 2 tab: Automatic, PC, Mac) moves keys still at those
defaults to Mac keys when the game runs on a Mac (Automatic), always (Mac: for a partner typing on a
Mac over Parsec into a PC) or never (PC: a PC keyboard on a Mac). Keys a player changed stay as set.
The orders follow, because the fork publishes the keys in use.

The fighting player's keys are the navigation block, ordering the partner's ships (design J2). A Mac
keyboard reaches Home, End, Page Up, Page Down and forward Delete only with fn, so on a Mac 8, 9, 0,
backslash and delete give the same orders. The two sets share no key, which is how the plugin knows
who pressed; if a player moves a Cooperative Combat key onto a fighter key, the partner keeps it.

| Order | Partner: modifier plus your Cooperative Combat key (PC default / Mac default) | Fighter: modifier plus (PC / also on a Mac) |
| --- | --- | --- |
| Engage my target | Fire (Numpad 0 / ;) | Page Up / 9 |
| Escort me (the three nearest) | Decelerate (Numpad 5 / M) | Home / 8 |
| Rally on me | Backwards (Numpad 2 / K) | End / 0 |
| Cancel orders | Hold Fire (Numpad - / -) | Page Down / backslash |
| Retreat the damaged | Vent (Numpad / / /) | Delete / delete |
| All-out attack | Forward (Numpad 8 / I) | Up arrow |
| Defend the nearest objective | Shield (Numpad + / comma) | Down arrow |
| Cycle stance | Weapon group (Enter / Enter) | Right arrow |
| Deploy the next ship | Pilot Next Ship (Insert / N) | Left arrow |

The Mac player 2 keys in full: I and K forward and back, J and L turn, H and ' strafe, M slow down,
; fire, N pilot next ship, comma shield, period system, / vent, - hold fire, = autofire, P fighters,
Enter and the brackets as on a PC (`STARSECTOR_COOP_PAIRING.md` in the fork). On the partner's own
tactical map, Cmd+A selects all on a Mac as Ctrl+A does, and Home is fn + Left.

`coop.joint.partnerKeys` and `coop.joint.fighterKeys` override single actions
(`ESCORT_ME=59,CANCEL_ALL=0`; an action given a key loses its other keys) or the modifier: the first
`MODIFIER=` replaces the pair, a further one adds a key, and `MODIFIER=0` needs none. The log line
`Coop joint keys (MAC): partner 9 on their own Cooperative Combat keys, modifier [184, 157]; fighter
14, modifier [184, 157]` says which set a battle uses (`(PC)`, 9 fighter keys and `[157, 184]` on a
PC). The fighter's keys still obey the command mode: with `OWN_SHIPS` they are refused.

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

Then the hotkeys, with `coop.joint.mode` `CO_ADMIRALS` (its default, in force while Archon mode is on). Keys as in "Keys",
with Cooperative Combat's default player 2 bindings:

| Do this | Pass | Fail |
| --- | --- | --- |
| Battle starts with the partner's fleet | log `Coop joint keys (PC): partner 9 on their own Cooperative Combat keys, modifier [157, 184]` (`(MAC)` and `[184, 157]` on a Mac; `default keys` with the old fork) | no line |
| Partner flies the flagship, three wingmen alive, holds Right Ctrl and presses Numpad 5 | log `Coop joint order PARTNER ESCORT ... applied to 3`; three ships form on them; "3 escorting you" on screen; their own ship does not slow down | `refused (ENGINE_REFUSED)`, no log line, or the ship also decelerates |
| Partner targets an enemy, Right Ctrl + Numpad 0 | wingmen turn on it; `ENGAGE ... applied to N`; the partner's ship does not fire | refused, or it fires |
| With ships held in reserve, partner presses Right Ctrl + Insert | a partner ship enters from the bottom edge; `Coop joint deploy: <name> spawned true, dfm.isAlly=true` | `spawned false`, or `dfm.isAlly=false` (it joined the fighter's war room) |
| Right Ctrl + Insert twice quickly | second press says "one ship at a time" | two ships |
| Partner presses Numpad 0 without Right Ctrl | the ship fires, no order | an order |
| Fighting player holds Right Ctrl and presses Home | the partner's ships near you escort you; `Coop joint order FIGHTER ESCORT ...` | refused under `CO_ADMIRALS`, or your own ships move |
| Partner presses Right Ctrl + Numpad - | wingmen back on the allied admiral's orders | refused |
| Fighting player orders a full retreat, then the partner presses Right Ctrl + Insert | every partner ship on the field heads out ("Full retreat: the partner's ships are leaving too", once), and the deploy is refused with "everyone is retreating" | a partner ship stays and fights, or a new one deploys |
| Battle with no partner fleet | `Coop joint command idle: no partner fleet here`, keys do nothing | anything else |
| Partner holds Right Option (Right Alt on a PC) instead of Right Ctrl and presses their Decelerate key | the same escort order as with Right Ctrl, and their ship does not slow down | nothing, or the ship slows (an older fork that knows one modifier) |
| On a Mac: the fork's log has `Player 2 keys: Mac keys for any left at the PC defaults`; the partner holds Right Option and presses M, then ;, then N | escort, engage, next ship, as with the numpad on a PC; plain ; fires and plain I accelerates | `as set` on a Mac with Automatic, or a Mac key also does something in vanilla combat (then rebind it in LunaLib and note which) |
| On a Mac: the fighting player holds Right Option and presses 8 | the partner's ships near you escort you, as Home does | nothing; or Right Option is reported as Left Option (the log's fighter modifier list never matches; set `MODIFIER=56`) |

Then the partner's map. It needs the `JOINT_*` messages on the wire (HOOKS step 4):

| Do this | Pass | Fail |
| --- | --- | --- |
| Joint command on. The partner's fleet joins the other player's battle | the partner's machine shows "Open tactical map" or "Close", and the log has `Coop joint map will be offered for this battle` | no dialog |
| Before anyone opens the map | the fighter's log has `Coop joint map not open on the partner's side: tactical every 1000 ms` | no such line |
| Open tactical map | the battle draws with own, partner and visible enemy ships, and `Coop joint map opened WxH` is logged; the fighter's log switches to `tactical every 150 ms`; moving ships glide rather than hop six or seven times a second, and a click on a moving ship selects it | blank panel, the game errors out, the fighter stays at 1000 ms, or ships stutter, overshoot and spring back |
| Select own ships, right-click an enemy | `Coop joint order PARTNER ENGAGE ... applied to N` on the fighter's log, and "accepted" on the map's status line | `refused`, or no answer within 3 s |
| Fighter pauses combat for a minute while the partner gives orders | the orders still apply, and no `no BATTLE_STATUS for` warning appears on the partner's log | the partner's world unfreezes or shows a battle-over banner |
| Esc twice, then Close | the map closes, then the dialog closes, and no second offer comes this battle; the fighter's log goes back to `tactical every 1000 ms` | it reopens, or the fighter stays at 150 ms |
| Battle ends with the map open | the map and dialog close by themselves | they stay up |

Then the shared doctrine (J8), on the Coop Options intel page, "Shared doctrine" block:

| Do this | Pass | Fail |
| --- | --- | --- |
| Host presses "Change to 20%" on the hull line | both pages show 20% within a second or two; both feeds say `Co-op: the shared doctrine is now retreat below 20% hull, both fleets.` | the guest's page stays at off |
| Guest presses "Change to steady" on the stance | the guest's block says "Sent to the host", then shows steady; the host's log has `Coop joint doctrine from the partner: retreat below 20% hull, steady stance, both fleets` | it stays at "Sent to the host" |
| Host saves, quits and reloads, then the guest reconnects | the doctrine is still set on both pages | it is back to off |
| Joint battle with the 20% hull line | a ship of either fleet that drops under 20% hull retreats by itself; the fighter's log has `Coop joint order DOCTRINE RETREAT` | it keeps fighting |

## Known limits

- Right Ctrl and Right Option are believed unbound in vanilla combat, and Parsec and Steam Remote
  Play are believed to pass them through; check on first run. If either fails, set `MODIFIER=` to
  another key in `coop.joint.partnerKeys`, and the fork follows it. Cmd is not offered on a Mac:
  Cmd+H hides the game and Cmd+Q quits it.
- The Mac player 2 keys and the fighter's Mac keys come from the game manual's list of vanilla keys,
  not from the controls screen; the first Mac battle confirms none of them also acts in vanilla.
- While anyone holds a modifier the fork ignores every player's keys, so the fighting player's
  orders also pause the partner's ship for that moment.
- Stance writes `ShipAIConfig.personalityOverride` and asks for a re-evaluation; whether the ship
  AI reads it live is unverified. Stances are restored at combat end.
- The tactical map panel is plain GL11 and has never been drawn. The mouse button number for middle
  drag is assumed. Its dialog has not been opened in game either. The log shows
  `Coop joint map opened WxH` when it does.
- After "Close", the map is not offered again until the next battle.
- Follow uses `setMoveDestination`, so a click always wins; it pauses six seconds and resumes.
