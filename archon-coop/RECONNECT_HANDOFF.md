# Claude Code handoff: Simulator keepalive and battle reconnect

Owner requested wrap-up on 2026-11-29 at 39% remaining shared usage. Everything needed to continue
is in GitHub. No game installation or live test was performed.

## Find the work

- Repository: https://github.com/whryan/ssect_mod
- Branch: `codex/issue-99-119-combat-reconnect`, from `main` at `93d6599`.
- Implementation issues: https://github.com/whryan/ssect_mod/issues/99 and
  https://github.com/whryan/ssect_mod/issues/119. Their final comments link the PR.
- Unrun live checks: https://github.com/whryan/ssect_mod/issues/130, linked from tracker #52.
- Existing Mac test failures: https://github.com/whryan/ssect_mod/issues/128.

Read root HANDOFF.md, AGENTS.md, CONTRIBUTING.md, then starsector-coop/CLAUDE.md and
starsector-coop/docs/ARCHON_TRACK.md. Read the PR discussion before making changes. Never merge;
william reviews and merges. For this handoff, continue the existing branch rather than rebuilding
the fix on a new branch. Verify its current claim labels and comment with the branch when taking it.

## What is implemented

- `CoopBattleBridge` pumps network controls even when its socket is disconnected. Real battles
  retain their campaign lifecycle; refit Simulator uses a separate maintenance callback.
- Important correction to the old issue plan: RC9 makes `isInCampaign()` false and
  `isInCampaignSim()` true in the campaign Simulator. Verified with `javap` against the supplied
  jars in place. The implementation uses the latter flag. No extracted game code was saved.
- Combat pump: per-frame transport budgets, drop/replacement detection before control dispatch,
  reconnect timer and resume request/accept/challenge handling, heartbeat replies and flushes.
- Campaign messages remain parked. Reliable messages before proof remain in the grace buffer;
  resume releases only the proven generation, in order, into the combat park. They apply only on
  return to campaign. Reconnect dialogs wait for the campaign screen to become available.
- Simulator sends `STALL_NOTICE` every five seconds, with a one-time local log and partner feed
  notice. It never starts a campaign battle or sends a campaign result. Existing paused-render
  fallback drives this too.
- Reconnect text names last known battle/save activity, or explicitly says the cause is unknown.
- Tests cover both roles across a three-minute battle and twenty-second outage, two fake peers
  exchanging actual resume messages, replacement sockets, foreign-generation refusal, order and
  exactly-once credit application, Simulator notices/pings, and the actual RC9 Simulator flags.

No change to Cooperative Combat, player-ship AI policy, test flags, or guide files. William has a
separate chat maintaining the guide. Its Part 1 step 6 currently closes the guest as a workaround;
that owner should update it after considering this PR and #130.

## Verification actually performed

- JDK 17; compiled main, forks and launcher against the supplied RC9 jars **in place**.
- Before edits: requested Gradle clean/test/build ran 6,056 tests, three failed, one skipped.
- After edits: 6,066 tests, the exact same three failures, one skipped. All 480 selected combat,
  reconnect, protocol and sandbox regressions passed; ten tests were added overall.
- Pre-existing failures: `CoopBridgeAccessTest.aBridgePumpedFromABattleAnswersOnlyCombatVerbs`,
  `CoopLauncherLayoutTest.bothRolesFitTheDefaultWindowAndShareTheSameLaunchBar`,
  `CoopLauncherProbeTest.anUnboundedRequestLineIsRefusedAndTheSocketClosed` (Mac socket reset).
  Details were added to #128. Do not describe the full suite as green.
- Roadmap generated with the repository's `roadmap_gen.js`; `git diff --check` passed.
- **Not done:** current-build SIM1 reproduction before the fix, any installation, any game launch,
  Simulator live checks, real two-computer reconnect checks. Every #130 checkbox is unticked.

## Build on the new machine

Ask william for the permitted working folder and locally supplied RC9 jar location on that machine.
Never obtain proprietary game jars from GitHub, copy them into the checkout, commit them, attach
them to an issue, or upload them. The old Mac used:

```
cd starsector-coop
env GRADLE_USER_HOME="/Users/whr2033/Documents/claude ss coopy/.gradle-codex-reconnect" sh ./gradlew clean test build -PstarsectorCore="/Users/whr2033/Documents/claude ss coopy/Contents/Resources/Java" --no-daemon
```

Use an allowed cache directory and substitute the new machine's locally supplied jar path. The
wrapper needs public Gradle/Maven downloads on a fresh machine and a local daemon socket even
with `--no-daemon`. Do not install a JDK or other tools without permission. The source checkout on
the old Mac is `/Users/whr2033/Documents/claude ss coopy/ssect_mod-reconnect`.

## Next steps

- [ ] Review the PR and resolve any review findings. Check latest main for conflicts, especially
  shared documentation; do not overwrite other chats' changes.
- [ ] Address #128 separately if its owner has not already done so; keep the baseline caveat until
  the full suite actually passes.
- [ ] Ask before any `coop-mac.sh install` or `setup`. On the old Mac never touch /Applications or
  ~/Applications; only the permitted game-folder copy may be read/edited. Coordinate with the
  other chats before using shared game processes or bridge ports.
- [ ] Run SIM1–SIM4 and CR-B1–CR-B2 from #130 on matching current builds, recording bridge state,
  both build stamps and both logs. In-game control/capture stays inside Starsector; no OS input or
  screen-recording permissions. Tick only observed passes; open bug issues for failures.
- [ ] Keep #113 (Simulator joining) and #114 (guest snapshot restoration) untouched without
  william's decisions. Other active chats cover #105/#59 and #111.
- [ ] Keep PR open and conflict-free for william. If handing off again, push state, update issue
  comments, and restore `for another agent` on unfinished issues.
