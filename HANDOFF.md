# Handoff: where the project stands and how to pick it up

> **On the davidpryan/ssect_mod fork, read `FORK_HANDOFF.md` first.** It describes the fork's state after the 2026-11-29/30 agent sweep (~135 commits past the `903047d` this file describes) and links tracker issue #184.

For any agent or person taking over: another Claude session, ChatGPT / Codex, or a human. GitHub
issues are the source of truth for open work. This file is the map to them. Snapshot date:
**2026-11-29, 21:05 UTC**. If it is older than a few days, trust the issues over this file.

To move the whole project to a different tool or account, read
`archon-coop/MOVE_TO_ANOTHER_AGENT.md` first. For the current #105/#59 transfer to Claude Code on
a new machine, read `archon-coop/CLAUDE_CODE_HANDOFF_105_59.md` on PR #131's branch; the latest issue
comments link it even before william merges that PR.

## In one minute

- **What it is.** Two-player Starsector co-op for 0.98.5a-RC9: two fleets, one faction, shared
  wallet, XP, story points, colonies and clock, joint battles. `starsector-coop/` is the mod,
  `cooperative-combat/` the paired combat fork, `archon-coop/` the guides, research and test tools.
- **State.** Everything on `main` compiles and passes its unit tests against the RC9 game jars.
  Almost none of it has been confirmed in a real two-player game. The owed in-game checks are
  written out as issues under tracker **#52**.
- **Owner.** william (`whryan`) reviews and merges every PR. Agents never merge.
- **How work moves.** An issue first, then a PR that says `Closes #N`. See `CONTRIBUTING.md`.

## Read these, in this order

1. `README.md`: what the repo holds.
2. `CONTRIBUTING.md`: the issue-first loop, the labels, the standing rules.
3. This file.
4. `starsector-coop/CLAUDE.md`: the mod's own rules and the engine traps that compile fine and
   crash in the game. Its build commands are the upstream Windows ones; for this repo use the
   section "Build and test" below.
5. `starsector-coop/docs/CODEBASE_MAP.md` (orientation) and
   `starsector-coop/docs/ARCHON_TRACK.md` (the Archon design and the "Live checks still owed" table).
6. For test work: `archon-coop/TEST_RUN.md`, `archon-coop/TEST_GUIDE_ONE_MAC.md`,
   `archon-coop/TEST_GUIDE_TWO_MACS.md`, `archon-coop/test-bot/README.md`.

## Where the work is

Open issues: <https://github.com/whryan/ssect_mod/issues>. Every open issue carries one of two
claim labels (see "Claiming an issue" below):

- [`for another agent`](https://github.com/whryan/ssect_mod/issues?q=is%3Aissue+is%3Aopen+label%3A%22for+another+agent%22):
  free to pick up, written to be picked up cold.
- [`claimed: claude`](https://github.com/whryan/ssect_mod/issues?q=is%3Aissue+is%3Aopen+label%3A%22claimed%3A+claude%22):
  a Claude thread is working on it. Its last comment says the state and the branch. None at the
  snapshot date.

Three parent issues group most of it:

| Tracker | What it groups |
| --- | --- |
| **#52** Run the in-game checks owed for merged work | 29 `live-check` issues (#53 to #79, #96, #100, #117, #125), each with every check and its pass text |
| **#101** The test bridge runs every check that is done by hand today | The long-term test automation goal; #59 (expanded run), #105 |
| **#107** Recover cleanly from crashes, freezes and link drops | Crash and reconnect work; sub-issues #110, #112, #114, #115, #116, #119, #120, with #99 related |

Other open work by area:

- **Guest gaps** (things only the host's game does right): #51, #80, #81, #93, #94, #95, #111.
- **Nexerelin:** #82, #83.
- **Small features:** #84, #85. **Bugs:** #86. **Networking leftovers:** #87.
- **A decision for william:** #113 (may the partner join a refit Simulator battle?).

## In flight and ready for handoff

The #99/#119 reconnect implementation is on `codex/issue-99-119-combat-reconnect`, based on
`main` at `93d6599`. Its PR and issue comments are the handoff record; see
`archon-coop/RECONNECT_HANDOFF.md` on that branch. The owner requested a handoff to Claude Code on
a new machine. In-game checks remain unrun in #130. Other chats own automation/build warnings and
abandoned-station storage; check live issue labels before taking anything.

## Work ownership after the snapshot

The initial snapshot had no work in flight; check current issue labels and comments before claiming.
#111 has a fix on `codex/111-abandoned-station-storage`, with live checks in #129 under #52 and a
new-machine handoff in `archon-coop/features/abandoned-station-storage/HANDOFF.md`. Other chats own
#99/#119 and may own #105/#59; the #111 agent must stay out of that work. New work starts from
`main`; an agent continuing #111 uses its existing branch after checking the PR and latest comments.

## Work in flight after the snapshot

The snapshot below has been superseded by active Codex chats. #105 is ready for review in
PR #131, `codex/issue-105-build-warnings` (separate checkout); its claim is released for handoff.
#59 is still free and untouched; the next Claude Code session should claim it and start from `main`. Another
chat owns #99/#119, and a third owns #111. Consult current issue labels and comments before claiming
anything. Never install or drive the shared games concurrently; ask william before install/setup.

Where the most recent work stopped:

| Issue | Where it stopped | Start from |
| --- | --- | --- |
| #59 expanded test run | The game side merged in PR #118 (full verb list, test-campaign mark and seeding, auto-deploy in the test battle). The new runner (`coopbot full`, `coop-mac.sh fulltest`) is **not written**; the plan is on #59 | `main` |
| #105 build identity warnings | Remaining warning built on `codex/issue-105-build-warnings`: `check` shares the runner comparison, connect feed names both mismatched builds. Reports were already ignored; regression checked. Live checks BLD1-BLD4 remain on #77. Full-suite Mac baseline failures recorded in #128 | PR branch from `main` |
| #99 / #119 Simulator keepalive and combat reconnect | Implemented, compiled and regression-tested; full RC9 suite has the same three pre-existing Mac failures tracked in #128. No installation or game run. Guide edits belong to william's other chat. Live checks: #130 | `codex/issue-99-119-combat-reconnect` |
| #107 crash recovery | Code read and the cases table filled in on #107; gaps are its sub-issues #110, #112, #114, #115, #116, #119, #120, live checks #117; **nothing built** | `main` |
| #111 guest storage at the abandoned station is lost | Entity-only lookup confirmed by RC9 source/bytecode inspection; fix and regression tests on the branch. No current-game reproduction or live pass; AS1–AS7 in #129. Host remains canonical; recover known guest-only items from backed-up saves before connecting | `codex/111-abandoned-station-storage` |

Merged on 2026-11-29 and **never run in a game**. Each has its checks written out:

| PR | What | Checks |
| --- | --- | --- |
| #118 | Test runner fixes (closed #104, #106), old-build warning, game side of #59 | #125 (FT1 to FT8, RUN3, LOG2) |
| #109 | View check waits for a real Simulator battle; report in the logs zip (closed #98) | #53, plus VC2a and VC3a written in the closed #98 |
| #122 | Test guides: install in the pull block, view check with the guest closed (closed #103) | the guide's own steps, on a current build |
| #102 | Hidden bases in one place; guest support fleets | #100 |
| #97 | Salvage site guardians and repairs; NPC fleets talk to the guest | #96 |

Keep this section true: when your PR merges, its row goes; when you stop, your row says where.

## The test run of 2026-11-29: read before trusting any result

william ran `coop-mac.sh drive` and some hand checks on one Mac. Three things to know:

1. **Both games ran an old mod build** (`5973f6d`, PR #31, 91 commits behind `main`), because the
   guide did not say to reinstall after `git pull`. Issue #105. Nothing under #52 may be ticked from
   that run. After every `git pull`, run `coop-mac.sh install` for each copy.
2. Problems found, each with its issue. Fixed and merged the same day, not yet run in a game: #98
   (view check ran in the wrong battle), #104 (runner needed hand clicks and lost a ship), #106
   (screenshots missing from the logs zip). Still open: #99 (Simulator drops the link), #111
   (abandoned station storage), #107 (the reconnect was never answered and "Give up" dropped 7
   credit grants).
3. #99 and #111 were diagnosed from the old build's logs plus a reading of `main`. Neither has been
   reproduced on a current build.

## Build and test

**On a Mac with the game** (william's setup; two copies of the game on one Mac):

```
archon-coop/mac/coop-mac.sh install
archon-coop/mac/coop-mac.sh test
archon-coop/mac/coop-mac.sh drive
archon-coop/mac/coop-mac.sh logs
archon-coop/mac/coop-mac.sh testoff
```

`install` builds both mods and installs them into the host copy and the guest copy; `test` runs the
unit tests against that game's jars; `drive` runs the semi-automated two-window test through the
in-mod bridge and writes `coopbot-reports/drive-<time>.zip`; `logs` zips both logs onto the Desktop;
`testoff` removes every test-only launch flag. `coop-mac.sh help` lists the rest. Do not put `#`
comments in shell blocks meant for the Mac: zsh passes them on as arguments.

**In a cloud container with no game install** (how most of this repo was built):

- The game jars are needed to compile. They are proprietary and are **not in this repo**. In
  william's Claude project they are at `/mnt/project-files/private-game-jars/rc9-jars.zip`. Unzip
  them into a scratch folder outside the checkout.
- Compile `starsector-coop/src/main/java`, `src/launcher/java` and `forks/` with `javac`, with every
  jar except the `*-sources` ones on `-cp`. Compile the tests the same way plus
  `junit-platform-console-standalone` (1.10.3 from Maven Central).
- Leave out `CoopLightDeferredEngagementTest` (it extends a forked class that the real jar shadows).
- Run with `-Djava.awt.headless=true -Dcoop.spike.upnp=false` and `--add-opens` for
  `java.base/java.util`, `java.base/java.lang`, `java.base/java.lang.reflect`, `java.base/java.text`,
  `java.desktop/java.awt`, `java.desktop/java.awt.font`. Without the opens about 20 XStream tests
  fail in the runner, not in the code.
- Expect roughly 5,900 tests, 0 failed, a handful aborted (IPv6). Report such a result as "compiled
  and unit-tested against the RC9 game jars", never as "tested in the game".
- Without the jars: compile against the public 0.98a API source
  (`github.com/jaghaimo/starsector-api`) plus small shims for the RC9-only methods. It works but a
  few tests fail on the shim; prefer the jars.
- The runner's own tests need no game: `cd archon-coop/test-bot && python3 -m unittest discover -s tests -t .`

The skills in `archon-coop/skills/` describe adding a shared feature, joint battles and the Mac
build in more detail.

## Rules

From william. They are not up for reinterpretation.

1. **Never merge a PR.** Keep it open, tested and conflict-free with `main`; william merges.
2. **Never commit, push or attach the game jars**, classes extracted from them, or game data. If you
   unzip them in a checkout, add them to `.gitignore` first.
3. **On william's Mac, read and write only inside `/Users/whr2033/Documents/claude ss coopy`** (a
   copy of the game folders). Never touch `/Applications/Starsector.app` or anything else outside
   that folder.
4. **The AI never flies a player's ship in real play.** Only in a test run, with the bridge or the
   runner on. An idle ship sits still.
5. **Test automation stays inside Starsector**: the in-mod loopback bridge and the in-mod
   screenshot. No macOS keyboard, mouse, Accessibility or Screen Recording permissions.
6. **Both players can do every action.** A guest action only the host's game can carry out is
   forwarded to the host and run once there. No host-only greying out, no host approval.
7. **Issue first.** Every feature, fix or follow-up is an issue before it is code; the PR says
   `Closes #N`; leftovers and owed in-game checks become issues.
8. Target Starsector **0.98.5a-RC9**; Nexerelin 0.12.3 or later.
9. Give estimates in agent working time, not human weeks.
10. Do not put william's email address or other personal details into requests to outside services.

## Claiming an issue

The claim labels exist for end-of-week handoffs, when a Claude session is running out of usage and
another agent picks the work up. They are not a routine step.

- `for another agent`: nobody is on it. To take it, remove that label and add your own claim label
  (`claimed: claude`, `claimed: codex`, `claimed: <your name>`), and comment "Taking this" with your
  branch name.
- `claimed: <who>`: someone is on it. Read the last comment for the state. If the claim is stale (no
  comment or push for a day, and william says the session is out of usage), comment that you are
  taking over, continue from the named branch, and swap the label.
- A new issue gets one of the two when it is opened.

## When your usage is running out

william's rule: when you are close to a usage limit, **stop building and write things down**.

1. Push your branch, even if the work is half done.
2. On each issue you hold, comment with: what is done, what is left as a checklist, the branch and
   PR, how to run the tests, and anything you learned that is not in the code.
3. Open issues for anything that exists only in your head or your chat.
4. Swap `claimed: <you>` for `for another agent` on everything you cannot finish.
5. If the "In flight" table above is now wrong, fix it in your PR.
