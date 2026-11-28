# The semi-automated test run (two windows on one Mac)

You start both games and load the campaign. A runner in Terminal then drives the test through the
mod's own **in-game test bridge**: the lobby presses, the session check, Teleport to Partner, a test
battle on the host, the guest joining it (and opening the battle view, in a build that has one), the
checks after the battle, and the log collection. When only you can act (the deployment screen, flying), it prints
`>>> YOUR TURN, <WHICH> WINDOW: ...` and carries on by itself as soon as the game shows it was done.

## How it stays inside Starsector

- The bridge is part of the coop mod. It exists only when the game's launch line says
  `-Dcoop.debug.bridge=<port>`, and it listens on 127.0.0.1 (this Mac only).
- `coop-mac.sh bridge both on` also writes a fresh random token and `verbs=test`. The game refuses
  any request without the token, and answers only the runner's verbs: reads, the lobby and dialog
  presses a player would make, the test battle, Teleport to Partner (pressed as the ability). No
  memory, cargo, wallet or fault levers.
- Nothing presses keys or moves the mouse, and nothing touches any other app. The runner only
  sends lines to the two games' bridges and reads their files afterwards.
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
3. **Teleport:** the runner presses Teleport to Partner on the guest and checks it lands beside the host.
   A new game starts both fleets on the same spot, so it first asks you (`YOUR TURN, GUEST WINDOW`) to
   click somewhere on the map well away from the host's fleet.
4. **Battle:** the runner spawns two pirate Kites beside the host and presses Engage. When it says
   `YOUR TURN, HOST WINDOW`, deploy your ships on the deployment screen.
5. **Join:** the runner picks the guest's own ship on the join prompt and checks the host handed it
   to player 2.
6. **Fly:** the runner opens "Fly it from here (battle view)" in the guest window, or "Watch and
   fly" (the battle stream) in a build that has the stream but not yet the battle view (PR #21); fly
   for a bit (W A S D, mouse to aim, left button fires, F for the system). With neither, it says
   `YOUR TURN, HOST WINDOW`: player 2 flies on the host's screen with the player-2 keys the guest's
   join prompt names. Either way the test script destroys the enemies 90 seconds in and ends the
   battle at 100 seconds.
7. **After:** the runner leaves the host's post-battle dialog (if it offers only loot, it asks you to
   finish it), checks both games are still in the session and the join prompt is gone.
8. **Logs:** both logs and recordings are copied next to the report.

At the end it prints `Done: N pass, N fail` and the report's path: `coopbot-reports/drive-<time>/report.md`
in the folder you ran it from (so `~/ssect_mod/coopbot-reports/...`), with the logs in `logs/` beside it. Send that folder (or
the zip from `./archon-coop/mac/coop-mac.sh logs`) back if anything failed.

While a step waits for you, type `s` and Enter to skip it or `q` and Enter to stop. When you are done
testing:

```sh
./archon-coop/mac/coop-mac.sh bridge both off
```

## Options

`./archon-coop/mac/coop-mac.sh drive --help` lists them. The useful ones:

| Option | What it does |
| --- | --- |
| `--steps connect-teleport` | only some steps (`preflight, games, connect, session, teleport, battle, join, fly, after, logs`); logs are always collected |
| `--view stream` | fly with "Watch and fly" (the battle stream) instead of the battle view; `--view none` opens neither |
| `--fight-seconds 150` | more time in the battle before the script destroys the enemies (default 90) |
| `--no-teleport` | skip Teleport to Partner (its cooldown is one day) |

To look at one game by hand: `sh archon-coop/test-bot/coopbot.sh bridge host connect` (or `guest`,
and any verb on the test list, such as `status`, `screen`, `press`, `combat`).

## What each failure means

| Step | Fails when | Look at |
| --- | --- | --- |
| preflight | a copy has no token, or both use one port | run `coop-mac.sh bridge both on` again |
| games | a window never loaded a campaign, or the roles are swapped | `coop-mac.sh check` on both copies |
| connect | no session past the lobby within 3 minutes. The detail names the stage each game reached (host waiting, guest connecting, lobby) and, if a window stopped running, says so | `Coop TCP channel active`, `Coop lobby accepted`, `Coop lobby released` in both logs |
| session | session ids, rules or wallets differ | `Coop desync` lines |
| teleport | the guest did not land beside the host in 20 seconds (a warning, not a fail, when the fleets never moved apart) | `Coop teleport` lines in both logs |
| battle | the host could not start the battle (`close the open dialog first`: a dialog was open on the host), never entered it or never deployed | the host window |
| join | no join prompt, no ship offered, or the host never handed the ship over | `Coop join` lines in both logs |
| fly | the battle did not end | `Coop harness combat` lines in the host log |
| after | a game left the session, or the join prompt stayed open | both logs |
