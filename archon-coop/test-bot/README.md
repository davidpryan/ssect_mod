# coopbot: the coop test bot that only reads files

coopbot helps test the Archon co-op stack with two copies of Starsector on one Mac. It never clicks
or types into a game or any other app, it needs no Accessibility permission, and it installs nothing.
You play. The mod records what happened in each copy, and coopbot reads those recordings and the
two `starsector.log` files to tell you what matched and what did not.

The one exception is `drive` (and `bridge`), which talk to the mod's own in-game test bridge: a
loopback socket inside the coop mod that exists only when the launch line turns it on, refuses
requests without its token, and answers only the test verbs. See `../TEST_RUN.md`.

It is plain Python 3 (standard library only, the same `python3` that `coop-mac.sh` uses). Run it
from this folder as `sh coopbot.sh <command>`.

| Command | What it does |
| --- | --- |
| `doctor` | Checks both copies before you play: mods installed and ticked, `coop-forks.jar` first on the classpath, game version, role flags, ports, seed, the same mod files in both copies, the recorder switch. Reads only |
| `analyze` | Grades a session from both copies' recordings and logs, and writes `report.md` and `report.json` |
| `checklist` | Walks you through the test plan one row at a time. After each row it reads what the games wrote during it and suggests pass or fail; you decide |
| `logs` | Problem lines (desyncs, refusals, coop exceptions) in both logs |
| `runs` | Lists the recordings each copy has |
| `collect` | Copies both copies' recordings and logs into one folder, to zip and send back |
| `review` | Reads the two `coop-mac.sh logs` zips of a two-Mac record-mode session and prints one findings block per open issue (build, matching lines with times, the nearest screenshot on each side). See `../research/PLAYTEST_LOG_REVIEW_CHECKLIST.md` |
| `drive` | The semi-automated test run through both games' test bridges (`../TEST_RUN.md`). Says `YOUR TURN in the HOST/GUEST window` when only you can act, in the Terminal and in that game's window; both games screenshot their own window at every step; motion bursts record every frame for a few seconds while a fleet flies and in the battle view (`bursts/`, measured for jerkiness); the shared, trade and save steps (`coopbot/campaign.py`) move a little of each shared thing in one game and check the other follows: wallet, story points, experience, Partner Exchange supplies and a ship, a faction standing, bounties and missions, a weapon blueprint, a saved ship design, a custom production order (each undone again, and then both games' shared-faction digests compared), a trade at a market in each game (with the host listening in on the guest's market dialog) and a co-op save; the report folder is zipped at the end |
| `full` | The expanded run on a test campaign (`../TEST_RUN_FULL.md`, `coop-mac.sh fulltest`): every `drive` step, plus marking the campaign as a test campaign after you say it is a test save or a copy (`coop-mac.sh testsave` makes one), seeding the host with credits, cargo and two ships, the partner inventory view, the shared knowledge, a rule switched off and on again (always put back), a refit on a seeded ship seen from the guest, a battle that opens with both fleets deployed, the guest's ship flown by the test-only AI, the battle's experience on both games, and larger gifts and trades. Needs `coop-mac.sh bridge both full` |
| `burst` | One motion burst now, in both games: every frame for 4 s plus 15 pictures a second, saved with its measurements and a playback page. Set up the motion first (fly, follow, battle view), then run it |
| `bridge` | Sends one test verb to one game's bridge and prints the answer, for looking at a game by hand |

The copies default to `/Applications/Starsector.app` (host) and `~/Applications/Starsector-Guest.app`
(guest), the places `coop-mac.sh` uses. Pass `--host` and `--guest` for others. Either can also be a
folder of files someone sent you.

## 1. The mod side

The recorder is part of starsector-coop: two commits on top of `archon/rc9` (42ddc35), in
`starsector-coop-test-bot.bundle` and `patches/` next to this README. `coop-mac.sh install` builds
it like the rest of the mod. Without `-Dcoop.selftest` on the launch line it does nothing: no file,
no log line, no cost.

## 2. Turning the recorder on

Add one flag to each copy's launch line, next to the role flags:

- `-Dcoop.selftest=record` records only. Use it for any test evening.
- `-Dcoop.selftest=script` records and also runs a six-minute script, starting 20 seconds after the
  session goes live: the host turns on Archon mode, the host adds 1,234 credits and the guest spends
  567, each side gains 1,500 XP and one story point (the guest spends one), each sends 10 supplies,
  and the guest adds Reinforced Bulkheads to one non-flagship ship. Then the wallet and the rules are
  put back. XP, story points, supplies and the refit stay. **Use a throwaway campaign.**

Set it on each copy with `coop-mac.sh selftest APP record` (or `script`), and take it off again with
`coop-mac.sh selftest APP off` when you are done. `coop-mac.sh role` leaves the flag alone.
`sh coopbot.sh doctor` shows whether each copy has it.

Each copy writes `saves/common/coop_selftest_<run>_<n>.json.data` inside its own app (one run per
campaign load, a new file every ten minutes or at 600 KB, whichever comes first) and logs one line saying so.

## 3. A test evening

1. `sh coopbot.sh doctor`. Fix anything marked FAIL before starting.
2. Start both games yourself, host the lobby in one, join from the other.
3. Play. With `script`, leave both games running for seven minutes after the session goes live.
4. `sh coopbot.sh analyze`. It prints one line per check and the report's path. Exit code 0 means
   nothing failed. It finds each copy's `saves/common` from what is on disk (on a Mac,
   `<App>/saves/common`). If it finds nothing it lists every folder it tried, any recordings elsewhere
   in the app, and what the log says; `--host` and `--guest` also take a `saves/common` folder, with
   `--host-log` and `--guest-log` for the logs. It pairs the host's newest recording with the guest
   recording that ran at the same time.
5. For the full plan, `sh coopbot.sh checklist` (or `--rows 2,3,8-10` for some rows). Results are
   saved after every row, so you can stop with `q` and pick up later with `--rows`.

To send results instead of reading them: `sh coopbot.sh collect`, zip the folder it prints, send it.
Anyone can then run `sh coopbot.sh analyze --host <folder>/host --guest <folder>/guest`.

## 4. What `analyze` checks

| Check | Plan rows | Pass means |
| --- | --- | --- |
| session | setup | Both copies recorded the same live session, as host and guest |
| rules | 15 | Every rule change on the host reached the guest within 20 s; under Archon mode every covered rule is on and joint mode reads `CO_ADMIRALS` |
| treasury | 2, 3 | Wallets never differed by more than a credit (rounding) for longer than 20 s; each scripted purchase reached the other copy, the exact amount |
| xp | 6, 7 | Levels match; each scripted XP gain reached the other side once (not twice) |
| storypoints | 16 | Pools match; a point gained or spent counts once on both sides |
| follow | 8 | Whichever copy has Follow Partner on (either one) stayed within 700 units of the other, while the other moved, 90% of the time |
| exchange | 18 | Gifted supplies arrive; a gifted ship arrives with the same fit, D-mods and damage, without its officer |
| loadout | 19 | The host's copy of the guest's ships has the guest's own hullmods; the scripted refit shows up |
| battles | 7, 9, 14 | With the partner alongside and close, allied ships are on the field and both gain the same XP; with nobody near, no allies appear. A ship lost in the battle is named (a vanilla loss is not a failure), and the host's copy of the guest's fleet must drop it within 20 s |
| markets | 21-23 | Both copies list the same market owners and sizes, the player's base paired across ids |
| reload | 4 | After a save, quit and reload, the wallet did not grow by half (no second first-session merge). A new campaign in the next run is not counted as a reload |
| script | - | Every scripted step ran and both sides finished |
| host log, guest log | - | No desync, refusal, link drop, coop exception or failed tick lines |

It also lists the log lines that are a row's own evidence (rows 5, 9-13, 17-18, 20-21, 24-31) and
the lines that fail a row (an order refused, a market owner refused, a fingerprint mismatch).

A check that the recording cannot judge says **not seen** (Follow Partner never on, no battle) rather
than passing.

## 4b. Reviewing a two-Mac record-mode session

`sh coopbot.sh review <mac-A zip> <mac-B zip> [--at 21:40,21:55] [--out FOLDER]` reads both zips
(either order; the role comes from the logs, since each Mac's zip keeps its own game in `host/`),
turns each log's launch-relative milliseconds into Mac clock times, lines the guest Mac's clock up
with the host's at the shared handshake, and prints: the build each side ran, then per issue (#136,
#132, #139, #141, #142, #140) every line that bears on a suspect with its time and the nearest record
shot on each side, plus derived checks (lag spikes against the shot and digest timers, Follow Partner
stops from the state timeline, pauses that held both players). It only reads, and unpacks into a
temporary folder. What each line means and what goes in each issue comment:
`../research/PLAYTEST_LOG_REVIEW_CHECKLIST.md`. Never commit the zips or the output.

## 5. What stays with you

| Plan row | What | How the bot helps |
| --- | --- | --- |
| - | Starting both games, the lobby, the connect | `doctor` checks the setup first; the session check confirms it |
| 1 | Unit tests | You run `coop-mac.sh test`; `checklist --repo <starsector-coop>` reads the results |
| 8 | A click on the map steers the partner | The distance is checked |
| 9 | The banner and the stream hint | Allied ships are counted |
| 10 | Player 2 flies the partner's flagship | The flagship log line |
| 11 | Joint-command hotkeys obey | Order and refusal log lines |
| 13 | The recovery dialog | The recovery log line |
| 17 | Story points after a respec | The respec log line |
| 20 | The partner's tactical map | The map log line |
| 21-25 | Nexerelin | Market owners and sizes compared; needs Nexerelin on both and a long campaign |
| 28 | The AI core stays in the giver's cargo | Nothing |

## 6. Limits

- The timing checks assume both copies share one clock, which is true on one Mac. On two Macs they
  can be off by the gap between the clocks.
- Files are written every 15 seconds, and as a battle starts and every 15 seconds during it, so
  `analyze` sees up to 15 seconds less than you did (quitting loses the last few seconds), and
  `checklist` waits up to 20 seconds after each row for fresh files.
- A partner quitting to the menu on purpose is expected: the disconnect after it is not counted.
- A log is cut to the recording's own launch by the recorder's log line. Starsector rolls its log
  over when it grows large, so an old session's lines may be gone.
- The checks read numbers, not the screen. A wallet that matches in both recordings but shows wrong
  on screen would pass.
- The test plan rows come from `TEST_PLAN_MAC.md` or `INSTALL_AND_TEST.md` (whichever has more rows)
  in the current folder, next to this folder, or `--plan`; `coopbot/plan.md` is a fallback copy.

## 7. Options considered and not built

- **Driving the games from outside** (clicking, key presses, Accessibility). Dropped: the bot must
  not control the Mac. `drive` goes through the mod's own test bridge instead, which stays inside
  the two games.
- **Screenshots of the Mac's screen** (`screencapture`, Screen Recording permission). Dropped for the
  same reason: it would see every window. Each game reads back its own frame instead (the
  `screenshot` verb), which can only ever show that game.
- **Comparing save files.** The recordings cover the same state while the session runs, and a save is
  a 50 MB XML file that changes shape between game versions.
- **GitHub checks.** The mod cannot be built there without the game's jars, which must not be copied.
- **More offline simulations.** The mod's own unit tests already cover the logic; what is missing is
  the real engine, which only a real session shows.

## Tests

`python3 -m unittest discover -s tests -t .` runs 166 tests: made-up healthy and broken sessions
(lost purchase, double XP, stuck rules, a guest that falls behind, no allies, stock fit, wrong market
owner, lost supplies, failed step, early quit, story point counted twice), the checklist with scripted
answers, the doctor on fake app bundles, the commands end to end, and cases from the first real Mac
session (saves outside Contents, a copied host run inside the guest app, a one-credit rounding gap, a
partner quitting mid-battle, Java 9 stack traces) and the second (the host following the guest, a new
campaign after an old one, a ship lost before a retreat). `tests/test_drive.py` runs `drive` end to end
against two fake games behind real loopback sockets (`tests/fakebridge.py`): a healthy run, the host's
post-battle screens (recovery declined and the loot screen closed, victory text then Leave, the host's own
ship to recover left to the person, a loot screen that will not close, screens nobody closes), a host
window that stops running, a wrong token, a ship never handed over, step subsets, the guest moving
itself away before the teleport, the step and "your turn" lines each game is sent, screenshots at each
step and through the battle, the report zip, a driver that cannot take screenshots, a build from
before those verbs, the motion bursts (four scenes, Follow on only for its own, a build without bursts
moving no fleet, a window that stops drawing mid-burst) and the hand-run `burst` command.
`tests/test_campaign.py` runs the shared, trade and save steps against the same fakes, with one bug
planted at a time: experience that never reaches the other game, a rule turned off (the other wallet
must stay put), a ship gift that loses its D-mods, standings that never reach the guest, a host mission that never reaches the guest or never ends there, a guest trade
the host's shop never sees, a market in another system (reached by a jump), a bridge on the plain test
list, a host save the guest's log never pairs, the partner line under the coop HUD before and
after the teleport, and Listen in (a build without the `convo` verb, the rule off, a copy that never
fills, a suggestion that never lands, a copy Stop listening leaves open).
`tests/test_fullrun.py` runs `full` against the same fakes: a healthy test campaign with nobody deploying
or flying, the test-campaign question (no Terminal, yes, no, no answer, marked before), a partner on another
computer, a bridge without the full list and a game started before it was added, a missing ship variant,
separate wallets, a partner inventory view that never updates, knowledge that stays apart, a rule change the
guest never sees (and the rule put back after it, after `q`, and when it started off), a refit the guest's
copy never shows, an auto-deploy that fails, `--fly person`, battle experience the guest never gets, and
`coop-mac.sh testsave` on a stand-in app.
`tests/test_burst.py` checks the jerk measurements on made-up frames: steady motion, one frame off its
path, a slow frame at steady speed, a camera that follows, the frame after a picture, clamped frames
and the timeline's cursor rate.
`tests/test_review.py` runs `review` on two made-up `coop-mac.sh logs` zips (`tests/playtest_zips.py`,
no real log): roles from the logs in either order, Mac local time and the guest clock lined up, lag
spikes after the shots or after the digests, Follow Partner switched off, elsewhere and far, a pause
that held both, REC1-REC4 with a broken picture, a crash on a bare `Nex_` command, a build stamp from
a report, rolled logs, entries outside the zip's folder, noted times, and the command end to end.
