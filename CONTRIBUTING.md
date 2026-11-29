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
- `starsector-coop/CLAUDE.md` has the mod's own rules: canonical docs, engine traps, the roadmap and
  the codebase map.
