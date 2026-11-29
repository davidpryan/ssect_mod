# Battle stream ("Watch and fly"): install and test

The battle stream is the built-in replacement for Parsec in a shared battle. The fighting player's
game sends a live picture of its own screen over the co-op link. The other player watches it inside
their own game and flies their own ship in that battle with their own keyboard and mouse, as
Cooperative Combat's player 2. It looks exactly like the game, because it is the game's own screen,
but the camera is the fighting player's, as it is with Parsec.

**Status (2026-11-28):** beta. It compiles against the real 0.98.5a-RC9 jars, with the latest `main`
merged in. All 5,138 starsector-coop tests that run pass (36 of them are new for the stream), and
so do the Cooperative Combat fork's 21. It has **never run in a game**. The first session answers
the questions in [What the first session should tell us](#what-the-first-session-should-tell-us).

It sits on the shared remote-pilot base (branch `archon/remote-pilot`), which carries the partner's
keys and mouse to player 2. The other Parsec alternative, the in-game battle view, uses the same base.

## Where to find it

**Watch and fly** is an option in two prompts on the machine that is not fighting:

- **The join prompt**, which comes up in every battle the other player fights ("<name> is in a
  battle. Join them: pick a ship to fly."). It is on the list of ships, so you can look before you
  pick, and on the page you get once you fly a ship.
- **The joint dialog** ("Your fleet is fighting alongside ..."), which comes up after the join prompt
  when your own fleet is in that battle too. There, Tab switches between the stream and the tactical
  map.

Both need joint command, which Archon mode turns on. Without it, the prompts offer Parsec only.

## How it works, in one paragraph

When the partner picks **Watch and fly**, their game says so to the fighting machine (a `JS1` line,
repeated every second). While that lasts, the fighting machine grabs its screen 15 times a second,
scales it to 960 pixels wide on the graphics card, JPEG-encodes it (about 3 ms) and sends it as a
`JOINT_FRAME` message, about 100 KB each. The partner's game decodes it and draws it full screen.
Each frame the partner shows is acknowledged, and the fighting machine never has more than two
frames unacknowledged, so a slow link lowers the frame rate instead of building a backlog. The
partner's keys and mouse go back as `JK1` lines, 10 to 30 a second. Closing the view, or 3.5 s
without a word from the partner, stops the stream.

## 1. Get this build

On each Mac, from your `ssect_mod` checkout:

```sh
cd ~/ssect_mod
git checkout main
git pull
./archon-coop/mac/coop-mac.sh install
```

The battle stream is part of `main`.

`install` rebuilds both starsector-coop and the Cooperative Combat fork (both changed: the fork reads
the partner's remote keys and aim), and refreshes the guest copy too if you made one. For a first
two-window setup on one Mac, run `./archon-coop/mac/coop-mac.sh setup` instead, as in
`MAC_QUICKSTART.md` section 4.

The commands here name `/Applications/Starsector.app`. If you test on copies somewhere else, use
their paths instead, or set `COOP_HOST_APP` and `COOP_GUEST_APP` once, as for every `coop-mac.sh`
command.

**Pass:** `install` ends with `Done.`, and the game's mod list shows Starsector Coop V1,
Cooperative Combat, LunaLib and LazyLib ticked.

## 2. Settings

Nothing needs turning on beyond **Archon mode** (Coop Options), which turns joint command on.

Optional, for battles your own fleet fights in: in **LunaLib settings** (the LunaLib button in the
main menu, or F2 in the campaign), **Cooperative Combat**, **Player 2 Controls**, turn on
**Auto-pilot my flagship (starsector-coop)** and **Partner ships only (starsector-coop)**. Then the
partner gets their own flagship a second or so into the battle without picking it. Do it in both
games, because either player can end up fighting.

Optional: the fighting machine can change the picture with `coop-mac.sh stream`. It only matters on
the machine that fights the battle, so set it on both copies if you want it.

| Command | What it does |
| --- | --- |
| `./archon-coop/mac/coop-mac.sh stream /Applications/Starsector.app low` | 640 wide, 12 fps, about 4 to 6 Mbit/s |
| `./archon-coop/mac/coop-mac.sh stream /Applications/Starsector.app medium` | the default: 960 wide, 15 fps, 12 to 15 Mbit/s |
| `./archon-coop/mac/coop-mac.sh stream /Applications/Starsector.app high` | 1280 wide, 20 fps, 25 to 35 Mbit/s |
| `./archon-coop/mac/coop-mac.sh stream /Applications/Starsector.app off` | never send a picture from this machine |
| `./archon-coop/mac/coop-mac.sh stream /Applications/Starsector.app default` | remove every stream flag |

Add `thread` after the preset to JPEG-encode on a worker thread, or `pbo` to read the screen back
without making the graphics card wait. Both are off by default, because neither has been tried in a
game yet. Each `stream` command replaces the stream flags set earlier. Quit the game first.

## 3. One Mac, two windows

Set up the two copies with `setup` and start them with `launch both`, as in `MAC_QUICKSTART.md`
section 4. Then:

1. Untick **Fullscreen** in each launcher. Place the two windows side by side so neither covers the
   other: macOS slows down a window it thinks nobody can see.
2. Optional, if the picture stutters badly later: turn off App Nap for the test with
   `defaults write NSGlobalDomain NSAppSleepDisabled -bool YES`, then quit and restart both games.
   Undo it afterwards with `defaults delete NSGlobalDomain NSAppSleepDisabled`.
3. Start the co-op session and turn on **Archon mode** in Coop Options.
4. In the host window, fly to a small pirate fleet and attack it.
5. When the battle starts on the host, the guest window shows the join prompt. Pick **Watch and
   fly** to look first, Esc to come back, then pick a ship. On the next page, pick **Watch and fly**
   again.
6. Click inside the guest window once, so it has the keyboard. Only the window in front gets keys:
   while you fly from the guest window, the host's own ship gets no keys and drifts. Click back
   into the host window to fly the host's ship.

To test the joint dialog as well, turn on **Fight Alongside** in the guest window before the host
attacks, and close the join prompt with **Close**: the joint dialog follows, with **Watch and fly**
and the tactical map.

Keys in the stream (from `coop.joint.pilotKeys`; the prompt lists the ones in use):

| Key | Does |
| --- | --- |
| W, S | forward, back |
| A, D | turn left, right |
| Q, E | strafe left, right |
| X | slow down |
| Mouse over the picture | aim (the selected weapon group and an omni shield follow it) |
| Left mouse | fire |
| Right mouse | shield or phase cloak |
| F | ship system |
| V | vent flux |
| R, T | next, previous target |
| G | next weapon group |
| C | autofire |
| H | hold fire |
| Z | fighters: pull back or attack |
| N | pilot the next ship |
| Tab | in the joint dialog only: switch to the tactical map, and back |
| Esc | close the view |

## 4. Two machines

The same steps, without the copy:

- On the host Mac: `./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host`.
- On the guest Mac: `./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app guest <host's address>`.
- The host's port 7777 (TCP and UDP) must be reachable from the guest. On one home network the
  host's local address (System Settings, Wi-Fi, Details) is enough. Over the internet, see
  `starsector-coop/docs/player/CONNECT.md`.
- Upload speed: the machine that fights sends the picture. On a home network or Wi-Fi, `medium` is
  fine. Over the internet, start with `low` on both machines (`coop-mac.sh stream ... low`), unless
  both ends have more than 20 Mbit/s of upload.
- Each player flies from their own keyboard, so both ships are flown at once. That is the point of
  the stream.

## 5. Checks

Run these in one battle, in order. "Fighter" is the machine fighting the battle (the host above),
"partner" is the other one. To read a log, search it with
`grep "Coop battle stream" <starsector.log>`; `./archon-coop/mac/coop-mac.sh logs` zips both logs
onto the Desktop.

| # | Do this | Pass | Fail |
| --- | --- | --- | --- |
| S1 | Partner: look at the join prompt | **Watch and fly** is listed under the ships | No such option (is Archon mode on?) |
| S2 | Partner: **Watch and fly** | A picture of the fighter's screen within 2 seconds. The line above it shows fps, Mbit/s and 960x540 (or your preset's size), and "You fly no ship now". The fighter's combat log says "... is watching your screen" | "Waiting for the first picture..." stays; a black area; a crash |
| S3 | Watch for 30 seconds | The picture moves smoothly, about 15 fps on one Mac. The fighter's log prints a `Coop battle stream: ... fps, ... KB a frame` line every 10 s | Under 5 fps, or the "no new picture for N s" note keeps showing |
| S4 | Partner: Esc, pick a ship, then **Watch and fly** on the next page | The prompt comes back on Esc; the fighter's screen says "<partner> now flies <ship>"; the picture comes back, without "You fly no ship now" | Esc closes the whole prompt; the picture never comes back |
| S5 | Partner: hold W, move the mouse over an enemy, hold the left button | Your ship moves forward on the picture, its guns turn toward the mouse and fire. The fighter's log says `Coop joint remote pilot flying as Cooperative Combat player 2` | The ship does not move; it moves but does not aim |
| S6 | Partner: right mouse, F, then N | Shield toggles; the system fires; N takes another ship | A key does nothing (say which) |
| S7 | Fighter: pause the battle (Space), wait, unpause | The picture keeps coming while paused and shows the pause | The picture freezes for good |
| S8 | Partner: click the fighter's window, then back (one Mac only), holding W | While the fighter's window is in front, the partner's ship stops | It keeps flying forward on its own |
| S9 | Partner: Esc | The view closes, back to the prompt. Within 4 s the fighter's combat log says "... stopped watching", and its log says `Coop battle stream stopped: the partner closed the view` | The fighter keeps streaming (its stats lines continue) |
| S10 | Joint dialog (Fight Alongside on, then Close on the join prompt): **Watch and fly**, Tab, Tab | The picture; Tab opens the tactical map, Tab again brings the picture back within a second or two | Tab does nothing; the dialog closes; the picture never comes back |
| S11 | Finish the battle | The prompt closes by itself; the fighter's log says `the battle ended` | The prompt stays; an error naming `JointStream` |
| S12 | Optional: `coop-mac.sh stream <fighter app> off`, restart it, fight again, **Watch and fly** | The partner's line reads "No picture from ...: the battle stream is turned off on this machine" | Waiting forever |
| S13 | Optional: `coop-mac.sh stream <fighter app> low` (then `high`), restart, fight | The size on the partner's line changes to 640 (1280) wide | It stays 960 |

If S2 fails, look in the fighter's log for `Coop battle stream: grabbing ...` (the first grab, with
the screen size it found) and `Coop battle stream stopped: ...` (why it gave up). The partner sees
that same reason on its line, as "No picture from ...".

## What the first session should tell us

These could not be checked without a game:

1. **Does the picture show the whole battle?** The grab runs when mod plugins draw their screen
   layer. Parts of the HUD that the game draws after that may be missing from the picture. Say
   what is missing, if anything.
2. **Is the size right on a Retina screen?** The first grab line names the screen size it found
   and the window size (for example `2880x1800 ... window 1440x900 x2.0`). If the picture shows
   only a corner of the screen, send that line.
3. **Frame rate and smoothness** on one Mac, from the fighter's stats line and your eyes.
4. **Does the fighter's game slow down?** Compare its frame rate with the stream open and closed.
   If it drops, try `stream ... medium thread`, then `stream ... medium pbo`.
5. **Do keys in the stream reach anything else?** For example, a number key picking an option of
   the prompt behind the picture.

## Settings (fighting machine, `-Dcoop.joint.stream*`)

| Flag | Default | What it does |
| --- | --- | --- |
| `coop.joint.stream` | `true` | `false` never sends a picture; the partner is told why |
| `coop.joint.stream.preset` | `medium` | `low`, `medium` or `high`, as in step 2 |
| `coop.joint.stream.width` | 960 | picture width, 320 to 1920 (never wider than the screen) |
| `coop.joint.stream.fps` | 15 | frames a second, 2 to 30 |
| `coop.joint.stream.quality` | 0.5 | JPEG quality, 0.1 to 0.95 |
| `coop.joint.stream.inFlight` | 2 | frames sent but not yet shown, 1 to 4 |
| `coop.joint.stream.thread` | `false` | encode on a worker thread |
| `coop.joint.stream.pbo` | `false` | read the screen back one frame later, without a stall |

The partner's flying keys are `coop.joint.pilotKeys` on the partner's machine, for example
`-Dcoop.joint.pilotKeys=FIRE=SPACE,DECELERATE=LSHIFT` (from the remote-pilot base).

## Known limits

- The camera is the fighting player's: where they look and zoom is what the partner sees, as with
  Parsec. The in-game battle view, the other alternative, gives the partner their own camera.
- The picture costs the fighting machine 12 to 15 Mbit/s of upload at the default size. It is sent
  only while the partner's view is open.
- The partner sees the fighting player's whole game screen during any battle the fighter fights in
  a co-op session with joint command on. The fighter's combat log says when someone starts and stops
  watching, and `coop-mac.sh stream <app> off` turns it off on that machine.
- On one Mac only the front window gets keys, and macOS may slow down a window it thinks is hidden.

## Undo

- `coop-mac.sh stream <app> default` removes the stream flags.
- `git checkout main` and `coop-mac.sh install` go back to the build without the stream.
