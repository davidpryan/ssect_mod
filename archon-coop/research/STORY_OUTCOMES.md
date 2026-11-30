# Story quest outcomes (#81)

Which vanilla story and one-off quests record their outcome in memory, what reads it later, and how
co-op shares it. Code: `starsector-coop/src/main/java/coop/campaign/CoopStoryOutcomes.java` (the
allow-list) and `CoopStoryOutcomeSync.java` (the channel). Live checks: `ST1`-`ST9` in
`starsector-coop/docs/ARCHON_TRACK.md`, plus `ST10` for market and person memory.

**Source.** The public 0.98a `rules.csv` and quest scripts (`starsector-api`), not the RC9 files.
Every `$global.*` and `$player.*` key a row's script column sets was listed (about 620 keys), and
the quest classes were read for keys they set in Java (`setGlobalReference`,
`setStageOnGlobalFlag`, `getPlayerMemoryWithoutUpdate().set`). **Re-run the same scan against the
RC9 `rules.csv` before trusting the list for RC9**: a key RC9 added is not shared until it is listed.

## The three treatments

1. **Copy the flag** to the partner when it changes. What the shared channel does. Right when the
   flag is all later content reads.
2. **Host only** (the Galatia Academy approach, `CoopStoryChainGate`): the guest cannot start the
   chain. Kept for Galatia as before.
3. **Forward the guest's choice** to the host's game and run it once there (the `CoopNexAction`
   pattern). Needed when the choice also starts machinery (an intel, a script, a one-time crisis
   factor) that must exist on the host's game. Not built yet; see "Left to do".

## How the channel works

- Both games read sector memory and character memory every 2 s. An allowed key whose value changed
  goes to the partner as `WORLD_DELTA(STORY_FLAG)`, `prev|next|expire`. The first read of a session
  is a baseline (40 keys a poll), so a partner who joins later learns what happened before.
- **The host decides, once.** The host takes a guest change only if it still holds the guest's
  `prev`; otherwise it keeps its value and answers with it. The guest takes every host value. A
  value already held is not written again, and the world ledger drops the host's echo.
- **Story missions are copied when they are over.** A `BaseHubMission` keeps its working state
  under its own prefix and removes it when it ends; its `$<id>_ref` is in sector memory while it
  runs. While a mission runs on a game, that game sends none of the mission's keys and takes none:
  a partner value waits, and is applied when the mission ends there. This stops a finished
  partner's `$pk_completed` from completing a running copy (a second reward).
- **Market and person memory (#43).** The channel also reads every economy market's memory and
  every important person's memory, and shares the keys there that belong to a story family (its
  prefixes and extra keys, the same never-shared suffixes), as `coop:story:m:<marketId>:<$key>` and
  `coop:story:q:<personId>:<$key>`; for example `$affk_bombardedColony` on the colony A Favor for
  Kanta had bombarded, with its expiry. The family's running freeze and the host's compare-and-set
  apply unchanged. Market ids and the story people's ids are gen-time, the same on both games; a
  change for a market or person the receiving game lacks is refused, never answered "absent".
  An older build refuses the two new scopes.
- Only booleans, numbers and strings travel. Mission, entity and person references never do, nor
  any key ending `_ref`, `_inProgress` or `_stage`.

## Single outcomes (copied whenever they change)

| Outcome | Keys | Set by | Read by | Choice |
| --- | --- | --- | --- | --- |
| Kanta's protection | `$player.kantaProtection`, `everHadKantaProtection`, `gavePristineNanoforgeToKanta`, `kantaBluffs` | `KantaCMD` gain/loseProtection, A Favor for Kanta | Kanta's Den rows, pirate crisis, `KantaCMD.playerHasProtection` | copy. Gaining it also aborts a pirate raid and adds a one-time crisis factor on the game where it happened; from the guest that should be forwarded (left to do) |
| Kanta's Den | `$global.didKantasDenIntro`, `gaveHamatsuToKanta` | `kdKantaFirstIntro5`, `kpHamatsuSel` | Kanta's Den rows, At the Gates | copy |
| Persean League membership | `$player.isLeagueMember`, `hasGoodPLMembershipDeal`, `leftLeagueWhenGoodDeal`, `numTimesLeftLeague`, `defeatedLeagueBlockade`, `defeatedLeaguePunEx`, `defeatedLeagueSDF` | `PerseanLeagueMembership`, League crisis | 64 rows, `EstablishedPolity`, `HA_CMD`, commission intel | copy. The membership intel, its script and the faction colour stay on the joining game; a guest join should be forwarded (left to do) |
| House Hannan | `$player.payingHouseHannan`, `agreedToPayHouseHannanAgain` | `PerseanLeagueMembership`, `GensHannanMachinations` | Hannan rows, machinations intel | copy |
| Colony-crisis deals and wins | `$player.patherAgreement` (expiring), `patherAgreementPermanent`, `defeatedPatherExpedition`, `hasTriTachDeal`, `brokeTriTachDeal`, `counterRaidedTriTach`, `defeatedTTMercAttack`, `bribedTTMercAttack`, `makeDiktatDeal`, `brokeDiktatDeal`, `defeatedDiktatAttack`, `defeatedHegemony`, `hegemonyInspectionAttempts`, `hegemonyInspectionsDefeated`, `defeatedLargePirateRaid`, `defeatedLuddicChurchExpedition`, `madeImmigrationDealWithLuddicChurch`, `brokeLuddicChurchDeal`, `excommunicatedFromChurch` | the `*HostileActivityFactor` classes, `HA_CMD`, `TriTachyonDeal` | crisis factors and their rows | copy (expiry carried) |
| Unlocks | `$player.canMakeDwellerWeapons`, `turnedInPlanetkiller`, `turnedInPlanetkillerToKnights` | `ShroudedSubstratePlugin`, PK rows | production and dialog | copy |
| Onslaught Mk.1 and the ZGR | `$global.foundOneslaught`, `gaveZGRoneslaughtAccess`, `gaveZGRdwellerData`, `gaveZGRthreatData`, `foundZGRabyssMercs`, `foundGAabyssExpedition`, `firstGlamorRotanevVisitInvite` | `mk1_exploreFirstTime`, ZGR rows | 30-odd rows | copy |
| One-off bar scenes and threads | `$global.didSDBarRaid`, `didPatherBarAssassin`, `talkedtoAdonyaAfterGAATG`, `toldSiyavongAboutAlphaSite`, `knowSiyavongIsLookingForSyZal`, `ttBriberyContactSet` | their rows | the same scenes, Siyavong | copy |

## Story missions (copied once the mission is over)

| Mission | Prefixes and extra keys | Reference | Choice |
| --- | --- | --- | --- |
| Galatia Academy chain: Intro, Intro2, Talk to Baird, Talk to Sebestyen, Kallichore, Finding Coureuse, Project Ziggurat, At the Gates, Hyperspace Oddity, Transverse Jump, and the Sebestyen jobs (BA, RR, Op, CO, VIP, DA, Data, Probe, RH) | `$gaIntro_`, `$gaIntro2`, `$gaTTB_` (+`bairdWillTalk`), `$gaTTS_`, `$gaKA_` (+`foundGargoyle`, `metArroyo`), `$gaFC_` (+`foundCoureuse`), `$gaPZ_` (+`foundHamatsu`, `bairdToldPlayerToKeepZig`, `metCallisto`), `$gaATG_` (+`murderedCloneLoke`, `numGatesScanned`), `$gaDHO_`, `$gaTJ_`, `$gaBA_`, `$gaRR_`, `$gaOp_`, `$gaCO_`, `$gaVIP_`, `$gaDA_`, `$gaData_`, `$gaProbe_`, `$gaRH_` | `$<id>_ref` | host only (unchanged), and the outcomes now reach the guest |
| Luddic Pilgrim's Path | `$lpp_` (+`jangalaProtestIncident`, `jaspisMadeOffer`) | `$lpp_ref` | copy |
| Knight Errant | `$lke` (+`angeredDardanKato`, `askedVirensToSetUpCottonMeeting`, `shotVirens`, `sedgeSmashedTea`) | `$lke_ref` | copy |
| Bornanew Files / False Idols | `$bffi_`, `$bfin_`, `$BFFI`, `$bornanew` (+`jethroName`) | `$bffi_ref` | copy |
| Lost Outpost crew (Luddic find) | `$locrlf_` | `$locrlf_ref` | copy |
| The Usurpers (Sindrian Diktat) | `$sdtu`, `$SDTU_` (+`gotHyderTrust`, `knowsMacarioThinksAndradaIrrelevant`, the `toldARC*` and `toldMUA*` keys) | `$sdtu_ref` | copy |
| Recover a Planetkiller | `$pk_`, `$pkCache` (+ the Sentinel and Diktat keys) | `$pk_ref` | copy |
| A New Hope, Sword of Eventide, A Favor for Kanta, the two secret-outpost jobs | `$anh_`, `$soe_`, `$affk_`, `$rsom_`, `$rdsm_` | `$<id>_ref` | copy |

## Not shared, and why

- **The character's own record**: `$player.met*`, ethos and Luddic-attitude answers, what the
  character said in a scene (`$player.bffi_saidHardened`, `soe_wonDuel`, ...). Each player is their
  own character; only what the faction did is the faction's. A partner meeting Kanta still gets the
  introduction.
- **Gate flags** (`$global.gatesActive`, `playerCanUseGates`, `canScanGates`): `GATE_ACTIVATED`.
- **The commission** (`$player.fcm_faction`): `COMMISSION`.
- **Items**: they land in the cargo of the player who earned them, the same as loot. **Faction
  standing**: `CoopFactionRelations`. **Contacts**: shared knowledge. **Blueprints**:
  `CoopBlueprintShare`.
- `$global.locr_*`: world-generation keys, the same on both games.

## Left to do

- **Forward guest choices that start machinery** (treatment 3): joining or leaving the Persean
  League, gaining or losing Kanta's protection, the colony-crisis deals. Today the guest's game
  runs the intel or script and the host gets only the flag, so after the guest rejoins from the
  host's save the flag is there but the intel is not. Needs a `CoopNexAction`-style rules command
  in the mod's `rules.csv` for each choice. Ask william whether to build that or keep these
  host-only like Galatia.
- **Both players running the same story mission at once**: each has their own copy; the second
  finisher's outcome waits for the first's to end and then loses to the host's. Whether to stop the
  partner starting a mission the other holds is a decision for william (it changes who may start a
  story).
- **RC9 scan** (above), and the Sindrian Diktat playthrough in co-op the issue asks for.
