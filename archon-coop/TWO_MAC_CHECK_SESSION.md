# One two-Mac session that ticks off the owed checks

For Starsector **0.98.5a-RC9**. Two players, each on their own Mac, on the same Wi-Fi. **Mac A**
hosts and **Mac B** joins. Both games run with record mode on (`PLAY_AND_RECORD_TWO_MACS.md`), so
every failure can be found afterwards in the logs and screenshots by its clock time.

This is one ordered play session of about **2 hours 45 minutes**, with three breaks. It follows a
new campaign from the lobby through the map, stations, missions and battles to saving, and ends with
link drops and crashes, which can spoil a session and so come last. Every step names the check IDs
it covers; they are the IDs in tracker issue #52 and its sub-issues, and every one of them is for
code that is on `main`. Steps marked **(extra)** can be skipped when time is short.

Rules for the whole session:

- **If a step fails, note the clock time on your Mac and one line on what you saw.** The time is
  how the logs and screenshots are found. Then carry on with the next step.
- "Mac A" and "Mac B" say who does what. "Both" means both players.
- A log check can be read on the spot (step 0.6 shows how) or afterwards from the zips. If you are
  short of time, skip the `grep` and only look at the screen.
- Leave **Nexerelin off** on both Macs. Its checks (#58, #75) need their own campaign.
- Teleport to Partner recharges for one game day after each use. If the button is grey, unpause and
  let a day pass.
- Tick the sheet at the bottom as you go.

| Block | What | About |
| --- | --- | --- |
| 0 | Setup: the same build, record on, roles | 15 min |
| 1 | Connect and lobby | 10 min |
| 2 | On the map: follow, partner line, teleport, hyperspace | 25 min |
| Break 1 | | 5 min |
| 3 | Stations and trading at Jangala and the abandoned station | 35 min |
| 4 | Missions and bounties | 15 min |
| Break 2 | log check after 20+ minutes | 5 min |
| 5 | Battles | 30 min |
| 6 | Option switches | 10 min |
| 7 | Saving and loading | 15 min |
| Break 3 | save a safe point | 5 min |
| 8 | Link drops | 20 min |
| 9 | Crashes and freezes (last) | 15 min |
| 10 | Send the logs | 5 min |

## Block 0. Setup (both Macs, 15 min)

First time on a Mac? Do `PLAY_ON_TWO_MACS.md` "What both players need" and step 1 first. Quit the
game before every command below.

**0.1 Both: the same build.**

```sh
cd ~/ssect_mod
git checkout main
git pull
git status --short
./archon-coop/mac/coop-mac.sh install
git log -1 --oneline
```

Pass: `git status --short` prints nothing, `install` ends with `Done.`, and `git log` prints the
same line on both Macs. If `git status` lists `coopbot-reports/` or `.DS_Store`, move the folder to
the Desktop or delete the file, then run `install` again.

**0.2 Both: test tools off, record mode on.**

```sh
./archon-coop/mac/coop-mac.sh testoff
./archon-coop/mac/coop-mac.sh record on
./archon-coop/mac/coop-mac.sh check
```

Pass: `check` shows `Record mode:  on` and `Test tools:   none (ready for real play)`, and no
`NOT FOUND` or `Missing:` line. Covers **T2** (with step 1.3). If it fails, note the clock time.

**0.3 Mac A: host role, a new seed, the address.**

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host
./archon-coop/mac/coop-mac.sh seed new
./archon-coop/mac/coop-mac.sh address
```

Send Mac B the "Same network" address and the seed `seed new` printed.

**0.4 Mac B: guest role with Mac A's address and seed.** Put your own address and seed in place of
the two examples.

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app guest 192.168.1.20
./archon-coop/mac/coop-mac.sh seed MN-1234567890
./archon-coop/mac/coop-mac.sh check
```

Pass: `Plays as: guest` with Mac A's address and the same seed.

**0.5 Both: the same mods.** In the launcher, tick only **LazyLib**, **LunaLib**,
**Cooperative Combat** and **Starsector Coop V1**, the same on both Macs.

**0.6 Both: a name for the log**, in the Terminal window you keep open all session:

```sh
LOG="$(find /Applications/Starsector.app -name starsector.log | head -1)"
echo "$LOG"
```

A log check then looks like `grep "Coop session tips shown" "$LOG"`.

**0.7 Both: a clock.** Keep the Mac's clock visible in the menu bar with seconds
(System Settings, Control Center, Clock Options, Display the time with seconds). Write the start
time on the tick sheet.

## Block 1. Connect and lobby (10 min)

**1.1 Mac A:** open Starsector, **Play**, **New Game**. Pick a normal start (not Survival), and the
same starting fleet you agree with Mac B, so both fleets have the same hulls. Last option
**Continue (host coop game on port 7777)**. If macOS asks about incoming connections for java,
choose **Allow**.
**Mac B:** the same, with **Continue (join coop host ...)**.

**1.2 Both, in the lobby, before anyone presses a button:** hover over **Partner Exchange**.
Pass: red `Unavailable: the session has not started...`. Covers **42** (first half). If it fails,
note the clock time.

**1.3 Mac B presses Ready, Mac A presses Start session.** Read the corner line on both.
Pass: `HOST · session active · N ms · loss 0% · udp` on Mac A and the same with `GUEST` on Mac B,
N under about 20; both maps show the same sector (Corvus). No orange "Test tools are on" line in
either feed. Covers **NET1**, **T2** (second half). If it fails, note the clock time.

**1.4 Both, 5 s on the map:** read the message feed.
Pass: `Co-op is live with <partner>`, the `coop_` abilities by name, and where the rules are.
`grep "Coop session tips shown" "$LOG"` finds one line. Covers **43**. If it fails, note the clock
time.

**1.5 Both: hover over Partner Exchange again.**
Pass: green `Ready: <partner> is connected.` Covers **42** (second half). If it fails, note the clock
time.

**1.6 Both: wait one minute on the map, unpaused.**
Pass: after about 30 s each feed shows `Co-op: state stream 20 Hz - clean 30 s` and the corner line
ends in `20 Hz`; the partner's icon glides with no stutter. (Log: `Coop interpolation delay ->`
near 110 ms.) Covers **56**. If it fails, note the clock time.

**1.7 Both: compare credits.**
Pass: the same sum on both within 15 s. Covers **NET2**. If it fails, note the clock time.

**1.8 Mac A: Intel (`E`), the Coop tag, Coop Options. Change nothing.** Mac B opens the same page.
Pass: every rule in the table reads on, and `coop.joint.mode` reads `CO_ADMIRALS`, on both.
Covers **13** (first half; the second half is step 6.1). If it fails, note the clock time.

## Block 2. On the map together (25 min)

All in Corvus, then a trip to hyperspace and back.

**2.1 Mac B: Follow Partner on. Mac A flies around the system for a minute, then stops.**
Pass: Mac B's fleet trails about 125 su behind at an even pace with no jumps, surging or stopping,
and parks once beside Mac A when it stops. Mac B clicks inside the ring: the click works, and
following waits until Mac B leaves the ring. Covers **NET4**, **9**. If it fails, note the clock time.

**2.2 Mac B: Follow Partner off. Mac A flies a few thousand su away.**
Pass on Mac B: under the link line `Partner <name> · Corvus, 3.1k su NE · N ships`, the numbers
change smoothly. With Mac A off screen, a blue chevron on the screen edge points at it, labelled
`<name> 6.2k su`; try zoomed in and out. The arrow hides while the map, a market or the fleet screen
is open. Covers **67** (first part), **68** (first part). If it fails, note the clock time.

**2.3 Mac B: Intel (`E`), Coop, Coop Partner.**
Pass: the entry reads `Partner: <name>`; selecting it shows the map at Mac A's fleet with an arrow
from Mac B's, the Where / Doing / Fleet lines and a dated Recent list. Below Fleet: a Cargo heading
with fuel, supplies, crew, marines and cargo matching Mac A's own cargo screen (`Updated just now.`),
then a Ships heading with Mac A's ships. Covers **70**, **INV1**, **NET9**. If it fails, note the
clock time.

**2.4 Mac B: Teleport to Partner.**
Pass: Mac B lands beside Mac A; the partner line reads `beside you` and the arrow is gone. Covers
**NET5**, **67** (second part). If it fails, note the clock time.

**2.5 Fast-forward keys.** Both leave vanilla's "speed up time is a toggle" unticked (the default).
Unpause. Mac B holds Shift, then lets go; then Mac A does.
Pass: time runs fast on both screens only while Shift is held. Then Mac B ticks the toggle setting
and taps Shift once: fast stays on for both; Mac A holds and lets go: on, then off, for both. Mac B
unticks it again. Then Mac B holds Shift and presses Cmd+Tab to another app while still holding:
fast stops on both within a frame or two. Covers **WS3**, **WS4**, **WS5**. If it fails, note the
clock time.

**2.6 Mac A flies into a jump point to hyperspace. While the jump plays, Mac B presses Teleport to
Partner.** (Let a day pass after 2.4 first, during 2.5.)
Pass: refused with `in the middle of a jump`, nothing moves. Once Mac A is in hyperspace: Mac B's
feed reads `Coop: <name> left Corvus.`, the partner line reads `hyperspace, 0.4 ly ...`, and the
arrow points the hyperspace way with `<name> · <place> N ly`. Covers **55** (first half), **71**
(first part), **67** (third part), **68** (second part). If it fails, note the clock time.

**2.7 Mac B presses Teleport to Partner again** (when its button is ready).
Pass: it works; Mac B arrives beside Mac A in hyperspace. Covers **55** (second half). If it fails,
note the clock time.

**2.8 Both fly through hyperspace for a minute, apart, then 2 or more ly apart.**
Pass: each Coop Partner entry shows the partner's fuel falling. Then **Mac A presses Teleport to
Partner**: Mac A appears beside Mac B at once and stays put; Mac B sees Mac A arrive within a second.
Covers **INV6**, **53**. If it fails, note the clock time.
If a hyperspace storm, pulsar or slipstream is near, Mac B uses Sensor Burst by it: Mac A's
topography bar rises by the same amount within seconds. Covers **K3** (extra).

**2.9 Mac A jumps back into Corvus. A day later, Mac B (still in hyperspace) presses Teleport to
Partner.**
Pass: a jump animation; Mac B arrives beside Mac A (behind it if moving); Mac A sees
`Your partner is jumping to you`, and Mac A's feed reads `Coop: <name> arrived in Corvus.` (Log on
Mac B: `Coop teleport: guest fleet to Corvus`.) Covers **52**, **71** (second part). If it fails,
note the clock time.

## Break 1 (5 min)

Stand up. Both fly toward Jangala on the way back (that passes the day the teleport button needs).

## Block 3. Stations and trading (35 min)

At Jangala (or the nearest market), then Corvus's abandoned station.

**3.1 Mac A docks at Jangala. Mac B stays on the map, not docked.**
Pass on Mac B: once, `<host> is talking to <person> at <market>. Press L to listen in.`, and the
feed `<name> is docked at <market>. Time is paused, but your own screens still work, and Teleport to
Partner docks you there too.` Covers **LI1**. If it fails, note the clock time.

**3.2 Mac B (not docked) opens the map, cargo, fleet, refit and character screens in turn, then
clicks on the campaign map.** Then presses L on the map once with the feed line showing, but inside
its own cargo screen.
Pass: every screen opens and works; the click does not move the fleet; L inside the cargo screen
opens nothing. Covers **78**, **LI11** (second part). If it fails, note the clock time.

**3.3 Mac B presses L on the map.**
Pass: a copy of Mac A's conversation opens: the blue `Listening in: ...` line, Mac A's text in its
colours, the portrait or planet, Mac A's options (disabled ones grey) and **Stop listening**. Mac A
sees `<guest> is listening in.` Covers **LI2**. If it fails, note the clock time.

**3.4 Mac A reads on and picks an option. Mac B clicks an option in the copy.**
Pass: new text shows in the copy almost at once, no flicker; the picked option flashes, then the
new options show. Mac B's click shows `You suggested: <option>. Only <host> can choose.`; Mac A's
matching button flashes with `<guest> suggests: <option>`; nothing is picked for Mac A. Covers
**LI3**, **NET8**, **LI4**. If it fails, note the clock time.

**3.5 Mac B presses Stop listening, then L again.**
Pass: the copy closes at once; Mac A sees `<guest> stopped listening.`; L opens it again. Covers
**LI5**. If it fails, note the clock time.

**3.6 Mac A opens Trade from the dialog, buys 100 supplies, and comes back.**
Pass on Mac B: the copy's options grey with `<host> is trading.`, a HUD line says the conversation
goes on when they are back, and the options light again on return. Covers **LI7**. If it fails,
note the clock time.

**3.7 Mac A leaves the dialog (undocks). Within 10 s, Mac B opens Intel, Coop, Partner.**
Pass: the copy shows `<host>'s conversation has ended.` and closes by itself after about 2.5 s.
The Partner entry shows supplies 100 higher than in step 2.3, updated a few seconds ago. Covers
**LI6**, **INV2**. If it fails, note the clock time.

**3.8 The other way round, short:** Mac B docks at Jangala, Mac A listens with L, follows one
option, suggests one, then presses Stop listening.
Pass: the same lines with the names swapped. Covers **LI13**. If it fails, note the clock time.

**3.9 Mac B stays docked. Mac A, in the same system and with the teleport ready, presses Teleport to
Partner.**
Pass: Mac B's feed `Your partner is joining you at the station.`; Mac A lands beside the station and
its dialog opens on its own; both read the dialog. Covers **72** (host-joins-guest case; the guest
case is the same code). If it fails, note the clock time.

**3.10 Both docked. Mac A opens Trade; then Mac B presses its Trade option.** Mac A buys something,
sells something, then leaves Trade.
Pass: Mac B's trade options grey with `<host> is using the shop here...`; when Mac A leaves, Mac B
reads `<host> has left the shop. It is yours now.`, and the stock no longer has what Mac A bought.
Both wallets are identical after each trade. Covers **74**, **2**. If it fails, note the clock time.

**3.11 Mac B trades (buys and sells), Mac A waits, then Mac B steps out of Trade.**
Pass: Mac A's options grey and come back when Mac B steps away; neither wallet nor stock moves
twice; wallets identical. Covers **75**, **2**. If it fails, note the clock time.

**3.12 Both count "three, two, one" aloud and open Trade on the same moment.**
Pass: one gets the shop; the other goes back to the dock dialog (not out of it) with
`... is using the shop at <name>`. Covers **76**. If it fails, note the clock time.

**3.13 One player in Trade; the other presses `R` (refit), then `R` again.**
Pass: the refit screen closes back to the dock dialog with the same line; the second press goes to
the intel tab instead. Covers **77**. If it fails, note the clock time.

**3.14 Refits and designs, both still docked.** Mac A turns **Fight Alongside** off on Mac B's bar
first (Mac B does that). Mac A refits one ship (change a weapon) and saves it as a design on the
refit screen. Mac B opens its refit screen on a ship of the same hull.
Pass: the design is in Mac B's list with the same name and fit; refitting Mac B's ship from it gives
that fit. Then Mac B removes the design: it is gone from Mac A's list. Covers **F3**, **F4**. If it
fails, note the clock time.

**3.15 Mac B: Partner Exchange, View `<host>`'s ships; then View `<host>`'s cargo, click a few items,
Close.**
Pass: `Your fleet` and `<Host>'s fleet` side by side; hovering the ship Mac A refitted shows its real
weapons and hullmods, officer and CR. The cargo screen is titled `<Host>'s cargo (look only)`, no
logistics strip; Close and Back return to the exchange options; the feed says `Nothing was taken:
...`; Mac A's cargo is unchanged. Covers **INV3**, **INV4**. If it fails, note the clock time.

**3.16 Mac A does 2.3 and 3.15 the other way round** (looks at Mac B's entry, ships and cargo).
Pass: the same with the names swapped. Covers **INV5**. If it fails, note the clock time.

**3.17 Mac B: Partner Exchange, Send cargo, 100 supplies; then Give ships, one refitted ship with
an officer.**
Pass: both arrive on Mac A with a feed line on each side. The ship has the same weapons, hullmods,
D-mods and hull damage; Mac B's officer is unassigned on Mac B, not gone. Covers **NET3**, **16**.
If it fails, note the clock time.

**3.18 Faction screens.** Mac B renames the faction and changes the flag (faction screen); Mac A
changes the doctrine's aggression. Mac B marks one ship as a priority and turns weapon auto-enable
off on the Doctrine and Blueprints screen.
Pass: Mac A's faction screen shows Mac B's name and flag; Mac B's doctrine shows Mac A's aggression;
feed lines on the side that changed. Mac A's Doctrine and Blueprints screen shows the priority and
the auto-enable after reopening it. Covers **K5**, **F2**. If it fails, note the clock time.

**3.19 Mac A turns off "Two players at one station" on Coop Options. Mac B docks at Jangala; Mac A
presses Teleport to Partner.** Then Mac A turns the switch back on.
Pass: refused with `Your partner is in a dialog or menu`; nothing moves; the button is ready at once;
Mac A's own screens still open. Covers **80**, **54** (market half). If it fails, note the clock time.

**3.20 The abandoned station** (Corvus, the "Abandoned Station"; it stores a Hermes from the start).
Mac A stays away. **Mac B docks there and puts 10 supplies into storage**, then undocks.
Pass: storage opens with no `market sync gate timed out`. On Mac A,
`grep "MARKET_TXN" "$LOG" | tail -5` shows one applied storage line with `qty=-10` and no
`MARKET_TXN dropped`. Covers **AS1**. If it fails, note the clock time.

**3.21 Mac A docks there and opens storage, takes 5 supplies, undocks.** Then Mac B docks, takes the
last 5, undocks. Then Mac A docks again.
Pass: Mac A first sees exactly 10 supplies (and the Hermes); Mac B sees exactly 5; Mac A finally sees
none; no doubled transaction. Covers **AS2**, **AS3**. If it fails, note the clock time.

**3.22 Mac A saves (F5).** This is the save Block 7 calls "save 1". Note its game date.

## Block 4. Missions and bounties (15 min)

**4.1 Mac A docks at Jangala and takes a mission at the bar or from a contact (a delivery is best).
Mac B listens in with L the whole time.**
Pass: Mac B's copy follows the bar visit and the mission talk. Within about 3 s of accepting, Mac B's
intel shows it under Missions with the same title, bullets, days left and reward, marked
`Your partner's mission`. (Log on Mac A: `Coop sent MISSION_SET missions=N`.) Covers **M1**,
**NET10**, **LI8** (bar and mission talk). If it fails, note the clock time.

**4.2 Mac B takes a mission (bar or contact).**
Pass: the same on Mac A, marked as the partner's. Covers **M2**. If it fails, note the clock time.

**4.3 (extra) Both take the same job from the same contact, one after the other.**
Pass: the second gets the handed-back feed line and its copy turns over; the first keeps it;
nobody loses standing. Covers **M10**.

**4.4 Keep these in mind for the rest of the session.** Tick them on the sheet if they come up:

| ID | When it comes up | Pass |
| --- | --- | --- |
| M3 | Mac A finishes the 4.1 delivery | Mac B's entry reads `Completed by your partner` with one notice, then fades; the reward lands once in the shared wallet |
| M4 | A system bounty on pirates (Intel, Bounties); Mac B kills two pirate ships there, Mac A elsewhere | both wallets rise once; Mac A log `credited the partner's battle ... paid=` above 0 |
| M6 | Mac A has a contact bounty; Mac B kills the target | completed on both, paid once, never failed |
| M8 | A target of Mac A's mission in Mac B's system, of a faction Mac B is not hostile to | hostile on Mac B's map; attacking costs the same standing as Mac A's attack would |
| 26, 27, 28 | Mac B's own mission spawns a target fleet | it stays on Mac B's map (log `Coop guest quest fleet kept`); Mac A sees it near the same place, tooltip `the partner's quest`, clicking it starts no battle; when Mac B kills it, the quest pays Mac B and Mac A's copy goes within a second |
| 44, 45b, 46 | Mac A has a Personal Bounty in Intel | Mac B's intel shows `Personal Bounty - <name>` within 2 s; the target is hostile on Mac B's map; when Mac B kills it, both wallets rise once and both read `Bounty Completed` |
| K1 | Mac A learns a new ability | Mac B feed `Co-op: you learned <ability> from your partner`; it is on Mac B's bar and works |
| K2 | Mac B enters a system Mac A never visited and finds a derelict probe | Mac A's map shows the system explored and the probe found, no "Unknown"; Mac A's XP bar does not move |
| K6 | Mac A develops a contact | Mac B has the same person as a contact there, same portrait, also after Block 7's reload |
| GS1 | Mac A beats a salvage site's guardians and leaves without salvaging; Mac B opens it | straight to salvage, no guardians (Mac B log `Coop applied SITE_STATE`) |
| GS5 | Mac A is hailed by a ship in distress; Mac B flies to it, opens comms, sells it fuel | Mac B gets the same distress talk; Mac A's copy stops asking for fuel and heads home |
| GS7 | Mac B opens comms with a scavenger fleet | offers to buy salvage and, if the bar is not full, sell topography data |
| HB1 | A pirate or Pather base appears in a system you visit | same spot, same planet, same name on both maps |
| SD3 | You visit a hyperspace storm pocket or a quest system together | `grep "left alone: kn" "$LOG"` on Mac B finds nothing |

## Break 2: the 20-minute log check (5 min)

You have now played well over 20 minutes with a design saved, systems entered and missions taken.

**B2.1 Both:**

```sh
grep "Coop state check" "$LOG" | tail -20
```

Pass: no `still differing` and no `left alone` line; any `differ from the host this time` is
followed within a minute by quiet or by `back in step`; no on-screen state-check warning appeared.
Covers **84**, **SD1**. If it fails, note the clock time and keep the output.

## Block 5. Battles (30 min)

Find small pirate or hostile fleets near Corvus. Check that Fight Alongside is back **on** on both
bars before 5.3.

**5.1 Mac B attacks a small fleet on its own, with Mac A far across the system.** Before answering
the prompt, Mac A looks at the partner line.
Pass: the partner line turns orange, `fighting <enemy> (5/6 vs 3/8)`, and the arrow turns orange.
Mac A gets "join this battle" listing Mac B's deployed ships (not Mac B's own ship or flagship),
then its reserves; both clocks are stopped. Covers **69**, **34**. If it fails, note the clock time.

**5.2 Mac A picks a ship on the field, then Fly it from here (battle view), and flies for a
minute: W, A, S, D, the mouse and both buttons; then holds W for 20 s; then Esc.**
Pass: within a second the battle shows with real sprites centred on the ship; the top line reads
`Flying: <ship>` and about `20/s`, with a steady `N ms behind` of about 70 to 150 (never over 400);
the ship moves within about 0.2 s; turrets follow the mouse and fire; Mac B sees the cyan aim ring;
holding W, ship and background move at an even speed with no surge or stop-and-jump; Esc returns
to the prompt and the ship stops. Mac B sees `<host> now flies <ship>`. Covers **59**, **60**,
**64**, **66**, **NET7**. If it fails, note the clock time.

**5.3 (extra) Mac A picks a reserve from the list.**
Pass: it enters from the player edge and Mac A flies it; a reserve over the limit is greyed with the
reason. Covers **36**.

**5.4 Mac B refits a ship (change one weapon) and waits 10 s. Then Mac A attacks a small fleet with
Mac B close by. Mac B joins and picks Fly it from here (battle view), flies for a minute.** Mac A
looks at Mac B's refitted ship on the field.
Pass: a joint-battle banner shows once; the ship answers Mac B's keys at once with a steady
`ms behind`; Mac A sees Mac B's ship move smoothly; Mac B's refitted ship has Mac B's new fit, not
the stock one. Covers **4**, **NET6**, **17**. If it fails, note the clock time.

**5.5 In the same battle, Mac B closes the battle view (or Cmd+Tab to another app) for 20 s, then
comes back.**
Pass: no pause and no "lost connection" line on Mac A; Mac B's ship sits still while away. Covers
**OC6**. If it fails, note the clock time.

**5.6 Mac B attacks a fleet alone. Mac A presses Teleport to Partner, then picks "Not this battle"
on the prompt.** Let the battle end, then Mac B attacks a second fleet.
Pass: the teleport is refused with `is in a battle` and the button is ready at once. After "Not this
battle", no prompt for the rest of that battle; Mac A's ships are not tagged and no banner shows on
Mac B; both clocks run again after it; the second battle brings one new prompt. Covers **54** (battle
half), **39**, **7**. If it fails, note the clock time.

**5.7 Mac B attacks a small fleet; during the battle Mac B presses Cmd+M (minimize) for two minutes,
then comes back and finishes.**
Pass: Mac A's map stays paused throughout with no "connection lost"; `grep "no BATTLE_STATUS" "$LOG"`
on Mac A finds nothing new; the result comes through as usual. Covers **OC1**. If it fails, note the
clock time.

**5.8 Mac B listens in (L) while Mac A hails a fleet and attacks from the encounter.**
Pass: the copy follows the encounter; it closes with `<host> went into battle.` Covers **LI8**
(encounter), **LI9**. If it fails, note the clock time.

**5.9 Simulator.** Mac A opens the refit screen and starts a Simulator battle, stays 60 s, pauses
there for 30 s of it, then leaves the Simulator and the refit screen. Then Mac B does the same.
Pass: the other player stays `session active`, gets one feed line that the partner is in a Simulator
battle and no reconnect countdown; after leaving, both maps run, wallets equal, no join prompt and no
battle result or losses. (Log on the Simulator side: `Coop is in a Simulator battle during the
session; keeping the link alive`.) Covers **SIM1**, **SIM2**, **SIM3**, **SIM4**. If it fails, note
the clock time. If the link drops here, let it reconnect and go on; this is the bug #99 was about.

## Block 6. Option switches (10 min)

Everything here is switched back on before you move on.

**6.1 Mac A: Coop Options, Shared experience off.** Win one small fight. Then Archon mode off, look,
and Archon mode on again; Shared experience on again.
Pass: with experience off only experience stops mirroring and every other rule stays shared; with
Archon mode off every row says `waits for Archon mode`. Covers **13** (second half). If it fails,
note the clock time.

**6.2 Mac A: switch each of the four Partner rows off on Coop Options, one at a time, then on.**
Pass: each switch removes its helper (partner line, arrow, intel entry, arrival notices) within half
a second on that game and nothing else changes. Covers **71** (switches). If it fails, note the clock
time.

**6.3 Mac A: See your partner's cargo and ships off, then on.**
Pass: the Cargo and Ships sections and both View options go on both games within a few seconds,
and come back within about 5 s. Covers **INV7**. If it fails, note the clock time.

**6.4 Mac B listens in (Mac A docks). Mac A undocks, opens Coop Options, Listen in on partner
conversations off, docks again, then on, docks again.** (Mac A cannot reach Coop Options from inside
a dialog, so the copy closes first as in LI6.)
Pass: while off there is no feed line and L does nothing; once on, the next dock gets its feed line.
Covers **LI12** (the switch-off-mid-copy line is not seen this way; note that on the sheet). If it
fails, note the clock time.

**6.5 Mac B: Character screen, respec.**
Pass: `grep "Coop free respec" "$LOG"` shows `gave back the story point`, and story points are the
same as before. Covers **15**. If it fails, note the clock time.

**6.6 Mac A: Shared missions and bounties off.** Mac B saves (F5), quits to the main menu, loads that
save and reconnects (Ready, Start session). Then Mac A turns it back on.
Pass: the partner's mission entries go within about 3 s; the reload is clean with none left. Covers
**M12**. If it fails, note the clock time.

## Block 7. Saving and loading (15 min)

**7.1 Mac A saves (F5) with Mac B connected ("save 2"). Both quit to the main menu. Mac A loads its
newest co-op save, then Mac B loads its newest; connect.**
Pass: no pairing message on either screen; the same date and wallets on both; no second treasury
merge (wallets are not added together again). (Logs: `Coop save pairing MATCHED` on Mac A.) Covers
**NET11**, **81**, **3**. If it fails, note the clock time.

**7.2 Both quit to the main menu. Mac A loads save 2. Mac B loads save 1 (from step 3.22, before the
battles); connect.**
Pass: after the lobby closes Mac B reads `your save is older than the host's` with both dates and the
name of its matching save; Mac A reads `<guest> loaded an older save than yours`; the session still
starts. Within 15 s Mac B's experience catches up to Mac A's (log `caught up by`). Covers **82**,
**3b**. If it fails, note the clock time.

**7.3 (extra) Both quit. Mac A loads save 1, Mac B loads its newest; connect.**
Pass: Mac A reads `you loaded an older save than <guest>`, Mac B `the host loaded an older save than
yours`, each naming the later save. Covers **83**.

**7.4 Both quit. Both load save 2 (Mac A first); connect.** Look at the step-4.4 items that need a
reload: K6 (contact still there), 29 (Mac B's quest fleet still there), 51 (Mac B's bounty entry back
after Mac A's next update).

## Break 3: a safe point (5 min)

**Mac A saves (F5).** Everything after this can end the session. If a step leaves things broken,
both load this save, Mac A first, and carry on with the next step.

## Block 8. Link drops (20 min)

Wi-Fi off and on from the menu bar of the Mac named. Leave the game running.

**8.1 On the map, Mac B's Wi-Fi off for 30 s, then on.** Right after the resume Mac B opens Intel,
Coop, Partner.
Pass: after about 15 s both show a reconnect countdown and the map holds paused; with Wi-Fi back it
carries on by itself: fleets in place, wallets equal, nothing bought or given twice. The cargo view
is back within about 5 s of the resume. Covers **NET12**, **INV8**. If it fails, note the clock time.

**8.2 The same with Mac A's Wi-Fi, while Mac B listens in on Mac A's dock dialog.**
Pass: Mac B's copy closes with `Lost the link to <host>.`; the session resumes as in 8.1; Mac A's next
dock gives Mac B a fresh feed line. Covers **NET13**, **LI10**. If it fails, note the clock time.

**8.3 Mac A attacks a fleet; Mac B joins and flies a ship from the battle view. Mac B's Wi-Fi off.**
Mac A unpauses when told. Then, within the reconnect wait, Mac B's Wi-Fi on.
Pass: within about 6 s Mac A's battle pauses once with `<name> lost connection while flying a ship.
Battle paused.`; after unpausing, Mac B's ship sits still (never flown by the AI). When Mac B's Wi-Fi
is back, Mac A sees `<name> is back in contact.` and Mac B can fly again. Covers **OC4**, **OC5**.
If it fails, note the clock time.

**8.4 Mac A fights a battle on its own for more than two minutes (Mac B does not join). During it,
Mac B's Wi-Fi off for 20 s, then on.**
Pass: the session resumes within seconds while combat goes on, with no window expiry; anything held
back applies once when Mac A is back on the map. Covers **CR-B1**. If it fails, note the clock time.

**8.5 The same the other way: Mac B fights for more than two minutes, Mac A's Wi-Fi off for 20 s.**
Pass: the same in reverse; the reconnect text names the last known battle or says the cause is
unknown. Covers **CR-B2**. If it fails, note the clock time.

**8.6 Mac B's Wi-Fi off; on the countdown press End session now; Wi-Fi on.** Before reconnecting,
Mac A holds Shift on the map, then lets go. Then Mac B reconnects through the lobby (Ready, Start
session).
Pass: the session ends on both; Shift on Mac A runs time only while held; Mac B gets back into the
same world. Covers **NET14**, **WS6** (Mac A side). If it fails, note the clock time.

**8.7 On the map, close Mac B's lid for 30 s, then open it.**
Pass: either a countdown and a resume as in 8.1, or the session ends once and Mac B reconnects;
nothing doubled. Write down which one happened. Covers **NET15**. If it fails, note the clock time.

## Block 9. Crashes and freezes (15 min, last)

Each step may need a reload of the Break 3 save afterwards. To find Mac B's game process once, in its
Terminal:

```sh
P="$(pgrep -f com.fs.starfarer | head -1)"
echo "$P"
```

`echo` must print one number; if it prints nothing, skip 9.1.

**9.1 Freeze Mac B's game for 20 s, then let it run.**

```sh
kill -STOP "$P"; sleep 20; kill -CONT "$P"
```

Pass: both show the countdown, then the session resumes with `connection restored - session
resumed`; fleets in place, wallets equal. Covers **CR6**. If it fails, note the clock time.
(extra) The same with `sleep 90`: the window runs out, both get the `was not resumed` dialog once,
and Mac B reconnects through the lobby without a restart. Covers **CR7**.

**9.2 Mac B: Force Quit the game on the map (Cmd+Option+Esc, Starsector, Force Quit).** Restart it,
load the newest save, connect.
Pass: Mac A's hold dialog appears within about 15 s and the map pauses; when Mac B is back the dialog
closes itself, the lobby comes up, and play goes on with wallets equal and nothing doubled. Covers
**CR1**. If it fails, note the clock time.

**9.3 Mac B attacks a small fleet, then quits its game outright with Cmd+Q.** Restart, rejoin.
Pass: about 30 s later Mac A's map is free again (`grep "no BATTLE_STATUS" "$LOG"` on Mac A shows
`(link down)`); after the rejoin that battle's fleets are back. Covers **OC2**, **CR3**. If it fails,
note the clock time.

**9.4 Mac A: Force Quit the game on the map.** Restart it and load the newest save.
Pass: Mac B shows `Connection to ... lost. Reconnecting` and joins the new lobby without a restart.
Write down every dialog and feed line, and whether Mac B was told to load its save. Covers **CR2**.
If it fails, note the clock time.

**9.5 (extra) Mac B has a market screen open; Mac A force quits.**
Pass: Mac B can close the screen, the reconnect dialog shows after, nothing bought twice or lost.
Covers **CR5**.

**9.6 Both force quit. Start both, load the newest save on each (Mac A first), connect.**
Pass: no message about saves from different points; wallets and dates equal. Covers **CR8**. If it
fails, note the clock time.

## Block 10. What to send afterwards (both Macs, 5 min)

Quit the game, then on **each** Mac:

```sh
./archon-coop/mac/coop-mac.sh logs
```

Send:

- both zips from the Desktop, saying which is Mac A and which is Mac B;
- the filled-in tick sheet below (a photo is fine), with every failed ID, its clock time and your line;
- the `git log -1 --oneline` line from step 0.1.

To stop recording afterwards: `./archon-coop/mac/coop-mac.sh record off` on each Mac.

A check is ticked in its GitHub issue only when it passed in this session on the build from step 0.1.
A failure gets its own `bug` issue linked from the check's issue (see #52).

## Tick sheet

Start time: ________  Build (`git log -1 --oneline`): ____________________

| Check | Issue | Step | Pass / fail / skip | Time | Note |
| --- | --- | --- | --- | --- | --- |
| T2 | #78 | 0.2, 1.3 | | | |
| NET1 | #79 | 1.3 | | | |
| 42 | #77 | 1.2, 1.5 | | | |
| 43 | #77 | 1.4 | | | |
| 56 | #77 | 1.6 | | | |
| NET2 | #79 | 1.7 | | | |
| 13 | #72 | 1.8, 6.1 | | | |
| NET4 | #79 | 2.1 | | | |
| 9 | #74 | 2.1 | | | |
| 67 | #67 | 2.2, 2.4, 2.6 | | | |
| 68 | #67 | 2.2, 2.6 | | | |
| 70 | #67 | 2.3 | | | |
| INV1 | #56 | 2.3 | | | |
| NET9 | #79 | 2.3 | | | |
| NET5 | #79 | 2.4 | | | |
| WS3 | #54 | 2.5 | | | |
| WS4 | #54 | 2.5 | | | |
| WS5 | #54 | 2.5 | | | |
| 55 | #68 | 2.6, 2.7 | | | |
| 71 | #67 | 2.6, 2.9, 6.2 | | | |
| INV6 | #56 | 2.8 | | | |
| 53 | #68 | 2.8 | | | |
| 52 | #68 | 2.9 | | | |
| LI1 | #61 | 3.1 | | | |
| 78 | #66 | 3.2 | | | |
| LI11 | #61 | 3.2 | | | |
| LI2 | #61 | 3.3 | | | |
| LI3 | #61 | 3.4 | | | |
| NET8 | #79 | 3.4 | | | |
| LI4 | #61 | 3.4 | | | |
| LI5 | #61 | 3.5 | | | |
| LI7 | #61 | 3.6 | | | |
| LI6 | #61 | 3.7 | | | |
| INV2 | #56 | 3.7 | | | |
| LI13 | #61 | 3.8 | | | |
| 72 | #66 | 3.9 | | | |
| 74 | #66 | 3.10 | | | |
| 2 | #72 | 3.10, 3.11 | | | |
| 75 | #66 | 3.11 | | | |
| 76 | #66 | 3.12 | | | |
| 77 | #66 | 3.13 | | | |
| F3 | #63 | 3.14 | | | |
| F4 | #63 | 3.14 | | | |
| INV3 | #56 | 3.15 | | | |
| INV4 | #56 | 3.15 | | | |
| INV5 | #56 | 3.16 | | | |
| NET3 | #79 | 3.17 | | | |
| 16 | #73 | 3.17 | | | |
| K5 | #62 | 3.18 | | | |
| F2 | #63 | 3.18 | | | |
| 80 | #66 | 3.19 | | | |
| 54 | #68 | 3.19, 5.6 | | | |
| AS1 | #129 | 3.20 | | | |
| AS2 | #129 | 3.21 | | | |
| AS3 | #129 | 3.21 | | | |
| M1 | #60 | 4.1 | | | |
| NET10 | #79 | 4.1 | | | |
| LI8 | #61 | 4.1, 5.8 | | | |
| M2 | #60 | 4.2 | | | |
| M10 | #60 | 4.3 (extra) | | | |
| 84 | #64 | B2.1 | | | |
| SD1 | #64 | B2.1 | | | |
| 69 | #67 | 5.1 | | | |
| 34 | #69 | 5.1 | | | |
| 59 | #70 | 5.2 | | | |
| 60 | #70 | 5.2 | | | |
| 64 | #70 | 5.2 | | | |
| 66 | #70 | 5.2 | | | |
| NET7 | #79 | 5.2 | | | |
| 36 | #69 | 5.3 (extra) | | | |
| 4 | #73 | 5.4 | | | |
| NET6 | #79 | 5.4 | | | |
| 17 | #73 | 5.4 | | | |
| OC6 | #55 | 5.5 | | | |
| 39 | #69 | 5.6 | | | |
| 7 | #73 | 5.6 | | | |
| OC1 | #55 | 5.7 | | | |
| LI9 | #61 | 5.8 | | | |
| SIM1 | #130 | 5.9 | | | |
| SIM2 | #130 | 5.9 | | | |
| SIM3 | #130 | 5.9 | | | |
| SIM4 | #130 | 5.9 | | | |
| INV7 | #56 | 6.3 | | | |
| LI12 | #61 | 6.4 | | | |
| 15 | #72 | 6.5 | | | |
| M12 | #60 | 6.6 | | | |
| NET11 | #79 | 7.1 | | | |
| 81 | #64 | 7.1 | | | |
| 3 | #72 | 7.1 | | | |
| 82 | #64 | 7.2 | | | |
| 3b | #72 | 7.2 | | | |
| 83 | #64 | 7.3 (extra) | | | |
| NET12 | #79 | 8.1 | | | |
| INV8 | #56 | 8.1 | | | |
| NET13 | #79 | 8.2 | | | |
| LI10 | #61 | 8.2 | | | |
| OC4 | #55 | 8.3 | | | |
| OC5 | #55 | 8.3 | | | |
| CR-B1 | #130 | 8.4 | | | |
| CR-B2 | #130 | 8.5 | | | |
| NET14 | #79 | 8.6 | | | |
| WS6 | #54 | 8.6 | | | |
| NET15 | #79 | 8.7 | | | |
| CR6 | #117 | 9.1 | | | |
| CR7 | #117 | 9.1 (extra) | | | |
| CR1 | #117 | 9.2 | | | |
| OC2 | #55 | 9.3 | | | |
| CR3 | #117 | 9.3 | | | |
| CR2 | #117 | 9.4 | | | |
| CR5 | #117 | 9.5 (extra) | | | |
| CR8 | #117 | 9.6 | | | |
| If they come up (4.4): M3, M4, M6, M8 | #60 | | | | |
| 26, 27, 28, 29 | #76 | | | | |
| 44, 45b, 46, 51 | #76 | | | | |
| K1, K2, K3, K6 | #62 | | | | |
| GS1, GS5, GS7 | #96 | | | | |
| HB1 | #100 | | | | |
| SD3 | #64 | | | | |

**What this session leaves out, and why:** colonies and month-end checks (CM1-CM3, F5-F9, WS9-WS12,
F6-F8, support fleets HB/SF) need a grown campaign; Nexerelin checks (#58, #75, NX13, M11) need a
Nexerelin campaign; joint command (8, 10-12, 25, 41, 58) is experimental and off by default; the
one-Mac and test-runner checks (1a, 9a, 62, 63, VC1-VC3, T1, T3, 45a, FT1-FT8, RUN3, LOG2, BLD1-BLD4,
OC3, WS13, LI14) belong to `TEST_GUIDE_ONE_MAC.md`; 65 needs a Windows guest over the internet;
AS4-AS7 need disposable save copies or a diagnostic; WS1-WS2 need a Remnant system; 3a needs a guest
save from before the first merge.

## Appendix: checks for branches not yet on main

Run these once the branch merges and its PR's checks land in `starsector-coop/docs/ARCHON_TRACK.md`.
They come from each pushed branch's `ARCHON_TRACK.md` diff on 2026-11-29; read the merged file for the
exact pass text. Some IDs collide between branches (IN1 to IN8 in #138 and #140, NX14, NX16 and NX17
in #82 and #83, CR-B in #112 against main's CR-B1 and CR-B2, INV4 reworded by #84); the merge should
renumber them. Where they would fit in this session:

| Branch (issue) | Checks | What they cover | Fits in block |
| --- | --- | --- | --- |
| `claude/issue-138-148-no-terminal-install-and-join` | IN1-IN9 | the double-click installer, host or join without Terminal | 0 (replaces setup) |
| `claude/issue-139-guest-join-jerk` | LAG1-LAG4 | guest join hitches with record mode on and off | 1, Break 2 |
| `claude/issue-147-options-config-file` | CFG1-CFG4 | the options file in `saves/common` | 0, 6 |
| `claude/issue-141-follow-partner-jumps` | 9b-9g | Follow Partner through jump points and gates | 2 |
| `claude/issue-142-145-146-partner-menu-pause` | PM1-PM9 | the partner's game keeps running while one player is in a menu | 2, 3 |
| `claude/issue-143-send-cargo-free-space` | SCR1-SCR7 | free cargo space beside Send cargo, over-capacity warning | 3 |
| `claude/issue-84-partner-cargo-requests` | INV4 (new text), INV9-INV16 | asking the partner for cargo; storage and idle officers in the view | 3 |
| `claude/issue-86-comm-directory-claim` | CD1-CD3 | one player at a time at the comm directory | 3 |
| `claude/issue-85-wallet-change-reasons` | 3c-3f | the shared wallet's list of causes | 3, 4 |
| `claude/issue-140-share-all-intel` | IN1-IN8 | every intel entry shared, not only missions | 4 |
| `claude/issue-93-guest-distress-calls` | DC1-DC4 | distress calls for the guest | 4 |
| `claude/issue-94-guest-destroyed-stations` | ST1-ST4 | stations the guest destroys stay destroyed | 5 |
| `claude/issue-95-guest-base-kills` | HB5-HB6 | pirate and Pather bases the guest destroys | 5 |
| `claude/issue-87-networking-leftovers` | N87-1 to N87-5 | state streams held during battles, orbit snapshots, wrecks | 2, 5 |
| `claude/issue-116-partner-screens-on-link-drop` | CR-M1 to CR-M6 | open screens close cleanly when the link drops | 8, 9 |
| `claude/issue-120-dropped-credit-grants` | CR-W1, CR-W2 | wallets right after a reconnect gives up | 8 |
| `claude/issue-112-after-crash-guidance` | CR-A to CR-E | what each player is told after a host crash | 9 |
| `claude/issue-114-guest-crash-fleet-gains` | GR1-GR5 | restoring the guest's fleet after a guest crash | 9 |
| `claude/issue-115-coop-safety-save` | CR-S0 to CR-S5 | the timed co-op safety save | 7, 9 |
| `claude/issue-82-guest-nex-task-groups` | NX14, NX16-NX18 | guest Nexerelin task groups | Nexerelin campaign |
| `claude/issue-83-nexerelin-gaps` | NX16, NX17 | Nexerelin stipend once, matching Nexerelin config | Nexerelin campaign |
