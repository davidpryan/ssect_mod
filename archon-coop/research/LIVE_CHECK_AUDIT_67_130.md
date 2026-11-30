# Live-check audit: #67 to #79, #96, #100, #117, #125, #129, #130

Part of tracker #52. A paper audit of each owed in-game check against the code on `main` at
`903047d` (2026-11-29, after PRs #131, #133, #134, #135 and #137 merged). **No check here has been
run, and nothing in this file says a check passed.** Every status below comes from reading code,
`starsector-coop/docs/ARCHON_TRACK.md` ("Live checks still owed"), the issue bodies and comments
(read through the GitHub API, which returned summaries, not verbatim text), and the in-flight
`claude/*` branches. The sibling file `LIVE_CHECK_AUDIT_53_66.md` covers #53 to #66 with the same
status words.

Status words:

- **CURRENT**: the pass text matches what `main` does; run it as written.
- **STALE**: the code changed and the pass text is now wrong or misleading; corrected text given.
- **OBSOLETE**: the feature was removed or replaced.
- **DUPLICATE**: the same check as another one (named); run one, tick both.
- **BLOCKED**: needs something not yet built.

"Macs" is how many computers the check needs: **1** = two game copies on one Mac (guide 1), **2** =
two computers on a real network (guide 2). Times are rough wall-clock minutes for a person at the
keyboard once both games are installed from one clean build and a session is live; they leave out
install, launch and log collection.

## Summary

| Issue | Area | Checks | CURRENT | STALE | OBSOLETE | DUPLICATE | BLOCKED |
| --- | --- | --- | --- | --- | --- | --- | --- |
| #67 | Partner line, arrow, intel, notices (67-71) | 5 | 5 | 0 | 0 | 0 | 0 |
| #68 | Teleport to Partner (52-55) | 4 | 4 | 0 | 0 | 0 | 0 |
| #69 | Join any battle (34-41) | 8 | 8 | 0 | 0 | 0 | 0 |
| #70 | Battle view flying (59-61, 64-66) | 6 | 6 | 0 | 0 | 0 | 0 |
| #71 | Joint command, hotkeys, partner map, doctrine | 6 | 6 | 0 | 0 | 0 | 0 |
| #72 | Wallet, XP, story points, respec, Archon switches | 7 | 7 | 0 | 0 | 0 | 0 |
| #73 | Joint battles, flagship, Exchange, officer XP, refits | 8 | 8 | 0 | 0 | 0 | 0 |
| #74 | Follow Partner and partner motion | 4 | 4 | 0 | 0 | 0 | 0 |
| #75 | Nexerelin basics on the guest | 9 | 9 | 0 | 0 | 0 | 0 |
| #76 | Guest quests, host person bounties | 13 | 13 | 0 | 0 | 0 | 0 |
| #77 | Build, connect, lobby tips, state stream, BLD | 11 | 9 | 1 | 0 | 1 | 0 |
| #78 | Test tools stay out of real play | 4 | 3 | 1 | 0 | 0 | 0 |
| #79 | Two Macs: connect and link drops (NET) | 15 | 14 | 1 | 0 | 0 | 0 |
| #96 | Salvage guardians, repairs, fleet talks (GS) | 7 | 7 | 0 | 0 | 0 | 0 |
| #100 | Hidden bases, support fleets (HB, SF) | 15 | 15 | 0 | 0 | 0 | 0 |
| #117 | Crash or freeze during a session (CR1-CR8) | 8 | 6 | 0 | 0 | 2 | 0 |
| #125 | Test runner fixes, expanded run (FT, RUN3, LOG2) | 10 | 9 | 1 | 0 | 0 | 0 |
| #129 | Abandoned-station storage (AS) | 7 | 7 | 0 | 0 | 0 | 0 |
| #130 | Simulator keepalive, combat reconnect | 6 | 6 | 0 | 0 | 0 | 0 |
| **Total** | | **153** | **146** | **4** | **0** | **3** | **0** |

Headlines:

1. **Nothing is obsolete or blocked.** Every feature these checks test is on `main`. The fixes for
   #129 (PR #133) and #130 (PR #134) are merged, although `HANDOFF.md` and the issue bodies still
   name their `codex/*` branches as the place to run them from.
2. **Four pass texts are stale**: #77 check 1 (the Mac build and test path has moved to
   `coop-mac.sh test`, and three Mac failures are already known, #128), #78 T2 (a marked test
   campaign now keeps an orange line after `testoff`), #79 NET14 (`End session now` is the host's
   button; the guest's is `Give up`) and #125 LOG2 (the Terminal wording).
3. **Three duplicates**: #77 BLD3 is the standing "never tick from an old build" rule rather than a
   check; #117 CR3 is #55's OC2 plus CR1's rejoin; #117 CR8 is #64's check 81.
4. **PR #134 changed what happens when the link drops during a battle.** The fighting game now runs
   the reconnect window in combat (`CoopNetPump.pumpCombatNetwork`), and the reconnect dialogs add a
   line naming the partner's last known activity (`reconnectContextText`). The pass texts for #117
   CR4 and #55 OC4/OC5 are still true, but a person running them may now see a resume in the middle
   of the battle, which those rows never mention. See #117.
5. **Check IDs collide on in-flight branches**: `IN1`-`IN9` (#138/#148 installer) against `IN1`-`IN8`
   (#140 shared intel); `NX16`/`NX17` on both #82 and #83; `CR-B` (#112) beside #130's `CR-B1`/`CR-B2`;
   and `ARCHON_TRACK.md` on `main` has two rows numbered `45` (#76 and #78 already call them 45b and
   45a).

## In-flight branches that touch these areas

Read with `git log -p main..<branch>` on 2026-11-29. None is merged; each adds checks to
`ARCHON_TRACK.md` or changes behaviour that a check here tests.

| Branch | Adds or changes | Touches |
| --- | --- | --- |
| `claude/issue-141-follow-partner-jumps` | adds 9b-9g (Follow Partner through jump points and gates), rewrites the Follow Partner feature row | #74 |
| `claude/issue-139-guest-join-jerk` | adds LAG1-LAG4 (record mode pacing, join burst spread) | #74 (62, 63), #77 (56) |
| `claude/issue-87-networking-leftovers` | adds N87-1 to N87-5; holds the UDP state streams while the partner is in a battle; changes the motion timeline's dead zone | #74 (62 overlaps N87-1), #77 (56, 57), #79 |
| `claude/issue-142-145-146-partner-menu-pause` | adds PM1-PM9: personal screens and jump dialogs no longer pause the partner | #68 (54's "dialog or menu" refusal), #67 (69's `at <market>`) |
| `claude/issue-86-comm-directory-claim` | adds CD1-CD3 (comm-directory hiring one at a time) | #68 (54 via check 72) |
| `claude/issue-85-wallet-change-reasons` | adds 3c-3f (shared wallet causes in the Coop Partner entry) | #72, #67 (70: the intel entry gains a section) |
| `claude/issue-143-send-cargo-free-space` | adds SCR1-SCR7 (free room in Partner Exchange's Send cargo) | #73 (16), #79 (NET3) |
| `claude/issue-147-options-config-file` | adds CFG1-CFG4 (every option also in `coop_options.json.data`) | #72 (13), #67 (71's switches) |
| `claude/issue-140-share-all-intel` | adds IN1-IN8 (`coop.sharedIntel`); `Coop sent MISSION_SET` gains `intel=M` | #76 (44: watch for a person bounty listed twice) |
| `claude/issue-82-guest-nex-task-groups` / `claude/issue-83-nexerelin-gaps` | both add NX16 and NX17 (different checks) | #75 neighbours; the NX rows are in #58 (sibling audit) |
| `claude/issue-138-148-no-terminal-install-and-join` | adds IN1-IN9 (double-click installer, guest takes the host's seed) | #77 (1, 1a), #79 (setup) |
| `claude/issue-95-guest-base-kills` | adds HB5, HB6 | #100 |
| `claude/issue-94-guest-destroyed-stations` | adds ST1-ST4 | #100 (neighbour) |
| `claude/issue-93-guest-distress-calls` | adds DC1-DC4; DC2 reuses GS5's distress talk | #96 |
| `claude/issue-112-after-crash-guidance` | adds CR-A to CR-E; changes the host-restart and window-expired dialog text | #117 (CR2, CR7), #130 (ID clash with CR-B1/B2) |
| `claude/issue-116-partner-screens-on-link-drop` | adds CR-M1 to CR-M6 | #117 (CR5 is a looser CR-M1), #79 |
| `claude/issue-114-guest-crash-fleet-gains` | adds GR1-GR5 (restore the guest's fleet after a crash) | #117 (CR1) |
| `claude/issue-115-coop-safety-save` | adds CR-S0 to CR-S5 (timed host safety save) | #117 (CR8) |
| `claude/issue-120-dropped-credit-grants` | adds CR-W1, CR-W2 | #117, #79 (NET14) |
| `claude/issue-110-guard-engine-callbacks` | adds CG1 | all (no behaviour change expected) |
| `claude/issue-113-refit-sim-decision` | decision brief only | #130 (SIM2's "no join offer" changes if william says yes) |
| `claude/issue-128-mac-test-reliability` | fixes the three known Mac suite failures | #77 (1) |

---

## #67 Partner line, edge arrow, Coop Partner intel, arrival notices (67-71)

All CURRENT. Code: `coop.ui.CoopPartnerStatus` (`hudLine`, `whereText`, `activityText`,
`arrowLabel`, `BESIDE_DISTANCE = 600`), `coop.ui.CoopPartnerArrow` (`worldToUi`, `ARROW_COLOR` blue,
`BATTLE_COLOR` orange, hidden when `isShowingDialog`, `isShowingMenu` or a core tab is open),
`coop.ui.CoopPartnerIntel`, `coop.ui.CoopPartnerLog`, `coop.ui.CoopPartnerWatch`; switches
`coop.partner.hudLine`, `coop.partner.arrow`, `coop.partner.intel`, `coop.partner.notices` in
`CoopOptionsRegistry`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 67 | CURRENT | `CoopPartnerStatus.hudLine` / `whereText` / `fleetText`; `formatUnits` rounds to 50 su or 0.1k su | 5 | 1 | Teleport (#68) is part of the steps. |
| 68 | CURRENT | `CoopPartnerArrow` (`worldToUi`), `CoopPartnerStatus.arrowLabel` | 5 | 1 | The issue asks for zoomed in and out too: that settles `worldToUi`. |
| 69 | CURRENT | `CoopPartnerStatus.activityText` (`fighting <enemy> (score)`, `at <market>`), `BATTLE_COLOR` | 5 | 1 | The arrow label also gains `· in battle`. |
| 70 | CURRENT | `CoopPartnerIntel`, `CoopPartnerLog` (Recent list) | 3 | 1 | The entry now also has Cargo and Ships sections (INV, #56); #85's branch adds a Shared wallet section. Neither breaks this pass text. |
| 71 | CURRENT | `CoopPartnerLog` (`Coop: <name> arrived in <place>.` / `left <place>.`), the four `coop.partner.*` switches | 5 | 1 | |

## #68 Teleport to Partner (52-55)

All CURRENT. Code: `coop.campaign.CoopTeleport` (refusal reasons `PARTNER_IN_BATTLE`,
`PARTNER_BUSY`, `PARTNER_JUMPING`; host notice `Your partner is jumping to you.`),
`coop.campaign.CoopTeleportLive` (the move and its log line), `coop.campaign.CoopTeleportAbility`
(one-day cooldown, given back on refusal).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 52 | CURRENT | `CoopTeleportLive` logs `Coop teleport: guest fleet to <locationKey> (x, y)` | 5 | 1 | The log names the location key, not the display name. |
| 53 | CURRENT | `CoopTeleport`, `CoopTeleportLive` (host side) | 5 | 1 | |
| 54 | CURRENT | `CoopTeleport` `PARTNER_BUSY` / `PARTNER_IN_BATTLE` | 5 | 1 | As the issue says, a market dialog is a join (check 72) while "Two players at one station" is on. #142's branch stops personal screens from pausing; if it merges, re-read whether an open Intel screen still counts as "a dialog or menu" here. |
| 55 | CURRENT | `CoopTeleport` `PARTNER_JUMPING` | 5 | 1 | Timing is fiddly: the press must land during the host's jump animation. |

## #69 Join any battle (34-41)

All CURRENT. Code: `coop.joint.JoinBattleController` (`Coop join: offering battle`, `no join prompt
for battle`), `coop.joint.JoinBattleHost` (`answered request`, `<joiner> now flies <ship>`,
`deployed ... strength now`), `coop.joint.JoinBattleDialog`, `JoinBattleChoices`, `JoinBattleWire`;
fork: `cooperative-combat/.../CoOpEveryFrameCombatPlugin` (`Player 2 now flies <ship> (starsector-coop
request N)`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 34 | CURRENT | `JoinBattleController`, `JoinBattleOffer` | 5 | 1 | |
| 35 | CURRENT | `JoinBattleHost`, fork `CoOpEveryFrameCombatPlugin` | 5 | 1 | "Over Parsec with player 2's keys": the Parsec path is still offered by `JoinBattleDialog` beside the battle view. On one Mac, the host's player 2 keys at the guest's window stand in for Parsec. |
| 36 | CURRENT | `JoinBattleHost` (reserve deploy, greyed over limit) | 5 | 1 | |
| 37 | CURRENT | `JoinBattleHost` | 3 | 1 | |
| 38 | CURRENT | `JoinBattleController` / `JoinBattleDialog` | 5 | 1 | |
| 39 | CURRENT | `JoinBattleController` | 10 | 1 | Two battles. |
| 40 | CURRENT | `JoinBattleController` | 10 | 1 | Needs a second install without the fork, or with an old fork. |
| 41 | CURRENT | `JoinBattleController`, `JointMapOffer` | 5 | 1 | Joint command (`coop.jointCommand`) is off by default; turn it on first. |

## #70 Fly a ship from the battle view (59-61, 64-66)

All CURRENT. Code: `coop.joint.JointBattleViewPanel` (top line `Flying: <ship>   picture N/s, M ms
behind`), `JointBattleViewWindow`, `JointViewClock` (`MAX_DELAY_MILLIS = 400`, jitter-grown delay),
`JointPilotSender` / `JointPilotInput`, `JointRemotePilot` (`STALE_MILLIS = 600`),
`JointCommandCombatPlugin` (`idle: no partner fleet here`, `Coop battle view open on the partner's
side`, `let go (no input for 600 ms)`); fork `AimingReticle` (the cyan aim ring and cross).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 59 | CURRENT | `JoinBattleDialog.TEXT_VIEW`, `JointBattleViewPanel` | 5 | 1 | |
| 60 | CURRENT | `JointPilotInput`, fork `CoOpShipAI` (remote aim), `AimingReticle` | 5 | 1 | |
| 61 | CURRENT | `JointCommandCombatPlugin` | 5 | 1 | |
| 64 | CURRENT | `JointViewClock` (one playback offset, 25 ms dead zone) | 3 | 1 | |
| 65 | CURRENT | `JointRemotePilot.STALE_MILLIS`, `JointCommandCombatPlugin` | 10 | 2 | Needs a Windows PC and Tailscale, not only two Macs. NET6/NET7 (#79) cover the Mac-to-Mac Wi-Fi case. |
| 66 | CURRENT | `JointViewClock` | 5 | 2 | Same session as 65, or NET6. |

## #71 Joint fleet command, hotkeys, partner's tactical map, shared doctrine (8, 10-12, 25, 58)

All CURRENT. `coop.jointCommand` is off by default (`coop_options.json`), so every check here starts
by turning it on. Code: `coop.combat.CoopPartnerPilotCombatPlugin` and
`coop.joint.JointCommandCombatPlugin` (`Coop joint command: N partner ship(s)`, `restored the ally
flag`), `coop.joint.JointCommandProbePlugin` (`Coop joint probe`), `JointKeyBindings`,
`JointOrderExecutor`, `JointMapController` / `JointMapDialog` / `JointTacticalMapPanel` /
`JointTacticalMotion`, `JointDoctrine` / `JointDoctrineEdit`, `CoopBattleBridge` (`no BATTLE_STATUS
for`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 8 | CURRENT | `CoopPartnerPilotCombatPlugin`, `JointCommandCombatPlugin`, `CoopAllyLossApplier` | 10 | 1 | |
| 10 | CURRENT | `JointCommandProbePlugin` (`-Dcoop.joint.probe=...`) | 15 | 1 | Two launches. "Check 6" means the probe's sixth question in `JOINT_COMMAND.md`, not #73's check 6. Run `coop-mac.sh testoff` after. |
| 11 | CURRENT | `JointKeyBindings`, `JointOrderExecutor` | 10 | 1 | Parsec or player 2's keys. |
| 12 | CURRENT | `JointMapController`, `JointMapDialog`, `CoopBattleBridge` | 5 | 1 | The `ARCHON_TRACK.md` row still says "once the `JOINT_*` messages are wired"; they are (`JointMapController`, `JointRemoteMapSession`). Drop that phrase from the row. Since PR #134 the fighter's game also pumps the network while combat is paused, so the "no `no BATTLE_STATUS for` during the pause" part is more likely to hold, not less. |
| 25 | CURRENT | `JointDoctrine`, `JointDoctrineEdit`, `CoopOptionsView` | 10 | 1 | |
| 58 | CURRENT | `JointTacticalMotion` | 5 | 1 | |

## #72 Shared wallet, XP, story points, respec, Archon switches (2, 3, 3a, 3b, 13-15)

All CURRENT. Code: `coop.campaign.CoopSharedTreasury` (`refused a second first-session merge`,
`caught up by`), `CoopCampaignReplicator` (`Coop shared treasury running`, `Coop shared XP running`,
`Coop shared story points running`, `Coop free respec: gave back the story point the skill respec
cost`), `coop.config.CoopArchonMode` (`COVERED_ORDER`, `ARCHON_JOINT_MODE = CO_ADMIRALS`),
`coop.ui.CoopOptionsView` (`waits for Archon mode`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 2 | CURRENT | `CoopSharedTreasury`, `CoopCampaignReplicator` | 5 | 1 | "One `running` log line per side" means `Coop shared treasury running`; say so in the issue. The runner's trade step covers part of it. |
| 3 | CURRENT | `CoopSharedTreasury` (first-session merge) | 10 | 1 | |
| 3a | CURRENT | `CoopSharedTreasury` (host refuses a second merge) | 10 | 1 | Needs a save from before the first merge. |
| 3b | CURRENT | `CoopSharedTreasury` (XP catch-up, `caught up by`) | 10 | 1 | |
| 13 | CURRENT | `CoopArchonMode`, `CoopOptionsView` | 10 | 1 | `coop.jointCommand` (default off) is not an Archon rule, so "every rule reads on" still holds. #147's branch adds the same rules to `coop_options.json.data` (CFG2). |
| 14 | CURRENT | `CoopCampaignReplicator` (shared story points) | 10 | 1 | |
| 15 | CURRENT | `CoopCampaignReplicator` (free respec) | 3 | 1 | |

## #73 Joint battles, partner flagship, Partner Exchange, officer XP, refits (4-7, 16, 16a, 16b, 17)

All CURRENT. Code: `coop.combat.CoopPartnerPilot` (`coop.partnerShip` tag),
`CoopPartnerPilotCombatPlugin` (`Coop deployed the partner's flagship`, `left the partner's flagship
... in reserve`), `CoopPartnerOfficerXp` and `CoopCampaignReplicator` (`sent shares for`, `XP in the
partner's battle`), `CoopPartnerRecovery` (`dropped 1 unanswered ship(s) from the previous game`),
`coop.campaign.CoopExchangeAbility` / `CoopGift`, `coop.fleet.CoopMirrorRefits` / `CoopShipMods`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 4 | CURRENT | `CoopPartnerPilot`, `CoopAllyBattleJoin` | 5 | 1 | |
| 5 | CURRENT | `CoopPartnerPilotCombatPlugin` | 10 | 1 | Two runs (normal flagship, mothballed flagship). |
| 6 | CURRENT | `CoopPartnerPilotCombatPlugin` (Pilot Next Ship cycle) | 10 | 1 | Only matters for Parsec play; optional. |
| 7 | CURRENT | `CoopPartnerPilot` | 5 | 1 | |
| 16 | CURRENT | `CoopExchangeAbility`, `CoopGift` | 10 | 1 | #143's branch adds free-room lines to Send cargo (SCR1-SCR7); this pass text stays true. |
| 16a | CURRENT | `CoopPartnerOfficerXp`, `CoopCampaignReplicator` | 10 | 1 | |
| 16b | CURRENT | `CoopPartnerRecovery` | 10 | 1 | |
| 17 | CURRENT | `CoopMirrorRefits`, `CoopShipMods` | 10 | 1 | |

## #74 Follow Partner and partner motion (9, 9a, 62, 63)

All CURRENT. Code: `coop.campaign.CoopFollowPartnerAbility`, `CoopFollowSteering`,
`coop.net.CoopNetPump` (`Coop interpolation delay ->`, `INTERP_DELAY_NARROW_CALM_MILLIS`, `Coop
partner stream rate ->`), `coop.fleet.CoopMotionTimeline`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 9 | CURRENT | `CoopFollowSteering`, `CoopFollowPartnerAbility` | 5 | 1 | "About 125 units" is half the default `coop.followDistance` of 250; with another distance it is half of that. #141's branch adds 9b-9g (following through jumps) and changes how the partner is looked up. |
| 9a | CURRENT | `CoopNetPump` | 5 | 1 | |
| 62 | CURRENT | `CoopNetPump`, `CoopMotionTimeline` | 5 | 1 | Needs `-Dcoop.debug.diagnostics=true`. N87-1 on #87's branch is the same steps with a tighter pass (drift EMA within about ±50 ms); if #87 merges, run them together. |
| 63 | CURRENT | `CoopFollowSteering` | 5 | 1 | |

## #75 Nexerelin basics on the guest (19-24, 31-33)

All CURRENT. Needs Nexerelin 0.12.3 and its libraries on both copies; check 20 uses `runcode`
(Console Commands). Code: `coop.fleet.CoopNpcFleetSuppressor` (`Coop guest Nexerelin pass removed N
more script(s) and M listener registration(s)`), `coop.compat.nex.CoopNexGuestScripts`,
`CoopMarketOwnershipSync` (`Coop market owner`, `Coop new NPC market`, `Coop refused guest market
owner`), `CoopMirrorBattleGuard` (`back out of the local battle`), `CoopNexCompat` (off-switch feed
line), `CoopCampaignReplicator` (`GUEST_REP_DELTA faction pair`, `applied the guest's faction relation
move`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 19 | CURRENT | `CoopNpcFleetSuppressor`, `CoopNexGuestScripts` | 3 | 1 | |
| 20 | CURRENT | `CoopMarketOwnershipSync` | 10 | 1 | Includes a save, quit and reconnect. |
| 21 | CURRENT | `CoopMarketOwnershipSync` (guest owner verdict) | 20 | 1 | A guest invasion takes setup (marines, a weak market). |
| 22 | CURRENT | `CoopMarketOwnershipSync` (new NPC market) | 30+ | 1 | Waits for Nexerelin to send an expedition; can take long game time. |
| 23 | CURRENT | `CoopMirrorBattleGuard` | 10 | 1 | Friendly fleets joining guest battles is #51 (no branch commits yet). |
| 24 | CURRENT | `CoopNexCompat` | 5 | 1 | |
| 31 | CURRENT | `CoopCampaignReplicator`, `CoopRepDelta` | 15 | 1 | |
| 32 | CURRENT | `CoopCampaignReplicator` (no echo) | 10 | 1 | |
| 33 | CURRENT | `CoopCampaignReplicator` | 5 | 1 | |

Main's last commit (#137) only moved `Nex_` rule commands behind `CoopNexAction` so the mod loads
without Nexerelin; it does not change these checks.

## #76 The guest's own quests and the host's person bounties (26-30, 44, 45b, 46-51)

All CURRENT. Code: `coop.compat.quests.CoopGuestQuestFleetSync` (`Coop guest quest fleet kept: ...
mission-important`, `Coop guest quest fleets on the host`, tooltip `the partner's quest`),
`coop.fleet.CoopFleetMirror`, `CoopCampaignReplicator` (`Coop sent BOUNTY_SET bounties=N`),
`coop.campaign.CoopPersonBountyIntel` (`Personal Bounty - <name>`, `Bounty Completed - <name>`),
`CoopBountyAuthority` (`bounty paid for the partner's kill`), `CoopPartnerKillBattle`,
`CoopCreditTransfer` (`Bounty payout:`, `Your partner collected the bounty on`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 26 | CURRENT | `CoopGuestQuestFleetSync` | 10 | 1 | |
| 27 | CURRENT | `CoopGuestQuestFleetSync`, `CoopFleetMirror` | 5 | 1 | |
| 28 | CURRENT | `CoopGuestQuestFleetSync` | 10 | 1 | |
| 29 | CURRENT | `CoopGuestQuestFleetSync` | 10 | 1 | |
| 30 | CURRENT | `CoopGuestQuestFleetSync` | 5 | 1 | |
| 44 | CURRENT | `CoopCampaignReplicator`, `CoopPersonBountyIntel` | 5 | 1 | If #140's branch (`coop.sharedIntel`) merges, check the bounty is not also listed as a shared intel copy. |
| 45b | CURRENT | `CoopPersonBountyIntel`, mirror hostility | 10 | 1 | `ARCHON_TRACK.md` numbers this row `45`, like #78's row; rename it `45b` there. |
| 46 | CURRENT | `CoopBountyAuthority`, `CoopPartnerKillBattle` | 10 | 1 | |
| 47 | CURRENT | `CoopCreditTransfer` | 10 | 1 | |
| 48 | CURRENT | `CoopBountyAuthority` | 15 | 1 | Needs a target fleet with two ships of the flagship's hull. |
| 49 | CURRENT | vanilla path, `CoopPersonBountyIntel` | 10 | 1 | |
| 50 | CURRENT | `CoopCampaignReplicator` | 3 | 1 | |
| 51 | CURRENT | `CoopPersonBountyIntel` | 10 | 1 | The 10-day solo expiry needs time to pass in a solo load. |

## #77 Build, connect, lobby tips, state stream (1, 1a, 18, 42, 43, 56, 57) and BLD1-BLD4

Code: `coop.ui.CoopBackgroundRun` (`Coop keeps this game running while its window is in the
background (...)`), `coop.handshake.CoopContentFingerprint` (`content hulls: host=... guest=...`),
`coop.campaign.CoopExchangeText` (Unavailable / Ready lines), `coop.ui.CoopSessionTips` (`Co-op is
live with`, `Coop session tips shown`), `coop.net.CoopCadenceController` (`REASON_CLEAN = "clean 30
s"`) and `CoopNetPump` (`Co-op: state stream <hz> Hz - <reason>`), `coop.net.CoopNetService` (`Coop
TCP outbound <type> ... frame is`), `archon-coop/mac/coop-mac.sh` (`show`, `check`, the build check
shared with the runner since #131), `coop.ui.CoopDesyncDialog` (`Co-op: builds differ: host ...,
guest ... (COOP-MODS) - install the same build on both games and restart.`) and `CoopDesyncReason`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| 1 | **STALE** | `starsector-coop/build.gradle`; `coop-mac.sh test` | 10 | 1 | See below. |
| 1a | CURRENT | `CoopBackgroundRun` | 5 | 1 | The log line now goes on with the setting and the reason; match on its start. #138's branch (installer, IN1-IN9) would change how both copies are set up. |
| 18 | CURRENT | `CoopContentFingerprint` (`content hulls:`) | 10 | 1 | Put the CSV back afterwards. |
| 42 | CURRENT | `CoopExchangeText` | 3 | 1 | |
| 43 | CURRENT | `CoopSessionTips` | 3 | 1 | Since #118 a campaign marked by `testcampaign mark=true` gets one more orange line on every session. |
| 56 | CURRENT | `CoopCadenceController`, `CoopNetPump`, `CoopPeerLink` | 3 | 1 | |
| 57 | CURRENT | `CoopNetService`, `coop.fleet.CoopNpcFleetReplicator` | 15 | 1 | Needs a late-game or Nexerelin sector with a few hundred NPC fleets. |
| BLD1 | CURRENT | `coop-mac.sh check` (`show`), runner `buildcheck` | 5 | 1 | |
| BLD2 | CURRENT | `CoopTestDrive` `hello.build`, `.gitignore` has `coopbot-reports/` | 10 | 1 | |
| BLD3 | DUPLICATE | — | — | — | Not a check: it is the standing rule in `CONTRIBUTING.md` and `HANDOFF.md` ("never tick from an old build"). Make it a note on #52 and drop the box, so #77 can close. |
| BLD4 | CURRENT | `CoopDesyncDialog`, `CoopDesyncReason` (commit preferred over version) | 10 | 1 | Needs two builds; the simplest is one copy installed from a commit before the other. |

**Check 1, corrected text.** The issue says "Run `gradlew clean test build` on a machine with the
game. Pass: green." `ARCHON_TRACK.md` adds "including the two new test classes", which no longer
names anything. `HANDOFF.md` gives the Mac path as `archon-coop/mac/coop-mac.sh test` (unit tests
against that game's jars), and #128 records three Mac suite failures that are already known.
Suggested text: *"`./archon-coop/mac/coop-mac.sh install`, then `./archon-coop/mac/coop-mac.sh test`
for each copy. Pass: the build succeeds and the only test failures are the three Mac baseline
failures in #128 (none once #128's fix merges); paste the summary line."*

## #78 Test tools stay out of real play (T1-T3, 45a)

Code: `coop.debug.CoopTestTools` (`activeInThisLaunch`, `noticeLines`; since #118 it also names "the
full test run's seeding"), `coop.CoopModPlugin` (`Coop test tools are on in this launch`),
`coop.ui.CoopSessionTips` (orange lines), `coop.debug.CoopTestSeed` (`noticeLines`: the orange
"marked as a co-op test campaign" line), `coop.debug.CoopSelfTest` (`Coop selftest script refused`),
`coop.debug.CoopRecordMode` (#135), `coop.joint.JointCommandCombatPlugin` (45a lines), fork
`CoOpShipAI` (test-run AI), `coop-mac.sh show` (`Test tools:   none (ready for real play)`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| T1 | CURRENT | `CoopTestTools`, `CoopModPlugin`, `CoopSessionTips` | 5 | 1 | |
| T2 | **STALE** | `coop-mac.sh testoff` / `show`, `CoopTestSeed.noticeLines`, `CoopRecordMode` | 5 | 1 | See below. |
| T3 | CURRENT | `CoopSelfTest` | 10 | 2 | The one-Mac half (the script runs) needs only one Mac. |
| 45a | CURRENT | `JointCommandCombatPlugin` (`the AI flies`, `so the AI never flies their ship`), fork `CoOpShipAI` | 15 | 1 and 2 | Three setups; the third needs a partner on another computer. |

**T2, corrected text.** Two things changed after the issue was written. PR #118: a campaign the full
run marked with `testcampaign mark=true` shows an orange line on every session, flags or no flags
(`CoopSessionTips` calls `CoopTestSeed.noticeLines`). PR #135: record mode (`-Dcoop.record=1`) is not
a test tool, `testoff` leaves it on, and `check` shows it on its own `Record mode:` line. Suggested
text: *"`coop-mac.sh testoff`, relaunch, load a campaign the full run never marked. Pass: no orange
test-tool lines; `coop-mac.sh check` prints `Test tools:   none (ready for real play)` for each copy
(a `Record mode: on` line may remain; that is not a test tool). On a campaign that `testcampaign
mark=true` marked, one orange `marked as a co-op test campaign` line still shows; that is
expected."*

## #79 Two Macs on one Wi-Fi: connect and link drops (NET1-NET15)

The NET rows live in `archon-coop/TEST_GUIDE_TWO_MACS.md`, not in `ARCHON_TRACK.md`. Most are
deliberate reruns of one-Mac checks over a real network; they are marked CURRENT, with the one-Mac
check named, because the network is what they test. Code for the drop checks:
`coop.net.CoopNetPump` (drop detection, `Co-op: connection restored - session resumed.`),
`coop.net.CoopReconnectCoordinator` (60 s default window, `CoopNetStartupConfig`),
`coop.ui.CoopReconnectHostDialog` (`End session now`), `coop.ui.CoopReconnectGuestDialog` (`Give
up`), `CoopLinkQuality`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| NET1 | CURRENT | `CoopLinkHud`, `CoopHudState` | 3 | 2 | |
| NET2 | CURRENT | `CoopSharedTreasury` | 2 | 2 | Network rerun of #72 check 2. |
| NET3 | CURRENT | `CoopExchangeAbility`, `CoopGift` | 5 | 2 | Network rerun of #73 check 16. |
| NET4 | CURRENT | `CoopFollowSteering` | 3 | 2 | Network rerun of #74 check 9. |
| NET5 | CURRENT | `CoopTeleport`, `CoopPartnerStatus`, `CoopPartnerArrow` | 5 | 2 | Network rerun of 52, 67, 68. |
| NET6 | CURRENT | `JointBattleViewPanel`, `JointViewClock` | 5 | 2 | Network rerun of 59 and 66. |
| NET7 | CURRENT | same | 5 | 2 | |
| NET8 | CURRENT | `coop.convo` listen-in | 5 | 2 | Network rerun of LI2-LI4 (#61). |
| NET9 | CURRENT | `CoopPartnerIntel` (cargo view) | 2 | 2 | Network rerun of INV1 (#56). |
| NET10 | CURRENT | `coop.missions.CoopSharedMissions` | 3 | 2 | Network rerun of M1 (#60). |
| NET11 | CURRENT | `coop.save.CoopSavePairing` | 10 | 2 | Network rerun of check 81 (#64). |
| NET12 | CURRENT | `CoopNetPump`, `CoopReconnectCoordinator` | 3 | 2 | The countdown headline now ends with a line naming the partner's last known activity, or `No response from <name>; the cause is not known.` (#134, `reconnectContextText`). |
| NET13 | CURRENT | same | 3 | 2 | |
| NET14 | **STALE** | `CoopReconnectHostDialog`, `CoopReconnectGuestDialog` | 5 | 2 | See below. #120's branch changes what happens to credit grants when a session ends this way (CR-W1). |
| NET15 | CURRENT | same | 5 | 2 | Exploratory: record which of the two outcomes happened. |

The issue's setup note ("move `coopbot-reports/` out or update to a `main` with PR #48's
`.gitignore`") can go: `.gitignore` on `main` has `coopbot-reports/`. Also listed on this issue: OC4,
OC5, LI10, INV8 and NX13 from #55, #61, #56 and #58 (sibling audit); with PR #134 merged, OC5's
resume can now happen while the battle is still running.

**NET14, corrected text.** "Mac B's Wi-Fi off; on the countdown press **End session now**". Mac B
is the guest (NET1), and `End session now` is the host's option; the guest's dialog offers `Give up`.
Suggested text: *"Mac B's Wi-Fi off; on Mac A's countdown press **End session now**, then Mac B's
Wi-Fi on. Pass: the session ends on both; Mac B reconnects through the lobby (Ready, then Start
again) and play goes on in the same world. Optional second run: press **Give up** on Mac B instead."*

## #96 Salvage site guardians and repairs, fleet talks on the guest (GS1-GS7)

All CURRENT. The issue body has only one-line summaries; the steps and pass text are in
`ARCHON_TRACK.md` ("Salvage sites and fleet conversations"). Code: `coop.campaign.CoopCampaignReplicator`
(`Coop applied SITE_STATE entity=...`), `CoopSkeletonMutationWatcher`, `CoopWorldDelta`,
`coop.fleet.CoopFleetTalk` (`Coop FLEET_TALK <outcome> ...`, `UNDISTRESS`, `UNRESPOND`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| GS1 | CURRENT | `CoopCampaignReplicator` (SITE_STATE), `CoopSkeletonMutationWatcher` | 15 | 1 | |
| GS2 | CURRENT | same | 20 | 1 | Needs a Coronal Hypershunt and a fleet that can beat its guardians. |
| GS3 | CURRENT | same | 10 | 1 | Needs the repair's cost on hand and a colony within 10 ly. |
| GS4 | CURRENT | same | 20 | 1 | Cryosleeper plus a colony within 10 ly. |
| GS5 | CURRENT | `CoopFleetTalk` (`undistress`) | 20 | 1 | Ships in distress are random; can take long. #93's branch (DC2) reuses this talk for the guest's own distress calls. |
| GS6 | CURRENT | `CoopFleetTalk` (`unrespond`) | 15 | 1 | |
| GS7 | CURRENT | `CoopFleetTalk` | 5 | 1 | |

## #100 Hidden bases and guest support fleets (HB1-HB4, SF1-SF11)

All CURRENT. PR #102 is merged (the issue's comment still says to wait for it or run from
`claude/project-thread-nmtd3b`). The host needs a colony with a military base or high command. Code:
`coop.campaign.CoopBaseAuthority` (`Coop moved N mirrored base(s) to the host's name and orbit`),
`CoopBasePlace`, `CoopBaseRecord`; `CoopSupportFleets` (intel texts, `carried out the guest's support
fleet order`), `CoopSupportFleetHostLive` (`Coop launched the guest's support fleet id=g...`, host
feed), `CoopSupportFleetGuestLive`, `CoopPartnerSupportFleetIntel` (`caught up with the guest`, `Coop
took over the host's support fleet`), `CoopRemoteSupportFleetIntel`, `CoopSupportFleetsBridge`
(bridge `archon` lists `supportFleets`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| HB1 | CURRENT | `CoopBaseAuthority`, `CoopBasePlace` | 10 | 1 | |
| HB2 | CURRENT | same | 10 | 1 | 30 game days. |
| HB3 | CURRENT | same | 5 | 1 | |
| HB4 | CURRENT | same | 10 | 1 | #95's branch adds HB5/HB6 (guest destroys a base). |
| SF1 | CURRENT | `CoopSupportFleetHostLive`, `CoopSupportFleets` | 10 | 1 | |
| SF2 | CURRENT | `CoopSupportFleets` | 10 | 1 | Game time while it travels. |
| SF3 | CURRENT | `CoopSupportFleets` | 5 | 1 | |
| SF4 | CURRENT | `CoopPartnerSupportFleetIntel` | 10 | 1 | |
| SF5 | CURRENT | `CoopSupportFleets` | 5 | 1 | |
| SF6 | CURRENT | `CoopSupportFleets`, `CoopPartnerSupportFleetIntel` | 15 | 1 | |
| SF7 | CURRENT | `CoopSupportFleets` | 5 | 1 | |
| SF8 | CURRENT | `CoopPartnerSupportFleetIntel` | 15 | 1 | |
| SF9 | CURRENT | `CoopSupportFleetRecord` | 10 | 1 | |
| SF10 | CURRENT | `CoopOptionsRegistry`, `CoopArchonMode` | 5 | 1 | |
| SF11 | CURRENT | `CoopSupportFleetHostLive` (one launch per id) | 10 | 2 | |

## #117 A game crashes or freezes during a session (CR1-CR8)

None of CR1-CR8 is in `ARCHON_TRACK.md` (the issue says to add them with the first crash-recovery
PR; none has merged). Five unmerged branches add their own crash rows (CR-A..E, CR-M1..6, GR1..5,
CR-S0..5, CR-W1..2). Code: `coop.net.CoopNetPump` (drop detection, `pumpCombatNetwork`,
`reconnectContextText`, `Co-op: connection restored - session resumed.`),
`CoopReconnectCoordinator` (60 s window), `coop.ui.CoopReconnectGuestDialog` (`Connection to <host>
lost. Reconnecting - ...`), `CoopReconnectHostDialog`, `coop.ui.CoopDesyncDialog` (`GRACE_EXPIRED`:
`The co-op session was not resumed: the reconnect window closed before the link came back.`),
`coop.combat.CoopBattleBridge` (`no BATTLE_STATUS for ... (link down)`),
`coop.joint.JointCommandCombatPlugin` (`... lost connection while flying a ship. Battle paused. Their
ship sits idle until they are back.`), `coop.save.CoopSavePairing`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| CR1 | CURRENT | `CoopNetPump`, `CoopReconnectHostDialog`, lobby rejoin | 15 | 1 | The host's headline now ends with the context line from #134. #114's branch adds a fleet-restore offer at this rejoin (GR1). |
| CR2 | CURRENT | `CoopReconnectGuestDialog` | 15 | 1 | Exploratory ("record the exact dialogs"). #112's branch answers it with new text (CR-A, CR-D); if #112 merges, replace CR2 with CR-A. |
| CR3 | DUPLICATE | `CoopBattleBridge` | 10 | 1 | Same as OC2 in #55 (guest in its own battle, game quit, host free after about 30 s), plus CR1's rejoin. Run once, tick both; or drop CR3 and add "then rejoin as CR1" to OC2. |
| CR4 | CURRENT | `JointCommandCombatPlugin`, `CoopNetPump.pumpCombatNetwork` | 15 | 1 | Still true. Since #134 the fighting game also starts the 60 s reconnect window during the battle, so after the battle the fighter may already be in, or past, the window. Record which. #116's branch adds CR-M2 for the partner's side. |
| CR5 | CURRENT | `CoopMarketSyncGate`, reconnect dialogs | 10 | 1 | #116's branch has a sharper version (CR-M1); if #116 merges, CR5 becomes a duplicate of CR-M1. |
| CR6 | CURRENT | `CoopNetPump`, `CoopReconnectCoordinator` | 5 | 1 | `kill -STOP` / `kill -CONT` on the guest's process. |
| CR7 | CURRENT | `CoopDesyncDialog` `GRACE_EXPIRED` | 5 | 1 | Text matches `main`. #112's branch changes the expired dialog to name each role's next step (CR-E); update this pass text if it merges. |
| CR8 | DUPLICATE | `CoopSavePairing` | 10 | 1 | Same pass as check 81 in #64 (`Coop save pairing MATCHED`, no pairing message) and NET11, after a force quit instead of a clean quit. #115's branch (CR-S2) makes it stricter. Keep the force-quit step as a note on 81. |

## #125 Test runner fixes and the expanded run's game side (FT1-FT8, RUN3, LOG2)

Code: `archon-coop/test-bot/coopbot/drive.py` (`ENGAGE_OPTIONS`, `AFTER_PRESSES`, `pressed <option>
on the host's encounter`, YOUR TURN for recovery), `coop.debug.CoopTestHarness` (`Coop harness closed
the core screen`), `coop.debug.CoopTestHelpQuiet` (`Coop test bridge: this campaign's help popups are
held back while the bridge is on ...`), `coop.debug.CoopTestAutoDeploy` and
`CoopTestHarnessCombatPlugin` (`Coop harness combat auto-deploy ...`), `coop.debug.CoopTestSeed`
(`testcampaign`, `seed`), `coop.debug.CoopBridgeAccess` (`verbs=...full`), `coop-mac.sh logs`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| FT1 | CURRENT | `drive.py` `ENGAGE_OPTIONS` | 10 | 1 | One `drive` run covers FT1-FT3. |
| FT2 | CURRENT | `drive.py` `AFTER_PRESSES`, `CoopTestHarness` | (FT1) | 1 | |
| FT3 | CURRENT | `CoopTestHelpQuiet` | (FT1) | 1 | Needs help popups on in that campaign. |
| FT4 | CURRENT | `CoopTestHelpQuiet` (saves keep the popups on) | 10 | 1 | |
| RUN3 | CURRENT | `drive.py` (no `RECOVERY_CONTINUE` when a ship was lost) | 10 | 1 | Not in `ARCHON_TRACK.md`; add the row. |
| FT5 | CURRENT | `drive.py` `games` step, shared build check (#131) | 5 | 1 | Close to BLD1 (#77) but a different command; not a duplicate. |
| FT6 | CURRENT | `coop-mac.sh logs` | 3 | 1 | Since #135 the zip also holds the record-mode recordings; the pass text still holds. |
| LOG2 | **STALE** | `coop-mac.sh logs` | 3 | 1 | See below. Not in `ARCHON_TRACK.md`; add the row. |
| FT7 | CURRENT | `CoopTestAutoDeploy`, `CoopTestHarnessCombatPlugin` | 5 | 1 | |
| FT8 | CURRENT | `CoopTestSeed`, `CoopBridgeAccess`, `CoopSessionTips` | 10 | 1 | |

**LOG2, corrected text.** The issue's pass says the Terminal prints "no run report was found".
`coop-mac.sh logs` actually prints `Run report:   none under ./coopbot-reports (run coop-mac.sh logs
from the folder you ran drive in)`. Suggested pass: *"the zip still holds both logs, and the Terminal
prints `Run report:   none under ./coopbot-reports ...`."*

## #129 Abandoned-station shared storage (AS1-AS7)

All CURRENT. The fix is merged (PR #133); the issue body and its comment still point at
`codex/111-abandoned-station-storage`. Code: `coop.campaign.CoopMarketLookup.find` (economy first,
then entity markets in every location), `CoopStorageUnlockSync`, `CoopCampaignReplicator` (`Coop
applied MARKET_TXN market=... submarket=... <kind>:<item> qty=...`, `Coop MARKET_TXN ignored as a
duplicate`, `Coop MARKET_TXN dropped: no host-side market`, `Coop market sync gate timed out`).

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| AS1 | CURRENT | `CoopMarketLookup`, `CoopCampaignReplicator` | 10 | 1 | New campaign; fly to Corvus. |
| AS2 | CURRENT | same | 3 | 1 | |
| AS3 | CURRENT | same | 10 | 1 | |
| AS4 | CURRENT | `CoopCampaignReplicator` (dedup) | 20 | 1 or 2 | Cutting the link mid-action is easier on two Macs (Wi-Fi off); on one Mac, `kill -STOP` the guest. |
| AS5 | CURRENT | `CoopMarketLookup` | 30 | 1 | Two more stations to reach. |
| AS6 | CURRENT | recovery procedure in `archon-coop/features/abandoned-station-storage/HANDOFF.md` | 45 | 1 | Needs backed-up copies of an old affected save pair. |
| AS7 | CURRENT | `CoopMarketLookup` (diagnosis) | 10 | 1 | No bridge verb reads an entity's market; it needs Console Commands `runcode` or a new verb. |

## #130 Simulator keepalive and combat reconnect (SIM1-SIM4, CR-B1, CR-B2)

All CURRENT. The fix is merged (PR #134); the issue still names
`codex/issue-99-119-combat-reconnect`. Code: `coop.combat.CoopBattleBridge.onCombatFrame` and
`isCampaignSimulator` (`engine.isInCampaignSim()`), `setSimulatorNetworkPump`; `coop.net.CoopNetPump`
(`pumpSimulatorNetwork`, `pumpCombatNetwork`, `Coop is in a Simulator battle during the session;
keeping the link alive`, feed `Co-op: <name> is in a Simulator battle. The session stays connected.`,
`reconnectContextText`); `coop.net.CoopStallNotice` (`REASON_SIMULATOR`); the reconnect dialogs'
`contextText`.

| # | Status | Implemented by | Time | Macs | Notes |
| --- | --- | --- | --- | --- | --- |
| SIM1 | CURRENT | `CoopBattleBridge`, `CoopNetPump.pumpSimulatorNetwork` | 3 | 1 | |
| SIM2 | CURRENT | `CoopBattleBridge` (Simulator never enters the battle lifecycle) | 3 | 1 | If william decides #113 the other way (the partner may join a refit Simulator battle), "no join offer" changes. |
| SIM3 | CURRENT | same | 5 | 1 | |
| SIM4 | CURRENT | same, the pump runs while paused | 3 | 1 | |
| CR-B1 | CURRENT | `CoopNetPump.pumpCombatNetwork`, `CoopReconnectCoordinator` | 10 | 2 | Close to OC5 (#55), where the guest is flying a ship; CR-B1 has the guest on the map. |
| CR-B2 | CURRENT | same, `reconnectContextText` | 10 | 2 | #112's branch uses the ID `CR-B` for a different check; rename one of them. |

---

## Suggested issue edits for william

These are suggestions only; nothing here was changed on GitHub.

1. **#77 check 1**: replace the `gradlew clean test build` line with the `coop-mac.sh install` /
   `coop-mac.sh test` text above, naming #128's known failures. Drop "including the two new test
   classes" from the `ARCHON_TRACK.md` row.
2. **#77 BLD3**: turn the box into a note ("only tick checks seen on a current build") so #77 can close.
3. **#78 T2**: use the corrected text above (marked test campaigns, record mode).
4. **#79 NET14**: "on Mac A's countdown press End session now" (and optionally Give up on Mac B), in the
   issue and in `TEST_GUIDE_TWO_MACS.md`. Remove the `coopbot-reports` setup note.
5. **#125 LOG2**: match the real Terminal line. Add RUN3 and LOG2 rows to `ARCHON_TRACK.md`.
6. **#117**: mark CR3 as run-with OC2 (#55) and CR8 as run-with check 81 (#64); add CR1-CR8 to
   `ARCHON_TRACK.md`; add a line to CR4 asking whether the fighter's reconnect window was already
   running when the battle ended (PR #134).
7. **#129, #130, #100**: say the fixes are merged (PRs #133, #134, #102) and run from `main`.
   `HANDOFF.md` still lists #99/#119 and #111 as unmerged branches; its in-flight table needs the same fix.
8. **#96**: copy the GS1-GS7 steps and pass text from `ARCHON_TRACK.md` into the issue, as the other
   live-check issues do.
9. **`ARCHON_TRACK.md` numbering**: rename the two `45` rows to `45a` (test tools, #78) and `45b`
   (bounty, #76); drop "once the `JOINT_*` messages are wired" from check 12.
10. **ID collisions before merging**: ask #140's branch to rename its `IN1`-`IN8` (for example `SI1`-`SI8`),
    since #138/#148 use `IN1`-`IN9`; ask #82 and #83 to agree on `NX16`/`NX17`; ask #112 to rename
    `CR-A`..`CR-E` away from `CR-B`, which reads as #130's `CR-B1`/`CR-B2`.
11. **#72 check 2**: name the log line, `Coop shared treasury running`.
