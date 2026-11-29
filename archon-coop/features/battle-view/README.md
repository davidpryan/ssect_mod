# Battle view: fly your ship in your partner's battle from your own screen

Branch `archon/battle-view` (on top of `archon/remote-pilot`). This is one of two Parsec
replacements being beta-tested; the other is the built-in video stream, "Watch and fly"
(`archon-coop/BATTLE_STREAM.md` on branch `claude/project-thread-37xlvh`, pull request #19).
`archon-coop/research/PARSEC_ALTERNATIVES.md` compares them.

**Status: compiled against the real 0.98.5a-RC9 jars and unit-tested (see Checks). It has not run in
a live game yet.** The steps below are the first live test.

The full HUD below (ship panel, weapons panel, minimap, M battle map, range arcs) comes from branch
`claude/project-thread-ovi0uk`, pull request #24 (on top of #21, which is merged). Without it the HUD is
the short version: hull and flux bars, CR, the system, the selected group and the target.

## What it does

When your partner fights, the battle runs on their machine only. Until now you flew in it over
Parsec. With this branch you fly from your own game, in either of two places:

- **The "join this battle" prompt** that opens in your game when your partner's battle starts (from
  main's *join any battle*). Pick a ship (your own fleet's ships are at the top when you fight
  alongside), and once you fly it, choose **Fly it from here (battle view)**. This works even when
  your fleet is not in the battle.
- **The joint tactical map dialog**, which comes up when you close the prompt and your fleet fights
  alongside (*Fight Alongside*): choose **Fly your ship (battle view)**. There you take a ship with N
  (or the auto-pilot hand-off gives you your flagship), and Tab switches between the view and the map.

Either way:

- Your partner's game sends a picture of the battle about 20 times a second: every ship, its
  weapons, shields and engines, every shot, missile, beam and asteroid near your ship, the
  objectives and explosions. Enemies hidden by fog of war are not sent.
- Your game draws that picture with the game's own sprites (hulls, turrets, missiles, the battle's
  backdrop), centred on your ship, with your own zoom. It plays about 100 ms behind the newest
  picture so ships move smoothly however unevenly the pictures arrive.
- Your keyboard and mouse fly your ship, which is Cooperative Combat's player 2 on your partner's
  machine. **The mouse aims** (new in this fork: player 2's guns used to point straight ahead):
  your mouse becomes the ship's cursor, so the game turns your selected weapon group toward it, Fire
  shoots at it, and an omni shield faces it.
- A HUD shows your ship and the battle around it:
  - **Ship panel** (bottom left): hull and flux in points and as bars (hard flux brighter), armor
    left over the whole hull, the shield, or the ship's right-click system by its own name (a phase
    cloak, for example), and whether it is up, overload or vent time
    left, the ship system with its cooldown or charges, speed against top speed and zero-flux
    boost, CR and the peak time left (or "past peak: CR falling"), and for carriers each fighter
    wing (alive out of its size, how many are rearming) with the engage or regroup order.
  - **Weapons panel** (bottom right): every weapon group, autofire marked, the selected group
    highlighted; each weapon by its name with a colour mark for ballistic, energy or missile, ammo
    left, a small bar while it reloads, and DISABLED when it is knocked out. The same weapons in one
    group share a row ("2x Heavy Mauler 37/80"). With little room the other groups fold to one line.
  - **Minimap** (top right): the whole battle area with every ship you can see (you in blue, the
    other player and allies in green, enemies in red), objectives, and a white box for what your
    view shows.
  - **Target** (under the minimap): your target's name, hull and flux, its distance, and whether
    your selected group reaches it ("IN RANGE" or "out of range").
  - **Range arcs**: faint arcs in the battle for each working weapon of the selected group, from its
    own mount, so you can see what you can hit.
  - **Battle map** (M): a large map over the view with a grid, ship markers by size, objective names
    and labels for you, the other player and your target. You keep flying while it is open, and
    the mouse aims at the spot it points to on the map. M or Esc closes it.

The visuals are simpler than the real game: no particles, damage decals, weapon recoil, weapon
glows or missile trails. Plasma shots are glowing balls; flak bursts, missile blast areas, hits and
ship deaths are plain expanding flashes in the game's own colours.

### Keys in the battle view

| Key | Does |
| --- | --- |
| W, S | accelerate, back off |
| A, D | turn |
| Q, E | strafe |
| X | decelerate |
| Mouse | aim |
| Left mouse | fire the selected group |
| Right mouse | shield or phase cloak on or off |
| F | ship system |
| V | vent flux |
| G | next weapon group |
| C | autofire for the selected group |
| H | hold fire |
| Z | pull back fighters |
| R, T | next, previous target |
| N | take the next ship (Cooperative Combat's Pilot Next Ship) |
| Mouse wheel | zoom |
| M | battle map on or off (not if you gave M to a flying key) |
| Tab | switch to the tactical map, Tab there comes back (map dialog route only) |
| Esc | with the battle map open, close the map; otherwise close the view. Your keys let go at once, but the ship stays yours and drifts until you reopen the view; on the join prompt, *Stop flying* gives it back to the AI |

To change them, add `-Dcoop.joint.pilotKeys=ACTION=KEY,...` to your own game's launch line, for
example `-Dcoop.joint.pilotKeys=FIRE=SPACE,USE_SYSTEM=LSHIFT`. Keys are LWJGL names (`SPACE`,
`LSHIFT`, `UP`) or `MOUSE1` to `MOUSE3`. An action you list loses its default key.

## What both players need

| | The player whose battle it is ("fighter") | The player who joins ("partner") |
| --- | --- | --- |
| starsector-coop | this branch | this branch |
| Cooperative Combat fork | this branch (it reads the partner's keys and mouse) | not needed for the view |
| Coop Options | *Archon mode* on (joint command on), or *Partner commands own ships in battle* set. Without joint command the prompt leaves the battle view out | the same session rules |
| LunaLib, Cooperative Combat, Player 2 tab | player 2 needs keys (the defaults are fine). For the map dialog route, also *Partner ships only* and *Auto-pilot my flagship* on, so the partner gets their flagship by itself | nothing |

Either player can end up fighting, so in practice both games want the same settings.

The fighter's own Cooperative Combat player 2 keys keep working at the same time. If the fighter
uses player 2 for a couch partner, put `-Dcoop.joint.pilotPlayer=3` on the fighter's launch line
and set player 3's keys in LunaLib (player 3 is off until its keys are set). The join prompt always
hands its ship to player 2, so with player 3 use the map dialog route and take a ship with N.

Optional, fighter's launch line: `-Dcoop.joint.viewRate=30` sends 30 pictures a second instead of
20 (5 to 30). More is smoother and costs more upload.

## Install (Mac)

Follow `archon-coop/MAC_QUICKSTART.md` for the first-time setup, then:

```sh
cd ~/ssect_mod
git fetch origin
git checkout archon/battle-view
./archon-coop/mac/coop-mac.sh install
```

If you use a second window, also run `./archon-coop/mac/coop-mac.sh install ~/Applications/Starsector-Guest.app`.

`install` builds both mods from the branch you have checked out and copies them into the game. Run
it again after every `git pull`. To go back, `git checkout main` and run `install` again.

To try both Parsec alternatives from one install, check out `archon/battle-view-combined` instead
(the integration preview plus this branch). There the prompt and the map dialog offer **Fly it from
here (battle view)** / **Fly your ship (battle view)** and **Watch and fly** side by side, and Tab in
the map goes to whichever of the two you used last.

## Test 1: one Mac, two windows

Set up the two windows as in section 4 of `MAC_QUICKSTART.md` (host app and guest copy, joined
over 127.0.0.1). Both games must be **windowed, side by side and both visible**: macOS slows down a
game whose window is hidden or minimised, and that game would be the one running the battle. Only
the window in front gets the keyboard, which is exactly what this test wants: you fly from the
guest window while the host window runs the battle.

1. Host window: Coop Options, check *Archon mode* is on. LunaLib settings, Cooperative Combat,
   Player 2: turn on *Partner ships only* and *Auto-pilot my flagship*.
2. Guest window: turn on **Fight Alongside** on the ability bar, then *Follow Partner* so the fleets
   stay together.
3. Host window: attack a small pirate fleet, deploy, and start the battle.
4. Guest window: the "join this battle" prompt appears. Pick your flagship (your ships are at the
   top). When the prompt says `You fly <ship>`, choose **Fly it from here (battle view)**.

| # | Check | Pass | Fail |
| --- | --- | --- | --- |
| 1 | The view opens | Within a second you see the battle: real ship sprites, the backdrop, your partner's ships with green corners, yours | It stays on "Waiting for the battle picture" (send both logs) |
| 2 | Your ship | The top line reads `Flying: <the ship you picked>` | It says you fly no ship (send both logs) |
| 3 | Flying | W, A, S, D move and turn your ship within about 0.2 s, in both windows | No response, or only in one window |
| 4 | Aiming and firing | Turrets in the selected group follow your mouse; the left button fires at it; the host window shows a cyan ring and cross where you aim | Guns point straight ahead only |
| 5 | Shield and system | Right mouse raises and lowers the shield; an omni shield faces the mouse; F fires the system; the HUD shows its cooldown | |
| 6 | Smoothness | Ships move smoothly; the top line says about `20/s, 100 ms behind` | Ships jump or stutter (note the numbers on the top line) |
| 7 | Pause | Host presses Space: the view says PAUSED and everything stops; unpausing resumes | Ships keep drifting while paused |
| 8 | Esc | Esc closes the view and you are back on the prompt; your ship stops doing what you held (it drifts); *Fly it from here* opens the view again | Stuck, or the ship keeps doing the last thing you held |
| 9 | Explosions | A ship destroyed near you shows an orange flash | |
| 10 | The end | When the battle ends the dialog closes by itself | The view stays up after the battle |
| 11 | Lost ship | Let your ship die: the view says you fly no ship; Esc shows the list again with a note that it was lost; pick another and reopen the view | The view keeps showing the wreck as yours |
| 12 | The map route | Next battle, choose *Not this battle* on the prompt. The joint tactical map dialog comes up: *Fly your ship (battle view)* opens the same view; within 20 s you get your flagship (the auto-pilot hand-off) or press N; Tab switches to the map and back | No map dialog after closing the prompt |
| 13 | Without your fleet | Turn off *Fight Alongside* and move the guest fleet away. Host fights again: the prompt still lists the host's ships; pick one and open the view; flying works the same | The view stays on "Waiting for the battle picture" |

### HUD and maps (same battle as Test 1)

| # | Check | Pass | Fail |
| --- | --- | --- | --- |
| 16 | Ship panel | Bottom left shows hull and flux in points, armor %, the shield line, the system and CR with peak time; take some hits and the numbers drop like the host window's | A panel with only bars (the host runs an older build: update both) |
| 17 | Weapons panel | Bottom right lists every group with the right weapon names; G moves the highlight; C marks autofire; missile ammo counts down as you fire | Names show as ids like `heavymauler` (send the partner's log) |
| 18 | Minimap | Top right shows the whole map; ships move on it; your view's white box follows you | Empty or ships in the wrong place |
| 19 | Target and range | Press R: the target shows under the minimap with its distance; fly toward it and the line turns to IN RANGE about when your guns can reach | Always out of range, or no line |
| 20 | Range arcs | Faint arcs come out of your selected group's guns and change with G | |
| 21 | Battle map | M opens the big map; you can still fly and fire; pointing at a spot on the map aims there; M or Esc closes it, and the next Esc closes the view | Esc closes the whole view while the map is open |

## Test 2: two computers

The same steps, with `role <app> host` on the fighter's computer and `role <app> guest <host's
address>` on the partner's (section 4 of `MAC_QUICKSTART.md`). Also check:

| # | Check | Pass |
| --- | --- | --- |
| 14 | Upload | The fighter's log line when the view closes (or the battle ends), `Coop battle view closed: N frames sent, about X bytes each`, shows X under about 30,000 in a normal battle (20 pictures a second at 30 KB is 600 KB/s) |
| 15 | Over the internet | Flying still works at the delay your connection has; the top line's "behind" figure grows by about the one-way trip |

## Content check: every weapon, hull, wing and system

A check that goes through everything the game (and any content mod) has and says how the battle
view handles each one. It runs on one game; no partner is needed.

1. Run `./archon-coop/mac/coop-mac.sh viewcheck host on` (it puts `-Dcoop.viewcheck=1` on the launch
   line; `testoff` takes it off again) and start the game.
2. Load any save. The data half runs once, right away: every weapon, hull (stations and modules
   included), fighter wing and ship system spec, through the same rules the view uses. The log says
   `Coop view check (data): N checks: a ok, b notes, c warnings, d failures`, then one line per
   warning or failure.
3. Open the Simulator from the refit screen and start any battle. After 1.5 s the combat half fires
   one shot of every weapon that fires shots, 16 at a time, at an empty spot away from every ship,
   removes each shot the next frame (before it can hit anything), and checks each one the way the
   partner would get it: the view can draw it, it is drawn as the kind its data says (streak,
   sprite bullet, plasma glow, missile), its sprite loads, and it survives the wire. It also sets
   off one harmless blast (no damage, collides with nothing) and reads every ship in the battle as
   if a partner flew it. It takes about 20 seconds; a battle message says when it is done.
4. The report is `saves/common/coop_viewcheck.json.data` (inside `Starsector.app`). Send it, or the
   log lines, back.

Pass: no `failure` lines. A `warning` names something drawn plainer than it should be (a sprite
that does not load, a weapon named by its id); a `note` is a known limit, such as a weapon with its
own script, whose extra visuals are not in the picture (those are listed but not fired: fire them
by hand in the Simulator with the view open from a partner game).

The bridge verb `viewcheck` does the same from the test runner (`{"run":true}` sweeps the data
now, `{"combat":true}` arms the firing for the next battle of any kind) and returns the report so
far. It is not in the `test` verb set; launch with `coop.debug.bridge.verbs=test,viewcheck`.

## What to look for in the logs

`find /Applications/Starsector.app -name starsector.log` prints where a log is.

Fighter's log:
- `Coop joint command active: ...`, or `idle: no partner fleet here (a partner who joined still
  flies)` when the partner's fleet is not in the battle. Both stream the view.
- `Player 2 now flies <ship> (starsector-coop request N)` (from the Cooperative Combat fork) when the
  partner's pick lands.
- `Coop battle view open on the partner's side: a frame every 50 ms` when the partner opens it.
- `Coop joint remote pilot flying as Cooperative Combat player 2` while the partner is flying, and
  `let go (no input for 600 ms)` after.
- `Coop battle view closed: N frames sent, about X bytes each, largest Y` when it closes.
- `Coop battle view skipped one thing it could not read` (up to 5 times, with the exception) if a
  modded ship or weapon is odd. Send these.

Partner's log:
- `Coop battle view opened from the join battle dialog WxH; keys: ...` (or `from the tactical map
  dialog`) when you open it.
- `Coop battle view could not load sprite ...` names a sprite your game could not find.
- `Coop battle view could not draw a frame` (with the exception) means a drawing bug. Send it.

## Known limits

- The picture is simplified (see above). Ship sprites, weapons, shields, engine flames, beams,
  bullets, plasma, missiles, blasts, hit flashes and asteroids are drawn; particles, damage decals
  and EMP arcs are not (the game offers no list of arcs to read). A weapon or ship system with its
  own script draws its usual shots and beams, but not the extra effects its script makes.
- A weapon's barrel sprite is read from `data/weapons/<id>.wpn`; a modded weapon whose file lives
  elsewhere is drawn without its barrel.
- Only one partner flies: player 2 by default (or 3 through the map dialog route). Joint command
  orders from the map keep working at the same time.
- Joint command has to be on (*Archon mode*, or the host's joint command mode): the fighter's game
  streams the view from its joint command script. Simulator and mission battles are not covered.
- Closing the view does not hand the ship back to the AI; *Stop flying* on the join prompt does.
- On one Mac, the window you are not using runs slower if macOS hides it.

## How it works (for whoever changes it)

| Piece | Where | What it does |
| --- | --- | --- |
| `JointViewFrame` | starsector-coop `coop.joint` | the picture: a line-based text codec with a 48 KB budget (far shots dropped first). The pilot's own ship adds `K` (hull, armor, flux, shield, timers, peak time), one `L` per weapon in every group and one `W` per fighter wing, sent before the ships; an older partner skips them |
| `JointViewCapture` | fighter | reads the engine into a frame; numbers ships and shot kinds for the battle; fog of war applied; flak and blast areas, hits and deaths become `X` blasts |
| `JointViewContent`, `JointViewCheck`, `JointViewCheckCombatPlugin` | one game | the content check: pure rules per weapon, hull, wing and system; the data sweep at game load; the live firing in the Simulator |
| `JointViewDefSchedule` | fighter | sends each sprite definition once when it appears, then repeats it every 3 s |
| `JointViewWatch` | both | `JW1|open` every 2 s while the view is open, `JW1|closed` when it closes, inside `JOINT_ORDER`; the stream stops 6 s after the last `open` |
| `JointCommandCombatPlugin` | fighter | streams `JOINT_VIEW` at the set rate while the view is open, also from the paused render pass and also when no partner fleet is in the battle (join any battle) |
| `JointBattleViewWindow` | partner | the view as a large custom visual dialog over `JoinBattleDialog` (flying page) or `JointMapDialog`; every close lets go of the keys and stops the stream |
| `JointViewSession`, `JointViewModel`, `JointViewClock` | partner | play frames back on the fighter's clock about two frames behind, ships interpolated, shots moved on their velocity, coasting at most 250 ms when frames stop |
| `JointBattleHud` | partner | the HUD's text and layout without drawing: the minimap and battle map fit (`MapFit`), the weapon rows, the ship and wing lines, the target's range; unit-tested |
| `JointBattleViewPanel`, `JointViewSprites` | partner | draws with `SpriteAPI` and GL11 in world units under one matrix; sends the keys and mouse as `JK1` lines (`JointPilotSender`) |
| `RemotePilot`, `KeyToCommand`, `CoOpShipAI` | Cooperative Combat fork | read `coop.remotePilot.p2` as player 2's keys and aim; write `coop.pilotedShip.p2` (the ship player 2 flies, which join any battle reads too) |

## Checks run

- Both mods compiled against the real 0.98.5a-RC9 jars (the jars stay out of the repository).
- starsector-coop: the joint package's tests, including 37 battle view tests. `JointBattleHudTest`
  covers the loadout records (round trip, an older fighter or partner, the budget keeping them), the
  armor sum, the weapon rows and folding, the target range, the ship and wing lines, and both maps'
  fit and placement; `JointBattleViewDialogsTest` also checks that M opens the battle map and Esc
  closes it before the view. `JointBattleViewTest`
  covers the codec round trip, budget, bad input, the watch and its tag, the definition schedule,
  the playback clock, interpolation the short way round, coasting and pause, definitions per battle,
  explosions, the partner session end to end, the hooks queue and geometry.
  `JointBattleViewDialogsTest` covers the window's open and close, the join prompt's option (and its
  absence without joint command), the map dialog, and streaming in a battle joined without a fleet,
  paused included. Full-suite numbers are in the pull request.
- Cooperative Combat fork: its JUnit tests, including the remote pilot contract.
- The content check: `JointViewContentTest` covers every rule (shot kinds, sprites, barrels, odd
  spawn types, scripts, ammo, launch bays and decorative pieces, hulls, stations and modules, wings,
  systems, the summary); `JointBattleHudTest` covers the defence name on the status record, an
  older fighter's status without it, and the HUD line.
