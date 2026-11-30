# Fork handoff: davidpryan/ssect_mod after the 2026-11-29/30 agent sweep

For whoever picks this fork up next: another Claude session, another agent, or a person.
Snapshot: **2026-11-30, fork `main` at `beea898`** (this file lands one commit later).
Open work lives in GitHub issues on **davidpryan/ssect_mod**; tracker
[#184](https://github.com/davidpryan/ssect_mod/issues/184) is the index. If this file and the issues
disagree, trust the issues.

`HANDOFF.md` is william's map of **whryan/ssect_mod** as it stood at `903047d` (2026-11-29). It is
still right about the project's rules, layout and build, but its open-work lists predate everything
below (fork #164 tracks bringing it up to date).

## In one minute

- **What the fork is.** whryan/ssect_mod `main` (`903047d`) plus:
  - 36 feature branches written for whryan's open issues #51–#149;
  - 55 PRs from a sweep of 25 agents, which closed 54 fork issues.
- **Build state.** `main` compiles against the Starsector **0.98.5a-RC9** game jars, and its JUnit suite passes: **6,669 tests, 0 failed**, 2 aborted (IPv6 spike tests; the sandbox has no IPv6), 1 skipped.
- **Game state.** **None of it has been run in a game.** Every change wrote its owed in-game checks into `starsector-coop/docs/ARCHON_TRACK.md`, under "Live checks still owed".
- **Upstream.** Nothing has been opened, commented on or merged on whryan/ssect_mod. The fork is ahead of upstream by about 135 commits and has not been offered back yet.
- **Open work.** About 75 open fork issues:
  - 9 are started, with branches and a "Handoff" comment;
  - 6 are decisions for william;
  - the rest are unclaimed, grouped by area in #184.

## What to do next, in order

1. **Finish PR #178** (fork #111): run the full suite, then merge it. Its targeted tests already pass, 41/41.
2. **Fix the security issues from R1.** They are cheap, and the defaults make them reachable from the internet (UPnP on, no password):
   - #85 (high): the agent bridge, when armed from the launcher, has no token, so a web page can drive it;
   - #95: a half-open replacement can close a live partner's connection;
   - #94: with no password, any LOBBY_HELLO during the reconnect wait takes the guest slot;
   - #93, #87, #96, #91, #167, #168;
   - #90 and #99, which already have untested branches.
3. **Pick up the other started branches** (section "Started work" below).
4. **Run the in-game checks.** `archon-coop/TWO_MAC_CHECK_SESSION.md` is one ordered two-Mac session of about 2 h 45 min, covering 106 checks for code that was on whryan's `main`. Its appendix and `ARCHON_TRACK.md` list the checks for everything merged on the fork.
   - Bring both `coop-mac.sh logs` zips back.
   - `coopbot review <macA.zip> <macB.zip>` (#144) sorts the findings by issue.
5. **Get william's answers** to the decisions below.
6. **Offer the fork back upstream.** Open PRs from this fork to whryan/ssect_mod, or ask william how he wants to take it. He reviews and merges there.

## Started work (each issue has a "Handoff" comment with a checklist and the test command)

| Issue | What | Branch / PR | State |
|---|---|---|---|
| #111 | Guest raids and bombardments reach the host's crisis listeners | PR #178 | Targeted tests 41/41; needs a full-suite run, then merge |
| #18 | Comm relay, nav buoy and sensor array hack or reset is not replicated | `claude/fork-18-objective-hack` | Passed before a main merge; merge `main` (keep every `CoopWorldDelta.Kind`), re-test, open a PR |
| #135 | A stale ally hold for a battle seen only through BATTLE_STATUS | `claude/fork-135-stale-allies` | Compiles; tests never ran |
| #90 | CREDITS_GRANT amount wrap | `claude/fork-90-credits-grant-range` | Written; not compiled |
| #99 | NPC_FLEET_SET allocates before inflating | `claude/fork-99-npc-set-alloc` | Written; not compiled |
| #110 | A guest's base kill does not lower the host's crisis meter | `claude/fork-110-guest-base-kill-crisis` | Written; not compiled; second half not started |
| #117 | A removed shared contact comes back from the partner's copy | `claude/fork-117-contact-removal` | One WIP commit; never compiled |
| #81 | Shipping disruption shows on the host's markets only | `claude/fork-81-shipping-disruption` | Logic and tests pass; not wired into the pump |
| #131 | Network jargon in player-facing text | none | Plan in the Handoff comment |

## Decisions only william can make

| Issue / doc | Question |
|---|---|
| #37 | Forward guest story choices that start machinery (League, Kanta, crisis deals) to the host, or keep them host-only? |
| #38 | What happens when both players run the same story mission? |
| #39 | Milestone story points and the Nexerelin stipend are paid once per player into the shared pool: keep, or pay once? |
| #66 | May the guest's pause key resume a pause the host's key started? |
| #179 | Should the host wait while the guest saves or is in a Simulator battle? |
| #130 | The guest cannot change session rules on Coop Options; that conflicts with "both players can do every action" |
| `starsector-coop/docs/PAUSE_SITUATIONS.md` | Six questions on which screens pause the partner (#145, #146) |
| `archon-coop/research/DECISION_113_REFIT_SIMULATOR.md` | May the partner join a refit Simulator battle? (recommendation: no, for now) |
| `archon-coop/research/COOP_FRICTION_REVIEW.md` | Ten open decisions and drafts A–O for follow-up issues (#149) |
| Notes from the merged branches (whryan issue numbers) | whryan#114: crash restore on by default? whryan#143: cap oversized cargo gifts? whryan#148: sign the Mac installer, pin library hashes? |

## What changed on the fork (where to read about it)

- **Every fork PR** closes a fork issue with the evidence, the fix, the verification and its owed checks: [closed issues](https://github.com/davidpryan/ssect_mod/issues?q=is%3Aissue+is%3Aclosed).
- **The 36 feature branches** (whryan #51–#149) each kept their own PR description in their commit message. `git log --merges 903047d..main` lists them.
- **Research and plans added:**
  - `archon-coop/research/COOP_FRICTION_REVIEW.md`: friction at each stage of play, compared with upstream.
  - `LIVE_CHECK_AUDIT_53_66.md` and `LIVE_CHECK_AUDIT_67_130.md`: every owed check against the code; stale pass texts corrected.
  - `BRIDGE_AUTOMATION_PLAN.md`: which hand checks the test bridge could run, and the verbs to build.
  - `CRASH_RECOVERY_STATUS.md`: the #107 cases table and merge order.
  - `STORY_OUTCOMES.md`: which story flags are shared.
  - `PLAYTEST_LOG_REVIEW_CHECKLIST.md`: what to look for in the playtest logs.
  - `DECISION_113_REFIT_SIMULATOR.md`.
- **New player tooling:**
  - Mac release zip with a double-click installer (`coop-mac.sh release`, #148);
  - `coop-mac.sh saves` (names the save to load);
  - `coopbot full` / `coop-mac.sh fulltest` (#59);
  - `coopbot review` (#144).

## How to build and test

- **On a Mac with the game:** `archon-coop/mac/coop-mac.sh install`, then `archon-coop/mac/coop-mac.sh test`.
- **In a sandbox where Maven Central is blocked:** `archon-coop/tools/rc9-sandbox/README.md`.
  - Copy the game's jars from `Starsector.app/Contents/Resources/Java` to a folder **outside** the checkout; never commit them.
  - Build JUnit 5 and FlatLaf from source over git.
  - Then run `rc9-test.sh <checkout> <workdir> [Classes]`. A full run is about 80 s on 2 CPUs.
- **Static guard:** `CoopEngineRulesStaticCheckTest` (#30) fails the build on the engine traps listed in `starsector-coop/CLAUDE.md`. Keep it green.
- **Wording:** report a pass as "compiled and unit-tested against the RC9 game jars", never as "tested in the game".

## How the sweep worked (to continue the same way)

- **Branches:** each agent had its own worktree and one branch per issue, `claude/fork-<issue>-<slug>`, cut from fork `main`. One issue per PR.
- **Before merging:** merge `main` into the branch (no force-push), run the RC9 suite, and allow no new failures. Then squash-merge into fork `main`; the PR body says `Closes #N`.
- **New issues:** search the fork's issues (state=all) first. Write `Found by:`, the evidence (file:line, a failing test or a trace), a proposed fix and "Done when".
- **The project rules still hold:** never commit game jars; both players can do every action (forward the guest's action to the host and run it once there); the AI never flies a player's ship outside a test run; owed in-game checks go in `ARCHON_TRACK.md`.
- **Merging:** the repo's `CLAUDE.md` says "Never merge a PR; william merges". On this fork the owner (David) asked agents to merge into the fork's `main`. On whryan/ssect_mod the rule stands.

## Known rough edges

- **Fork and upstream issue numbers are separate sequences.** "#140" in a code comment usually means whryan's issue; in this file and in #184, numbers are fork issues.
- **Duplicate live-check IDs in `ARCHON_TRACK.md`:** IN1–IN8, NX16/NX17, ST1–ST4, CG1, two rows numbered 45, and CR-B next to CR-B1/2 (#151). Renumber them before running a session from the table.
- **Docs written before the merges:** `CODEBASE_MAP.md`, `HANDOFF.md` and the roadmap describe `903047d` (#164).
- **Merged on a narrower test run:** a few late wrap-up PRs were merged with only targeted tests, for example #172, #175, #177 and #181. The full suite on `beea898` covers all of them and is green.
- **Stale branches:** `claude/B6-story-grace`, `claude/B6-contract-giver` and `claude/B6-story-parked` can be deleted. The session that made them was not permitted to.
- **Limits of the cloud sandbox:** the GitHub GraphQL API is blocked (use `gh api` REST), as are repository settings changes and branch deletes. The game jars came from the owner's Mac through the Claude desktop app's file bridge.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
