# The semi-automated test run (two windows on one Mac)

The longer run on a seeded test campaign, which needs you for even less, is
[TEST_RUN_FULL.md](TEST_RUN_FULL.md) (`coop-mac.sh fulltest`); this one stays as it is.

You start both games and load the campaign. A runner in Terminal then drives the test through the
mod's own **in-game test bridge**: the lobby presses, the session check, moving the fleets apart and
Teleport to Partner, a test battle on the host (started by itself once you have deployed), the guest
joining it (and opening the battle view, in a build that has one), the checks after the battle, and
the log collection. Around the battle it checks what you share in the campaign: the shared wallet,
story points and experience, Partner Exchange gifts of supplies and of a ship, a faction standing, the
host's bounties and a host system bounty on the guest's intel screen, a blueprint, a saved ship design
and a custom production order for the shared faction, a trade at a market in each game, and a co-op save. Both games take screenshots of their own window at every step and every 5
seconds of the battle. For jerkiness, short **motion bursts** record every frame both games draw for 4
seconds while one fleet flies (and while you fly in the battle view), with 15 pictures a second and the
positions each game used. The report folder is zipped at the end.

Only two things need you: deploying your ships on the host's deployment screen (there is no way for
a mod to press Done on it), and flying the guest's ship if you want to. Each time, the Terminal says
`>>> YOUR TURN in the HOST window: ...` (or GUEST), and the game window that needs you says
`YOUR TURN in this window: ...` in yellow while the other one says what the run is waiting on. The run
carries on by itself as soon as the game shows it was done.

## What you see in the game windows

- Under the coop line in the top-right corner, each game shows the run's step: `Coop test run, step 6
  of 14: Teleport to Partner`. In a battle the same lines come up as battle messages.
- `YOUR TURN in this window: ...` in yellow, also in the message feed at the bottom left, means the run
  waits for you in that window. The other window says `Waiting on the HOST window: ...`.
- At the end both say `Coop test run finished: N pass, N fail`.

## How it stays inside Starsector

- The bridge is part of the coop mod. It exists only when the game's launch line says
  `-Dcoop.debug.bridge=<port>`, and it listens on 127.0.0.1 (this Mac only).
- `coop-mac.sh bridge both on` also writes a fresh random token and `verbs=test,campaign`. The game
  refuses any request without the token, and answers only the runner's verbs: reads, the lobby and
  dialog presses a player would make, the test battle, Teleport to Partner (pressed as the ability),
  and for the campaign checks a bounded wallet, experience or story point change, a Partner Exchange
  gift, a nudge of the host's standing, docking at a market and a small trade there. No memory writes,
  cargo or ships from nowhere, spawners or fault levers. `coop-mac.sh bridge both basic` writes
  `verbs=test` instead, and the campaign steps are then skipped.
- Nothing presses keys or moves the mouse, and nothing touches any other app. The runner only
  sends lines to the two games' bridges and reads their files afterwards.
- Screenshots are each game reading back its own picture with OpenGL, the same read the battle stream
  uses. They need no Screen Recording permission and cannot see any other window or the desktop. The
  game hands the picture to the runner over the bridge; the runner saves it in the report.
- Moving the guest fleet apart is the guest game moving its own fleet on its own map (the `moveaway`
  verb), exactly as a click on the map would.
- `coop-mac.sh bridge both off` removes all three flags again, and `coop-mac.sh testoff` takes every
  test flag off both copies (the bridge, the self-test, `-Dcoop.viewcheck` and the `-Dcoop.debug.*`
  switches). Do one of them before you play with your partner for real: until then `coop-mac.sh launch`
  warns, and a co-op session says `Test tools are on in this game` in orange in the message feed.
- The self-test script (`coop-mac.sh selftest APP script`) is the one test tool that changes a campaign
  by itself. It runs only when the partner's game is on this same computer; with a partner on another
  computer it records `script-refused` and changes nothing.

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
git checkout main
git pull
./archon-coop/mac/coop-mac.sh install
./archon-coop/mac/coop-mac.sh bridge both on
./archon-coop/mac/coop-mac.sh check
./archon-coop/mac/coop-mac.sh launch both
./archon-coop/mac/coop-mac.sh drive
```

`install` builds and installs into both copies, and `bridge both on` puts the test bridge on both
(host 7801, guest 7802). **Run `install` after every `git pull`:** the pull brings a new runner, and only
`install` rebuilds the mod the games run. The runner compares the two: when the games' mod was built from
an older commit than your checkout and the mod's code changed since, the `games` step is a warning that
says so, and checks the older build lacks come back skipped. Look for `Test bridge: on, 127.0.0.1:7801 (token set, verbs=test,campaign)`
in what `check` prints. `launch both` starts the host, then the guest, and `drive` is the runner:
leave that Terminal window open.

Then follow the runner:

1. **Load the campaign in both windows.** Host first: Play, then Load Game and the co-op save (or New
   Game and the Continue option that says host). Then the same in the guest window (Continue says
   join). Click nothing else; the runner presses Ready and Start in the lobby.
2. **Connect** and **session** run by themselves. In the lobby you see the guest turn Ready and the
   host's Start get pressed; the step passes only once the lobby has closed in both windows. Then it
   checks one session, same date, same rules and matching wallets (it gives the shared wallet 20
   seconds to settle).
3. **Shared:** nothing for you to do. One change at a time in one game, then a look in the other:
   500 credits into the guest's wallet (the host's must follow; the host then takes them out again
   and the guest's must follow), a story point on the host and one spent on the guest, 100 experience
   in each game, 10 supplies from the guest to the host through the Partner Exchange and back, a
   spare ship without an officer from the guest to the host and back (its weapons, hullmods, D-mods
   and damage must come through unchanged), the host's standing with one faction up by 1 and back
   (the guest's must follow; standings travel every 30 seconds, so this one takes the longest), and
   the host's person bounties on the guest's intel screen, and a system bounty the host posts at a
   nearby market, which must show on the guest's intel screen and leave it when the host ends it.
   Then the shared faction: the guest learns
   one weapon blueprint (the host must know it too; both games forget it again afterwards), the host
   saves its flagship as a refit design (the guest must see it; the guest then removes it and the
   host's copy must go), the guest orders one weapon in custom production (the host's order book must
   show it; the host cancels it and the guest's must follow), and both games' shared-faction digests
   must match. With a rule off in Coop Options, it checks the other game did NOT follow. The report has
   one row per check under "Campaign checks".
4. **Teleport:** a new game starts both fleets on the same spot, where a jump proves nothing, so the
   guest game first moves its own fleet 7000 units away from the host's, far enough that the partner
   is off screen. Then the runner presses Teleport to Partner on the guest and checks it lands beside
   the host. (A build from before this one asks you to click the map away from the host instead.) With
   a build that has the partner line under the coop HUD, it also checks that line in both games: apart,
   it names the partner's system (the `teleport-before` shot shows the edge arrow); together, it says
   "beside you" and the arrow is gone.
5. **Motion:** three motion bursts, with nothing for you to do; do not click the map while it runs.
   The guest fleet flies off in a straight line while the host watches (Follow Partner off), then the
   host turns Follow Partner on and follows it, then the host flies off while the guest watches. Each
   burst records 4 seconds in both windows. The step's line says how smooth the watching window drew
   the partner fleet.
6. **Battle:** the runner spawns two pirate Kites beside the host and presses through the encounter:
   Move in to engage, then the Continue on the page after it. They deal only
   15% of their damage, so the host's idle fleet lives through the fight. When it says
   `YOUR TURN in the HOST window`, deploy your ships on the deployment screen and press Done. The battle
   then starts by itself: no need to press Space. (The runner lifts only the pause the battle opens
   with; a pause you make later in the fight stays.)
7. **Join:** the runner picks the guest's own ship on the join prompt and checks the host handed it
   to player 2.
8. **Fly:** the runner opens "Fly it from here (battle view)" in the guest window, or "Watch and
   fly" (the battle stream) in a build that has the stream but not yet the battle view (PR #21).
   First **hold W for about 10 seconds** so the ship flies straight: 6 seconds in, the runner records a
   burst of that motion in both windows, so the same ship is measured in the guest's battle view and on
   the host's own battle screen. (Without the battle view, it records the host's battle screen alone,
   as `battle-host-screen`.) Then fly as you like (W A S D, mouse to aim, left button
   fires, F for the system). With neither, it says
   `YOUR TURN in the HOST window`: player 2 flies on the host's screen with the player-2 keys the guest's
   join prompt names. Either way the test script destroys the enemies 90 seconds in and ends the
   battle at 100 seconds.
9. **After:** the runner goes through the host's post-battle screens by itself: Continue after the
   victory text, Continue to skip ship recovery, Pick through the wreckage, then it closes the loot
   screen without taking anything (or Leave, when there is no loot). Then it checks both games are
   still in the session and the join prompt is gone. Two cases come to you as
   `YOUR TURN in the HOST window`: one of the host's own ships was disabled (skipping recovery would
   lose it for good, so recover it with Consider ship recovery, then Continue; the runner closes the
   loot screen after that), and a loot screen that will not close from the bridge (press Escape). A
   game on an older build that cannot say whether a ship of yours was disabled gets the same turn.
   The game's own help popups ("Your fleet's supply consumption has just gone up!") do not come up
   during a run: while the test bridge is on, the mod holds a campaign's help popups back, and every
   save still stores them as on (`-Dcoop.debug.bridge.keepHelpPopups=true` leaves them alone).
   **If an older runner sits on this screen,** click Continue in the host window, then Pick through
   the wreckage (or Leave), then close the loot screen with Escape; the run carries on by itself.
10. **Trade:** nothing for you to do. The guest game docks at the nearest market that trades with
    you (jumping to the nearest one elsewhere if its system has none). While it is docked, the host
    listens in on its market dialog (Listen in, `coop.listenIn`): the host's read-only copy must open
    with the guest's text and options, a suggestion from the copy must reach the guest (its option
    flashes), and Stop listening must close the copy again. Then the guest buys 5 supplies (or fuel or
    food) and sells them back. The host's wallet must follow both, and the host's own shop at that
    market must lose the 5 and get them back. Then the host docks at the same market and does the same;
    the guest's wallet must follow. Each dock dialog is closed again afterwards. The trade is the
    bridge's stand-in for the trade screen: it reports the same transaction the screen does, so the
    co-op market sync and the shared wallet see a real one, but its price is close to the screen's
    figure rather than a copy of it.
11. **Save:** the host saves (an autosave), and 8 seconds later both games must still be in one
    session with the same date and wallets. The guest takes its paired autosave, which the logs step
    looks for in the guest's log (`Coop coordinated autosave performed`).
12. **Logs:** both logs and recordings are copied next to the report.

What the run leaves changed in your campaign: 200 experience on each side (vanilla has no way to take
experience back), the tariff on the four trades (a couple of hundred credits), and wherever the trade
step parked the fleets. Everything else it moves, it moves back. `--no-campaign` skips the shared and
trade steps.

At the end it prints `Done: N pass, N fail`, the report's path and the zip's:

- `~/ssect_mod/coopbot-reports/drive-<time>/report.md`: every step, with the screenshot list at the end
- `.../drive-<time>/logs/`: both games' logs and recordings
- `coop-mac.sh logs`, run from the same folder, puts the newest run's report folder (report, screenshots,
  bursts) into its Desktop zip beside the logs, so that one zip is enough to send.
- `.../drive-<time>/shots/`: the screenshots, `NNN-host-<moment>.jpg` and `NNN-guest-<moment>.jpg`.
  Open `shots/index.html` in a browser to page through them in order.
- `.../drive-<time>/bursts/`: the motion bursts. Open `bursts/index.html` and press play to watch each
  one at the speed it was taken, both windows side by side, with the measurements under them.
- `~/ssect_mod/coopbot-reports/drive-<time>.zip`: all of the above in one file. Send this one.

## Screenshots

Both games picture their own window at: both campaigns loaded, the lobby, the session live, before and
after the teleport, the host's encounter dialog, the deployment screen, the battle starting, the
guest's join prompt, flying, the battle view, every 5 seconds of the battle, the post-battle dialog,
and after it; after the shared checks; each game docked at the market, the host listening in, and
after the trades; and after the save. A shot costs its game one frame of a few tens of milliseconds. Each step's shot waits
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
| `--steps connect-teleport` | only some steps (`preflight, games, connect, session, shared, teleport, motion, battle, join, fly, after, trade, save, logs`); logs are always collected |
| `--no-campaign` | skip the shared and trade steps, which move credits, story points, supplies, a ship and a standing between the games and back, add 200 experience and trade at a market |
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
| games | a window never loaded a campaign, or the roles are swapped. A warning when the games run an older mod build than your checkout | `coop-mac.sh check` on both copies; `coop-mac.sh install` after a `git pull` |
| connect | no session past the lobby within 3 minutes. The detail names the stage each game reached (host waiting, guest connecting, lobby) and, if a window stopped running, says so | `Coop TCP channel active`, `Coop lobby accepted`, `Coop lobby released` in both logs |
| session | session ids, rules or wallets differ | `Coop desync` lines |
| teleport | the guest did not land beside the host in 20 seconds (a warning, not a fail, when the fleets never moved apart) | `Coop harness moveaway` and `Coop teleport` lines in both logs |
| motion | a warning, never a fail: no burst came back, or Follow Partner or a fleet could not be moved. A build without bursts skips it without moving a fleet | `Coop test burst` and `Coop harness moveaway` lines in both logs |
| battle | the host could not start the battle (`close the open dialog first`: a dialog was open on the host), never entered it or never deployed | the host window |
| join | no join prompt, no ship offered, or the host never handed the ship over | `Coop join` lines in both logs |
| fly | the battle did not end | `Coop harness combat` lines in the host log |
| after | a game left the session, the join prompt stayed open, or the post-battle screens were left open (the runner presses Continue and closes the loot screen; it leaves recovering your own ships to you) | both logs; `Coop harness selected` and `Coop harness closed the core screen` in the host log |
| shared | one of the checks failed; its row under "Campaign checks" names the number that did not follow (or, with a rule off, that did). Skipped when the bridges answer only `verbs=test` (run `coop-mac.sh bridge both on` again) | `Coop harness` lines for what the runner changed; `Coop shared`, `Coop faction share`, `Coop gift`, `PLAYER_REP_SNAPSHOT` lines in both logs |
| trade | a game could not dock (no market that trades with you, a dialog open), the other wallet did not follow, or the host's shop did not see the guest's trade | `Coop harness dock`, `Coop harness trade`, `Coop MARKET_OPEN`, `MARKET_TXN` lines in both logs |
| save | the host could not save (a screen was open) or a game left the session after it | `Coop agent bridge save` in the host log |
| logs | a warning when the host saved but the guest's log has no `Coop coordinated autosave performed` line | `Coop save checkpoint` lines in the guest log |
