# Live-check audit: issues #53 to #66 against `main`

2026-11-29. Part of tracker #52. Read against `main` at `903047d`, which includes the #99/#119
combat reconnect (`dd69a15`, PR #134), the #111 storage fix (PR #133) and the Nex_ rules fix
(`10b7d72`, #136). Issues #57 and #59 are not live-check issues and are left out.

**This is a reading of the code, not a test run. No check below has been run in a game, and none may
be ticked from this audit.** The one run so far (william's, 2026-11-29) used the old build `5973f6d`
(HANDOFF.md), so nothing it showed can be ticked either; that includes the VC1 log line quoted on #53.

Statuses:

- **CURRENT**: the code on `main` still does what the pass text says.
- **STALE**: the code differs from the pass text; corrected text is given.
- **OBSOLETE**: the feature was removed or replaced, or a newer check took its place.
- **DUPLICATE**: the same check is owed under another issue; tick it in one place only.
- **BLOCKED**: needs something not built yet. None of the checks in #53 to #66 is blocked by
  missing code. Several need a long campaign, a story step, Nexerelin or two Macs; that is setup
  time, not a block.

"Macs" says whether the check needs one Mac (two game copies, `TEST_GUIDE_ONE_MAC.md`) or two Macs
on a real link (`TEST_GUIDE_TWO_MACS.md`). Times are rough hands-on minutes, not counting install,
launch, or waiting for game months. "Campaign" means the check waits until the campaign reaches
that point (a colony, a story step, a war).

## Summary

| Issue | Checks | CURRENT | STALE | OBSOLETE | DUPLICATE | BLOCKED |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| #53 view check (VC) | 5 | 3 | 1 | 1 | 0 | 0 |
| #54 weak spots (WS) | 13 | 13 | 0 | 0 | 0 | 0 |
| #55 battle silence, pilot drop (OC) | 6 | 3 | 1 | 0 | 2 | 0 |
| #56 partner cargo and ships (INV) | 8 | 7 | 0 | 0 | 1 | 0 |
| #58 Nexerelin, two players (NX) | 15 | 14 | 0 | 0 | 1 | 0 |
| #60 shared missions (M) | 12 | 12 | 0 | 0 | 0 | 0 |
| #61 listen in (LI) | 14 | 13 | 0 | 0 | 1 | 0 |
| #62 shared knowledge (K) | 7 | 6 | 1 | 0 | 0 | 0 |
| #63 shared faction (F) | 10 | 10 | 0 | 0 | 0 | 0 |
| #64 save pairing, state check (81-84, SD) | 7 | 6 | 1 | 0 | 0 | 0 |
| #65 crisis meter (CM) | 3 | 3 | 0 | 0 | 0 | 0 |
| #66 shared station (72-80) | 9 | 8 | 1 | 0 | 0 | 0 |
| **Total** | **109** | **98** | **5** | **1** | **5** | **0** |

What matters most:

1. **#53 VC1's log line is wrong.** The code logs `Coop view check (data): ...`, not
   `Coop view check (load)`. william's comment on #53 already quotes the `(data)` line. **VC2 is
   replaced by VC2a** (the #98 fix keeps the check out of the main-menu battle).
2. **#55 OC2 leaves out the reconnect wait.** When the guest quits outright, the host's 60 s
   reconnect countdown holds the map as well as the 30 s battle-silence timeout. The pass text says
   "the host's map is free again" after about 30 s. That is probably wrong; corrected text below.
3. **#62 K5 names the wrong side for the feed lines.** They appear on the side that *receives* the
   change (`Co-op: your partner changed your faction's name or flag.`), not the side that made it.
4. **#66 77**: the intel tab is a fallback on the *next frame* when `closeCoreUI` did not take. A
   second hotkey press does not send you there; it is bounced back to the dock dialog again.
5. **#64 SD3** asks you to look for `left alone: kn`. That string is never logged; the real line is
   `left alone, log only (no warning, no more repairs until it matches): kn`.
6. Five checks are owed twice: OC4, OC5, INV8, LI10 and NX13 are in their own issues and again in
   #79 (two Macs).
7. **`TEST_GUIDE_ONE_MAC.md` Part 1 step 6 is out of date.** It says to quit the guest before the
   Simulator, because of #99. #99 is fixed on `main` (`dd69a15`), so VC2a can now run with the
   guest connected, which also exercises SIM1 (#130). The guide's K5 and SD3 rows have the same
   errors as items 3 and 5.
8. In-flight branches clash on new check IDs. `claude/issue-82-guest-nex-task-groups` and
   `claude/issue-83-nexerelin-gaps` both add **NX16 and NX17**, with different meanings.
   `claude/issue-138-148-no-terminal-install-and-join` and `claude/issue-140-share-all-intel` both
   add **IN1 onward**. Whichever merges second should rename its IDs.

## #53 Every weapon, hull and wing in the battle view (VC)

Code: `coop.joint.JointViewCheck` (data sweep at game load, report writer),
`coop.joint.JointViewCheckCombatPlugin` (one shot per weapon; `where()` refuses the title screen),
`archon-coop/mac/coop-mac.sh viewcheck` (sets `-Dcoop.viewcheck=1`), and the test bot's `collect`
(`archon-coop/test-bot/coopbot/cli.py`, which copies `coop_viewcheck*` into the logs zip).

| ID | Status | Code | Note / corrected pass text | Time | Macs |
| --- | --- | --- | --- | --- | --- |
| VC1 | STALE | `JointViewCheck.onGameLoad` → `runData` → `log("data", ...)` | The code logs `Coop view check (data): N checks: ...`. No `(load)` line exists. Corrected: "`Coop view check (data): N checks: ... 0 failures` appears; no `Coop view check could not run its data sweep` warning." Rerun it on a current build: the line on #53 came from the old one | 3 min | 1 |
| VC2 | OBSOLETE | `JointViewCheckCombatPlugin.advance` / `where()` | Replaced by VC2a. The first run fired in the main menu's background battle (#98). The fix limits the check to the Simulator or a mission, and VC2a has the right pass text | — | 1 |
| VC3 | CURRENT | `JointViewCheck.write` logs `Coop view check wrote saves/common/coop_viewcheck.json.data` | Run it together with VC3a. "Attach the file by hand" is no longer needed, because `coop-mac.sh logs` now zips it | 1 min | 1 |
| VC2a | CURRENT | `where()` returns null on `GameState.TITLE`; `START_SECONDS = 1.5`; end message `Coop view check (Simulator): ... Report in saves/common/...` | Since #99 is fixed, this can run with the guest connected. The guide still says to quit the guest first | 5 min | 1 |
| VC3a | CURRENT | `coopbot collect` copies `coop_viewcheck*` into `host/` | — | 2 min | 1 |

After VC2a and VC3a, the follow-up stays as written: open a `bug` for each real warning in the
report, starting with Reality Disruptor's missile sprite.

## #54 Remnants, fast-forward, NPC wars, Pather cells, shared settings (WS1-WS13)

Code: the `SeededFleetManager` fork (`starsector-coop/forks/.../fleets/SeededFleetManager.java`,
guest presence); `coop.time.CoopFastForwardKeys` and `CoopFastForwardLock`;
`CoopNetPump` (`Coop guest fast-forward request applied fastForward=`, `Coop could not read the
fast-forward key`, `restoreFastForwardDefaults`); `coop.campaign.CoopHostilities`,
`CoopHostilitiesIntel` (`Hostilities` / `Hostilities Ended`); `coop.colony.CoopPatherCells`,
`CoopMirroredCellsIntel`; `CoopCampaignReplicator` (`Coop sent EXPEDITION_WARNING ... wars=N
patherCells=N`, `Coop reconciled the host's NPC wars`, `Coop reconciled the host's Pather cells`);
`coop.handshake.CoopContentFingerprint` (`rules` list includes `xpGainMult`;
`Coop shared rules: ...`; mismatch line `content rules: ...`; reject `COOP-MODS`).

| ID | Status | Note | Time | Macs |
| --- | --- | --- | --- | --- |
| WS1 | CURRENT | Fork guest presence | 10 min + travel | 1 |
| WS2 | CURRENT | — | 10 min | 1 |
| WS3 | CURRENT | — | 2 min | 1 |
| WS4 | CURRENT | — | 2 min | 1 |
| WS5 | CURRENT | Focus loss stops the hold (`keyStillDown` covers the window) | 1 min | 1 |
| WS6 | CURRENT | Overlaps OC3 (#55), which also checks that Shift is a hold after the session; run them together | 3 min | 1 |
| WS7 | CURRENT | Campaign: needs a new war | 5 min + campaign | 1 |
| WS8 | CURRENT | Campaign | 5 min + campaign | 1 |
| WS9 | CURRENT | Campaign: host colony with cells | 5 min + campaign | 1 |
| WS10 | CURRENT | Campaign | 5 min + campaign | 1 |
| WS11 | CURRENT | Campaign | 5 min + campaign | 1 |
| WS12 | CURRENT | Campaign | 10 min | 1 |
| WS13 | CURRENT | The reject line starts `content rules:`. `claude/issue-83-nexerelin-gaps` adds a `nexconfig` category to the same fingerprint, so WS13's "differ only at `xpGainMult`" still holds without Nexerelin | 10 min | 1 |

In-flight: `claude/issue-110-guard-engine-callbacks` (CG1) wraps the pause and fast-forward input
listeners in `CoopGuard`. WS3 to WS5 are worth rerunning once it merges.

## #55 Battle silence, fast-forward restore and pilot drop (OC1-OC6)

Code: `coop.combat.CoopBattleBridge.maybeExpireRemoteBattle` / `remoteBattleSilenceLimit`
(10 min while connected, `REMOTE_BATTLE_SILENCE_TIMEOUT_MILLIS` = 30 s when down; the line is
`Coop no BATTLE_STATUS for N ms on battleId=... (link down); treating the partner's battle as
over...`); `CoopNetPump.restoreFastForwardDefaults`; `coop.joint.JointPilotDropWatch`
(`DROP_AFTER_MILLIS` = 6 s) and `JointCommandCombatPlugin.watchForDroppedPartner`; reconnect wait
`coop.net.CoopReconnectCoordinator` (default grace `CoopNetStartupConfig.DEFAULT_RECONNECT_GRACE_SECONDS`
= 60).

| ID | Status | Note / corrected pass text | Time | Macs |
| --- | --- | --- | --- | --- |
| OC1 | CURRENT | Also covered by N87-2/N87-3 on `claude/issue-87-networking-leftovers` (stream hold while the partner fights) | 5 min | 1 |
| OC2 | STALE (probable; confirm in game) | Quitting the guest closes the socket, and the host goes into its reconnect wait (`HOST_WAIT`). That wait holds the shared clock for up to 60 s, or until End session now, or until the relaunched guest's `LOBBY_HELLO` ends it. Since `dd69a15` the mid-combat drain also runs with no socket. Corrected: "about 30 s later the host log shows `Coop no BATTLE_STATUS for ... (link down)`; the host's reconnect countdown is up and holds the map until it runs out (60 s by default) or you press End session now; relaunch the guest and load its save: it reconnects through the lobby, and its arrival ends the countdown." Related: CR-M2/CR-M3 on `claude/issue-116-partner-screens-on-link-drop` | 5 min | 1 |
| OC3 | CURRENT | `restoreFastForwardDefaults` from `CoopModPlugin` on the next load. Run it with WS6 | 10 min | 1 |
| OC4 | DUPLICATE of the OC4 row in #79 | Code is current: message `<name> lost connection while flying a ship. Battle paused. Their ship sits idle until they are back.` There is no pause when `testAiWhenAway` is set (a test run). With #119 merged, the session can now come back mid-battle (CR-B1, #130), so run OC4, OC5 and CR-B1 in one sitting | 5 min | 2 |
| OC5 | DUPLICATE of the OC5 row in #79 | Code current (`<name> is back in contact.`) | 3 min | 2 |
| OC6 | CURRENT | — | 3 min | 1 |

## #56 See your partner's cargo and ships (INV1-INV8)

Code: `coop.campaign.CoopPartnerInventory` (`POLL_MILLIS` 5 s, `RESEND_MILLIS` 30 s, a send at once
after a start or resume, `summary`, `age` → `just now` / `N seconds ago`),
`CoopPartnerInventoryLive`, `coop.ui.CoopPartnerIntel.renderInventory` (Cargo and Ships headings),
`coop.campaign.CoopExchangeAbility` (`showFleetInfo("Your fleet", ...)`), `CoopExchangeText`
(`View <name>'s ships/cargo`, `<Name>'s cargo (look only)`, `Nothing was taken: ...`),
bridge `archon.inventory.partner.supplies` (`coop.debug.CoopTestHarness.inventoryJson`), and
`CoopNetPump.tickPartnerInventory`. `CARGO_VIEW` is on the transport's newest-wins list.

| ID | Status | Note | Time | Macs |
| --- | --- | --- | --- | --- |
| INV1 | CURRENT | — | 3 min | 1 |
| INV2 | CURRENT | — | 3 min | 1 |
| INV3 | CURRENT | The text above the fleets is `Your fleet beside <host>'s (N ships). Hover over a ship ...`; the side-by-side labels come from the engine's `showFleetInfo` | 5 min | 1 |
| INV4 | CURRENT on `main` | **In flight:** `claude/issue-84-partner-cargo-requests` renames the screen to `<Host>'s cargo: pick what to ask for` and adds INV9-INV16. If that merges first, take INV4's new text from its ARCHON_TRACK diff | 3 min | 1 |
| INV5 | CURRENT | — | 10 min | 1 |
| INV6 | CURRENT | — | 2 min | 1 |
| INV7 | CURRENT | Label `See your partner's cargo and ships`. `claude/issue-143-send-cargo-free-space` SCR7 uses the same switch | 3 min | 1 |
| INV8 | DUPLICATE of the INV8 row in #79 | Code current (a send at once on resume) | 3 min | 2 |

## #58 Nexerelin with two players (NX1-NX15)

Code: `coop.compat.nex.CoopNexSetupRecord` (`Nexerelin new-game settings differ: ...`, `Coop recorded
Nexerelin new-game settings: ...`, warning `Co-op: your Nexerelin new-game settings differ from the
host's (hard mode host true, here false). ...`); `coop.newgame.CoopNewGameDialogPlugin.repinDifficulty`
(`Coop new game: difficulty easy set back to normal ...`); `coop.campaign.CoopGuestCommissionGuard`
(`Co-op: commissions belong to the host. Your own <faction> commission was ended ...`);
`CoopNexDialogRequests.SENT_LINE`; `CoopNexActions` (queue/run log lines, `ok=`, `charged=`,
`already handled; same answer`); `CoopNexHostLive` (`formed <alliance> with <faction>`, `a <type> fleet
of N points is organizing at ...`, stabilize); `CoopNexLive` (`Partner's game (Nexerelin): ...`,
`Coop guest copied the host's alliances`); `coop.missions.CoopMissionRules.NEX_MILESTONES` (the
host's MilestoneTracker does not hear the partner's battle); `CoopNexGuestScripts` (MilestoneTracker
stays on the guest); `CoopNexHostOnlyOptions.TOOLTIP`. Since `10b7d72`, the forwarded rows in
`rules.csv` run Nexerelin's commands through `CoopNexAction nex <Name>`. The pass text is the same.

| ID | Status | Note | Time | Macs |
| --- | --- | --- | --- | --- |
| NX1 | CURRENT | New game on both | 15 min | 1 |
| NX2 | CURRENT | New game | 10 min | 1 |
| NX3 | CURRENT | Feed line goes on `... was ended (no salary, no reputation change); you share the host's commission.` | 10 min + month end | 1 |
| NX4 | CURRENT | — | 10 min | 1 |
| NX5 | CURRENT | — | 5 min | 1 |
| NX6 | CURRENT | — | 10 min | 1 |
| NX7 | CURRENT | New game | 10 min | 1 |
| NX8 | CURRENT | Campaign: agent success takes days | 10 min + campaign | 1 |
| NX9 | CURRENT | Campaign: an offer must come up | 10 min | 1 |
| NX10 | CURRENT | `<type>` is the fleet kind in lower case (`raid`) | 10 min | 1 |
| NX11 | CURRENT | Needs two player colonies | 10 min | 1 |
| NX12 | CURRENT | — | 5 min | 1 |
| NX13 | DUPLICATE of the NX13 row in #79 | Code current | 10 min | 2 |
| NX14 | CURRENT on `main`; replaced when #82 lands | **In flight:** `claude/issue-82-guest-nex-task-groups` drops the greyed "Create new". It rewrites NX14 (the guest builds a task group from a military-base market) and adds NX16-NX18. The #58 comment already says so | 2 min | 1 |
| NX15 | CURRENT | — | 5 min | 1 |

Also owed in this campaign, and already in #60: M11. In flight, `claude/issue-83-nexerelin-gaps`
adds NX16 (stipend) and NX17 (LunaLib config reject), which collide with #82's NX16 and NX17. A new
check worth adding after `10b7d72` (#136): launch with Nexerelin off and load a co-op save; the game
starts, and the forwarded rows do nothing.

## #60 Shared missions and bounties (M1-M12)

Code: `coop.missions.CoopSharedMissions` (`Coop sent MISSION_SET missions=N`, one-holder hand-back,
the story-fight refusal `Coop: this fight is a step in your partner's story ...`),
`CoopSharedMissionIntel` (owner line `Your partner's <noun>`, `Completed by your partner`),
`CoopPartnerBattleCredit` (`Coop credited the partner's battle to the host's missions ...
despawned=N paid=N`), `coop.campaign.CoopCreditTransfer` (`Mission payout for your battle: N
credits.`), and `CoopMissionRules`.

| ID | Status | Note | Time | Macs |
| --- | --- | --- | --- | --- |
| M1 | CURRENT | The `<noun>` in `Your partner's <noun>` depends on the kind (mission, bounty, ...). For a delivery it reads `Your partner's mission` | 5 min | 1 |
| M2 | CURRENT | — | 5 min | 1 |
| M3 | CURRENT | — | 10 min | 1 |
| M4 | CURRENT | — | 10 min | 1 |
| M5 | CURRENT | Needs a commission | 10 min | 1 |
| M6 | CURRENT | — | 10 min | 1 |
| M7 | CURRENT | — | 15 min | 1 |
| M8 | CURRENT | — | 10 min | 1 |
| M9 | CURRENT | Campaign: story step | 15 min | 1 |
| M10 | CURRENT | — | 10 min | 1 |
| M11 | CURRENT | Run it in the Nexerelin campaign (#58) | 15 min | 1 |
| M12 | CURRENT | — | 5 min | 1 |

In-flight: `claude/issue-140-share-all-intel` changes `CoopSharedMission*`; its IN5 says a host job
shows as `Your partner's mission` and not also as intel. Recheck M1 to M3 after it merges.

## #61 Listen in on the partner's conversations (LI1-LI14)

Code: `coop.convo` (`CoopConvoLive`: `Coop listen-in key is L (code 38)`; `CoopConvoListener`: the
feed line `<host> is talking to <person> at <market>. Press L to listen in.`, `You suggested: ... Only
<host> can choose.`, `'s conversation has ended.`, `went into battle.`; `CoopConvoSpeaker`: `is
listening in.`, `suggests: `, `stopped listening.`; `CoopConvoMirrorDialog`: `Listening in: ...`, the
HUD line `<host> is trading. The conversation goes on when they are back.`; `CoopConvo`: `Listen in
was switched off.` / `Lost the link to <host>.`); runner step `archon-coop/test-bot/coopbot/campaign.py`
`_listen_in`.

| ID | Status | Note | Time | Macs |
| --- | --- | --- | --- | --- |
| LI1 | CURRENT | — | 2 min | 1 |
| LI2 | CURRENT | — | 2 min | 1 |
| LI3 | CURRENT | — | 2 min | 1 |
| LI4 | CURRENT | — | 2 min | 1 |
| LI5 | CURRENT | — | 1 min | 1 |
| LI6 | CURRENT | — | 1 min | 1 |
| LI7 | CURRENT | — | 2 min | 1 |
| LI8 | CURRENT | — | 10 min | 1 |
| LI9 | CURRENT | — | 3 min | 1 |
| LI10 | DUPLICATE of the LI10 row in #79 | Code current | 3 min | 2 |
| LI11 | CURRENT | — | 2 min | 1 |
| LI12 | CURRENT | — | 2 min | 1 |
| LI13 | CURRENT | — | 10 min | 1 |
| LI14 | CURRENT | The `drive` runner already does this (host listens to the guest's market dialog) | in `drive` | 1 |

In-flight: `claude/issue-142-145-146-partner-menu-pause` stops personal screens from pausing the
partner. LI1 shows its line only when this player has nothing of its own open, so rerun LI1 and
LI11 after it merges.

## #62 Shared abilities, map, topography, faction look and contacts (K1-K7)

Code: `coop.campaign.CoopSharedKnowledge` (`localState`, `apply`, `feedLines`),
`CoopSharedKnowledgeLive`, `CoopNetPump` (`Coop KNOWLEDGE_SET applied ...`), bridge
`archon.knowledge.mine/partner` (`CoopTestHarness.knowledgeJson`), and the option labels in
`coop.ui.CoopOptionsView` (`Shared abilities (Transverse Jump and others)`).

| ID | Status | Note / corrected pass text | Time | Macs |
| --- | --- | --- | --- | --- |
| K1 | CURRENT | The feed line goes on: `Co-op: you learned Transverse Jump from your partner (see your ability bar).` `AddAbility` needs the Console Commands mod | 5 min (console) or campaign | 1 |
| K2 | CURRENT | The host also gets `Co-op: your partner's map added 1 explored star system and 1 discovery to yours.` In flight: `claude/issue-140-share-all-intel` IN1 covers a derelict as intel; run them together | 10 min | 1 |
| K3 | CURRENT | The host also gets `Co-op: +N hyperspace topography from your partner's readings.` | 15 min | 1 |
| K4 | CURRENT | The host also gets `Co-op: your partner completed the hyperspace topography survey ...` | campaign | 1 |
| K5 | STALE | Feed lines come from `feedLines` in `apply`, on the receiving side. Corrected: "the host's faction screen shows the guest's name and flag, and the host's feed says `Co-op: your partner changed your faction's name or flag.`; the guest's doctrine screen shows the host's aggression, and the guest's feed says `Co-op: your partner changed your faction's fleet doctrine.`" The ARCHON_TRACK row and the one-Mac guide's Block D row need the same fix | 5 min | 1 |
| K6 | CURRENT | The guest also gets `Co-op: <name> is now your contact too, through your partner.` | 10 min | 1 |
| K7 | CURRENT | — | 5 min | 1 |

## #63 Shared blueprints, designs, production and administrators (F1-F10)

Code: `coop.colony.CoopBlueprintShare`, `CoopDesignShare`, `CoopFactionShare` (`... did not apply;
holding this section until it does`), `CoopProductionHold` (`Coop shared production: the host
produces this month's orders ...`), `CoopConstructionRefunds` (`Coop construction refunds: ... was
aborted by the engine`), `coop.campaign.CoopFactionShareLive` (admins; AI cores rebuilt with
`createPerson(core, Factions.PLAYER, 0L)`), and the bridge verbs `blueprint`, `savedesign`,
`production` (`coop.debug.CoopTestFactionShare`).

| ID | Status | Note | Time | Macs |
| --- | --- | --- | --- | --- |
| F1 | CURRENT | The `drive` runner covers the data side | 3 min | 1 |
| F2 | CURRENT | — | 3 min | 1 |
| F3 | CURRENT | The runner covers the data side | 5 min | 1 |
| F4 | CURRENT | — | 2 min | 1 |
| F5 | CURRENT | The runner covers the data side; needs a month end | 10 min + month | 1 |
| F6 | CURRENT | In flight: `claude/issue-86-comm-directory-claim` (CD1-CD3) adds a claim on comm-directory hires | 10 min + month | 1 |
| F7 | CURRENT | — | 10 min | 1 |
| F8 | CURRENT | Needs an Alpha Core and a colony | 5 min | 1 |
| F9 | CURRENT | Campaign | 10 min | 1 |
| F10 | CURRENT | — | 20 min | 1 |

## #64 Save pairing and the periodic state check (81-84, SD1-SD3)

Code: `coop.save.CoopSavePairing` (`Coop save pairing <VERDICT>: ...`; the notices `Co-op: your save is
older than the host's ...`, `Co-op: <guest> loaded an older save than yours ...`, `Co-op: you loaded an
older save than <guest> ...`, `Co-op: the host loaded an older save than yours ...`);
`CoopCampaignReplicator` (`Coop sent FACTION_REL_SET (session start): N faction pairs`, `Coop applied
FACTION_REL_SET: C of N faction pairs corrected ...`, `Coop state check: ... differ from the host this
time ...`); `coop.campaign.CoopStateDigest.logLine` (`repair requested for`, `back in step:`,
`still differing after 3 repairs:`, `left alone, log only (...)`; `REPAIR_AFTER` = 2,
`WARN_AFTER_REPAIRS` = 3).

| ID | Status | Note / corrected pass text | Time | Macs |
| --- | --- | --- | --- | --- |
| 81 | CURRENT | — | 10 min | 1 |
| 82 | CURRENT | — | 10 min | 1 |
| 83 | CURRENT | — | 10 min | 1 |
| 84 | CURRENT | Run it with SD1 in the same 20 minutes | 20 min (play) | 1 |
| SD1 | CURRENT | Searching for `left alone` still works as a substring | in 84 | 1 |
| SD2 | CURRENT | — | 10 min | 1 |
| SD3 | STALE | The line is `Coop state check: ... left alone, log only (no warning, no more repairs until it matches): kn`, so a search for `left alone: kn` never matches. Corrected: "`grep "left alone" "$GUESTLOG"` finds no line that names `kn`; if one appears, send the log ...". The ARCHON_TRACK row and the guide's Part 3 row need the same fix | 15 min | 1 |

In-flight: `claude/issue-112-after-crash-guidance` adds `CoopSavePairing.hostRestartedNotice` and
checks CR-A to CR-E. 81 to 83 do not change, but run CR-A next to 82 and 83.

## #65 The host's colony crisis meter on the guest (CM1-CM3)

Code: `coop.colony.CoopCrisisMeterSync` (`HOST_POLL_INTERVAL_MILLIS` 5 s), `CoopCrisisMeterIntel`
(name `Colony Crises (host's meter)`, tags Colonies and Coop), `CoopCampaignReplicator` (`Coop sent
EXPEDITION_WARNING ... crisisMeter=yes`, `Coop crisis meter page: SHOW|CLEAR`), and the option
`Colony crisis meter for the guest`.

| ID | Status | Note | Time | Macs |
| --- | --- | --- | --- | --- |
| CM1 | CURRENT | Campaign: a colony and a month | 5 min + month | 1 |
| CM2 | CURRENT | — | 5 min + campaign | 1 |
| CM3 | CURRENT | — | 3 min | 1 |

## #66 Two players at one station and free screens while waiting (72-80)

Code: `coop.campaign.CoopTeleport` (`PARTNER_JOINING_TEXT`, `PARTNER_BUSY` = `Your partner is in a
dialog or menu. Try again in a moment.`), `CoopTeleportLive` (`Coop teleport: guest fleet joins its
partner at <key> ...`, `docked at <key> beside the partner`), `coop.interaction.CoopSharedStation`,
and `CoopNetPump` (`blockingNotice`, `syncSharedStationShop`: `<p> is using the shop here. ...` /
`<p> has left the shop. It is yours now.`; `leaveShop`: `<p> is using the shop at <name>. It opens
for you when they step away.`, then on frame 2 `showCoreUITab(INTEL)`).

| ID | Status | Note / corrected pass text | Time | Macs |
| --- | --- | --- | --- | --- |
| 72 | CURRENT | — | 3 min | 1 |
| 73 | CURRENT | — | 5 min | 1 |
| 74 | CURRENT | — | 5 min | 1 |
| 75 | CURRENT | — | 5 min | 1 |
| 76 | CURRENT | — | 3 min | 1 |
| 77 | STALE | `shopBounceFrames` goes back to 0 once the shop is closed, so a second press is bounced to the dialog again. The intel tab is used only when the close did not take by the next frame. Corrected: "that screen closes back to the dock dialog with `<partner> is using the shop at <name>. It opens for you when they step away.`; if it is still open a frame later, the game switches to the intel tab instead; a second hotkey press is bounced the same way". The ARCHON_TRACK row needs the same fix | 3 min | 1 |
| 78 | CURRENT | In flight: `claude/issue-142-145-146-partner-menu-pause` gives `blockingNotice` a `worldPaused` argument. A dock still pauses both maps (its PM6), so 78 should hold, but recheck the feed line after it merges | 5 min | 1 |
| 79 | CURRENT | Similar to check 54 (#68), which refuses during a market dialog or a battle; this one covers colony management and hidden bases | 3 min | 1 |
| 80 | CURRENT | — | 3 min | 1 |

In-flight: `claude/issue-86-comm-directory-claim` (CD1-CD3) and `claude/issue-80-hostile-shared-dock`
(no commits past `main` yet) are in this area, as the #66 comment says.

## Suggested issue edits for william

Corrected pass texts (replace the old text in the issue body and in the ARCHON_TRACK row):

- **#53 VC1:** "`Coop view check (data): N checks: ... 0 failures` appears; no `Coop view check could
  not run its data sweep` warning." Untick nothing; the earlier run was on an old build.
- **#55 OC2:** "about 30 s later the host log shows `Coop no BATTLE_STATUS for ... (link down)`; the
  host's reconnect countdown is up and holds the map until it runs out (60 s by default) or you
  press End session now; relaunch the guest and load its save: it reconnects through the lobby, and
  its arrival ends the countdown." Mark it "confirm in game": this text comes from reading the code.
- **#62 K5:** "the host's faction screen shows the guest's name and flag, with the host's feed line
  `Co-op: your partner changed your faction's name or flag.`; the guest's doctrine screen shows the
  host's aggression, with the guest's feed line `Co-op: your partner changed your faction's fleet
  doctrine.`"
- **#64 SD3:** "`grep "left alone" "$GUESTLOG"` finds no line that names `kn`; if one appears, send
  the log ..."
- **#66 77:** "that screen closes back to the dock dialog with `<partner> is using the shop at
  <name>. It opens for you when they step away.`; if it is still open a frame later, the game
  switches to the intel tab instead; a second hotkey press is bounced the same way."

Checks to close or fold:

- **#53 VC2:** strike it; VC2a replaces it. VC3 and VC3a are one step now (run `logs` after the
  Simulator battle).
- **OC4, OC5 (#55), INV8 (#56), NX13 (#58), LI10 (#61):** each is also a row in #79. Keep the box in
  one place only, preferably #79, where the two-Mac session runs them. In the original issue, change
  each box to "see #79".

Other edits:

- `archon-coop/TEST_GUIDE_ONE_MAC.md` Part 1 step 6: drop "quit the guest's game ... (issue #99)".
  The Simulator now keeps the link, so the view check runs with the guest connected, and that run
  covers SIM1 (#130) too. Fix Block D's K5 row and Part 3's SD3 row as above.
- On #58: after `10b7d72` (#136), add a check that the game starts and a co-op save loads with
  Nexerelin off.
- Before #82 and #83 merge, ask one of them to rename its NX16 and NX17. Before #138/#148 and #140
  merge, ask one of them to rename its IN checks.
- Out of this audit's range, but seen while reading: ARCHON_TRACK's main table has two rows numbered
  45 (the battle-view background check and the bounty "guest flies to that target"). The #67-#130
  audit should sort that out.
