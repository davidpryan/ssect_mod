# When one player's game pauses the other's

Issue #145: every situation where one player's action pauses or holds the partner's game, what
the code does now, the recommended default, and the rows that need william's decision. Issue #142
settled two rows (personal screens and quick actions do not pause the partner; the pause key stays
shared). Issue #146 turned the rest into switches on the Coop Options page.

Line numbers are for `main` after the #142/#145/#146 branch; search for the method name if they
have moved.

## How a pause reaches the partner

The host decides. `CoopSharedPauseCoordinator.effectivePaused()` (`coop/time`) is the OR of six
terms: the host's key intent, the host's screen intent, the guest's key intent, the guest's screen
intent, either player in combat, and the reconnect hold. The host applies it to its own clock in
`CoopNetPump.syncHostSharedPause` (line 7138), and `TIME_SNAPSHOT` carries it to the guest, at once
on a pause or fast-forward edge (PR #26) and otherwise five times a second.

- **Host screens.** Vanilla pauses the host's engine when the host opens a screen. The pump sees
  that pause edge and, before #142, recorded every such edge as the host's intent. Now it asks
  `CoopPauseSituations` first: an edge under a screen that does not pause the partner stays on the
  host's game, and the pump unpauses the host's clock so the world runs on
  (`isHostLocalScreenPause`). If the host's clock then does not move for 45 frames, the pump falls
  back to a shared pause until the screen closes (`hostClockStalledUnderScreen`, line 7245), so the
  guest can never run ahead of a host that is not advancing (the guest's clock reconciler never
  rewinds). A host screen that does pause the partner is a level read every frame
  (`setHostScreenPauseIntent`, fork #25), like the guest's, so it holds even when the host opened
  it while the world was already paused for something else. Under the host's own dialog vanilla
  owns the host's clock, as it does the guest's. The HUD names it `paused by your screen` on the
  host and `paused by host's screen` on the guest; the stall fallback reads the same.
- **Guest screens.** `syncGuestSharedPauseIntent` (line 7290) sends `PAUSE_INTENT` source `SCREEN`
  whenever "this screen pauses the partner" changes. The guest's own clock follows the host's
  snapshot, except under its own interaction dialog, where vanilla keeps it
  (`maybeApplyTimeSnapshot`, line 7488).
- **The pause key.** `CoopHostPauseInputListener` on the host and `CoopCampaignInputBlocker` on the
  guest consume `GENERAL_PAUSE` and turn it into an intent, so it always pauses both.
- **Which situation.** `CoopNetPump.pauseSituationOf` (line 7344) reads the campaign UI into
  `CoopPauseSituations.Screen`, and `CoopPauseSituations.classify` sorts it: an interaction dialog
  first (Listen in copy, then a market, then a jump point or warning beacon, else a plain dialog),
  then the colony tab, then any other core tab or the game menu, then a bare popup.

## The table

"Pauses now" is the behaviour on this branch, with the default settings. "Before" is `main` before
#142. The switch is the `coop.pause.*` key on the Coop Options page (host policy, read-only on the
guest), and every switch is under the master switch `coop.pause.partnerMenus` (on by default).

| # | Situation | Code | Before | Pauses now (default) | Switch | Why | Unclear? |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Intel, map, cargo, fleet, refit, character tabs opened from the campaign map | `pauseSituationOf` -> `PERSONAL_SCREEN` | host: yes; guest: yes (`coop.pauseOnGuestScreens`, default on) | no | `coop.pause.personalScreens` (off) | Local views; settled by #142 | no |
| 2 | Codex | not a core tab in the API (`CampaignUIAPI.cmdCodex()`), so it most likely reads as a bare popup and lands in row 4; unconfirmed until a live check | yes | no | `coop.pause.quickActions` (likely) | Local view; both switches are off by default, so it does not pause either way | no |
| 3 | Game menu (Esc: options, save, load, quit) | `isShowingMenu()` -> `PERSONAL_SCREEN` | yes (hardwired on the guest) | no | `coop.pause.personalScreens` | #142 lists options as personal. A save still stops the saving game's own frames while it writes, and a host save makes the guest autosave (`CoopSaveCheckpoint`) | yes: question 3 |
| 4 | Confirmation and ability popups (transponder in a system with patrols, ability prompts) | `isShowingDialog()` with no core tab and no interaction dialog -> `QUICK_ACTION` | yes | no | `coop.pause.quickActions` (off) | Short, change nothing shared; settled by #142 | no |
| 5 | A jump point's dialog (system, gravity well, hyperspace), a warning beacon's dialog | interaction target `JumpPointAPI` or tag `warning_beacon` (`isQuickActionTarget`, line 7378) -> `QUICK_ACTION` | yes | no | `coop.pause.quickActions` | Short; settled by #142. The jump point is still claimed (`CoopInteractionGate`), so the partner cannot open a dialog of their own for those seconds, but their map orders now work and the notice says the game keeps running (`applyLocalBlocking`, line 10479) | which entities count: question 2 |
| 6 | Other interaction dialogs: planets, derelicts, salvage and survey, NPC fleet conversations, stations without a market, gates, comm relays and other objectives, the mod's own dialogs (mark, lobby, join battle) | `ENTITY_DIALOG` | yes | yes | `coop.pause.entityDialogs` (on) | Many change shared state (salvage, objective takeovers, fleet encounters that can start a battle); kept as before until william rules | **yes: question 1** |
| 7 | Dialog at a market (docked at a station or colony, including its trade, ship market, refit and storage screens; hidden and hostile markets too) | `isMarketTarget` (line 7392) -> `MARKET_DIALOG` | yes | yes, always | none (listed in `CoopOptionsRegistry.notConfigurable`) | Phase 12: trades are settled against the market as it was when the dialog opened; a running world would sell moved stock and prices. With `coop.shareStations` both players can be docked at once | **yes: question 4** |
| 8 | Colony management screen (`CoreUITabId.OUTPOSTS`) | `COLONY_SCREEN`; also claims `coop:colony-management` | host: yes; guest: yes (it was a core tab under `pauseOnGuestScreens`) | yes | `coop.pause.colonyScreen` (on) | `COLONY_MGMT` ships absolute state, so the month tick running underneath an edit is the risk; one editor at a time either way | yes: question 1 |
| 9 | Listen in: watching the partner's conversation in the read-only copy | dialog plugin `CoopConvoMirrorDialog` -> `LISTEN_IN` | yes | yes | `coop.pause.listenIn` (on) | The conversation it copies pauses anyway under row 6; the copy only matters with that switch off | yes: question 5 |
| 10 | A battle, either player's | `CoopBattleBridge` -> `setEitherInCombat` (lines 529, 852, 897, 1537) | yes | yes, always | none (`notConfigurable`: combat auto-pause) | The campaign does not advance during a battle on either side; making it optional desyncs the world | yes, if william wants it: question 4 |
| 11 | Battle start: the encounter dialog with an NPC fleet before the fight | row 6 until the battle starts, then row 10 | yes | yes | `coop.pause.entityDialogs` | As row 6 | with row 6 |
| 12 | Pause key, either player | `onHostPauseKey`, guest `PAUSE_INTENT` source `KEY` | yes | yes, always | none (`coop.allowGuestPause` is registered for the guest's key but not wired) | Settled by #142: a player who wants a pause presses it | no |
| 13 | Fast-forward, either player | `CoopFastForwardLock`, `tickFastForwardKeys` (line 7847) | shared speed, not a pause | unchanged | none | Speed, not pause; listed because it is the other shared time control | no |
| 14 | Link drop and reconnect window | `setReconnectHold(true)` (line 5171), `claimCoopPauseHoldForReconnect` (line 7091) | world held for the grace window (`coop.reconnectGraceSeconds`) | unchanged | none | The session refuses to run on past a partner who cannot see it | no |
| 15 | No session yet (connecting, lobby, after the session ends) | `maybeHoldPausedUntilSessionReady` (line 7011) | both held until the session is playable | unchanged | none | Nobody is playing the shared world yet | no |
| 16 | Save and load | `CoopSaveCheckpoint` (host save makes the guest autosave), `CoopModPlugin.beforeGameSave` | the menu pauses (row 3); the write blocks the saving game's frames | menu no longer pauses; the write still blocks that game, and a host save holds the guest's clock until the host's next snapshot (fork #10, HUD `paused by host saving`) | `coop.pause.personalScreens` | Loading a different save ends the session (row 15); the guest must not run ahead of a host that is writing | with question 3 |
| 17 | Teleport to Partner / Join partner at station | `CoopTeleport`, `CoopTeleportLive.joinAt` | Join was instant because the partner's market dialog keeps the clock paused | unchanged (market dialogs still pause) | none | Plain Teleport waits for vanilla's jump while time runs | no |
| 17a | Refit Simulator battle | the host's `STALL_NOTICE` (`pumpCombatNetwork`), fork #10 | refit paused both (row 1) | the host's Simulator holds the guest's clock (HUD `paused by host's Simulator battle`); the guest's Simulator leaves the host running and the guest catches up after | none | The host's campaign does not advance in the Simulator, and a guest ahead of the host cannot be rewound | no |
| 18 | Test bridge `pause` verb | `bridgePauseIntent` on the guest, host intent on the host | pauses both | unchanged | none | Test tool, behind `coop.debug.bridge` | no |

Rows a player might rather choose for themselves than have the host choose (#146 asks to note
these): rows 1 to 4 (personal screens, popups, the menu) are the obvious candidates, since they
only ever affect the one player's own reading time. They stay host policy in this build, because a
per-player rule means "my screens pause you" is the partner's choice, which needs william's call.

## Questions for william

1. **Other dialogs and the colony screen (rows 6, 8, 11).** Kept pausing, as before. Should a
   planet, derelict, salvage or NPC fleet dialog let the partner's game run? The cost: the world
   moves while someone salvages or talks to a fleet, and the partner can sail into the same fleet.
   The switch is there (`coop.pause.entityDialogs`, `coop.pause.colonyScreen`); only the default is
   the question.
2. **Which dialogs count as quick actions (row 5).** Built: jump points and warning beacons. Should
   gates, comm relays, nav buoys, sensor arrays, stable locations or inactive gates join them? Most
   of those can change shared state (an objective takeover, building a relay), which is why they
   are left in row 6.
3. **The game menu and saving (rows 3, 16).** #142 lists options among the personal screens, so the
   menu no longer pauses the partner. Is that also right while the menu is open to save or quit?
4. **Market dialogs and battles (rows 7, 10).** Always pause, with no switch, for the correctness
   reasons above. #146 mentions "shared docks" and "battle start" among the switches; is it enough
   that they are on the page as fixed rules, or do you want a switch despite the desync cost?
5. **Listen in (row 9).** Should watching the partner's conversation pause the world? It only
   matters when the conversation itself is set not to pause.
6. **Per-player instead of host policy** for rows 1 to 4 (see above).

The answers go in issue #145, the Archon track design notes (`ARCHON_TRACK.md`) and this file.
