# Play on two Macs with record mode on

For Starsector **0.98.5a-RC9**. Two players, each on their own Mac, play a normal co-op campaign
while both games quietly record what happens, so a bug you hit can be debugged afterwards from the
files. **Mac A** hosts and **Mac B** joins.

Record mode (`-Dcoop.record=1`, issue #132) is not a test run. Nothing is checked, nothing drives
the game, the AI never flies anyone's ship, help popups still show, and no orange "test tools on"
line appears. Each game only:

- writes more detail into its log (the mod's debug lines, though not one line per stream packet),
- keeps a state timeline every 15 s in `saves/common/coop_selftest_*` (the self-test recorder's
  files, one every two minutes, which `coopbot analyze` merges and compares between the two Macs),
- takes an in-game screenshot of its own window every 60 s on the map and every 20 s in a battle,
  with the mod's own capture (no macOS screen recording permission). Each costs one frame about
  10 to 30 ms. Only the newest 300 of a launch are kept.
- logs its frame times: a `Coop frame profile` line every 5 s, and a `Coop record hitch` line for
  each frame that took longer than about 66 ms, naming the record job that ran last (issue #139).

Record mode's own heavy work (the screenshot, the timeline's file write, its market list) never
runs in the same frame as another such job, and none of it runs in the first 20 s after the guest
joins. A hitch line whose `last record job:` ran under about 100 ms before it (for example
`shot 35 ms ago`) is record mode's own spike; any other hitch is not.

Every command runs in Terminal from `~/ssect_mod`. Quit the game before `install`, `role`, `seed` or
`record`. First time on a Mac? Do `PLAY_ON_TWO_MACS.md` "What both players need" and step 1 first.

## 1. The same build on both Macs (every time)

On **both** Macs:

```sh
cd ~/ssect_mod
git checkout main
git pull
git status --short
./archon-coop/mac/coop-mac.sh install
git log -1 --oneline
```

`git status --short` must print nothing (a changed or extra file makes a `-dirty` build that the
other Mac refuses; move `coopbot-reports/` to the Desktop and delete any `.DS_Store`). `git log`
must print the same line on both Macs. Run `install` after every `git pull`: a pull alone leaves the
old build in the game.

## 2. Test tools off, record mode on (both Macs)

```sh
./archon-coop/mac/coop-mac.sh testoff
./archon-coop/mac/coop-mac.sh record on
./archon-coop/mac/coop-mac.sh check
```

`check` must show `Record mode:  on` and `Test tools:   none (ready for real play)`. Record mode
stays on for every later launch until you run `record off`; `testoff` leaves it alone.

## 3. Roles and the address

**Mac A** (host). Roll a seed only before a new campaign:

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host
./archon-coop/mac/coop-mac.sh seed new
./archon-coop/mac/coop-mac.sh address
```

Send Mac B the address (the "Same network" line at home, or Tailscale's `100.` address from
different houses) and the seed `seed new` printed.

**Mac B** (guest), with Mac A's address and seed:

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app guest 192.168.1.20
./archon-coop/mac/coop-mac.sh seed MN-1234567890
```

Use your own address and seed in place of the two examples. For a password, both run
`./archon-coop/mac/coop-mac.sh password /Applications/Starsector.app <password> <your name>`.

## 4. Connect and play

1. Both open Starsector. In the launcher, tick **LazyLib**, **LunaLib**, **Cooperative Combat** and
   **Starsector Coop V1** (the same mods on both Macs), then **Play**.
2. **Mac A:** **New Game**, last option **Continue (host coop game on port 7777)**, or **Load Game**
   and your co-op save. Allow java's incoming connections the first time.
3. **Mac B:** **New Game**, last option **Continue (join coop host ...)**, or **Load Game** and the
   newest co-op save.
4. In the lobby, Mac B presses **Ready**, then Mac A presses **Start session**.

The corner status reads `HOST · session active` on Mac A and `GUEST · session active` on Mac B. Then
just play. When something looks wrong, write down the time on your Mac's clock and one line on what
you saw: the screenshots and log lines are found by time.

## 5. After playing: send the recordings (both Macs)

Mac A saves first (Esc, then save), which also saves Mac B's matching copy; then both quit the game
(`PLAY_ON_TWO_MACS.md`, "Ending a session"). Then:

```sh
./archon-coop/mac/coop-mac.sh logs
```

It zips the log (and older rolled logs), the state timeline, the options and the screenshots (as
`.jpg` files in `record-shots/`) onto the Desktop and shows the zip in Finder. Send both zips, one
from each Mac, with your notes and times. The reviewer reads them with
`sh archon-coop/test-bot/coopbot.sh review <zip A> <zip B> --at <your times>`
(`archon-coop/research/PLAYTEST_LOG_REVIEW_CHECKLIST.md`).

## 6. Turning it off

```sh
./archon-coop/mac/coop-mac.sh record off
```

The screenshots stay in the game's `saves/common` folder as `coop_rec_*.jpg.b64.data` files. Delete
them there when you no longer need them; each is about 100 to 250 KB.

## If it does not connect

Use the table at the end of `PLAY_ON_TWO_MACS.md`. Record mode never stops a connect; if both Macs
show different `git log` lines, do step 1 again on both.
