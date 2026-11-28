# Shared missions and bounties: what is covered

2026-11-28, for Starsector 0.98.5a-RC9. Branch `claude/project-thread-g9x0kl`. Host option
`coop.sharedMissions` ("Shared missions and bounties" on the Coop Options page), on by default under
Archon mode. **Compiled and unit-tested against the RC9 game jars (5,452 tests, 0 failures); not yet
run in a live game.** The live checks M1 to M12 in `starsector-coop/docs/ARCHON_TRACK.md` settle the
open points named below.

## The ask

Both players see each mission at the same time. If it completes for either, it completes for both:
one reward, no double payout, no copy left behind. The same for bounties. Check every mission and
bounty type.

## How it works, in one paragraph

A vanilla mission is a live object graph (stages, triggers, memory flags on markets and people,
listeners on fleets). It cannot be copied onto a second engine, and two copies would pay twice. So
exactly one copy runs, on the game of the player who took it (the **owner**). Every 2 seconds each
game reads its own missions out of the intel manager and sends the whole set to the other as
`MISSION_SET` when it changed. The other player's intel screen shows each one as a read-only entry
under the same tabs (Missions, Bounties, Story, Commission), in the owner's own words: the owner's
game draws the entry into a recorder that writes the text down instead of drawing it. When the
owner's copy completes, fails, expires or is abandoned, the partner's entry says so within about 3
seconds and fades out like vanilla's. Rewards are paid once, by vanilla, on the owner's game: into the
shared wallet when the treasury is shared, or (when the partner fought the battle that earned it) on
to the partner with separate wallets.

**Either player's battle counts** for the host's missions. The guest's battles against the host's
fleets happen on the guest's game against mirrors, so the host never saw them. Now, before the
battle result removes the dead ships, the host tells its own missions about that battle exactly the
way vanilla would have after a battle of its own (`reportBattleOccurred` with a battle object that
describes the partner's fight), then lets each mission check its stages. The host's mission targets
are also made attackable on the guest: vanilla makes them hostile only on the owner's game, so the
guest's mirror would read neutral and could not be engaged.

## Coverage matrix

"Shown" = both see it at once. "Battle counts" = a fight against its target by either player
progresses it. "Steps" = what only the owner can do.

| Family (RC9 classes) | Shown | Completes for both | Battle counts | Steps only the owner can take |
| --- | --- | --- | --- | --- |
| **Contact and bar missions, delivery and cargo** (`BaseHubMission`): CheapCommodity, CommodityProduction, Procurement, Smuggling, LuddicPilgrimTransport, AngryVIPTransport, DeadDrop, SpySatDeployment, CustomProductionContract, HandMeDownFreighter, SurplusShipHull, MercsOnTheRun, Hijacking, BlueprintIntel | yes | yes | n/a (no target fleet) | talking to the contact, carrying and handing over the cargo, deploying the satellite, going to the place |
| **Contact missions with raids or bombardment**: DisruptCompetitor, DisruptHeavyIndustry, DisruptSpaceport, Extraction, Jailbreak, RaidSecretOutpost, RuinsDataSwap, SecurityCodes, TacticallyBombardColony, AFavorForKanta | yes | yes | escort or defender fleets: yes | the raid or bombardment itself (the mission reads flags its own raid dialog sets) |
| **Contact missions with fleets**: DelayedFleetEncounter, FleetCreatorMission and every mission that spawns a `$missionImportant` fleet | yes | yes | **yes** (guest fights the host's target; the host credits it) | the encounter dialog that a fleet opens on its owner |
| **Contact bounties** (`BaseCustomBounty`, all `CB*` creators, military and underworld) | yes | yes | **yes**: the kill sets the bounty's completed flag on the host, which then completes before the target's despawn could fail it | none |
| **Contact bounty on a station** (CBEnemyStation, CBRemnantStation) | yes | yes | yes, if the guest can engage the station's mirror (live check M7) | none |
| **Pirate system bounty** (contact mission `PirateSystemBounty`) | yes | yes | **yes**, the guest's kills in that system pay the host's per-ship bounty | none |
| **System bounties** (vanilla `SystemBountyIntel`, the "bounty posted in system X" kind) | yes, the host's | yes | **yes**, measured from where the guest fought | none. The guest's game posts none of its own: `SystemBountyManager` is a suppressed spawner there, and any left in an old guest save are ended once per session |
| **Faction commission** (`FactionCommissionIntel`) | yes, on the guest | yes | **yes**, the guest's kills of the commission's enemies pay the host's per-ship commission bounty | resigning, the monthly stipend (host's) |
| **Person bounties** (`PersonBountyIntel`) | yes (`BOUNTY_SET`, unchanged) | yes | yes (unchanged) | none. Rides `coop.guestQuests`; with that off they show as read-only entries here and the guest's kill does not pay |
| **Pirate and Luddic Path base bounties** (`PirateBaseIntel`, `LuddicPathBaseIntel`) | yes, as bases (unchanged) | yes | **yes**: vanilla pays these only from the station's despawn with a battle, so the host now despawns a station the guest destroyed with the guest's battle (live check M7) | none |
| **Intel-board jobs** (`BaseMissionIntel`): SurveyPlanetMission, AnalyzeEntityMission, ProcurementMissionIntel, the bar delivery `DeliveryMissionIntel` | yes, once accepted (an offer still on the board is not shared) | yes | n/a | the survey, the analysis, the delivery |
| **Bar specials**: PlanetaryShieldIntel, ScientistAICoreIntel, TriTachLoanIntel, the historian's offers | yes | yes | escorts: yes | the dialog steps; a loan is repaid from the owner's wallet (the shared one when shared) |
| **Story line**: Galatia Academy (every `GA*`), Askonia (`SDSevenSons`, `SDSupremeExecutor`, `TheUsurpers`), Luddic (`BornanewFilesFalseIdols`, `LostOutpostCrewReturnLuddicFind`, `LuddicKnightErrant`, `LuddicPilgrimsPath`), Planetkiller (`RecoverAPlanetkiller`), `SwordOfEventide`, `ANewHope` | yes, as Story | yes | **story fights are the owner's to start**: the target carries a vanilla defeat trigger whose scene can only play on the owner's game, so the guest's engagement shield stays up on it, with a one-line reason; the guest joins with Fight Alongside | every dialog and scene. The Galatia Academy chain is the host's (the guest's entry points were already removed), so the guest now follows each Academy step. The other lines run for whoever takes them, and completing one on one game does not advance the other player's |
| **Nexerelin missions and bounties** (anything tagged Missions, Accepted, Bounties, Story or Commission) | yes, generically | yes | yes when the target listens through an intel or is `$missionImportant` (live check M11) | conquest and agent steps (the host's Nexerelin runs the wars) |
| **MagicLib and other mod bounties** | yes when tagged | yes | yes on the same two conditions (live check M11) | none |
| **The guest's own missions**, any family above | yes, on the host | yes | **only the guest starts that fight**: no battle result travels host to guest, so the host's game cannot fight the guest's targets (shield up, as before); the host joins the guest's battle with Fight Alongside | as above |
| Colony crisis and topography meters, contacts, logs, markers | not shared as missions | n/a | the colony crisis counts the guest's kills like the host's | n/a (contacts and topography are other work) |

### Timers, cargo and special entities

- **Timers**: days left and the timer ring travel with every update (whole days, rounded up; the ring
  in 5% steps so the set is not resent every frame).
- **Cargo**: what the owner carries for a mission stays the owner's. The partner sees the
  description, not the cargo.
- **Special entities** a mission spawns (a dead drop, a derelict, a probe) exist on the owner's game
  only. The partner's map marker points at the entity when it exists there, at the owner's mirror
  fleet for a fleet target, and at the system otherwise.

### One contract, one holder

Both players see the same first offers from a shared contact, so both could take the same job and be
paid twice. When both games hold the same contact's same job at the same place, the one accepted
later is handed back through vanilla's own abandon stage (no penalty inside vanilla's first day), and
its player is told why. Both games apply the same rule to the same two facts, so exactly one copy
survives; a tie goes to the host's copy. Story missions are never handed back. Bar offers were
already shared through the bar claim.

## What cannot be covered, and why

- **Dialog, cargo, delivery, travel and raid steps** run in the owner's rules dialogs and memory. A
  partner standing at the right place, or raiding the right market, changes nothing on the owner's
  game. These steps stay the owner's; the partner sees them and can escort.
- **The host fighting the guest's mission targets.** The guest's game simulates those fleets, and no
  battle result goes from the host to the guest. The host joins the guest's fight instead.
- **Story progress is per player.** The story lives in each game's global memory and in scenes on the
  winner's victory screen. Both players see each other's story steps, but each plays their own (the
  Academy chain is the host's alone).
- **Abandon stays vanilla's** on the owner's game; the partner's entry is read-only.

## Open points the live checks settle

- That every vanilla family above reads correctly from the recorder (titles and bullets as vanilla
  draws them; M1, M2).
- That `SystemBountyIntel`, `PirateSystemBounty` and the commission pay for the guest's kills with the
  host's own battle object stand-in and nothing they read differs from a real battle (M4, M5).
- That a contact bounty completes rather than fails when the guest kills its target (M6).
- That a base station the guest destroys pays its bounty, and that the guest can engage a station's
  mirror at all (M7).
- That MagicLib's and Nexerelin's bounty listeners accept the stand-in battle (M11).

## The runner's check

`coopbot drive`'s shared step posts a vanilla system bounty at a market near the host, checks it
appears on the guest's intel screen within 20 s, ends it, and checks it leaves the guest's screen
(`missionseed` and `missions` bridge verbs). With the rule off it is a SKIP.
