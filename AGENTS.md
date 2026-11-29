# Instructions for AI agents working in this repo

This file is for Codex, ChatGPT and any other coding agent. Claude reads `CLAUDE.md`, which says the
same things. If the two ever differ, `CONTRIBUTING.md` and `HANDOFF.md` win.

## What this is

Two-player Starsector co-op (the Archon track) for Starsector 0.98.5a-RC9:

- `starsector-coop/`: the mod (Java). Read `starsector-coop/CLAUDE.md` before changing anything in
  it. It lists engine rules that compile fine and crash in the game.
- `cooperative-combat/`: the paired combat fork.
- `archon-coop/`: guides, research, the Mac script (`archon-coop/mac/coop-mac.sh`) and the test
  runner (`archon-coop/test-bot/`).

## Start here

1. Read `HANDOFF.md`: current state, where the open work is, how to build and test.
2. Read `CONTRIBUTING.md`: the issue-first loop and the labels.
3. Pick an open issue labelled `for another agent`. Swap that label for `claimed: codex` (or your own
   name) and comment "Taking this" with your branch name.
4. Branch from `main`, build, run the unit tests, open a PR whose description says `Closes #N`.

## Hard rules

- Never merge a PR. The owner (william, `whryan`) reviews and merges.
- Never commit, push or attach the Starsector game jars, classes extracted from them, or game data.
  They are proprietary. The owner supplies them outside the repo for compiling.
- Every feature, fix or follow-up starts as a GitHub issue; its PR says `Closes #N`. Anything left
  over (a follow-up, an open decision, an in-game check nobody ran) becomes an issue too. Search the
  open issues before opening one.
- New in-game behaviour needs its in-game checks written down: in the "Live checks still owed" table
  of `starsector-coop/docs/ARCHON_TRACK.md` and in a `live-check` issue under tracker #52.
- Say exactly what was verified. "Compiled and unit-tested against the RC9 jars" is not "tested in
  the game". Never tick an in-game check you did not see pass on a current build.
- Both players can do every action. Forward a guest's action to the host and run it once there. Do
  not grey actions out for the guest or add host approval.
- The AI never flies a player's ship outside a test run. Every test tool sits behind its own `-D`
  flag and is listed in `coop.debug.CoopTestTools`.
- Test automation stays inside the game (the in-mod bridge on `127.0.0.1`). Do not ask for or use
  operating system keyboard, mouse or screen-recording control.
- On the owner's Mac, work only inside `/Users/whr2033/Documents/claude ss coopy`.
- Do not put `#` comments inside shell blocks written for the Mac; zsh passes them on as arguments.

## Build and test

See `HANDOFF.md`, "Build and test". In short: on a Mac with the game,
`archon-coop/mac/coop-mac.sh install` then `archon-coop/mac/coop-mac.sh test`. Without the game, the
mod compiles with `javac` against the game jars the owner supplies, and the tests run on the JUnit
console launcher. The runner's Python tests need nothing:
`cd archon-coop/test-bot && python3 -m unittest discover -s tests -t .`

## When you are running out of budget

Stop building. Push your branch, comment on each issue you hold with the state, the next steps and
the branch, open issues for anything only you know, and swap your claim label back to
`for another agent`. Details in `HANDOFF.md`.
