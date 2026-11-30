# Bridge automation plan: every hand check, classified

Tracker #101 ("the test bridge runs every check that is done by hand today"). Research only: no code
changed. Written 2026-11-29 against `main` at `903047d`. Sources: the live-check issues under #52
(#53 to #79, #96, #100, #117, #125, #129, #130, plus VC2a/VC3a from the closed #98), the #59 plan
comments, `coop/debug/*` (the bridge verbs) and `archon-coop/test-bot/coopbot/*` (the runner). The
#59 runner branch (`claude/issue-59-expanded-test-run`) was not pushed when this was written, so the
sequencing below follows the step order planned on #59.

## Summary

262 hand checks, counted one per check ID (NET1 to NET15 count as 15):

| Class | Checks | Meaning |
| --- | --- | --- |
| AUTO-NOW | 75 | Today's verbs, in today's presets (`test`, `campaign`, `full`), plus the runner's log tail, screenshots and bursts, can drive it and check the pass text |
| AUTO-NOW (preset) | 8 | As above, but one verb it needs exists only under `verbs=all` (marked `*`: `fleets`, `entities`, `markets`, `landmarks`, `course`, `viewcheck`, `netfault`). Moving them into a preset is item P0 below |
| NEW-VERB | 100 | Needs one or more new verbs (named per row) |
| HUMAN | 78 | Needs a person, with the reason per row |
| META | 1 | BLD3 ("repeat the earlier hand checks"), covered by the other rows |

So 83 checks (32%) can be automated with what exists, 100 more (38%) with new verbs, and 78 (30%)
stay with a person. Roughly a dozen of the 83 are already runner steps in `coopbot drive` (F1, F3,
2, 44, 62, 63, LI14, 1a, 35, 59, FT1-FT3); the rest need a runner step, not a verb.

Why the 78 stay human:

| Reason | Checks |
| --- | --- |
| A quit, relaunch, save load or new game (the bridge starts only once a campaign is loaded, and nothing in RC9 lets a mod load a save from the title screen) | 33: 3, 3a, 3b, 16b, 18, 29, 51, 81-83, SD2, 40, BLD4, T2, FT4, K6, F7, M12, HB4, SF9, WS13, OC3, NX1-NX3, NX7, CR1-CR5, CR8, AS6 |
| Two machines or a real network link (Wi-Fi, Tailscale, Parsec): the point of the check is the real hardware | 25: NET1-NET15, OC4, OC5, INV8, LI10, NX13, SF11, T3, 6, 65, 66 |
| A custom screen's widgets, or a judgement by eye (the bridge refuses UI-path checks on purpose: a stand-in would test the engine under the screen and pass broken wiring) | 10: INV4, 58, NX8, NX10, NX11, NX14, 21, 31, M11, RUN3 |
| A random or story event with no honest trigger | 6: WS11, WS12, M9, F9, 22, GS5 |
| The real keyboard or OS window focus | 4: WS5, WS6, LI11, 45a |

Several human rows have a one-Mac analogue (marked in the table): the link-drop checks with
`netfault discard`, the force-quit half of the crash checks with the proposed `crash halt`. The
analogue is worth running on every build; the human check is still owed on real hardware.

**Top five verbs to build** (most checks completed per verb, in build order; full list below):

1. `goto`: travel to a system, entity or hyperspace point the way a map click and a jump do (named in 25 rows).
2. `engage`: fight an existing fleet on either game, the guest included, with the test combat script armed (18 rows).
3. `missionseed` kinds: person bounty, contact delivery, commission, quest fleet, and mission completion (10 rows).
4. `seedcolony`: a player colony on a marked test campaign, with conditions and administrators (10 rows).
5. `fastforward`: hold or toggle the shared fast-forward through the same path the Shift key drives (9 rows).

Before any of them, P0 (moving seven existing verbs into presets, about 30 minutes) turns 8 rows
AUTO-NOW and gives the link-drop analogues.

## How the classes were decided

- **Control stays inside the game.** Every verb below is an in-mod bridge verb on 127.0.0.1, behind
  the token and the verb list (`CoopBridgeAccess`). Nothing presses keys, moves the mouse, reads the
  screen or switches windows; checks that need that are HUMAN. The AI (or synthetic input) flies a
  ship only in a test run, behind the `-D` flags.
- **What counts as an assertion.** A bridge read (`archon`, `status`, `screen`, `combat`, `ships`,
  `missions`, `convo`, `factionshare`, `intel`, ...), the runner's live log tail
  (`coopbot/logscan.py`: `mark`, `since`, `wait_for`, with the `mark` verb writing a known line into
  each log), a burst measurement (`coopbot/burst.py`) or a file in the report folder. A screenshot is
  evidence for a person, never a pass by itself; rows whose pass text is partly visual say which part
  is left to the screenshot.
- **Stand-ins.** Bridge writes (wallet, trade, gift, refit, seed, missionseed, and the new verbs
  below) call the engine method the screen ends in, leave a WARN `Coop harness` line, and are marked
  "stand-in" in the report. A check counts as automatable through a stand-in when the pass text is
  about what the co-op layer does with the change, not about the screen that makes it. A check about
  the screen itself (INV4) stays HUMAN.
- **The class is for the whole pass text.** Where one part is AUTO-NOW and another needs a verb or a
  person, the row says so and takes the harder class.
- **Feed lines.** Many pass texts name a line in the campaign feed. The coop session feed is readable
  (`feed`), but the vanilla message feed is not. Rows whose pass rests on such a line need the new
  `messages` verb; rows that also name a log line are AUTO-NOW on the log line.

## What the bridge answers today

| Preset | Verbs |
| --- | --- |
| `test` (`bridge both basic`) | hello, connect, status, screen, harness, archon, ships, feed, lobby, dialog, press, battle, combatscript, cleanup, combat, ability, pause, save, mark, notice, moveaway, screenshot, screenshotget, burst, burstget, missions, convo |
| `campaign` (`bridge both on` adds) | wallet, xp, storypoints, gift, rep, intel, cargo, market, dock, trade, factionshare, blueprint, savedesign, production, missionseed |
| `full` (`bridge both full` adds) | testcampaign, seed, option, refit |
| `all` only (no preset) | fleets, markets, barpool, survey, visibility, ownfleet, colonizable, hirable, landmarks, entities, streams, ghosts, ghostspawn, course, wrecks, wreckspawn, wreckconsume, encounters, encounterspawn, lights, storms, lightspawn, lightgrantfault, lightmessagehold, teleport, clockalign, setcr, give, addship, objective, surveyset, expedition, memory, netfault, streamadd, streamdespawn, viewcheck |
| In a battle (`COMBAT_VERBS`) | hello, combat, combatscript, harness, connect, notice, screenshot, screenshotget, burst, burstget |

Refused by design (`UI_PATH_VERBS`): buy, sell, hire, baraccept, openmarket, closemarket, open,
close. The plan keeps those refusals.

## Per-check table

Verbs marked `*` exist but answer only under `verbs=all` today. "Log tail" is the runner reading
`starsector.log` live. New verbs are defined in the next section.

### #53 Every weapon, hull and wing in the battle view (VC, plus VC2a/VC3a from #98)

3 AUTO-NOW, 1 AUTO-NOW (preset), 1 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #53 | VC1 | AUTO-NOW | launch with `-Dcoop.viewcheck` (coop-mac.sh viewcheck) + runner log tail. `Coop view check (load)` summary present, no `could not run its data sweep` (or `viewcheck run=true`* without a relaunch) |
| #53 | VC2 | AUTO-NOW (preset) | `viewcheck combat=true`*, `battle` (test battle counts as "any kind"), log tail. `Coop view check firing` with a shot count, no `stopped in battle`; `viewcheck.combatRan` true |
| #53 | VC3 | AUTO-NOW | `viewcheck`, log tail, logs step copies `saves/common/coop_viewcheck.json.data`. report-written log line; file present in the report folder |
| #53 | VC2a | NEW-VERB | `simulator`. starts the refit Simulator; then the VC2 log assertions, plus "no firing line before the Simulator starts" |
| #53 | VC3a | AUTO-NOW | shell: `coop-mac.sh logs`, `unzip -l`. zip `host/` holds the view check report |

### #54 Remnants, fast-forward, NPC wars, Pather cells, shared settings

8 NEW-VERB, 5 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #54 | WS1 | NEW-VERB | `goto`; reads `fleets`*. guest jumps into a Remnant system (from `landmarks`*) while the host is 10+ ly off; Remnant fleets listed on both |
| #54 | WS2 | NEW-VERB | `goto`, `fastforward`; `fleets`*. host flies back; no patrol vanishes beside the guest; later both far and patrols gone |
| #54 | WS3 | NEW-VERB | `fastforward hold`. host log request true then false; guest log no key-read error. Real key read stays one human spot check |
| #54 | WS4 | NEW-VERB | `fastforward toggle/hold`. guest tap latches FF on both (`status.clock`/`screen.fastForward`), host hold/release toggles both |
| #54 | WS5 | HUMAN | needs a real window switch (OS focus) |
| #54 | WS6 | HUMAN | ends the session and plays solo with a real Shift key |
| #54 | WS7 | NEW-VERB | `hostilities start`; `intel` on guest; log tail. same Hostilities entry and tag on guest within 5 s; war count and one reconciled change logged |
| #54 | WS8 | NEW-VERB | `hostilities end`; `intel`; `messages`. "Hostilities Ended" on guest with feed line, removed days later. "Connect to a save with wars" half is covered by any run after WS7 |
| #54 | WS9 | NEW-VERB | `seedcolony` (+condition pather_cells); `market`, `intel`. same condition and stability on both; cells in both intel lists; guest log reconciliation |
| #54 | WS10 | NEW-VERB | `seedcolony` (remove condition). guest condition follows within 5 s; stability equal |
| #54 | WS11 | HUMAN | a Pather incident is a random event with no public trigger; forcing it would bypass the path under test |
| #54 | WS12 | HUMAN | needs a live smuggler fleet in flight (random event) |
| #54 | WS13 | HUMAN | edits `settings.json` in one copy and relaunches; refusal is then log-checkable (`COOP-MODS`) |

### #55 Battle silence, fast-forward restore, pilot drop

3 NEW-VERB, 3 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #55 | OC1 | NEW-VERB | `engage` (guest battle); log tail; `status.pause` on host. host map paused throughout, no `no BATTLE_STATUS for`; battle end and losses arrive. Esc-menu variant via `coretab`; the minimise variant stays human |
| #55 | OC2 | NEW-VERB | `engage`, `crash halt`. ~30 s later host log `(link down)` BATTLE_STATUS, host map free (`status.pause`). The reconnect after a relaunch stays human |
| #55 | OC3 | HUMAN | edits `campaignSpeedupMult` in settings and loads another save from the main menu |
| #55 | OC4 | HUMAN | two computers, Wi-Fi off (one-Mac analogue: `netfault discard`* on the guest during `fly`) |
| #55 | OC5 | HUMAN | two computers, Wi-Fi back on (analogue as OC4 with a short fault) |
| #55 | OC6 | NEW-VERB | `pilotinput esc` (closes the battle view); `combat`; log tail. host sees no pause, no "lost connection"; guest ship idle. Window-switch variant stays human |

### #56 See the partner's cargo and ships

5 AUTO-NOW, 2 HUMAN, 1 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #56 | INV1 | AUTO-NOW | `archon.inventory.partner` on guest vs `cargo`/`archon` on host; screenshot. stacks, credits, supplies, fuel equal; icons by screenshot |
| #56 | INV2 | AUTO-NOW | `dock` + `trade quantity=100` on host; `archon.inventory.partner.supplies` on guest. +100 within 10 s, `ageMs` small |
| #56 | INV3 | AUTO-NOW | `ships fleet=partner` on guest vs `ships` on host. weapons, hullmods, officer, CR equal (the hover tooltip itself is by screenshot only) |
| #56 | INV4 | HUMAN | widget behaviour of the look-only cargo screen (title, no logistics strip, Back/Close, clicks take nothing): a UI-path check the bridge refuses by design |
| #56 | INV5 | AUTO-NOW | INV1-INV3 with roles swapped. same assertions, names swapped |
| #56 | INV6 | NEW-VERB | `goto hyperspace`; `archon.inventory.partner.fuel`; log tail. fuel falls on both sides; no INFO `CARGO_VIEW` line |
| #56 | INV7 | AUTO-NOW | `option coop.partnerInventory off/on`; `archon.inventory.ruleOn/viewOn`. views gone within a few s, back within 5 s |
| #56 | INV8 | HUMAN | two computers (one-Mac analogue: `netfault discard`*, view back within 5 s of resume) |

### #58 Nexerelin with two players

9 HUMAN, 3 AUTO-NOW, 2 NEW-VERB, 1 AUTO-NOW (preset)

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #58 | NX1 | HUMAN | new co-op game with Nexerelin's new-game settings screen |
| #58 | NX2 | HUMAN | new-game easy-mode setting; the revert is then log-checkable |
| #58 | NX3 | HUMAN | same faction start on the new-game screen |
| #58 | NX4 | AUTO-NOW | `dock` (faction market) + `press` through the commission option, then resign; `intel`, `archon.relations`, log tail. runs on host, military market opens, resign confirmation, rep loss once. Option texts pinned on the first run |
| #58 | NX5 | AUTO-NOW | `rep` (host) to the needed standing, `dock` + `press` the alliance option; `intel` both. alliance with the same members on both; guest feed and log |
| #58 | NX6 | NEW-VERB | `engage` (guest's first battle); `archon.stats.storyPoints`. milestone once on the guest, shared SP +1 once, not on the host |
| #58 | NX7 | HUMAN | hard mode on one new-game screen |
| #58 | NX8 | HUMAN | Nexerelin agent actions run from its custom intel panel |
| #58 | NX9 | AUTO-NOW (preset) | `dock` + `press` the buy-colony option; `wallet`, `markets`*. credits once, player-governed on both, host log success |
| #58 | NX10 | HUMAN | Nexerelin fleet request is a custom intel-screen panel |
| #58 | NX11 | HUMAN | autonomy and transfer run from colony screens |
| #58 | NX12 | NEW-VERB | `seedcolony`, then `press` the stabilization option; `market` both. stability up on guest then host; credits once |
| #58 | NX13 | HUMAN | two computers |
| #58 | NX14 | HUMAN | custom task-group screen |
| #58 | NX15 | AUTO-NOW | `option coop.nexerelinCompat off`; `press` (option list) on guest. commission options gone on the guest |

### #60 Shared missions and bounties

9 NEW-VERB, 3 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #60 | M1 | NEW-VERB | `missionseed kind=delivery` (host); `missions`, `intel` on guest; log tail. guest shows the mission as the partner's within 3 s; host `MISSION_SET` |
| #60 | M2 | NEW-VERB | `missionseed kind=delivery` (guest); `missions` on host. shown on host as the partner's |
| #60 | M3 | NEW-VERB | `missionseed`, `goto`, `dock`, `missionseed complete`; `wallet`. completed by partner, one notice, reward once |
| #60 | M4 | NEW-VERB | `missionseed add` (host, exists), `dock jump` guest into that system, `engage` (guest fight). host log credit line with the payout; with the shared treasury both wallets rise once, without it only the guest |
| #60 | M5 | NEW-VERB | `missionseed kind=commission`, `engage`. host paid per ship; guest sees commission read-only |
| #60 | M6 | NEW-VERB | `missionseed kind=contactbounty`, `goto`, `engage`. completed on both, paid once, never failed |
| #60 | M7 | NEW-VERB | `missionseed kind=basebounty`, `goto`, `engage`. pays once, `despawned=1` |
| #60 | M8 | NEW-VERB | `missionseed kind=personbounty` (non-hostile faction), `goto`; `fleets`*. target hostile on guest map; attack costs the host-equivalent standing |
| #60 | M9 | HUMAN | needs a campaign at a Galatia Academy or Askonia story step |
| #60 | M10 | NEW-VERB | `contact`, `missionseed kind=delivery` twice. second gets handed-back feed line; no standing lost |
| #60 | M11 | HUMAN | Nexerelin/MagicLib bounty boards (later, per #101) |
| #60 | M12 | HUMAN | save and reload of the guest; the first half (`option coop.sharedMissions off`, `missions` empties in 3 s) is AUTO |

### #61 Listen in on the partner's conversations

1 NEW-VERB, 11 AUTO-NOW, 2 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #61 | LI1 | NEW-VERB | `dock` (host), `convo`, `messages`; log tail. one feed notice on guest, not repeated; log names key L |
| #61 | LI2 | AUTO-NOW | `convo listen=true` (guest); `convo` both; screenshot. copy has the host's text and options (disabled marked), host sees "listening"; colours and portrait by screenshot |
| #61 | LI3 | AUTO-NOW | `press` on host; `convo` on guest. new text and options in the copy, picked option flagged. "No flicker" by burst/screenshot |
| #61 | LI4 | AUTO-NOW | `convo suggest=n` (guest); `convo` host. "you suggested" on guest, host option flashes, host choice not made |
| #61 | LI5 | AUTO-NOW | `convo listen=false`; `convo listen=true` again. copy closed at once, host told, reopens |
| #61 | LI6 | AUTO-NOW | `dialog dismiss` (host); `convo` guest. copy shows ended + Close, closes in about 2.5 s |
| #61 | LI7 | AUTO-NOW | `press "Trade"` (host), `dialog closeCore`; `convo` guest. options greyed with trading notice, back after |
| #61 | LI8 | AUTO-NOW | `dock`+`press` bar; `battle open=true` for a fleet encounter; `convo`. copy follows each. The contact-talk part needs NEW `contact` |
| #61 | LI9 | AUTO-NOW | `battle` (host) while guest listens; `convo`. copy closes with the went-into-battle notice |
| #61 | LI10 | HUMAN | two computers (analogue: `netfault`*) |
| #61 | LI11 | HUMAN | checks that the real L key reaches the game; a bridge cannot press keys |
| #61 | LI12 | AUTO-NOW | `option coop.listenIn off/on` mid-listen; `convo`. copy closes with "switched off"; nothing while off; feed line after re-enable (via `messages`) |
| #61 | LI13 | AUTO-NOW | LI1-LI9 with roles swapped. same assertions |
| #61 | LI14 | AUTO-NOW | `coopbot drive` trade step (`convo`). already a runner check |

### #62 Shared abilities, map, topography, faction look, contacts

2 AUTO-NOW, 4 NEW-VERB, 1 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #62 | K1 | AUTO-NOW | `ability id=fracture_jump grantMissing=true` (host); `archon.knowledge` on guest; log tail. guest has the ability; knowledge sync applied in guest log; feed line via `messages` |
| #62 | K2 | NEW-VERB | `goto` (guest to an unseen system); `entities`* on host. system explored, probe discovered on host, host XP unchanged (`archon.stats.xp`) |
| #62 | K3 | NEW-VERB | `goto hyperspace` + `topography add`; `archon.knowledge.*.topography`. host bar rises by the same amount; Reverse Polarity at 250 |
| #62 | K4 | NEW-VERB | `topography add` (to 1000); `cargo`. only guest gets Topographic Data; bars end equal |
| #62 | K5 | NEW-VERB | `identity` (name, crest, aggression); `archon.knowledge.*.identity/doctrine`. host shows guest's name/flag, guest shows host's aggression |
| #62 | K6 | HUMAN | save, quit and reload of both; the contact half needs NEW `contact` |
| #62 | K7 | AUTO-NOW | `option coop.sharedAbilities off/on`, `ability grantMissing=true`; `archon.knowledge`. not received while off; arrives within seconds after on |

### #63 Shared blueprints, designs, production, administrators

4 AUTO-NOW, 4 NEW-VERB, 2 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #63 | F1 | AUTO-NOW | `blueprint`, `factionshare` (drive shared step). already a runner check |
| #63 | F2 | NEW-VERB | `factionshare writes` (priority hull, weapon auto-enable); `factionshare` on host. host sees both settings |
| #63 | F3 | AUTO-NOW | `savedesign`, `factionshare` (drive). already a runner check (fit match); "refit gives that fit" needs a refit-from-design stand-in later |
| #63 | F4 | AUTO-NOW | `savedesign remove`, `factionshare`. gone on host; recently-removed unchanged (if `factionshare` lists it) |
| #63 | F5 | NEW-VERB | `production` both sides, `fastforward` to month end; `wallet`, log tail. one book; one delivery and one charge on host; guest log host-produces |
| #63 | F6 | NEW-VERB | `seedcolony`, `seedcolony admin=hire`, `fastforward`; `factionshare.admins`. roster and colony agree; salary once |
| #63 | F7 | HUMAN | dismiss then save, quit and reload of both |
| #63 | F8 | NEW-VERB | `seedcolony admin=alpha_core`; `market` on host. AI core admin with the same bonuses |
| #63 | F9 | HUMAN | an engine-dropped construction cannot be provoked without faking the engine |
| #63 | F10 | AUTO-NOW | `option` per sharing rule + F1/F3 verbs (F5 part needs `fastforward`). each rule's change stays local |

### #64 Save pairing and the periodic state check

4 HUMAN, 2 AUTO-NOW, 1 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #64 | 81 | HUMAN | save, quit both, load newest saves |
| #64 | 82 | HUMAN | guest loads an older save |
| #64 | 83 | HUMAN | host loads an older save |
| #64 | 84 | AUTO-NOW | any 20-min session (`coopbot full` is that long); log tail for `Coop state check`. no `still differing`; each `differ` followed within a minute by quiet or repair |
| #64 | SD1 | AUTO-NOW | `ability grantMissing`, `dock jump` (new system), `missionseed add`, `savedesign` over 20 min; log tail. no `left alone`; mismatches repaired |
| #64 | SD2 | HUMAN | quit without saving and load an earlier save |
| #64 | SD3 | NEW-VERB | `encounterspawn`* (temporary system), `goto` both into it; log tail. no `left alone: kn` |

### #65 The host's colony crisis meter on the guest

3 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #65 | CM1 | NEW-VERB | `seedcolony`, `fastforward` a month; `intel` (Colonies) on guest vs host. guest meter entry matches progress, factors, systems; logs sent/shown |
| #65 | CM2 | NEW-VERB | `fastforward`; `intel` both. guest progress follows within seconds; entry read-only |
| #65 | CM3 | NEW-VERB | `seedcolony`, `option` off/on; `intel`. guest page clears, log cleared, restored when on |

### #66 Two players at one station, free screens while waiting

5 AUTO-NOW, 1 AUTO-NOW (preset), 3 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #66 | 72 | AUTO-NOW | `dock` (host), `ability coop_teleport` (guest); `screen` on guest. guest beside the station with the dock dialog open (`interactionTargetId`); host told (log/`messages`) |
| #66 | 73 | AUTO-NOW (preset) | `dock jump` (guest elsewhere), then teleport; `dialog dismiss`, `course`*; `fleets`*. instant system change, fleet flies on click, no duplicate fleet on either map |
| #66 | 74 | AUTO-NOW | both `dock`; host `press "Trade"`; guest `press` (option list); `market` after host leaves. guest's Trade disabled with notice; then shop free and stock without host purchases |
| #66 | 75 | AUTO-NOW | 74 reversed. host greys out, wallet and stock change once |
| #66 | 76 | AUTO-NOW | both `press "Trade"` sent in the same runner tick. one gets the shop, the other back at the dock dialog with the who-has-it message (same-frame timing is best effort) |
| #66 | 77 | NEW-VERB | `coretab open=refit/fleet` while the other trades. screen closes back to the dock dialog; second press opens intel |
| #66 | 78 | NEW-VERB | `coretab` (map, cargo, fleet, refit, character), `course`*; `messages`. every screen opens, map click does not move the fleet, docked notice in feed |
| #66 | 79 | NEW-VERB | `seedcolony` (colony management) or `goto` a hidden base; `ability coop_teleport`. refused with partner-in-dialog message; nothing moves; ability ready (`archon.abilities`) |
| #66 | 80 | AUTO-NOW | `option` (two-at-one-station off), `dock`, `ability coop_teleport`; `coretab` for the screens part. refused; waiting player's screens still open (screens part needs NEW `coretab`) |

### #67 Partner line, edge arrow, Coop Partner intel, arrival notices

3 NEW-VERB, 2 AUTO-NOW

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #67 | 67 | NEW-VERB | `moveaway`, `ability coop_teleport`, `goto hyperspace`; `archon.partnerUi`. line shows name, system, distance, ships; "beside you" with no arrow; hyperspace distance. Flicker by burst |
| #67 | 68 | NEW-VERB | `moveaway`, `dock jump`, `camera zoom`, `coretab`; `archon.partnerUi.arrow`. arrow points with labels; hidden with market/map/fleet open or partner beside |
| #67 | 69 | AUTO-NOW | `battle` (host) and `dock`; `archon.partnerUi` on guest. line/arrow show the fight with counts (colour as reported by `partnerUi`), market name when docked |
| #67 | 70 | NEW-VERB | `intel filter=Partner`; `coretab open=intel select=...`. entry name, status lines and dated list (AUTO); "selecting opens the map at their fleet" needs `coretab` |
| #67 | 71 | AUTO-NOW | `dock jump` in and out, `option` for each Partner switch; `archon.partnerUi.notices`. arrival/departure notices; each switch removes its helper within 0.5 s |

### #68 Teleport to Partner

3 AUTO-NOW, 1 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #68 | 52 | AUTO-NOW | `dock jump` (guest to another system), `ability coop_teleport`; `archon`, `status`, log tail; screenshot. guest beside host, host notice, teleport logged, ability unusable for a day (animation by screenshot) |
| #68 | 53 | NEW-VERB | `goto hyperspace` both; `ability coop_teleport` (host). host beside guest at once, stays; guest sees it within 1 s |
| #68 | 54 | AUTO-NOW | `dock` or `battle` on one; `ability coop_teleport` on the other; `status` positions, `archon.abilities`. refused, nothing moves, ability ready again (message text via `messages`) |
| #68 | 55 | AUTO-NOW | host `dock jump=true` (answers `jumping`); guest `ability coop_teleport` during it, again after. refused mid-jump; succeeds after arrival |

### #69 Join any battle

5 AUTO-NOW, 2 NEW-VERB, 1 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #69 | 34 | AUTO-NOW | drive direction: host `battle`, guest join prompt (`screen.coopDialog`); `status.pause`. prompt lists the fighter's deployed ships then reserves; offering logged; both clocks stop. Guest-fights direction needs NEW `engage` |
| #69 | 35 | AUTO-NOW | drive `join` step (`press` on the join prompt); `combat`; log tail. hand-over notice and logs |
| #69 | 36 | AUTO-NOW | `press` a reserve on the join prompt; `combat`; log tail. enters from the player edge, strength rises by its DP; over-limit reserve disabled (option list) |
| #69 | 37 | NEW-VERB | `combat pause=true` before the pick. hand-over happens during the pause |
| #69 | 38 | AUTO-NOW | `battle killPartnerShips=1`; join prompt read after. list returns with the ship marked lost |
| #69 | 39 | AUTO-NOW | two `battle`s; guest declines the first prompt (`press`). no prompt for the rest of the first, one for the second; clocks run between |
| #69 | 40 | HUMAN | needs an install without Cooperative Combat or with the old fork, and a relaunch |
| #69 | 41 | NEW-VERB | joint battle with `option` joint command on; `jointmap` read. joiner's own ships head the list; tactical map opens after closing the prompt |

### #70 Fly a ship from the battle view

2 AUTO-NOW, 2 NEW-VERB, 2 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #70 | 59 | AUTO-NOW | drive `fly` step (battle view); `burstget` events; screenshot. view opens within 1 s centred on the ship; ~20 updates/s and ~100 ms from burst events; sprites by screenshot |
| #70 | 60 | NEW-VERB | `pilotinput` (thrust, turn, aim, fire, esc). ship responds within 0.2 s (burst trace), turrets fire, Esc returns to the prompt. Aim ring by screenshot |
| #70 | 61 | AUTO-NOW | host `battle` with the guest far (`dock jump`), guest joins flying own ship; log tail. same view; `idle: no partner fleet here` then `Coop battle view open` |
| #70 | 64 | NEW-VERB | `pilotinput thrust=1 seconds=10` + `burst`. steady speed, no surges (burst jerk measure), ~20/s and ~100 ms |
| #70 | 65 | HUMAN | Tailscale, Mac host with a Windows guest |
| #70 | 66 | HUMAN | real Wi-Fi link between two computers |

### #71 Joint fleet command, hotkeys, partner's tactical map, shared doctrine

4 NEW-VERB, 1 AUTO-NOW, 1 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #71 | 8 | NEW-VERB | `jointmap order`; `combat`. ship obeys; partner ship count logged; ally flag restored; losses reconcile |
| #71 | 10 | AUTO-NOW | launch with the probe flag (two modes, two runs) + `battle`; log tail. all nine probe questions answered |
| #71 | 11 | NEW-VERB | `pilotinput command=escort/engage/deploy`. wingmen escort and engage, next ship deploys |
| #71 | 12 | NEW-VERB | `jointmap open/offer/order/close`, `combat pause`; log tail. steps as designed; no `no BATTLE_STATUS` during the pause |
| #71 | 25 | NEW-VERB | `option` (shared doctrine); `battle enemyDamage=` high; `combat detail=true` (per-ship retreat state). pages match (`archon.policy`), ship below threshold retreats |
| #71 | 58 | HUMAN | smooth motion on the partner's tactical map: visual, and no burst covers that screen |

### #72 Shared wallet, XP, story points, respec, Archon switches

3 AUTO-NOW, 3 HUMAN, 1 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #72 | 2 | AUTO-NOW | `dock`, `trade` both ways in both games (drive trade step); `archon.credits`; log tail. wallets equal after each trade; one `running` line a side |
| #72 | 3 | HUMAN | save, quit and reload; `analyze`'s reload check reads the result |
| #72 | 3a | HUMAN | guest loads a pre-merge save |
| #72 | 3b | HUMAN | one player loads a save one battle behind |
| #72 | 13 | AUTO-NOW | `option` (Shared experience off, Archon mode off); `archon.inForce`, `archon.jointMode`; drive `_experience` rule-off. only XP stops mirroring; all rules off with Archon off. Row text on the options page by screenshot |
| #72 | 14 | AUTO-NOW | `storypoints add=-1`, `xp add=xpForNextLevel` both; `archon.stats.storyPoints`. pools drop by one together, rise by one, not two |
| #72 | 15 | NEW-VERB | `respec`. free-respec refund line; story points unchanged |

### #73 Joint battles, partner flagship, Partner Exchange, officer XP, refits

4 NEW-VERB, 2 AUTO-NOW, 2 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #73 | 4 | NEW-VERB | `combat detail=true` (per-ship tags, combat messages). partner ships tagged `coop.partnerShip`; banner once |
| #73 | 5 | AUTO-NOW | `battle` with the partner alongside; log tail. log names the partner's flagship (or says left in reserve if mothballed) |
| #73 | 6 | HUMAN | player 2 over Parsec (remote desktop to a second machine) |
| #73 | 7 | NEW-VERB | `battle` with the partner far (`dock jump`); `combat detail=true`. nothing tagged, no banner |
| #73 | 16 | NEW-VERB | `refit`, `gift` ship and supplies (AUTO today); `seed officers`, `seed cores` for the officer and AI-core parts. fit, D-mods, damage intact; officer unassigned not removed; core stays in giver cargo |
| #73 | 16a | NEW-VERB | `seed officers`, joint battle; log tail. shared XP lines on both sides |
| #73 | 16b | HUMAN | loads another save after an unanswered recovery |
| #73 | 17 | AUTO-NOW | `refit` (full), wait 10 s, `ships fleet=partner`, joint `battle`. partner shows the fitted loadout |

### #74 Follow Partner and smooth partner motion

1 AUTO-NOW (preset), 3 AUTO-NOW

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #74 | 9 | AUTO-NOW (preset) | `ability coop_follow`, `moveaway travel=true`, `course`*; `fleets`*/`archon.partnerUi.distance`; `burst`. trails ~125 su, parks, click inside the ring works only after leaving it |
| #74 | 9a | AUTO-NOW | `burst` with Follow off; log tail. icon glides (jerk measure); interpolation delay lines widen at once, narrow after 30 calm s |
| #74 | 62 | AUTO-NOW | drive `motion` step bursts. even speed (burst measure); partner stream-rate line if paces differ |
| #74 | 63 | AUTO-NOW | drive `motion` step, host follows. smooth trailing; traces attached on failure |

### #75 Nexerelin support basics on the guest

3 AUTO-NOW, 3 NEW-VERB, 3 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #75 | 19 | AUTO-NOW | with Nexerelin on both: log tail after connect. duplicates removed; managers suppressed |
| #75 | 20 | NEW-VERB | `nexaction transferMarket` (host); `markets`* on guest. new owner within 5 s; owner change logged |
| #75 | 21 | HUMAN | guest-side Nexerelin invasion screens |
| #75 | 22 | HUMAN | a Nexerelin colony expedition landing (long, random) |
| #75 | 23 | NEW-VERB | `engage` (guest) with a second NPC fleet spawned nearby. mirror put back out of the battle; one enemy fleet |
| #75 | 24 | AUTO-NOW | `option` (nexerelinCompat or archonMode off); log tail; `messages`. one feed line and one warning per session |
| #75 | 31 | HUMAN | Nexerelin agent screens on the guest |
| #75 | 32 | NEW-VERB | `nexaction factionrel` (host). guest adopts host value; no echo line |
| #75 | 33 | AUTO-NOW | `option nexerelinCompat off` with guestFactionActions on; log tail. no faction-pair lines |

### #76 The guest's own quests and the host's person bounties

9 NEW-VERB, 2 HUMAN, 2 AUTO-NOW

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #76 | 26 | NEW-VERB | `missionseed kind=questfleet` (guest); log tail. kept as mission-important; fleet stays |
| #76 | 27 | NEW-VERB | 26 then `fleets`* on host, `engage` refusal. mirror near guest with tooltip text; host log counts it; no battle on click |
| #76 | 28 | NEW-VERB | `engage` (guest) the quest fleet. guest paid, quest done, host mirror gone within 1 s |
| #76 | 29 | HUMAN | save and reload of the guest |
| #76 | 30 | NEW-VERB | `option coop.guestQuests off`, `missionseed kind=questfleet`; `fleets`*. fleet gone from guest within 1 s |
| #76 | 44 | AUTO-NOW | drive `_bounties` check (reads existing host person bounties); `missionseed kind=personbounty` (NEW) to force one. `BOUNTY_SET` within 2 s; guest intel reward, time left, hideout |
| #76 | 45b | NEW-VERB | `goto` the target (guest); `fleets`*. target hostile on guest; engageable |
| #76 | 46 | NEW-VERB | `engage` (guest); `wallet`, `intel`, `rep`. partner-kill payment logged; both wallets once; completed both; host rep as solo |
| #76 | 47 | NEW-VERB | 46 with `option coop.sharedTreasury off`; `messages`. only guest credits rise; both feeds |
| #76 | 48 | NEW-VERB | `engage` with a script that kills escorts only. no payout; bounty active; flagship kept |
| #76 | 49 | NEW-VERB | `engage` (host). vanilla pays once; guest entry completed |
| #76 | 50 | AUTO-NOW | `option coop.guestQuests off`; `intel` on guest; log tail. entries clear within 3 s; no more `BOUNTY_SET` |
| #76 | 51 | HUMAN | save and reload of the guest; solo 10-day expiry |

### #77 Build, connect, lobby tips, state stream (and BLD1-BLD4 from #105)

6 AUTO-NOW, 2 HUMAN, 1 NEW-VERB, 1 AUTO-NOW (preset), 1 META

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #77 | 1 | AUTO-NOW | shell: `coop-mac.sh test`; `checklist --repo` reads results. green |
| #77 | 1a | AUTO-NOW | drive `connect` step; `hello.keepsRunningInBackground`, `lobby`; log tail. guest in the lobby in seconds, host roster shows guest unclicked, background-run lines |
| #77 | 18 | HUMAN | edits a hull CSV and relaunches; the `content hulls:` refusal is then log-checkable |
| #77 | 42 | AUTO-NOW | `archon.abilities` (Partner Exchange `usable`) before and after the session. unavailable before, ready after (tooltip colour by eye) |
| #77 | 43 | NEW-VERB | `messages`; log tail. tip lines in both feeds; `tips shown` once per load |
| #77 | 56 | AUTO-NOW | `status`, `feed`, `burst`. 20 Hz clean-stream lines after 30 s; delay ~110 ms; glide |
| #77 | 57 | AUTO-NOW (preset) | long `burst` on the guest; `fleets`* diff; log tail. no periodic hitch; no deflated-frame warning; fleets equal |
| #77 | BLD1 | AUTO-NOW | shell: `coop-mac.sh check` (buildcheck). warning names both commits, install, restart |
| #77 | BLD2 | AUTO-NOW | `hello.build` both. commits equal, no `-dirty` |
| #77 | BLD3 | META | re-runs the earlier hand checks; covered by the other rows |
| #77 | BLD4 | HUMAN | installs two different builds and relaunches; the refusal is then checkable by `connect` + `messages` |

### #78 Test tools stay out of real play

1 NEW-VERB, 3 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #78 | T1 | NEW-VERB | `messages`; log tail. orange "Test tools are on" in both feeds; launch log line |
| #78 | T2 | HUMAN | after `testoff` there is no bridge to ask; log and `check` assist |
| #78 | T3 | HUMAN | partner on another computer |
| #78 | 45a | HUMAN | needs a real switch to another app (OS focus) |

### #79 Two Macs on one Wi-Fi: connect and link drops

15 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #79 | NET1-NET15 | HUMAN | two Macs on one Wi-Fi: the point is the real link. NET12/NET13 have one-Mac analogues with `netfault`* |

### #96 Salvage site guardians and repairs, fleet talks on the guest

6 NEW-VERB, 1 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #96 | GS1 | NEW-VERB | `goto` the site, `press` engage defenses, `engage armOnly` (kill script); `press` on guest. guest dialog goes straight to salvage; `Coop applied SITE_STATE` |
| #96 | GS2 | NEW-VERB | `landmarks`* (hypershunt), `goto`, `engage armOnly`. host dialog has no guardians, offers repair |
| #96 | GS3 | NEW-VERB | `goto`, `seed` (repair cost), `press` repair; `seedcolony` for the tap. other side sees fully functional; tap buildable |
| #96 | GS4 | NEW-VERB | `goto` cryosleeper, `engage armOnly`, `seedcolony` within 10 ly; `market`. cryorevival bonus on both |
| #96 | GS5 | HUMAN | a ship-in-distress event is random |
| #96 | GS6 | NEW-VERB | `ability distress_call` (guest), wait, `goto` responders, `press`. hailed; help accepted; `Coop FLEET_TALK unrespond` |
| #96 | GS7 | NEW-VERB | `fleets`* (find a scavenger), `goto`, `engage open-comms`, `press` list. sell-salvage and topography options |

### #100 Hidden bases and guest support fleets

1 AUTO-NOW (preset), 11 NEW-VERB, 3 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #100 | HB1 | AUTO-NOW (preset) | `entities`* both, in a system with a pirate or Path base; log tail. same spot, planet and name; one move line |
| #100 | HB2 | NEW-VERB | `fastforward` 30 days; `entities`*. stations stay together; no further moves |
| #100 | HB3 | NEW-VERB | `goto` the base (often hostile, `dock` refuses), `rep`, `dock`. same station name both; trade shared |
| #100 | HB4 | HUMAN | save, quit, load and reconnect |
| #100 | SF1 | NEW-VERB | `support call=resupply` (guest); `archon.supportFleets`, `intel`, `wallet`. credits once; intel both; host launched once |
| #100 | SF2 | NEW-VERB | `support`, wait or `fastforward`; `fleets`*. waits near guest; countdown in intel |
| #100 | SF3 | NEW-VERB | `support order=follow`. follows on both maps; host log follow order |
| #100 | SF4 | NEW-VERB | `support`, `goto` (another system). keeps up or reappears after ~2 days; caught-up logged |
| #100 | SF5 | NEW-VERB | `support order=resupply`; `cargo`. cargo gains once; fleet heads home |
| #100 | SF6 | NEW-VERB | `support call=taskforce`, follow orders from host then guest. follows host, then guest; matching intel |
| #100 | SF7 | NEW-VERB | `support order=hold/extend`. holds; operational days +60 both |
| #100 | SF8 | NEW-VERB | `support` (host calls), guest orders its mirror. requested by partner; follows guest; takeover logged |
| #100 | SF9 | HUMAN | save, quit, load and reconnect |
| #100 | SF10 | NEW-VERB | `option` off, `support call`. nothing spawns or reaches the host |
| #100 | SF11 | HUMAN | two computers, Wi-Fi off |

### #117 A game crashes or freezes during a session

6 HUMAN, 2 NEW-VERB

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #117 | CR1 | HUMAN | restart and load after a force quit (bridge starts only with a loaded campaign). `crash halt` makes the quit half in-game |
| #117 | CR2 | HUMAN | as CR1, host side |
| #117 | CR3 | HUMAN | as CR1 during a guest battle (`engage` + `crash halt` for the first half) |
| #117 | CR4 | HUMAN | as CR1 while the partner flies; the idle-ship assertion is AUTO via `combat` |
| #117 | CR5 | HUMAN | as CR1 with a guest market open |
| #117 | CR6 | NEW-VERB | `crash hang=20` (guest); `status`, `feed`, `archon`. both countdown; resumes; "connection restored"; fleets and wallets equal |
| #117 | CR7 | NEW-VERB | `crash hang=90`; `lobby press`. "not resumed" once; guest rejoins through the lobby without a restart |
| #117 | CR8 | HUMAN | force quit and restart both |

### #125 Test runner fixes and the expanded run's game side

8 AUTO-NOW, 2 HUMAN

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #125 | FT1 | AUTO-NOW | `coopbot drive` battle step. `pressed ENGAGE`, `pressed CONTINUE_INTO_BATTLE`; deployment screen without a click |
| #125 | FT2 | AUTO-NOW | `coopbot drive` after step. recovery declined; `Coop harness closed the core screen`; no YOUR TURN |
| #125 | FT3 | AUTO-NOW | `coopbot drive` with help popups on; `hello.helpPopupsHeld`; log tail. held-back line; save step passes |
| #125 | FT4 | HUMAN | after `testoff` there is no bridge; a person fights a battle and watches for the popup |
| #125 | RUN3 | HUMAN | recovering the disabled ship is the person's job by design (a combat-script `killOwnShips` would set it up) |
| #125 | FT5 | AUTO-NOW | shell: stale install + `coopbot drive` `games` step. warning names the commit and `install` |
| #125 | FT6 | AUTO-NOW | shell: `coop-mac.sh logs`, `unzip -l`. report and shots in the zip |
| #125 | LOG2 | AUTO-NOW | shell: `coop-mac.sh logs` with no runs. both logs; "no run report found" |
| #125 | FT7 | AUTO-NOW | `battle autoDeploy=true`; `combat`; log tail. `autoDeploy: applied`, `deploymentDialog: false` |
| #125 | FT8 | AUTO-NOW | `testcampaign`, `seed` (refused, then works); `messages` for the later-session line. gates hold; orange line in later sessions |

### #129 Abandoned-station shared storage

5 NEW-VERB, 1 HUMAN, 1 AUTO-NOW (preset)

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #129 | AS1 | NEW-VERB | `goto` (Corvus abandoned station), `storage put`; log tail. snapshot without timeout; one storage transaction of -10 on host |
| #129 | AS2 | NEW-VERB | `goto`, `storage` read (host). exactly 10 supplies |
| #129 | AS3 | NEW-VERB | `storage take`/read both. 5 then none; no duplicate or echo |
| #129 | AS4 | NEW-VERB | `storage` + `netfault`* mid-transaction. each action once on host; replay logged duplicate. The save/reload tail stays human |
| #129 | AS5 | NEW-VERB | AS1-AS3 at Yma and Mairaath (`goto`, `storage`). same once-only behaviour |
| #129 | AS6 | HUMAN | recovery steps on copies of an old save pair |
| #129 | AS7 | AUTO-NOW (preset) | `entities`*/`markets`* on a fresh host; `hello.build`. entity market `corvus_abandoned_station_market` exists; economy lookup null |

### #130 Simulator keepalive and combat reconnect

5 NEW-VERB, 1 AUTO-NOW (preset)

| Issue | Check | Class | Verbs and assertion, or why a person |
| --- | --- | --- | --- |
| #130 | SIM1 | NEW-VERB | `simulator` (host). guest session active, one Simulator feed notice, no countdown; host keep-alive line |
| #130 | SIM2 | NEW-VERB | `simulator` leave. maps run, wallets equal; no dead-link line; no Simulator battle events |
| #130 | SIM3 | NEW-VERB | `simulator` (guest). same in reverse |
| #130 | SIM4 | NEW-VERB | `simulator` + `combat pause=true` for 30 s. keepalive and pings flow |
| #130 | CR-B1 | AUTO-NOW (preset) | host `battle endAfter=150`, `netfault discard seconds=20`* on the guest (and host for a symmetric cut). resumes before combat ends; held actions apply once |
| #130 | CR-B2 | NEW-VERB | `engage` (guest battle) + `netfault`*. same in reverse; reconnect UI names the battle |
## New verbs, in build order

Ordered by how many NEW-VERB rows each one completes once the verbs above it exist (a greedy
order: each row's full set of missing verbs must be built before it counts). "Named in" counts every
row that uses the verb. Sizes are agent working time, including unit tests against the RC9 jars and
a fake in `tests/fakebridge.py`. Every write leaves a WARN `Coop harness <verb>` line, as the
existing ones do, and the runner marks its rows "stand-in".

| # | Verb | Completes | Named in | Preset | Size |
| --- | --- | --- | --- | --- | --- |
| P0 | preset changes (no new verb) | 8 AUTO-NOW (preset) rows, plus the link-drop analogues | - | see below | 0.5 h |
| 1 | `goto` | 9 | 25 | test | 1.5 h |
| 2 | `engage` (and `battle near=partner`) | 12 | 18 | test | 2 h |
| 3 | `missionseed` kinds | 9 | 10 | campaign | 4 h |
| 4 | `seedcolony` | 8 | 10 | full | 3 h |
| 5 | `fastforward` | 8 | 9 | test | 1 h |
| 6 | `support` | 9 | 9 | campaign | 2 h |
| 7 | `storage` | 5 | 5 | campaign | 1.5 h |
| 8 | `messages` | 4 | 6, and a secondary read in 13 | test | 1.5 h |
| 9 | `combat` detail and pause | 4 | 6 | test (in battle) | 1 h |
| 10 | `simulator` | 5 | 5 | full | 1 h spike, 3 h if it works |
| 11 | `coretab` | 4 | 5 | test | 0.75 h |
| 12 | `pilotinput` | 4 | 4 | test (in battle) | 2 h |
| 13 | `jointmap` | 3 | 3 | test (in battle) | 3 h |
| 14 | `crash` | 3 | 3 | new `faults` | 0.75 h |
| 15 | small ones: `hostilities`, `topography`, `nexaction`, `seed` officers and cores, `identity`, `respec`, `factionshare` writes, `contact`, `camera` | 1-2 each, 13 in all | - | campaign or full | 0.5-1.5 h each, about 8 h in all |

About 36 hours of agent time for everything; items P0 to 5 (about 12 hours) complete 54 rows.

### P0. Move existing verbs into presets

- Into `test` (reads, and a click on one's own map): `fleets`, `entities`, `markets`, `landmarks`,
  `course`. They answer from the replication path's own capture code and change nothing (`course`
  steers this game's own fleet, as `moveaway travel` already does).
- Into `full`: `viewcheck` (it arms test firing) and `encounterspawn` (a spawner; `full` already has
  the test-campaign and same-computer gates).
- A new `faults` preset, written only by a new `coop-mac.sh bridge both faults`, never by `on` or
  `full`: `netfault`, and later `crash`. Gate it like `seed`: refused unless the partner's game runs on
  this computer (`CoopTestTools.sameComputer`). It gives one-Mac analogues for OC4, OC5, INV8, LI10,
  NET12, NET13, AS4 and makes CR-B1 AUTO-NOW.
- Change: `CoopBridgeAccess` sets and its test, `coop-mac.sh bridge`, the README tables.

### 1. `goto`

- **Args:** `{entityId}` or `{system}` (id or name) or `{hyperspace: true}`, optional `{x, y}`,
  `{near: "partner"}`, `{stopAt: distance}`.
- **Answers:** `{state: travelling|jumping|arrived|refused, location, distance, why}`; asked again
  until `arrived`, like `dock jump`.
- **Game calls:** in the same location, the native course (`CoopCourseDiagnostics.set`, what a map
  click does, `CampaignFleetAPI.setMoveDestination`). In another location, the jump `dock jump`
  already makes (`Global.getSector().doHyperspaceTransition` to a `JumpPointAPI.JumpDestination` at
  the target), then the course. Hyperspace: a jump out at the current system's location.
- **Refuses:** a dialog open, a battle on, the target unknown or in a temporary location the player
  cannot reach.
- **Unlocks:** WS1, WS2, K2, K3, INV6, SD3, 67, 53, 45b, GS1-GS7, HB3, M3, M6-M8, AS1-AS5, SF4.
- **Size:** 1.5 h. Most of the jump code is in `CoopTestCampaign.dock`; factor it out.

### 2. `engage`, and `battle near=partner`

The guest cannot run `battle` today: a fleet spawned on the guest is swept as an unmirrored NPC.

- **`battle near=partner`** (host): spawns the hostile fleet beside the host's mirror of the guest's
  fleet (`CoopTestHarness.partnerFleet`) instead of beside the host, with `open=false`, so it
  replicates to the guest as a host NPC. Answers its `fleetId` (the shared id from `CoopEntityIds`).
- **`engage`** (either game): `{fleetId, killEnemiesAfter?, endAfter?, killOnly?: all|escorts,
  killPartnerShips?, autoDeploy?, enemyDamage?, armOnly?}`. Arms `CoopTestCombatScript` on this game
  and opens the encounter with that fleet (`CampaignUIAPI.showInteractionDialog`), as clicking the
  fleet does. `armOnly` arms the script without opening anything, for a fight a dialog starts
  (salvage guardians, a bounty station: `goto`, then `press` the option).
- **Combat side:** `CoopTestHarnessCombatPlugin` gains `killOnly: escorts` (destroy every enemy ship
  but the flagship), for check 48.
- **Answers:** `{dialogShown, fleetId, script}`.
- **Unlocks:** the guest-fights direction of 34-41, OC1, OC2, 23, 26-28, 46-49, M4-M7, NX6, GS1, GS2,
  GS4, GS7, CR3 (first half), CR-B2.
- **Size:** 2 h.

### 3. `missionseed` kinds

Today `missionseed` posts and ends a vanilla system bounty. Add `kind`:

- `personbounty`: a vanilla person bounty with its target fleet (`PersonBountyIntel`), host or
  guest; `{faction?}` picks the target faction (M8 wants a faction the guest is not hostile to).
- `delivery` and `contactbounty`: a contact hub mission as the contact's dialog creates it
  (the hub mission's own `create` path; confirm the RC9 class names in the sources first), with a
  `contact` created when none exists.
- `basebounty`: a bounty on a station or pirate base (M7).
- `commission`: `FactionCommissionIntel` accepted for a faction (M5).
- `questfleet` (guest): a mission that spawns a target fleet on the guest, for `coop.guestQuests`.
- `{action: complete|fail|end, id}` ends one the way its own code does.
- **Answers:** `{intelId, title, targetFleetId?, marketId?}`.
- **Unlocks:** M1-M8, M10, 26, 27, 30, 44 (forcing one), SD1.
- **Size:** 4 h; hub missions are RC9 internals and the riskiest part.

### 4. `seedcolony`

- **Preset `full`**, and `CoopTestSeed`'s gates: session live, same computer, marked test campaign.
- **Args:** `{planetId?}` (default: the nearest uncolonized planet in this location), `{size: 3}`,
  `{conditions: {add: [...], remove: [...]}}` (for `pather_cells`), `{admin: hire|alpha_core}`.
- **Game calls:** what vanilla's "Establish a colony" ends in (find the RC9 call first). Fallback,
  as other mods do: `Global.getFactory().createMarket`, primary entity and `planet.setMarket`,
  `Factions.PLAYER`, `setPlayerOwned(true)`, population, spaceport and storage submarkets,
  `getEconomy().addMarket`. Admin: an administrator from `OfficerManagerEvent` added to the character
  data and `market.setAdmin`; an AI core admin through the core's admin plugin.
- **Answers:** `{marketId, planetId, size, conditions, admin}`; adds to the seeded total in the save.
- **Unlocks:** WS9, WS10, F6, F8, CM1-CM3, 79, NX12, GS3, GS4.
- **Size:** 3 h.

### 5. `fastforward`

- **Args:** `{hold: true|false}` (Shift held or released), `{toggle: true}` (one tap, for the
  latching option), or `{for: seconds}`.
- **Game calls:** feeds a synthetic press into `coop.time.CoopFastForwardKeys` (`recordPress`, and
  the "key still down" input to `tick`) in place of the keyboard read, so the co-op request to the
  host and the host's apply run as for a real key. Reads back `screen.fastForward` and `status.clock`.
- **Unlocks:** WS2-WS4, F5, F6, CM1, CM2, HB2, SF2; and shortens every "wait a month" check.
- **Size:** 1 h. WS3 keeps one human spot check of the real key read.

### 6. `support`

- **Args:** `{call: resupply|taskforce}` or `{order: follow|hold|extend|resupply|return, fleetId}`.
- **Game calls:** the same entry points the support-fleet intel buttons call, through
  `coop.campaign.CoopSupportFleets` on the guest (so the request goes to the host as a player's
  would). `archon.supportFleets` already reads the result.
- **Unlocks:** SF1-SF8, SF10.
- **Size:** 2 h.

### 7. `storage`

- **Args:** `{put|take: quantity, commodity, entityId?}`.
- **Game calls:** the storage submarket's cargo at the entity this game is docked at (via the
  entity's market even when the economy has none, as at the abandoned stations), moving the goods
  and reporting the transaction to campaign listeners as `trade` does, so the co-op storage sync sees
  a real one.
- **Unlocks:** AS1-AS5 (AS4 with `netfault`).
- **Size:** 1.5 h.

### 8. `messages`

- **Args:** `{since?: atMillis, limit?}`.
- **Answers:** `[{atMillis, where: campaign|combat, text, color}]`: every line the coop mod put in the
  vanilla message feed or the battle messages this session.
- **Game calls:** none new; route the mod's direct `getMessageDisplay().addMessage` and
  `getCombatUI().addMessage` calls (about 15 files) through `coop.ui.CoopFeed` and keep a bounded
  ring there, as `CoopSessionIntelFeed` already does for `feed`.
- **Unlocks:** LI1, 43, T1, 47, and the feed-line half of 13 more rows (WS8, 72, 78, 54, K1, LI12,
  FT8, 24, 4, ...).
- **Size:** 1.5 h.

### 9. `combat` detail and pause

- `combat {detail: true}`: per ship on the field, `memberId`, owner, flown by, tags (`coop.partnerShip`),
  retreating, hull, which edge it deployed from; plus the battle messages so far (from `messages`).
- `combat {pause: true|false}`: the battle's own pause, as the player's key does.
- In `COMBAT_VERBS`. **Unlocks:** 4, 7, 25, 37, SIM4, and 5 more precisely. **Size:** 1 h.

### 10. `simulator`

- `{start: {memberId?}}` opens the refit Simulator with that ship; `{leave: true}` ends it.
- RC9 has no public call for this (the refit screen starts it), and `isInCampaignSim()` is true while
  `isInCampaign()` is false there (#130). Spike first; if it needs obfuscated internals, VC2a and
  SIM1-SIM4 stay HUMAN and the plan says so.
- **Unlocks:** VC2a, SIM1-SIM4. **Size:** 1 h spike, 3 h if it works.

### 11. `coretab`

- `{open: map|cargo|fleet|refit|character|intel, select?}`, `{close: true}`.
- **Game calls:** `CampaignUIAPI.showCoreUITab(CoreUITabId...)`, the call the hotkeys make, so the
  mod's interception (77) and its docked notice (78) run. `screen.coreTab` reads it. Named `coretab`
  so the `open`/`close` refusals for markets stay as they are.
- **Unlocks:** 77, 78, 70, OC1 (Esc-menu variant), 68 and 80 (screens part). **Size:** 0.75 h.

### 12. `pilotinput`

- On the guest's battle view: `{thrust, strafe, turn, aimX, aimY, fire, system, seconds}`,
  `{command: escort|engage|deployNext}`, `{esc: true}`.
- **Game calls:** builds the same `JointPilotInput` frames `JointPilotCapture` makes from the keys and
  hands them to `JointPilotSender`, so the host receives real input frames. Test runs only, like the
  AI pilot.
- **Unlocks:** 60, 64 (with a burst), 11, OC6. **Size:** 2 h.

### 13. `jointmap`

- `{open, offer, order: {memberId, type, target}, close}` and a read of the map's snapshot
  (`JointTacticalSnapshot`), through `JointMapController` and the `JointOrder` path the partner's map
  uses.
- **Unlocks:** 8, 12, 41. **Size:** 3 h.

### 14. `crash`

- Preset `faults` only, same-computer gate. `{hang: seconds}` (1-120) blocks this game's main loop
  after answering, like a frozen game; `{halt: true}` ends the process after answering
  (`Runtime.halt`), like a force quit, without a save.
- **Unlocks:** CR6, CR7, OC2, and the first half of CR1-CR5 (the restart and load stay human).
- **Size:** 0.75 h.

### 15. Small ones

| Verb | Args and game call | Rows | Size |
| --- | --- | --- | --- |
| `hostilities` | `{start: [a, b]}` / `{end: [a, b]}`, host; vanilla's faction hostility manager | WS7, WS8 | 1 h |
| `topography` | `{add: points}`; the hyperspace topography event's factor add | K3, K4 | 0.75 h |
| `nexaction` | `{transferMarket: {marketId, faction}}`, `{relation: {a, b, delta}}`; through `CoopNexAction` when Nexerelin is loaded | 20, 32 | 1.5 h |
| `seed` officers and cores | `seed {officers: n, cores: {alpha_core: n}}` | 16, 16a | 0.75 h |
| `identity` | `{name, crest, aggression}`; faction display name and crest, doctrine aggression | K5 | 1 h |
| `respec` | `{}`; the character screen's respec call (spike) | 15 | 1 h |
| `factionshare` writes | `{priorityHull}`, `{autoEnableWeapons}` | F2 | 0.75 h |
| `contact` | `{marketId}`; add and develop a contact | M10, LI8 and K6 (parts) | 1 h |
| `camera` | `{zoom}` on the campaign view | 68 | 0.5 h |

## How `coopbot full` would sequence the AUTO checks

`coopbot full` (#59) is a `drive.Run` subclass with the planned order `preflight, games, connect,
session, testcampaign, seed, shared, inventory, knowledge, rules, refit, teleport, motion, battle,
join, fly, after, battlexp, trade, save, logs`. The sketch below keeps that order and slots every
AUTO-NOW check into it, adds four steps (`partnerui`, `station`, `listen`, `battles`) and a closing
`statecheck`, and runs the shell checks outside the game run. Each step undoes what it changes and
restores every option it turned off, as `drive` does now. Constraints that shape the order:
Teleport to Partner has a one-day cooldown, a battle blocks every campaign verb, option changes must
be undone before the next step reads its rule, and 84/SD1 need 20 minutes of session behind them, so
they go last.

| Step | What it does | Checks |
| --- | --- | --- |
| (shell, before launch) | `coop-mac.sh test`; `coop-mac.sh check`; launch with `-Dcoop.viewcheck` on the host | 1, BLD1, FT5 (warning in `games`), VC1 |
| preflight, games | Tokens and roles; `hello.build` both | BLD2, FT5 |
| connect | Lobby presses; `hello.keepsRunningInBackground`; Partner Exchange `usable` read before and after | 1a, 42 |
| session | Session, rules, wallets; after 30 s `status` and `feed` for the 20 Hz line | 56 (lines) |
| testcampaign, seed | Seed refused before the mark, then works | FT8 |
| shared | `drive`'s shared step as it is | 14, F1, F3, F4, 44 (opportunistic), part of 2 |
| inventory | Partner view against the host's own cargo and ships; host trades 100 supplies and back; view off and on | INV1, INV2, INV3, INV5, INV7 |
| knowledge | Host learns an ability (`ability grantMissing`); off, learn another, on | K1, K7 |
| rules | Each rule off in turn with `option`, repeat its mirrored change, put it back; Archon mode off | 13, F10 (F1, F3), 50, 24, 33 (Nexerelin only) |
| refit | Hullmod on a spare ship; `ships fleet=partner` after 10 s | 17 (before battle) |
| partnerui (new) | Fleets apart (`moveaway`), partner line and arrow; each Partner switch off and on; guest jumps out and back (`dock jump`) for the arrival notices | 71, 67 (same-system part) |
| teleport | Guest to another system (`dock jump`), teleport; later host `dock jump` while the guest presses teleport mid-jump, then again after; teleport while the host is docked (refusal) | 52, 55, 54 |
| station (new) | Host docked, guest teleports into the dock; guest elsewhere variant; both docked, Trade contention both ways and on one tick; two-at-one-station off | 72, 73, 74, 75, 76, 80 (teleport part) |
| listen (new) | While the host is docked: listen, host presses on, suggestion, stop and reopen, host Trade and back, host leaves, option off mid-listen; then roles swapped; a bar visit and a fleet encounter | LI2-LI9, LI12, LI13 |
| motion | `drive`'s bursts; Follow on with `course` clicks inside the ring; a long guest burst for hitches | 9, 9a, 62, 63, 56 (glide), 57 |
| battle, join, fly, after | `viewcheck combat=true` first; autoDeploy battle; guest joins; battle view; `partnerUi` read on the guest during the fight; post-battle screens | FT1, FT7, VC2, 5, 17, 34, 35, 36, 59, 69, LI9 (if listening), FT2, FT3 |
| battles (new) | Three short battles: one the guest declines; one with `killPartnerShips=1`; one with the guest in another system flying its own ship from the battle view. With `faults`, a fourth with a 20 s `netfault` on the guest | 39, 38, 61, CR-B1 |
| battlexp | Shared battle XP (#59's own check) | (#59) |
| trade | `drive`'s trade step, Listen in included | 2, LI14 |
| save | Host save, both still in one session | FT3 (save part) |
| statecheck (new) | Log sweep of both whole logs: `Coop state check` lines, `left alone` lines | 84, SD1 |
| logs, then shell | Logs and the view check report copied; `coop-mac.sh logs` zip contents; `logs` with no run in a scratch folder | VC3, VC3a, FT6, LOG2 |

Not in this sketch, though AUTO-NOW: 10 (needs a launch with the joint-command probe flag, once per
mode), 19 and 24/33 (need Nexerelin on both copies), NX4, NX5, NX9, NX15 (Nexerelin dialogs, whose
option texts are pinned on the first run), HB1 and AS7 (need a base or a fresh host), 5 and 61 only
where a fleet layout allows. They fit a `coopbot full --nex` or a later run.

With the new verbs, the same skeleton grows: `goto` and `engage` add a `guestbattle` step after
`battles` (OC1, OC2, 23, M4, NX6, the guest-fights direction of 34-41) and a `travel` step before
`teleport` (WS1, K2, INV6, 53, 67 in hyperspace); `missionseed` kinds and `fastforward` add a
`missions` step and a month-end step after `trade` (M1-M8, F5, F6, CM1-CM3 with `seedcolony`); the
destructive `crash` and link-cut checks belong in a separate `coopbot faults` run, never in `full`.

## Follow-ups

- One issue per verb (or per group in item 15), under #101, each naming its rows here; P0 first.
- A `coopbot full` step per AUTO-NOW row, and on each live-check issue a comment naming the step,
  as #101's "how to pick it up" asks.
- Mark the HUMAN rows "needs a person" on their issues, with the reason from this table.
