# Contributing

This repo is built mostly by Claude threads working for william, plus anyone william invites. Every
change follows the same short loop, so that work can be picked up by another person or agent from
GitHub alone.

## The loop: issue first, then a PR that closes it

1. **Open an issue first** for every feature, fix or follow-up, before writing code. Say:
   - **Goal**: what the player gets, in one or two sentences.
   - **Context**: the PRs, classes, wire messages, Coop Options rules and docs it touches, with
     paths, so a reader needs nothing else.
   - **Owed in-game checks**: what to do in the game and what passing looks like (log lines,
     feed lines, screens). Use the shape of the table in `starsector-coop/docs/ARCHON_TRACK.md`,
     "Live checks still owed".
2. **Open a PR whose description says `Closes #N`**, so merging it closes the issue. One issue per
   PR where possible; a PR that finishes several says `Closes #A, closes #B`.
3. **Anything left over becomes an issue too**: a follow-up you did not build, a decision still
   open, a live check nobody has run. Link it from the PR. Never leave it only in a chat, a memory
   note or a doc.
4. **william reviews and merges.** Never merge a PR yourself. Keep each PR open, conflict-free with
   `main` and tested until william merges it. The loop must not add any step for william beyond
   reviewing and merging.

Before opening an issue, search the open ones (`is:issue is:open`) so you do not open a duplicate;
comment on the existing one instead.

## Labels

| Label | For |
| --- | --- |
| `feature` | Something new for the players, or a gap to close |
| `bug` | Something that does not work as built or as documented |
| `live-check` | In-game checks owed for work already merged |
| `tracking` | An issue that groups others (for example #52, the live-check tracker) |
| `nexerelin` | Anything that only matters with Nexerelin installed |
| `networking` | The link, the streams and reconnects |
| `documentation` | Docs only |
| `for another agent` | Free to pick up; written to be picked up cold |
| `claimed: <who>` | Someone is on it (`claimed: claude`, `claimed: codex`, ...); the last comment says the state and the branch |

## Claiming and handing off

The two claim labels are for end-of-week handoffs between agents, not a routine step. Every open
issue carries one of them.

- To take an issue: swap `for another agent` for your own `claimed: <who>` label and comment
  "Taking this" with your branch name.
- **When your usage is close to its limit, stop building.** Push your branch even if it is half
  done. On each issue you hold, comment with what is done, what is left as a checklist, the branch
  and PR, and how to run the tests. Open issues for anything that exists only in your chat. Then
  swap your claim label back to `for another agent`.
- `HANDOFF.md` is the map for whoever picks the work up; fix its "In flight" table in your PR when
  it is wrong.

## Live checks

Most of the work on `main` is compiled and unit-tested against the 0.98.5a-RC9 game jars but has
not run in a real game. Each group of owed checks is a `live-check` issue under the tracker #52,
with every check and its pass text written out. To run them, follow
`archon-coop/TEST_GUIDE_ONE_MAC.md` and `archon-coop/TEST_GUIDE_TWO_MACS.md`. Tick a box when a
check passes; for a failure, comment with what you saw and both `starsector.log` excerpts, then open
a `bug` issue and link it.

When a PR adds new in-game behaviour, add its checks to the ARCHON_TRACK table and to the PR's issue
(or a new `live-check` issue under #52) in the same PR.

## Standing rules

- Never commit, push or attach the Starsector game jars, extracted game classes or game data. If
  you extract them in a checkout, keep them out of git.
- Target **Starsector 0.98.5a-RC9**. Nexerelin must match RC9 (0.12.3 or later).
- Both players can do every action. A guest's action that only the host's game can carry out is
  forwarded to the host and run once there; do not grey it out or add host approval.
- The mod is for real two-person play: the AI never flies a player's ship outside test runs, and a
  test tool sits behind its own `-D` flag and is listed by `CoopTestTools`.
- After every `git pull` on a test Mac, run `archon-coop/mac/coop-mac.sh install` for each game copy
  before testing. Never tick an in-game check from a run on an old build.
- `starsector-coop/CLAUDE.md` has the mod's own rules: canonical docs, engine traps, the roadmap and
  the codebase map.
