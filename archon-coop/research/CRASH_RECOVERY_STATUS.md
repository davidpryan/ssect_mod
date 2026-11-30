# Crash recovery status (#107)

Snapshot: 2026-11-29. Base: `main` at `903047d`. Read with the six local branches below, none of
them merged. Everything here comes from reading the code and running `git merge-tree`. Nothing was
run in a game. Every behaviour below is "compiled and unit-tested" at best, never "seen working".

| Branch | Head | Closes | On `fork` |
| --- | --- | --- | --- |
| `claude/issue-110-guard-engine-callbacks` | `4e89917` | #110 | **not pushed** |
| `claude/issue-112-after-crash-guidance` | `ba7027c` | #112 | yes |
| `claude/issue-114-guest-crash-fleet-gains` | `5f60492` | #114 (needs william's approval) | yes |
| `claude/issue-115-coop-safety-save` | `8848aac` | #115 | yes |
| `claude/issue-116-partner-screens-on-link-drop` | `d2c322b` | #116 | yes |
| `claude/issue-120-dropped-credit-grants` | `35c01d9` | #120 | yes |

All six are one commit each on top of `903047d`. #99 and #119 are already on `main`: PR #134 at
`a749824`, commit `dd69a15`. Both issues are closed, but their bodies still show unticked boxes.
Their live checks are in #130.

## Cases table, refreshed

Status key:
- **COVERED**: code exists on `main` or on a listed branch, and the live checks that would prove
  it are named. None has been run yet.
- **PARTIAL**: some of the case is covered; the rest is listed in the row.
- **OPEN**: no code and no branch.

### The table on #107 (context × what failed)

| Cell | Case | Status | Covered by | Left / notes | Owed live checks that prove it |
| --- | --- | --- | --- | --- | --- |
| M1 | Campaign map, game crash or force quit | **COVERED** | `main`: hold dialog, paused map, the restarted game's lobby hello ends the wait. #112 (`ba7027c`): crash guidance on both screens, a host restart behind the guest's clock, "no session to resume" gets its own cause. #115 (`8848aac`): host safety save every 10 min, paired on the guest. #114 (`5f60492`): offer the guest its fleet as the host last saw it. #120 (`35c01d9`): wallets settle by grant kind | #114 waits for william's decision. If he declines it, M1 drops to PARTIAL: guest fleet gains since the last save are lost | CR1, CR2, CR8 (#117); CR-A to CR-E (#112 branch); GR1 to GR5 (#114 branch); CR-S1, CR-S2 (#115 branch); CR-W1 (#120 branch); 81 to 84 (#64) |
| M2 | Campaign map, freeze or long stall | **COVERED** | `main`: nothing shown under 15 s; past that, a countdown on both sides; resume or end at 60 s. #112: the expired-window text tells each role what to do | none | CR6, CR7 (#117); CR-E (#112 branch) |
| M3 | Campaign map, link drop | **COVERED** | `main` as M2, plus replacement of a half-open socket at the drop edge (`CoopNetPump`, red-team B2/C1). #120: credit grants still in flight when the session ends are settled by kind, and the counters no longer queue grants during the grace window | Sleep/wake and NAT mapping expiry are still unchecked live; that is already #87 item 8 | NET12 to NET15 (#79); CR-W1, CR-W2 (#120 branch) |
| B1 | In a battle, game crash or force quit | **PARTIAL** | `main`: the partner's fleets come back 30 s after the drop (`CoopBattleBridge`); a dead partner ship pauses the battle once (`JointPilotDropWatch`); combat-frame reconnect (#119, `dd69a15`). #116: the battle view and the stream close on a drop | **Gap G1.** A partner who crashes *inside a joint battle* restarts from its save, so its ship losses in that battle never reach it: the reliable result is drained at session end. Its rejoin into the battle still running is also undefined (CR4 only says "record whether") | CR3, CR4 (#117); CR-B1, CR-B2 (#130); CR-M2 (#116 branch); OC1 to OC6 (#55) |
| B2 | In a battle, freeze or long stall | **COVERED** | `main` (`dd69a15`, #119): drop detection, the reconnect tick and the resume handshake run from the combat frame, with campaign traffic parked until after the battle. Simulator keepalive (#99) | none | CR-B1, CR-B2, SIM1 to SIM4 (#130) |
| B3 | In a battle, link drop | **COVERED** | As B2. #116: the join-battle prompt and the partner's battle map close on a drop and are offered again after a resume | none | CR-B1, CR-B2 (#130); CR-M2, CR-M5 (#116 branch) |
| D1 | In a menu or docked, game crash or force quit | **PARTIAL** | `main`: at the drop edge `resetInteractionState()` releases shop and interaction claims (#116 item 6), and the reconnect dialog waits behind the open screen. #116 (`d2c322b`): `CoopLinkScreens` closes or explains Partner Exchange (with its pickers and look-only cargo view), the join-battle prompt, the battle view and stream, the partner's battle map, the market sync gate and forwarded Nexerelin options | **Gap G3.** Nothing on the branch addresses #116 item 8 for the non-Nexerelin forwarded quest and bounty screens (`missions/`). Nothing addresses item 9 (the reconnect dialog behind a vanilla dialog) or closing our own `CoopDismissableDialog`s when a window opens. The branch says `Closes #116`, so these drop off GitHub when it merges | CR5 (#117); CR-M1 to CR-M6 (#116 branch); 72 to 80 (#66) |
| D2 | In a menu or docked, freeze | **PARTIAL** | as D1 | as D1 (G3) | as D1 |
| D3 | In a menu or docked, link drop | **PARTIAL** | as D1 | as D1 (G3) | as D1 |
| S1 | During a save or load, game crash | **COVERED** | `main`: the guest saves only after the host's save succeeds, under one pair tag (save pairing). #110 (`4e89917`): every `onGameLoad`, `beforeGameSave`, `afterGameSave` and `onGameSaveFailed` step has its own guard, so a co-op error never blocks a save or a load, the intel pages always come back, and `SAVE_CHECKPOINT` still goes out. A failed forks check shows one notice: "Co-op could not start for this load ... Your save is fine." #115 bounds what a crash can lose | #110's commit does not mention its "not yet checked" `forks/` classes (see the review notes). Its two rule commands (`CoopNexAction`, `DwellerCMD`) already catch | CG1 (#110 branch); CR-S0 to CR-S5 (#115 branch); 81 to 84, SD1 to SD3 (#64) |
| S2 | During a save or load, freeze (a save past its 60 s allowance) | **OPEN** | nothing. `CoopLinkQuality.DEATH_SAVE_EXEMPT_MILLIS` = 60 s and `CoopStallNotice.SAVE_EXPECTED_MILLIS` = 15 s exist on `main`, but nobody has followed what a save longer than 60 s does | **Gap G2** | none written |
| S3 | During a save or load, link drop | n/a | | | |

### The evidence from the 2026-11-29 run (body of #107)

| # | Evidence | Status | Covered by | Owed live checks |
| --- | --- | --- | --- | --- |
| E1 | A resume request went unanswered for about 90 s while the host was in a battle | **COVERED** | `main` `dd69a15` (#119, #99): the combat-frame control pump answers the resume during a battle and during the Simulator | CR-B1, CR-B2, SIM1 to SIM4 (#130) |
| E2 | The host held a half-open connection for about 2 min before it noticed the guest had reconnected | **COVERED** | `main`: at the drop edge the transport-generation check replaces a half-open socket, and since #119 it also runs from the combat frame. The host was in the Simulator, where the campaign pump did not run; #99 fixes that | SIM1, SIM2, CR-B1 (#130); NET12 to NET15 (#79) |
| E3 | "Give up" returned 7 credit grants to their senders, and the wallets were never checked | **COVERED** | #120 (`35c01d9`): `CoopGrantSettlement` settles each grant by kind. The likely source of the 7 (counters queueing during the grace window) is closed by `creditGrantsHeldForResume` | CR-W1, CR-W2 (#120 branch) |
| E4 | The reconnect screen does not say whether the cause was a battle, a crash or the network | **COVERED** | `main` (#119): the dialogs name the last known battle or save activity, or say the cause is unknown. #112: a crash sentence in both headlines | CR-B2 (#130); CR-E (#112 branch) |

### Sub-issues

| Issue | State on GitHub | Work | Status |
| --- | --- | --- | --- |
| #99 | closed | `main` `dd69a15` | done in code; SIM1 to SIM4 owed (#130) |
| #119 | closed | `main` `dd69a15` | done in code; CR-B1, CR-B2 owed (#130) |
| #110 | open | `4e89917`, **not pushed** | covered; push and open a PR |
| #112 | open | `ba7027c` | covered |
| #114 | open | `5f60492` | covered, **needs william's approval** (the issue says so) |
| #115 | open | `8848aac` | covered |
| #116 | open | `d2c322b` | partial: G3 |
| #120 | open | `35c01d9` | covered |
| #117 | open, live-check | CR1 to CR8 | none run |
| #130 | open, live-check | SIM1 to SIM4, CR-B1, CR-B2 | none run |

**Counts.** In the #107 table, 11 cells apply: 6 COVERED (M1, M2, M3, B2, B3, S1), 4 PARTIAL (B1,
D1, D2, D3; D1 to D3 share one gap), 1 OPEN (S2), and 1 cell is n/a. All 4 evidence items are
COVERED. M1 counts as covered only if william approves #114.

## Pairwise merges

Each pair was tested with `git merge-tree --write-tree <a> <b>`. Both branches have the same base,
`903047d`.

| | 110 | 112 | 114 | 115 | 116 | 120 |
| --- | --- | --- | --- | --- | --- | --- |
| **110** | · | docs | **code** + docs | docs | **code** | clean |
| **112** | docs | · | docs | docs | clean | clean |
| **114** | **code** + docs | docs | · | docs | clean | clean |
| **115** | docs | docs | docs | · | clean | clean |
| **116** | **code** | clean | clean | clean | · | docs |
| **120** | clean | clean | clean | clean | docs | · |

- **docs**: a conflict in `starsector-coop/docs/ARCHON_TRACK.md` only. Every branch adds its own
  table under "Live checks still owed". #110, #112, #114 and #115 add theirs at about line 905, and
  #116 and #120 add theirs at the end, at about line 1385. Keep both sides. A `merge=union` driver
  resolves every one of them. `CODEBASE_MAP.md` auto-merges everywhere.
- **code, 110 × 114**: `CoopModPlugin.beforeGameSave`. #110 wraps each step in
  `step("save: ...", () -> ...)`, and #114 adds
  `CoopGuestSnapshotStore.stampSaveTimeIntoCurrentSector()` to the same block. To resolve, take
  #110's block and add `step("save: guest save stamp", () -> CoopGuestSnapshotStore.stampSaveTimeIntoCurrentSector());`
  after `save: guest snapshot`.
- **code, 110 × 116**: `CoopExchangeAbility` `init(...)`. #110 puts the intro and `options()` inside
  `CoopGuard.run(...)` and closes the dialog if they fail. #116 adds
  `coop.ui.CoopLinkScreens.registerWithCurrent(this)` before the intro. To resolve, take #110's
  shape and call `registerWithCurrent(this)` first, inside the guarded lambda. Then check that #116's
  own edits to `optionSelected`, `pickedFleetMembers`, `pickedCargo` and the cancel callbacks still
  sit inside #110's `guardedPick` wrappers. The text merge was clean there, but it should be read.

Sequential merges were also run in a throwaway clone, with `*.md merge=union`:

| Order | Result |
| --- | --- |
| 120 → 112 → 115 → 116 → 114 → 110 | 120, 112, 115, 116 and 114 merge clean; then 110 conflicts in `CoopModPlugin.java` and `CoopExchangeAbility.java` |
| 110 first, or 110 in the middle | 116 conflicts in `CoopExchangeAbility.java`, and 114 conflicts in `CoopModPlugin.java` |

### Overlaps in the crash and reconnect path

None of these overlaps conflicts as text. Each is worth one read when the PRs are reviewed.

| File / method | Branches | What to check |
| --- | --- | --- |
| `CoopNetPump.advanceFrame` | 114, 115, 116 | #116 `tickLinkScreens()` runs before the dialog controllers; #114 `tickGuestRestoreDialog()` and `restoreDialogs` join the controller list; #115 `tickSafetySave()` runs after `tickSaveCheckpoint`. Their order on the merged tree is sensible: link screens first, then dialogs, then saves |
| `CoopNetPump` session end (`endSessionAfterDrop` and the session-ended branch) | 114, 120 | #120 replaces `discardOutboundCreditsGrants` with settlement by kind; #114 ends the restore offer in the same teardown (`hostRestore.endSession()`, `restoreDialogs.close()`). They are independent |
| `CoopNetPump.handleSessionResumeRequest` / `CoopReconnectCoordinator` | 112 | Only #112 changes it (`REJECT_NO_SESSION`). The combat-frame resume from #119 on `main` uses the same handler, so CR-D also covers a reject during a battle |
| `CoopNetPump.dispatchInbound` / `survivesTheDropEdge` | 114 | adds `GUEST_RESTORE_OFFER` to the types that survive a drop edge; no other branch edits that list |
| Dialog arbiter | 114, 116 | #114's restore dialog yields to the reconnect, desync, lobby and connecting dialogs (`CoopDialogArbiter.RESTORE`). #116 does not register it with `CoopLinkScreens`, which is fine because it yields anyway |
| `CoopCampaignReplicator` | 110, 114, 116, 120 | different methods (`onEconomyTick`/`onPlayerMarketTransaction`, `captureShipDetail`, `tickMarketSyncGate`, credit-grant settlement); all merge clean |
| Safety save vs reconnect window | 115 | `tickSafetySave` holds while a battle or a screen is open, but it does not check `reconnect.active()`. Confirm on the PR that a host safety save cannot run while the grace window is open, or while a replacement socket is attached that has not yet resumed. Its `SAVE_CHECKPOINT` would wait, and the guest's pair save would land late |

### Review notes

- #110 is not on `fork`. Push it and open its PR before anything else is rebased onto it.
- #110 had "not yet checked: `forks/` classes" in scope. The commit covers the abilities, the
  listeners, the plugin hooks and the combat fork's `advance()`. Ask on the PR whether `forks/` was
  reviewed. The two rule commands already catch.
- #114's IDs moved: the issue names CR-G1 to CR-G3, and the branch writes GR1 to GR5. #112's issue
  lists CR-A to CR-D, and the branch adds CR-E. #112's `CR-B` is easy to confuse with #119's `CR-B1`
  and `CR-B2`. Consider renaming #112's checks to `CR-H1` to `CR-H5` (H for host restart) before
  merging.

## Suggested merge order

1. **#120** (`35c01d9`). It merges clean with every branch except #116, where only the docs
   conflict. It fixes evidence E3, and nothing depends on it.
2. **#112** (`ba7027c`). #114 lists it as a prerequisite. After #120 it has only docs conflicts.
3. **#115** (`8848aac`). Docs conflicts only. It bounds what any crash loses, which the CR checks
   for #112 and #114 then rely on.
4. **#116** (`d2c322b`). Docs conflicts only. Before merging, open G3 or keep #116 open, so the
   unaddressed items stay on GitHub.
5. **#114** (`5f60492`), only after william approves. Docs conflicts only.
6. **#110** (`4e89917`), last. It changes nearly every `CoopModPlugin` hook, so one rebase at the
   end settles both code conflicts (with #114 and #116) in one place, done by the author of the
   guard pattern. Whichever lands first, the other must be rebased: putting #110 last means one
   rebase instead of two.

Each PR after the first resolves its `ARCHON_TRACK.md` conflict by keeping both sides.

## Gaps

| # | Gap | Cell | Duplicate check against open issues |
| --- | --- | --- | --- |
| G1 | A partner who crashes inside a joint battle: its ship losses never reach its restarted game, and rejoining the battle still running is undefined | B1 | No open issue covers it. #51 is about host fleets joining guest battles; #55 and #117 CR4 only observe it; #114 restores from a pre-battle snapshot, so it does not help |
| G2 | A save or load that takes longer than the 60 s allowance | S2 | No open issue covers it. #64 covers save pairing, not a long save |
| G3 | #116 leftovers: forwarded vanilla quest and bounty screens while the host is away; the reconnect dialog behind a vanilla dialog; closing our own dismissable dialogs when a window opens | D1 to D3 | Today this is #116 itself, which the branch closes. Open G3 when #116's PR merges, or edit the PR to `Part of #116` |
| G4 | The six branches' 25 owed live checks are on no live-check issue under #52. When `Closes #N` closes each issue on merge, they are left only in `ARCHON_TRACK.md` | all | #117 has only CR1 to CR8, and #130 has only SIM and CR-B |

## Draft follow-up issues

Each one gets the `for another agent` label and `Part of #107`.

### Draft A (G1)

**Title:** A partner who crashes during a joint battle keeps ships it lost, and cannot rejoin the battle

**Labels:** `bug`, `networking`, `for another agent`

```
Part of #107. Found by reading main at 903047d plus the #110-#120 branches; not reproduced in a game.

## Problem

When a partner's game crashes or is force-quit while it flies or has ships in the other player's
joint battle:

- The fighter's battle pauses once (JointPilotDropWatch) and finishes with the partner's ship idle.
  That part works.
- The battle's reliable result for the partner's ships (ALLY_BATTLE_RESULT / BATTLE_RESULT) is
  still unacknowledged when the reconnect window closes, so `drainUnackedReliable("session-end")`
  drops it ("N action(s) never reached ... before the session ended").
- The partner restarts from its newest save, which predates the battle. So a ship that died in the
  battle is back in its fleet, and the battle's salvage, XP share and losses never reach it. The
  shared wallet and XP may already hold the battle's gains on the host's side.
- #114's restore offer does not fix this: the host's last GUEST_SNAPSHOT was taken before the crash
  and still lists the ship.
- Rejoining the battle still running after a restart is undefined. #117 CR4 only says "record
  whether the partner can rejoin".

## Scope

- Trace what happens to each kind of battle fact for a partner whose session ends mid-battle:
  ship losses, D-mods, CR, officer XP, salvage, shared-wallet and XP grants (see #120's
  CoopGrantSettlement), and story points.
- Decide and write down the rule. Suggested: the host keeps the battle's facts for the crashed
  partner and re-offers them once at the partner's next seed lock, the way #114 offers the fleet.
  An alternative is to apply them to the host's stored guest snapshot and offer that.
- Decide whether a restarted partner may rejoin a battle still running. If not, the lobby or feed
  should say so ("<host> is still in the battle; you can join their next one").
- Unit tests with a fake link: a partner killed mid-battle, the battle ends, the partner rejoins.
  Its fleet must not keep a ship it lost, and no gain may be counted twice.

Code: `starsector-coop/src/main/java/coop/`: `joint/JointPilotDropWatch`,
`joint/JointCommandCombatPlugin.watchForDroppedPartner`, `combat/CoopBattleBridge`,
`net/CoopNetPump.endSessionAfterDrop` / `drainUnackedReliable`, `save/CoopGuestRestore` (#114
branch), `campaign/CoopGrantSettlement` (#120 branch).

## Done when

- [ ] The rule is written in `starsector-coop/docs/ARCHON_TRACK.md` and the player docs (CONNECT.md, "If a game crashes").
- [ ] Fake-link unit tests pass for guest-crash and host-crash forms.
- [ ] Live checks JB-C1 and JB-C2 below are added to the crash live-check issue under #52.

## Live checks (owed)

- JB-C1: The guest flies a ship in the host's battle, and the guest's ship is destroyed. Force-quit
  the guest before the battle ends; the host finishes the battle. The guest restarts, loads its
  newest save and rejoins. Pass: the destroyed ship is not in the guest's fleet (or the guest is
  offered the battle's result once), and the wallets match.
- JB-C2: As JB-C1, but the guest restarts within 60 s while the battle is still running. Pass: what
  the guest sees matches the written rule (it joins the battle, or it is told why not).
```

### Draft B (G2)

**Title:** Check what a save or load longer than 60 seconds does to the link

**Labels:** `bug`, `networking`, `for another agent`

```
Part of #107 (cell "During save or load × freeze"). From reading main at 903047d; not reproduced.

## Problem

A save is exempt from the link-death rule for `CoopLinkQuality.DEATH_SAVE_EXEMPT_MILLIS` (60 s)
after a save checkpoint, and `CoopStallNotice.SAVE_EXPECTED_MILLIS` (15 s) is the stall the notice
announces. A late-game sector on a slow Mac can take longer. Nobody has traced what happens past
60 s:

- The partner gets 15 s of TCP silence after the exemption ends and declares the link dead. On the
  guest that starts the 500 ms reconnect retry; on the host it opens the grace window.
- The saving side comes back with the local-stall exemption and finds its socket closed.
- Does the session resume on its own with a countdown in between, or does it end? Does the
  guest's coordinated save (SAVE_CHECKPOINT from afterGameSave) still happen, under the right pair
  tag? With #115's safety save every 10 minutes, a long save happens far more often.

## Scope

- A fake-clock unit test in CoopNetPumpTest / CoopLinkQualityTest: the host's save stalls 90 s
  (and, separately, the guest's coordinated save does). Assert that the session resumes, that the
  guest's pair save is written once under the host's tag, and that no credit grant or reliable
  message is lost (#120's settlement does not fire).
- If the session drops: either stretch the exemption while a STALL_NOTICE "local save" is
  outstanding and the saving side is still stalled, or have the saving side send a fresh stall
  notice right after a long save.
- The partner's countdown text, if one is shown, says "<name> is saving" (the #119 cause naming).
- One line in `starsector-coop/docs/player/LIMITATIONS.md` under "Saves".

## Done when

- [ ] Unit tests above pass.
- [ ] Any fix is in, with the docs line.
- [ ] Live check SV-L1 passes.

## Live check (owed)

- SV-L1: On a large save (or with a test flag that sleeps in beforeGameSave for 90 s), the host
  saves during a session. Pass: the guest never sees "the reconnect window closed"; both saves share
  one pair tag (`Coop save pairing MATCHED` on the next connect); wallets match.
```

### Draft C (G3)

**Title:** Finish the partner-screens audit: forwarded quest screens and the reconnect dialog behind vanilla dialogs

**Labels:** `bug`, `networking`, `for another agent`

```
Part of #107. Follow-up to #116 (branch claude/issue-116-partner-screens-on-link-drop, d2c322b),
which built coop.ui.CoopLinkScreens and covered the join-battle prompt and views, the partner's
battle map, Partner Exchange (pickers, look-only cargo), the market sync gate and forwarded
Nexerelin options. Shop and interaction locks are already released at the drop edge on main
(resetInteractionState). Not covered by that branch:

1. Forwarded vanilla quest and bounty screens (`missions/`, not `compat/nex/`): what the guest sees
   when it picks a forwarded option while the host is away (grace window, or session ended). The
   Nex path now says "the host's game is not connected right now..." (CoopNexDialogRequests.HELD_LINE);
   the vanilla path should say the same and run once after a resume.
2. The reconnect dialog behind a vanilla dialog (#116 item 9): CoopDialogController retries until
   shown, so it should appear right after the vanilla dialog closes. Prove it with a test and
   confirm it in CR5 / CR-M1.
3. Our own dismissable dialogs (ui/CoopDismissableDialog) on a grace-window open: close them, or
   register them with CoopLinkScreens, so the reconnect dialog takes the slot.
   `ReconnectListener.onGraceStarted` closes only the lobby and desync dialogs today.

## Done when

- [ ] Each item has a fake-link unit test or a written reason it is fine.
- [ ] Fixes are in, each with a one-line reason shown to the player.
- [ ] Live check CR-M7 passes, plus CR-M1 and CR5 (re-run on the merged build).

## Live check (owed)

- CR-M7: The guest opens a forwarded vanilla bounty or mission option while the host's game is
  force-quit. Pass: the dialog says the request waits for the link; after the host is back and the
  session resumes, the action runs once on the host; nothing is taken twice.
```

### Draft D (G4)

**Title:** Live check: crash recovery branches (CG1, CR-A–CR-E, GR1–GR5, CR-S0–CR-S5, CR-M1–CR-M6, CR-W1–CR-W2)

**Labels:** `live-check`, `for another agent`

```
Part of #52 and #107. The checks owed by the six crash-recovery branches. Each PR says `Closes #N`,
so when it merges its issue closes and these would remain only in starsector-coop/docs/ARCHON_TRACK.md.
Run each on a build that contains the branch (check the hello.build stamp), on disposable save
copies. Tick only what was seen passing. The full text and the pass condition of each check are in
ARCHON_TRACK.md "Live checks still owed" on the merged build, and in
archon-coop/research/CRASH_RECOVERY_STATUS.md.

- [ ] CG1 (#110): normal session, market, pause/fast-forward, save, load; no new `Coop ... failed` warning
- [ ] CR-A (#112): host crash two or more days past the last save; both screens show the host-restart message
- [ ] CR-B (#112): the guest loads the named save; reconnects, no save message, wallets and dates match
- [ ] CR-C (#112): the guest carries on instead; play continues, nothing crashes
- [ ] CR-D (#112): host restarted within 60 s; the guest sees "The host's game restarted..."
- [ ] CR-E (#112): read both countdown headlines and the expired-window text
- [ ] GR1 (#114): guest buys and sells, crash, rejoin, "Restore"; ship and cargo back, wallets equal
- [ ] GR2 (#114): the same, "Keep my save's fleet"; nothing restored, no second offer
- [ ] GR3 (#114): normal quit and rejoin; no offer
- [ ] GR4 (#114): GR1 with the shared wallet off; credits restored too
- [ ] GR5 (#114): the host saves while the offer is open; the snapshot is held back
- [ ] CR-S0 (#115): RC9 settings.json autosave values still true/30/[2,10]/3
- [ ] CR-S1 (#115): 12+ min session; safety save at ~10 min, paired on the guest, MATCHED
- [ ] CR-S2 (#115): force-quit the host 3 min later; at most ~3 min lost
- [ ] CR-S3 (#115): safety save off, vanilla autosave 5 min; do the save hooks run? Record it
- [ ] CR-S4 (#115): the guest's own autosave timer; record any unordered guest saves
- [ ] CR-S5 (#115): held while docked, in a battle, and paused-idle; 0 never saves
- [ ] CR-M1 (#116): the guest's shop open, host force-quit; the gate line, then the reconnect dialog
- [ ] CR-M2 (#116): the guest flying from the battle view, host force-quit; the view closes with the line
- [ ] CR-M3 (#116): both at one station, guest force-quit; the host can use every shop
- [ ] CR-M4 (#116): Partner Exchange (and the picker) open, link cut; it closes, nothing sent
- [ ] CR-M5 (#116): the partner's battle map open, 20 s cut; it closes, then is offered again
- [ ] CR-M6 (#116): a forwarded Nex option while the host is away; the held line, runs once later
- [ ] CR-W1 (#120): wallets after Give up or expiry, shared wallet on and off
- [ ] CR-W2 (#120): a separate-wallet gift in flight at expiry goes back to the sender once

Related: CR1–CR8 (#117), SIM1–SIM4 and CR-B1–CR-B2 (#130), NET12–NET15 (#79), 81–84 and SD1–SD3 (#64).
```

## Every owed live check for crash, freeze and link drop

None of these has been run. "Branch" means the check is written only in that branch's
`starsector-coop/docs/ARCHON_TRACK.md`, in the "Live checks still owed" section, at the line given.
The line numbers are on that branch, before any merge.

| IDs | Count | Where | Proves |
| --- | --- | --- | --- |
| CG1 | 1 | `claude/issue-110-guard-engine-callbacks` ARCHON_TRACK.md l.907; #110 body | S1; regression of the guards |
| CR-A, CR-B, CR-C, CR-D, CR-E | 5 | `claude/issue-112-after-crash-guidance` ARCHON_TRACK.md l.904; #112 body (CR-A to CR-D) | M1, M2, E4 |
| GR1 to GR5 | 5 | `claude/issue-114-guest-crash-fleet-gains` ARCHON_TRACK.md l.905; #114 body as CR-G1 to CR-G3 | M1 (guest crash) |
| CR-S0 to CR-S5 | 6 | `claude/issue-115-coop-safety-save` ARCHON_TRACK.md l.904; #115 body (CR-S1, CR-S2) | M1, S1 |
| CR-M1 to CR-M6 | 6 | `claude/issue-116-partner-screens-on-link-drop` ARCHON_TRACK.md l.1386; #116 body (CR-M1 to CR-M3) | D1 to D3, B1, B3 |
| CR-W1, CR-W2 | 2 | `claude/issue-120-dropped-credit-grants` ARCHON_TRACK.md l.1385; #120 body (CR-W1) | M3, E3 |
| **branch total** | **25** | no live-check issue yet (G4 / Draft D) | |
| CR1 to CR8 | 8 | #117 (under #52) | M1, M2, B1, D1 |
| SIM1 to SIM4, CR-B1, CR-B2 | 6 | #130 (under #52); `main` ARCHON_TRACK.md | B1 to B3, E1, E2, E4 |
| NET12 to NET15 | 4 | #79 (under #52) | M3, E2 |
| 81 to 84, SD1 to SD3 | 7 | #64 (under #52) | M1, S1 |
| OC1 to OC6 | 6 | #55 (under #52) | B1 |
| JB-C1, JB-C2; SV-L1; CR-M7 | 4 | Drafts A, B and C above (not filed) | B1, S2, D1 to D3 |

When all of the above pass on a merged build, every cell of the #107 table has a written behaviour
and a live check, which is #107's "done when".
