# Test guide 1: everything on one Mac

For Starsector **0.98.5a-RC9**. Two copies of the game on one Mac play host and guest over
127.0.0.1: the host is `/Applications/Starsector.app`, the guest is the copy at
`~/Applications/Starsector-Guest.app`. The corner line in each window says which one it is.

The order: an automated run first (it covers the basics and finds the big breaks quickly), then hand
checks in one sitting, then checks that come up while you play, then a Nexerelin campaign. Checks that
need a real network link (Wi-Fi off, a dropped connection) are in guide 2,
`TEST_GUIDE_TWO_MACS.md`.

Every command runs in Terminal from `~/ssect_mod`. Quit both games before `setup`, `install`,
`bridge`, `seed`, `role` or `testoff`. The full wording of every check ID is in
`starsector-coop/docs/ARCHON_TRACK.md`, under "Live checks still owed".

| Part | What | About |
| --- | --- | --- |
| 0 | Update and install | 10 min |
| 1 | Automated run, then the battle view check | 30 min |
| 2 | Hand checks in one sitting (blocks A to G) | 2 hours, can be split |
| 3 | Checks that come up while you play | as you play |
| 4 | Nexerelin campaign | 1 hour, then as you play |
| 5 | Hidden bases and support fleets | checks in issue #100 |

## Part 0. Update and install

The one-time setup from `MAC_QUICKSTART.md` section 0 must be done (Xcode tools, Java 17, the clone,
LazyLib and LunaLib in the game's `mods` folder). Two games need a lot of memory, so close other apps.

Quit both games, then update, build and install in one go:

```sh
cd ~/ssect_mod
git checkout main
git pull
./archon-coop/mac/coop-mac.sh setup
./archon-coop/mac/coop-mac.sh doctor
```

`setup` builds the mod, installs it in both copies (it makes the guest copy the first time) and
rolls one fresh sector seed for the pair. It takes a few minutes and ends with `Done.`

**After every `git pull`, run `setup` again** (or `install`, which keeps the seed). A pull alone
updates the runner but not the mod inside the two games, so the games would test an old build.

**Pass:** `doctor` prints no `FAIL` line, `./archon-coop/mac/coop-mac.sh check` prints
`Plays as: host`, and `./archon-coop/mac/coop-mac.sh check ~/Applications/Starsector-Guest.app`
prints `Plays as: guest`.

Keep this Terminal window open, and give the two logs short names. Later steps search them:

```sh
HOSTLOG="$(find /Applications/Starsector.app -name starsector.log | head -1)"
GUESTLOG="$(find ~/Applications/Starsector-Guest.app -name starsector.log | head -1)"
```

## Part 1. The automated run, then the battle view check

The runner drives both games through the mod's own test bridge. The bridge listens on 127.0.0.1
only, inside Starsector. Nothing presses keys or moves the mouse, and nothing else on the Mac is
touched. `TEST_RUN.md` explains each step.

1. Turn the bridge on for both copies:
   ```sh
   ./archon-coop/mac/coop-mac.sh bridge both on
   ```
2. Turn the battle view check on for the host copy:
   ```sh
   ./archon-coop/mac/coop-mac.sh viewcheck host on
   ```
   `./archon-coop/mac/coop-mac.sh check` should now say `Test tools:   ON:` with `viewcheck=1` in the
   list. You never need to edit the launch file by hand.
3. Start both games, then the runner:
   ```sh
   ./archon-coop/mac/coop-mac.sh launch both
   ./archon-coop/mac/coop-mac.sh drive
   ```
4. Host window (it opens first): untick **Fullscreen**, press **Play**, start a **New Game** and pick
   its last option, **Continue (host coop game on port 7777)**. Then the guest window: the same, with
   **Continue (join coop host 127.0.0.1:7777)**. Click nothing in the lobby: the runner presses Ready
   and Start.
5. When the Terminal says `>>> YOUR TURN`, do what it says. There are two turns: deploy your ships on
   the host's deployment screen and press **Done**, then in the guest's battle view hold **W** for
   about 10 seconds before flying as you like. Everything else runs by itself.
6. When the Terminal prints `Done: N pass, N fail`, quit the **guest's** game: a Simulator battle
   while your partner is connected drops their link for now (issue #99). In the **host** window,
   close the message that your partner left, press **Start anyway** in the lobby and confirm. Then
   open a ship's refit screen, press **Simulator** and start any battle. After about 20 seconds a
   battle message starting `Coop view check (Simulator)` says the check is done. Leave the Simulator.
7. Quit the host's game, then collect everything and turn the test tools off:
   ```sh
   ./archon-coop/mac/coop-mac.sh logs
   ./archon-coop/mac/coop-mac.sh testoff
   grep "Coop view check" "$HOSTLOG"
   ```

**Pass:** `Done: N pass, 0 fail`, and the view check lines report `0 failures`. A `warning` names
something the battle view draws plainer than it should; a `note` is a known limit.

**Send:**
- `~/ssect_mod/coopbot-reports/drive-<time>.zip` and the logs zip that `logs` put on the Desktop, in
  the project chat.
- The logs zip now holds the check's report too (`host/coop_viewcheck.json.data`), so there is
  nothing else to send for it.

What the runner already covered: the connect, the shared wallet, story points and experience,
Partner Exchange gifts, a faction standing, the host's bounties and a system bounty on the guest's
intel screen, a blueprint, a saved design and a production order (the data side of F1, F3 and F5),
Teleport to Partner, motion smoothness, a battle with the guest joining, the post-battle screens,
Listen in at a market (LI14), trades at a market, and a paired save.

## Part 2. Hand checks in one sitting

The test tools are off now, so both games behave as in real play. Launch both and load the campaign
from Part 1: host first, **Load Game** and its newest co-op save, then the guest the same way. The guest
presses **Ready**, the host presses **Start session**.

```sh
./archon-coop/mac/coop-mac.sh launch both
```

Archon mode is on by default, so every rule below starts on. The rules are under Intel (`E`), the
**Coop** tag, **Coop Options**. Do the blocks in this order. Write down the ID of anything that fails.

### Block A. Each other's cargo and ships (10 min)

| ID | Do this | Pass |
| --- | --- | --- |
| INV1 | Guest: Intel, Coop tag, **Partner: `<host>`** | A Cargo heading with fuel, supplies, crew, marines and cargo matching the host's own cargo screen, the host's cargo icons, then a Ships heading with the host's ships |
| INV2 | Host buys 100 supplies; the guest reopens that entry within 10 s | Supplies are 100 higher, and it says it was updated a few seconds ago |
| INV3 | Guest turns **Fight Alongside** off; host refits one ship. Guest: **Partner Exchange**, **View `<host>`'s ships** | Both fleets side by side; hovering the refitted ship shows its real weapons and hullmods, its officer and CR |
| INV4 | Guest: **Partner Exchange**, **View `<host>`'s cargo**; click a few items, then **Close** | Titled `<Host>'s cargo (look only)`, no logistics strip; Close and Back return to the exchange options; the feed says `Nothing was taken: ...`; the host's cargo is unchanged |
| INV5 | INV1 to INV4 the other way round: the host looks at the guest | The same, with the names swapped |
| INV6 | Both fly through hyperspace for a minute | The partner's fuel keeps falling on each intel entry |
| INV7 | Host: Coop Options, **See your partner's cargo and ships** off, then on again | The Cargo and Ships sections and both View options go on both games within a few seconds, and come back within about 5 s |

### Block B. Listen in (15 min)

In this order:

| ID | Do this | Pass |
| --- | --- | --- |
| LI1 | Host docks at a market; the guest stays on the map | Guest feed, once: `<host> is talking to <person> at <market>. Press L to listen in.` |
| LI2 | Guest presses **L** | A copy of the host's conversation opens: the blue `Listening in: ...` line, the host's text, portrait and options, and **Stop listening**. The host sees `<guest> is listening in.` |
| LI3 | Host reads on, then picks an option | New text shows in the copy almost at once, the picked option flashes, then the new options show |
| LI4 | Guest clicks an option in the copy | Guest: `You suggested: <option>. Only <host> can choose.` The host's matching button flashes with `<guest> suggests: <option>`. Nothing is picked for the host |
| LI5 | Guest presses **Stop listening** (or Escape), then **L** again | The copy closes at once and the host sees `<guest> stopped listening.`; L opens it again |
| LI7 | Host opens **Trade** from the dialog, then comes back | The copy's options grey out with `<host> is trading.`, and light up again on return |
| LI6 | Host leaves the dialog | The copy shows `<host>'s conversation has ended.` and closes by itself after about 2.5 s |
| LI8 | Guest listens to a bar visit, a contact's mission talk and a fleet encounter of the host's | The copy follows each one |
| LI9 | Host starts a battle from that fleet encounter | The copy closes with `<host> went into battle.` |
| LI11 | No partner conversation: guest presses L on the map, then in its own cargo screen. Then with a host conversation going, guest presses L in its cargo screen | Nothing opens and no line appears in any of the three; the key goes to the game |
| LI12 | While the guest listens, host turns **Listen in on partner conversations** off, then on | The copy closes with `Listen in was switched off.`; while off there is no feed line and L does nothing; once on, the next dialog gets its feed line |
| LI13 | Block B again the other way round: the guest talks, the host listens | The same, with the names swapped |

### Block C. Missions and bounties (25 min)

| ID | Do this | Pass |
| --- | --- | --- |
| M1 | Host takes a contact mission (a delivery) | Within about 3 s the guest's intel screen shows it under Missions with the same title, days left and reward, marked `Your partner's mission` |
| M2 | Guest takes a contact mission | The same on the host |
| M3 | Host finishes the M1 delivery | The guest's entry reads `Completed by your partner`, then fades; the reward lands once |
| M6 | Host takes a contact bounty (a pirate or a deserter); the guest kills the target | Completed on both, paid once, never shown as failed |
| M8 | A host mission target in the guest's system, from a faction the guest is not hostile to | It shows hostile on the guest's map; attacking costs the same standing the host's attack would |
| M4 | A system bounty in a system with pirates (Intel, Bounties). The guest kills two pirate ships there while the host is elsewhere | `grep "credited the partner's battle" "$HOSTLOG"` shows `paid=` above 0; the shared wallet rises once |
| M10 | Both take the same job from the same contact, one after the other | The second player gets the handed-back line and its copy turns over; the first keeps the job; nobody loses standing |
| M12 | Host turns **Shared missions and bounties** off; the guest saves and reloads. Then turn it back on | The partner's entries go within about 3 s, and the reload is clean with none left |

### Block D. Faction screens (20 min, plus a month end)

| ID | Do this | Pass |
| --- | --- | --- |
| F1 | Host learns a blueprint from a blueprint package in its cargo (from loot or a market) | Within a few seconds the guest's Doctrine and Blueprints screen lists it |
| F2 | Guest marks a ship as a priority and turns weapon auto-enable off on that screen | The host's screen shows both after reopening it |
| F3 | Host saves a design on the refit screen; the guest opens the refit screen on a ship of that hull | The design is in the guest's list with the same name and fit; refitting a guest ship from it gives that fit |
| F4 | Guest removes that design | It is gone from the host's list |
| F5 | Guest places a custom production order, the host adds a line to it; let the month end | One order book on both; one delivery and one charge in the shared wallet; `grep "the host produces this month's orders" "$GUESTLOG"` finds the line |
| K5 | Guest renames the faction and changes the flag; then the host changes the doctrine's aggression | Each side shows the other's change, with a feed line on the side that changed |
| F10 | Turn off **Shared blueprints and doctrine priorities**, **Shared saved ship designs** and **Shared custom production orders** in turn, and repeat F1, F3 or F5 for each (F1 needs a second blueprint package). Turn each back on. The fourth rule, **Shared colony administrators**, goes with F6 in Part 3 | With a rule off, that change stays on its own game; with production off, each game produces its own orders |

### Block E. Fast-forward keys (5 min)

| ID | Do this | Pass |
| --- | --- | --- |
| WS3 | Both leave vanilla's "speed up time is a toggle" unticked (the default). Unpause; the guest holds Shift and lets go, then the host does | Time runs fast on both screens while Shift is held and stops on release; `grep "fast-forward request applied" "$HOSTLOG"` shows `fastForward=true`, then `=false` |
| WS4 | Guest ticks the toggle setting, the host leaves it. Guest taps Shift once; then the host holds and lets go. Afterwards the guest unticks it again | The guest's tap turns fast-forward on for both and leaves it on; the host's hold turns it on and its release off, for both |
| WS5 | Guest holds Shift and clicks the host window while still holding it | Fast-forward stops on both screens within a frame or two |

### Block F. Battles while someone is away (15 min)

| ID | Do this | Pass |
| --- | --- | --- |
| OC1 | Guest attacks a small fleet. During the battle, minimize the guest window (Cmd+M) for two minutes, then come back and finish | The host's map stays paused the whole time with no "connection lost"; `grep "no BATTLE_STATUS" "$HOSTLOG"` finds nothing; the battle's result comes through as usual |
| OC6 | Host attacks a fleet with the guest close by. The guest joins and picks **Fly it from here (battle view)**, flies a little, then closes the battle view (or clicks the host window) for 20 s | No pause and no "lost connection" line on the host; the guest's ship sits still while they are away |
| OC2 | Guest attacks a small fleet, then quits the guest game outright (Cmd+Q) | About 30 s later `grep "no BATTLE_STATUS" "$HOSTLOG"` shows `(link down)` and the host's map is free again. Relaunch the guest and load its save: it reconnects |

### Block G. Last checks of the sitting (20 min)

1. **SD1.** You have now played well over 20 minutes together. Search both logs:
   ```sh
   grep "Coop state check" "$HOSTLOG" "$GUESTLOG"
   ```
   **Pass:** no `left alone` line, and any `differ from the host this time` is followed by quiet or
   by `back in step`.
2. **WS6.** The guest quits to the main menu, which ends the session; the host closes the
   `The guest left the game.` notice and plays on alone. **Pass:** Shift is a hold in the host window.
   Then the host quits to the main menu too, and the guest loads a save and presses **Cancel** on the
   connecting screen (no host is listening now). **Pass:** Shift is a hold in the guest window.
3. Quit both games. Back up the guest copy's settings file:
   ```sh
   GSET=~/Applications/Starsector-Guest.app/Contents/Resources/Java/data/config/settings.json
   cp "$GSET" "$GSET.backup"
   ```
4. **OC3.** Set the guest's fast-forward to 4x, and check the line now ends in 4:
   ```sh
   sed -i '' -E 's/("campaignSpeedupMult"[^0-9]*)[0-9.]+/\14/' "$GSET"
   grep campaignSpeedupMult "$GSET"
   ```
   Launch both and connect. **Pass:** fast-forward runs at 2x on both. Then the host quits to the
   main menu, and the guest quits to the main menu, loads a different save and presses **Cancel** on
   the connecting screen. **Pass:** fast-forward is 4x again in the guest window, and Shift is a
   hold.
5. **WS13.** Quit both. Put the file back, then set the guest's `xpGainMult` to 2:
   ```sh
   cp "$GSET.backup" "$GSET"
   sed -i '' -E 's/("xpGainMult"[^0-9]*)[0-9.]+/\12/' "$GSET"
   grep xpGainMult "$GSET"
   ```
   Launch both and connect. **Pass:** refused with `COOP-MODS` and a `content rules` line, and
   `grep "Coop shared rules:" "$HOSTLOG" "$GUESTLOG"` shows lines that differ only at `xpGainMult`.
6. Quit both and put the file back: `cp "$GSET.backup" "$GSET"`. The next connect goes through.

## Part 3. Checks that come up while you play

These need time to pass or a story to happen. Keep playing the Part 1 campaign with the test tools
off, and tick each one off when it comes up.

| ID | When | Pass |
| --- | --- | --- |
| K1 | Host learns a new ability (Transverse Jump from the Galatia Academy story is the usual first) | Guest feed `Co-op: you learned <ability> from your partner`; it is on the guest's bar and works |
| K7 | Before the next one: Coop Options, **Shared abilities (Transverse Jump and others)** off; the host learns an ability; switch it on again | The guest does not get it while off, and gets it within a few seconds once on |
| K2 | Guest enters a system the host never visited and finds a derelict probe | The host's map shows the system explored and the probe discovered; the host's experience bar does not move |
| K3 | Guest takes topography readings in hyperspace (Sensor Burst near a pulsar, a slipstream, a storm) | The host's topography bar rises by the same amount; past 250 the host gets Reverse Polarity too |
| K4 | Guest's readings fill the bar to 1000 | Only the guest gets the Topographic Data in cargo; both bars are equal afterwards |
| K6 | Host develops a contact at a market; both save, quit and reload | The guest has the same contact with the same portrait, before and after the reload |
| SD2 | Guest takes a topographic reading, quits without saving, loads the save from before it, reconnects and takes another | The host's bar rises by the second reading at once; both bars equal |
| SD3 | Visit a temporary system together (a hyperspace storm pocket or a quest system), then `grep "Coop state check" "$GUESTLOG"` | No `left alone: kn` |
| M5 | Host holds a commission; the guest kills ships of the commission's enemy | The host's commission pays as for its own kills; the guest sees the commission entry |
| M7 | A contact bounty on a station, or a pirate base; the guest destroys the station | Paid once; the host's credit line has `despawned=1` |
| M9 | Host is on a Galatia Academy or Askonia step with a fight; the guest tries to engage that fleet | Refused with a line about the partner's story; the host engages, the guest joins with Fight Alongside, and the scene plays on the host |
| F6 | Guest hires an administrator at a comm board; the host assigns them to a colony | The colony shows them on both; at the month's end the salary is paid once |
| F7 | Host lets that administrator go; save, quit and reload both | Gone on both, and still gone after the reload |
| F8 | Guest installs an Alpha Core as a colony's administrator | The host's colony shows an AI core administrator with the same bonuses |
| F9 | The engine drops a queued construction (a queued upgrade whose base industry was removed) | Both logs have `Coop construction refunds: ... aborted by the engine`; the refund lands once |
| CM1 | Host founds a colony and lets a month pass; guest: Intel, Colonies tag | `Colony Crises (host's meter)` with the host's progress, factors and systems |
| CM2 | Host's meter moves | The guest's page follows within a few seconds; nothing on it can be clicked to change it |
| CM3 | Host: **Colony crisis meter for the guest** off, then on | The guest's page goes, then comes back |
| WS1 | Host is at least 10 light years from a Remnant system (a Remnant warning beacon marks it); the guest jumps in | The guest meets the system's Remnant patrols, as a solo player would |
| WS2 | Host flies back while the guest stays | No Remnant fleet vanishes beside the guest; once both are far away the patrols go, and the survivors are back next visit |
| WS7 | Host's intel shows a new `Hostilities` entry (two NPC factions at war) | The same entry on the guest within about 5 s, with a feed line; `grep "reconciled the host's NPC wars" "$GUESTLOG"` |
| WS8 | Connect to a save with wars running; later one of them ends on the host | Each war shows on the guest at connect (no feed line); at peace the guest's entry turns `Hostilities Ended` with a feed line |
| WS9 | A host colony gets Pather cells (`Active Luddic Path cells`); the guest opens that colony | The same condition and stability on both, and a Luddic Path cells entry on both intel screens |
| WS10 | Those cells go to sleep or go away | The guest follows within about 5 s and the stability numbers match |
| WS11 | Host's feed shows `Luddic Path Cells - Incident` (or `Incident Averted`) | The same line on the guest within about 5 s; the same disruption or stability on both colony screens |
| WS12 | Guest destroys the Pather smuggler fleet heading to that colony before it gets home | No incident on either game |

## Part 4. Nexerelin campaign

1. Quit both games. Unzip **Nexerelin 0.12.3** and **MagicLib** into the host copy's `mods` folder
   (`./archon-coop/mac/coop-mac.sh check` prints where it is).
2. `./archon-coop/mac/coop-mac.sh launch host`, tick **Nexerelin** in the launcher, and quit.
3. `./archon-coop/mac/coop-mac.sh install`. It ticks MagicLib and copies the mods and the ticked list
   into the guest copy.

First three new games. Run `./archon-coop/mac/coop-mac.sh seed new` before each, and start the host
first:

| ID | Do this | Pass |
| --- | --- | --- |
| NX1 | Both start with Nexerelin's new-game screens, leaving each copy's own defaults; connect | It connects, or the refusal names the settings that differ (`Nexerelin new-game settings differ: ...`); `grep "recorded Nexerelin new-game settings" "$HOSTLOG" "$GUESTLOG"` finds both |
| NX7 | Host ticks Nexerelin hard mode, the guest does not; connect | It connects; the guest's feed says the settings differ (`hard mode host true, here false`) |
| NX2, NX3 | Same settings on both, but the guest ticks easy mode; both pick the same faction start (for example Hegemony); connect. **Keep this campaign** | Both logs say `difficulty easy set back to normal`; Settings shows Normal on both. The guest's feed says its own Hegemony commission was ended; only the host has a commission entry; one salary at the month's end |

Then, in that campaign:

| ID | Do this | Pass |
| --- | --- | --- |
| NX4 | Guest accepts a commission from a faction official; later resigns it in the same conversation | `Co-op: sent to the host's game...`; the host's intel has the commission and the guest's military market opens; resigning asks Yes or No, then both lose it, and the reputation loss lands once |
| NX5 | Guest docks at an NPC market and forms an alliance with its faction | The option is not greyed; within about 2 s the guest's feed `Partner's game (Nexerelin): formed ...`; both games' alliance intel lists the same members |
| NX6 | Guest's first battle of the campaign against a fleet that loses a ship | The guest's milestone shows "first battle" and the shared story points rise once |
| NX8 | Guest hires an agent at a bar and orders Sabotage on an NPC market's industry; let time pass | The industry shows disrupted on both games; `grep "agent.sabotage" "$HOSTLOG"` shows `ok=true` |
| NX9 | Guest buys an NPC colony where Nexerelin offers it | The credits leave once; both games list the colony as governed by the player |
| M11 | Host takes a Nexerelin or MagicLib bounty; the guest kills the target | It pays once on the host (if not, send the host's credit line with `paid=0`) |
| NX14 | Guest docks at a military base, creates a task group with two ships and an officer, then disbands it from its intel entry | One group on both intel screens (`grep "made the guest's Nexerelin task group" "$HOSTLOG"` shows one line); after Disband the ships are back in the guest's fleet once |
| NX15 | Host turns **Nexerelin support (share market owners)** off; afterwards on again | The guest's commission options are gone, and Nexerelin's options act on the guest's game only |

Once the guest has colonies (as you play):

| ID | Do this | Pass |
| --- | --- | --- |
| NX10 | Guest requests a raid fleet from its own colony against a hostile market | Guest feed `... a raid fleet of N points is organizing at ...`; the guest's map shows the fleet when it launches; the credits leave once |
| NX11 | Guest grants autonomy to one colony, then transfers another to a friendly faction | Both games show the autonomy, and the transferred colony's new owner within about 5 s |
| NX12 | Guest buys a stabilization package at its own colony | Stability rises at once on the guest and within a few seconds on the host's copy; the credits leave once |

NX13 needs a dropped link, so it is in guide 2.

## Part 5. Hidden bases and support fleets

The fix is on `main` since pull request #102 ("Hidden bases in one place; support fleets work for the
guest"). After a new `setup`, run the checks written out in issue #100: HB1 to HB4 (hidden bases)
and SF1 to SF10 (support fleets). Each one says what to do and what passing looks like. The support
fleet checks need a host colony with a military base or high command, and the Coop Options rule
**Support fleets for both players** on (the default). SF11 needs two computers: guide 2, Part 7.

## What to send back

- Part 1: the runner's zip and the logs zip, in the project chat. The logs zip holds the view
  check's report.
- Parts 2 to 5: the IDs that failed. After a failure, run `./archon-coop/mac/coop-mac.sh logs` and
  send the zip with the ID.

Before playing for real, `./archon-coop/mac/coop-mac.sh check` should say
`Test tools:   none (ready for real play)`. Part 1 already ran `testoff`; run it again if you turned
anything back on.
