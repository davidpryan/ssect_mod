# Issue #111: handoff to Claude Code on a new machine

Prepared 2026-11-29 for william. Scope: **#111 only**. Code is ready for PR review; live checks
remain unrun. The issue's latest comment links the PR and final commit. Never merge it yourself.

## Start from GitHub

- Repository: https://github.com/whryan/ssect_mod
- Fix: https://github.com/whryan/ssect_mod/issues/111
- Branch: `codex/111-abandoned-station-storage`, cut from main `93d6599`.
- Owed live checks: https://github.com/whryan/ssect_mod/issues/129, under #52. AS1–AS7 are all unchecked.
- Read root `HANDOFF.md`, `AGENTS.md`, `CONTRIBUTING.md`, `README.md`,
  `starsector-coop/CLAUDE.md`, `starsector-coop/docs/ARCHON_TRACK.md`, #111 and every comment,
  then the linked PR. Verify current ownership before claiming; comment "Taking this" with the
  existing branch if continuing it. Do not start a second implementation from main.
- Other chats own #99/#119; an automation chat may own #105/#59. Leave them alone.

Ask william before local installation/setup or driving shared test games. On a new machine ask for
the permitted checkout folder, existing JDK/build tools and licensed RC9 jar directory. Do not
assume this Mac's paths exist there. Never touch `/Applications` or `~/Applications`. On the
original Mac the allowed folder is `/Users/whr2033/Documents/claude ss coopy`, and jars may only be
read in place at `Contents/Resources/Java` under it. Never copy, commit, push or upload jars or
extracted classes. Keep caches inside the approved folder. These session restrictions override
the older cloud-upload/setup advice in `archon-coop/MOVE_TO_ANOTHER_AGENT.md`.

## What changed and why

`Misc.setAbandonedStationMarket` in the RC9 API source and bytecode creates an unlocked storage
market and attaches it to the station, without registering it in the economy. The shipped world
scripts use it at Corvus (`corvus_abandoned_station_market`), Yma
(`yma_abandoned_station_market`) and Mairaath (`mairaath_abandoned_station1_market`). Corvus seeds
a stored Hermes. All game material was read in place; none is included in this branch.

New `coop.campaign.CoopMarketLookup` checks the economy first, then exact market ids on entities
in all systems and hyperspace. The campaign replicator resolves through it after wire/local id
translation; `CoopStorageUnlockSync.liveEngine()` uses it too. No new protocol, host policy or
saved state. The existing reliable `MARKET_TXN` and `senderId#seq` dedup remain unchanged.

Seven tests in `CoopEntityMarketStorageTest` cover actual guest transaction capture into one wire
line, host snapshot/reconciliation, deposit and withdrawal redelivery, a resume baseline rearm,
separate identical actions, host withdrawal followed by a fresh guest snapshot, unlock without an
economy/dialog, exact id matching/economy priority, missing markets, and entity removal/rebuild.
Five of the first six regressions failed against the original economy-only code; all pass after
the fix. The seventh checks stale engine references after entity rebuild.

**Not reproduced in a current game.** The original report was build `5973f6d`. Source/bytecode
inspection and fake-world tests support the diagnosis; actual fresh-host economy lookup and
player-visible behavior remain AS7 and AS1–AS6. Nothing was installed, configured or driven.

## Existing guest-only storage: explicit decision

Host stock remains canonical. First storage snapshot reconciles guest quantities/ships to the
host; it does not automatically merge old local contents. There is no baseline telling missed
deposits from already-shared items or missed withdrawals, so summing could duplicate cargo and
the initial Hermes. See `docs/player/LIMITATIONS.md` and `docs/ARCHON_TRACK.md`.

Before the first patched connection, retain both saves. On disposable copies first, recover only
known guest-only items/ships while disconnected into the guest fleet and save; then connect and
redeposit into shared storage. Compare against host stock; never copy a whole guest locker into
the host. If already overwritten and saved, recovery needs the retained pre-update guest save.
This procedure itself is **unverified** and must pass AS6 before use on a real campaign.

## Verification that actually ran

Original Mac checkout: `/Users/whr2033/Documents/claude ss coopy/ssect_mod-storage-111`.
Existing JDK: `/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home`.
Existing Gradle cache: `/Users/whr2033/Documents/claude ss coopy/.gradle-codex-reconnect`.
No tools were installed. Gradle ran offline; its daemon/test sockets required sandbox escalation.
Game jars were only referenced at their original path.

From `starsector-coop/`, the final focused run passed **152 tests, zero failures/skips**, including
all seven new tests:

```sh
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home GRADLE_USER_HOME='/Users/whr2033/Documents/claude ss coopy/.gradle-codex-reconnect' sh ./gradlew --offline --no-daemon test -PstarsectorCore='/Users/whr2033/Documents/claude ss coopy/Contents/Resources/Java' --tests 'coop.campaign.CoopEntityMarketStorageTest' --tests 'coop.campaign.Coop*Storage*Test' --tests 'coop.campaign.Coop*Market*Test'
```

The full `test build` attempt compiled forks, main, launcher and tests against RC9 and generated
the mod artifacts, then failed the test task: **6062 tests, 3 failures, 1 skipped** (before adding
the seventh regression). A detached unchanged main `93d6599` worktree reproduced **the same three
failures** in a full run: **6056 tests, 3 failures, 1 skipped**. These are outside #111:

- `CoopBridgeAccessTest.aBridgePumpedFromABattleAnswersOnlyCombatVerbs`: no responses, expected 2.
- `CoopLauncherProbeTest.anUnboundedRequestLineIsRefusedAndTheSocketClosed`: `Connection reset`.
- `CoopLauncherLayoutTest.bothRolesFitTheDefaultWindowAndShareTheSameLaunchBar`: 33 px excess
  vertical space. This passed in an isolated rerun but failed both full suites.

Full command, on both trees:

```sh
JAVA_HOME=/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home GRADLE_USER_HOME='/Users/whr2033/Documents/claude ss coopy/.gradle-codex-reconnect' sh ./gradlew --offline --no-daemon -Djava.awt.headless=true -Dcoop.spike.upnp=false test build -PstarsectorCore='/Users/whr2033/Documents/claude ss coopy/Contents/Resources/Java'
```

The baseline run used `test` instead of `test build`; the test task configuration was identical.
The headless system property on Gradle itself does not force the forked test JVM headless.
Do not report a green full suite. `git diff --check` passed. Roadmap JSON was regenerated with the
existing Node tool runtime (the shell has no `node` command); no Node installation was performed.
No jars, game data or generated classes are staged or delivered.

## What remains

- [ ] Review the small resolver and adapter diff; confirm main has not advanced into conflicts.
- [ ] Review the host-authoritative old-storage decision with william, especially AS6's recovery
  steps; no automatic data migration was built.
- [ ] With william's permission and authorized paths, build/install the same clean commit on both
  games and run AS1–AS7 from #129. Record build ids and evidence; tick only observed passes.
- [ ] Keep the PR conflict-free and open for william. Do not merge. If handing off again, push,
  comment on #111 with state/next steps and restore `for another agent`.

There are no known unfinished code edits. This handoff intentionally leaves the unrelated main
test failures and other chats' issues alone.
