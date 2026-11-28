# Test plan rows (the bot's own copy)

Rows 1-25 copied from TEST_PLAN_MAC.md and rows 26-31 from INSTALL_AND_TEST.md on 2026-11-28. The checklist reads TEST_PLAN_MAC.md itself when it can find it (--plan, the current folder or next to the bot) and this copy only when it cannot.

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
| 11 | *Archon mode* on (or *Partner commands own ships* `CO_ADMIRALS`). Partner holds Right Option and presses M (escort), then ; (engage), then N (deploy next). Then the host holds Right Option and presses 8 | Partner's wingmen escort, then engage, then the next ship deploys; on 8 the partner's ships near the host escort the host. ; without the modifier just fires | `refused` in the log, or the partner's own ship also slows or fires | |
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
| 25 | Nexerelin on, *Nexerelin support* off | The host sees one warning line per session | No warning | |
| 26 | Guest reloads a save from before its first wallet merge, then connects | Host log `refused a second first-session merge`; within 15 s the guest's wallet equals the host's | Money doubles | |
| 27 | One player reloads a save a battle behind, then connects | `caught up by` in that player's log; XP totals equal | Totals stay apart | |
| 28 | Give a ship with an AI core aboard | The core is in the giver's cargo | The core is gone | |
| 29 | The partner's officered ship fights in your battle | `sent shares for N partner officer(s)` here, `gained ... XP in the partner's battle` there | No such lines | |
| 30 | Leave a recovery offer unanswered and load a different save | No offer there; log `dropped 1 unanswered ship(s) from the previous game` | The offer appears in the other save | |
| 31 | Shared treasury on: let a month end while both trade (RC9 changed crew and officer pay) | Wallets still match after the month end; storage fee charged once | Wallets differ | |
