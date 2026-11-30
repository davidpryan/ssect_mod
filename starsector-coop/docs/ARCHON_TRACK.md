# Archon track: separate fleets, one faction, shared battles

First pass 2026-11-28 on branch `archon/shared-treasury-coopcombat`, now on `main` of
github.com/whryan/ssect_mod. Pairs this mod with a small fork of Nick XR's Cooperative Combat (MIT,
https://bitbucket.org/NickWWest/starsectorcoopcombat), kept in that repo's `cooperative-combat/`.
Both mods target 0.98.5a-RC9 and compile against the real RC9 game jars; the whole test suite passes
outside Gradle apart from tests that need the network. It has run in two-window sessions on one Mac
(the test runner in `archon-coop/TEST_RUN.md`), but most of the live checks at the end of this page are
still owed, and it has not yet been played Mac to Windows over the internet.

## What it adds

| Feature | Where | Default |
| --- | --- | --- |
| Archon mode: one switch for every sharing rule below (all but experimental joint command). Each rule keeps its own switch under it on the options page, on by default; a rule is in force while both are on, so one rule turns off alone and Archon mode off turns them all off | `coop.config.CoopArchonMode`, host policy `coop.archonMode`; the page's Archon mode section | on |
| Shared treasury: one wallet for both players | `coop.campaign.CoopSharedTreasury`, host policy `coop.sharedTreasury` | on (Archon mode) |
| Shared story points: one pool, first session keeps the higher | `CoopSharedTreasury` in MAX mode under `sp:` reasons, host policy `coop.sharedStoryPoints` | on (Archon mode) |
| Free skill respec: the vanilla respec's story point comes back | `coop.campaign.CoopFreeRespec`, host policy `coop.freeRespec` | on (Archon mode) |
| Partner Exchange: give ships or send cargo to the partner; its tooltip says why it is greyed out | `coop.campaign.CoopExchangeAbility` (`coop_exchange`, local) and `CoopGift` over `COOP_GIFT`; every sentence in `CoopExchangeText` | on the ability bar |
| Teleport to Partner: jump your fleet beside your partner's, anywhere, for free; the host approves each jump | `coop.campaign.CoopTeleportAbility` (`coop_teleport`, local) carrying out `CoopTeleport` over `TELEPORT_REQUEST` / `TELEPORT_RESULT` | on the ability bar |
| Session-start tips: once per load, a few feed lines when the session first goes live (the co-op abilities, Archon mode, where the shared rules are) | `coop.ui.CoopSessionTips`, transient | always |
| Partner helpers: a partner line under the link HUD (where they are, what they are doing, their fleet), an arrow at the screen edge pointing at an off-screen partner, a "Coop Partner" intel entry with their map marker and recent moves, and feed lines when they arrive in or leave your system | `coop.ui.CoopPartnerWatch` (400 ms reader) feeding `CoopLinkHud`, `CoopPartnerArrow`, `CoopPartnerIntel`; client options `coop.partner.hudLine`, `.arrow`, `.intel`, `.notices` | on |
| Partner's ships fight with their real loadouts | `coop.fleet.CoopMirrorRefits` over `FLEET_REFIT`, sent while the owner's Fight Alongside is on | with Fight Alongside |
| Content fingerprint in the handshake: loaded content plus the `settings.json` values you share | `coop.handshake.CoopContentFingerprint` | always |
| Partner ships tagged for Cooperative Combat in joint battles | `coop.combat.CoopPartnerPilotCombatPlugin` | on only when `CoOpCombat` is enabled |
| Partner flagship deployed if the allied admiral held it back | same plugin, once, 4 to 15 s into the battle | same |
| "Open your stream" hints on both screens | combat message on the pilot's screen; campaign feed line on the owner's when `ALLY_BATTLE_JOIN` lands | same |
| Shared experience: both players level up together | `CoopSharedTreasury` in MAX mode under `xp:` reasons, host policy `coop.sharedXp` | on (Archon mode) |
| Partner's officers get their vanilla share of battle XP | `CoopPartnerOfficerXp` + `CoopCampaignReplicator.tickPartnerOfficerXp`, `oxp:<member>` grants | with `coop.sharedXp` |
| Recovery offer for ships lost in the partner's battle | `CoopPartnerRecovery` / `CoopRecoveryPen`, host policy `coop.allyRecovery` | on (Archon mode) |
| Joint command over the stream (route B hotkeys) and the partner's own tactical map (route A) | `coop.joint` add-on, host policy `coop.joint.mode`, orders free with `coop.joint.cp` `FREE` | `CO_ADMIRALS` (Archon mode); `OFF` without it |
| Joint command: the fighting player orders the partner's deployed ships from the tactical map | `coop.combat.CoopJointCommand`, host policy `coop.jointCommand` | off (experimental) |
| Follow Partner: your fleet keeps pace about half the follow distance behind your moving partner, and closes to within it when they stop; a click hands you the helm for 2 s and for as long as you stay inside the ring; when your partner jumps, your fleet flies to the same jump point or gate and jumps after them (issue #141) | `coop.campaign.CoopFollowPartnerAbility` (`coop_follow`, local) carrying out `CoopFollowSteering` and, across locations, `CoopFollowJump`; distance is the client setting `coop.followDistance` (100 to 2000) | off until toggled |
| Join any battle: when either player fights, the other may fly one ship of that battle (their own, the fighting player's, or a reserve it deploys) as Cooperative Combat player 2 over the stream, even with their fleet far away | `coop.joint` (`JoinBattleController` on the joiner's machine, `JoinBattleHost` on the fighting one) and the fork's pilot requests | on; `-Dcoop.joint.joinBattles=false` turns the prompt off |
| Player 2 can cycle only their own ships | Cooperative Combat fork, LunaLib `p2_PARTNER_SHIPS_ONLY` | off |
| Player 2 gets their flagship automatically | Cooperative Combat fork, LunaLib `p2_AUTO_PILOT_PARTNER_FLAGSHIP` | off |
| Shared doctrine (auto-retreat lines, stance, which fleets), set by either player on the Coop Options page | host policy `coop.joint.doctrine`; a guest's edit travels as `JOINT_DOCTRINE` | none set |
| Fleet orders on Right Ctrl or Right Option plus your Cooperative Combat keys (Mac keys on a Mac); the fighting player orders the partner's ships on the modifier plus the navigation block (plus 8, 9, 0, backslash and delete on a Mac) | `coop.joint` (`JointKeyBindings`, `JointPlatform`) and the fork, which publishes `coop.ccKeys.p2` and ignores its keys while one of `coop.orderModifierKeys` is held | on with joint command |
| Battle stream ("Watch and fly", beta): the partner sees the fighting player's screen inside their own game and flies their ship as Cooperative Combat player 2 | `coop.joint` (`JointStreamCombatPlugin` on the fighting machine, `JointStreamPanel` in the partner's joint dialog), `JOINT_FRAME`, settings `coop.joint.stream.*`; steps in `archon-coop/BATTLE_STREAM.md` | on with joint command (Archon mode); frames flow only while the partner's view is open |
| Nexerelin support: market owners, sizes and new NPC colonies copied from the host; the guest stops running Nexerelin's world sims; mirrors Nexerelin's battle dialog pulls in are put back out | `coop.compat.nex`, host policy `coop.nexerelinCompat` | on (Archon mode) |
| Every Nexerelin action from either player: the guest's alliance moves, colony deals, autonomy, stabilization, administrator, fleet requests, agent actions and the commission are carried out once, on the host's game, and both games show the result | `coop.compat.nex.CoopNexActions` over `COLONY_MGMT` field `nex`, the guest-only rows in section (6) of `data/campaign/rules.csv`, host policy `coop.nexerelinCompat` | on (Archon mode) |
| The guest's own quests and bounties: fleets its own missions spawn are kept and fought on the guest, and shown to the host as unengageable mirrors | `coop.compat.quests`, host policy `coop.guestQuests` | on (Archon mode) |
| Shared host bounties: the host's person bounties show on the guest's intel screen, and the guest's kill of a target pays (the shared wallet, or the guest's own with separate wallets) | `coop.campaign.CoopBountyAuthority` / `CoopBountySync` / `CoopPersonBountyIntel`, `BOUNTY_SET`, host policy `coop.guestQuests` | on (Archon mode) |
| Shared missions and bounties: each player's missions, bounties, commission and story steps on the other's intel screen; the guest's battles count for the host's; one payout | `coop.missions` (`CoopSharedMissions`, `CoopMissionCapture`, `CoopSharedMissionIntel`, `CoopPartnerBattleCredit`), `MISSION_SET`, host policy `coop.sharedMissions` | on (Archon mode) |
| The guest's own faction moves: NPC relation changes the guest's game makes (Nexerelin agents and peace, quest outcomes) are folded in by the host and shared | `coop.campaign.CoopGuestRelationWatcher`, `GUEST_REP_DELTA` type `FACTION_PAIR`, host policy `coop.guestFactionActions` | on (Archon mode) |
| Two players at one station: while one player is docked at a market open to the player, Teleport to Partner docks the other there too; the dialog, bar and missions serve both, the shop (cargo, fleet, refit) and comm-directory hiring one at a time | `coop.interaction.CoopInteractionGate` shared claims and `CoopSharedStation` shop ids, `CoopTeleport` `JOIN` answers, host policy `coop.shareStations` | on (Archon mode) |
| The waiting player's own screens: while the partner is in a dialog or menu the world stays paused, but intel, map, cargo, fleet, refit and character open; only campaign map clicks are held | `coop.input.CoopCampaignInputBlocker` (map clicks, in `processCampaignInputPreFleetControl`) | always |
| Personal screens and quick actions do not pause the partner: intel, map, cargo, fleet, refit, character, the codex, the game menu, popups and jump point dialogs leave the partner's game running; the pause key, market dialogs and battles still pause both; which screens pause is a host switch per kind (`docs/PAUSE_SITUATIONS.md`) | `coop.time.CoopPauseSituations`, `CoopNetPump.pauseSituationOf` / `syncHostSharedPause` / `syncGuestSharedPauseIntent`, host policy `coop.pause.*` | on (personal screens and quick actions off, dialogs on) |
| Shared abilities: each player learns every campaign ability the other has (Transverse Jump from the host's Galatia Academy story, Reverse Polarity and Generate Slipsurge, any a mod grants); nothing is taken away | `coop.campaign.CoopSharedKnowledge`, `KNOWLEDGE_SET`, host policy `coop.sharedAbilities` | on (Archon mode) |
| Shared map: star systems either player has entered, and the derelicts, caches, probes, beacons and stations either has discovered, show on both maps with no second discovery XP | same, host policy `coop.sharedMapKnowledge` | on (Archon mode) |
| Shared hyperspace topography: every reading moves both bars and each stage's reward comes to both; the Topographic Data for a full bar goes to the player whose reading fills it, and both bars restart together | same, host policy `coop.sharedTopography` | on (Archon mode) |
| Shared faction look: the faction screen's name, flag and colours, latest edit wins | same, host policy `coop.sharedFactionIdentity` | on (Archon mode) |
| Shared fleet doctrine: the doctrine screen's composition, quality, numbers, size and aggression, latest edit wins | same, host policy `coop.sharedFleetDoctrine` | on (Archon mode) |
| Shared contacts: a contact either player develops becomes the other's too, at the same market | same, host policy `coop.sharedContacts` | on (Archon mode) |
| See your partner's cargo and ships: the Coop Partner intel entry lists the partner's fuel, supplies, crew, marines and cargo space and draws their cargo and ship icons; Partner Exchange gains View partner's ships (their fleet beside yours, with their officers who have no ship) and View partner's cargo (the game's cargo screen, with their storage at each market). Picking items there asks the partner for them; the partner sends or says no in Partner Exchange (#84). Nothing moves without the partner's click | `coop.campaign.CoopPartnerInventory` + `Live`, `CARGO_VIEW`, `FLEET_REFIT` also sent with this rule on, host policy `coop.partnerInventory` | on (Archon mode) |
| Shared blueprints: a blueprint either player learns is known on both games, and the Doctrine and Blueprints screen's priority marks and auto-enable switches are one set | `coop.colony.CoopBlueprintShare`, host policy `coop.sharedBlueprints` | on (Archon mode) |
| Shared saved ship designs: a design saved or removed on either refit screen is on both, under the same id | `coop.colony.CoopDesignShare`, host policy `coop.sharedDesigns` | on (Archon mode) |
| Shared custom production: one order book either player edits; the host's game produces and pays it once | `coop.colony.CoopProductionShare` + `CoopProductionHold`, host policy `coop.sharedProduction` | on (Archon mode) |
| Shared colony administrators: one roster either player hires from, lets go or assigns; salaries paid once | `coop.colony.CoopAdminShare`, host policy `coop.sharedAdmins` | on (Archon mode) |
| A construction the engine drops from a colony's queue refunds once between both games, not once per game | `coop.colony.CoopConstructionRefunds` | always in a session |
| Colony crisis meter for the guest: a read-only copy of the host's meter on the guest's intel screen (progress, what is coming, the factors, the hardest-hit systems); the crises still run only on the host | `coop.colony.CoopCrisisMeter` + `Sync` + `Intel`, an optional `crisis` field on `EXPEDITION_WARNING`, host policy `coop.sharedCrisisMeter` | on (Archon mode) |
| Listen in: while one player is in a conversation (a bar visit, a contact, a mission talk, a market or planet dialog, a fleet encounter), the other presses L to open a live, read-only copy of it: the text as it comes, who is talking, the options, and the partner's pick as it happens. Clicking an option in the copy suggests it; it flashes on the partner's screen with a line saying so | `coop.convo` (`CoopConvo` ticked by the pump, `CoopConvoMirrorDialog` the copy), `CONVO_VIEW` / `CONVO_LISTEN` / `CONVO_SUGGEST`, host policy `coop.listenIn`, client key `coop.listenKey` | on (Archon mode) |
| Either player's fast-forward key sets the shared speed (the guest's used to do nothing), and Shift keeps each player's own tap or hold setting; the last press wins | `coop.time.CoopFastForwardKeys`, guest presses over `PAUSE_INTENT` source `FAST_FORWARD` | always in a session |
| Remnant system patrols come out for a guest flying alone, and stay while either player is near | `SeededFleetManager` presence fork in `coop-forks.jar` | always in a session |
| The host's NPC wars on the guest's intel screen: the same "Hostilities" entry when two NPC factions go to war, and "Hostilities Ended" at peace | `coop.campaign.CoopHostilities` + `CoopHostilitiesIntel`, an optional `hostilities` field on `EXPEDITION_WARNING` | always in a session |
| Luddic Path cells on the guest's game: the host's cells on every market, the guest's colonies included, with the same stability cost and intel entry, and their sabotage and attacks copied from the host's | `coop.colony.CoopPatherCells` + `CoopMirroredCellsIntel`, an optional `cells` field on `EXPEDITION_WARNING` | always in a session |
| Hidden pirate and Pather bases in one place under one name: the guest's copy takes the host's name, orbit body, radius, period and angle (issue #49) | `coop.campaign.CoopBasePlace` on `CoopBaseRecord`, moved by `CoopBaseAuthority.placeAll` after each guest reconcile | always in a session |
| Support fleets for both players: a guest's resupply fleet or task force is carried out once on the host's game; every support fleet shows on both intel screens; it follows whoever last told it to, resupplies whoever talks to it, and takes follow, hold, extend and go-home orders from either player (issue #50) | `coop.campaign.CoopSupportFleets` (+ `Entry`, `Record`, `HostLive`, `GuestLive`), `CoopPartnerSupportFleetIntel` (host), `CoopRemoteSupportFleetIntel` (guest), `COLONY_MGMT` field `sfleet`, host policy `coop.guestSupportFleets` | on (Archon mode) |
| Guardians beaten and landmarks repaired count on both games: a salvage site's beaten guardians, the repaired hypershunt and the opened cryosleeper (and the colony bonuses they give), so nobody fights the same guardians or pays the repair twice | skeleton poll in `CoopCampaignReplicator`, `WORLD_DELTA` kind `SITE_STATE` | always in a session |
| NPC fleets talk to the guest as they do to the host: ships in distress, distress-call responders (the guest's own call included) and scavengers; helping a ship or taking a responder's help ends it on the host too | `coop.fleet.CoopFleetTalk`, an optional `fleetTalk` field on `EXPEDITION_WARNING`, guest outcomes as `WORLD_DELTA` kind `FLEET_TALK` | always in a session |
| Random distress calls for a guest flying alone: the host's game also rolls vanilla's distress call around the guest in hyperspace, with its own timers and one call per system; the guest gets the "Distress Call" entry and finds a ship in distress or a pirate ambush there (#93) | `NearbyEventsEvent` fork + `coop.ambient.CoopDistressBridge`, `coop.campaign.CoopGuestDistressCalls`, an optional `distressCalls` field on `EXPEDITION_WARNING` | always in a session |
| Shared abandoned-station storage, including Corvus, Yma and Mairaath (#111) | `coop.campaign.CoopMarketLookup`, used by the market replicator and storage-unlock adapter | always in a session |

Everything already shared stays as shipped: planets, colonies and raids, station storage (also how
ships move between fleets), reputation, markets, the clock and fast-forward, and the Phase 33
`coop_ally` toggle. With the new options off and Cooperative Combat not installed, behaviour is
unchanged.

## Shared treasury design

Each engine keeps paying its own player exactly as before. `CoopSharedTreasury` watches the local
wallet each frame and sends every change it did not make itself to the partner, who applies it. Two
wallets that start equal and apply the same changes stay equal.

- **Transport.** The existing reliable `CREDITS_GRANT`, with reason `treasury:in:<balance>` or
  `treasury:out:<balance>`. No new message type, so no policy-table changes. Acks, resend across a
  reconnect, the grace hold and ledger dedup all come for free. The pump acknowledges a grant once
  `CoopCampaignReplicator.creditGrantSettled` says it is final, which asks the ledger of whichever
  counter owns the reason (`oxp:`, `sp:`, `xp:`, `treasury:`, else the gift transfer).
- **Discards.** A discarded treasury grant is re-sent under the same ledger id, never refunded.
  `CoopCreditTransfer.refund` already skips it because the id is not in its sent set.
- **First session.** Both balances end in the pot once. The host sends its balance as an ordinary
  change and is seeded at once. The guest sends one `treasury:merge:<balance>`; the host takes the
  first per campaign and refuses the rest, recorded in its save as `coop.sharedTreasury.partnerMerged`
  (written `false` when the host seeds, `true` when the merge lands; a save seeded before the flag
  existed counts as merged). The guest keeps only its own balance, applying none of the host's
  changes, until a host sync ends in `:1`; then it marks `coop.sharedTreasury.seeded` and takes the
  host's balance. So a guest save from before its merge can never add the same money twice.
- **Colony income.** Unchanged and still correct: each engine banks the full net and deducts half
  (+50% each); mirrored, each wallet gains the full net.
- **Gift row.** Refuses with "you share one treasury" while the treasury runs.
- **One whole-number balance.** Every 15 s the host sends its whole balance (`treasury:sync:<n>:<1|0>`,
  the last field saying whether the guest's merge is in) and the guest writes it exactly, as its own
  never-echoed write. Float rounding above 16,777,216 credits, a month-end clamp, or any write the
  mirror missed is healed there. Neither side sends a sync with a change of its own unsent, and the
  guest skips one that lands within 3 s of its own last send (`SYNC_QUIET_MILLIS`), because that
  number was taken before its change reached the host.
- **Storage fee once.** Storage is shared, so only the host pays it: once per settled month the guest
  refunds its own storage line (the refund mirrors, so the host nets zero from it).
- **Month-end debt on the host.** When vanilla clamps the guest's wallet at zero, the clamped-away
  part goes to the pot as an adjustment and the guest's debt record is cleared, so the pot pays the
  guest's month exactly once and only the host carries debt. Persistent key
  `coop.sharedTreasury.settledMonth` stops a reload repeating it.
- **Fleet wipe.** The respawn's 20% loss happens on the wiped player's machine only and mirrors like
  any change, so the shared pot loses it once.
- **What each change was for (#85).** A change can carry one more field, its cause:
  `treasury:out:<balance>:buy/Onslaught at Jangala`. The field is `<code>[*][/<detail>]`, `*`
  meaning the receiver earned it (the host banking the guest's bounty or mission payout), and the
  whole reason stays inside the codec's 64 characters (the detail is cut, never the balance). An
  older receiver applies it as before and only skips its drift log line; an older sender's change
  lists as "Wallet change". The label comes from hints left by the code that moved the money
  (`CoopWalletCauses`: market transactions, the host's payout for the guest's bounty kill or
  battle, battles, the month end) or, failing that, from what the player is doing (docked at a
  market, in a conversation). At the month end the settled report's costs outside the colonies are
  sent as one `salary` change and the rest as `colony`, so a change may go as two grants that add
  up to it. `CoopWalletLedger` keeps the last 20 changes of both players for the "Shared wallet"
  section of the Coop Partner intel entry, summing each month end's colony income and salaries into
  one line each. A partner's change of at least `coop.wallet.feedThreshold` credits (client setting,
  default 10,000, 0 off) also gets a feed line. The list lives for one game load.
- **Known edge.** Two spends in the same instant can dip below zero for a moment.

## Shared experience design

The same mirrored counter as the treasury, pointed at `MutableCharacterStatsAPI.getXP()`. Every
local gain goes to the partner as `CREDITS_GRANT` with reason `xp:in:<total>` and is applied with
`addXP(delta, null, false, false, true)`: no message, no bonus XP (the sender's gain already includes
theirs), level-ups on. The first session does not sum: each side sends `xp:seed:<total>` once and the
player behind adds the gap between the two seeds, so gains made while the seeds cross are not
counted twice. The receiver counts what its write actually moved, so a scaled or rounded write is
never echoed. `xp:` is routed before the gift path, which would otherwise pay it out as credits.
Persistent flag `coop.sharedXp.seeded`. Officers keep their own experience. Every 15 s each side
also sends `xp:raise:<total>` and the one behind adds the gap (never lowering anyone), under the same
3 s quiet rule, so a player who reloads an older save catches up; this assumes XP only ever rises,
which still needs a live check at max level.

Story points use the same counter under `sp:` reasons. With the pool on, the XP receiver puts back
any story point its own level-up granted, so a shared level-up adds one point to the pool, not two.
The free respec watches for the one change only a respec makes (skill levels down, skill points up,
one story point spent) and adds the point back before the story point tick, so the pair usually
nets to no message. Persistent flag `coop.sharedStoryPoints.seeded`. As with credits, the host writes
its exact pool to the guest every 15 s (`sp:sync:<n>`), so the two pools cannot drift apart for good.

## Officer XP and recovery

Vanilla's `FleetEncounterContext.gainOfficerXP` computes a share for every officer on the player's
side and skips those whose source fleet is not the player's. A mirror only sets captains, never
registers officers, so vanilla's `tallyOfficerTime` files the partner's officers under
`getFleetMemberDeploymentData` with `person` null, not under `getOfficerData`; `partnerOfficersIn`
reads them from there. On the fighting machine, `tickPartnerOfficerXp` keeps the battle dialog's
encounter context, and when the dialog closes it gives each partner officer the share vanilla would
have given it as one of the player's own (`f * battleXp / officerCount`, counting the side's officers
plus the partner's, with battle XP measured as the player's gain minus what the bonus pool paid) as
one `oxp:<owner member id>` grant. The owner adds
it to the officer on that ship. Mirror ids map to owner ids through `CoopFleetMirror.ownerMemberIdFor`.

With `coop.allyRecovery` on, `CoopAllyLossApplier` hands each lost ship to `CoopPartnerRecovery`
before removing it. The next free campaign frame shows a dialog: Recover one, Recover all, or Leave
them. Recovery follows vanilla's `recoverShips`: D-mods via `DModManager`, hull and CR from the
fleet's recovered ranges, and the officer comes back if still free; an AI core stays aboard unless
it now commands another ship. Each lost ship gets vanilla's own check first
(`Misc.isShipRecoverable`, never for an unboardable hull), so the owner is offered what they would
have been offered after their own battle. The offer is transient: a game load or a new game drops it
(`CoopModPlugin.clearPreviousGameStatics`), so it can never appear in another save.

## Partner Exchange and real loadouts

`coop_exchange` opens a dialog: Give ships (several at once, any but the flagship, so never the last
ship) or Send cargo. The dialog, the giver's result line and the receiver's feed line name the
partner, each ship and each cargo item with its count.
A ship travels as a `CoopShipDetail` line, the same record shared storage uses, so the refit, D-mods,
S-mods, hull, CR, name and modules arrive intact. The officer stays with the giver, and an AI core
goes back into the giver's cargo. A ship whose AI core is integrated (vanilla's unremovable captain)
is not offered, since the core cannot leave it, and ship gifts wait while the partner is in a battle:
the gift would land only after it, so a mirror destroyed there would come back whole. The giver
removes the gift only after the send (for cargo, only the stacks that went on the wire); the receiver
adds it once per ledger id. The transport acknowledges a gift on arrival, so a receiver that cannot
add it retries each frame for about 5 s and then sends it back under `return-<ledger id>`, which is
never bounced again. A gift the transport discards undelivered goes back into the giver's fleet; the
refund and a send-back share that `return-` id, so only one of them lands.

**Free room on Send cargo (#143).** The Send cargo picker's side panel shows both fleets' free cargo
space, redrawn on every pick, with fuel room and berths (crew plus marines) once the pick holds fuel
or personnel, each "now" and "after". This player's figures are read from its own hold; the
partner's come from their last `CARGO_VIEW` picture (no new message), less any cargo gift sent after
that picture arrived (`CoopSendCargoRoom.noteSent`, kept a minute, not saved). With
`coop.partnerInventory` off, or before the first picture, the panel says the partner's room is not
known and why. A pick that overruns a limit it adds to turns the panel's last line red, and Send then
asks "Send it anyway?" with Send anyway and Back. An oversized gift was never refused or cut: the
receiver's `GiftEngine.addCargo` adds every stack whatever room is left (vanilla's cargo has no cap),
so nothing is lost and their fleet goes over capacity, as after over-looting. That stays; the
receiver now also gets "Your fleet is now over capacity (...). Nothing was lost; ..." naming each limit
the gift overran. The words are in the engine-free `CoopSendCargoRoom`.

While a player's Fight Alongside is on, their pump sends `FLEET_REFIT` every time their loadouts
or flagship change and once a minute: a first `@flagship|<member id>` line naming their flagship,
then every ship as a `CoopShipDetail` line. The partner's mirror applies the loadouts to mirror ships
as they are built and when a new set lands, outside a battle. A detail for a different hull is
ignored. The flagship line exists because the fleet stream does not say which ship is the flagship:
`CoopPartnerPilot.notePartnerFlagship` keeps it, and the combat plugins tag that mirror ship (by its
owner-side id) as the partner's flagship instead of trusting the mirror's own `getFlagship()`. An
older build reads the line as a refit for a member no ship has. With `coop.partnerInventory` in
force the same `FLEET_REFIT` goes out even with Fight Alongside off, so the partner's look at this
fleet shows the real loadouts.

## Partner cargo and ships view (`coop.partnerInventory`, `CARGO_VIEW`)

Each player can look at the other's cargo and ships; nothing can be taken from the view. Ships need
no new message: the partner's mirror fleet already holds every ship, its officer, CR, hull and D-mods,
and with this rule on the partner's `FLEET_REFIT` carries the real weapons, wings and hullmods even
while their Fight Alongside is off. Cargo had no live copy anywhere (the guest's 30 s
`GUEST_SNAPSHOT` to the host is a write-only backup), so each side now sends `CARGO_VIEW`: a header
`INV1|credits|cargo used|cargo max|fuel max|personnel|personnel max|stacks cut` and one
`CoopGift` stack line per stack (type, id, special data, count), the same stack encoding a cargo gift
uses. Since #84 the header is `INV2` (same eight fields) and every line after it starts with a
tag: `C` a cargo stack, `L|market id|market name|cut` a storage locker followed by its `l` stacks and
`s|ship (hull)` stored ships, `O|name|level|personality|skills` an officer with no ship (skills are
one nested field, each `+name` elite or `-name`), `F|supplies a day|fuel a light-year|crew needed|repairing`
the sender's own fleet logistics (fork #41; the summary then says how many days the supplies and how many
light-years the fuel last, the crew the fleet needs and `Ships repairing.`), and the request lines `R` and `A` below. A line
with an unknown tag is skipped; an `INV1` body (bare stack lines) is still read. The hold is read every 5 s; the picture goes out when it changed, every 30 s anyway and at
once after a session start or resume, a request, a withdrawal, an answer, or a gift leaving or landing (fork #75). Counts are rounded to whole units first, so fuel burning off in
hyperspace changes the picture only when a whole unit goes. At most 400 stacks go out.

`CARGO_VIEW` is coalesced whole state, kept across the drop edge, not reliable (its producer resends
it) and logged at DEBUG. The receiver keeps the latest picture with its arrival time and session id;
a new session forgets the last session's picture. Nothing is saved.

**Look only, by construction.** `CoopPartnerInventory.Engine` can read the rule and this player's
hold and nothing else (a test pins its two methods). The screens draw a new cargo object built from
the picture, attached to no fleet, and the mirror fleet's members as they are. Moving items stays
Partner Exchange's Give ships and Send cargo.

**Where it shows.** The Coop Partner intel entry gains Cargo (the summary line, "Updated <age>", and
up to 40 cargo icons through `TooltipMakerAPI.showCargo`) and Ships (up to 40 icons through
`showShips`, from the mirror). Partner Exchange gains `View <partner>'s ships`, which calls
`VisualPanelAPI.showFleetInfo("Your fleet", own fleet, "<Partner>'s fleet", mirror)`, and
`View <partner>'s cargo`, which opens the game's cargo picker on the copy with Close and Back, a note
that it is a copy, and the logistics strip and reset button off (the strip would show this player's
own capacity). A pick in it is a request (below). Both options and both intel sections are there
only while the rule is in force; the guest follows the host's value.

**Asking for an item (#84).** The partner's cargo screen is titled `<Partner>'s cargo: pick what to
ask for`, with `Ask for these` and `Back`. Each picked stack becomes one open request
(`CoopPartnerRequests`, at most 20 open), sent as an `R|id|type|item|data|count` line on the asker's
next `CARGO_VIEW`. The owner's game posts `<Asker> asks you for 50 Supplies. Open Partner Exchange
to send it or say no.` and Partner Exchange gains `Requests from <asker> (n)`: per request,
`Send 50 Supplies` (cut to what the hold has; greyed out with none) and `Say no to 50 Supplies`.
Send runs the ordinary cargo gift path once (`CoopGift.giveCargo`, the same ledger and retry as
Send cargo) and only then records the answer; the answer goes back as `A|id|SENT|count` or
`A|id|DECLINED|0`. The asker drops the request when it reads the answer; the owner keeps the answer
until the asker's picture stops listing the request, so a stale or resent picture can never reopen
it and one request moves its items at most once. The asker's feed gets `<Owner> said no to ...` or,
for a part send, `<Owner> sent 30 of the 50 Supplies you asked for`; a full send is told by the
gift's own `sent you` line. `Your requests (n)` lists the asker's open ones and can take them all
back. A request is only a request: there is no auto-accept (william's rule that the partner chooses
to send), and a new session drops every request both ways. Requests ride the cargo picture rather
than a message of their own, so they need no new message type and heal like the rest of the
picture, at the cost of up to one 5 s poll each way.

**Storage and spare officers (#84).** Each picture also carries every storage locker the sender's
game shows with something in it (economy markets where vanilla's `Misc.playerHasStorageAccess` is
true; walked at most every 30 s; up to 30 lockers, 120 stacks and 60 ship names each) and the
officers on the sender's books who captain no ship (level, personality, skills with elite marks;
up to 40; AI cores and the player left out). Storage is shared, so on the host's picture this is
the canonical locker and on the guest's it is what the guest's game last saw. Abandoned stations
sit outside the economy (#111) and are not walked, so their lockers do not show. The intel entry
shows a Storage section after Cargo (a line per locker and icons for the first five) and
`Officers without a ship` under Ships; Partner Exchange prints the lockers above the cargo screen
and the officers under the ships view.

## Teleport to Partner

`coop_teleport` is a one-shot ability on bar 1, free (no fuel, supplies or CR), with a one-day
cooldown (`deactivationCooldown` in `abilities.csv`) that is given back when a jump does not happen.
Each player still owns their fleet, so the jump runs on the jumping player's machine; the host decides
whether it may happen and where it lands (`CoopTeleport`):

- The host's press is decided on the host. It needs a guest mirror, the guest not in a battle
  (`CoopBattleBridge.isRemoteBattleActive`) and no guest dialog or menu
  (`CoopSharedPauseCoordinator.guestScreenPauseIntent`); the host's fleet then jumps beside the mirror.
- A guest's press checks its own screen and the host's battle, then sends `TELEPORT_REQUEST` with its
  fleet radius. The host refuses while its own dialog is open, its fleet is mid-jump, or the guest is
  in a battle or a menu, and otherwise answers `TELEPORT_RESULT` with a spot beside its real fleet.
  The guest re-checks its own screen, jumps, and shows the reason when refused.
- The landing spot is both fleet radii plus 100 units from the partner: behind them when they are
  moving, otherwise away from the nearest planet, star or station, turned in 30 degree steps until
  it is clear of all of them. A press within 100 units of that spot is refused as already beside.
- Into another location the fleet goes through vanilla's jump (`SectorAPI.doHyperspaceTransition`
  with a token at the spot, as Transverse Jump does), so the warp, the location switch and the jump
  listeners run as for any jump. Inside one location, the usual case of two fleets far apart in
  hyperspace, it is placed directly and its move destination reset so it does not fly back.
- Nothing inbound is read during a battle, so a request can wait in the host's queue. The guest gives
  up after 6 s and acts only on the answer to the question it is waiting for, so a late yes moves
  nobody. Neither message is reliable or survives a reconnect.

**Join partner at station** (`coop.shareStations`). While the partner holds a shared dock at a
market (see `COOP_MP_DESIGN.md` §8.5), the same press joins them there instead of being refused as
busy. A host press reads the guest's dock from the interaction gate; a guest's request is answered
`JOIN` with the station key and a spot beside it (the same landing rule around the station, kept
clear of the docked partner's fleet). The clock is paused, and vanilla's jump script only advances
while it is not, so `CoopTeleportLive.joinAt` places the fleet at once: across locations it sets the
current location first, moves the fleet between them, clears its orbit and course and reports
`reportFleetJumped`. Two frames later it opens the station's dialog with `showInteractionDialog`,
retrying for 60 frames while another dialog holds the slot. If the dialog never opens the cooldown
is given back and the player is told to press again (a press beside the station stays put and docks).

The other player sees the move through the fleet stream: a location change, or any jump over 2,000
units, is a hard cut on the mirror; a shorter one glides in a fraction of a second. Checked against
the RC9 bytecode: `CampaignEngine.doHyperspaceTransition` returns at once for a fleet already in a
transition, then runs a script that removes the fleet from its old location, adds it to the token's,
sets the current location for the player fleet and places it at the token (with
`JumpDestination` min and max distance 0, exactly there). Unverified until checks 52 to 55 run: that
the guest's and host's mirrors follow a cross-system jump without a stray copy, that a direct
placement in hyperspace leaves no stale course, and that an interaction dialog on the host still lets
its pump read a guest's request (if not, the guest is told there was no answer).

## Joint command add-on (`coop.joint`)

Built in a parallel thread and merged here; design and hooks in `docs/JOINT_COMMAND.md` and
`docs/JOINT_COMMAND_HOOKS.md`. Wired: both combat plugins in `settings.json`, the `coop.joint.mode`
and `coop.joint.cp` host policies, and `JointHooks` (settings, partner name, mirror-to-owner ids,
the `coop_follow` toggle, the outbound sink) from `CoopNetPump.installJointHooks`. The `JOINT_*`
messages are plain TCP with a `{"body": ...}` payload; `JOINT_TACTICAL` and `JOINT_VIEW` are coalesced. The sink
flushes on every send, because the fighting machine sends from combat frames. The campaign pump is
stopped in combat, so `CoopBattleBridge.onCombatFrame` runs `CoopNetPump.drainJointOrdersMidCombat`:
`JOINT_ORDER` and connection controls are handled at once; campaign traffic is parked in arrival
order for the campaign drain (at most 4,096). Resume proof continues during combat, using the same
connection-generation and password checks as a campaign frame. Whole-state snapshots (the
outbound coalescing whitelist) replace their own parked copy from the same sender and connection. After
the battle the park replays over as many frames as it takes, at most 256 entries or about 4 ms per
frame; fresh traffic queues behind it, except `PING` and `PONG`, which are answered at once so the
replay is not timed as link latency. One `Coop replayed the battle's parked inbound` line per battle
gives the counts.

Combat-time connection maintenance (#99, #119): the combat callback detects drops, ticks the
reconnect coordinator, requests or accepts a resume, answers PING/PONG and sends heartbeats. It also
handles STALL_NOTICE outside an unproven reconnect window. Reliable campaign actions arriving before
proof stay in the grace buffer; after proof they join the combat park in order. Only a campaign
frame applies them. The reconnect dialog waits for the campaign screen; its text names the last
known battle or save activity when known, or says that the cause is unknown.

The refit Simulator runs the same connection maintenance, with a `simulator battle` STALL_NOTICE
every five seconds and one feed notice for the partner. It never begins a campaign battle, offers
a join, or creates a campaign result. RC9's `isInCampaignSim()` identifies this case while
`isInCampaign()` is false (checked with `javap` against the supplied jars, not a game run). Mission
and title simulations remain excluded. The existing render fallback maintains the callback when
paused combat stops advancing. In-game acceptance is still owed under #130.

## Joint command design

Vanilla keeps a ship with `ShipAPI.isAlly()` true out of the player's command: the allied admiral
flies it. With `coop.jointCommand` on, `CoopPartnerPilotCombatPlugin` clears that combat-ship flag on
each partner ship as it deploys and puts every one back the frame `engine.isCombatOver()` turns
true. It never touches `FleetMemberAPI.setAlly`: `FleetEncounterContext` reads that after combat to
keep recovery, experience and loot off an allied fleet's ships, so changing it could duplicate a
partner hull. The policy is read once per battle. Joint command works without Cooperative Combat.

Likely not enough on its own. Decompile notes (`docs/PHASE22_TACTICAL_FEASIBILITY.md`) show vanilla
picks a ship's task manager from `DeployedFleetMemberAPI.isAlly()`, which comes from the campaign
member flag at deployment and has no setter; the war room binds only `getTaskManager(false)`. So the
flip may change selection and looks while orders still go to the allied manager. A one-battle probe
settles it; the fallback is issuing partner orders through `getTaskManager(true)` (the joint-command
add-on, package `coop.joint`). Also open: a full retreat is per task manager, and Transfer Command
onto a ship player 2 is flying.

## Nexerelin support design (`coop.compat.nex`)

Branch `archon/nexerelin-compat`. Research and the full reasoning:
`archon-coop/research/NEXERELIN_COMPAT.md` in the project files. Nexerelin is an optional mod the
two players install themselves; nothing here links against it.

| State | Owner | How it crosses |
| --- | --- | --- |
| Market owner (fingerprinted markets) | host; a guest capture for the player's faction or commission is kept | `WORLD_DELTA(MARKET_OWNER)`, both ways, latest-wins. The host answers any other guest flip with its own owner. |
| Market size | host | `WORLD_DELTA(MARKET_SIZE)`, host-only. Sent after every admitted guest capture too, because Nexerelin's invasion shrinks the guest's copy and the host's transfer does not. |
| New NPC colony | host | `WORLD_DELTA(MARKET_CREATED)`, host-only, payload a `CoopColonySync.Event`; applied by `CoopColonySync.applyToEngine` and then made NPC-owned |
| Nexerelin's world sims | host only | the guest removes them: `CoopNexGuestScripts.REMOVED`, plus any subclass of a spawner, matched by the same name rule as vanilla (`KNOWN_SPAWNERS` or the `FleetManager` / `RouteManager` / `BountyManager` ending): `Nex_PirateBaseManager` goes as `PirateBaseManager`, `MiningFleetManagerV2` as `DisposableFleetManager` |
| A mirror in the local battle | the other engine | `CoopMirrorBattleGuard` makes it leave, unless it is the dialog target or its owner invited it |
| Faction commission | host | the guest's game never signs on its own. With the policy on, the guest's accept and resign are sent to the host's game, which signs or resigns (Nexerelin's commission when Nexerelin is loaded, vanilla's otherwise) and `CoopCommissionSync` mirrors it back; with the policy off a guest-only `rules.csv` row (`coopGuestNoCommissionOpts`) removes the two options. A Nexerelin faction start still grants the guest one during sector setup, so `CoopGuestCommissionGuard` ends it within 2 s (listener, script and intel gone, no reputation undo) and puts `$fcm_faction` back to the host's value |
| Actions Nexerelin's host-side sims own: alliances (join, invite, form, merge, leave), buy, cede and transfer colony, grant and revoke autonomy, fleet requests | host | a guest-only row in section (6) of `rules.csv` outscores Nexerelin's own row on the final choice and sends it to the host's game (`CoopNexActions`, `COLONY_MGMT` field `nex`). The host carries it out once with Nexerelin's own calls and answers ok or not, with a line for the guest's feed; Nexerelin's command does not run on the guest. The guest's copy follows through a state record (alliances, governed colonies, autonomous colonies, every 2 s when it changes), `MARKET_OWNER` and the wallet |
| Actions whose effect the guest's own game needs too: stabilization package, suspending autonomy, donating an administrator, and the five agent actions on a market (destabilize, sabotage, destroy stocks, incite rebellion, infiltrate a cell) | both; the host's game decides the shared market | the guest's game runs Nexerelin's own command as usual, then sends only the market part (unrest, disruption, stocks, rebellion, cell, administrator) for the host's game to apply, with no second cost or reputation change. Agent results come from `CoopNexAgentWatcher`, which sends a success it saw finish, once |
| Player task groups | host | the guest builds one in Nexerelin's own screen; a guest-only row (`coopNexTaskGroupCreate`) answers its Create and sends the temporary fleet (every ship's refit, its officers, commander and flagship) to the host's game (`CoopNexTaskGroups`, action `taskgroup.create`), which builds the same fleet and starts the group with Nexerelin's `init` once per request id, kept in its save. The host sends its groups every 2 s when they change; the guest has one intel item per group (`CoopNexTaskGroupIntel`) with Give orders (patrol, orbit, follow me, wait here, auto-assign, go and despawn) and Disband, which merges the group into the guest's fleet. A refused create gives the guest its ships back |
| Nexerelin new-game settings | each computer's own (Nexerelin remembers the last ones used) | `CoopNexSetupRecord`, captured at `onNewGameAfterProcGen` into `coop.nexSetup`, rides `SEED_LOCK_REQUEST` as the optional `nexSetup` field. A fingerprint reject names the differing settings; matching sectors with different hard mode, stipend, respawns or quest skips get a warning, not a reject |

- **Polling.** `CoopMarketOwnershipSync` rides the skeleton poll (5 s) and reads exactly the markets
  `CoopSectorFingerprint` hashes. The first poll of a session seeds silently. On a resume the host
  resends every owner and size as a baseline, because changes inside a reconnect grace are recorded
  and lost.
- **Applying.** Through Nexerelin's `SectorManager.transferMarket` when it resolves
  (`CoopNexBridge`, `MethodHandles`), else a plain hand-over. The guest passes `playerInvolved` and
  `isCapture` false and `silent` true, so the conquest side effects (rebellion roll, credits lost,
  stability timeout) run once, on the host. The host applying a guest capture passes both true and
  `silent` false. Rep change strength is 0 on both: a guest's own capture already reported its
  reputation through `GUEST_REP_DELTA`. Sizes are set directly (population condition, size, weight),
  because vanilla's step helpers refuse beyond the colony cap and below 3.
- **Guest-side removal.** `CoopNpcFleetSuppressor` runs a Nexerelin pass once per session with the
  policy on, after the vanilla pass, because the guest may learn the policy from the options snapshot
  after the session-start pass has run. It removes frame scripts and, per class, the listener-manager
  and campaign-event registrations (`SectorManager` and `ColonyManager` keep their event listeners:
  prisoner loot and the guest's own market screens).
- **Off.** With the policy off nothing above runs, and the host logs and posts a warning once a
  session when Nexerelin is enabled.
- **No new message types.** `CoopMessageTypePolicyTest` is unchanged; `nexSetup` is an optional
  field old builds ignore, and forwarded actions ride the reliable `COLONY_MGMT` under the field
  `nex`, routed before any colony edit is read.
- **Forwarding.** The rows check `$global.coopIsGuest` first, so the host's rules engine never
  calls the command, then `$global.coopNexForward`, which `CoopNexCompat` sets in sector memory only
  on a guest with the policy on, and unsets everywhere else. They name co-op's own `CoopNexAction`
  command (package `com.fs.starfarer.api.impl.campaign.rulecmd`, where the engine looks) and never a
  Nexerelin one, so the file loads without Nexerelin. Each request carries a fresh id; the host runs
  an id once and answers a resend with its first answer (the last 256 are kept), so a reconnect never
  runs an action twice. Market ids cross as wire ids (`CoopMarketIds`). The host calls Nexerelin's
  static helpers with no dialog and resets `AllianceManager`'s interaction target after each.
- **Costs.** With the shared wallet the host's spend mirrors to the guest as usual. With separate
  wallets the host gives back what the action took and the answer's `charged` takes it from the
  guest's.
- **Difficulty.** Nexerelin's new-game screens replace the vanilla path `rules.csv` forces Normal on,
  and its easy-mode box writes the difficulty directly, so `CoopNewGameDialogPlugin` pins Normal every
  frame and after every option.
- **Milestones.** Nexerelin's `MilestoneTracker` is excluded from the host's partner-battle credit:
  the partner's own tracker awards the story points for its battle, and story points are shared.

Known gaps, by design for this pass:

- Hidden Nexerelin markets (faction respawn bases, the player outpost) are not fingerprinted and not
  copied.
- NPC industries built after founding, NPC agent actions and Nexerelin's intel are not copied. The guest sees the results that matter to the fingerprint and to fleets (owners, sizes,
  relations through `FACTION_REL_DELTA`, fleets through the NPC mirror).
- A market that leaves the economy without decivilizing is not reported.
- A rebellion created on the guest mid-session (by its own capture) runs until the next session
  start; anything it does to ownership is refused and undone by the host.
- A host that plays the campaign without the guest moves markets the guest's save does not have, and
  the next reconnect is refused, exactly as it would be for a decivilization.
- A task group's ships are in neither fleet between the guest's Create and the host's answer; a guest
  that reloads in that moment loses a refused group's ships (an accepted one is on the host). Reviving
  lost ships, reconfiguring (give or take ships, officers, commander skills) and joining a raid stay
  in Nexerelin's own menus, on the host's game only. "Go and despawn" stores the ships at that market
  on the host's game. A group's upkeep is billed to the host's wallet.
- The intel a forwarded fleet request, colony purchase or alliance makes lives on the host's game.
  The guest sees the fleet through the NPC mirror and the outcome in its feed.
- An agent's rebellion starts on both games; the host's decides the market, and any ownership
  change the guest's copy makes is refused and undone.
- Suspending autonomy from the guest assumes the host's world is paused while the guest is in the
  dialog, which it is with the menu-time rules on; otherwise the host's suspension starts a few
  seconds late.
- With shared administrators, the guest's donation leaves its roster at once. If the roster change
  reaches the host before the request does, the host's game has no such administrator, the market
  keeps its old one there, and the guest's feed says so.
- Nexerelin's vengeance fleets and war weariness hear only the host's own battles
  (`CampaignEventListener.reportBattleFinished` is not replayed for the partner's).
- A conquest mission the guest accepts for a faction other than the commission's cannot complete:
  the host refuses a guest capture for that faction.
- Milestones and the Nexerelin stipend run per player, so with the shared pool and wallet each
  milestone can pay once per player and a stipend is paid twice.

## Guest parity design (`coop.compat.quests`, `coop.guestFactionActions`)

Branch `archon/guest-parity`. Goal: what the host can do on its own game, the guest can too, with the
host still the one authority for the shared world. Feasibility report:
`archon-coop/research/GUEST_PARITY.md` in the project files.

| State | Owner | How it crosses |
| --- | --- | --- |
| A quest or bounty fleet the guest's own game spawned | the guest, which simulates it and fights it | guest to host as `NPC_FLEET_SET` with `guest:` ids, once a second while there are any and once more when the last one goes; the host mirrors them in a second registry that its own replicator skips and never lowers the engagement shield of |
| Which guest fleets count | the guest's sweep | `CoopGuestQuestFleets.judge`: a local NPC fleet (not the player, a station, a coop mirror or a staged encounter) that is `$missionImportant`, has an `IntelInfoPlugin` among its event listeners, or carries `$coopGuestOwned` or the sticky `$coopGuestQuestFleet` stamp |
| An NPC pair relation the guest's game moved | the host | guest to host as `GUEST_REP_DELTA` type `FACTION_PAIR`, target the pair key, the *difference* since the host's or the guest's last word; the host folds it in clamped and answers with `FACTION_REL_DELTA` |

- **Why the guest keeps the fleet instead of the host simulating it.** The quest's logic (HubMission
  stages, `PersonBountyIntel`, MagicLib's `ActiveBounty`, a faction mod's script) lives in the guest's
  memory and listens to that fleet object. Re-creating the fleet on the host would leave the guest's
  quest watching a mirror whose death the guest's game never reports to it. Kept local, the battle is
  an ordinary vanilla battle on the guest and the quest completes the way it does solo.
- **Why the host cannot engage it.** Two simulations of one fleet would disagree about who killed
  it. `tickHost` passes a null interaction target to `assertEngagementShields`, so the shield is
  always up; the host joins the guest's battle with Fight Alongside instead.
- **Safety.** `acceptedFromGuest` drops every entry without the prefix, so a guest can never address
  a host fleet through this channel; the second registry means it could not anyway. The sweep asks
  the keeper only about fleets it would remove, and a keeper that throws keeps nothing.
- **Differences, not values, for relations.** A host change and a guest change to the same pair in the
  same moment add up. The guest's watcher records every host value it applies, so nothing is echoed;
  a guest move not yet scanned when a host value lands is sent first (`noteHost`). The first scan of
  a session, a faction that appears, and a policy turned back on all record a baseline silently.
  With Nexerelin enabled and `coop.nexerelinCompat` off the guest reports nothing, because its own
  Nexerelin diplomacy is then running. Pairs with the player's faction stay on the existing
  player-reputation path.
- **No new message types.** `CoopMessageTypePolicyTest` is unchanged; `NPC_FLEET_SET` simply flows
  the other way too, and `CoopRepDelta.TargetType` gains `FACTION_PAIR`.
- **On by default.** Archon mode, on by default, covers both policies (the owner asked for everything
  as shared as possible, 2026-11-28), and each has its own switch under it, also on by default.
  With `coop.guestQuests` off (or Archon mode off) the sweep is unchanged and the host drops any
  guest mirrors on its next frame; with `coop.guestFactionActions` off the host ignores
  `FACTION_PAIR` and the guest's watcher is reset.

Known gaps, by design for this pass:

- Vanilla person bounties for the guest's own game stay off: `PersonBountyManager` is a suppressed
  spawner. The guest sees and collects the host's instead ("Shared host bounties design" below).
- A quest fleet with none of the marks is still swept; a mod can opt it in with `$coopGuestOwned`.
- Host mirrors of guest fleets glide on 1 Hz samples; under fast-forward they step about once a
  second.
- Nexerelin's intel for the host's invasions and fleet requests stays on the host's game.

## Shared host bounties design (`coop.guestQuests`, `BOUNTY_SET`)

Branch `archon/shared-bounties`, the person-bounty half of the plan's Phase 34. The owner's pick:
both players see the host's bounties and either one's kill pays.

| State | Owner | How it crosses |
| --- | --- | --- |
| The host's person bounties (vanilla `PersonBountyIntel`) | the host | host to guest as `BOUNTY_SET`: the whole visible set as `CoopHostBounty` records, polled every 2 s and sent only when its hash changes. Reliable TCP, set-reconciled like `EXPEDITION_WARNING`, and it survives the drop edge |
| The guest's entries | the guest, from the host's set | one `CoopPersonBountyIntel` per record, added, updated and removed every 3 s by `CoopBountySync.plan`; primitives and strings only |
| Whether the partner's battle killed a target | the host | read from the partner's `BATTLE_RESULT` before `CoopBattleResultReconciler.apply` runs: the fleet destroyed, a crewless survivor, or the flagship lost (`CoopBountySync.partnerKilledTarget`) |
| The payout | vanilla, on the host | `PersonBountyIntel.reportBattleOccurred` with `CoopPartnerKillBattle`, a synthetic battle with the host's player fleet on one side and the target on the other. Shared treasury on: the host's wallet gets it and the treasury mirrors it. Off: `CoopCreditTransfer.forwardBountyPayout` sends it on as `CREDITS_GRANT` reason `bounty:<id>`, so the guest's credits rise and the host's do not |

- **Why the payout runs before the reconcile.** The reconcile removes the target's dead ships, and the
  bounty's own advance then ends it `END_OTHER` with no reward because the flagship is gone. So the
  pump runs the credit first, once per battle id (`hasApplied`); vanilla's `result != null` check
  makes a second run a no-op anyway.
- **How vanilla is made to pay.** `reportBattleOccurred` pays when the player is involved, the target is
  involved and not on the player's side, and the target's flagship is no longer captained by the
  bounty's person. `LiveTarget.payPartnerKill` removes the person's flagship from the host's copy of
  the fleet first (a ship that would inherit the person as captain gets a random one), then calls
  vanilla with the synthetic battle. The reward, the reputation, the intel's result text and the
  shared bounty data then come out as they do solo. A battle the host itself fought is left to
  vanilla, which has already paid it.
- **Twin hulls.** Survivors match host ships by hull or variant count, so of two Eagles either could be
  removed. The reconcile now keeps the ship whose captain came back named on the partner's mirror
  (`survivorCaptainsFirst`), and the kill rule says the flagship survived when a survivor carries the
  person's name.
- **Hostile on the guest.** Vanilla makes the target a pirate only while the host's player is in its
  location and neutral otherwise, and the guest's mirror copies that. The guest makes the mirror of an
  active target a pirate while the guest is in that location (`CoopBountySync.styleTargets`, once a
  second) so it can engage it.
- **Off.** With `coop.guestQuests` off the host reads no intel and sends nothing; turned off mid-session
  it sends one empty set and the guest's entries go. The guest drops its entries when the session ends,
  and an entry nothing refreshes for 10 days ends itself (the expedition warning's rule). On by
  default: Archon mode and `coop.guestQuests` are both on.
- **One new message type.** `BOUNTY_SET` is in `CoopMessageTypePolicyTest`'s known and drop-edge tables
  and nowhere else: not coalesced (a set replaces the last one anyway, and the guest acts on the newest
  sequence), not a reliable one-shot.

Out of scope for this pass: a host bounty the guest kills while the host is not connected. System
bounties, contact bounties and mod bounties are the shared-missions design's (below); the guest's
`SystemBountyManager` was already removed by the spawner filter's `BountyManager` suffix rule.

## Shared missions design (`coop.sharedMissions`, `MISSION_SET`)

The owner's ask: both players see every mission at once, and if it completes for either it completes
for both, with one payout. Coverage by mission family, and what cannot be covered, is in
`archon-coop/research/SHARED_MISSIONS.md`.

| State | Owner | How it crosses |
| --- | --- | --- |
| A mission, bounty, commission or story step | the game of the player who took it (one copy only: a vanilla mission is stages, triggers, memory flags and fleet listeners that cannot run twice) | that game's whole set as `MISSION_SET`, either direction: `CoopSharedMission` records, polled every 2 s (`CoopMissionCapture`) and sent when the hash changes; resent in full at session start; survives the drop edge |
| Which intel entries count | `CoopMissionRules.classify` | a vanilla mission class (`BaseHubMission`, `BaseMissionIntel`, the bounty and commission intels, the bar specials) or vanilla's job tags (Missions, Accepted, Bounties, Story, Commission), so a mod's job counts too; never coop's own intel, contacts, events, bases (`BASE_SET`), logs, or a board offer still `POSTED`. With `coop.guestQuests` on the host's person bounties stay on `BOUNTY_SET` |
| The words | the owner's game | the entry draws its list line and description into `CoopTextTooltip`, a `TooltipMakerAPI` that records text (with `%s` filled, highlights, bullets, headings, grid pairs) instead of drawing; refreshed every 10 s or on a stage change; at most 64 missions, 40 lines each, 400 K characters a set (descriptions dropped from the oldest first) |
| The partner's entries | the other game | one `CoopSharedMissionIntel` per record, reconciled every 3 s (`CoopSharedMissionSync`); the ending is announced once; an entry the owner dropped fades out; 10 days with no session update ends it; a session end removes them all |
| The guest's battle against host fleets | the host | before the battle result's reconcile, `CoopPartnerBattleCredit`: snapshot the fleets, take out the partner's kills, tell their listeners and the global ones with `CoopPartnerBattle` (a stand-in `BattleAPI`, the partner's mirror as primary), `checkStageChangesAndTriggers` on each mission told, despawn the destroyed mission fleets with that battle as the param, then read what the host's wallet gained. Once per battle id |
| The payout | vanilla, on the owner's game | shared treasury on: the host's wallet is the shared one. Off: what the guest's battle earned goes on as `CREDITS_GRANT` reason `mission:<battleId>` |

- **Attackable targets on the guest.** A mission puts `$cfai_makeHostile` and `$lowRepImpact` on its
  target; the guest's mirror carries none of the host fleet's memory. Each record lists its target
  fleets (the fleets the mission listens to, and those it made `$missionImportant`) and which carry
  each flag, and the guest sets them on the mirrors in its location once a second, under its own
  markers so it only ever clears what it set.
- **Story fights stay the owner's.** A target with a vanilla defeat trigger (other than the "go home"
  one) is locked: its scene plays on the victory screen of the game that fought, so on the guest the
  engagement shield stays up (`CoopNetPump.assertMirrorEngagementShields`) with a one-time feed line.
- **One contract, one holder.** Both players see a shared contact's first offers. When both games
  hold the same contact's same job at the same place (the giver matched by person id or, since
  market people are minted per engine, by name), the later acceptance is handed back through
  vanilla's abandon stage (inside the no-penalty day); a tie goes to the host. Story missions never.
- **The guest's own leftovers.** A guest save can hold `SystemBountyIntel` entries from before; with
  the policy on they are ended once per session, because nothing on the guest ages them.
- **The host cannot fight the guest's targets.** No battle result travels host to guest, so the
  guest's quest mirrors keep their shield on the host, as before; the host joins with Fight Alongside.
- **Off.** With `coop.sharedMissions` off a game reads no intel and sends nothing; turned off
  mid-session it sends one empty set and the partner's entries go.
- **One new message type.** `MISSION_SET` is in `CoopMessageTypePolicyTest`'s known and drop-edge
  tables and nowhere else, like `BOUNTY_SET`.
- **Saves.** `CoopSharedMissionIntel` is saved under its own class name with no alias; it holds the
  record as one encoded string (`README_DEV.md`, "Save-Visible State").

## Shared knowledge design (`KNOWLEDGE_SET`)

What each player has learned or set for the shared faction, beyond the wallet and the levels. One
pure core, `CoopSharedKnowledge`, holds every rule and talks to the game only through its `Engine`;
`CoopSharedKnowledgeLive` is the adapter. The pump ticks it after the shared bounties, every 2 s.

| State | Owner | How it crosses |
| --- | --- | --- |
| Learned abilities (`CharacterDataAPI.getAbilities`, minus the mod's own `coop_` ones) | each player; a grow-only set | the whole set; the receiver runs vanilla's `AddAbility` for each one it lacks. Reverse Polarity and Generate Slipsurge go on the in-hyperspace bar, as the topography event puts them |
| Systems entered (`StarSystemAPI.isEnteredByPlayer`) | each player; grow-only | ids; gen-time system ids match on both engines |
| Discoveries: custom entities whose spec is discoverable and which are no longer waiting | each player; grow-only | `CoopEntityIds` key plus entity type; the receiver clears `discoverable` and the sensor profile itself (no XP, no listeners), and adds the warning-beacon intel for a beacon. Runtime-spawned entities are skipped: their ids differ per engine |
| Topography bar (`HyperspaceTopographyEventIntel`) | each player's own readings, counted in the save (`own`, `cycles`) | each side sends its own count; the receiver adds the partner's new readings through vanilla `setProgress` (so a stage's reward fires there), capped one below the top. Only a player's own reading fills the bar; when the partner's fill count rises, this bar restarts at the partner's new value |
| Faction look (`FactionAPI` name, article, ship and person prefixes, logo, crest, secondary colour and segments, description) | a register; latest edit wins, a tie goes to the host | the value and a version; a value that differs from the last one this side saw is a local edit and takes a version above both sides' highest. The main colour has no setter, so it is not shared |
| Fleet doctrine (`FactionDoctrineAPI` eight numbers) | the same register rule | the same; ship priorities belong to the shared blueprints rule (colonies thread) |
| Developed contacts (`ContactIntel`, not potential, not lost) | each player; grow-only | person id, market id, the person's look, contact types (tags) and relationship; the receiver finds the person (important people, then the market) or makes them, adds them to the market, gives them the types and the relationship, and develops the contact, or suspends it when it would go over the local limit. A person matched by name under another id keeps the partner's id in `$coop_partnerPersonId`, and both the contact line and a person `REP_DELTA` name it by that id (`CoopContactPeople`). For a contact both hold, missing types are added on both, and the guest takes the host's relationship (#7) |

- **One message, the whole state.** `KNOWLEDGE_SET` is a body message (`KS1` header, one escaped
  record per line). It is sent at a session's start and on resume, whenever the state changes, and
  every 30 s anyway, so a lost copy heals itself: coalesced, not a reliable one-shot, and it survives
  the drop edge. A side that knows nothing yet (no sector) sends nothing. Unknown or broken lines cost
  only themselves, so a later build can add parts.
- **Each rule has its own switch.** A rule that is off on a side neither sends that part nor merges
  it. Each is under Archon mode on the Coop Options page.
- **No echo, no double pay.** A value learned from the partner is recorded as seen, so the next poll
  does not count it as news; discovery XP and Topographic Data are paid only to the player whose own
  action earned them.
- **First session.** Sets are unioned, the two topography bars are added together, and the host's look
  and doctrine stand unless the guest edited its own after the rule first read it.

Known limits: if both players' own readings fill the bar in the same few seconds, both get a
Topographic Data. Losing a contact, its priority and its suspension stay each player's own. Loading an
older save on one side can count the partner's topography readings a second time, because the
watermark lives in that save.
## Shared faction design (`coop.sharedBlueprints`, `coop.sharedDesigns`, `coop.sharedProduction`, `coop.sharedAdmins`)

Colonies were already co-owned through `COLONY_MGMT`: either player builds, upgrades, installs items
and AI cores, queues construction, sets free port and immigration, and abandons, and income and upkeep
go through the 50/50 colony split, which the shared wallet then holds once. Raids and decivilising go
through the world-delta channel. What still lived on one game was the faction's state outside the
colony screen. `coop.colony.CoopFactionShare` moves it: every 2 s each source reads its state as a
few sections (a key and a canonical text body), and a section whose body differs from the last one
both games held is sent whole in a `COLONY_MGMT` message under its own `share` field. So it gets acks,
resend across a reconnect and the grace hold with no new message type, and the replicator routes it
before the colony decoder. A section is either taken as it is (LATEST) or merged (MERGE).

- Start of a session (or a rule switched on): the host sends every section and a done marker; the
  guest sends nothing for that source until the marker lands, then sends what only it has. A guest
  whose rule starts later asks, and the host answers with a fresh baseline.
- Two edits inside one poll: the host answers every guest section it takes with what it now holds,
  so both games end on one copy instead of swapping. A merged section converges by itself; a union is
  never sent twice in a session, so an entry one game cannot take (a mod only the other runs) stays
  where it is instead of bouncing. A section the engine could not take is retried twice and is never
  sent back half-applied.
- Blueprints (`bp`): `known` is a union of ships, weapons, fighters, hull mods, industries and the
  hull mods the player character learned; a sync never forgets one. `priority` is the priority marks
  plus the four auto-enable switches, LATEST. `Faction.addKnownShip` marks a new ship as a priority
  when auto-enable is on, on both games, so that needs no second message.
- Saved designs (`design`): one section per base hull, the four visible slots of RC9's
  `SavedVariantData` (stock variant id, saved design, or empty), LATEST. A saved design keeps its
  `svd_` id on both games and is rebuilt from its `CoopShipDetail`; the same id is never rebuilt
  twice. A hull still on the stock goal variants the engine seeds it with is not sent. The
  recently-removed list and the autofit options stay each player's own. A design whose hull or
  weapons this game lacks leaves that hull's slots as they were.
- Custom production (`prod`): the order book and gathering point, LATEST. Only the host's game
  produces: in the guest's month-end economy step `CoopProductionHold` clears the guest's gathering
  point, so `CoreScript.doCustomProduction` returns before it charges or delivers, and puts it back
  straight after. The host charges the cost (once for both with the shared wallet; the host alone with
  separate wallets) and delivers into the gathering point's storage, which both players share.
- Administrators (`admin`): `roster` is a set with removals: hired on either side is hired on both,
  let go on either is let go on both and stays gone (`coop.sharedAdmins.dismissed` in the save). Each
  administrator travels as a `CoopPersonDetail` kept in their memory (`$coop_sharedAdminDetail`), so
  both games send the same text. `gov` is per colony: the player (`@self`, each game's own player
  character, as vanilla), a rostered administrator, or an AI core (rebuilt from the core's admin
  plugin). Both games now pay every salary, so with this rule on the colony split counts the
  `ADMIN` node, and each player pays half: once in total.
- Construction refunds: when the engine drops a queued construction it can no longer build,
  `BaseIndustry.buildNextInQueue` refunds its cost to the local player, on both engines.
  `CoopConstructionRefunds` sees an item leave a queue while no industry of that id appears, outside
  the colony screen and while the game runs, and takes the partner's half back out, so the refund
  lands once between both games (with separate wallets each player keeps half).

Compiled against the RC9 game jars; unit-tested (`CoopFactionShareTest`, `CoopFactionSourcesTest`,
`CoopColonyShareEdgesTest`, a mutation twin for each rule); the test run's shared step checks a
blueprint, a design and an order both ways (`coopbot drive`, verbs `factionshare`, `blueprint`,
`savedesign`, `production`). Not yet run in a game.

## Colony crisis meter for the guest (`coop.sharedCrisisMeter`)

william's decision (2026-11-29): the guest sees a read-only copy of the host's colony crisis meter.
Vanilla's meter (`HostileActivityEventIntel`) is a simulation: its progress rolls crises and launches
raids and expeditions, so the guest's own meter stays ended (`CoopNpcFleetSuppressor`) and only the
host's game runs one. The copy is what that meter shows, read on the host and drawn on the guest.

- Host: every 5 s, `CoopCrisisMeterSync.captureHostBlob` reads progress, the maximum, the month's
  change, the stages (and the threat a randomized stage rolled), the factor table (monthly and
  one-time) and up to four hardest-hit systems with their danger and main threats. Only getters.
- Wire: an optional `crisis` field on `EXPEDITION_WARNING`, so it shares that message's reliable
  resend, session-edge rebroadcast and guest reconcile. The empty string is no meter (no colonies yet,
  the rule off, or Archon mode off) and takes the guest's page down. A failed read keeps the last meter.
- Guest: one `CoopCrisisMeterIntel` page under Colonies and Coop, a plain intel entry (not a
  `BaseEventIntel`), so nothing on the guest can move the meter. It stores the blob as one string,
  ends itself after 10 days with no session, and session end removes it. No pop-up when it appears.
- Not shown: the meter's bar graphic and its story-point "escalate" button, which only make sense on
  the meter that runs.

Compiled against the RC9 game jars; unit-tested (`CoopCrisisMeterTest`, `CoopCrisisMeterSyncTest`,
`CoopCampaignReplicatorCrisisMeterTest`). Not yet run in a game: checks CM1 to CM3 below.

## The host's NPC wars and Pather cells on the guest

Two of vanilla's managers are held back on the guest, so their entries were missing there:
`FactionHostilityManager` (NPC wars) and `LuddicPathBaseManager` (Pather bases and the cells they
plant on markets, player colonies included). The wars themselves already reached the guest as
relations; the cells did not reach it at all, so the guest's colonies read one stability point
higher than the host's. Both now ride `EXPEDITION_WARNING` as optional whole-set fields next to
`crisis`, read by the host's one-second warning poll and reconciled by the guest's five-second pass.

- Wars (`hostilities`): one record per war, the two faction ids and whether it is in its ended days.
  The guest shows `CoopHostilitiesIntel`, drawn as vanilla's `FactionHostilityIntel` (which cannot
  be built there: its constructor sets the relation). The guest's own vanilla entries go: they never
  ended, and vanilla restarted its three opening wars on every guest load. A session's first set adds without feed
  lines; a later war announces itself, and peace shows `Hostilities Ended`. Session end removes the
  copies, and a save loaded alone ends them after 10 days.
- Cells (`cells`): one record per market, sleeper or active, with its last incident. The guest
  builds `CoopMirroredCellsIntel`, vanilla's cells class with its incident step off, so the
  condition, its stability cost and the entry are vanilla's; its own vanilla cells are replaced. The
  cells stay in the guest's save between sessions.
- Incidents: the host's cells roll them; the record carries the type, the outcome, the sabotaged
  industry, the host's clock time and the disruption's end. The guest's copy records it once: the
  disruption ends when the host's does, and within 3 days of the incident the unrest lands and the
  "Incident" line shows. A guest that missed it gets the disruption and the record only.
- Not copied: an important trade fleet's departure notice and Nexerelin's entries.

Compiled against the RC9 game jars; unit-tested (`CoopHostilitiesTest`, `CoopPatherCellsTest`,
`CoopCampaignReplicatorWorldNewsTest`, `CoopMirroredCellsIntelTest`). Not yet run in a game: checks WS7 to WS12 below.

Shared settings in the handshake (from a look at what other co-op mods hit): the content
fingerprint gains a `rules` category, the `settings.json` values both games apply to something
shared (`CoopContentFingerprint.SHARED_RULE_KEYS`: colony stability, industry cap, upkeep and
refunds, level cap and experience rate, market price margins, storage fee). Every mod merges into
that file, so the mod list check could not see an edit. A mismatch refuses with a `content rules`
line, and each log lists the values on its `Coop shared rules:` line. Per-player settings (fleet
size, battle size, dev mode) are not compared. Console and dev-mode edits made on the guest are
documented, not forwarded. Unit-tested (`CoopContentFingerprintTest`); check WS13.

## Hidden bases and support fleets (issues #49, #50)

Two follow-ups from the other co-op mods pass.

**Hidden bases** (`CoopBasePlace`). The pirate and Pather base constructors pick a spot over
`Misc.random`, name the station and give it an orbit with spin; run again on the guest they rolled
another spot and another name. The host's base record now carries the placement: the orbit focus id
(planets and stars are seed-generated, so the guest has the same ids), radius, period, the angle at a
game-clock stamp, the absolute position as a fallback, and the name. The set hash sees only what is
fixed for the base's life (name, focus, radius, period), so a moving angle never rebroadcasts the
set. After each five-second reconcile the guest advances the stamped angle by vanilla's own
`360 * days / period` and moves its copy when anything differs (angle within 2 degrees): entity and
market renamed, orbit set with the base's own spin. A focus the guest does not have puts the base at
the host's position orbiting the star, once. Older 5-field records still decode. Not copied: the
station commander.

**Support fleets** (`CoopSupportFleets`). The guest's dialog runs as usual, so the guest picks the
fleet and pays on its own game. Its vanilla `SupportFleetIntel` then never became a fleet (no route
managers, and the suppressor). Now:

| Step | Where | What |
| --- | --- | --- |
| Request | guest | `CoopSupportFleetGuestLive.takeNewRequests` reads each exact-class `SupportFleetIntel` (route and destination through `MethodHandles`), ends it with its route, and sends `req` with id `g<route seed>`, type, size, the wait leg's jump point, the system, the source colony and the instant flag |
| Launch | host | `SupportFleetSpawner.addSupportFleetRoute` with the same arguments, then a `CoopPartnerSupportFleetIntel`; once per id, remembered in `coop.supportFleets.handled` across a save; no charge. A failure comes back as a feed line (the guest's credits are not returned) |
| Set | host to guest | every second, when changed: one entry per support fleet, the guest's and the host's (id, owner, type, size, phase, fleet id, whole days of ETA, wait and operation, places, who it follows, and the fleet memory its conversations read). Days round up, so the set changes once a game day |
| Copy | guest | one `CoopRemoteSupportFleetIntel` per entry, a `SupportFleetIntel` whose `getFleet()` is the guest's mirror, so `MiscCMD`'s commands find it; the entry's memory is copied onto the mirror every second |
| Orders | guest to host | follow, hold and extend from the mirror's conversation are queued by the stand-in; resupply and go-home mark the mirror as returning, which the guest takes back off the mirror and sends as `return` |
| Following | host | the fleet follows whoever gave the last follow: the guest's order points it at the guest's mirror (a host fleet is first taken over, `adopt`), the host's own conversation at the host. Vanilla's catch-up rule runs against the one it follows; with the guest gone it holds where it is |

**A base the guest destroys** (issue #95). The guest fights its own station fleet (station fleets are
never mirrored), so its battle result names nothing the host knows, and the host's next set used to
rebuild the base. Now the guest's reconcile notices a mirror that vanilla ended as a player kill and
sends `WORLD_DELTA(BASE_DESTROYED)` under the host's market id (paired from the base set, never guessed
by system). The host runs vanilla's own kill on its real base once
(`PirateBaseIntel`/`LuddicPathBaseIntel.reportFleetDespawnedToListener` with a `CoopPartnerKillBattle`):
station gone, market out of the economy, intel destroyed, the bounty paid into the host's wallet and,
with separate wallets, sent on to the guest like a person bounty. Its next set leaves the base out; until
then the guest holds it back. The guest's mirrors drop any bounty they roll for themselves, so a kill
pays once; the guest's intel therefore shows no bounty on a base. A kill the host never ran because
the session ended loses to the host's base.

Not covered: a task force fighting in the guest's own battles (issue #51; no friendly host fleet can
join a guest battle today, patrols included). The vanilla count of support fleets the dialog allows
reads the host's whole set on the host and the guest's stand-ins on the guest.

Compiled against the RC9 game jars and unit-tested (`CoopBasePlaceTest`, `CoopBaseAuthorityTest`,
`CoopSupportFleetsTest`, the message-policy and options tests). Not yet run in a game: checks HB1 to
HB4 and SF1 to SF11 below.

## Salvage sites and fleet conversations on the guest

A sweep for features that worked on the host but not on the guest (2026-11-29) found two gaps
outside the hidden bases and support fleets.

- Salvage sites (`SITE_STATE`): each game kept its own `$defenderFleetDefeated` and `$usable`, so
  the partner met the same guardians again and took their loot again, could pay the hypershunt's
  repair a second time, and the hypershunt and cryosleeper colony bonuses worked on one game only.
  Both games poll their salvage sites on the five-second skeleton poll and report a site that is
  beaten or brought online, the first poll included; the other game sets the same flags and drops
  the guardians, exactly as vanilla does after a win.
- Fleet conversations (`fleetTalk`, `FLEET_TALK`): a mirror carries none of the host fleet's
  memory, so the guest got a plain greeting from a ship in distress, a responder to a distress call
  (its own included) and a scavenger. The host sends the flagged fleets with its world news; the
  guest's mirrors get the flags, and the guest's own outcome (fuel sold or given, crew taken, help
  accepted) goes back so the host's real fleet stops asking, scuttles what vanilla scuttles, or goes
  home. Trade stays with the player who made it.

Compiled against the RC9 game jars; unit-tested (`CoopSkeletonMutationWatcherTest`,
`CoopSkeletonMutationReplicatorTest`, `CoopWorldDeltaTest`, `CoopFleetTalkTest`,
`CoopCampaignReplicatorFleetTalkTest`). Not yet run in a game: checks GS1 to GS7 below.

## Station kills (#94)

Station fleets are never mirrored: the NPC replicator skips `isStationMode()` fleets and the guest's
suppressor keeps the stations its own game generated, so each player fights its own copy and a
`BATTLE_RESULT`, which names fleets by mirror id, says nothing about a station. Now the game where a
station dies in battle reports it as `WORLD_DELTA(STATION_DESTROYED)` (`coop.campaign.CoopStationKills`,
read from vanilla's `reportFleetDespawned` with `DESTROYED_BY_BATTLE`), keyed as both games can resolve
it:

- `market:<market id>` for a market's orbital station. The other game runs its station industry's
  own `reportFleetDespawnedToListener` (`OrbitalStation`: disrupted for half its build time, the
  station rebuilt), never a despawn, and puts back the abort flag that step sets. A station already
  disrupted there is left alone.
- `fleet:<fleet id>` for a station with no market, such as a Remnant nexus. The other game despawns
  its copy as destroyed in battle, which is what stops `RemnantStationFleetManager` spawning from it.
  If the fleet ids differ between the games, the one station with the same system, faction and hull
  is taken; two such stations match none.

The guest reports kills its player made; the host reports every station destroyed on its game, its
NPC fleets' kills included. On the host the kill runs with a `CoopPartnerKillBattle` (its player on
the winning side), on the guest with no battle, so nothing pays twice. Each kill carries its game time:
the ledger takes each kill once and drops the host's echo, and a station killed again months later is
a new kill. Hidden pirate and Pather bases are not keyed here (their markets are hidden); #95 handles
them through `CoopBaseAuthority`.

Unit-tested on the public 0.98a API with shims (`CoopStationKillsTest`,
`CoopCampaignReplicatorStationKillTest`, `CoopWorldDeltaTest`). Not yet compiled against the RC9 jars
or run in a game: checks ST1 to ST4 below.

## Abandoned-station storage (#111)

RC9 inspection on 2026-11-29 confirms the lookup gap in the code: vanilla's
`Misc.setAbandonedStationMarket` creates an already-unlocked storage market and attaches it to
the station with `setMarket`; it never registers it in the economy. The shipped Corvus, Yma and
Mayasura world scripts call it with `corvus_abandoned_station_market`,
`yma_abandoned_station_market` and `mairaath_abandoned_station1_market`. Corvus also starts with
a stored Hermes. These findings came from the API source/bytecode and world scripts read in place,
not from running the game. The reported failure used old build `5973f6d`; current-build reproduction
and a fresh host's actual economy lookup are still owed (AS7).

`CoopMarketLookup` first checks the economy, then matches the exact market id on entities in every
system and hyperspace. The replicator translates wire ids through `CoopMarketIds` before using it;
the storage-unlock adapter uses the same resolver. No suffix guessing, economy registration, cached
engine objects, new message, policy or saved state. The existing reliable `MARKET_TXN` and
`senderId#seq` ledger still deliver and apply a guest's action once across a reconnect grace.

**Existing guest-only storage is not merged automatically.** The host stays canonical, and the first
storage snapshot reconciles the guest locker to the host's quantities and ship listing. There is no
old baseline identifying missed deposits or withdrawals, so summing the two lockers could duplicate
shared cargo and the initial Hermes. Keep backups of both saves before the first patched connection.
While disconnected, recover only known guest-only cargo/ships from the old guest locker into the
guest fleet and save, then reconnect and deposit them into shared storage. Do not recover items the
host already has. If a snapshot was already saved over the local locker, use the retained old guest
save after reconciling the item list with the host; the host cannot reconstruct missing local stock
without it. This recovery procedure needs the disposable-save check AS6 before use on a real pair.

Compiled and unit-tested against the RC9 jars: `CoopEntityMarketStorageTest` exercises real
transaction capture and the host/guest adapters with fake worlds, including duplicate delivery after
baseline rearming, fresh identical actions, unlocks without an economy, and old-stock replacement.
The new regressions failed on the economy-only implementation before the fix. No live check passed
in this work. Owed checks AS1–AS7 are in [#129](https://github.com/whryan/ssect_mod/issues/129),
under [#52](https://github.com/whryan/ssect_mod/issues/52).

## Joint battle flow

1. Partner turns on `coop_ally` (Fight Alongside) and `coop_follow` (Follow Partner). Either
   player engages.
2. The fighting machine runs the battle. `CoopPartnerPilotCombatPlugin` tags the partner's ships,
   shows the stream hint, and deploys the partner flagship if needed.
3. The partner opens Parsec or Steam Remote Play to that screen. Keys sent over the stream reach the
   game as local keys, so Cooperative Combat's player 2 bindings work.
4. With the fork's options on, player 2 gets the flagship automatically and can only cycle their own
   ships. Losses return to the partner's real fleet through the existing ally reconciler.

## Join any battle

When either player starts a battle, the other gets a prompt to join it by flying one ship, whether
or not their own fleet is there.

1. The fighting machine adds join lines to every `BATTLE_STATUS` (`JoinBattleWire`): whether it can
   hand a ship over (Cooperative Combat enabled, the fork takes pilot requests, player 2 has keys),
   player 2's keys in words, side 0's deployment points, who flies each own-side ship, the reserves
   of both players' fleets, and how the newest pick went. `CoopBattleStatus.decode` skips them.
2. The other machine shows "join this battle" (`JoinBattleDialog`) once a status says it can: their
   own ships first when their fleet is there, then the fighting player's ships on the field, then
   reserves. Never the ship the fighting player flies, their flagship, another fleet's ships,
   stations or modules. A reserve that needs more deployment points than are left is listed but
   cannot be picked.
3. A pick goes back as a `JP1` line in a `JOINT_ORDER` body, read mid-combat by the existing drain
   and queued apart from orders. `JoinBattleHost` checks it against the battle as it is now, deploys
   a reserve (`spawnFleetMember`, as the deploy-next key does), and writes `coop.pilotRequest.p2`.
   The fork hands that ship to player 2 in its render pass (so also while combat is paused), answers
   in `coop.pilotResult.p2`, and publishes `coop.pilotedShip.p<N>` every frame. The fighting player
   is not asked; their screen says "<name> now flies <ship>".
4. The joiner flies it from their own game, with joint command on: Watch and fly (the battle stream,
   the fighting player's screen as video) or Fly it from here (the battle view, the battle drawn from
   streamed state with their own camera, `archon-coop/features/battle-view`). Or they fly it on the
   fighting player's screen over Parsec or Steam Remote Play, or at the same keyboard. The prompt
   then offers both of those, Pick another ship, Stop flying (the AI takes it back) and Close. If
   their ship is lost, the list comes back. Not this battle or Close puts it away until the
   next battle; Cooperative Combat's own Pilot Next Ship key still works over the stream.

Pausing needed no change. The host holds both clocks while either side's battle runs
(`CoopSharedPauseCoordinator.eitherInCombat`, from `CoopBattleBridge.combatPauseIntent`), and the
guest follows the host's clock, which stopped in the dialog that started the battle; the prompt is an
interaction dialog, so it pauses its own machine too. `CoopBattleBridgeTest` covers both directions.

If the joiner's connection drops while they fly a ship, the fighting machine notices: nothing at
all (not even the 3 s ping) has arrived for 6 s, read from the link clock the mid-combat drain keeps
current (`JointPilotDropWatch`, fed by `JointHooks.partnerSilenceMillis`). It pauses the battle once
and says "<name> lost connection while flying a ship. Battle paused. Their ship sits idle until they
are back."; the fighting player unpauses when ready, and "<name> is back in contact." follows when
traffic returns. A joiner who only watched gets "Lost contact with <name>." and no pause, and one who
stepped away on purpose still pings, so it never fires for that. Test runs (the AI flies a quiet
partner's ship) say it without pausing.

The prompt ranks `JOIN_BATTLE` in `CoopDialogArbiter`, below every other coop dialog and above the
tactical map, which comes up once the prompt is closed. The joiner is player 2 on the fighting
machine, so a local player 2 there and a remote joiner cannot both fly. A pick from the prompt is
honoured even with the fork's "partner ships only" on (that filters only its own cycle key). With
no Cooperative Combat on the fighting machine, or an older fork, there is no prompt, and the
joiner's log says why once. The contract gains `coop.ccPilotRequests`, `coop.pilotRequest.p<N>`,
`coop.pilotResult.p<N>` and `coop.pilotedShip.p<N>`, pinned in `CoopPartnerPilotTest` and the fork's
`PartnerShipsTest`.

## Listen in design (`coop.convo`, `coop.listenIn`)

Like a party game's shared conversations: one player talks, the other watches it live and can point
at an option, but only the talking player chooses. Both games are both sides at once:
`CoopConvoSpeaker` streams this player's own dialog, `CoopConvoListener` follows the partner's, and
`CoopConvo` (ticked from `CoopNetPump.tickConvo`, after the joint map) joins them to the wire. The
rules are pure; `CoopConvoLive` is the only class that touches the game, and `CoopConvoMirrorDialog`
is the copy.

**Reading a dialog.** The API has no call for a dialog's text or its options. Both panels are
`UIPanelAPI`, so `CoopConvoLive` walks `getChildrenCopy2()`: each `LabelAPI` under the text panel is a
paragraph (its text and base colour; blank ones skipped), each `ButtonAPI` under the option panel is an
option (its text, with a leading `3. ` dropped when it matches the button's place, and whether it is
enabled). Buttons inside the text panel (tooltips, inline links) are not options. The walk stops at
depth 8 or 2000 nodes. Who is talking is the target's active person, or a fleet's commander; the
place is the target's name. A dialog whose plugin is one of this mod's own (`coop.` classes: the copy,
Coop Options, the joint dialog) is never streamed. The dialog is read every 500 ms while nobody
listens (title and person only) and every 100 ms while the partner does.

**Picks.** There is no event for "the player chose an option". Vanilla echoes the chosen option's
text as a new paragraph (`InteractionDialogAPI.addOptionSelectedText`, which
`RuleBasedInteractionDialogPluginImpl.optionSelected` calls first), so the first of up to three new
paragraphs that reads like one of the options on screen a poll earlier is the pick. A dialog that
does not echo still mirrors its text and options and shows no "chose" moment; a Leave that closes the
dialog shows only the end.

**Wire.** Three types, all whole state or harmless to lose, none reliable one-shots:

| Type | Direction | What | Tables |
| --- | --- | --- | --- |
| `CONVO_VIEW` | speaker to listener | a header (id, rev, state, title, screen, person) while nobody listens; the full view (up to 80 paragraphs and 24,000 characters from the end, 40 options, the pick sequence) while the partner does. Sent on change and again every 5 s (header) or 3 s (full); an `ENDED` view closes it | coalesced, survives the drop edge, high frequency |
| `CONVO_LISTEN` | listener to speaker | "I am listening to dialog `<id>`" or "I stopped"; re-sent every 5 s. A speaker that hears nothing for 15 s goes back to headers | coalesced, dropped on the drop edge, high frequency |
| `CONVO_SUGGEST` | listener to speaker | option index and text, at most one every 400 ms | dropped on the drop edge |

The body is versioned (`CV1`), one record per line, and every text field goes through `CoopDelimited`. Each dialog object gets an
id `<side>-<n>`; its views count up in `rev`, and an older rev never replaces a newer one.

**The copy.** The key (`coop.listenKey`, L) is a `CampaignInputListener` installed for a live
session. It takes the press only while it means something: a partner conversation is going and this
player is on the campaign map with nothing of its own open (no dialog, menu or core tab). Any other
press goes on to the game, so a binding on the same key still works the rest of the time. Pressed with
a partner conversation going, it sends `CONVO_LISTEN` and opens `CoopConvoMirrorDialog` through a
`CoopDialogController` (it waits for a free dialog slot). The copy is an ordinary interaction dialog,
so it pauses this player's map the way any dialog does; the clock is already paused while the partner
talks. It shows a blue header line, then the partner's paragraphs in their colours (new ones are
appended, not rebuilt), the partner's portrait (a temporary `PersonAPI` built from the view) or the
planet, then the partner's options and Stop listening (also Escape). Disabled options stay greyed.
Clicking an option sends `CONVO_SUGGEST`; the speaker flashes the matching button (by index, or by
text when the options moved) with the HUD notice `<name> suggests: <option>`. When the partner picks,
the copy flashes that option, holds 700 ms, then moves on. Behind a trade, refit or fleet screen the
options grey with `<name> is trading.` and a HUD notice says the conversation goes on when they are
back.

**Endings.** The conversation ending (or a new one replacing it) shows `<name>'s conversation has
ended.` with Close, and the copy goes by itself after 2.5 s. The partner's battle closes it with
`<name> went into battle.`; a dropped link with `Lost the link to <name>.`; the rule going off with
`Listen in was switched off.`; Stop listening closes it at once and the speaker sees
`<name> stopped listening.` A session teardown closes it silently. Nothing is saved.

## Live checks still owed

Exploration sync (fork #15-#18). All EX checks below are **not run**. Use disposable save copies.

| # | Check | Pass looks like |
| --- | --- | --- |
| EX1 | In hyperspace, the host jettisons cargo; the guest sees the pods; the host picks them all back up (fork #15) | host log `Coop salvage CONSUME reported entity=<host id>:...`; the guest's pods disappear; nothing can be taken twice. Repeat with the guest taking them first: the host's original disappears |
| EX3 | In a system with a worldgen debris field, the guest uses Scavenge on it and takes the loot; then the host scavenges the same field (fork #17) | guest log `Coop reported DEBRIS_STATE entity=<id> density=0.xxx`, host log `Coop applied DEBRIS_STATE`; the host's salvage screen shows the lower density's smaller haul, not a full field; any special the guest found is not offered again |
| EX2 | The host jettisons 100 metals and 10 heavy machinery in a system; the guest takes only the machinery and leaves; the host opens the pods (fork #16) | guest log `Coop reported POD_STATE`, host log `Coop applied POD_STATE`; the host's pods hold only the 100 metals. Then the host adds 5 food and the guest sees 100 metals + 5 food; the guest stabilizes the pods and the host's copy says stabilized for about 400 days |

Abandoned-station storage (#111, [live-check #129](https://github.com/whryan/ssect_mod/issues/129)).
All AS checks below are **not run**. Ask william before installation/setup or driving shared games;
both games must use the same current build. Use disposable save copies for recovery and link cuts.

| # | Check | Pass looks like |
| --- | --- | --- |
| AS1 | Guest docks at Corvus's abandoned station and deposits 10 supplies | a storage `MARKET_SNAPSHOT` arrives without `market sync gate timed out`; host logs one applied storage transaction with `qty=-10`, no `MARKET_TXN dropped` |
| AS2 | Host docks there and opens storage | exactly 10 supplies added |
| AS3 | Host takes 5; guest docks again, then takes the last 5; host docks again | guest first sees 5, host finally sees none; no duplicate transaction or echo |
| AS4 | Interrupt and resume the link within grace during a guest deposit/withdrawal; save/reload the pair and make a fresh action | every action affects host stock once; any replay is logged as a duplicate; next dock agrees; no replay of old frames into a new session |
| AS5 | Repeat AS1–AS3 at Yma's abandoned station and Mairaath's Abandoned Astropolis | snapshots and storage agree at both |
| AS6 | Copies of an old pair with known guest-only supplies and a refitted stored ship; recover while disconnected before the patched connection, as described above | recovered cargo/ship stays in the guest fleet; host baseline does not sum duplicate stock; redeposit arrives once with the refit intact; untouched backup retains the original locker |
| AS7 | On a fresh current host before docking, inspect the Corvus station's entity market and economy lookup | entity has `corvus_abandoned_station_market`, economy lookup is null; record both build identities and evidence; this confirms the code-inspection diagnosis in game |

After a game crash (#112). All CR checks below are **not run**. Use disposable save copies.

| # | Check | Pass looks like |
| --- | --- | --- |
| CR-A | Pair saves together, play two or more game days, force quit the host; restart it and load its newest co-op save | the guest joins the new lobby by itself; after Start both screens show the host-restart message (guest: `game restarted from its save from`, naming the save to load; host: `Before you unpause`) |
| CR-B | The guest follows the CR-A message: quit to the main menu and load the named save | it connects by itself; no save message; wallets and dates match |
| CR-C | Repeat CR-A, but the guest carries on | play continues; the guest's clock waits for the host's; nothing crashes |
| CR-D | Force quit and restart the host within the 60 s window | the guest never sees `The link is down and the session was released.`; its dialog reads `The host's game restarted, so the old co-op session is gone.` |
| CR-E | While each reconnect countdown is up, read its headline | host: `If their game crashed, they start it again and load their co-op save`; guest: `If the host's game crashed, keep this game running`; after a window expires, the dialog names each role's next step |
Co-op safety save (#115). All CR-S checks below are **not run**. Use disposable save copies.

| # | Check | Pass looks like |
| --- | --- | --- |
| CR-S0 | Read RC9's `starsector-core/data/config/settings.json` | `autosaveEnabledByDefault`, `autosaveDefaultIntervalMinutes`, `autosaveExtraIntervalMinutesIfNotChangedLocation`, `maxAutosaveSlots` still read true, 30, [2, 10], 3; if not, fix `starsector-runtime-limitations.md` and `player/LIMITATIONS.md` |
| CR-S1 | Session of 12 minutes or more, `coop.safetySaveMinutes` at 10, both unpaused and flying, no manual save | host log `Coop safety save performed` about 10 minutes in, guest log `Coop coordinated autosave performed` straight after; both save folders have a new autosave; reconnect from the two logs `Coop save pairing MATCHED` |
| CR-S2 | After CR-S1, play 3 more minutes, then force-quit the host's game | both load their newest autosave; the connect says MATCHED; at most about 3 minutes of play are gone on both |
| CR-S3 | `coop.safetySaveMinutes` 0, the host's game autosave set to 5 minutes, play 6 minutes | no `Coop safety save` line; when the game autosaves, an outbound `SAVE_CHECKPOINT` in the host log and `Coop coordinated autosave performed` on the guest (the timed autosave runs the save hooks). Record the answer either way |
| CR-S4 | Guest's game autosave set to 5 minutes, safety save at 10, play 25 minutes | record whether the guest wrote any autosave other than the coordinated ones (does a coordinated autosave restart the guest's own timer?) |
| CR-S5 | Due while the host is docked; then due while the guest is in a battle; then due with the game paused and idle | no save until the dock closes; none until the battle ends; none while paused with the date still; `coop.safetySaveMinutes` 0 never saves |
Guest crash restore (#114). **Not run.** Shared wallet on (the Archon default). Kill the guest's game
with the OS (not Quit) to stand in for a crash; let the host's reconnect window run out.

| # | Check | Pass looks like |
| --- | --- | --- |
| GR1 | Save both; the guest docks, buys a refitted ship and 50 supplies and sells 10 fuel; wait 40 s; kill the guest; relaunch it, load its newest save, rejoin; choose "Restore my fleet as the host last saw it" | host log `Coop guest restore decision=OFFER`; guest dialog lists the ship and cargo changes; after the choice the ship is there with its weapons and D-mods, supplies and fuel match what was bought and sold, both wallets equal; guest log `applied: ... failures=0`; host log `answered outcome=applied` |
| GR2 | Same crash, choose "Keep my save's fleet" (or ESC) | nothing changes in the guest fleet; host log `answered outcome=kept`; no second dialog in that session or after a link drop and resume |
| GR3 | Normal rejoin: both quit through the menu after a co-op save, relaunch, rejoin | no dialog; guest log `is not newer than the loaded save` or `plan: ... ` with nothing to restore; host log `answered outcome=not_newer` (or `nothing_to_restore`) |
| GR4 | GR1 with the shared wallet off | the guest's credits also return to what the host last saw |
| GR5 | During GR1, the host saves while the guest's dialog is open | host log `guest snapshot held back`; the host save's `coop.guestFleetSnapshot` still holds the pre-crash fleet |
Networking leftovers (#87): timeline target ramp and half-width dead zone, state streams held during
the partner's battle, wreck/slipstream sequence numbers, orbit log rate limit. Compiled and
unit-tested on their own classes only (no RC9 jars in that container); **not run in a game**.

| # | Check | Pass looks like |
| --- | --- | --- |
| N87-1 | Both games on one Mac, diagnostics on: the guest burns in a straight line for a minute, then the host's window goes to the background and back | the guest's icon on the host's map glides with no stop-and-go; burst traces (`tl.driftEma`) stay within about ±50 ms at 10 Hz (±25 ms at 20 Hz) once settled, not ±100 ms; no `tl.cursor` past `tl.latest` |
| N87-2 | The host fights an NPC battle for a minute while the guest sits on the campaign map | guest log `Coop holding the state streams while the partner is in a battle` at the start and `Coop resumed the state streams: the partner's battle is over` at the end; after the battle the host's `Coop interpolation delay ->` does not jump up, the guest's icon glides at once, and no `Coop state stream switching to TCP fallback` line appears on either side |
| N87-3 | Same with the roles swapped (the guest fights) | the host logs the same two lines; NPC fleets on the guest's map move again within a second of the battle ending |
| N87-4 | Guest with diagnostics on, ten minutes in one system | `Coop ORBIT_SNAPSHOT applied` lines appear about once a minute per system (plus one at once whenever `snapped` changes), each with `(+N unchanged)`, not four a second |
| N87-5 | Salvage a hyperspace wreck and ride a slipstream with both players present | the wreck goes from both maps once; slipstreams agree on both maps; no `Wreck exceeds TCP frame cap` or `Skipping stream above TCP frame cap` warning |
Prebuilt Mac release and the seed handover (#148, #138). Not run: compiled and unit-tested against
shims of the public API, the installer run on Linux against a fake game with node in place of
osascript. Use a Mac without git or Java, or a copy of the game, as `archon-coop/mac/release/README.md`
describes.

| # | Check | Pass looks like |
| --- | --- | --- |
| IN1 | `coop-mac.sh release` after `install` on william's Mac | `starsector-coop-mac-<build>-<time>.zip` on the Desktop; its `Checked:` line names the game's jar folder; `unzip -l` lists no `starfarer`, no other game jar and no `saves/` |
| IN2 | Download the zip in Safari, double-click it, double-click **Install Starsector Coop.command**; follow the README's Gatekeeper steps | Terminal opens with the installer's lines; the dialogs appear (this is the first run of `osascript -` with arguments and of the JXA file calls in `coop-install.js`) |
| IN3 | Same, the game being 0.98.5a-RC9, then again on a copy started once as another version (or with its log line edited) | `Game version: 0.98.5a-RC9`; the other copy stops with `this is Starsector ...` and nothing in it changed |
| IN4 | LazyLib and LunaLib not installed beforehand | both downloaded from GitHub, `installed <version>` for each; the launcher shows the four mods ticked plus every mod ticked before; the game reaches the main menu with no `kotlin/jvm/internal/Intrinsics` |
| IN5 | Host picks **Host**, starts Starsector, New Game | last option `Continue (host coop game on port 7777)`; log `Coop overriding new-game seed` with the seed the installer showed, and the `Misc.random` rebind line |
| IN6 | Guest picks **Join**, types the host's address, leaves the seed empty, New Game, connects | refused with the seed dialog reading `This game has taken the host's seed (MN-...)`; the host's dialog says the guest's game took its seed; the guest's `saves/common/coop_options.json.data` holds the host's `coop.newGameSeed`; log `Coop took the host's sector seed` |
| IN7 | Guest quits, starts Starsector again, New Game, connects; the host did not restart | the lobby opens, Ready / Start session, `GUEST · session active`, the same sector on both maps |
| IN8 | Copy `mods`, `mods/enabled_mods.json`, the launch file and `saves/common` before installing; then uninstall | all four match the copies again; no save changed; `coop-install-backup` is gone |
| IN9 | Run the installer a second time and switch Host to Join | the same log grows; uninstall still returns to the state before the first run |

Two combats in one encounter dialog (fork issue #22). **Not run.**

| # | Check | Pass looks like |
| --- | --- | --- |
| PB1 | Guest attacks two host fleets together, wipes one out, then picks Pursue and fights the other before leaving the dialog | after the dialog closes the guest log has two `Coop BATTLE_RESULT sent` lines with different battle ids; the host log has two `BATTLE_RESULT applied` lines and despawns the fleet wiped out in the first fight; it does not come back on the guest's map |

Guarded engine callbacks (#110). **Not run.** A co-op error in a listener, input listener, bare
`advance()` or plugin load/save hook now costs one rate-limited `Coop <step> failed ... skipped it,
the game carries on` warning (`coop.util.CoopGuard`) instead of the game. This check is a
regression check: with nothing broken, the guards must change nothing.

| # | Check | Pass looks like |
| --- | --- | --- |
| CG1 | In a normal session, buy and sell at a market, use pause and fast-forward as host and as guest, then save and load | nothing visibly changes and neither `starsector.log` gains a new `Coop ... failed` warning |

| # | Check | Pass looks like |
| --- | --- | --- |
| 1 | Full `gradlew clean test build` on a machine with the game | green, including the two new test classes |
| 1a | Two windows on one Mac: host opens its lobby, then click only in the guest window and press Continue there; do not touch the host window | the guest reaches the lobby within a few seconds; the host's roster shows the guest without being clicked; both logs have `Coop keeps this game running while its window is in the background` |
| 2 | Treasury: host and guest each buy and sell, then compare wallets | identical after each trade; one `running` log line per side |
| 3 | Treasury first merge, then save, quit and reload both | sum after the first session; no second merge after reload |
| 3a | Treasury: the guest reloads a save from before its first merge, then connects | host log `refused a second first-session merge`; within 15 s the guest's wallet equals the host's, not the host's plus the guest's old balance |
| 3c | Shared wallet causes (#85): the host buys a ship at a market | within a few seconds the guest's Coop Partner entry, "Shared wallet" section, shows `<host>  -<price>  Bought <hull> at <market>` (or `Trade at <market>`), and the host's shows the same line; with the price at or over the guest's `coop.wallet.feedThreshold`, the guest's feed has `Shared wallet: <host> -<price> credits (...)` |
| 3d | Shared wallet causes: the guest kills a host bounty target | both lists show one `<guest>  +<reward>  Bounty on <target>` line, under the guest's name on both; no feed line on the guest |
| 3e | Shared wallet causes: let a month end with a colony and officers | each list has one `Colony income` line and one `Salaries and upkeep` line for that date (named `Both` when both players' shares were summed), and the wallets still match |
| 3f | Shared wallet causes: one player on this build, the other on a build from before #85 | trades still mirror exactly; the newer side lists the older side's changes as `Wallet change` |
| 3b | Shared XP: one player reloads a save one battle behind, then connects | within 15 s `caught up by` in that player's log; both XP totals equal; at max level the total still only rises |
| 4 | Joint battle with `coop_ally` on | partner ships carry `coop.partnerShip`; the banner shows once |
| 5 | Flagship held in reserve by the allied admiral; the partner flies a ship that is not their largest | log line `Coop deployed the partner's flagship` names the partner's own flagship and it enters from the player edge; a mothballed flagship logs `left the partner's flagship ... in reserve` |
| 6 | Over Parsec, player 2 auto-pilots the flagship and Pilot Next Ship cycles only partner ships | as described; with the options off, the old cycle |
| 7 | Battle with no partner fleet, Cooperative Combat installed | nothing tagged, no banner, old behaviour |
| 8 | `coop.jointCommand` on, joint battle: order a partner ship from the tactical map | it obeys; log `Coop joint command: N partner ship(s)`; after the battle `restored the ally flag`; partner's losses still reconcile, no duplicated hull |
| 10 | Joint-command probe (`-Dcoop.joint.probe=read,order`, then `read,flipShip`): see `docs/JOINT_COMMAND.md` "Live checks" | its nine questions answered in `Coop joint probe` log lines; check 6 decides whether `coop.jointCommand` stays |
| 11 | Joint command on, partner over Parsec: Right Ctrl + Numpad 5, Numpad 0, Insert (on a Mac: Right Option + M, ;, N); then the fighting player Right Ctrl + Home (Right Option + 8 on a Mac) | wingmen escort, engage, next ship deploys, and the partner's ship does not also act; the partner's ships escort the fighter; log lines as in `docs/JOINT_COMMAND.md` "Then the hotkeys" |
| 12 | Partner's tactical map, once the `JOINT_*` messages are wired: offer, open, order, a paused minute, close | as in `docs/JOINT_COMMAND.md` "Then the partner's map"; no `no BATTLE_STATUS for` warning during the pause |
| 9 | Follow Partner on, partner flies off in-system | your fleet trails about 125 units behind at the partner's pace with no surging or stopping; when the partner stops, it slows and parks once beside them; click inside the ring works and following waits until you leave it |
| 9a | Partner's fleet with Follow Partner off, both games on one machine | the partner's icon glides; `Coop interpolation delay ->` lines widen at once and narrow only after 30 calm seconds, not every 5 s |
| 9b | Two Macs, Follow Partner on in the guest; the host jumps from a system to hyperspace through a jump point | the guest's feed says `Follow Partner: following your partner to Hyperspace through <jump point>.`; the guest's fleet flies to that jump point, jumps with the normal animation, pays its own fuel, and keeps following in hyperspace; guest log `Coop Follow Partner jumped after the partner via JUMP_POINT` (issue #141) |
| 9c | Same, the host jumps from hyperspace into a system | the guest's fleet flies to the jump point the host used, jumps, and keeps following inside the system |
| 9d | Same, with gates usable and both gates scanned on the guest's game, the host goes through a gate | the guest's fleet flies to the gate and transits to the same far gate, paying the gate's fuel; with gates locked on the guest's game, the feed says the gate cannot be used and the fleet waits |
| 9e | Same, the guest with less fuel than the jump costs, or the guest clicks on the map while flying to the jump point | no fuel: a `not enough fuel` line and the fleet waits; click: a `you took the helm` line and the fleet stays where the click sent it; the host's next jump is followed again |
| 9f | Both players with Follow Partner on; the host jumps away, then (after the guest has followed) the guest jumps away by themselves | the guest follows the host's jump; the host does not chase the guest's own jump, and no back-and-forth starts |
| 9g | Host and guest together, Follow Partner on in the guest; play 10 minutes with a battle, a market dialog and a partner jump | following never just stops: it resumes after each battle and dialog, and every time it waits there is a feed line saying why |
| 13 | New campaign, nothing changed on the options page; then the host turns Shared experience off in the Archon mode section | first every rule in the table reads on and `coop.joint.mode` reads `CO_ADMIRALS`; then only experience stops mirroring, every other rule stays shared; Archon mode off turns them all off and each row says "waits for Archon mode" |
| 14 | Shared story points: either player spends one, then both level up together | both pools drop by one, then rise by one (not two) |
| 15 | Free respec: Character screen, respec | `Coop free respec: gave back the story point` in the log, story points unchanged afterwards. If vanilla's respec does not lower skill levels in the same frame window, nothing is refunded: report it |
| 16 | Partner Exchange: give a refitted ship, then send 100 supplies | it arrives with the same weapons, hullmods, D-mods and hull damage; the giver's officer is unassigned, not gone; a ship with an AI core leaves the core in the giver's cargo |
| 16a | Partner officer XP: Fight Alongside, the partner's officered ship fights in your battle | after the dialog closes, `sent shares for N partner officer(s)` on your side and `gained ... XP in the partner's battle` on the partner's |
| 16b | Recovery offer: lose a ship in the partner's battle, leave the offer unanswered, load another save | no recovery dialog in the other save; log `dropped 1 unanswered ship(s) from the previous game` |
| 17 | Fight Alongside on, refit a ship, wait 10 s, then fight a joint battle | the partner's screen shows your fit on that ship, not the stock variant |
| 18 | One player edits a hull's OP in a mod CSV, then connects | refused at handshake with a `content hulls:` line |
| 19 | Nexerelin on both, `coop.nexerelinCompat` on: guest log after connect | `Coop guest Nexerelin pass removed N more script(s) and M listener registration(s)`; the suppression coverage (with `coop.debug.diagnostics`) shows `SectorManager`, `DiplomacyManager`, `Nex_PirateBaseManager` suppressed |
| 20 | Host's Nexerelin invades an NPC market (or `runcode` a `SectorManager.transferMarket`) | guest map shows the new owner within about 5 s; host log `Coop market owner`; save both, quit, reconnect: accepted |
| 21 | Guest invades a market for the player | host gets the market and the `MarketTransferIntel`; guest's size matches the host's; no `refused guest market owner` warning |
| 22 | Nexerelin colony expedition lands on the host | host log `Coop new NPC market`; the colony exists on the guest with the same name, owner and size; reconnect accepted |
| 23 | Guest engages an NPC with another NPC fleet close by | guest log `Coop put mirror ... back out of the local battle`; the battle has one enemy fleet |
| 24 | Nexerelin on, `coop.nexerelinCompat` or `coop.archonMode` off | host feed line and log warning once per session; nothing else changes |
| 25 | Either player changes the shared doctrine on the Coop Options page, then a joint battle | both pages agree; a ship under the hull line retreats by itself; as in `docs/JOINT_COMMAND.md` "Then the shared doctrine" |
| 26 | `coop.guestQuests` on: the guest takes a contact mission that spawns a target fleet (or a MagicLib bounty) | guest log `Coop guest quest fleet kept: ... mission-important`; the fleet stays on the guest's map |
| 27 | Same, on the host | host log `Coop guest quest fleets on the host: 1 [guest:...]`; the fleet is on the host's map near where the guest sees it, tooltip "the partner's quest"; clicking it starts no battle |
| 28 | Guest fights and kills that fleet, host with Fight Alongside on | an ordinary battle on the guest; the quest completes and pays the guest; the host's mirror goes within about a second (log count drops to 0) |
| 29 | Save and reload the guest with the quest fleet alive | the fleet is still there after the load, with no second `kept` line; the host shows it again within a second of the reconnect |
| 30 | `coop.guestQuests` off | the quest fleet is gone on the guest within a second of spawning, as before |
| 31 | `coop.guestFactionActions` and `coop.nexerelinCompat` on: a Nexerelin agent on the guest lowers relations between two NPC factions | guest log `Coop GUEST_REP_DELTA faction pair=a\|b delta=...`; host log `Coop applied the guest's faction relation move`; both games show the same relation in the intel faction screen |
| 32 | Host's Nexerelin diplomacy changes the same pair a moment later | the guest takes the host's value; no `GUEST_REP_DELTA faction pair` line follows it (no echo) |
| 33 | `coop.guestFactionActions` on, Nexerelin on, `coop.nexerelinCompat` off | no `faction pair` lines from the guest |
| 34 | Join any battle: the guest fights an NPC with the host's fleet far away, Cooperative Combat on both | the host gets "join this battle" listing the guest's deployed ships except the guest's own ship and flagship, then its reserves; host log `Coop join: offering battle`; both clocks stopped |
| 35 | The host picks a ship on the field and plays over Parsec with player 2's keys | the guest's screen says "<host> now flies <ship>"; the host's prompt says "You fly <ship>"; guest log `Coop join: Cooperative Combat answered request 1: OK`, fork log `Player 2 now flies` |
| 36 | The host picks a reserve | it enters from the player edge and player 2 has it; guest log `Coop join: deployed ... strength now X/Y` with X up by its deployment points; a reserve over the limit is greyed out with the reason |
| 37 | Same pick while the guest has combat paused | the hand-over happens during the pause |
| 38 | The joiner's ship is destroyed | the list comes back with "<ship> was lost" |
| 39 | Not this battle; the battle ends; then a second battle | no prompt for the rest of the first, one for the second; both clocks run again after the first |
| 40 | The fighting machine without Cooperative Combat, or with the old fork | no prompt; the joiner's log `Coop join: no join prompt for battle ...` says why |
| 41 | Joint battle (the joiner's fleet there) with joint command on | their own ships head the list; after Close, the tactical map dialog comes up |
| 42 | Hover over Partner Exchange in the lobby, then once the session is live | `Unavailable: the session has not started...` in red, then `Ready: <partner> is connected.` in green |
| 43 | Start a session on both sides and wait 5 s on the campaign map | each feed shows `Co-op is live with <partner>`, the `coop_` abilities by name, and where the rules are; log `Coop session tips shown` once per load, not again after a reconnect |
| 44 | `coop.guestQuests` on, the host has a person bounty | within about 2 s host log `Coop sent BOUNTY_SET bounties=1`; the guest's intel screen shows "Personal Bounty - <name>" with the host's reward, days left and hideout |
| 45 | Battle view, partner flying their ship from their own game: click another app for 5 s, then come back and press a key; once in a test run (bridges on, both games on one computer), once in a normal game, and once with the bridge on but the partner on another computer | test run: about 3 s after the click the ship fights on its own (fork log `(test run) ... the AI flies <ship> until they are back`), the key press hands it back (`is back`). Normal game: the ship just waits, no such log line. Bridge on with a partner on another computer: the ship just waits, and the host log says `the partner is on another computer, so the AI never flies their ship` |
| 45 | The guest flies to that target, the host elsewhere | the target is hostile on the guest's map and the guest can engage it |
| 46 | The guest kills the target, shared treasury on | host log `Coop bounty paid for the partner's kill`; both wallets rise by the reward once; both intel screens read "Bounty Completed"; the host's reputation moves as it does solo |
| 47 | Same with `coop.sharedTreasury` off | the guest's credits rise by the reward and the host's do not; guest feed `Bounty payout: N credits.`; host feed `Your partner collected the bounty on ...` |
| 48 | The guest destroys only the escort of a target fleet with two ships of the flagship's hull | no payout; the bounty stays active; the host's fleet keeps the flagship with the person aboard |
| 49 | The host kills a bounty itself | paid once, by vanilla; no `partner's kill` line; the guest's entry turns completed |
| 50 | `coop.guestQuests` turned off mid-session | the guest's bounty entries go within about 3 s; no further `BOUNTY_SET` lines |
| 51 | Save and reload the guest while it shows an entry | loads cleanly; the entry is back after the host's next set; in a solo load it ends itself after 10 days |
| 52 | Host in one system, guest in another; the guest presses Teleport to Partner | a jump animation; the guest arrives beside the host's fleet (behind it if it was moving), the host sees "Your partner is jumping to you"; guest log `Coop teleport: guest fleet to <system>`; the button recharges for a day |
| 53 | Both in hyperspace far apart; the host presses it | the host's fleet appears beside the guest's at once and stays put; the guest sees the host's fleet arrive within a second |
| 54 | One player in a market dialog, or in a battle; the other presses it | refused with "Your partner is in a dialog or menu" or "is in a battle"; nothing moves; the button is ready again at once |
| 55 | Guest presses it while the host is mid-jump through a jump point | refused with "in the middle of a jump"; pressed again after the host arrives, it works |
| 56 | Session on a clean link (same machine or LAN), wait a minute on the campaign map | after 30 s each feed shows `Co-op: state stream 20 Hz - clean 30 s` and the status line ends in `20 Hz`; within about a minute `Coop interpolation delay ->` lands near 110 ms; the partner's icon still glides, no stutter |
| 57 | Same session, a sector with a few hundred NPC fleets (late game or Nexerelin) | no hitch every 6 to 10 s on the guest; the host's log has no `Coop TCP outbound NPC_FLEET_SET frame is` warning; NPC fleets on both maps agree |
| 58 | Joint command on, partner opens the tactical map during a fight with ships moving | ships glide on the partner's map; pausing combat stops them dead; a ship that warps or phases far jumps at once rather than sliding |
| 59 | Battle view: the partner picks their flagship on the join prompt, then Fly it from here (battle view) | within a second the battle shows with real sprites, centred on their ship; the top line reads `Flying: <ship>` and about `20/s, 100 ms behind` (full list: `archon-coop/features/battle-view/README.md`) |
| 60 | Same view: W, A, S, D, the mouse and both buttons | the ship moves within about 0.2 s; turrets follow the mouse and fire at it; the fighter's screen shows the cyan aim ring; Esc returns to the prompt and the ship stops what it was doing |
| 61 | Battle view with no partner fleet in the battle (Fight Alongside off, pick one of the fighter's ships) | the same picture and control; the fighter's log says `idle: no partner fleet here` and then `Coop battle view open on the partner's side` |
| 62 | Both games on one Mac, diagnostics on; the guest burns in a straight line while the host watches with the guest's window in the background | the guest's icon on the host's map moves at an even speed with no stop-and-go and no hop; if the two games run at different paces the host's log shows `Coop partner stream rate -> <rate>` and the icon still glides |
| 63 | Same, with Follow Partner on in the host | the host's fleet trails the guest smoothly; if the icon looks jerky only with Follow on, it is the follow steering, not the network (send the burst traces) |
| 64 | Battle view, the partner holds W to fly straight | the ship and the background move at an even speed with no surge or hitch at the frame rate; the top line still reads about `20/s` and a little over 100 ms behind |
| 65 | Over the internet (Tailscale, Mac host, Windows guest), the partner flies in the battle view holding W for 30 s | thrust never cuts out for a moment; the fighter's log shows no `let go (no input for 600 ms)` while W is held |
| 66 | Same session, battle view on a Wi-Fi link | the top line's delay may read above 125 ms (it now grows with measured jitter, up to 400); ships glide with no stop-and-jump |

Unverified until checks 26 to 33 run: that vanilla, MagicLib and the common faction mods mark
their quest targets `$missionImportant` or listen to them from an intel at the moment the fleet joins
its location (the sweep runs every 250 ms, so a mark set later than that is too late); that a guest
quest fleet's AI leaves the host's player mirror and the host's NPC mirrors alone on the guest; that
`CoopFleetMirror` builds a correct fleet on the host from a guest snapshot. Checked against the
Nexerelin source (0.12.3): the agents' `RaiseRelations` / `LowerRelations` go through
`DiplomacyManager.adjustRelations`, which calls `FactionAPI.adjustRelationship` and reads the manager
from sector persistent data, so it still works on the guest after the manager's script is removed.
Its commissioner side effect on the player's own standing is a raw `adjustRelationship` that fires no
reputation listener, so that part is lost: the host's 30 s standings snapshot puts the old value back.

Unverified until checks 44 to 51 run: that `reportBattleOccurred` pays with the synthetic battle and
nothing else it reads differs from a real one; that removing the flagship from the host's copy of the target
does not hand the person to another ship through some path other than the one `payPartnerKill`
checks; that the guest's pirate styling holds between host snapshots (the mirror re-factions only
when the host's value changes, and the style tick puts it back within a second). Checked: the tree compiles
against the 0.98.5a-RC9 game jars, `CoopPartnerKillBattle` included, and the bounty tests pass
against them, including the mapping of every RC9 `BountyResultType` to a stage.

Shared missions (2026-11-28): `coop.sharedMissions`, one rule under Archon mode, on by default.
Compiled and unit-tested against the RC9 game jars (61 tests in `coop.missions`, every rule with a
mutation twin); not yet run in a game. The test runner's shared step checks M1's system bounty both
ways (`missions`, `missionseed`).

| # | Check | Pass looks like |
| --- | --- | --- |
| M1 | The host takes a contact mission (a delivery) | within about 3 s the guest's intel screen shows it under Missions with the host's title, bullets, days left and reward, marked `Your partner's mission`; host log `Coop sent MISSION_SET missions=N` |
| M2 | The guest takes a contact mission | the same on the host, marked as the partner's |
| M3 | The host finishes the M1 delivery | the guest's entry reads `Completed by your partner` with one notice, then fades; the reward lands once (both wallets with the shared treasury) |
| M4 | A system bounty in a system with pirates; the guest kills two pirate ships there, the host elsewhere | host log `Coop credited the partner's battle to the host's missions ... paid=<bounty>`; with the shared treasury both wallets rise once; with it off the guest's do and the host's do not, guest feed `Mission payout for your battle` |
| M5 | The host holds a commission; the guest kills ships of the commission's enemy | the host's commission pays per ship as for its own kills; the guest sees the commission entry read-only |
| M6 | The host takes a contact bounty (a pirate or deserter); the guest kills the target | the bounty reads completed on both, it pays once, and it does not read failed |
| M7 | A contact bounty on a station, or a pirate base; the guest destroys the station | the bounty pays once on the host (`despawned=1` in the credit line) |
| M8 | The host's mission target in the guest's system, of a faction the guest is not hostile to | the guest's map shows it hostile; attacking costs the same standing the host's attack would |
| M9 | The host is on a Galatia Academy or Askonia step whose fleet has a defeat trigger; the guest tries to engage it | refused, with the feed line about the partner's story; the host engages it and the guest joins with Fight Alongside; the scene plays on the host |
| M10 | Both take the same job from the same contact, one after the other | the second gets the handed-back feed line, its copy turns over, the first keeps theirs; neither loses standing |
| M10b | M10 with a contact both players developed on their own games (not through the shared contact) (#56) | the same hand-back line on the second; the host log has `Coop handed back a duplicate contract` with two different giver ids on the two games |
| M11 | Nexerelin or MagicLib on both: the host takes one of their bounties; the guest kills the target | it pays once on the host, or (a failure to report) the host log shows the credit line with `paid=0` |
| M12 | Shared missions turned off mid-session, then a save and reload of the guest | the partner's entries go within about 3 s; the reload loads cleanly with none left |

Unverified until checks M1 to M12 run: that every vanilla family draws its list line and description
through the recorder the way it draws for the intel screen; that `SystemBountyIntel`,
`PirateSystemBounty`, `FactionCommissionIntel` and the contact bounties accept `CoopPartnerBattle` and
read nothing from it that differs from a real battle; that despawning a destroyed base station before
the reconcile pays its bounty and leaves nothing for the reconcile to trip on; that the guest can engage
a station mirror at all. Checked: the tree compiles against the RC9 jars, and the RC9 source of each
payout path above is what the design follows (`SystemBountyIntel.reportBattleOccurred`,
`PirateBaseIntel.reportFleetDespawnedToListener`, `BaseCustomBounty`'s battle and despawn hooks).

Shared intel (#140): `coop.sharedIntel`, one rule under Archon mode, on by default. Every intel entry
that is not a job and that no other co-op path shares (reports, raids and expeditions on other
factions, discoveries, survey data, deals, production reports, Nexerelin's entries) rides
`MISSION_SET`'s optional `intel` field and shows on the partner's screen as a read-only copy in the
owner's words, on the owner's tabs. Opt-outs and the once-each rule: `CoopIntelShareRules`. Missions,
bounties and story steps never take this path. Unit-tested against the public 0.98a API with shims
only; not yet compiled against the RC9 jars or run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| IN1 | The host discovers a derelict or a hypershunt (or gets a survey data entry) | within about 5 s the guest's intel screen shows it on the same tab, in the host's words, marked `From your partner's intel`, with a notice; host log `Coop sent MISSION_SET missions=N intel=M`; guest log `Coop reconciled the partner's intel added=1` |
| IN2 | The guest gets a report the host does not have (a production report, a distress call) | the same on the host |
| IN3 | An entry both games hold (Nexerelin's victory scoreboard, a hypershunt both found) | each intel screen lists it once; the `missions` verb shows `intelAlreadyHere` of at least 1 on each side |
| IN4 | A pirate raid on another faction's market on the host; a punitive expedition at a player colony | the raid shows on the guest as a copy; the expedition shows on the guest once, as the expedition warning only |
| IN5 | A host job and a host report at once | the job shows as `Your partner's mission` and not also as intel; the report pays nothing on the guest and its reward (if any) lands once |
| IN6 | Connect to a long campaign with many entries | no burst of notices on connect (only entries the owner saw within the last day notify); no frame hitch (at most 12 entries drawn per 2 s poll) |
| IN7 | Nexerelin on both: a diplomacy event and an invasion on the host | they show on the guest; the guest's own copies (if any) are not sent to the host |
| IN8 | Shared intel turned off mid-session, then session end | the partner's intel copies go within about 3 s; after the session ends none are left on either game |

Unverified until checks 19 to 24 run: that `ListenerManagerAPI.removeListenerOfClass` removes a
listener registered as that exact class; that the guest's `NexFleetInteractionDialogPluginImpl` is the
dialog plugin that pulls mirrors in (it is `ExerelinCampaignPlugin`'s pick at `MOD_GENERAL`); that
Nexerelin's classes resolve through `SettingsAPI.getScriptClassLoader()`. Checked against the
Nexerelin source (0.12.3, 5d9e073): the `transferMarket` signature and its side effects,
`ColonyExpeditionIntel.createColonyStatic` reusing the planet's own market id, and every class name in
`CoopNexGuestScripts.REMOVED`. Rechecked for 0.98.5a-RC9: Nexerelin 0.12.3 is the release for
0.98.5a (it declares RC8). From 0.12.2d to 0.12.3 the eleven classes, `transferMarket` and the dialog's
pull-in rule are unchanged; the only new script, `DummyFactionHostilityManager`, is never added to the
sector. The whole tree compiles against the 0.98.5a-RC8 API source; of the calls this package makes,
only `CoreImmigrationPluginImpl.getWeightForMarketSizeStatic` changed (a Survival-mode multiplier, and
co-op refuses Survival campaigns).

Partner helpers (2026-11-28): the partner line under the link HUD, the off-screen arrow, the Coop
Partner intel entry and the arrival notices. Each has a switch under Your preferences on the Coop
Options page, all on by default. Compiled and unit-tested against the RC9 game jars; not yet run in a
game. The open question is the arrow's world-to-screen mapping (`CoopPartnerArrow.worldToUi` maps the
campaign viewport's visible rectangle onto the UI's screen size), which check 68 settles.

| # | Check | Pass looks like |
| --- | --- | --- |
| 67 | Partner line: both in one system, a few thousand su apart, then Teleport to Partner, then one jumps to hyperspace | under the link line, `Partner <name> · <system>, 3.1k su NE · N ships`; after the teleport it reads `beside you` (within 600 su) with no arrow; after the jump it reads `hyperspace, 0.4 ly ...`; the numbers change smoothly, no flicker |
| 68 | Off-screen arrow: same system, partner far off screen; then partner in another system | a blue chevron on the screen edge pointing at them, labelled `<name> 6.2k su`; in another system it points the hyperspace way, labelled `<name> · <system> 8.1 ly`; it hides while a market, the map or the fleet screen is open, and when the partner is beside you |
| 69 | Partner starts a battle, then opens a market | the partner line turns orange and reads `fighting <enemy> (5/6 vs 3/8)`, the arrow turns orange; at the market the line reads `at <market>` |
| 70 | Intel (E), Coop, **Coop Partner** | the entry reads `Partner: <name>`; selecting it shows the map at their fleet with an arrow from yours, the Where / Doing / Fleet lines and a dated Recent list (jumps, battles, visits) |
| 71 | Partner jumps into your system, then out; then switch each of the four Partner rows off on Coop Options | feed lines `Coop: <name> arrived in <system>.` and `... left <system>.`; each switch removes its helper within half a second and nothing else changes |
| PA4 | Partner docks at a market, opens Trade, goes back to the dock, opens the comm directory and talks to an officer for hire, then leaves and opens colony management from the command screen (fork #60) | the partner line reads `at <market>`, then `shopping at <market>`, `at <market>`, `hiring at <market>`, then `managing colonies`; the Coop Partner entry's Doing line says the same in full sentences; the Recent list gets one `Visited <market>` for the whole dock and none for colony management |
| PA1 | Partner fights an NPC fleet and wins, then fights another and retreats (fork #5) | the Coop Partner entry's Recent list reads `Won the battle with <enemy>`, then `Disengaged from <enemy>` (or `Lost the battle with <enemy>`), matching the feed banners `Coop: <name> won the battle ...`; no plain `Battle over` while the link stays up |
| PA2 | Partner docks at one market, undocks, and docks there again twice more (fork #24) | the Coop Partner entry's Recent list shows one `Visited <market> (x3)` line dated at the last visit, and the older lines (jumps, battles) are still there |
| PA3 | Partner jumps into your system, back out to hyperspace, and in again, all within a minute; then waits two minutes and leaves (fork #59) | the feed shows `Coop: <name> arrived in <system>.` and `... left <system>.` once each, not a second time for the bounce; the Coop Partner Recent list still has every move; after the two minutes the leave line shows again |

The partner's fleet on your map (fork issues #8 and later): what the partner's own game shows on
their fleet, shown on their mirror too. Compiled and unit-tested against the RC9 game jars; **not
run** in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| PT1 | Same system, partner's fleet on screen: the partner turns on Sustained Burn, later Go Dark, then Emergency Burn (fork #8) | on your screen a `Sustained burn` / `Go dark` / `Emergency burn` label rises over their fleet as each switches on, with the ability's sound; their engine flares stretch while burning (orange trails for Emergency Burn) and dim with no trails while dark; each fades within about a second when switched off |
| PT2 | Same, with the partner off screen or in another system | no label and no sound; when they come into view still burning, their engines already show it |
| PT3 | The partner turns on Follow Partner, then Go Dark, then Sustained Burn; then they open a market (fork #72) | a `Following you` label rises over their fleet; your partner line reads `Partner <name> · <where> · following you · N ships`, then `following you, running dark`, then `following you, sustained burn, running dark`; Coop Partner's Doing line reads `Following you, on sustained burn and running dark.`; at the market the line reads `at <market>` instead; each part goes when switched off |

A shared dock that turns hostile (#80): the host asks again every frame whether each station a
player is at is still shareable; when one turns hostile (a raid, an attack on the station), every
player there but the one who started it is undocked with `<partner> started a fight at <market>; you
were undocked.` The starter is the author of the last player-reputation change for the station's
faction, so both players are treated alike; with nobody to name, the second player to dock is
undocked with `<market> is no longer open to both of you; you were undocked.` One player alone keeps
the dialog, as in vanilla. Built without the RC9 jars: type-checked against the public 0.98a API
source, `CoopStationRecheckTest` and `CoopNetPumpTest` ran outside JUnit; not yet run in a game. Open
question S1 settles: that the reputation hit lands before the fight starts (engage), not after it.

| # | Check | Pass looks like |
| --- | --- | --- |
| S1 | Both docked at an NPC market (transponder on); the host engages the station's defences (or raids), accepting the hostility warning | the guest's dialog closes before the battle with `<host> started a fight at <market>; you were undocked.`; the host's dialog and fight go on; host log `is no longer shareable; undocking player <guest> (station_unshareable:fight)` |
| S2 | Same with the roles swapped: the guest starts the fight | the host's dialog closes with `<guest> started a fight at <market>; ...`; the guest's goes on; host log `undocking the host (station_unshareable:fight)` |
| S3 | Same as S1 with the guest in the station's Trade screen | the whole guest dialog closes, not only the shop; the guest cannot trade during the fight |

Shared docks and free screens (2026-11-28): the waiting player's own screens, Join partner at
station and the one-at-a-time shop. Compiled and unit-tested against the RC9 game jars; not yet run
in a game. Open questions the checks settle: that the instant cross-location join leaves the fleet
able to fly with no stray mirror (73), that `showInteractionDialog` docks right after the move (72,
73), and that `closeCoreUI` returns a hotkey-opened shop to the dialog (77).

| # | Check | Pass looks like |
| --- | --- | --- |
| 72 | Host docked at a market; the guest, in the same system, presses Teleport to Partner | host feed `Your partner is joining you at the station.`; the guest lands beside the station and its dialog opens on its own; both read the dialog at once; guest log `Coop teleport: guest fleet joins its partner at <key>` then `docked at <key> beside the partner` |
| 73 | Same with the guest in another system, then the host joining a docked guest | the joiner's map switches system at once with no jump animation; after both leave the dock, the joiner's fleet flies when clicked and neither map shows a second copy of it |
| 74 | Both docked; the host opens Trade, then the guest presses its Trade option | the guest's trade options are greyed with `<host> is using the shop here...`; when the host leaves Trade the guest reads `<host> has left the shop. It is yours now.` and the stock no longer has what the host bought |
| 75 | Same the other way round: the guest trades, the host waits | the host's options grey and come back when the guest steps away; neither wallet nor stock moves twice |
| 76 | Both docked; both open Trade on the same frame (count down together) | one gets the shop; the other is sent back to the dock dialog, not out of it, with `... is using the shop at <name>` |
| 77 | Both docked, one in Trade; the other presses the refit or fleet hotkey | that screen closes back to the dock dialog with the same line; a second hotkey press goes to the intel tab instead |
| 77b | Fork #78: block the host's link for about 6 s while the guest docks at a shared station (wait for `market sync gate timed out`), restore it, then the host opens Trade, buys something and leaves the shop | the guest's Trade, ships and refit options stay greyed with `Syncing market inventory...` until the new snapshot arrives, and the guest then sees the host's purchase gone from the shelves |
| 78 | One player docked; the other, not docked, opens the map, cargo, fleet, refit and character screens, then clicks the campaign map | each screen opens and works; the click does not move the fleet; feed `<name> is docked at <market>. Time is paused, but your own screens still work, and Teleport to Partner docks you there too.` |
| 79 | One player in colony management, or at a hidden pirate base; the other presses Teleport to Partner | refused with `Your partner is in a dialog or menu`; nothing moves; the button is ready at once |
| 80 | `Two players at one station` off on Coop Options; one docks, the other presses Teleport to Partner | refused as before; the waiting player's screens still open |

Comm-directory hire desk (#86): the hire options wait for the `coop:comm:<station>` claim. Built
without the RC9 jars: the pump and replicator changes were type-checked against the public 0.98a API
source only, `CoopCommDirectoryHireTest` ran outside JUnit, and the full suite has not run against
the RC9 jars; not yet run in a game. Open question the checks settle: that vanilla's comm directory sets the
dialog target's active person while talking to someone (CD1, CD2).

| # | Check | Pass looks like |
| --- | --- | --- |
| CD1 | Both players docked at a market with an administrator for hire, both open the comm directory, both press Hire on the same frame | one hire, one salary at month's end, one person on both rosters, the other player gets a clear line explaining why (`<partner> is using the comm directory here...` and then `<name> is no longer for hire: <partner> hired them first.`) |
| CD2 | Both docked; the host talks to an officer for hire and stops at the terms; the guest opens the same officer | the guest's `Offer to hire` / `Sounds good.` are greyed with `<host> is using the comm directory here...`; when the host ends the conversation without hiring, the guest reads `<host> has left the comm directory. Hiring is open to you now.` and can hire them |
| CD3 | Both docked; the guest hires an officer and ends the conversation; the host then opens the comm directory | the officer is no longer listed on the host's game; host log `Coop applied MARKET_TXN ... OFFICER:<id>` before the guest's desk release; only the guest's fleet has the officer and only the guest's wallet paid the bonus |
| CD4 | Fork #9: stop the host's game (or block its link) just before the guest docks at a shared station with an officer for hire; wait past `market sync gate timed out`, then the guest opens that officer | `Offer to hire` / `Sounds good.` are live for the guest once the trade options open; not greyed for the rest of the dock |
Shared faction (2026-11-28): checks F1 to F10. Unverified until they run: that the refit and custom
production screens show a partner's change while they are open (they may need reopening); that the
engine's `VariantResolver(HullVariantSpec)` keeps the spec it is given, so the guest reads the host's
design text back (if not, the designs still work but the digests differ); that vanilla's hire and
assign screens do nothing beyond `CharacterDataAPI.addAdmin` and `Market.setAdmin`; that nothing else
reads the guest's gathering point in the month-end step it is cleared for; that an AI core
administrator rebuilt with `createPerson(core, "player", 0)` gives the same bonuses. Checked in the
RC9 bytecode: `SectorAPI.getAutofitVariants()` returns `CampaignEngine.savedVariantData`, whose
`visible` map holds four slots per base hull and seeds a new hull from `getStockGoalVariants`;
`FactionProduction.removeItem` keeps an item with build progress for 30 days and `addItem` restores
it; the month's last economy step (`doEndOfStepStuff`) runs right before `doEndOfMonthStuff`, which
calls `CoreScript` and then the economy listeners; `Market.getAdmin` creates a default person when
none is set; `Faction.addKnownShip` marks a priority when auto-enable is on.

| # | Check | Pass looks like |
| --- | --- | --- |
| F1 | Host learns a blueprint (a blueprint package from cargo, or the bridge's `blueprint` verb) | within a few seconds the guest's Doctrine and Blueprints screen lists it; no `did not apply` warning in either log |
| F2 | Guest marks a ship as a priority and turns weapon auto-enable off on that screen | the host's screen shows both after reopening it |
| F3 | Host saves a design on the refit screen; the guest opens the refit screen on a ship of that hull | the design is in the guest's list with the same name and fit; refitting a guest ship from it gives that fit |
| F4 | Guest removes that design | gone from the host's list; the host's recently-removed list does not change |
| F5 | Guest places a custom production order, the host adds a line to it; let the month end | both screens show one book; only the host's game produces: one delivery into the gathering point's storage, one charge in the shared wallet; guest log `the host produces this month's orders` |
| F6 | Guest hires an administrator at a comm board; the host assigns them to a colony | the host's roster has them; the colony shows them on both games; at the month's end the shared wallet pays that salary once |
| F7 | Host lets that administrator go; then save, quit and reload both | gone from the guest's roster, their colony falls back to the player on both, and they stay gone after the reload |
| F8 | Guest installs an Alpha Core as a colony's administrator | the host's colony shows an AI core administrator with the same bonuses |
| F9 | A queued construction the engine drops (a queued upgrade whose base industry was removed, or a colony that shrank below its industry limit) | both logs `Coop construction refunds: ... aborted by the engine`; the shared wallet rises by the refund once |
| F10 | Turn each of the four rules off in turn on Coop Options; repeat F1, F3 and F5 | that rule's change stays on its own game; with production off each game produces its own orders again |

Listen in (2026-11-29): watching the partner's conversation live, with suggestions. Compiled and
unit-tested against the RC9 game jars; not yet run in a game. The checks are tagged LI so they do
not collide with other open branches' numbers.

| # | Check | Pass looks like |
| --- | --- | --- |
| LI1 | Session live; the host opens a market dialog while the guest is on the campaign map | guest feed `<host> is talking to <person> at <market>. Press L to listen in.` once, not again while that dialog lasts; the guest's log has `Coop listen-in key is L (code 38)` |
| LI2 | The guest presses L | a dialog opens on the guest with the blue `Listening in: ...` line, the host's paragraphs in their colours, the host's portrait or the planet, the host's options (disabled ones greyed) and Stop listening; the host sees the notice `<guest> is listening in.` |
| LI3 | The host reads on, then picks an option | new paragraphs appear in the copy within about 0.2 s, appended with no flicker; the picked option flashes in the copy, then the copy moves to the new options |
| LI4 | The guest clicks an option in the copy | the guest sees `You suggested: <option>. Only <host> can choose.`; the host's matching button flashes with the notice `<guest> suggests: <option>`; nothing is picked for the host |
| LI5 | The guest presses Stop listening (or Escape) | the copy closes at once; the host sees `<guest> stopped listening.`; L opens it again |
| LI6 | The host leaves the dialog while the guest listens | the copy shows `<host>'s conversation has ended.` with Close and goes by itself after about 2.5 s |
| LI7 | The host opens Trade from the dialog, then comes back | the copy's options grey with `<host> is trading.` and a HUD line says the conversation goes on when they are back; on return the options light again |
| LI8 | Bar visit, a contact's mission talk and a fleet encounter, each listened to | the copy follows each one; a pick in the fleet encounter flashes too, or (a dialog that does not echo picks) the copy just moves on |
| LI9 | The host starts a battle from the encounter while the guest listens | the guest's copy closes with `<host> went into battle.` |
| LI10 | Cut the link (quit the host's network) while the guest listens | the copy closes with `Lost the link to <host>.`; after the reconnect a new conversation gets a fresh feed line |
| LI11 | With no partner conversation, the guest presses L on the map and in its own cargo screen | the press goes on to the game both times (nothing opens, no line); with a partner conversation going and the guest's cargo screen open, L still goes to the game, and nothing opens |
| LI12 | The host switches `Listen in on partner conversations` off (or Archon mode off) mid-copy; then on again | the copy closes with `Listen in was switched off.`; while off, no feed line and L does nothing; on again, the next dialog gets its feed line |
| LI13 | The same both ways: the guest talks, the host listens | every line above reads the same with the names swapped |
| LI14 | `./archon-coop/mac/coop-mac.sh drive` with the bridge on (`verbs=test,campaign`) | the trade step passes its Listen in part: the host's copy of the guest's market dialog has the same text and options, the suggestion reaches the guest, and Stop listening closes the copy |

Partner cargo and ships view (2026-11-29, `coop.partnerInventory`). Compiled and unit-tested
against the RC9 game jars; not yet run in a game. Tagged INV so the numbers do not collide.

| # | Check | Pass looks like |
| --- | --- | --- |
| INV1 | Session live, Archon mode on; the guest opens Intel, Coop, Partner: `<host>` | below Fleet: a Cargo heading with `Fuel <n> of <max>, supplies <n>, crew <n>, marines <n> (<n> of <max> berths), cargo <n> of <max> used. Updated just now.` matching the host's own cargo screen, the host's cargo icons, then a Ships heading with the host's ship icons |
| INV2 | The host buys 100 supplies; the guest reopens the intel entry within about 10 s | supplies 100 higher, `Updated` a few seconds ago; the guest's bridge `archon` shows `inventory.partner.supplies` up by 100 |
| INV3 | The guest uses Partner Exchange, `View <host>'s ships` | the dialog shows `Your fleet` and `<Host>'s fleet` side by side; hovering a host ship shows its real weapons and hullmods (refit one on the host first, with the guest's Fight Alongside off), its officer and CR |
| INV4 | The guest uses `View <host>'s cargo` | the game's cargo screen titled `<Host>'s cargo: pick what to ask for` with the host's items and the copy note beside it; no logistics strip; `Ask for these` and Back both return to the exchange options; Back with items picked asks for nothing, and the host's cargo is unchanged either way (asking is INV9) |
| INV5 | The same both ways: the host looks at the guest's intel entry, ships and cargo | every line above reads the same with the names swapped |
| INV6 | Fly through hyperspace for a minute on both | the partner's fuel keeps falling on the other's intel entry; the logs show no `CARGO_VIEW` at INFO (it is DEBUG) |
| INV7 | The host switches `See your partner's cargo and ships` off on Coop Options | within a few seconds the intel Cargo and Ships sections and the two Exchange options are gone on both games; on again, they return within about 5 s |
| INV8 | Cut the link and let it resume | the cargo view comes back within about 5 s of the resume, without waiting for the half-minute resend |

Item requests, storage and spare officers (#84). Compiled against the public 0.98a API source with
shims and the pure classes unit-tested; not compiled against the RC9 jars and not run in a game. These
replace INV4's pick wording: the cargo screen is now titled `<Host>'s cargo: pick what to ask for`.

| # | Check | Pass looks like |
| --- | --- | --- |
| INV9 | The guest opens `View <host>'s cargo`, picks 50 supplies and presses `Ask for these` | the guest's text panel says `Asked <host> for 50 Supplies. ...`; within about 5 s the host's feed shows `<Guest> asks you for 50 Supplies. Open Partner Exchange to send it or say no.`; the host's cargo is unchanged so far |
| INV10 | The host opens Partner Exchange, `Requests from <guest> (1)`, `Send 50 Supplies` | 50 supplies leave the host's hold and arrive once in the guest's (the guest's feed `<Host> sent you 50 Supplies.`); both cargo views update within about 5 s; the option list no longer offers the request; host log `Coop partner request <id> send qty=50.0 sent=true` exactly once |
| INV11 | Repeat INV9, then the host chooses `Say no to 50 Supplies` | nothing moves; within about 5 s the guest's feed shows `<Host> said no to your request for 50 Supplies.` and `Your requests` is gone from the guest's Exchange |
| INV12 | The guest asks for 50 supplies while the host has 30 | the host's option reads `Send 30 Supplies (all you have of the 50)`; after it, the guest gets 30 and the feed line `<Host> sent 30 of the 50 Supplies you asked for; that was all they had.` |
| INV13 | The guest asks, then uses `Your requests (1)`, `Take back every request` before the host answers | within about 5 s the host's `Requests from <guest>` option is gone |
| INV14 | The host stores cargo and a ship at a market, and has an officer with no ship; the guest opens the host's intel entry | a Storage heading with `<market>: <items>; 1 ship: <name> (<hull>).` and icons matching the host's storage screen; under Ships, `Officers without a ship` with `<name>, level <n>, <personality>: <skills, elite marked>` matching the host's officer screen; the bridge `archon` shows them under `inventory.partner.storage` and `.spareOfficers` |
| INV15 | The guest uses `View <host>'s ships` and `View <host>'s cargo` | the officer list prints under the fleets; the storage lines print above the cargo screen |
| INV16 | The same both ways: the host asks the guest, and looks at the guest's storage and officers | every line above reads the same with the names swapped |

Unverified until checks INV9 to INV16 run: that the cargo picker's confirm button can carry the
label `Ask for these`; that `OptionPanelAPI.setEnabled` greys out a request option keyed by a
string; that a special item request (a blueprint, a modspec) resolves to the same item in the owner's
cargo through `getQuantity(SPECIAL, new SpecialItemData(..))`; and that `playerHasStorageAccess` on
the guest matches the host's shared lockers.
Send cargo free room (#143). Type-checked against the public 0.98a API source only (no RC9 jars in that
build) and the engine-free part unit-tested; not yet run in a game. Tagged SCR.

| # | Check | Pass looks like |
| --- | --- | --- |
| SCR1 | On each Mac, Partner Exchange, Send cargo, nothing picked | beside the picker: `Your fleet: cargo space <n> free of <max>.` and `<Partner>'s fleet (as of <age>): cargo space <n> free of <max>.`, each matching that fleet's own cargo screen (max minus used) |
| SCR2 | Pick 50 supplies, then put 20 back | both lines gain `(<n> free after sending)` / `(<n> free after this gift)` and change with each pick, by the supplies' cargo space |
| SCR3 | Pick fuel, then crew | `fuel room <n> free of <max>` and `berths <n> free of <max>` appear on both lines with their after values; cargo space does not change for them |
| SCR4 | Send 50 supplies, reopen Send cargo at once | the partner's free cargo space is already 50 lower, before their next picture; after a few seconds it still reads 50 lower, not 100 |
| SCR5 | Pick more than the partner's free cargo space and press Send | the panel's last line is red, `Too much for <partner>: <n> cargo space over ...`; Send prints `... Send it anyway?` with Send anyway and Back; Back prints `Nothing was sent; ...` and the hold is unchanged |
| SCR6 | Repeat SCR5 and press Send anyway | the cargo leaves this hold; the partner gets the usual received line plus `Your fleet is now over capacity (cargo <n> of <max>). Nothing was lost; ...`; their cargo screen shows every item and the logistics strip red |
| SCR7 | Host switches `See your partner's cargo and ships` off, then Send cargo on both | the partner line says the room is not known because the host has it off; sending still works without a warning |

Unverified until checks SCR1 to SCR7 run: that the picker calls `recreateTextPanel` on every pick
with `combined` holding the pick so far (vanilla's AI core and Objectives pickers rely on it); that
`CargoStackAPI.getCargoSpace()` matches what the stack adds to `getSpaceUsed()` and that fuel and
personnel stacks add nothing to it; that the picked cargo object is still whole when Send anyway is
pressed after the picker closed; and that RC9 has every API call used (all are in the public 0.98a
API).

Unverified until checks INV1 to INV8 run: that `showFleetInfo` draws a second fleet that is not in
the interaction (the mirror) in a plain mod dialog, as vanilla's tutorial draws one; that
`showCargo` and `showShips` look right in the Coop Partner intel page's width (vanilla's cargo-pod
and production-report intel use them); that the cargo picker honours `withLogistics()` and
`withReset()` returning false; that a special item's data string (modspecs, blueprints) draws the
right icon from a fresh `SpecialItemData`; and that the mirror's members show their officer in the
ship tooltip. Checked: the whole tree compiles against the 0.98.5a-RC9 game jars, every API call used
is in the RC9 `starfarer.api.jar`, and the full unit suite passes.

Unverified until checks LI1 to LI14 run: that `getChildrenCopy2()` lists the paragraphs and buttons in
their on-screen order; that an option button's `getText()` has no number in front, or the number the
reader drops; that `ButtonAPI.flash()` shows on an option button; that `showPersonInfo` takes a
temporary `PersonAPI` that is in no market or comm board; that L is free in the vanilla campaign
bindings (it is the default; `coop.listenKey` moves it); that the campaign input listener still sees
the key with PR 35's input blocker installed; and that `optionSelected` on vanilla fleet encounters
echoes the pick the way rule-based dialogs do. Checked: the whole tree compiles against the
0.98.5a-RC9 game jars, and in the RC9 jar `addOptionSelectedText(Object, boolean)` adds the option's
own text as a paragraph in the button's colour.

Checked against the API source: `spawnFleetMember(member, location, facing, initialBurnDur)`,
`CombatUIAPI.addMessage(int, Object...)`, `ShipAPI.setAlly(boolean)`, `CampaignFleetAPI.setMoveDestination`.
Confirmed by the API research (`archon-coop/research/API_REFERENCE.md`): allied members sit in fleet
manager 0's reserves when combat-ready (`BattleCreationPluginImpl` L142-148); the spawn is followed by
`removeFromReserves`. Follow Partner steers with `setMoveDestinationOverride`, because the fleet
controller rewrites `setMoveDestination` every frame, and yields for two seconds after any mouse
click. It has its own icon (`graphics/icons/abilities/coop_follow.png`).

Follow Partner smoothing (2026-11-28). The first version steered only from outside the ring and let
go the moment it was back inside, so behind a moving partner it flipped between steered and released
many times a second: the "jerky" report. `CoopFollowSteering` now steers every frame while the partner
moves (smoothed velocity, moving above 12 su/s and stopped below 6), toward a station half the ring
behind them along their heading. The station is led by the game's own steering lag, `v^2 / 3a + v / 4`
(from `SmoothMovementModule.advance` in the RC9 jar, with `a` = the follower's `getAcceleration()`),
plus a slow trim that holds the trailing distance. The station swings at most 90 degrees a second.
When the partner slows, the aim never comes closer than where the follower would glide to, so it
does not overshoot and back up. With the partner stopped (for 0.75 s) the old ring rule applies. The
click that switches the toggle on is not taken as the player steering. Verified in the RC9 bytecode:
`setMoveDestinationOverride` writes the fleet's own move destination, and the override flag is
cleared after each movement step, so the destination persists after following lets go. Unit-tested
against a model of that steering; not yet run in the game. In the same pass the interpolation delay
now narrows only after 30 s without a wider ask (`CoopNetPump.INTERP_DELAY_NARROW_CALM_MILLIS`).

Follow Partner through jumps (issue #141). When the partner's mirror changes location, the pure
`CoopFollowJump` picks the jump point or gate here that leads there, nearest where the partner was
last seen (the one they used); from a system with none leading there it takes a jump point to
hyperspace and plans the next leg on arrival. The fleet is flown there with the override and jumps
with vanilla's own calls: `doHyperspaceTransition` plus the jump-point dialog's fuel cost (free from
hyperspace), or for a gate `GateCMD`'s cost, transit, `showBeingUsed` and `reportFleetTransitingGate`,
only if this player's game can use gates and both gates are scanned. Wormholes are skipped. Only the
partner's move is followed, so this player's own jump is never chased back and two players with
Follow on do not swap places; switching the toggle on while apart follows the partner to where they
are, a load does not. Not enough fuel, a locked gate, no route, a click or a jump that never happens
each give one feed line and end that hop until the partner moves again. The partner is now looked up
through `CoopPartnerWatch` and the mirror handle (live, tagged) before this location's fleets, and a
joint-command stop or hold request that turns the toggle off says so in the feed. Unit-tested
(`CoopFollowJumpTest`); not yet run in the game. Live checks 9b to 9g.

View-lag pass (2026-11-28). How far one player's view trails the other's, cut in four places; the
ledger is the Phase 29 entry in `docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md`. A clean link now climbs to
20 Hz (a user decision) and the interpolation floor is 100 ms, so a clean link buffers about 110 ms
instead of 210 to 250; 10 Hz behaves as before. The streams send at their real rate (10 Hz had been
running at about 8.5). A large `NPC_FLEET_SET` travels deflated at about a third of its size, so the
whole-sector resync no longer holds up everything behind it on TCP. The partner's tactical map moves
ships on between snapshots and blends corrections in (`JointTacticalMotion`). Live checks 56 to 58.

Jerk-fix pass (2026-11-28). The jerkiness when watching one ship move, fixed in two places; the
ledger is the Phase 29 entry in `docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md`. On the campaign map the
mirrors' timeline now measures how fast the partner's stamps arrive against its own frame time and
runs at that rate, so two games that turn wall time into game time at different paces no longer
stop-start or hop (at the same pace nothing changes). In the battle view one playback offset with a
25 ms dead zone replaces a clock that re-chased its estimate every frame, and the time is read once,
precisely, before decoding. Not confirmed yet: whether the two games on one Mac really differ in pace,
and whether Follow adds anything; the burst traces answer both. Live checks 62 to 64.

Internet-readiness sweep (2026-11-28). Before the first Mac-to-Windows session: nothing compares the
two machines' wall clocks, and text, numbers and case are locale-free. Two things only a real link
shows were fixed. Held keys in the battle view now survive a TCP retransmit (the pilot limits are 600
and 700 ms, up from 300 and 400). The battle view's delay grows with measured arrival jitter instead of
assuming a clean link. Live checks 65 and 66.

Shared knowledge (2026-11-28): abilities, map, topography, faction look, doctrine and contacts. Each
has its own switch under Archon mode on the Coop Options page, all on by default. Compiled and
unit-tested against the RC9 game jars; not yet run in a game. The open questions are whether vanilla's
`AddAbility` puts Transverse Jump on a free slot outside a dialog, whether a partner-made contact
person keeps its portrait after a reload, and whether a doctrine change reaches the colonies' next
patrol on the guest; checks K1, K6 and K5 settle them. The bridge's `archon` verb reports
`knowledge.mine` and `knowledge.partner`.

| # | Check | Pass looks like |
| --- | --- | --- |
| K1 | Host finishes the Galatia Academy story (or `AddAbility fracture_jump` in the console) | within a few seconds the guest's feed says `Co-op: you learned Transverse Jump from your partner`, the ability is on its bar and works; the guest's log has `Coop KNOWLEDGE_SET applied` |
| K2 | Guest enters a system the host never visited, and finds a derelict probe there | the host's map shows the system explored and the probe as discovered (no "Unknown" icon); the host's experience bar does not move |
| K3 | Both go to hyperspace; the guest takes a few topography readings (Sensor Burst near a pulsar, a slipstream, a storm) | the host's topography bar rises by the same amount within a few seconds; passing 250 gives the host Reverse Polarity too |
| K4 | Guest's own readings fill the bar to 1000 | only the guest gets the Topographic Data in its cargo; the host's bar stays below 1000 and then restarts at the guest's new value; both bars equal |
| K5 | Guest renames the faction and changes the flag (faction screen); then the host changes the doctrine's aggression | the host's faction screen shows the guest's name and flag; the guest's doctrine screen shows the host's aggression; feed lines on the side that changed |
| K6 | Host develops a contact at a market; then both save, quit and reload | the guest has the same person as a contact at that market, with the same portrait, before and after the reload |
| K7 | Switch `coop.sharedAbilities` off on Coop Options, then the host learns another ability | the guest does not get it; switching it back on brings it within a few seconds |
| K8 | (#7) Guest develops a contact from a mission (note its "Type:" line and relationship in the intel screen) | the host's copy shows the same Type line and the same relationship; asking that contact for work on the host offers missions of that type, not an empty list |
| K9 | (#7) With K8's contact on both, the host does another of its missions | the guest's copy of the contact shows the host's new relationship within a few seconds; the log has `Coop applied REP_DELTA PERSON:<id>`, never `REP_DELTA stored but target missing` or `GUEST_REP_DELTA person target missing` for it |
| K10 | (#7) A contact at a market whose people differ between the games (the host's copy is matched by name, log `Coop added the partner's contact`), then the guest does a mission for it | the host's copy's relationship follows (one `Coop applied GUEST_REP_DELTA person=<guest's id>` on the host); after both reload, the next change still reaches the copy |

Save pairing and the state check (2026-11-28). Core mod, not an Archon rule, so there is no switch;
the ledger is the Phase 16 entry in `docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md`. Every host save writes
a pair tag into its file and the guest's coordinated autosave carries the same tag, so at connect
each side can say whether the two loaded saves are a pair and, if not, which is older by game date.
It warns and never blocks. The host also sends every faction-to-faction relation at each session
start and resume, and once a minute a digest of the shared state, which the guest compares and asks
to repair after two misses in a row. Compiled and unit-tested against the RC9 game jars; not yet run
in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| 81 | Host saves (F5) with the guest connected, both quit, both load their newest co-op save, connect | no pairing message on either screen; host log `Coop save pairing MATCHED`; host log `Coop sent FACTION_REL_SET (session start): N faction pairs` and guest log `Coop applied FACTION_REL_SET: 0 of N` |
| 82 | Same, but the guest loads the co-op save before that one | both get a message once the lobby closes: the guest's says `your save is older than the host's` with both game dates and names its matching save; the host's says `<guest> loaded an older save than yours`; the session still starts; log `Coop save pairing GUEST_OLDER` |
| 83 | The host loads an older save than the guest's newest | the host reads `you loaded an older save than <guest>` and the guest `the host loaded an older save than yours`, each naming the save from the later date |
| 84 | Play 20 minutes together, then search the guest log for `Coop state check` | no `still differing` line; any `differ from the host this time` line is followed within a minute by quiet, or by `repair requested` and then `back in step` |

The state check also covers the newer shared state (2026-11-29): `kn` shared knowledge (abilities,
entered systems, faction look, doctrine), `fs` the shared faction share and `ms` shared missions. These
three never warn anyone. `kn` and `ms` are repaired by both sides sending their full set again; `fs` is
only logged, because forcing a baseline would pick a winner between two players' edits. A domain that
still differs after three repairs (or two checks, for `fs`) is logged once as `left alone` and checked
again until it matches. A partner who loads an older save no longer stalls the shared topography bar.
Compiled and unit-tested against the RC9 game jars; not yet run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| SD1 | With all Archon rules on, play 20 minutes together (learn an ability, enter a new system, accept a mission, save a ship design), then search both logs for `Coop state check` | no `left alone` line; any `kn`, `fs` or `ms` in `differ from the host this time` is followed by quiet or by `back in step`; no on-screen state-check warning names shared knowledge, the shared faction or shared missions |
| SD2 | The guest takes one topographic reading with the host connected; the guest quits without saving, loads the save from before it, reconnects and takes another reading | the host's bar rises by the second reading's amount at once (it does not wait until the guest's total passes the first one); both bars equal |
| SD3 | Visit a temporary system together (a hyperspace storm pocket or a quest system), then search the guest log for `Coop state check` | no `left alone: kn`; if one appears, send the log, since entered-system ids may differ between the two games |

Colony crisis meter for the guest (2026-11-29). Compiled and unit-tested against the RC9 game jars; not
yet run in a game. Unverified: the exact text vanilla's factors and threats give for their names.

| # | Check | Pass looks like |
| --- | --- | --- |
| CM1 | The host founds a colony and lets a month pass; the guest opens Intel, the Colonies tag | an entry `Colony Crises (host's meter)` with the same progress as the host's own Colony Crises page, the same monthly factors, and the systems the host's page lists; host log `Coop sent EXPEDITION_WARNING ... crisisMeter=yes`, guest log `Coop crisis meter page: SHOW` |
| CM2 | Let time pass until the host's meter moves | the guest's progress follows within a few seconds of the host's page changing; nothing on the guest's page can be clicked to change it |
| CM3 | Host: Coop Options, `Colony crisis meter for the guest` off | the guest's page goes within a few seconds (guest log `Coop crisis meter page: CLEAR`); on again brings it back |

Nexerelin with two players (2026-11-29): the commission, every Nexerelin action from either player
(carried out once, on the host's game), new-game settings and difficulty, milestone story points. The full system-by-system audit is
`archon-coop/research/NEXERELIN_COMPAT.md` section 8. Compiled and unit-tested against the RC9 game
jars; not yet run in a game. Nexerelin 0.12.3 on both computers, `coop.nexerelinCompat` on.

| # | Check | Pass looks like |
| --- | --- | --- |
| NX1 | Both start a new co-op game with Nexerelin's new-game screens, leaving each computer's own defaults; then connect | if the settings differ the reject names them (`Nexerelin new-game settings differ: ...`); with the same settings it connects. Both logs have `Coop recorded Nexerelin new-game settings` |
| NX2 | Both start with the same settings but tick Nexerelin's easy mode on the guest | both logs show `difficulty easy set back to normal` (or no line if it never left Normal); in game, Settings shows Normal on both |
| NX3 | Both pick the same faction start (for example Hegemony), then connect | the guest's feed `Co-op: commissions belong to the host. Your own Hegemony commission was ended...`; the guest's intel screen has no commission entry; the host's commission pays one salary into the shared wallet at the month's end |
| NX4 | On the guest, talk to a faction official who offers commissions and accept one; later resign it from the same conversation | accepting shows Nexerelin's welcome text and the line `Co-op: sent to the host's game...`; host log `Coop ran the guest's Nexerelin action commission.accept ... ok=true`; the host's intel screen has the commission, and within a few seconds the guest's military market opens as for a commissioned player. Resigning asks Yes or No first, then both games lose it and the reputation loss lands once |
| NX5 | Guest docks at an NPC market and forms an alliance with its faction (Nexerelin's diplomacy options) | the option is not greyed; the dialog shows `Co-op: sent to the host's game...`; within about 2 s the guest's feed `Partner's game (Nexerelin): formed <alliance> with <faction>`, guest log `Coop guest copied the host's alliances`, and both games' alliance intel lists the same members |
| NX6 | Guest wins a battle against a fleet that loses a ship (its first battle of the campaign) | the guest's milestone intel shows "first battle" and the shared story points rise once; the host's milestone list does not gain it from the guest's battle |
| NX7 | Host plays with Nexerelin hard mode, guest without, same sector otherwise | connects; the guest's feed `your Nexerelin new-game settings differ from the host's (hard mode host true, here false)` |
| NX8 | Guest hires an agent at a bar, orders Sabotage on an NPC market's industry and lets time pass until it succeeds | guest log `Coop guest queued Nexerelin action agent.sabotage`; host log `Coop ran the guest's Nexerelin action agent.sabotage ... ok=true`; the industry shows disrupted on both games' market screens. A failed sabotage sends nothing |
| NX9 | Guest buys an NPC colony where Nexerelin offers it | the credits leave once (shared wallet: one drop on both; separate wallets: only the guest's); both games list the colony as governed by the player; host log `colony.buy ... ok=true` |
| NX10 | Guest requests a raid fleet from its own colony against a hostile market and proceeds | guest feed `Partner's game (Nexerelin): a raid fleet of N points is organizing at <source> for <target>`; the host's intel has the fleet request; when it launches, the guest's map shows the fleet; the credits leave once |
| NX11 | Guest grants autonomy to one of the player's colonies, then transfers another to a friendly faction | both games show the autonomous colony as autonomous; the transferred one changes owner on both maps within about 5 s; host log `autonomy.grant` and `colony.transfer` lines with `ok=true` |
| NX12 | Guest buys a stabilization package at its own colony | the guest's stability rises at once and the host's same market shows the same rise within a few seconds; host log `stabilize ... charged=0`; credits leave once |
| NX13 | Guest forms or joins an alliance, and the link drops before the feed line arrives; reconnect | the action runs once: at most one `Coop ran the guest's Nexerelin action` line for that id on the host (a resend shows `already handled; same answer`), and the guest's feed line arrives after the reconnect |
| NX14 | Guest docks at a market with a military base, picks "Create a special task group", gives it two ships with an officer as commander and presses Create | the option is not greyed; the dialog shows `Co-op: sent to the host's game, which runs every task group...` and goes back to the greeting; the two ships leave the guest's fleet once; host log `Coop made the guest's Nexerelin task group ... ships=2`; within about 2 s both intel screens list exactly one new group (the host's Nexerelin entry, the guest's `(host's game)` entry); no credits leave either wallet |
| NX16 | Guest opens its task group entry, Give orders, Patrol a system (pick one), then Disband | guest feed `Partner's game (Nexerelin): <group>: Patrolling <system>`; the host's Nexerelin entry shows the same task; after Disband the group is gone from both intel screens and its two ships and officer are back in the guest's fleet once; host log `disbanded Nexerelin task group ... ships=2` |
| NX17 | Guest presses Create and the link drops right after; reconnect | the host has exactly one new group: at most one `Coop made the guest's Nexerelin task group` line for that id (a resend shows `already handled; same answer`, or after a host reload `already made`); the guest's ships are not given back |
| NX18 | The host disbands a group the guest made, from its own Nexerelin entry; the guest orders "Follow me" on a host-made group | the host's disband puts the ships in the host's fleet (Nexerelin's own behaviour); the followed group heads for the guest's fleet on both maps |
| NX15 | Host turns `coop.nexerelinCompat` off in Coop Options | the guest's commission options are gone again, and Nexerelin's options run Nexerelin's own commands on the guest's game only, as without co-op support |
| NX16 | Shared wallet on; both new games with Nexerelin's stipend on (the default); let a month end | the shared wallet rises by one stipend (15,000), not two; guest log `Coop shared treasury: returned this side's stipend of 15000`; the host's monthly report has the stipend line (issue #83) |
| NX17 | Change one Nexerelin LunaLib value on the guest only (for example Max agents), then connect | refused with `content nexconfig: ... (the two games run Nexerelin with different exerelin_config.json or LunaLib values ...)`; both logs have a `Coop Nexerelin config:` line and they differ only in that value; with the value put back it connects (issue #83) |

NX14 and NX16 to NX18 (guest task groups, issue #82) were compiled against the public 0.98a API with
shims for the RC9-only methods and unit-tested there, not against the RC9 jars or Nexerelin's jar;
the Nexerelin calls were checked by hand against Nexerelin 0.12.3's source. Not yet run in a game.

Weak-spot pass (2026-11-29): Remnant patrols for the guest, either player's fast-forward key, and
the host's NPC wars and Luddic Path cells (with their incidents) on the guest, and the shared
settings check. Compiled and unit-tested against the RC9 game
jars; not yet run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| WS1 | Host flies at least 10 light years away from a Remnant system (a `Remnant` warning beacon marks it); the guest jumps into that system | the guest meets the system's Remnant patrols, as a solo player would; the host's game has them too (bridge or log), beside the guest's mirror |
| WS2 | Same, then the host flies back while the guest stays | no Remnant fleet vanishes beside the guest; once both are far away the patrols go, and the ones not destroyed come back on the next visit |
| WS3 | Both players with vanilla's "speed up time is a toggle" unticked (the default); unpause and hold Shift on the guest, then let go; then the same on the host | time runs fast on both screens while Shift is held and stops on release; guest log has no `could not read the fast-forward key`; host log `Coop guest fast-forward request applied fastForward=true`, then `=false` |
| WS4 | Guest ticks the toggle setting, host leaves it unticked; the guest taps Shift once, then the host holds and lets go | the guest's tap turns fast-forward on for both and leaves it on; the host's hold sets it on and its release sets it off for both |
| WS5 | Guest holds Shift and switches to another window while still holding it | fast-forward stops on both screens within a frame or two of the switch |
| WS6 | End the session after WS3 and play solo | Shift is a hold again on both computers |
| WS7 | Let time pass until the host's intel screen shows a new `Hostilities` entry (two NPC factions at war) | the guest's intel screen shows the same entry under the same tag within about 5 s, with a feed line; host log `Coop sent EXPEDITION_WARNING ... wars=N` with N one higher; guest log `Coop reconciled the host's NPC wars: 1 change(s)` |
| WS8 | Connect to a host save with wars already running; later, let time pass until one of them ends on the host | on connect the guest shows each of the host's `Hostilities` entries, with no feed line; at the host's peace the guest's entry turns `Hostilities Ended` with a feed line and goes a few days later, as the host's does; ending the session removes the guest's copies |
| WS9 | The host's colony gets Pather cells (heavy industry or an AI core, then time; the host's colony shows `Active Luddic Path cells`); the guest opens the same colony | the same condition and the same stability number on both screens, and a Luddic Path cells entry on both intel screens; guest log `Coop reconciled the host's Pather cells` |
| WS10 | The host's cells go to sleep or go away (the Pather base that supplies them destroyed, or the cause removed) | the guest's condition follows within about 5 s and the two stability numbers match again |
| WS11 | Let time pass with active cells on a colony until the host's feed shows `Luddic Path Cells - Incident` (or `Incident Averted`) | within about 5 s the guest's feed shows the same line; a sabotage shows the same industry disrupted for the same days on both colony screens, a successful attack the same stability on both; guest log `Coop reconciled the host's Pather cells` |
| WS12 | Guest intercepts and destroys the Pather smuggler fleet heading to that colony before it gets back to its base | no incident on either game (the host's cells call it off), and nothing to copy |
| WS13 | On one computer only, change `xpGainMult` in the test copy's `starsector-core/data/config/settings.json` (back it up first), then launch both and connect | refused with `COOP-MODS` and a `content rules` line; both logs have a `Coop shared rules:` line that differs only at `xpGainMult`; put the file back and the connect goes through |

Other co-op mods pass (2026-11-29): known problems other Starsector co-op mods hit, checked against
this one. Compiled and unit-tested against the RC9 game jars; not yet run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| OC1 | Guest starts a battle, then minimizes their game (or opens the Esc menu) for two minutes and comes back to finish it | the host's map stays paused for the whole battle and shows no "connection lost"; the host's log has no `Coop no BATTLE_STATUS for` line; the battle's end and losses come through as usual |
| OC2 | Guest starts a battle; quit the guest's game outright (Cmd+Q) | about 30 s later the host's log shows `Coop no BATTLE_STATUS for ... (link down)` and the host's map is free again; reconnecting works as before |
| OC3 | Guest raises `campaignSpeedupMult` to 4 in its `settings.json`; connect (fast-forward runs at 2x on both); then load a different save from the guest's main menu and play solo | fast-forward is 4x again, and Shift is a hold again with the toggle setting unticked |
| OC4 | The guest joins the host's battle and flies a ship from the battle view; turn off the guest's Wi-Fi | within about 6 s the host's battle pauses once and shows `<name> lost connection while flying a ship. Battle paused.`; the guest's ship sits still after the host unpauses |
| OC5 | Same, then turn the Wi-Fi back on within the reconnect wait | the host sees `<name> is back in contact.` and the guest can fly again |
| OC6 | The guest flies a ship, then closes the battle view (or switches to another window) for 20 s | no pause and no "lost connection" line on the host; the guest's ship sits still while they are away |

Hidden bases and support fleets (2026-11-29, issues #49 and #50). Compiled and unit-tested against
the RC9 game jars; not yet run in a game. All but SF11 run on one Mac with two copies of the game.

| # | Check | Pass looks like |
| --- | --- | --- |
| HB1 | Connect to a host save with a pirate or Luddic Path base (Intel, Bases), or let time pass until one appears; both open that system's map | the base sits at the same spot, next to the same planet, under the same name on both maps; guest log `Coop moved 1 mirrored base(s) to the host's name and orbit` |
| HB2 | Let time pass for 30 days with both maps on that system | the two stations stay together as they orbit; no further `moved` line for it in the guest's log |
| HB3 | Both dock at the base | the same station name in both dock dialogs and market screens; trading still shared as before |
| HB4 | Save the pair, quit both, load and reconnect | the base is in the same place under the same name again within about 5 s |
| HB5 | Guest alone destroys a pirate base (the host far away; once with a bounty posted on it, once without; repeat for a Luddic Path base) | the base stays gone in both games, the host's intel shows it destroyed, and any bounty pays once: guest log `Coop guest destroyed the mirrored PIRATE base in <system>; reported to the host as market=...`, host log `Coop ran the partner's base kill market=... bounty=N`; with shared credits on, both wallets rise by N once; with them off, the guest's wallet rises by N (feed `Bounty payout`) and the host's ends where it was; no `Coop guest reconciled bases added=1` for that system afterwards |
| HB6 | After HB5, save the pair, quit both, load and reconnect | the base is still gone in both games; no second `ran the partner's base kill` line and no second payout |
| SF1 | Host has a colony with a military base or high command. The guest calls a resupply fleet the usual way and pays | the guest's credits drop once (with the shared wallet, once on both); within a few seconds both intel screens show the fleet (the guest's says `You requested it from <colony>.`); host feed `Your partner called a resupply fleet from <colony>.`; host log `Coop launched the guest's support fleet id=g...` |
| SF2 | Let time pass until it arrives in the guest's system | on the guest's map the fleet waits near the guest; guest intel `Waiting at <system> for N days. Talk to it to give it orders.` |
| SF3 | Guest talks to it: follow | it follows the guest's fleet on both maps; guest intel `Following you.`; host log `Coop carried out the guest's support fleet order follow for g...` |
| SF4 | Guest flies to another system through hyperspace | it keeps up, or reappears beside the guest after about two days out of sight; host log `caught up with the guest` |
| SF5 | Guest talks to it: take the resupply | the guest's cargo gains the game's resupply amounts once; the fleet heads home on both maps; host log `order return` |
| SF6 | Guest calls a task force; once it follows the guest, the host talks to it: follow; then the guest: follow | first it follows the host (guest intel `Following your partner.`), then the guest again |
| SF7 | Guest talks to the task force: hold position, then extend operations | it holds on both maps; the operational days on both intel screens go up by 60 |
| SF8 | The host calls its own task force; when it arrives, the guest talks to its mirror: follow | the guest's intel shows it as `Your partner requested it`; it now follows the guest; host log `Coop took over the host's support fleet` |
| SF9 | With a support fleet following the guest, save the pair, quit both, load and reconnect | one intel entry for it on each side, and it follows the guest again |
| SF10 | Turn `Support fleets for both players` off on Coop Options; the guest calls a fleet | as before: nothing spawns and nothing reaches the host |
| SF11 (two computers) | Guest calls a fleet and turns its Wi-Fi off at once for 20 s, then back on | after the reconnect exactly one fleet is launched on the host (one `Coop launched` line) |

Salvage sites and fleet conversations (2026-11-29). Compiled and unit-tested against the RC9 game
jars; not yet run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| GS1 | Host fights a guarded salvage site (a research or mining station whose dialog warns of automated defenses), wins, and leaves without salvaging; the guest opens the same site | the guest's dialog goes straight to salvage with no guardians; the guest's log has `Coop applied SITE_STATE` |
| GS2 | Guest beats the guardians at a Coronal Hypershunt; the host opens it | the host's dialog has no guardians and offers the repair |
| GS3 | One player pays the hypershunt repair; the other opens it | the other's dialog says the structure is fully functional and offers no repair; a colony of either player within 10 light years can build the hypershunt tap |
| GS4 | One player beats the cryosleeper's guardian and opens it; a colony within 10 light years of it | the colony's growth shows the cryorevival bonus on both games |
| GS5 | Host near a ship in distress (hailed with "Thank the stars you showed up"); the guest flies to it and opens comms, then sells it fuel | the guest gets the same distress talk; after the sale the host's log has `Coop FLEET_TALK undistress` and the host's copy of the ship no longer asks for fuel and heads home |
| GS6 | Guest low on fuel uses Distress Call; when the responders reach the guest's system, the guest flies to them and accepts their help | "You're being hailed" and the help offer, as for the host; the host's log then has `Coop FLEET_TALK unrespond` and the responders go home on both games |
| GS7 | Guest opens comms with a scavenger fleet | the guest is offered to sell salvage and, if its topography bar is not full, to buy hyperspace topography data |
| ST1 | Guest alone (the host in another system) destroys a Remnant nexus | the host's map shows no nexus in that system and no new Remnant fleets spawn there after 30 days; guest log `Coop station destroyed here, reported fleet:...`, host log `Coop partner's station kill fleet:... -> DESPAWNED` (a `NOT_FOUND` there means the ids and the system/hull fallback both missed) |
| ST2 | Guest alone defeats a hostile market's orbital station | the host's colony screen for that market shows the station industry disrupted for about the same days as the guest's; host log `Coop partner's station kill market:<id> -> DISRUPTED`; the station fleet is still there on both maps |
| ST3 | Host alone destroys a Remnant nexus, then defeats another market's orbital station | the guest's map loses the nexus and the guest's colony screen shows that station disrupted; guest log `Coop partner's station kill ... -> DESPAWNED` / `DISRUPTED`, no report back from the guest |
| ST4 | After ST2, let the disruption end and the guest defeats the same station again | a second `DISRUPTED` on the host; no `DISRUPTED` for a report that arrives while the station is still down (`ALREADY_DOWN`) |

Random distress calls for the guest (#93, 2026-11-29). Compiled and unit-tested against the public 0.98a
API source with shims only (no RC9 jars in that container); not yet run against the RC9 jars or in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| DC1 | Host parks in a system; the guest flies alone through hyperspace past quiet, unclaimed systems (no markets) for a few months of game time ("let time pass") | the guest gets "Distress Call" entries at roughly a solo player's rate; each one has a host log line `[COOP-FORK] distress call rolled for the guest: <system>` and a guest log line `Coop showed the host's distress call from <system>`; the host's own intel gets none of them |
| DC2 | The guest flies to a call's system | a ship in distress or pirates wait at its inner jump point on both games' maps; a ship in distress gives the guest the distress talk (as GS5) and, after the guest's fuel sale, the host's log has `Coop FLEET_TALK undistress`; the guest's entry turns "Investigated" on arrival |
| DC3 | After DC1 delivered a call, save the pair, quit both, load and reconnect | the guest's intel shows that call once, not twice |
| DC4 | Both players fly together in hyperspace for a few months | calls come at about the solo rate, not double; no system gives two calls within 90 days |

Test runner fixes after the first Mac run, and the game side of the expanded run (2026-11-29, issues
#59, #104, #105, #106). Compiled and unit-tested against the RC9 game jars; not yet run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| FT1 | `coop-mac.sh drive` on a current build, hands off the host window at the encounter | the Terminal prints `pressed ENGAGE` and then `pressed CONTINUE_INTO_BATTLE`; the deployment screen comes up without a click |
| FT2 | The same run, after the battle, with none of the host's own ships disabled | the runner declines recovery, opens and closes the loot screen; the host log has `Coop harness closed the core screen`; no `YOUR TURN` about the loot screen |
| FT3 | The same run, in a campaign with help popups on | no "Your fleet's supply consumption has just gone up!" popup; the host log has `help popups are held back while the bridge is on`; the save step passes |
| FT4 | After FT3: `coop-mac.sh testoff`, load the save the run wrote, fight a battle | the supply popup comes up as usual: the save kept the popups on |
| FT5 | `git pull` a commit that changes the mod, skip `install`, start `coop-mac.sh drive` | the `games` step is a warning naming the games' commit and `coop-mac.sh install`; the run goes on |
| FT6 | `coop-mac.sh logs` from the folder `drive` ran in | the Desktop zip holds `drive-<time>/report.md` and `drive-<time>/shots/` beside `host/` and `guest/` |
| FT7 | In a session past the lobby: `coopbot bridge host battle variants='["kite_Standard"]' autoDeploy=true unpause=true killEnemiesAfter=30 endAfter=40`, then press through the encounter | both fleets are on the field at once and no deployment screen opens; `coopbot bridge host combat` shows `autoDeploy: applied` and `deploymentDialog: false`; the host log has `Coop harness combat auto-deploy on` |
| FT8 | A launch line with `-Dcoop.debug.bridge.verbs=test,campaign,full`, two copies on one Mac, session live: `coopbot bridge host testcampaign mark=true`, then `coopbot bridge host seed credits=1000000 'commodities={"supplies":500}'` | the mark is refused before the session is live; after it, the seed adds the credits and supplies, the guest's wallet follows (shared wallet on), and every later session on that campaign shows the orange "marked as a co-op test campaign" line; `seed` on an unmarked campaign is refused |

The expanded test run's runner (`coopbot full`, `coop-mac.sh fulltest` and `testsave`, #59;
archon-coop/TEST_RUN_FULL.md). Tested against the fake games only; not yet run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| FT9 | `coop-mac.sh testsave`, `bridge both full`, load the `(test copy)` save in both windows, `coop-mac.sh fulltest`, answer `y` | the testcampaign and seed steps pass; the original save still loads under its own name and has no orange test-campaign line |
| FT10 | The same run's inventory, knowledge, rules and refit steps | inventory, rules and refit pass, knowledge passes or warns naming what differs; afterwards the host's Coop Options page shows Shared story points as it was before the run |
| FT11 | The same run's battle and fly steps, nobody touching either window | the battle step says `auto-deploy applied` and no `YOUR TURN` comes up; the guest's ship moves and fires in the screenshots and the `battle-view-ai` burst; the host log has `Coop joint remote pilot` lines |
| FT12 | The same run with shared experience on | battlexp passes: both games gained the same experience from the battle |
| FT13 | The same run's shared and trade steps | the supplies gift sends up to 100 and each trade buys and sells 50 units, all passing |
| FT14 | `coop-mac.sh logs` from the folder `fulltest` ran in | the Desktop zip holds `full-<time>/report.md` and `full-<time>/shots/` |


Simulator keepalive and combat reconnect (#99, #119; unrun checks in #130 under #52).
Fake-link unit tests and RC9 jar inspection are not in-game evidence.

| # | Check | Pass looks like |
| --- | --- | --- |
| SIM1 | Host stays in a refit Simulator battle for 60 seconds during a live session | guest stays `GUEST · session active`, gets one Simulator feed notice and no reconnect countdown; host log `Coop is in a Simulator battle during the session; keeping the link alive` |
| SIM2 | Host leaves Simulator and refit | both maps run, wallets equal; no guest `declaring the TCP link dead`; no Simulator BATTLE_BEGIN/BATTLE_RESULT, join offer, campaign rewards or losses |
| SIM3 | Repeat SIM1 and SIM2 with guest in Simulator | same in reverse |
| SIM4 | Pause inside Simulator for at least 30 seconds, either role | keepalive and ping replies continue; partner stays connected |
| CR-B1 | Two computers: host fights for more than two minutes; guest link off for 20 seconds, then restored | same session resumes within seconds while combat continues; no expiry; queued campaign actions apply once after combat |
| CR-B2 | Repeat CR-B1 with guest fighting | same in reverse; reconnect text names last known battle/save activity, or says the cause is unknown |

Build identity warnings (issue #105; owed checks on #77). The runner warning and the report ignore
rule were already merged. `check` now reads the installed jar manifest and uses the runner's same
comparison; a rejected connect names both builds in the feed. Not observed in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| BLD1 | Pull a mod change, skip install, run `coop-mac.sh check` for each copy | warning names installed and checkout commits and says `coop-mac.sh install` and restart |
| BLD2 | Install one clean build in both copies with old `coopbot-reports/` still present, then run `drive` | both `hello.build` stamps match the checkout without `-dirty` |
| BLD3 | Re-run the hand checks previously made on the old PR #31 build | only checks observed passing on the current build are ticked under #52 |
| BLD4 | Connect different builds, then matching builds | different: refused as before, both feeds name host and guest builds with `COOP-MODS` and the reinstall/restart remedy; matching: no mismatch feed |

Credit grants still in flight when a session ends (#120). Unit-tested with fake wallets for each
grant kind, shared wallet on and off; not yet run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| CR-W1 | Note both wallets, cut the link or force-quit one game, have the other player earn and spend credits, let the reconnect window expire or press Give up, then reconnect. Run it once with the shared wallet on and once with it off | both wallets show the same correct value once the new session starts (shared wallet on: the noted balance plus what was earned minus what was spent; off: each player's own); at most one `Co-op:` feed line about credits, saying what went back to whose wallet or that a shared-wallet change is sent next session; the log has one `Coop session end settled N undelivered credit grant(s)` line and no `returned to the sender` |
| CR-W2 | With separate wallets, cut the link right after sending the partner a gift from the co-op options page, then let the window expire | the sender's wallet is back to its noted value with one line `... credits went back to your wallet; <partner> did not get them.`; the partner's wallet is unchanged after the next session starts |
Partner screens on a link drop (#116, under #107). Every screen that depends on the partner hears a
drop, a resume and a session end through one hook, `coop.ui.CoopLinkScreens`; fake-screen unit tests
only, not observed in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| CR-M1 | Guest docked with the shop open; force-quit the host's game | guest can close the shop; a gate still waiting adds "The host is not connected, so the market could not sync..."; the reconnect dialog appears once the shop is closed; nothing bought twice or lost |
| CR-M2 | Guest flying a ship from the battle view; force-quit the host's game | the battle view closes with the feed and HUD line "Co-op: Lost the link to <host>: closed the battle view (your ship holds still until you are back)." and the reconnect dialog takes the slot; the ship sits idle |
| CR-M3 | Both docked at one station; force-quit the guest's game | the host can use every shop within the reconnect wait and after it ends |
| CR-M4 | Guest has Partner Exchange open (and, separately, its ship picker open); cut the link | the exchange closes (after the picker, if one was up) with "closed Partner Exchange (nothing more was sent)"; no ship or cargo leaves the fleet; reconnect dialog shows next |
| CR-M5 | Guest watches the partner's battle map; cut the link for 20 s and restore it within the grace | map closes on the drop and is offered again after the resume |
| CR-M6 | Guest picks a forwarded Nexerelin option while the host is away (grace window) | dialog says "the host's game is not connected right now..."; the action runs once on the host after the resume |
Story quest outcomes (#81). Allowed sector- and character-memory keys travel both ways on
`WORLD_DELTA(STORY_FLAG)`; the host takes a guest change only from the value it holds, and a story
mission's keys go once it has ended. Inventory and choices: `archon-coop/research/STORY_OUTCOMES.md`.
Unit-tested against the public 0.98a API with shims only; not compiled against the RC9 jars or run
in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| ST1 | Session start on a campaign where the host already finished a story mission (for example A New Hope) | within about 10 s the guest log has `Coop applied STORY_FLAG global.$anh_completed - -> b:true` (or `ALREADY` silently when the guest loaded the host's save); no burst of more than 40 `STORY_FLAG` deltas per 2 s |
| ST2 | The guest gains Kanta's protection at Kanta's Den | host log `Coop applied STORY_FLAG player.$kantaProtection`; at Kanta's Den the host is greeted as protected |
| ST3 | The host joins the Persean League | guest log applies `player.$isLeagueMember`; League dialog on the guest treats the faction as a member |
| ST4 | The guest finishes a story mission the host never started (Luddic Pilgrim's Path) | nothing about `$lpp_` is sent while it runs; when it ends the host log applies `$lpp_completed` and the choice keys once; later rows on the host follow the guest's choices |
| ST5 | Both players run the same story mission; one finishes first | the other's log has `Coop STORY_FLAG parked ... mission is running on this game`; no second reward; when the second run ends the parked keys are applied or answered once |
| ST6 | A key both games hold with different values (load an older guest save, then connect) | host log `Coop kept the host's STORY_FLAG`; the guest ends with the host's value |
| ST7 | Kanta's protection lost on either game | the partner loses it too (`-> -`) |
| ST8 | Save and reload both games after ST2-ST4, then reconnect | the outcomes are still on both games; reconnecting sends a baseline with no new writes |
| ST9 | Play The Usurpers (Sindrian Diktat) through in co-op with both players | note every scene where the two games disagree; the `$sdtu` keys reach the partner once the mission ends |
| ST10 | (#43) The guest finishes A Favor for Kanta (or any story mission that sets `$market.<prefix>` or `$person.<prefix>` keys); then the host opens that market's and that person's dialog | host log `Coop applied STORY_FLAG market.<marketId>:$affk_...` (or `person.<id>:$...`) once the mission has ended on the guest, never while it runs; the host's dialog there treats it as done; no `STORY_FLAG` for a market the host lacks |
| ST10 | Cut the link (stay inside the reconnect grace); the guest gains Kanta's protection at Kanta's Den; restore the link (#20) | after the resume the host log applies `player.$kantaProtection b:false -> b:true` (or `- -> b:true`); the guest still has the protection; no `STORY_FLAG` is logged as sent while the link was down |
| ST11 | ST5, with the link cut and restored inside the grace after the guest finishes and before the host does (#62) | when the host's run ends its log has `Coop STORY_FLAG unparked` for the guest's keys, applied or answered once |
Every Coop Options setting in the settings file (issue #147). The host's session-rule changes on the
page are also written to `saves/common/coop_options.json.data` as the next new campaign's rules;
`CoopOptionsConfigFileCoverageTest` holds every page row to a file key and a row in
`docs/player/INSTALL.md`. Compiled and unit-tested against the public API source with shims only.

| # | Check | Pass looks like |
| --- | --- | --- |
| CFG1 | Quit, set `"coop.hudCorner": "BL"` and `"coop.partner.arrow": false` in `saves/common/coop_options.json.data`, start the game | Coop Options shows both values tagged `(your settings)`; the HUD sits bottom left |
| CFG2 | On the page change `Follow distance` and, as host, turn `Shared experience` off | the file now has `coop.followDistance` and `"coop.sharedXp": "false"`; the running campaign's rule changed at once and the guest feed names it |
| CFG3 | Copy that file to the other PC, start there and host a new campaign | the new campaign starts with `Shared experience` off; an existing campaign on that PC keeps its own rules |
| CFG4 | Put `"coop.noSuchKey": 1` and `"coop.sharedXp": "maybe"` in the file, start the game | game starts; `starsector.log` has one WARN per problem; `Shared experience` reads its default |
Partner menus and the pause (#142, #145, #146). Owed checks also on #142 and #146; they replace the
old rule's check in #66 ("the map stays paused while anyone is in a menu"). Compiled and
unit-tested against the public 0.98a API with shims for the RC9-only classes, not against the RC9
jars, and not run in a game. The first thing PM1 and PM3 settle is whether the host's engine
advances under its own screen once the pump unpauses it: if it does not, the host log has
`the clock did not advance under` and both players pause, as before #142.

| # | Check | Pass looks like |
| --- | --- | --- |
| PM1 | Both flying in one system; the host opens Intel (E) and leaves it open 20 seconds | the guest's map keeps running (its date moves, fleets move); host log `Coop host opened a personal screen; the partner's game keeps running`, and no `did not advance` line; after closing, both dates agree within an hour |
| PM2 | Same with the guest opening Intel, then the map, cargo, fleet, refit and character screens, then Esc | the host's map keeps running throughout; no `Coop guest pause intent applied source=SCREEN` in the host log |
| PM3 | The host flies into a jump point and confirms the jump; then the guest does | the partner's map does not stop at any point; the partner can still click the map to move while the jump dialog is up; feed `<name> is busy at <jump point>. Your game keeps running...` |
| PM4 | Transponder on in a system with a patrol, so its confirmation pops up; each side | the partner's map keeps running while the popup is up |
| PM5 | Either player presses pause, then opens Intel; then the other opens the map | both stay paused the whole time; only the pause key unpauses them |
| PM6 | Either player docks at a market, then opens a planet's or derelict's dialog | both maps stop each time, as before |
| PM7 | Host: Coop Options, Partner menus and the pause, turn on Personal screens; the guest opens the map; the host turns it off while the guest's map is open; the guest closes and reopens the map | the guest's first map pauses both; the flip leaves that pause in place (`pending`); closing it unpauses; the reopened map does not pause |
| PM8 | Host turns the master switch off and confirms; the guest opens a derelict's dialog, then docks at a market | the derelict leaves the host running; the market pauses both; the guest's page shows the section read-only with `(host setting)` and the switches that are on read `on (master switch is off)` |
| PM9 | Set `"coop.pause.quickActions":true` in `saves/common/coop_options.json.data`, start a new co-op campaign, jump through a jump point | the jump dialog pauses both; Coop Options shows Quick actions `on (this campaign)` |
The host's pausing screen is a level (fork issue #25). A host dialog, market or colony screen
pauses both for as long as it is open, even when the host opened it while the world was already
paused; the HUD names it. Compiled and unit-tested against the RC9 jars; not run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| HP1 | The guest presses pause; the host docks at a market; the guest presses pause again | both stay paused until the host leaves the market; guest HUD `paused by host's screen`, host HUD `paused by your screen`; the host's trade screen and its options work as usual (no blank option list) |
| HP2 | The host fights an NPC fleet and wins | after the battle, through the salvage and loot screens, the guest's map stays paused; it runs again when the host closes the dialog |
| HP3 | The host opens a planet's dialog with nothing else paused | guest HUD `paused by host's screen` (not `paused by host`); the guest's partner panel says the host is in a menu |
The guest waits while the host saves or fights a Simulator battle (fork issue #10). A host
`STALL_NOTICE` holds the guest's clock paused until the host's next snapshot; it lets go after 60 s
with nothing. Compiled and unit-tested against the RC9 jars; not run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| HS1 | Both flying; the host saves (Esc, Save) on a late-game sector | the guest's map stops while the host writes, HUD `paused by host saving`; guest log `Coop host stall over; the guest clock follows the host again`; afterwards both dates agree within a few hours and there is no `Coop clock guest ahead` WARN |
| HS2 | The host opens refit, starts the Simulator, fights 60 seconds, leaves | the guest's map stops for the whole Simulator battle, HUD `paused by host's Simulator battle`; it runs again within a second of the host returning to refit |
| HS3 | The guest saves, then runs the Simulator | the host's map keeps running both times; the guest's date catches up afterwards (a `Coop clock unpaused snap` WARN is fine) |
The partner's battle reaches two vanilla global listeners that are not intel (fork issue #112):
the Tri-Tachyon commerce-raiding factor and the pirate base protection deal
(`CoopMissionRules.GLOBAL_NON_INTEL_TOLD`). Compiled and unit-tested against the RC9 jars; not run
in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| GL1 | Tri-Tachyon commerce raiding active on the host's colony; the guest destroys a commerce raider | the host's Tri-Tachyon crisis intel shows the new "commerce raiders destroyed" points; the host log has no listener error for the partner battle |
| GL2 | The host has a protection deal with a pirate base; the guest attacks one of that base's fleets in its system | the deal ends on the host (intel update "deal broken"), with the reputation hit, once, on both games |
Guest join jerk and lag spikes with record mode (issue #139). Record mode's heavy jobs are paced
(`CoopRecordPacing`), the timeline files are smaller, the per-packet stream lines are off, a join's
inbound burst is spread over frames (8 ms a frame past the first 64 messages), and record mode logs
frame times. Compiled against the public API with shims and unit-tested; not run in a game.

| # | Check | Pass looks like |
| --- | --- | --- |
| LAG1 | Two Macs on one Wi-Fi, record mode on both; guest joins, then 10 minutes on the map | both logs have `Coop frame profile` every 5 s; no `Coop net ... TIME_SNAPSHOT` or `STATE_DATAGRAM` lines; any `Coop record hitch` line names its last job; note whether spikes still recur once a minute |
| LAG2 | In the same logs, the 20 s after `session active` | no `Coop record shot`, `timeline write` or `market dump` line in that window; any `Coop spread a busy inbound drain over N frames` line says how the join burst was split |
| LAG3 | Same logs, one minute apart | `Coop state check timing: host digest` / `guest compare` stay under a few ms; `Coop record shot N ... KB in X ms` and `KB written in Y ms` give the shot's real cost on each Mac |
| LAG4 | Repeat LAG1 with `record off` on both Macs | the guest view feels the same or better; if spikes remain with record off, they are not record mode's (look at the frame profile with `-Dcoop.debug.frameProfile=true`) |
Friendly host fleets in the guest's battles (#51, `coop.friendlyFleetsJoinGuestBattles`, off by
default; turn it on in Coop Options on the host first). All F51 checks are **not run**. The code
assumes vanilla's pull-in (`pullInNearbyFleets`) accepts an NPC mirror once its
`FLEET_IGNORES_OTHER_FLEETS` is cleared, which needs the mirror's fleet AI to answer `wantsToJoin`
true; F51-1 is the check that settles it.

| # | Check | Pass looks like |
| --- | --- | --- |
| F51-1 | Guest parks next to a friendly patrol (a Hegemony patrol near pirates, or a colony patrol) and attacks a hostile fleet | the guest's log has `Coop friendly-fleet join: mirror <id> ... may join the guest's battle`; the encounter dialog says `<patrol>: supporting your forces`; the patrol's ships fight on the guest's side; `Coop BATTLE_BEGIN sent ... allyFleetIds=<id>` |
| F51-2 | In F51-1, let the patrol lose one ship and survive | after the salvage screen the guest logs `Coop ally losses ready ... destroyed=0 survivors=1` and `BATTLE_RESULT sent ... allySurvivors=1`; the host logs `Coop partner ally losses ... applied`; the host's patrol has exactly one ship fewer, and the guest's mirror of it matches once the next set arrives (no ship comes back) |
| F51-3 | Watch the host's patrol from the host's map during F51-1, through the salvage screen | the host logs `Coop holding 1 host fleet(s) in place`; the patrol does not move until `Coop released 1 held host fleet(s) ... (battle result handled)`, then resumes its patrol |
| F51-4 | Let a friendly patrol be destroyed in the guest's battle | the host's patrol is gone (despawned once); no bounty, commission or mission credit names it; the guest's mirror does not reappear |
| F51-5 | During the salvage screen of F51-2, cut the link and resume within grace | the ally losses apply once (`not applied (already applied, or refused)` on a replay), never twice |
| F51-6 | Leave the option off and repeat F51-1 | no `may join` line; the patrol only watches, as before #51 |
| F51-7 | A hostile host fleet engages the guest (ENGAGE_GUEST handoff) next to a friendly patrol | the patrol joins on the guest's side as in F51-1; a nearby fleet hostile to the player is never opened (no `may join` line for it); with Nexerelin, no `put mirror ... back out` line for the joined patrol |
| F51-8 | Host saves during F51-3's hold, quits and reloads that save | the patrol moves again after at most one in-game day (`$coopHeldForPartnerBattle` expires) |

Session end clears what the reconnect window held in the outbound queue (fork #61). Compiled and
unit-tested against the RC9 game jars; **not run in a game**.

| # | Check | Pass looks like |
| --- | --- | --- |
| SQ1 | Host: cut the guest's link, and while the host's reconnect dialog is up buy something in an open market; let the window expire | the host's loss line reads `... action(s) never reached <guest> before the session ended (MARKET_TXN×1...)`; when the guest joins again, its log shows no `ignoring pre-session campaign message type=MARKET_TXN` |
Host resume from a dead or replaced socket (fork #32). Compiled and unit-tested against the RC9
Colony growth on both games (fork issue #14, `coop.colony.CoopColonyGrowth`, `COLONY_MGMT` field
`growth`; always in a session). Compiled and unit-tested against the RC9 game jars; all CG checks are
**not run**. Temporary growth bonuses on a player colony (vanilla's `AddPopGrowth`: the "lost miners /
marooned pirates / Luddic heretics rescued" colony reports) are copied to the other game once, and the
host sends each colony's size and population weight when they change, so the guest's copy grows with
the host's even with Nexerelin off.

| # | Check | Pass looks like |
| --- | --- | --- |
| CG1 | With Nexerelin off, both players in one session with a shared colony; let a month pass | the colony's "total growth" bar reads the same on both games; on a size step both show the new size within a few seconds (guest log `Coop colony <id> size set to the host's N` only when its own growth had not got there first) |
| CG2 | Guest docks at the colony and gets one of the "rescued" colony reports | the host's log has `Coop colony growth bonus from partner: <market> +N/month for 90 days`; both games' growth tooltips list the bonus once; the guest's log has no such line for it |
| CG3 | Repeat CG2 with the host docking | the guest's log has the bonus line; both tooltips list it once |
| CG4 | After CG2, save both, quit, reload and reconnect | the reconnect is accepted (no fingerprint mismatch); the bonus is listed once on each game, not twice |
Partner left: what the dialog says about saves (fork issue #12). All PL checks are **not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| PL1 | In a session, the guest quits to the main menu | the host's dialog reads `The guest left the game.`, then `Starsector does not save when a game quits. The guest's newest save is the last co-op save ...` and `You can keep playing alone, but what you do from now on is not in the guest's save. ...`; no `nothing was lost` |
| PL2 | In a session, the host quits to the main menu | the guest's dialog reads `The host left the game.`, `The host's newest save is the last co-op save ...` and `The host's game is the campaign, so this game cannot carry the session on alone. ...` |

Trade price impact on both games (fork issue #11). All TI checks below are **not run**. A commodity
sale or purchase at a submarket that takes part in the economy now adds vanilla's trade mod on the
other game too: the guest's `MARKET_TXN` line on the host, and the host's own trade as a commodity
`MARKET_TXN` line on the guest (price effect only; its cargo still arrives with the next snapshot).

| # | Check | Pass looks like |
| --- | --- | --- |
| TI1 | Both note the sell price of food at one NPC open market; the guest sells 2000 food there | the host's game shows the same lower food price there as the guest's (within a credit); host log `Coop applied the guest's trade impact market=<id> submarket=open_market commodity=food qty=-2000` |
| TI2 | The host sells 2000 metals at another NPC open market; the guest then docks there | the guest's metals price matches the host's; guest log `Coop applied the host's trade impact ... commodity=metals qty=-2000` |
| TI3 | During TI1, cut the link and resume within grace | the host's price drops once, not twice (one `applied the guest's trade impact` line, or a `MARKET_TXN ignored as a duplicate`) |
| TI4 | Either player moves cargo in and out of storage | no `trade impact` line on either game |
Partner battle report counts (fork issue davidpryan/ssect_mod#6). **Not run.** Compiled and
unit-tested against the RC9 game jars. Unverified until BR1 to BR4 run: that a destroyed ship's
pieces report `isPiece()` and a station's modules `isStationModule()` while they are in
`engine.getShips()`, and that a retreating ship reports `isRetreating()` in the captures before it
leaves the map.

| # | Check | Pass looks like |
| --- | --- | --- |
| BR1 | Host fights a pirate fleet; guest watches the partner line under the link HUD while host ships break apart | the guest's "fighting ... (a/b vs c/d)" totals never grow when a ship is destroyed and splits into pieces |
| BR2 | Host attacks a station with modules | the enemy total on the guest's partner line counts the station as one ship |
| BR3 | Host orders one ship to retreat and loses another, then wins | the guest's end banner reads "won the battle (last report: N of M ships standing, 1 lost, 1 retreated)", M being every ship the host deployed |
| BR4 | Guest joins the host's battle, flies a ship, orders it to retreat | the join list comes back with "<ship> retreated. Pick another ship to keep fighting." (not "was lost") |
The partner's own fleet as the other player sees it (fork audit S4, 2026-11-29). Compiled and
unit-tested against the RC9 game jars; not yet run in a game. All PF checks are **not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| PF1 | With `coop.partnerInventory` on, refit a ship's weapons; the partner quits their game, relaunches, loads and rejoins (resume or new session); within 10 s the partner opens Partner Exchange, View partner's ships (fork #4) | the refitted ship shows your weapons, not the stock variant; your log has `Coop FLEET_REFIT sent` within a few seconds of the rejoin, not a minute later |
| PF2 | With `coop.partnerInventory` on, the host's fleet holds supplies and fuel; the guest opens Intel, Coop, Partner: `<host>` (fork #41) | the Cargo line reads `Fuel <n> of <max> (about <n> light-years), supplies <n> (about <n> days), crew <n> (<n> needed)`, and the days and light-years match what the host's own fleet tooltip (supplies a day, fuel a light-year) gives; after a battle with damaged ships it ends `Ships repairing.` until the host's ships are repaired |
| PF3 | With `coop.partnerInventory` on, the guest picks 50 fuel in `View <host>'s cargo` and presses `Ask for these`; the host answers it in Partner Exchange; then the host sends the guest 100 supplies (fork #75) | the host's feed line about the request appears within about a second of the click, not up to 5 s later; the guest's answer line likewise; right after the gift the guest's Coop Partner entry shows the host's supplies 100 lower with `Updated just now` |

Update check and support link (fork issue #3). All LK checks are **not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| LK1 | Refuse a session on purpose (for example a guest with a different seed), then press `Open support thread` on the dialog | the browser opens `https://github.com/whryan/ssect_mod/issues`; the dialog stays up |
| LK2 | Windows: open the Coop Launcher while `whryan/ssect_mod` has no release | the install check reads `Update check: unavailable (no release published yet)`, never an upstream `Update available` |

Nexerelin autonomous-colony income split (fork issue #54). All NA checks are **not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| NA1 | Nexerelin on, shared wallet on, one autonomous colony (granted autonomy) and one governed colony; let a month end | both logs `Coop colony income split ... colonies=2`; the wallet rises once by the host's report total (colony net plus the autonomous tax), not by the tax twice |
| NA2 | Same with the shared wallet off | each player keeps half of the autonomous tax (banner `kept X of Y`) |
Which save to load on a Mac (fork issue #36, `coop-mac.sh saves`). All SV checks are **not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| SV1 | On a Mac with two co-op campaigns played, run `./archon-coop/mac/coop-mac.sh saves` | the first entry is the newest save of the campaign played last; its character, level and game date match the top matching row in Load Game |
| SV2 | Host and guest each run it, then load what it names | the session starts with no "saves are from different points" message |

State check over the commission and market conditions (fork issue #45). All SC checks below are
**not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| SC1 | The host holds a commission; play a few minutes with both connected | no `state check` repair or `left alone` line naming `cm` in the guest's log |
| SC2 | On the guest, unset the mirrored commission (console: `$fcm_faction` off character memory), then let two minutes pass | guest log `repair requested for cm`; host log `Coop sending COMMISSION baseline faction=<id>`; the guest's military market opens again as for a commissioned player |
| SC3 | Play ten minutes with both connected, then read both logs | either no `mc` line, or one `left alone, log only ... mc` line on the guest; if there is one, compare the two games' market screens for a condition or disrupted industry one game lacks and open an issue naming it |
The credits block on Coop Options with a wallet in debt (fork issue #53). All WD checks are **not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| WD1 | With separate wallets, end a month unable to pay upkeep so the wallet goes negative, then open Coop Options | the credits block shows the negative balance and "Your wallet is in debt; there are no credits to send.", Send is disabled; never "Your wallet could not be read" |

Why there is no join prompt (fork issue davidpryan/ssect_mod#47). **Not run.** Compiled and
unit-tested against the RC9 game jars.

| # | Check | Pass looks like |
| --- | --- | --- |
| JN1 | Host clears Cooperative Combat's player 2 keys, then fights; guest stays on the map | the guest's feed shows once "Coop: you can't fly a ship in <host>'s battle: <host>'s Cooperative Combat has no player 2 keys set."; no join prompt; a second battle adds no second line |
| JN2 | Guest sets `coop.joint.joinBattles=false` and repeats JN1 | no feed line and no prompt |
| JN3 | With a normal setup, host fights while the link is slow (the test bridge's lag, or a busy join burst) | the join prompt still comes up once the first status lands, even past 10 s after the battle began |
Guest agent salaries with Nexerelin (fork issue #55). All NS checks are **not run**.

| # | Check | Pass looks like |
| --- | --- | --- |
| NS1 | Nexerelin on; the guest hires one agent; let a month end | the guest's month-end report lists the agent's salary under Agents; with the shared wallet on, the wallet drops by the host's and the guest's agent salaries once each |
| NS2 | Load a guest save made before this fix and connect | guest log `Coop guest registered 1 Nexerelin listener(s) again (agent salaries)` once; NS1 passes in that campaign |
Guest mirror freeze after a held dialog rebuild (fork #50). Compiled and unit-tested against the RC9
game jars; **not run in a game**.

| # | Check | Pass looks like |
| --- | --- | --- |
| RG1 | Mid-session, cut the guest's network so the host opens its reconnect window; restore it for a second, cut it again, then restore it for good | the host never logs `resumed after a link drop` while no guest is connected; any `ignoring SESSION_RESUME_REQUEST from connection` line is followed, once the guest is back, by one accepted resume and no `REJECT_NOT_WAITING` on the guest |
| B4-50-1 | Guest, diagnostics on: let a pirate fleet engage the guest so the host inflates it while the guest's encounter dialog opens; destroy two of its ships and stay in the salvage screen for 20 s | guest log `Coop mirror roster rebuild held while the player's dialog is open`, then `Coop mirror frozen pending host battle reconciliation`; no `released from post-battle freeze` line until the host's `BATTLE_RESULT applied`; the two ships never reappear on the guest's map |
| B4-50-2 | Same, but destroy the whole fleet | the fleet does not reappear on the guest's map after the dialog closes; the mirror is disposed when the host's next set leaves it out |

Officer XP from the partner's battle (fork issue davidpryan/ssect_mod#82). **Not run.** Compiled and
unit-tested against the RC9 game jars.

| # | Check | Pass looks like |
| --- | --- | --- |
| OX1 | Guest turns `coop_ally` on with one officered ship; host fights and wins with the guest's fleet in it | after the host's salvage screen closes, the guest's feed shows one "Coop: <officer> (<ship>) gained N XP fighting alongside <host>." and the officer's XP bar on the guest moved by N |
| OX2 | Same with three or more officered guest ships | one feed line "Coop: K of your officers gained N XP fighting alongside <host> (...)", not one line per officer |
Guest talks a host fleet into leaving it alone (fork #113). Compiled and unit-tested against the RC9
game jars; **not run in a game**. Go-away assignments (`MakeOtherFleetGoAway`) and the other `$cfai_*`
outcomes are not forwarded yet; only the non-hostile reasons are.

| # | Check | Pass looks like |
| --- | --- | --- |
| B4-113-1 | A Luddic Path fleet stops the guest; the guest pays the tithe | guest log `Coop reported FLEET_TALK nh+\|tithe\|30.00\|<n> fleet=<id>`; host log `Coop FLEET_TALK nh+\|tithe... -> nh+`; on the host's map that fleet stops chasing the guest's mirror and does not engage the guest again over the next days |
| B4-113-2 | A pirate fleet demands cargo; the guest hands it over | same lines with reason `pirateCargo` (or whatever rules.csv uses); the pirates do not catch the guest again |
| B4-113-3 | Nexerelin or an old host without the fix | an old host logs `-> unknown` and nothing breaks |
Raid damage on player colonies on both games (fork issue #52, `coop.colony.CoopColonyDamage`,
`COLONY_MGMT` field `damage`; always in a session). Compiled and unit-tested against the RC9 game
jars; all CD checks are **not run**. NPC raids, punitive expeditions and crisis attacks run only on the
host's game; the host now sends each player colony's recent unrest and disrupted industries when they
change, and the guest's copy takes them.

| # | Check | Pass looks like |
| --- | --- | --- |
| CD1 | Let a pirate raid (or a crisis raid) hit a shared colony, with the guest connected | within a few seconds the guest's colony screen shows the same disrupted industries (same days left, give or take one) and the same stability as the host's; the guest log has `Coop colony <id> damage set to the host's: unrest=N disrupted=[...]` |
| CD2 | Let the disruption run out | both games show the industry working again on the same day; no further damage line on the guest |
| CD3 | Cut the link during CD1's disruption and resume, or reconnect from a save | the guest's copy shows the host's disruption again after the resume |
| CD4 | Month end after CD1 | the guest's month-end colony net matches the host's (the drift log line shows no difference from the raid) |
Ally partner mirror after a battle with losses (fork #79). Compiled and unit-tested against the RC9
game jars; **not run in a game**.

| # | Check | Pass looks like |
| --- | --- | --- |
| B4-79-1 | Fight Alongside on; the partner's mirror joins your battle and loses one ship; close the post-battle dialog and watch the partner's fleet on your map | your log has `Coop ally mirror kept its post-battle ships` and then one `roster refreshed` line once the partner's new roster arrives; the lost ship never shows on the mirror again |
| B4-79-2 | Same battle with no losses | no `kept its post-battle ships` line; the mirror rebuilds from the partner's next roster at once |
