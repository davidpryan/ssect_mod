# Reviewing a recorded two-Mac playtest (issue #144)

How to read the two `coop-mac.sh logs` zips from a record-mode session
(`PLAY_AND_RECORD_TWO_MACS.md`) against the open issues, and what goes in each issue's comment. Written
for the first recorded session (2026-11-29, RC9) and meant for every later one.

**Never commit the zips, their contents or the review output.** They hold game data and william's
campaign. Keep them outside the checkout (for example `~/Desktop/coop-logs/`), or in `playtest-logs/`,
which `.gitignore` leaves out. Quote only the few lines an issue needs.

## 1. Run the review (one command)

```sh
cd archon-coop/test-bot
sh coopbot.sh review ~/Desktop/coop-logs/<mac-A zip> ~/Desktop/coop-logs/<mac-B zip> \
   --at 21:40,21:55 --out ~/Desktop/coop-logs/review
```

- Give both zips, in either order. Each Mac's zip keeps its own game in `collected-<time>/host/` (the
  guest Mac runs `/Applications/Starsector.app` too) next to an empty `guest/`, so `review` decides
  host and guest from what the logs and timelines say (`Coop net HOST`/`Coop net GUEST` lines,
  `Coop TCP host listening`/`Coop TCP guest connected`, the timeline's `role`), never from the folder.
- `--at` takes the times william wrote down (Mac clock, `HH:MM` or `HH:MM:SS`, repeat or comma-separate):
  it lists every pattern line and warning within 2 minutes on both sides, and the record shot
  nearest to each time on each side.
- `--utc-offset -8` sets the Macs' zone when it cannot be worked out (it normally comes from the zip's
  file times of the record shots against their log lines).
- `--show 0` prints every match instead of the first four and the last; `--out` also writes
  `review.txt` and `review.json` (all matches, with file and line numbers).
- It only reads; the zips are unpacked into a temporary folder that is removed afterwards.

The output has one block per issue below, in this order: what was read, the build each side ran,
#136, #132, #139, #141, #142, #140, other problem lines, then the noted times.

## 2. Lining the two logs up

`starsector.log` lines start with the **milliseconds since that launch** (log4j `%r`), not a clock
time, so the two logs cannot be compared by eye. `review` converts them:

| Step | How |
| --- | --- |
| Split into launches | A new launch starts at `Starting Starsector` or where the counter goes back. Rolled logs (`starsector.log.1`, `.2`, ...) are read oldest first |
| Wall clock per launch | The anchor is `Coop selftest record on: writing saves/common/coop_selftest_<epoch ms>_0.data`: the epoch is taken in the same frame as the line, so `wall = epoch - ms + line ms`. Without it, `Coop record mode on (run <epoch ms>)` (taken a little earlier, at class load). A launch with neither shows `launch N +s`; it had record mode off |
| Mac local time | Zip entries keep local time with no zone. Shots with both a log line (`Coop record shot N (campaign)`) and a zip time give the zone, rounded to 15 minutes |
| The two Macs' clocks | Both logs log `Coop handshake accepted sessionId=<id>` for the same session within one trip over the network. The guest-minus-host gap is printed; from 1 s up, guest times are shifted onto the host's clock everywhere in the output |
| Screenshots | `record-shots/coop_rec_<run>_<NNNN>.jpg`: `<run>` is the launch's `Coop record mode on (run ...)` id, `NNNN` the `Coop record shot NNNN` line. Every match prints the nearest picture on each side (within 90 s) and how far off it is |

Pictures come once a minute on the map and every 20 s in battle (only the newest 300 per launch are
kept), so a picture can be up to 30 s from what it is meant to show.

## 3. Build each side ran (put this in every issue comment)

**The log on main does not name the commit.** `CoopBuildInfo.GIT_COMMIT` goes into the handshake
manifest and the bridge's `hello`, never into `starsector.log`. What the review can still say:

| Evidence | Meaning |
| --- | --- |
| Both logs share a `Coop handshake accepted sessionId=<id>` | The handshake compares `coopGitCommit` (with `-dirty`), `coopForksBuild` and the enabled mods, so both Macs ran the same build string. It does not say which commit, or whether it is older than main |
| `Coop handshake rejected` with `coopGitCommit: host=<a> guest=<b>` | The two Macs ran different builds; both commits are named. `review` checks each against this checkout |
| A drive report or manifest in the zip with `"build": "0.2.2 <commit>[-dirty]"` or `Coop-Git-Commit:` | That build, checked against this checkout (`buildcheck.stale`: how many commits behind, and whether the mod's code changed since) |
| `-dirty` in any of them | Built from a changed checkout (a stray `.DS_Store` or `coopbot-reports/` is enough). Say so in the comment: the build is not exactly any commit |
| `Starting Starsector <version>`, `Coop game version check: mod built for <a>, game is <b>` | The game version (must be 0.98.5a-RC9) |

When no stamp is found, take the commit from william's `git log -1 --oneline` note and say in each
comment that it comes from the note, not from the log. A follow-up issue for a `Coop build <version>
<commit>` line at launch is worth opening (search first); `review` already looks for that line.

## 4. Per issue

Side: **H** host Mac, **G** guest Mac, **both**. `(#139 build)` and similar mark lines that only exist
once that issue's branch is merged and installed; on an older build their absence says nothing.

### #136 / PR #137: does the game load on this build, with or without Nexerelin

| Suspect / question | Lines (regex) | Side | Confirms | Rules out |
| --- | --- | --- | --- | --- |
| Bare `Nex_` command in `rules.csv` (crash at launch) | `Command \[Nex_\w+\] not found` | both | Present and no campaign loaded after it: the build predates PR #137 | Absent with Nexerelin off and a campaign loaded |
| PR #137's guard running with Nexerelin off | `Nexerelin command \S+ not found for`, `Coop rules command failed in` | both | A forwarded row fired without Nexerelin and was skipped (expected, harmless); a `failed` line is a bug | - |
| Was Nexerelin on | any line with an `exerelin.` class; `Nexerelin is enabled but` | both | Nexerelin loaded on that side (the handshake makes both sides alike) | No `exerelin.` line: off |
| Did the campaign load | `Coop record mode on \(run`, `Coop selftest \w+ on: writing`, `Coop handshake accepted` | both | Loaded (record mode logs on every game load); a session went live | - |

`review` prints one verdict per side: Nexerelin loaded or not, loaded a campaign / crashed on a bare
`Nex_` command. Comment on #136 (closed) only if it crashed; otherwise note "loads with/without
Nexerelin on <build>" in the #144 summary.

### #132: record mode REC1-REC4

| Check | Lines / files | Side | Pass | Fail |
| --- | --- | --- | --- | --- |
| REC1 logging | `Coop record mode on \(run <id>\)`; DEBUG lines from `coop.*` loggers after it | both | The line, and coop DEBUG lines | No DEBUG lines: the game sets per-logger levels, so `CoopRecordMode.onGameLoad` must raise them another way (#132 comment). `Coop record mode could not raise the log level` |
| REC2 shots | `Coop record shot N \((campaign\|battle)\)`; files in `record-shots/` | both | About 60 s apart on the map, 20 s in battle; every logged shot has its file | Spacing off, `Coop record shot in <where> <state>` (debug: a shot not taken), `Coop record mode could not write shot` |
| REC3 cost | `Coop record shot N (...), <KB> KB written in <ms> ms` and `... KB in <ms> ms` (#139 build); the #139 block's "spikes near a record shot" | both | Single-digit to ~30 ms, no spike after each shot | Spikes line up with shots (see #139 suspect 2) |
| REC4 the zip | `host/record-shots/*.jpg` | both | Each file starts `FF D8` and ends `FF D9` | Broken files are named |

### #139: guest view jerky after join, recurring lag spikes

Start with the split test from the issue: is the spike period 60 s (suspects 2 and 3), and do spikes
stop with record mode off (suspect 2). `review` counts, per side, spike lines near a record shot
(within 1.5 s; a frame-profile line covers the 5 s before it), near a digest run, and how many
spike-to-spike spacings are 55-65 s.

Spike lines: `Coop record hitch: <ms> ms between campaign frames ...; last record job: <job> <ms> ms
ago[; in the join window]` (#139 build, record mode only) and `Coop frame profile window=... over33ms=<n>
... frameMax=<ms>ms` with n > 0 (record mode on the #139 build, or `-Dcoop.debug.frameProfile` on any
build). **On a build without either there is no spike line at all**: use william's noted times (`--at`)
and the shot/digest times printed for each side.

| Suspect | Lines (regex) | Side | Confirms | Rules out |
| --- | --- | --- | --- | --- |
| 1. Initial full sync on join | `Coop handshake accepted sessionId=` (both); `Coop TCP guest connected to` (G); the count of `Coop net GUEST inbound` lines in the 30 s after the guest's handshake (printed, with the busiest second); `Coop spread a busy inbound drain over N frames` (#139 build) | G mainly | Spikes or noted jerkiness in the first ~30 s after the join, with a large inbound burst, then calm | Jerkiness continues well after the burst has drained |
| 2. Record-mode screenshots | `Coop record shot N` (both), `last record job: shot <small> ms ago` in a hitch line | the jerky side (G) | Most spikes within 1.5 s of that side's own shot, ~60 s apart (20 s in battle); a side with record mode off has none | Spikes off the shot times, or as many with record mode off |
| 3. Once-a-minute `STATE_DIGEST` | `Coop net GUEST inbound STATE_DIGEST` (G; the host's send has no log line, so the guest's arrival times stand for both sides, shifted onto the host's clock), `Coop net HOST inbound STATE_REPAIR` (H) and `Coop state check: ...` (repairs resend state), `Coop state check timing: host digest\|guest compare in <ms> ms` (#139 build) | G compares, H builds | Spikes within 1.5 s of digest runs, or right after a repair | Spikes off the digest cadence; no repair near them |
| 4. Wi-Fi jitter on the 20 Hz stream | `Coop interpolation delay -> <ms> ms (peer <hz> Hz, jitter sigma <ms> ms)`, `Coop state stream cadence -> ... reason=... rttP50=`, `Coop announced a local stall` / `Coop partner announced a stall`, `Coop (host\|guest) link died`, `Coop peer disconnected`, `Coop TCP holding session traffic`, `Coop clock unpaused snap` (G) | G | Spikes cluster around jitter/cadence/link lines, independent of the 60 s timers | Steady interpolation delay and cadence through the spikes |

Comment on #139 with: the build, per-side spike counts and the near-shot / near-digest / 55-65 s
numbers, the join burst line, and which suspects the numbers point at or rule out. If the build has
no spike lines, say so and ask for a record-mode session on the #139 build.

### #141: Follow Partner stops or loses the partner

On main there is **no Follow Partner log line** except its failures; the evidence is the state
timeline, which record mode keeps (a sample every 2 s with `loc`, `x`, `y` and
`abilities.coop_follow.active`). `review` pairs the follower's samples with the partner's (on one
clock) and lists:

- **switched off**: the follower's `coop_follow` went from on to off (suspect 3: the ability
  deactivated itself, unless the player turned it off);
- **elsewhere**: on, but the two fleets in different locations for 4 s or more (suspect 1: a jump;
  expected on main, followed on the #141 build);
- **far**: on, same location, more than 1,000 units apart for 10 s or more, with how far each fleet
  moved (follower not moving while the partner moves away = it stopped following).

For each event it prints the lines below from both logs in the 15 s before it, and the nearest
pictures.

| Suspect | Lines (regex) | Side | Confirms | Rules out |
| --- | --- | --- | --- | --- |
| 1. Partner jumped | an "elsewhere" event; `Coop mirror fleet moved to location <id>` | follower | The stop starts with a location change | Both stayed in one location |
| 2. `findPartner` null while in the same location | a "far" event in one location with no jump; just before it `Coop mirror roster rebuilt`, `Coop put mirror .* back out`, `Coop orphan mirror sweep`, `Coop player mirror kept its last roster`, `Coop state check: .*repair`, `Coop teleport: ` | follower | A mirror rebuild/repair/teleport right before the stop | None of these near any stop |
| 3. Ability turned itself off | a "switched off" event; `Coop follow-partner (frame\|stop) failed`; `Coop ABILITY_ACTIVATE \(world\)` (transponder, burn), `Coop join: offering battle`, `Coop ally mirror pulled into a battle`, `Coop selftest battle census` | follower | Off right after a battle, dialog, ability clash or failure line | Stays on through the stop |
| 4. Wi-Fi lag moves the partner | the #139 block's link lines at the same time; big partner position steps in the timeline | both | Stop coincides with jitter or link trouble | Smooth partner positions |
| (#141 build) jumps followed | `Coop Follow Partner jumped after the partner via <how> <label>`, `Coop Follow Partner <NOTICE> toward <where>` (not enough fuel, gate locked, no route, click, failed jump) | follower | The jump was followed / why not | - |

Ask william whether he turned Follow Partner off himself at the "switched off" times.

### #142: menus and quick actions pause both players

From both timelines (`paused` every 2 s) `review` counts paused stretches: host alone, guest alone,
both together; and for each "both" stretch names the cause it can see:

| Cause | Lines (regex) | Side |
| --- | --- | --- |
| Guest opened a screen (PR #35's screen pause: the host cannot override it) | `Coop guest pause intent applied source=SCREEN paused=true` within 4 s before | H |
| Guest pressed pause (manual: stays shared by design) | `Coop guest pause intent applied source=KEY paused=true` | H |
| Host opened a screen (#142 build) | `Coop host opened <situation>; the partner's game keeps running`, `Coop host: the clock did not advance under ...`, `Coop host: the game re-paused itself ...` | H |
| Host side otherwise (host's own screen, dialog, pause key or vanilla auto-pause: the host's pause rides `TIME_SNAPSHOT`, which is not logged) | no intent line; the host's stretch starts first | H |
| Clock cross-check | `Coop clock drift: median=... hostPaused=<b> guestPaused=<b>` (diagnostics interval) | G |

On a build before #142, a personal menu or a quick action on either side should show as **both**
(that is the bug); after #142 they should show as **one side alone**, and only a pause key press
should hold both. Two-second sampling misses pauses shorter than about 2 s (a quick jump
confirmation): use the pictures and william's notes for those. Comment with the counts, the cause
split and the longest "both" stretches with their pictures.

### #140: intel not shared between players

**No log line lists the game's `IntelManager`**, so a missing entry cannot be found in the logs.
What the logs show is that the already-shared paths ran:

| Path | Lines (regex) | Side |
| --- | --- | --- |
| Missions and host bounties (PR #40, #10) | `Coop sent MISSION_SET missions=<n>[ intel=<n>]`, `Coop received MISSION_SET missions=<n>[ intel=<n>]`, `Coop reconciled the partner's (missions\|intel)`, `Coop (sent\|received) BOUNTY_SET bounties=<n>` | both |
| Contacts and knowledge (PR #37) | `Coop KNOWLEDGE_SET applied <summary>` | G |
| Crisis meter (PR #42) | `Coop crisis meter...` | G |
| Failures | `Coop partner intel entry failed`, `Coop could not read one (mission\|intel entry) for sharing`, `Coop session intel page failed` | both |
| (#140 build) the rest of the intel | the `intel=<n>` counts above, `alreadyHere=<n>` | both |

Then compare the intel screen in the two record shots nearest william's noted time (`--at`): same
tab, an entry on one side and not the other. Name the entry's category (reports/news, event intel,
market/colony, discoveries, faction notices, Nexerelin) in the #140 comment; a mismatch in an
already-shared path above is a bug in that path, not the new gap.

## 5. Anything else

The "Other problem lines" block is `logscan`'s list (desyncs, refusals, link drops, coop exceptions,
failed ticks) per side. For each one not explained by the issues above: search open issues, then
open a new one with the build, the time, the side, the two or three log lines and the picture name
(not the picture itself unless william agrees).

## 6. Done when

- Each of #139, #140, #141, #142 and #132 has a comment: the build (and where it came from), the
  times compared, which suspects the lines confirm or rule out, and what is still owed.
- New problems have their own issues (duplicates checked).
- #144 has a short summary comment linking those.
