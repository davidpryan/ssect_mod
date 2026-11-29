# Claude Code handoff: build warnings and the expanded test runner

Prepared 2026-11-29 for william, for a new Claude Code desktop session on another machine.
GitHub issue comments and PR status take precedence over this snapshot.

## Where to start

- Repository: https://github.com/whryan/ssect_mod
- #105 implementation is finished in **PR #131**, left open for william. Do not rebuild it from scratch.
  Branch: `codex/issue-105-build-warnings`. Base when written: `93d6599` on `main`.
- **#59 has no new runner code, branch or PR from this session.** It was checked free and never claimed.
  PR #118 already merged all its game-side support. The full runner is still to write.
- Another chat owns **#99/#119**; a third owns **#111**. Recheck labels/comments before touching anything.
  Do not run/install/drive shared games concurrently with those chats.
- Test-suite findings are recorded on **#128**. No live checks passed in this session.

## Bring to the new machine

Source, task state and reviewable work are on GitHub. No local cache, build output, game jar, extracted
class, game data or save needs to be transferred for the coding handoff. The new machine needs GitHub
access and the usual Git/Python/JDK 17 tools to build. Ask william before installing tools.

For a real build william must identify a locally installed, legal **Starsector 0.98.5a-RC9** and the
approved workspace. Read its jars **in place** via `-PstarsectorCore`; never copy, commit, push or upload
them or extracted classes. On the original Mac the only approved game-jar directory was
`/Users/whr2033/Documents/claude ss coopy/Contents/Resources/Java`. That path is not assumed to exist
on the new machine. Never touch `/Applications` or `~/Applications`. Keep caches in the approved
workspace. Source review and Python fake-bridge work can proceed without game jars.

Read root `HANDOFF.md`, `AGENTS.md`, `CONTRIBUTING.md`, `README.md`, `starsector-coop/CLAUDE.md`,
`starsector-coop/docs/ARCHON_TRACK.md`, then **all comments** on #105, #59, #128 and PR #131.
Also read the test-run guides named by HANDOFF before working on the runner.

## First: inspect #105 / PR #131

PR: https://github.com/whryan/ssect_mod/pull/131

The code:

- `coopbot.buildcheck.installed` reads the installed `coop.jar` manifest without extracting it.
  CLI `coopbot buildcheck --installed <mod folder> --copy <name>` shares the existing `stale` rule.
- `coop-mac.sh check` calls that entry point, prints the installed stamp and warns with install/restart
  advice when mod code differs, the commit is unknown, or the jar stamp is unreadable.
- `CoopDesyncDialog.feedLine` names host and guest builds on connect rejection. Different builds
  already could not start a session; that safety remains. `CoopDesyncReason` prefers differing commits
  over version numbers and recognizes a forks-only mismatch too.
- The report ignore had already merged in root `.gitignore`. It was retained, regression tested, and
  the stale two-Mac guide advice to move ignored reports away was removed.
- BLD1-BLD4 are **unchecked** on #77 and in ARCHON_TRACK; the roadmap and root handoff were updated.

Do not merge PR #131. William reviews and merges. If it is still open, review/fix only actual findings
on its existing branch; take #59 on a fresh branch from current `main`, as william requested. #59
should not cherry-pick PR #131 wholesale or duplicate its fixes. Its runner can use the already merged
buildcheck module on `main`.

### Verification actually run

Compilation and packaging (real jars read in place):

- Requested Gradle `clean test build` compiled the mods, forks, launcher and tests. The test task failed
  with **6,057 tests, two failures, one skipped**. It is not a green full build.
- Focused Gradle `test --tests coop.ui.CoopDesyncReasonTest --tests coop.ui.CoopDesyncDialogTest build`
  succeeded: **67 tests, no failures/skips**; packaging succeeded.

Python:

- `python3 -B -m unittest tests.test_buildcheck`: **10 tests passed**.
- Full `python3 -B -m unittest discover -s tests -t .`: **148 tests, one failure**. Linux stand-in
  `starsector` and Windows stand-in `Starsector` share a temp root and collide on this case-insensitive
  volume (`test_install_layouts_are_recognised`).
- Shell syntax, git diff whitespace and the actual `check` command against a disposable stand-in app
  passed. Creating `coopbot-reports/stamp-check/report.md` left the committed checkout clean.

The two Gradle failures were in unchanged tests: bridge combat seam expected two replies but got
zero; launcher layout rejected excess vertical space on this Mac. #128 records them and asks for
baseline confirmation before changing production behavior. The focused build ran headless; the
initial full build did not. Fake-bridge tests and Gradle needed local socket permission outside the
execution sandbox. No real game was contacted.

Observed in-game results: **none**. No install/setup, game launch/control, bridge gameplay session,
or in-game screenshot was performed. Build outputs may contain intermediate local build stamps;
rebuild from a clean reviewed commit before live acceptance.

## Then: implement #59 on a fresh branch from main

Issue: https://github.com/whryan/ssect_mod/issues/59

Its 20:55 UTC handoff comment is the detailed implementation plan; the 21:01 UTC comment confirms
PR #118 merged. Read every later comment too. Verify the issue is still free, swap `for another agent`
for `claimed: claude`, and comment `Taking this` with your branch. Use a separate checkout and PR with
`Closes #59`. Never merge.

Remaining deliverables (none started by Codex):

- [ ] `coopbot/fullrun.py`, `FullRun(drive.Run)`; make step order/titles class attributes while preserving
  existing `drive` behavior. Full steps: mark test campaign, gated seeding, inventory/knowledge reads,
  rules off/on with restoration, seeded-ship refit visibility, auto-deploy battle, test-only guest AI,
  actual battle XP comparison, larger gifts/trades, save, evidence collection.
- [ ] CLI `coopbot full`, full report prefix, mark consent `ask|yes|no`, `--seed-credits`, `--fly ai|person`.
- [ ] `coop-mac.sh fulltest`, `bridge APP full` (`test,campaign,full`), and `testsave` making a clearly
  labelled copy without overwriting the player's original save. Keep existing drive/basic/on paths.
- [ ] Fake bridge full verbs and state; meaningful failure cases for every assertion, timeouts,
  refusal gates, option restoration and old game support; existing suite remains valid.
- [ ] `TEST_RUN_FULL.md`, runner README and guide links, ARCHON_TRACK owed-check rows, and a live-check
  issue under #52 (search before creating). Manual checks stay explicitly manual.
- [ ] Compile with the actual RC9 jars, run repo tests, report compilation/unit/live results separately.
  Resolve or clearly attribute #128 failures; do not silently exclude failed tests and claim green.
- [ ] Push and open the separate PR saying `Closes #59`. If stopping early, push partial work, document
  exact remaining tasks and tests on #59, and restore `for another agent`.

Safeguards: full verb list + same-computer partner + marked test campaign gate seeding. Restore the
host's original rule values after rule-off tests, including failures. Unsupported verbs are explicit
skips; missing evidence is never a pass. Automation uses only the in-game loopback bridge and capture.
AI may fly a player's ship only in test mode. `testoff` must clear all test flags. Before
`coop-mac.sh install` or `setup`, ask william, and coordinate sole use of shared game copies. Never
check an unobserved live row.

Manual areas still outside the planned runner: quit/reconnect, Wi-Fi loss, tactical-map orders,
Simulator/recovery UI, Nexerelin/colony screens, storage fees and hotkeys. Existing issues under
#52/#101 usually already cover these; do not duplicate them or take #99/#119.

## Original-machine commands and publication notes

Checkout: `/Users/whr2033/Documents/claude ss coopy/ssect_mod-codex-105`.
The unrelated `ssect_mod-reconnect` checkout belongs to the other chat.
JDK: `/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home`.
Gradle cache used: `/Users/whr2033/Documents/claude ss coopy/.gradle-codex-reconnect`.
Diagnostic logs (local only): `issue-105-gradle.log`, `issue-105-focused-gradle.log`,
`issue-105-python.log` under the approved parent folder. GitHub has their relevant result summaries.

On a new machine use its approved local paths rather than these original-machine paths. Equivalent
commands, from `starsector-coop/` and `archon-coop/test-bot/` respectively:

```sh
sh ./gradlew --no-daemon clean test build -PstarsectorCore="<approved RC9 jar directory>"
python3 -B -m unittest discover -s tests -t .
```

Set `GRADLE_USER_HOME` to a cache inside the approved workspace. For a headless test environment,
`JAVA_TOOL_OPTIONS='-Djava.awt.headless=true -Dcoop.spike.upnp=false'` was used for focused tests.
Do not use build scans or upload proprietary inputs.

CLI fetch worked on the original machine; CLI push lacked credentials. Publication used connected
GitHub create-tree/commit/branch tools, preserving executable mode, then verified that the remote git
tree matched the tested tree exactly. Prefer ordinary authenticated git push on the new machine if
available. PR branch history is authoritative; do not re-publish the old local commit under another PR.
