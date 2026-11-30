# Decision #113: may the partner join a refit Simulator battle?

For william. Written 2026-11-29 against `main` at `903047d` (with #99/#119 merged, PR #134).
Nothing here is built. The question to answer is at the end.

## What happens today

- **The Simulator is outside the battle lifecycle.** `CoopBattleBridge.onCombatFrame`
  (`starsector-coop/src/main/java/coop/combat/CoopBattleBridge.java`, around line 418) checks
  `isCampaignSimulator(engine)` (`engine.isInCampaignSim()`) first. In a Simulator battle it only runs
  the link-maintenance callback and returns. It never reaches `beginLocalBattle`, so no
  `BATTLE_BEGIN`, `BATTLE_STATUS`, `BATTLE_END`, shared combat pause, mirror freeze or
  `CoopBattleResult` is produced. `isCampaignBattle` (line ~485) rejects it as well.
- **The link stays up (#99, merged).** `CoopNetPump.pumpSimulatorNetwork` → `pumpCombatNetwork(true)`
  (`starsector-coop/src/main/java/coop/net/CoopNetPump.java`, ~line 9974) answers pings, sends a
  `STALL_NOTICE` with reason `simulator battle` every 5 s, and parks campaign messages. The partner
  sees one feed line: "Co-op: <name> is in a Simulator battle. The session stays connected."
  (`CoopNetPump` ~line 7852). The live checks SIM1 to SIM4 are owed in #130, and none has run yet.
- **Join traffic is held back in the Simulator.** `readCombatInbound(..., simulator=true)` parks
  `JOINT_ORDER` (which carries join pilot requests, `JointHooks` line ~152) instead of offering it.
  So even a hand-crafted request could not reach `JoinBattleHost` during a Simulator battle.
- **Every joint plugin skips the Simulator.** `JointStreamCombatPlugin.init` (stream frames),
  `JointCommandCombatPlugin.advance`, `CoopPartnerPilotCombatPlugin.advance` (CC player-2 tagging)
  and `CoopTestHarnessCombatPlugin` all return early on `isInCampaignSim() || isSimulation()`.
- **The joiner's side is keyed on a battle id.** `JoinBattleController` / `JoinBattleOffer`
  (`starsector-coop/src/main/java/coop/joint/`) only prompt for the remote battle that
  `BATTLE_BEGIN` announced. `JoinBattleHost.context()` reads the campaign `BattleAPI` and the real
  player fleet to decide who owns which ship and to exclude the fighting player's flagship.
- **Cooperative Combat fork** (`cooperative-combat/CoOpCombat/`) has no Simulator gate of its own.
  It reads the same `coop.pilotRequest.p*` custom-data keys (`util/PartnerShips.java`).

In short, Simulator join is refused in five places on purpose, and the refusal is already explained
to the partner by the #99 feed line.

## Options

### A. Never (keep today's behaviour, close #113)

- **Code:** none required. Optional, about 15 minutes: extend the feed line to say "Simulator battles
  can't be joined" in `CoopNetPump` (~line 7853), and note it in `starsector-coop/docs/ARCHON_TRACK.md`
  ("Join any battle" section) and `docs/starsector-runtime-limitations.md`.
- **Risks:** none new. This is the state that SIM1 to SIM4 (#130) test.
- **Agent time:** 0 to 0.5 h.
- **In-game checks owed:** only #130's SIM1 to SIM4, already owed. Add one line to SIM1 if the
  feed text changes.

### B. Watch only, opt-in (partner can open the stream on a Simulator battle, cannot fly)

- **Code:**
  - A distinct announcement, either a new `SIM_BEGIN` / `SIM_END` message pair or a
    `BattleKind.SIMULATOR` on `BATTLE_BEGIN` that every receiver branch ignores for pause, freeze,
    silence timeout and result (`CoopMessages`, `CoopBattleBridge.handleBattleBegin` / `handleBattleEnd`).
  - `JointStreamCombatPlugin`: allow `isInCampaignSim()` when the option is on.
  - `CoopNetPump.readCombatInbound`: offer `JOINT_VIEW` and stream signals in Simulator mode.
  - A "Watch <name>'s Simulator battle" prompt reusing `JoinBattleOffer` with fly disabled.
  - A client option (for example `coop.joint.watchSimulator`, default off) and an options-page row.
- **Risks:** stream bandwidth during a fight that the keepalive path was not built for. A
  `BATTLE_BEGIN` reuse that forgets one receiver branch would freeze mirrors or pause the shared
  clock for a practice fight. Low risk to campaign state because nothing is flown.
- **Agent time:** about 4 to 6 h including unit tests.
- **In-game checks owed:** prompt appears only with the option on; the stream opens and closes with
  the Simulator; both clocks keep their normal state; no `BATTLE_RESULT`, mirror freeze, loot, XP or
  losses; SIM1 to SIM4 still pass with the stream open.

### C. Join and fly, opt-in (default off)

Everything in B, plus:

- **Code:**
  - `CoopNetPump.readCombatInbound`: let pilot-request `JOINT_ORDER` through when `simulator` is
    true and a Simulator join is open (today it is parked on purpose).
  - `JoinBattleHost`: a Simulator mode. There is no campaign `BattleAPI`, and the ships are
    Simulator copies, so `context()` / `ownerOf()` need a separate rule. Reserve deployment must be
    off (the Simulator has its own deploy screen), and the "except the flagship" rule must not hide
    the only ship in a one-ship test fight.
  - `CoopPartnerPilotCombatPlugin` and the CC fork: allow player-2 handover in the Simulator.
  - `CoopBattleBridge`: a Simulator battle id and status lines (join lines only), with a hard
    guarantee that `pendingResult` / `buildResult` never run for it, plus a unit test for that.
  - `JoinBattleController` / `JoinBattleOffer`: a Simulator variant of the prompt and its wording.
  - Docs: `ARCHON_TRACK.md` feature row and checks, `TEST_GUIDE_ONE_MAC.md` step 6, the options
    page text.
- **Risks:**
  - *Desync / results:* any slip into the real lifecycle can despawn host fleets or credit kills
    (#113's stated hazard). This needs a separate code path, not a flag on the real one.
  - *#99 keepalive:* pilot input and stream frames now share the Simulator pump that #99 just made
    reliable and that has not run live yet (#130). A regression there means a reconnect countdown
    during practice.
  - *Refit state:* the fighting player is inside the refit screen (CoreUI) under the Simulator. The
    joiner's requests must not touch the refit fleet or the variant being edited. Simulator ships
    are copies, so damage does not persist, but CC's handover writes ship custom data and must be
    cleared on exit back to the refit screen.
  - *Partner's own fleet:* the partner's ships are not in the fighting player's Simulator. The
    joiner can only fly a Simulator copy of the fighting player's ships. Whether RC9's Simulator lets
    the fighting player field a second friendly ship at all must be checked in the game. If it does
    not, option C gives the partner nothing to fly except an enemy (PvP), which is out of scope.
  - *Clock:* the joiner's campaign is paused only by their own open dialog. No shared pause should
    be asserted, so the host world keeps running while a guest practises. This is the same as today,
    but now two players are away from the map.
- **Agent time:** about 1.5 to 2.5 agent-days including tests. Add one live session to tune it.
- **In-game checks owed:** all of B's, plus: the joiner picks a ship and flies it with player-2 keys;
  ship loss in the Simulator brings the list back; leaving the Simulator returns both players cleanly
  (refit screen intact on the fighter, no stuck dialog on the joiner); no `BATTLE_RESULT`, roster,
  loot, XP, CR or story-point change on either side; repeat with each role fighting; SIM1 to SIM4
  pass with a joiner flying.

### D. Always offered

Same code as C, with the prompt on by default (`coop.joint.joinBattles` would cover it). The
risks are C's, but every Simulator use by either player now runs the new path. The checks are C's
plus a check that a player who never answers the prompt sees no change in the Simulator. Agent time
is C's plus about 0.5 h.

## Recommendation

**A now, with C as a backlog idea once the real-battle join is confirmed in a live game.** The
partner already gets a clear feed line (#99), so the cost of "never" is one missing convenience. The
foundations C would sit on, the Simulator keepalive (#130 SIM1 to SIM4) and Join any battle
(`ARCHON_TRACK.md` checks 34 to 41), are compiled and unit-tested but not run in a real two-player
game. Building a third path on two unverified ones risks the exact desync #113 warns about. If you
want it later, take C (opt-in) rather than D. Check first whether RC9's Simulator can field a second
friendly ship, because C is worth little if it cannot.

## The question for william

**Which one: (A) Simulator battles stay solo, and I close #113 with a one-line feed and doc note;
(B) the partner may only watch, opt-in; (C) the partner may join and fly, opt-in, built after the
#130 and Join any battle checks pass; or (D) like C but offered by default?**
