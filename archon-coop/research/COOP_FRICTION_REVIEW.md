# Co-op friction review: the whole game flow, stage by stage

Issue #149. Research and proposals only; no code changed. Written 2026-11-29 against `main` at
`903047d`, and compared with the upstream mod (`AyoKeito/starsector-coop`, cloned read-only at
`18d93b9`, 2026-11-13), which the `starsector-coop/` folder here started from.

**How this was done.** I read the code, the player guides (`starsector-coop/docs/player/`), the Mac
guides (`archon-coop/`), `ARCHON_TRACK.md`, the runtime limitations file and the open issues, and
I walked the flow in the order a pair of players meets it. File and line references are to
`starsector-coop/src/main/java/coop/` unless a path says otherwise, on `903047d`.

**What this is not based on.** I could not reach the recorded playtest logs (#144,
`archon-coop/playtests/collected-20261129-173222.zip` in the Claude project files). They were not
mounted in this container. So none of the points below is confirmed from a log. The only real-play
evidence is william's run of 2026-11-29, summarised in `HANDOFF.md`, and that run used an old build
(`5973f6d`). Nothing here was run in the game. Engine statements I could not check against the RC9
bytecode are marked **(check live)**.

**Reading the tables.**

- **Kind** is one of: **way** (one player gets in the other's way), **wait** (one waits on the
  other), **differ** (they see different things), or **steps** (extra steps).
- **Size** is **S**, **M** or **L**, in agent working time: S is under a session, M is one or two
  sessions with tests, L is several sessions plus live checks.
- **W** marks a point that needs william's decision.
- **Issue** gives the open issue that already covers the point. "new X" points to a draft at the
  end of this file.

## The short version

Most of the waiting in a session comes from three rules that stack.

1. **The clock stops while either player is in any dialog or menu.**
   `CoopSharedPauseCoordinator.effectivePaused()` (`time/CoopSharedPauseCoordinator.java:204`) is an
   OR of every player's screens, key presses and battles.
2. **While the partner holds any dialog anywhere, you cannot open a dialog anywhere, and your map
   clicks are eaten.** `CoopInteractionGate.blockingClaimFor` (`interaction/CoopInteractionGate.java:150`)
   returns the partner's claim on any entity, and `CoopNetPump.applyLocalBlocking` (`net/CoopNetPump.java:10328-10331`)
   then disallows interactions and blocks map clicks.
3. **Every dialog counts as a claim, even a jump point or a comm relay.** See
   `net/CoopNetPump.java:9574`, "Every open dialog claims its target".

william's decision of 2026-11-28 (#142) already removes the pause for personal menus. Rules 2
and 3 are the next largest source of waiting, and they are not tracked anywhere yet; drafts **H**
and the quick-dialog part of #142 cover them. The other large friction is in **setting up**. On a Mac
there is no launcher and no invite line, and the role and seed live on the app's launch line as
`-D` flags, so changing anything needs Terminal (drafts **A**, **B**, **D**, **F**, plus #138,
#147 and #148).

Upstream had all three rules too. The Archon track narrowed rule 2 so that the waiting player keeps
their own screens (map clicks only, PR #35). It also added shared station docks, Listen in, Join any
battle, Teleport and Follow Partner. Those are all ways to make the wait useful, but they do not
remove it.

---

## 1. Install and launch

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 1.1 | steps | A Mac player needs git, Xcode tools, JDK 17 and Terminal, and installs LazyLib and LunaLib by hand (`archon-coop/PLAY_ON_TWO_MACS.md`, "What both players need" and step 1). | A prebuilt release zip with a double-click installer. | Installer | M | yes (signing, licences) | #148 |
| 1.2 | way | Both games must run the identical build. The handshake compares the git commit baked into `coop.jar`, and a `-dirty` tree is a different build (`docs/CODEBASE_MAP.md`, "Traps", "Two people building from their own checkouts cannot connect"). william's 2026-11-29 run used a build 91 commits old because the guide skipped reinstalling (`HANDOFF.md`). | One built artifact that both players install (#148). The refusal names both builds (#105, PR #131). | Prebuilt zip | M | | #148, #105 |
| 1.3 | steps | The Coop Launcher (invite line, save advice, install check with Fix) only runs on Windows. `src/launcher/java/coop/launcher/CoopInstallLayout.java:84` looks for `starsector.exe`, and `CoopGameProcess` starts it. Mac players get the shell script instead. | Teach the launcher about `Starsector.app`: find the install, add the classpath entry to the app's launch file, start the game through `open`. Then both platforms share the invite and save-advice code. | Port it | L | yes (launcher vs installer only) | new **A** |
| 1.4 | steps | `coop-mac.sh role` and `seed` write `-Dcoop.hostPort`, `-Dcoop.connectHost` and `-Dcoop.newGameSeed` into the app's launch file (`archon-coop/mac/coop-mac.sh:292-321`). A `-D` flag outranks `coop_options.json.data` (`net/CoopNetStartupConfig.java`, class comment), so nothing inside the game can change role, address or seed. Swapping host and guest needs Terminal. | Write role, address, port and seed into `saves/common/coop_options.json.data` and keep only the classpath entry on the launch line. Then the in-game and launcher paths, and #147's config file, can change them. | Options file | S | | new **B** (part of #147) |
| 1.5 | differ | Version Checker and the launcher's update check point at other repositories: `coop.version:11` at `openmans/starsector-coop`, `coop.version:29-30` and `src/launcher/java/coop/launcher/CoopUpdateCheck.java:30` at `AyoKeito/starsector-coop`. The desync dialog's "Open support thread" also points at AyoKeito (`ui/CoopDesyncDialog.java:52`). An Archon player can be told to "update" to an incompatible upstream build, or can be sent to report a bug in the wrong place. | Point all four at `whryan/ssect_mod`, or leave Version Checker without a master file until Archon has releases. | `whryan/ssect_mod` | S | yes (where releases live) | new **C** |
| 1.6 | steps | With the mod enabled, solo games are under co-op rules: forced Normal difficulty, no tutorial, an extra start (`docs/player/LIMITATIONS.md`, "Playing alone"). | Keep. The installer README (#148) should say to untick the mod for solo play. | Keep | S | | #148 |

**Upstream.** Upstream shipped a Windows launcher plus a zip, and had no Mac path. **Archon**
added `coop-mac.sh` and the Mac guides, and still builds from source (1.1, 1.2).

## 2. Connecting

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 2.1 | steps | On Macs the host sends the address and the seed as two separate messages, and the guest types both, plus the password if there is one (`PLAY_ON_TWO_MACS.md` steps 2-3). Windows has a single `coop://` invite line (`docs/player/INSTALL.md`, "Hosting a game"). | `coop-mac.sh invite` prints the same `coop://` line the launcher makes (`CoopInvite` format). `coop-mac.sh join '<line>'` sets the role, address, port, password and seed in one go. | Invite line | S | | new **D** (part of #138) |
| 2.2 | wait, steps | Every session needs the guest to press **Ready** and then the host to press **Start**, followed by a 3 s countdown (`docs/player/CONNECT.md`, "The lobby"). Only the host is ready automatically (`session/CoopLobbyRoster.java:142`). A rejoin after a crash goes through the same lobby round (`CONNECT.md`, "When the link drops"). | When the guest loaded the save that pairs with the host's (the pair tags match, `save/CoopSavePairing`), make it ready automatically, and start the cancellable 3 s countdown as soon as everyone is ready. A brand-new campaign, or a save mismatch, keeps the manual buttons. | Auto for a matched pair | S | yes | new **E** |
| 2.3 | steps | A guest who started a New Game with the wrong seed or none is refused at the seed lock. They must quit, set the seed with the script, and make a New Game again. The host already sends its seed string to the guest in `SEED_LOCK_REQUEST` (`net/CoopNetPump.java:6427`, host only). | On a seed refusal for a fresh guest campaign, the dialog shows the host's seed and offers **Use the host's seed**. That writes `coop.newGameSeed` into the options file (needs **B**), and the guest goes straight back to New Game. A fuller version fetches the seed before world generation. | Offer the button | M | | new **F** (part of #138) |
| 2.4 | steps | The first time a Mac hosts, macOS asks whether java may accept connections. Players in different houses need Tailscale (`PLAY_ON_TWO_MACS.md`). | Documentation in the #148 README; nothing to build. | n/a | S | | #148 |
| 2.5 | wait | Refusal and "never started" messages are specific (`CONNECT.md`, "What the guest sees"). The friction william raised in #138 is the setup around them, which is 2.1 to 2.3. | See 2.1 to 2.3. | n/a | | | #138 |

**Upstream.** Upstream had the same lobby (Ready, Start, countdown), the same seed lock and the
same Windows invite. **Archon** changed nothing here except the Mac script.

## 3. New game or load

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 3.1 | wait | Each player creates their own character through vanilla character creation (`newgame/CoopNewGameDialogPlugin.java`). Meanwhile the host sits paused in the lobby. That is normal and fine. | Keep. | Keep | | | |
| 3.2 | steps | A new guest starts at its own start location, which can be far from the host, and Teleport has a one-day cooldown (`ARCHON_TRACK.md`, "Teleport to Partner"). | For the first session of a new campaign, the lobby offers the guest **Start beside the host**. This is Teleport's placement with no cooldown, chosen by the guest once. | Offer it | S | yes | new **G** |
| 3.3 | steps | On a Mac nothing tells a player which save to load. The Windows launcher names it (`INSTALL.md`, "The line that says which save to load"). On a Mac the game only warns after connecting, when the pair tags differ (`docs/CODEBASE_MAP.md`, "Save pairing"). | `coop-mac.sh` reads `saves/common/coop_saves.json.data` (the launcher's `CoopSaveIndexReader` logic) and prints the save to load, as part of `join` and `launch`. | Print it | S | | new **D** |
| 3.4 | steps | Rejoining means loading, never a New Game. A fresh campaign on the same seed is refused unless the guest accepts losing its progress (`CODEBASE_MAP.md`, "Rejoin"). | Keep. This is correct, and 3.3 makes the right save easy to find. | Keep | | | |

**Upstream.** Upstream had the same flow, but no save pairing. **Archon** added the pair tags and
the "whose save is older" message (PR #38).

## 4. Campaign map: pausing, time speed, fast-forward

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 4.1 | wait | **The guest's personal screens pause both players.** The map, fleet, character, refit, cargo and intel tabs are behind `coop.pauseOnGuestScreens`, which defaults to on (`data/config/coop_options.json:115`; `config/CoopOptionsRegistry.java:461`; `net/CoopNetPump.java:7210`). | Change the default to **off**, which is william's 2026-11-29 rule. This is a one-line default change plus doc text; the setting already exists and already handles a change made while a screen is open. | Off | S | | #142, #146 |
| 4.2 | wait | **The host's personal screens pause both players, and there is no setting for it.** The host's core tab pauses its own engine. The pump reads any pause edge it did not cause as the host's own intent (`net/CoopNetPump.java:7162`). The host's engine owns the clock and the NPC fleets. The public API has no way to advance the sector while it is paused (`SectorAPI` has only `setPaused`/`isPaused`), so the guest's world cannot keep running honestly underneath a host menu. **(check live:** whether RC9 really stops the campaign under every core tab.**)** | Two options. (a) Accept that host menus pause and say so. (b) Let the guest run ahead while the host reads a menu: the guest stays unpaused locally, its NPC mirrors stand still, and the clock reconciler slows the guest back to the host's time afterwards. (b) is large and risky. | (a) now, (b) only if (a) annoys in play | L for (b) | **yes** | #142, #145 |
| 4.3 | wait | **Quick dialogs pause both players and lock the partner out.** Jump points, buoys, comm relays, beacons and empty derelicts are interaction dialogs. Dialogs always pause, on purpose (`net/CoopNetPump.java:7259`), because a market must be traded against the stock it had when it opened. Every dialog also claims its target (`:9574`). | Treat dialogs without a market or shared state as quick. They take no claim, and they pause no one but the player who opened them. The market reason does not apply to them. | Quick = no partner pause | M | | #142 (quick actions) |
| 4.4 | way | **Fast-forward: the last press wins** (`docs/player/LIMITATIONS.md`, "Fast-forward"; `time/CoopFastForwardKeys`). Once 4.1 lands, one player can race time while the other reads intel. | Two changes. Name the player holding fast-forward on the HUD line. Drop to normal speed when the partner opens an interaction dialog or presses pause. | Drop on partner's dialog | S | yes | #145 (fast-forward row) |
| 4.5 | way | **Only the host can change the session rules.** The guest reads a rule with "(host setting)" and has no button (`CONNECT.md`, "Pause while a guest reads a screen"; `ui/CoopOptionsView`). This sits awkwardly with "both players can do every action". The shared doctrine already lets the guest edit through a forwarded message (`JOINT_DOCTRINE`). | Let the guest change a session rule. The change is forwarded to the host and applied there once, the way the doctrine is. Each change gets a feed line on both games. | Forward | M | **yes** | new **J** |
| 4.6 | differ | The campaign speed multiplier is forced to 2 for the whole session (`LIMITATIONS.md`, "Fast-forward"). | Keep. It is needed for the shared clock. | Keep | | | |

**Upstream.** Upstream had the pause OR, `coop.pauseOnGuestScreens` (on by default), and the same
reading of a host pause edge. **Archon** added fast-forward from either player (tap or hold) and
narrowed the waiting player's lock to map clicks, so that player keeps their own screens (PR #35).

## 5. Travel and jumps

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 5.1 | wait, steps | **Follow Partner does not follow through jumps, by design.** It waits until both fleets are in one location again (`campaign/CoopFollowPartnerAbility.java:25,162`; `CoopFollowSteering.partnerLost`, `:185`). It also stops in two-Mac play for reasons not yet known. | Follow through the jump: when the leader jumps, the follower heads for the same jump point or uses Teleport's jump path. Also show a HUD line saying why it is waiting. | Follow jumps | M | yes | #141 |
| 5.2 | wait | A jump-point dialog pauses the partner. | See 4.3. | | | | #142 |
| 5.3 | wait | **Teleport to Partner is refused while the partner is in any dialog or menu,** except a shared station dock: "Your partner is in a dialog or menu. Try again in a moment." (`campaign/CoopTeleport.java:70,266,373`). Combined with the pause, the waiting player can neither move nor join. | Allow it while the partner is in any dialog that is not hostile to the joiner. Place the fleet beside the partner's fleet without docking; `CoopTeleportLive.joinAt` already places a fleet while paused. A host-side refusal for a hostile market or a battle stays. | Allow | M | | new **K** |
| 5.4 | steps | Fuel and supplies are per fleet. Moving them takes a Partner Exchange gift, and the send screen does not show the partner's free space. | Keep the separate fleets. The free space is #143. | Keep | | | #143 |
| 5.5 | differ | Hyperspace storms, slipstreams, lights and wrecks reach the guest as a preview (`LIMITATIONS.md`, short list). The guest's view is jerky after joining (#139). | Already tracked. | | | | #139, P26 |

**Upstream.** Upstream had none of Follow, Teleport or Join at station. **Archon** added all three.

## 6. Docking and markets

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 6.1 | wait | **At a shared station the shop (trade, ships, refit) serves one player at a time.** The second player is sent back to the dock with "... is using the shop at ... It opens for you when they step away." (`net/CoopNetPump.java:10300-10311`). | Keep, because the lock is what keeps the trade correct. The message already says when the shop frees up. | Keep | | | |
| 6.2 | way | Hostile markets, hidden bases and colony management still take one player at a time (`LIMITATIONS.md`, "While your partner is in a menu"). The second player can stay docked when the station turns hostile. | Covered by #80. For the one-at-a-time rule in general, see 9.1 and **H**. | | | | #80 |
| 6.3 | way | **Both players can hire the same administrator or officer.** The comm directory is outside the shop lock (`docs/starsector-runtime-limitations.md`, "Two players at one station"). | Already tracked. | | | | #86 |
| 6.4 | wait | When the guest opens a shop, it waits up to 5 s for the host's stock (`CoopMarketSyncGate`, "this shop is not canonical yet"). | Keep. This is link latency, and the gate already says what it is waiting for. | Keep | | | |
| 6.5 | differ | **Storage:** abandoned-station storage is fixed on a branch (#111, live checks #129). The partner view does not show station storage or spare officers (#84). | Already tracked. | | | | #111, #84 |
| 6.6 | differ | **The shared wallet does not say what each change was for.** Two spends at the same moment can take it below zero for a moment (`campaign/CoopSharedTreasury.java:49`). | Explaining the changes is #85. The negative balance is accepted, but **H** makes simultaneous spends possible, so H's tests must cover it. | | | | #85 |

**Upstream.** Upstream had one player per market, and shared storage and markets from Phase 32.
**Archon** added two players at one station with the shop lock (PR #35) and the partner cargo view.

## 7. Dialogs and quests

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 7.1 | wait | **Listen in** works only from the campaign map with nothing of your own open, by pressing L. Only the speaker chooses; the listener can suggest (`ARCHON_TRACK.md`, "Listen in design"). | Keep. It turns the wait into something to do. | Keep | | | |
| 7.2 | differ | The Galatia Academy chain is the host's alone (`LIMITATIONS.md`, short list). Story quest outcomes stay on one player's game. | Already tracked. | | | yes | #81 |
| 7.3 | differ | The guest never gets random distress calls of its own. | Already tracked. | | | | #93 |
| 7.4 | | Mission credit: shared missions and bounties pay once, and the guest's battles count for the host's missions (`LIMITATIONS.md`, short list). | No friction found in the code. Live checks are in #60 and #76. | | | | #60, #76 |

**Upstream.** Upstream kept the story and all quests on the host. **Archon** added Listen in,
shared missions and bounties, and the guest's own quests.

## 8. Battles

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 8.1 | wait | **While either player is in a battle, the other player's campaign is paused.** See `eitherInCombat` in `effectivePaused` and `combat/CoopBattleBridge.java:359,529`. The waiting player can join, watch, or use their own screens. When the host fights, its engine is in combat and cannot advance the campaign, so the guest's world cannot run honestly. | Keep the pause. Make the wait useful instead: Join any battle and the battle view already do this. | Keep | | yes (confirm) | |
| 8.2 | wait | **With no Cooperative Combat on the fighting machine, there is no join prompt, and the waiting player is not told why.** The reason goes only to the log (`joint/JoinBattleController.java:78`; the text exists in `joint/JoinBattleWire.java:311`). | Post the reason once per battle as a feed line, for example "Cooperative Combat is not running on X's game, so you cannot join this battle." | Feed line | S | | new **L** |
| 8.3 | differ | **The pilot keeps the spoils.** Salvage, recovered ships and loot go to whoever fought; XP and credits are shared through the treasury. The partner's lost ships have a recovery offer (`coop.allyRecovery`). | Decision only: should salvage cargo from a joint fight be split, or offered to the partner? If yes, it gets its own issue. | No split | M | **yes** | |
| 8.4 | differ | **The player guide still describes upstream battles.** `docs/player/LIMITATIONS.md` (short list, lines 9-10, and "Battles", lines 33-67) says there is no in-game view of the fight, nobody can recover an allied wreck, and you cannot direct your ships. The short list (lines 22-23) also says there is "No trade screen". Join any battle, the battle view, `coop.allyRecovery` and Partner Exchange now exist. | Rewrite the short list and the Battles section for the Archon track. | Fix docs | S | | new **M** |
| 8.5 | wait | A join from the refit Simulator is not offered. | Decision already open. | | | yes | #113 |

**Upstream.** Upstream had solo pilots, AI allies and banners only. **Archon** added Join any
battle, the battle view and stream, joint command, partner recovery, and pausing the battle when
the joiner drops.

## 9. Colonies and factions

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 9.1 | wait | **Colony management takes one player at a time, and while one player holds any colony screen or dialog, the other cannot open anything.** The claim is global: `blockingClaimFor` (`interaction/CoopInteractionGate.java:150`) returns the partner's claim on any entity, and `applyLocalBlocking` (`net/CoopNetPump.java:10328`) then calls `setDisallowPlayerInteractionsForOneFrame`. | Block only the same entity, so both can manage different colonies, or dock at different markets, while the world stays paused. | Per entity | M | **yes** | new **H** |
| 9.2 | way | Administrator hiring can double-book. | Already tracked. | | | | #86 |
| 9.3 | way | Creating a Nexerelin task group is host-only, and the guest's option is greyed out (`compat/nex/CoopNexHostOnlyOptions`). That breaks the "no greying out" rule. Nexerelin intel stays the host's alone. | Already tracked. | | | | #82, #83 |
| 9.4 | differ | The colony crisis meter is read-only on the guest (`coop.sharedCrisisMeter`). | Keep, because it is the host's simulation. | Keep | | | #65 |

**Upstream.** Upstream had shared colonies and one player per colony. **Archon** added the shared
faction (blueprints, designs, production, admins), the crisis meter, Pather cells, and every
Nexerelin action from either player except task groups.

## 10. Intel and notifications

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 10.1 | differ | Reports, event intel, discoveries and faction notices are not shared. Missions, bounties, contacts, NPC wars and the crisis meter are. | Already tracked. | | | yes | #140, #83 |
| 10.2 | | Partner notices (jumps, battles, arrivals) are feed lines and a HUD row, each with its own client option (`ui/CoopPartnerWatch`, `CoopPartnerLog`). | No friction found in the code. Live check #67. | | | | #67 |

**Upstream.** Upstream had local intel only, plus the coop pages. **Archon** added the shared
items above and the Coop Partner entry.

## 11. Saving and quitting

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 11.1 | steps, differ | **Only a host save makes a pair.** Every host save orders the guest's autosave (`save/CoopSaveCheckpoint.java:140-150`; the role gate is in the sender). A save the guest makes, by hand or through vanilla's timed autosave, has no partner on the host and leaves a newer unpaired guest file. The next connect then warns that the saves are from different points. | When the guest saves, also ask the host to save: a new guest-to-host request, after which the host autosaves and the normal checkpoint follows. Either player's save then makes a pair. | Forward | M | | new **N** |
| 11.2 | steps | **Quitting.** Starsector does not save when you quit, and the mod has no hook for quitting to the menu (`CoopModPlugin.java:368`). The partner who stays gets "... left the game." (`net/CoopNetPump.java:8229-8256`) and can carry on alone, which moves markets the guest's save does not have (`LIMITATIONS.md`, "Nexerelin"). | Two changes. (a) Add a **Save both and end session** row on the Coop Session page for either player: the host saves, the guest's checkpoint follows, and both are told it is safe to quit. (b) When the partner leaves, the dialog offers **Save now**, and the HUD says "playing alone: your partner's save is falling behind". | Both | M | | new **O** (related #112, #115) |
| 11.3 | differ | A guest crash loses the guest fleet's gains, and credit grants can drop. | Already tracked. | | | | #114, #120 |

**Upstream.** Upstream had coordinated host-led saves. **Archon** added pair tags, the state check
and the abandoned-station fix.

## 12. Reconnecting after a drop or crash

| ID | Kind | What happens now (evidence) | Proposed fix | Default | Size | W | Issue |
|---|---|---|---|---|---|---|---|
| 12.1 | wait | **A link drop holds both worlds for 60 s,** extendable, with Wait or End on both screens. A link-only drop resumes without a lobby (`net/CoopNetPump.java:4755`). | Keep. The gaps are in #107: unanswered resumes, a half-open host, and dropped grants. | | | | #107, #99, #119 |
| 12.2 | steps | **After a crash the player relaunches,** finds the right save (no help on a Mac), loads it, and goes through Ready and Start again. | Items 3.3 (**D**) and 2.2 (**E**). Telling both players what to do next is #112. | | | | #112 |
| 12.3 | differ | The reconnect screen gives no cause, so "the host is in a battle", "the host crashed" and "Wi-Fi is off" all look the same. | Already tracked. | | | | #107, #116 |

**Upstream.** Upstream had the same grace window and resume. **Archon** added Simulator keepalive
and combat reconnect, on a branch (#99/#119).

---

## Open decisions for william

One reply can answer all of these.

1. **Host menus (4.2).** The host's own screens stop the host's engine, which owns the clock. Do we
   accept that host menus pause both players, while the guest's menus no longer do (4.1)? Or is it
   worth a large piece of work to let the guest run ahead while the host reads? *Recommended:
   accept for now, and revisit after a two-Mac session with 4.1 off.*
2. **Different places at once (9.1, H).** While one player is in a dialog, may the other open a
   dialog somewhere else, with the world still paused? *Recommended: yes.*
3. **Auto-ready on rejoin (2.2, E).** When both loaded a matching pair, should the lobby start by
   itself after the 3 s countdown, which either player can still cancel? *Recommended: yes for a
   matched pair, manual for a new campaign.*
4. **Session rules from the guest (4.5, J).** May the guest change Coop Options session rules, with
   the change carried out on the host? *Recommended: yes, with a feed line on both games.*
5. **Fast-forward (4.4).** Should fast-forward drop to normal when the partner opens an interaction
   dialog or presses pause? *Recommended: yes.*
6. **Follow through jumps (5.1, #141).** Should Follow Partner follow the leader through jump
   points? *Recommended: yes.*
7. **Start beside the host (3.2, G).** In a new campaign, should the guest be offered a one-time
   move to the host's side? *Recommended: yes, as an offer.*
8. **Battle loot (8.3).** Should salvage from a battle the partner joined be split, or stay with
   the pilot as in vanilla? *Recommended: stay with the pilot; Partner Exchange can move it.*
9. **Update and support links (1.5, C).** Where do Archon releases and bug reports live? Version
   Checker currently points at `openmans/starsector-coop`, and the launcher at AyoKeito.
   *Recommended: `whryan/ssect_mod`.*
10. **Mac launcher (1.3, A).** Port the Coop Launcher to macOS, or rely on #148's installer plus
    the script? *Recommended: the installer first (#148), then the launcher port.*

---

## Draft follow-up issues

For william to open; agents must not open issues. I checked each against the open issues on
2026-11-29 (#51 to #149). Each draft says where it overlaps an existing issue, and could be a
comment on that issue instead if william prefers. Every one gets the label `for another agent`.
Points already covered by an existing issue have no draft. For those, the useful text is in the
tables above (4.1 to 4.4 for #142, #145 and #146; 5.1 for #141).

### A. Coop Launcher runs on macOS

Labels: `feature`, `for another agent`. Related: #138, #148.

> **Goal.** A Mac player gets the same launcher a Windows player has: invite line, save advice,
> install check with Fix, Check connection and Launch, with no Terminal.
>
> **Context.** `starsector-coop/src/launcher/java/coop/launcher/` is Swing plus FlatLaf, with no
> Starsector API on its classpath. It is Windows-only in three places: `CoopInstallLayout.java:84`
> and `:98` (`starsector.exe`), `CoopGameProcess` (starts the exe), and `CoopInstallFixer`
> (`vmparams`). On a Mac the classpath lives in the app bundle's launch file; see
> `archon-coop/mac/coop-mac.sh` `patch_classpath` and `forks_entry`, lines 265-290. It needs a
> `.command` or `.app` wrapper that starts it with the game's bundled JRE. Settings go to
> `saves/common/coop_options.json.data`, as they already do.
>
> **Done when.** On a Mac with only Starsector installed: open the launcher, Host, Copy invite.
> On the second Mac: Paste invite, Launch, New Game, and the lobby opens.
>
> **Owed in-game checks.** ML1: the launcher finds `/Applications/Starsector.app` and passes the
> install check. ML2: Fix adds `coop-forks.jar` first on the app's classpath. ML3: Launch starts
> the game with the role from the invite. ML4: the save advice names the paired save on the second
> session.

### B. Mac script keeps role, address and seed in the options file, not on the launch line

Labels: `feature`, `for another agent`. Part of #147.

> **Goal.** Changing host or guest, the address or the seed never needs a launch-line edit.
> Anything that writes the options file (launcher, in-game rows, #147's config file) can change it.
>
> **Context.** `archon-coop/mac/coop-mac.sh` `set_role` (lines 292-321) writes `-Dcoop.hostPort`,
> `-Dcoop.connectHost`, `-Dcoop.connectPort` and `-Dcoop.newGameSeed` into the app's launch file. A
> `-D` flag outranks `saves/common/coop_options.json.data` (see the `CoopNetStartupConfig` class
> comment), so those values are frozen for the in-game and launcher paths. Move them into the
> options file (JSON, keys as in `CoopOptionsRegistry`) and leave only the classpath entry. Make
> `role off` and `testoff` remove the old `-D` flags. Keep `coop-mac.sh show` printing where each
> value came from.
>
> **Done when.** `role`, `seed` and `password` edit only the options file. A launch line that has
> old flags is cleaned once, and the script says so. The test bot's tests pass.
>
> **Owed in-game checks.** MB1: after `role guest <addr>`, the game joins with no `-Dcoop.*` on the
> launch line. MB2: changing the seed in the options file changes the New Game seed.

### C. Point update checks and the support link at this repository

Labels: `bug`, `for another agent`.

> **Goal.** An Archon player is never told to "update" to an upstream build that cannot connect,
> and bug reports reach this repository.
>
> **Context.** `starsector-coop/coop.version:11` (`masterVersionFile` points at
> `openmans/starsector-coop`) and `:29-30` (AyoKeito). `src/launcher/java/coop/launcher/CoopUpdateCheck.java:30`
> (AyoKeito releases API). `src/main/java/coop/ui/CoopDesyncDialog.java:52` (`SUPPORT_URL` is
> AyoKeito's issues). `mod_info.json` author. Decision for william: where Archon releases live. If
> there are none yet, drop `masterVersionFile` so Version Checker stays quiet. Then fix the tests
> that pin these strings.
>
> **Done when.** No file under `starsector-coop/` points players at another repository's
> releases or issues, unless that is intended.
>
> **Owed in-game checks.** VC1: Version Checker shows no update for the current build. VC2: "Open
> support thread" opens `whryan/ssect_mod` issues.

### D. Mac: an invite line, and the line that names the save to load

Labels: `feature`, `for another agent`. Part of #138.

> **Goal.** The host sends one line. The guest pastes it once and is told whether to start a New
> Game or which save to load, as on Windows.
>
> **Context.** The invite format is `coop://host:port/?seed=..&pw=..&size=..&age=..&cid=..`
> (`src/launcher/java/coop/launcher/CoopInvite.java`; `docs/player/INSTALL.md`, "Hosting a
> game"). The save advice reads `saves/common/coop_saves.json.data`
> (`CoopSaveIndexReader`, `save/CoopSaveIndexSchema`). Add `coop-mac.sh invite` (host: address
> from `show_addresses`, port, password, seed, campaign id) and `coop-mac.sh join '<line>'` (guest:
> sets everything through **B**, then prints the save advice). Use Python only, no new
> dependencies. Add tests under `archon-coop/test-bot/tests`. Update `PLAY_ON_TWO_MACS.md` steps
> 2-4.
>
> **Done when.** Host `invite`, then guest `join '<line>'`, then both launch and connect with no
> other command.
>
> **Owed in-game checks.** MD1: a new campaign from an invite connects first time. MD2: on the
> second session the script names the paired save, and loading it raises no save-pair warning.

### E. Lobby: ready and start by themselves when both loaded a matching pair

Labels: `feature`, `for another agent`. Needs william's yes (decision 3).

> **Goal.** Resuming a campaign, or rejoining after a crash, starts play with no clicks once both
> games are loaded. Either player can still stop it.
>
> **Context.** The lobby is `ui/CoopLobbyDialog`, `session/CoopLobbyRoster` (the host is ready by
> construction, `:142`) and `session/CoopLobbyState`. The pair tags are compared at
> `SEED_LOCK_REQUEST`/`SEED_LOCK_ACK` (`save/CoopSavePairing`). When the tags match, and the
> campaign id is known on both, mark the guest ready and arm the existing 3 s countdown. "Cancel
> countdown" (both players) and "Not ready" keep working. A new campaign, a save mismatch or a
> fingerprint warning keeps the manual buttons. Add a client option `coop.autoStartMatchedPair`,
> default on, and show it in Coop Options.
>
> **Done when.** Unit tests cover matched, mismatched and new campaigns, cancel, and Not ready.
> Docs: `CONNECT.md` "The lobby", and `PLAY_ON_TWO_MACS.md` step 4.
>
> **Owed in-game checks.** LB1: both load a pair, and play starts after 3 s with no click. LB2:
> Cancel countdown on the guest stops it. LB3: a mismatched pair waits for Ready and Start.

### F. A guest with the wrong seed can take the host's seed in one click

Labels: `feature`, `for another agent`. Part of #138. Needs **B** on a Mac.

> **Goal.** A guest who made a New Game with the wrong seed, or none, is not sent to Terminal.
>
> **Context.** The host sends `seedString` in `SEED_LOCK_REQUEST` (`net/CoopNetPump.java:6427`,
> `maybeSendSeedLockRequest`; `net/CoopMessages.java:938-970`). The guest's refusal dialog is in
> `ui/CoopDesyncDialog` and `CoopDesyncReason`. For a fingerprint or seed refusal on a guest whose
> campaign is fresh (no campaign id yet), add the option **Use the host's seed for New Game**. It
> writes `coop.newGameSeed` to `saves/common/coop_options.json.data` through `CoopOptionsStore`
> (`SettingsAPI` common-folder calls; no `java.io`), then says "Quit to the main menu and start a
> New Game." Leave a guest with a real campaign alone, because adopting would discard its progress.
> Phase 2, if wanted: fetch the seed from the host in the New Game dialog before world generation.
> That is a short blocking non-blocking-socket read in `CoopNewGameDialogPlugin.optionSelected`,
> with no threads. It needs its own design note.
>
> **Done when.** Unit tests cover which refusals offer the option and what it writes. Docs: the
> "If it does not connect" table in `PLAY_ON_TWO_MACS.md`, and `CONNECT.md` "The refusal dialogs".
>
> **Owed in-game checks.** SD-F1: a guest with a wrong seed presses the option, makes a New Game,
> and joins. SD-F2: a guest with a real campaign is not offered it.

### G. New campaign: offer the guest a start beside the host

Labels: `feature`, `for another agent`. Needs william's yes (decision 7).

> **Goal.** Two players who start a new campaign can play together at once, without flying across
> the sector or waiting out Teleport's cooldown.
>
> **Context.** Teleport's placement is `campaign/CoopTeleport` and `CoopTeleportLive` (the landing
> rule is in `ARCHON_TRACK.md`, "Teleport to Partner"). When the session starts and the guest's
> campaign is new (it was first locked in this session), post a one-time option in the guest's feed
> or session tips: "Press Teleport to Partner now to start beside <host>; this first jump has no
> cooldown." Do it by waiving the cooldown once. The guest chooses it; nothing moves a fleet by
> itself. Save a flag so it is offered only once per campaign.
>
> **Owed in-game checks.** TS1: in a new campaign the guest is offered it, presses Teleport, and
> lands beside the host with no cooldown. TS2: in a resumed campaign it is not offered.

### H. Let both players use dialogs at different places at once

Labels: `feature`, `for another agent`. Needs william's yes (decision 2). Related: #142, #145.

> **Goal.** While one player is docked, managing a colony or talking to someone, the other can
> still dock or talk somewhere else. Only the same entity stays one player at a time, except at
> shared stations.
>
> **Context.** `interaction/CoopInteractionGate.blockingClaimFor` (`:150`) returns the other
> player's claim on any entity. `net/CoopNetPump.applyLocalBlocking` (`:10318-10341`) then calls
> `setDisallowPlayerInteractionsForOneFrame` and blocks map clicks. Change it to per entity: block
> a new dialog only on an entity the partner holds. Keep blocking map clicks while the world is
> paused, because they would do nothing anyway. The world stays paused while either player is in a
> dialog (`isBlockingDialogOrMenuOpen`, `:7259`), so open-time market snapshots stay correct.
> Risks to cover in tests:
>
> - two wallet spends at once (`CoopSharedTreasury`, which already accepts a brief negative);
> - bar and mission first-come claims (`CoopMissionClaim`);
> - colony management on two colonies (`colony/CoopColonyManagement`);
> - a Teleport while the partner is in a dialog (**K**);
> - the save checkpoint parked behind two dialogs (`save/CoopSaveCheckpoint`).
>
> Update the "While your partner is in a menu" section of `docs/player/LIMITATIONS.md` and the
> runtime limitations file.
>
> **Owed in-game checks.** DP1: the host is docked at A, and the guest docks at B and trades. DP2:
> both manage different colonies. DP3: both open the same non-shared entity, and the second is
> refused with the partner's name. DP4: a save while both are in dialogs pairs once both close.

### J. The guest can change session rules too

Labels: `feature`, `for another agent`. Needs william's yes (decision 4).

> **Goal.** Both players can change every Coop Options rule. A guest's change is carried out on
> the host's game once, and both games show it.
>
> **Context.** The session rules are `Tier.POLICY` rows in `config/CoopOptionsRegistry`, applied
> through `config/CoopOptionsPolicy`. Today the guest sees "(host setting)" with no button
> (`ui/CoopOptionsView`, `ui/CoopOptionsPage`). Follow the shared doctrine's pattern
> (`JOINT_DOCTRINE`, a guest edit forwarded to the host): a guest's click sends a request, the host
> applies it through the same path as its own click (including the confirmation prompts, such as
> the one for `pauseOnGuestScreens`), and the existing policy broadcast tells the guest. Each change
> gets a feed line on both games, saying who changed what. Developer and test-only rows stay local.
>
> **Owed in-game checks.** GR1: the guest turns off "Pause while a guest reads a screen", and both
> games show the change. GR2: the host's feed names the guest as the one who changed it.

### K. Teleport to Partner works while the partner is in a dialog

Labels: `feature`, `for another agent`.

> **Goal.** The waiting player can always go to their partner, unless the partner is in a battle or
> at a place hostile to them.
>
> **Context.** `campaign/CoopTeleport.java:70` (`PARTNER_BUSY`), `:266` and `:373` refuse a jump
> while the partner is in any dialog or menu, except a shared dock, which answers `JOIN`.
> `CoopTeleportLive.joinAt` already places a fleet while the clock is paused (the runtime
> limitations file, "Join partner at station moves the fleet at once"). For a non-hostile dialog
> that is not a shared dock, place the fleet beside the partner's fleet without docking. Keep the
> refusal for battles, hostile markets and a fleet that is mid-jump. Update the `ARCHON_TRACK.md`
> Teleport section.
>
> **Owed in-game checks.** TP-K1: the partner talks to a contact at a planet, you Teleport, and you
> land beside their fleet. TP-K2: the partner is in a battle, and you are refused with the reason.

### L. Say on screen why there is no join prompt

Labels: `feature`, `for another agent`.

> **Goal.** A waiting player whose partner is in a battle they cannot join knows why at once, and
> does not wait for a prompt that will not come.
>
> **Context.** `joint/JoinBattleController.java:78` logs "no join prompt for battle ...: <reason>"
> once. The wording exists in `joint/JoinBattleWire.java:311` ("Cooperative Combat is not running
> on X's game", and the other `OFF` reasons). Post it once per battle as a feed line through
> `CoopFeed`, and skip test runs.
>
> **Owed in-game checks.** JB-L1: with Cooperative Combat off on the fighting machine, the partner
> gets one feed line naming the reason.

### M. Player guide: describe Archon battles and trading, not upstream's

Labels: `documentation`, `for another agent`. Related: #88.

> **Goal.** Players reading the guide learn what the build actually does.
>
> **Context.** `starsector-coop/docs/player/LIMITATIONS.md` still has upstream text. The short
> list (lines 9-10, 22-23) says "One of you pilots every battle" and "No trade screen ... credits
> through a row on the Coop Options page". "Battles" (lines 33-67) says there is no in-game view
> of the fight, nobody can recover an allied wreck, and you cannot direct your ships. Those are now
> Join any battle and the battle view (`ARCHON_TRACK.md`, "Join any battle"), `coop.allyRecovery`
> (`combat/CoopPartnerRecovery`), joint command, and Partner Exchange. Rewrite both parts to match
> the code; do not append. Per `starsector-coop/CLAUDE.md`, the player docs must match the code.
>
> **Done when.** Every sentence in both parts matches the code on `main`.

### N. Either player's save makes a save pair

Labels: `feature`, `for another agent`. Related: #64, #115.

> **Goal.** The guest saving (by hand or by vanilla's timed autosave) also saves the host, so the
> two saves always pair and the next connect has nothing to warn about.
>
> **Context.** `save/CoopSaveCheckpoint.notifyLocalGameSaved` (`:140-150`) is role-gated in its
> sender, so only a host save sends `SAVE_CHECKPOINT`. `save/CoopSavePairing` writes the tags.
> Add a guest-to-host request when the guest's own save completes (not when the save is the
> guest's coordinated autosave). The host then autosaves (`CampaignUIAPI.autosave()`, parked while
> a dialog is open as `CoopSaveCheckpoint` already does). Its checkpoint orders the guest's
> autosave with the new tag. Debounce it with `SEND_DEBOUNCE_MILLIS`. Decide what happens to the
> guest's original file; the next autosave overwrites it.
>
> **Owed in-game checks.** SP-N1: the guest saves by hand, the host's game saves within a few
> seconds, and reloading both raises no pair warning. SP-N2: a guest save during a host dialog
> waits, then pairs.

### O. Save both and end the session; save when the partner leaves

Labels: `feature`, `for another agent`. Related: #112, #115.

> **Goal.** Ending a session never loses progress or leaves one player playing ahead of the
> other's save without knowing it.
>
> **Context.** There is no engine hook for quitting to the menu (`CoopModPlugin.java:355-380`), and
> Starsector does not save on quit. `net/CoopNetPump.handleSessionLeave` (`:8229-8256`) ends the
> session and shows "... left the game." Do three things:
>
> - (a) Add a **Save both and end session** row on the Coop Session intel page, usable by either
>   player. It saves the host, waits for the guest's checkpoint result (`SAVE_CHECKPOINT_RESULT`),
>   says "Both games saved. Safe to quit.", then sends the leave.
> - (b) On a partner's leave, the dialog offers **Save now**.
> - (c) While the host plays with no partner connected, the HUD line says
>   "playing alone: <name>'s save is falling behind".
>
> **Owed in-game checks.** SE-O1: the guest presses "Save both", both saves are written and pair,
> and the message appears. SE-O2: the guest quits to the menu, and the host's dialog offers Save
> now. SE-O3: the HUD warning shows while the host is alone.
