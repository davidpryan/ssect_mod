# The semi-automated test run (two windows on one Mac)

You start both games and load the campaign. A runner in Terminal then drives the test through the
mod's own **in-game test bridge**: the lobby presses, the session check, moving the fleets apart and
Teleport to Partner, a test battle on the host (started by itself once you have deployed), the guest
joining it (and opening the battle view, in a build that has one), the checks after the battle, and
the log collection. Both games take screenshots of their own window at every step and every 5
seconds of the battle. For jerkiness, short **motion bursts** record every frame both games draw for 4
seconds while one fleet flies (and while you fly in the battle view), with 15 pictures a second and the
positions each game used. The report folder is zipped at the end.

Only two things need you: deploying your ships on the host's deployment screen (there is no way for
a mod to press Done on it), and flying the guest's ship if you want to. Each time, the Terminal says
`>>> YOUR TURN in the HOST window: ...` (or GUEST), and the game window that needs you says
`YOUR TURN in this window: ...` in yellow while the other one says what the run is waiting on. The run
carries on by itself as soon as the game shows it was done.

## What you see in the game windows

- Under the coop line in the top-right corner, each game shows the run's step: `Coop test run, step 5
  of 11: Teleport to Partner`. In a battle the same lines come up as battle messages.
- `YOUR TURN in this window: ...` in yellow, also in the message feed at the bottom left, means the run
  waits for you in that window. The other window says `Waiting on the HOST window: ...`.
- At the end both say `Coop test run finished: N pass, N fail`.

## How it stays inside Starsector

- The bridge is part of the coop mod. It exists only when the game's launch line says
  `-Dcoop.debug.bridge=<port>`, and it listens on 127.0.0.1 (this Mac only).
- `coop-mac.sh bridge both on` also writes a fresh random token and `verbs=test`. The game refuses
  any request without the token, and answers only the runner's verbs: reads, the lobby and dialog
  presses a player would make, the test battle, Teleport to Partner (pressed as the ability). No
  memory, cargo, wallet or fault levers.
- Nothing presses keys or moves the mouse, and nothing touches any other app. The runner only
  sends lines to the two games' bridges and reads their files afterwards.
- Screenshots are each game reading back its own picture with OpenGL, the same read the battle stream
  uses. They need no Screen Recording permission and cannot see any other window or the desktop. The
  game hands the picture to the runner over the bridge; the runner saves it in the report.
- Moving the guest fleet apart is the guest game moving its own fleet on its own map (the `moveaway`
  verb), exactly as a click on the map would.
- `coop-mac.sh bridge both off` removes all three flags again.

## The "never connects" bug, fixed in this build

Vanilla Starsector stops running a paused game whose window is not the active one (the
`idleWhileWindowNotVisible` setting). The co-op lobby holds the game paused, so while you were in the
guest window the host stopped: the guest's connection sat in the host's queue and the guest gave up
after 30 seconds. A co-op launch now keeps both games running in the background (the host log says
`Coop keeps this game running while its window is in the background`), and the guest's waiting
screen no longer tells you to cancel. The runner's connect step names this failure if it ever
comes back.

## Steps

In Terminal, with both games closed:

```sh
cd ~/ssect_mod
git fetch origin
git checkout claude/project-thread-d7udns
git pull
./archon-coop/mac/coop-mac.sh install           # builds and installs into both copies
./archon-coop/mac/coop-mac.sh bridge both on    # test bridge on both copies (host 7801, guest 7802)
./archon-coop/mac/coop-mac.sh check             # look for: Test bridge: on, 127.0.0.1:7801 (token set, verbs=test)
./archon-coop/mac/coop-mac.sh launch both       # starts the host, then the guest
./archon-coop/mac/coop-mac.sh drive             # the runner; leave this Terminal window open
```

Then follow the runner:

1. **Load the campaign in both windows.** Host first: Play, then Load Game and the co-op save (or New
   Game and the Continue option that says host). Then the same in the guest window (Continue says
   join). Click nothing else; the runner presses Ready and Start in the lobby.
2. **Connect** and **session** run by themselves. In the lobby you see the guest turn Ready and the
   host's Start get pressed; the step passes only once the lobby has closed in both windows. Then it
   checks one session, same date, same rules and matching wallets (it gives the shared wallet 20
   seconds to settle).
3. **Teleport:** a new game starts both fleets on the same spot, where a jump proves nothing, so the
   guest game first moves its own fleet 3000 units away from the host's. Then the runner presses
   Teleport to Partner on the guest and checks it lands beside the host. (A build from before this one
   asks you to click the map away from the host instead.)
4. **Motion:** three motion bursts, with nothing for you to do; do not click the map while it runs.
   The guest fleet flies off in a straight line while the host watches (Follow Partner off), then the
   host turns Follow Partner on and follows it, then the host flies off while the guest watches. Each
   burst records 4 seconds in both windows. The step's line says how smooth the watching window drew
   the partner fleet.
5. **Battle:** the runner spawns two pirate Kites beside the host and presses Engage. They deal only
   15% of their damage, so the host's idle fleet lives through the fight. When it says
   `YOUR TURN in the HOST window`, deploy your ships on the deployment screen and press Done. The battle
   then starts by itself: no need to press Space. (The runner lifts only the pause the battle opens
   with; a pause you make later in the fight stays.)
6. **Join:** the runner picks the guest's own ship on the join prompt and checks the host handed it
   to player 2.
7. **Fly:** the runner opens "Fly it from here (battle view)" in the guest window, or "Watch and
   fly" (the battle stream) in a build that has the stream but not yet the battle view (PR #21).
   First **hold W for about 10 seconds** so the ship flies straight: 6 seconds in, the runner records a
   burst of that motion in both windows, so the same ship is measured in the guest's battle view and on
   the host's own battle screen. (Without the battle view, it records the host's battle screen alone,
   as `battle-host-screen`.) Then fly as you like (W A S D, mouse to aim, left button
   fires, F for the system). With neither, it says
   `YOUR TURN in the HOST window`: player 2 flies on the host's screen with the player-2 keys the guest's
   join prompt names. Either way the test script destroys the enemies 90 seconds in and ends the
   battle at 100 seconds.
8. **After:** the runner leaves the host's post-battle dialog (if it offers only loot, it asks you to
   finish it), checks both games are still in the session and the join prompt is gone.
9. **Logs:** both logs and recordings are copied next to the report.

At the end it prints `Done: N pass, N fail`, the report's path and the zip's:

- `~/ssect_mod/coopbot-reports/drive-<time>/report.md`: every step, with the screenshot list at the end
- `.../drive-<time>/logs/`: both games' logs and recordings
- `.../drive-<time>/shots/`: the screenshots, `NNN-host-<moment>.jpg` and `NNN-guest-<moment>.jpg`.
  Open `shots/index.html` in a browser to page through them in order.
- `.../drive-<time>/bursts/`: the motion bursts. Open `bursts/index.html` and press play to watch each
  one at the speed it was taken, both windows side by side, with the measurements under them.
- `~/ssect_mod/coopbot-reports/drive-<time>.zip`: all of the above in one file. Send this one.

## Screenshots

Both games picture their own window at: both campaigns loaded, the lobby, the session live, before and
after the teleport, the host's encounter dialog, the deployment screen, the battle starting, the
guest's join prompt, flying, the battle view, every 5 seconds of the battle, the post-battle dialog,
and after it. A shot costs its game one frame of a few tens of milliseconds. Each step's shot waits
0.8 seconds first, so a dialog that just opened or closed has finished fading in.

- The title screen is not covered: the bridge starts when a campaign loads.
- A picture is taken at the last layer the mod can draw in: the top of the campaign UI, and in a
  battle above every mod's battle overlay. The game draws its own battle HUD (the ship and weapon
  panels, the minimap) and the deployment screen after that, so the host's battle pictures never show
  them; the guest's battle view is the mod's own and shows everything. The report lists any shot that
  failed and why.

## Motion bursts (jerkiness)

A burst is 4 seconds of every frame a game draws, on the normal game screens: the campaign map in
both windows during the motion step, and the host's own battle screen beside the guest's battle view
during the fight. Each frame becomes one row in `trace.csv`: when it was
drawn and how long it took, the game time it advanced, the window's focus, this game's own fleet and
camera, and on the watching game the partner fleet exactly where it was drawn, with the timeline and
samples it was placed from. `events.csv` has every fleet snapshot sent and received and every
battle-view frame. Every fourth frame or so is also pictured into `frames/`.

The runner measures each burst. For example, `host: 238 frames at 59.6 fps (median 16.7 ms, 1 over 33.4 ms);
partner fleet 3 of 236 frames off a smooth path by over 1.5 px (worst 4.1 px); snapshots in every 50 ms`.
"Off a smooth path" compares each frame's step on screen with the steady motion of the frames around it,
so a hitch in the frame rate and a stutter in the position show up apart. Frames that took a picture are
left out.

To record one by hand, set up what you want to see (for example the guest following the host while the
host flies), then in a second Terminal:

```sh
./archon-coop/mac/coop-mac.sh burst --name guest-follows --about "the guest follows, the host flies"
```

It saves `coopbot-reports/burst-<time>/bursts/` and a zip of it.

While a step waits for you, type `s` and Enter to skip it or `q` and Enter to stop. When you are done
testing:

```sh
./archon-coop/mac/coop-mac.sh bridge both off
```

## Options

`./archon-coop/mac/coop-mac.sh drive --help` lists them. The useful ones:

| Option | What it does |
| --- | --- |
| `--steps connect-teleport` | only some steps (`preflight, games, connect, session, teleport, motion, battle, join, fly, after, logs`); logs are always collected |
| `--view stream` | fly with "Watch and fly" (the battle stream) instead of the battle view; `--view none` opens neither |
| `--fight-seconds 150` | more time in the battle before the script destroys the enemies (default 90) |
| `--no-teleport` | skip Teleport to Partner (its cooldown is one day) |
| `--shot-every 10` | seconds between two battle screenshots (default 5) |
| `--no-shots` | take no screenshots |
| `--no-zip` | do not zip the report folder |
| `--no-bursts` | record no motion bursts (the motion step is skipped) |
| `--burst-seconds 8` | seconds each burst records (default 4, at most 15) |
| `--burst-fps 30` | pictures a second in a burst (default 15, 0 for none); every frame is measured either way |

To look at one game by hand: `sh archon-coop/test-bot/coopbot.sh bridge host connect` (or `guest`,
and any verb on the test list, such as `status`, `screen`, `press`, `combat`).

## What each failure means

| Step | Fails when | Look at |
| --- | --- | --- |
| preflight | a copy has no token, or both use one port | run `coop-mac.sh bridge both on` again |
| games | a window never loaded a campaign, or the roles are swapped | `coop-mac.sh check` on both copies |
| connect | no session past the lobby within 3 minutes. The detail names the stage each game reached (host waiting, guest connecting, lobby) and, if a window stopped running, says so | `Coop TCP channel active`, `Coop lobby accepted`, `Coop lobby released` in both logs |
| session | session ids, rules or wallets differ | `Coop desync` lines |
| teleport | the guest did not land beside the host in 20 seconds (a warning, not a fail, when the fleets never moved apart) | `Coop harness moveaway` and `Coop teleport` lines in both logs |
| motion | a warning, never a fail: no burst came back, or Follow Partner or a fleet could not be moved. A build without bursts skips it without moving a fleet | `Coop test burst` and `Coop harness moveaway` lines in both logs |
| battle | the host could not start the battle (`close the open dialog first`: a dialog was open on the host), never entered it or never deployed | the host window |
| join | no join prompt, no ship offered, or the host never handed the ship over | `Coop join` lines in both logs |
| fly | the battle did not end | `Coop harness combat` lines in the host log |
| after | a game left the session, or the join prompt stayed open | both logs |
