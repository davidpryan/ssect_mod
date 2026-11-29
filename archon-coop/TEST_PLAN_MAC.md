# Archon coop: two-Mac test plan

2026-11-28, for Starsector **0.98.5a-RC9**. This is the whole two-computer test plan from
`INSTALL_AND_TEST.md` (same 25 checks, same numbers), for two Macs. **Nothing here has been run in a
live game or on a Mac yet.** Anything marked *confirm* is a best guess to check on the first evening.
If the partner's computer is a Windows PC, it installs from a pack the host Mac makes
(`coop-mac.sh pack`) with `archon-coop/windows/coop-win.bat`; see `WINDOWS_QUICKSTART.md`. Everything
else here still applies.

The build, the install and the classpath edit are done by one script, `archon-coop/mac/coop-mac.sh`,
described in **`archon-coop/MAC_QUICKSTART.md`** in the `ssect_mod` repo. This plan starts where the
quickstart's single-window check ends, and adds what two Macs and the full checks need.

## 0. What you need

- Two Macs with Starsector **0.98.5a-RC9**, the same version on both. Ironman off on both.
- The quickstart's one-time setup on each Mac: the Xcode command-line tools, Java 17
  (`brew install --cask temurin@17`) and a clone of `github.com/whryan/ssect_mod`. Until pull
  request #1 (the RC9 move) is merged, run `git checkout rc9` after cloning (or the pull request #2
  branch, step 2).
- The same downloads of **LunaLib** and **LazyLib** on both (LunaLib needs LazyLib). For the
  Nexerelin evening also **Nexerelin 0.12.3** and **MagicLib**, from the same archives on both.
- **Parsec** on both Macs for the battle-control checks (10, 11, 20). Parsec can host from a Mac;
  macOS asks to allow Screen Recording and Accessibility for it the first time. If you are in the
  same room, a second keyboard plugged into the fighting Mac does the same job without Parsec.
  Or, without Parsec: the battle stream (`BATTLE_STREAM.md`) shows the fighter's screen inside the
  partner's game and lets the partner fly from their own keyboard.
- Optional but easiest: one USB PC keyboard with a numpad (step 3).
- A backup of each Mac's `saves` folder.

## 1. Install on both Macs (the quickstart, sections 1 to 3)

On **each** Mac, from the `ssect_mod` folder:

```sh
git log -1 --oneline
./archon-coop/mac/coop-mac.sh check
./archon-coop/mac/coop-mac.sh install
```

- `git log -1 --oneline` must print the same commit on both Macs. If your app is not
  `/Applications/Starsector.app`, add its path after `check`.
- Both Macs must build the **same commit** from a clean checkout. The handshake compares the build's
  commit, and a checkout with local changes is stamped `-dirty`. If in doubt, build on one Mac and
  copy its `mods/coop` and `mods/CoOpCombat` folders to the other.
- `install` builds both mods, installs them, puts `coop-forks.jar` first on the game's classpath
  (keeping a `.coop-backup` of the launch file) and ticks the mods.
- Run the quickstart's single-window check (section 3) on each Mac before going on.
- **Check 1** of the table below is `./archon-coop/mac/coop-mac.sh test` on the Mac that builds.

For the Nexerelin evening, unzip Nexerelin and MagicLib into the `mods` folder the `check` line
prints and tick Nexerelin in the launcher, on both Macs; `coop-mac.sh enable` then ticks MagicLib. *Confirm:* Nexerelin 0.12.3 says it
is for 0.98.5a-RC8; RC9 is a hotfix of the same release, so the launcher is expected to accept it.

## 2. Connect the two Macs

**Roles.** The quickstart's `role` command writes the connection flags and a sector seed onto each
game's launch line. Both Macs need the same seed for a New Game, so the host rolls one and the guest
copies it.

On the host Mac, the role, then a fresh seed for this campaign (it prints the line for the guest):

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host
./archon-coop/mac/coop-mac.sh seed new
```

On the guest Mac, the last word is the host Mac's address, then the seed the host's `seed new`
printed:

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app guest HOST_ADDRESS
./archon-coop/mac/coop-mac.sh seed MN-4870681211207173261
```

The `Role flags:` line it prints should show the host's address. The address argument comes with
`ssect_mod` pull request #2. Until that is merged, use its branch on both Macs
(`git fetch origin rc9-nexerelin && git checkout rc9-nexerelin`). Without an address the guest joins
127.0.0.1, which is the one-Mac test.

**The host's address.**

- `./archon-coop/mac/coop-mac.sh address` on the host Mac prints it: the Tailscale address first,
  then the home-network one (the same as `ipconfig getifaddr en0`).
- Same network: use the home-network address.
- Different houses: either both install Tailscale and the guest uses the host's Tailscale address
  (`WINDOWS_QUICKSTART.md` section 2 walks through it), or the host forwards port 7777 for **both
  TCP and UDP** on the router (`docs/player/CONNECT.md`).

**Other connection settings.** A password and player names go in
`<mods folder's parent>/saves/common/coop_options.json.data` on each Mac. The script writes them:

```sh
./archon-coop/mac/coop-mac.sh password /Applications/Starsector.app pick-one Host
```

That file is plain JSON (`{ "coop.password": "pick-one", "coop.playerName": "Host" }`; the `.data`
ending is required), and `password <app> off` removes the password. Use the same password on both
and different names.

The first time the host Mac hosts, macOS asks whether java may accept incoming connections. Allow it.

`role <app> off` removes the flags again for normal play.

## 3. Keys on a Mac keyboard

There is nothing to set. On a Mac, player 2's keys default to Mac keys (LunaLib, Player 2 tab,
**Keyboard layout**: Automatic), and the order modifier is Right Option.

- **Flying (player 2):**
  - I and K: forward and back. J and L: turn. H and ': strafe.
  - ;: fire. N: pilot next ship.
- **Partner's orders:** hold Right Option and press M (escort), ; (engage) or N (deploy next).
- **Fighting player's orders:** hold Right Option and press one of:
  - 8: escort me
  - 9: engage
  - 0: rally
  - backslash: cancel
  - delete: retreat the damaged
  - an arrow key

A USB PC keyboard still works: pick PC under Keyboard layout to use its numpad. If Right Option
never gives an order, the Mac may report it as Left Option. Add
`"coop.joint.partnerKeys": "MODIFIER=56"` and `"coop.joint.fighterKeys": "MODIFIER=56"` to
`coop_options.json.data` on both Macs.

In LunaLib's Player 2 tab, on both Macs, also turn on *Partner ships only* and *Auto-pilot my
flagship*.

## 4. First connect

1. Host Mac: open Starsector, press Play, and start a **New Game** (a Normal campaign; co-op
   refuses Survival) or load the co-op save.
2. Guest Mac: open Starsector, press Play, and start a **New Game**. The host's seed, set with
   `seed`, makes it the same sector. To rejoin later, load the guest's co-op autosave, not New Game.
3. Both games load paused into the lobby. The host presses Start, and after a three-second
   countdown the clock runs.
4. The corner line reads `HOST · session active` and `GUEST · session active`.
5. If it stops earlier, the line or the log names the difference: a mod list, a build, a Starsector
   version, or Ironman. `docs/player/CONNECT.md` covers connection failures.

Turn rules on in the **Coop Options** intel page (host). *Fight Alongside*, *Follow Partner* and
*Partner Exchange* are on the ability bar.

## 5. The checks

Suggested split:

- **Evening 1:** checks 1 to 20, a campaign without Nexerelin.
- **Evening 2:** checks 21 to 25 in a new campaign with Nexerelin on both Macs and *Nexerelin
  support* on before the first session. While you are there, repeat 2, 8 and 9 quickly to make sure
  Nexerelin did not break them.
- **Same campaign, if there is time:** checks 26 to 31, with *Guest's own quests and bounties* and
  *Guest's faction relation changes count* on. They need the guest-parity change
  (`features/guest-parity/`); skip them if your build does not have those two options yet.
- **Then checks 32 to 37**, the host's bounties on the guest. They need the shared-bounties change
  (`features/shared-bounties/`); skip them if the guest's intel screen never shows a host bounty.

Fill in the last column: pass, fail or not run.

| # | Do this | Pass | Fail | Result |
| --- | --- | --- | --- | --- |
| 1 | `coop-mac.sh test` on the Mac that builds | All green. A few tests that check Windows paths may fail on a Mac; list their names | Any other failure | |
| 2 | Host turns on *Shared treasury*; both check credits | Both show the sum of the two balances | Different numbers | |
| 3 | Each player buys and sells, then waits 15 seconds | Wallets match | They still differ after 15 seconds | |
| 4 | Save, quit, reload both games and reconnect | Balances unchanged, no second merge | Money doubles | |
| 5 | Let a month pass with something in storage | Storage fee charged once; the guest's log says `refunded this side's storage fee` | Charged twice | |
| 6 | Host turns on *Shared experience*; the lower-level player checks their level | It matches the higher player's | No change | |
| 7 | One player wins a battle | Both gain the same XP and level together | Only one gains | |
| 8 | Partner turns on *Fight Alongside* and *Follow Partner*; host flies around | The partner's fleet trails close by, and a click lets them steer | It never follows, or the click is ignored | |
| 9 | Host engages with the partner close by | Banner says the partner's fleet joined; the partner sees the stream hint | No banner | |
| 10 | Partner, watching over Parsec (or at the second keyboard), presses Pilot Next Ship | They fly their own flagship (automatically, if that option is on) | Keys do nothing | |
| 11 | *Archon mode* on, with *Partner commands own ships* at `CO_ADMIRALS` (both defaults). Partner holds Right Option and presses M (escort), then ; (engage), then N (deploy next). Then the host holds Right Option and presses 8 | Partner's wingmen escort, then engage, then the next ship deploys; on 8 the partner's ships near the host escort the host. ; without the modifier just fires | `refused` in the log, or the partner's own ship also slows or fires | |
| 12 | Finish a joint battle in which partner officers fought | The partner's log says `Coop partner officer XP: ... gained N XP` | No such line | |
| 13 | With *Recover ships* on, the partner loses a ship | A dialog offers it back, and it returns damaged | No dialog | |
| 14 | Fight a battle with no partner nearby | Everything plays as before | Anything new appears | |
| 15 | Host turns on *Archon mode* only | Every shared rule reads on in Coop Options | Any stays off | |
| 16 | *Shared story points* on: one player spends a point, then you both level up | Both pools drop by one, then rise by one | Rise by two, or only one side changes | |
| 17 | *Free skill respec* on: respec on the Character screen | Story points unchanged a moment later; log says `Coop free respec` | Point stays spent | |
| 18 | *Partner Exchange*: give a refitted, damaged ship, then send 100 supplies | Partner gets the same fit, D-mods and damage, and the supplies; your officer is unassigned | Stock ship, or nothing arrives | |
| 19 | *Fight Alongside* on, refit a ship, wait 10 s, fight a joint battle | The fighter sees your fit on that ship | Stock loadout | |
| 20 | Partner opens the tactical map offered at battle start, on their own Mac, and gives an order | The ship obeys on the fighter's screen | `Waiting for the battle...` never clears | |
| 21 | Nexerelin 0.12.3 on both, *Nexerelin support* on, connect | Guest log: `Coop guest Nexerelin pass removed`; no Nexerelin mining fleets appear near the guest only | No such line, or a Nexerelin invasion or mining fleet appears near the guest only | |
| 22 | Fast-forward on the host until a Nexerelin invasion takes an NPC market, then save, quit and reconnect | The guest's map shows the new owner within 5 s; the reconnect is accepted | Owners differ, or the reconnect is refused with a fingerprint mismatch | |
| 23 | Guest invades a market for the player | The host gets the market too, and both show the same size | The host keeps the old owner, or the log says `refused guest market owner` | |
| 24 | Guest attacks an NPC fleet with a second NPC fleet nearby | One enemy fleet in the battle; the guest's log says `put mirror ... back out` | Both fleets fight, then the second is back whole afterwards | |
| 25 | Nexerelin on, *Archon mode* and *Nexerelin support* both off | The host sees one warning line per session | No warning | |
| 26 | *Guest's own quests and bounties* on: the guest takes a contact mission with a target fleet, or a MagicLib bounty | Guest log `Coop guest quest fleet kept`; the target stays on the guest's map | The target vanishes within a second | |
| 27 | Same moment, on the host | Host log `Coop guest quest fleets on the host: 1`; the fleet is on the host's map where the guest sees it, and clicking it starts no battle | Not there, or the host can attack it | |
| 28 | Guest kills the target, host with *Fight Alongside* on | The quest completes and pays the guest; the host's copy disappears within a second | The quest stays open, or the host's copy stays | |
| 29 | Guest saves and reloads with a quest fleet alive, then reconnects | The fleet is still there; the host shows it again | Gone after the load | |
| 30 | *Guest's faction relation changes count* on (with *Nexerelin support*): a guest's Nexerelin agent lowers relations between two NPC factions | Guest log `GUEST_REP_DELTA faction pair`, host log `applied the guest's faction relation move`; both intel faction screens show the same value | Only the guest's game changes, or it snaps back | |
| 31 | Same as 30 with the option off | No `faction pair` line | A `faction pair` line appears | |
| 32 | *Guest's own quests and bounties* on, and the host has a person bounty on its intel screen | Within a few seconds the guest's intel screen shows "Personal Bounty - <name>" with the host's reward, days left and hideout; host log `Coop sent BOUNTY_SET` | Nothing on the guest | |
| 33 | Guest flies to that target while the host is somewhere else | The target is hostile on the guest's map and the guest can attack it | It shows as neutral and cannot be engaged | |
| 34 | Guest kills the target, *Shared treasury* on | Host log `Coop bounty paid for the partner's kill`; both wallets rise by the reward once; both intel screens say "Bounty Completed" | No payment, paid twice, or "Bounty Ended" | |
| 35 | Same with *Shared treasury* off, on the next bounty | The guest's credits rise by the reward and the host's do not; guest message `Bounty payout` | The host is paid, or nobody is | |
| 36 | Host kills a bounty itself | Paid once; the guest's entry turns to "Bounty Completed" | Paid twice, or the guest's entry stays | |
| 37 | Host turns *Guest's own quests and bounties* off mid-session | The guest's bounty entries disappear within a few seconds | They stay | |

**Joint-command probe** (optional, one battle): add `-Dcoop.joint.probe=read,order` to the
fighting Mac's launch line, next to the role flags, and fight one battle. It answers nine engine
questions in the log. See `docs/JOINT_COMMAND.md`, "Live checks".

## 6. What to send back

- The table above with the last column filled in, and which Mac was the host.
- `starsector.log` from **both** Macs (`find <your app> -name starsector.log` prints where it is),
  after any failure or at the end of the evening. Useful search terms: `shared treasury`,
  `shared XP`, `shared story points`, `free respec`, `gift`, `FLEET_REFIT`, `partner officer XP`,
  `Coop recovery`, `partner flagship`, `joint`, `follow`, `market owner`, `NPC market`, `Nexerelin`,
  `put mirror`, `guest quest fleet`, `faction pair`, `BOUNTY_SET`, `partner's kill`, `bounty`.
- The output of `coop-mac.sh check` from both Macs, and whether the role edit (step 2) and the keys
  (step 3) worked as written.

## Known limits

- The recovery offer is gone if you reload before answering it.
- A gift is lost if the receiving game crashes in the second between send and arrival.
- The free respec spots a respec by skill levels dropping. If vanilla applies a respec differently,
  check 17 fails and the point stays spent.
- Two purchases in the same instant can take the wallet below zero for a moment.
- With Nexerelin, play the campaign only together. A host that plays alone moves markets the guest's
  save lacks, and the reconnect is refused. Nexerelin's intel and NPC-built industries stay on the
  host; respawn bases and the player outpost are not copied. Either player can take every Nexerelin
  action (the guest's is carried out on the host's game); only creating a task group is host-only.
- Without *Guest's own quests and bounties*, take mod quests and bounties on the host: the guest's
  game removes NPC fleets it did not get from the host, quest targets included. With it on, the guest
  can take them too, and it sees the host's person bounties and is paid for killing their targets.
  Still not covered: a MagicLib or mod bounty the host took (the guest's kill pays nobody), and a mod
  quest fleet with no quest mark, which is still removed.
- Without *Guest's faction relation changes count*, run agent (covert ops) missions from the host.
  With it on, the guest's agents count for relations. With *Nexerelin support* on, their market
  effects (unrest, sabotage, rebellion) reach the host's game too.
- Cooperative Combat's shared-screen limits still apply: one camera on the fighting player,
  forward-only aiming and AI-aimed shields.
