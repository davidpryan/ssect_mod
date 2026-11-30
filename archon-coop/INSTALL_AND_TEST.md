# Archon coop: install and test

Two players run separate fleets in one shared faction. They share money, experience, planets and
time, and they fight together whenever either one gets into a battle. Everything below targets
**Starsector 0.98.5a-RC9**. It sits on a community RC9 port of starsector-coop (upstream pull request
#7). **None of it has been run in a live game yet.**

The starsector-coop test suite was run outside Gradle: 4,818 tests. All passed except 7. Six of
those fail the same way on the untouched original in a Linux container (Windows path checks and two
debug-bridge commands). The seventh needs an RC9-only game class the container stands in for. The
real compile against RC9's own jars happens on your machine (see the Mac quickstart).

## What you get

Each new feature is a session rule on the **Coop Options** intel page, unless the table says
otherwise. The host sets the rules. **Archon mode** turns on every shared rule at once, and it is on
by default in a new campaign; the host turns it off under Session rules on the Coop Options page
(intel screen, Coop tag, Coop Options).

| Feature | How to get it |
| --- | --- |
| Shared planets, colonies, storage (also how you swap ships), reputation, markets and clock | Already in starsector-coop |
| **Everything at once.** Wallet, experience, story points, free respec and ship recovery, the guest's quests and the host's bounties, the guest's diplomacy, and Nexerelin support, plus joint command with both players able to order every ship. Only the experimental tactical-map command stays off | *Archon mode*, on by default |
| **One wallet.** The first session adds both balances together. The host's balance is written to both games every 15 seconds, so they never drift. Storage fees are charged once, month-end debt is carried by the host only, and a fleet wipe's 20% loss comes out of the wallet once | Turn on *Shared treasury (one wallet)* |
| **Level up together.** Every experience gain is shared. The first session brings whoever is behind up to the one ahead. Your officers get their share from your partner's battles | Turn on *Shared experience (level up together)* |
| **One story point pool.** Gained or spent on either side, it counts for both. The first session keeps the higher pool | Turn on *Shared story points* |
| **Free skill respec.** Respec on the Character screen; the story point comes back. Each player picks their own skills | Turn on *Free skill respec* |
| **Get your ships back.** Ships you lost in your partner's battle get vanilla's recovery chance and are offered back in a dialog, damaged and possibly with D-mods, as after your own battle | Turn on *Recover ships lost in your partner's battles* |
| **Give ships or send cargo** straight to your partner. Ships keep their fit, D-mods and damage; officers stay with you. When it is greyed out, its tooltip says why | Ability bar: *Partner Exchange* |
| **Your own fits in joint battles.** Your ships fight in your partner's battle with your weapons and hullmods, not stock | Automatic while *Fight Alongside* is on |
| **Fight together.** Your fleet joins your partner's battles as allies | Ability bar: *Fight Alongside* |
| **Jump to your partner.** One press puts your fleet right beside your partner's, in another system or across hyperspace, for free. Not during a battle, dialog or menu; recharges in a day | Ability bar: *Teleport to Partner* |
| **Know where your partner is.** A line under the status line says where they are, what they are doing and how many ships they have; an arrow at the screen edge points at them when they are off screen or in another system; *Coop Partner* under Intel shows them on the map with their recent moves; the feed says when they arrive in your system or leave it | On by default; four switches under Your preferences on the Coop Options page |
| **Stay close.** Your fleet keeps pace behind your partner's fleet and parks beside them when they stop. Click to steer yourself; following waits while you stay within range and picks up once you leave it | Ability bar: *Follow Partner*. Distance: the *Follow distance* setting (100 to 2000) |
| **Fly your own flagship** in your partner's battle, over Parsec or Steam Remote Play, with Cooperative Combat's player 2 keys | Install the Cooperative Combat fork. In LunaLib's Player 2 tab, turn on *Partner ships only* and *Auto-pilot my flagship* |
| **Command ships** in your partner's battle with hotkeys: hold Right Ctrl or Right Option and press your own Cooperative Combat keys (Mac keys on a Mac) (Fire = engage, Decelerate = escort, Pilot Next Ship = deploy the next ship), or from your own tactical map, offered when the battle starts. Orders cost no command points | *Partner commands own ships in battle*: `OWN_SHIPS` (your ships only) or `CO_ADMIRALS` (every ship, the Archon mode default) |
| A full retreat ordered by the fighting player pulls back both fleets | On with joint command (`coop.joint.sharedFullRetreat`) |
| Both PCs must load the same content. A changed ship, weapon or faction file is refused at connect with a line naming what differs | Always on |
| **Nexerelin.** Both players run Nexerelin; the host runs the war and the guest sees who owns each market, its size and new NPC colonies within seconds. A market the guest invades for the player is kept. Either player can take every Nexerelin action (alliances, colony deals, autonomy, fleet requests, agents, the commission); the host's game carries it out once. Needs the same Nexerelin version and settings on both | Turn on *Nexerelin support (share market owners)* before the first session. Use Nexerelin 0.12.3 (the build for Starsector 0.98.5a) |
| **Quests and bounties on both games.** The guest can take its own contact missions and MagicLib bounties and finish them, sees the host's person bounties, and either player's kill of a host bounty pays once | On with *Archon mode*; also its own switch, *Guest's own quests and bounties* |
| **See each other's missions.** Every mission, bounty, commission and story step either player takes shows on the other's intel screen within seconds, in the same words, and completes, fails or expires there when it does. The reward is paid once. The guest's battles count for the host's system bounties, commission, contact bounties, bases and mission targets, which show as hostile on the guest's map. Story fights are started by whoever holds the story; delivering, talking and raiding stay with whoever took the job. If you both take the same job, the second copy is handed back with no penalty | On with *Archon mode*; also its own switch, *Shared missions and bounties* |
| Experimental: the fighting player orders your ships from the tactical map | *Joint command in battle (experimental)*. Leave it off unless the probe shows it works |

Whoever fought gets the loot screen. With the shared treasury on, credits go into the one wallet.
Items can be handed over afterwards through shared storage.

## Files here

| File | What it is |
| --- | --- |
| `MAC_QUICKSTART.md` | Build, install and a two-window smoke test on a Mac, with one script |
| `WINDOWS_QUICKSTART.md` | A partner's Windows PC: install the host Mac's pack with `windows/coop-win.bat`, Tailscale, the host's address |
| `starsector-coop-archon.bundle` | Older copy for Starsector 0.98a-RC8 (branch `archon/shared-treasury-coopcombat` on AyoKeito/starsector-coop `18d93b9`). The current code is in github.com/whryan/ssect_mod |
| `starsector-coop-patch/*.patch` | The same changes as 28 patches |
| `coopcombat-partner-pilot.bundle`, `coopcombat-patch/` | The Cooperative Combat fork (branch `coop-partner-pilot`), on top of NickWWest/starsectorcoopcombat `734daac` |
| `joint-command/` | The joint-command add-on's own docs, verifier and open questions. The code is already merged into the branch above |
| `research/API_REFERENCE.md` | Every game call checked against the API source, with line links |
| `research/NEXERELIN_COMPAT.md` | Nexerelin support design and limits. The code is merged into the main bundle |
| `research/GUEST_PARITY.md` | The guest's own quests, faction moves and the host's bounties: what works and what is left |
| `features/shared-bounties/` | The host's bounties on the guest: merged into `starsector-coop/` (the patch and bundle stay here for reference) |

## Build (needs a Starsector 0.98.5a-RC9 install)

On a Mac, follow `MAC_QUICKSTART.md` instead; its script does all four steps. A Windows PC playing
with a Mac host needs no build: it installs the Mac's pack (`WINDOWS_QUICKSTART.md`).

1. Clone `https://github.com/whryan/ssect_mod`. The mod is in `starsector-coop/`; the RC9 branch on
   its own is `archon/rc9` there.
2. Build and test: `gradlew clean test build -PstarsectorCore=<your starsector-core folder>`. Expect
   all green. The 6 Linux-only failures should pass on Windows.
3. The Cooperative Combat fork is in `cooperative-combat/` of the same repo. Compile it with every
   jar in `starsector-core` plus LunaLib's jar on the classpath (it uses two engine classes outside
   the API). Pack the output into `jars/StarSectorCoOpCombat.jar`, and copy `text/*` to the mod
   folder's root next to `data/`, `graphics/` and `jars/`.
4. Both players install the same four mods: starsector-coop, the Cooperative Combat fork, LunaLib
   and LazyLib (LunaLib needs it; without it the game stops at load with
   `kotlin/jvm/internal/Intrinsics`). With Nexerelin, add MagicLib. Both mod lists must match, or the
   connect is refused. For Nexerelin, both also install Nexerelin 0.12.3 from the same archive, with the same
   settings. *Nexerelin support* is on through *Archon mode*; if the host turned Archon mode off, turn
   *Nexerelin support* on before the first session.

## Test plan (one or two evenings, two players)

| # | Do this | Pass | Fail |
| --- | --- | --- | --- |
| 1 | Build step 2 | All tests green | Any failure |
| 2 | Host turns on *Shared treasury*; both check credits | Both show the sum of the two balances | Different numbers |
| 3 | Each player buys and sells, then waits 15 seconds | Wallets match | They still differ after 15 seconds |
| 4 | Save, quit, reload both games and reconnect | Balances unchanged, no second merge | Money doubles |
| 5 | Let a month pass with something in storage | Storage fee charged once; the guest's log says `refunded this side's storage fee` | Charged twice |
| 6 | Host turns on *Shared experience*; the lower-level player checks their level | It matches the higher player's | No change |
| 7 | One player wins a battle | Both gain the same XP and level together | Only one gains |
| 8 | Partner turns on *Fight Alongside* and *Follow Partner*; host flies around, then stops | The partner's fleet trails a short way behind at an even pace, slows and parks once when the host stops, and a click lets them steer | It never follows, surges and brakes while the host flies straight, or the click is ignored |
| 9 | Host engages with the partner close by | Banner says the partner's fleet joined; the partner sees the stream hint | No banner |
| 10 | Partner, on Parsec, presses Pilot Next Ship | They fly their own flagship (automatically, if that option is on) | Keys do nothing |
| 11 | *Archon mode* on, with *Partner commands own ships* at `CO_ADMIRALS` (both defaults); partner holds Right Ctrl (Right Option on a Mac) and presses Numpad 5, then Numpad 0, then Insert (on a Mac: M, ;, N); host holds the modifier and presses Home (8 on a Mac) | Partner's wingmen escort, then engage, then the next ship deploys; on Home or 8 the partner's ships near the host escort the host. Fire without the modifier just fires | `refused` in the log, or the partner's own ship also slows or fires |
| 12 | Finish a joint battle in which partner officers fought | The partner's log says `Coop partner officer XP: ... gained N XP` | No such line |
| 13 | With *Recover ships* on, the partner loses a ship | A dialog offers it back, and it returns damaged | No dialog |
| 14 | Fight a battle with no partner nearby | Everything plays as before | Anything new appears |
| 15 | Host turns on *Archon mode* only | Every shared rule reads on in Coop Options | Any stays off |
| 16 | *Shared story points* on: one player spends a point, then you both level up | Both pools drop by one, then rise by one | Rise by two, or only one side changes |
| 17 | *Free skill respec* on: respec on the Character screen | Story points unchanged a moment later; log says `Coop free respec` | Point stays spent |
| 18 | *Partner Exchange*: give a refitted, damaged ship, then send 100 supplies | Partner gets the same fit, D-mods and damage, and the supplies; your officer is unassigned | Stock ship, or nothing arrives |
| 19 | *Fight Alongside* on, refit a ship, wait 10 s, fight a joint battle | The fighter sees your fit on that ship | Stock loadout |
| 20 | Partner opens the tactical map offered at battle start and gives an order | The ship obeys on the fighter's screen | `Waiting for the battle...` never clears |
| 21 | Nexerelin 0.12.3 on both, *Nexerelin support* on, connect | Guest log: `Coop guest Nexerelin pass removed` | No such line, or a Nexerelin invasion or mining fleet spawns near the guest only |
| 22 | Wait for (or console-trigger) a Nexerelin invasion that takes an NPC market, then save, quit and reconnect | The guest's map shows the new owner within 5 s; the reconnect is accepted | Owners differ, or the reconnect is refused with a fingerprint mismatch |
| 23 | Guest invades a market for the player | Host gets the market too, and both show the same size | Host keeps the old owner, or the log says `refused guest market owner` |
| 24 | Guest attacks an NPC fleet with a second NPC fleet nearby | One enemy fleet in the battle; guest log `put mirror ... back out` | Both fleets fight, then the second is back whole afterwards |
| 25 | Nexerelin on, *Archon mode* and *Nexerelin support* both off | Host sees one warning line per session | No warning |
| 26 | Guest reloads a save from before its first wallet merge, then connects | Host log `refused a second first-session merge`; within 15 s the guest's wallet equals the host's | Money doubles |
| 27 | One player reloads a save a battle behind, then connects | `caught up by` in that player's log; XP totals equal | Totals stay apart |
| 28 | Give a ship with an AI core aboard | The core is in the giver's cargo | The core is gone |
| 29 | The partner's officered ship fights in your battle | `sent shares for N partner officer(s)` here, `gained ... XP in the partner's battle` there | No such lines |
| 30 | Leave a recovery offer unanswered and load a different save | No offer there; log `dropped 1 unanswered ship(s) from the previous game` | The offer appears in the other save |
| 31 | Shared treasury on: let a month end while both trade (RC9 changed crew and officer pay) | Wallets still match after the month end; storage fee charged once | Wallets differ |
| 32 | *Guest's own quests and bounties* on, and the host has a person bounty on its intel screen | Within a few seconds the guest's intel screen shows "Personal Bounty - <name>" with the host's reward, days left and hideout; host log `Coop sent BOUNTY_SET` | Nothing on the guest |
| 33 | Guest flies to that target while the host is somewhere else | The target is hostile on the guest's map and the guest can attack it | It shows as neutral and cannot be engaged |
| 34 | Guest kills the target, *Shared treasury* on | Host log `Coop bounty paid for the partner's kill`; both wallets rise by the reward once; both intel screens say "Bounty Completed" | No payment, paid twice, or "Bounty Ended" |
| 35 | Same with *Shared treasury* off, on the next bounty | The guest's credits rise by the reward and the host's do not; guest message `Bounty payout` | The host is paid, or nobody is |
| 36 | Host kills a bounty itself | Paid once; the guest's entry turns to "Bounty Completed" | Paid twice, or the guest's entry stays |
| 37 | Host turns *Guest's own quests and bounties* off mid-session | The guest's bounty entries disappear within a few seconds | They stay |
| 38 | Host in one system, guest in another; the guest presses *Teleport to Partner* | A jump animation, then the guest's fleet sits right beside the host's (behind it if it was moving); the host's feed says "Your partner is jumping to you"; the button recharges for a day | Nothing happens, the guest lands far away or on a planet, or two copies of a fleet show |
| 39 | Both in hyperspace far apart; the host presses it | The host's fleet appears beside the guest's at once and stays there; the guest sees it arrive within a second | It flies back toward where it was |
| 40 | One player opens a market (or is in a battle); the other presses it | Refused with "Your partner is in a dialog or menu" (or "in a battle"); nothing moves; the button is ready again at once | A jump happens, or the button stays on cooldown |
| 41 | Fly apart in one system, then the guest jumps to another; watch the line under the status line and the screen edge in both windows | `Partner <name> · <system>, 3.1k su NE · N ships`, then the other system and light years; a blue arrow on the edge points at the partner while they are off screen, labelled with the distance | No partner line, a wrong direction, or the arrow stays on screen while the partner is in view |
| 42 | The guest flies back into the host's system; then attacks something; then docks | Host feed `Coop: <name> arrived in <system>.`; the line turns orange and reads `fighting ...`; then `at <market>` | No feed line, or the line never says the battle |
| 43 | Intel (`E`), Coop, *Coop Partner* | The map shows the partner with an arrow from you; Where / Doing / Fleet lines and a Recent list with dates | The entry is missing during a session |
| M1 | Host takes a contact mission (a delivery) | Within a few seconds the guest's intel screen shows it under Missions with the host's title, deadline and reward, marked "Your partner's mission"; host log `Coop sent MISSION_SET` | Nothing on the guest |
| M2 | Guest takes a contact mission | The same on the host's intel screen | Nothing on the host |
| M3 | Host finishes that delivery | The guest's entry says "Completed by your partner", once, then fades; the reward lands once | The entry stays active, or the reward lands twice |
| M4 | A system bounty is up (Intel, Bounties); the guest kills two pirate ships in that system while the host is elsewhere | Host log `Coop credited the partner's battle to the host's missions` with `paid=` above 0; with *Shared treasury* on both wallets rise once; with it off only the guest's do | No payment, or paid twice |
| M5 | Host holds a commission; the guest kills ships of the commission's enemy | The host's commission pays for them as for its own kills; the guest sees the commission entry | No payment |
| M6 | Host takes a contact bounty; the guest kills the target | The bounty reads completed on both and pays once | It reads failed, or pays twice |
| M7 | A contact bounty on a station, or a pirate base; the guest destroys the station | The bounty pays once on the host (`despawned=1` in the credit line) | No payment |
| M8 | A host mission target in the guest's system, from a faction the guest is not at war with | The guest's map shows it hostile and the guest can attack it | It shows neutral and cannot be engaged |
| M9 | Host is on a Galatia Academy or Askonia step with a fight; the guest tries to engage that fleet | Refused with a line about the partner's story; the host engages, the guest joins with *Fight Alongside*, and the scene plays on the host | The guest's battle starts, or the step never advances |
| M10 | Both take the same job from the same contact, one after the other | The second player gets the handed-back line and loses no standing; the first keeps it | Both hold it, or both lose it |
| M11 | Nexerelin or MagicLib on both: host takes one of their bounties; the guest kills the target | It pays once on the host | No payment (send the log line with `paid=0`) |
| M12 | Host turns *Shared missions and bounties* off mid-session, then the guest saves and reloads | The partner's entries go within a few seconds; the reload is clean with none left | They stay, or the load fails |
| NX1 | Nexerelin on both: start a new co-op game on each with Nexerelin's new-game screens, then connect | It connects; if it is refused, the reason names the Nexerelin settings that differ (`Nexerelin new-game settings differ: ...`) | Refused with only two fingerprint hashes |
| NX2 | Both pick the same Nexerelin faction start (for example Hegemony) | The guest's feed says its own commission was ended; one commission entry, on the host; one salary a month | Two salaries, or a commission entry on the guest |
| NX3 | Guest talks to a faction official and accepts a commission; later resigns it | The dialog says `Co-op: sent to the host's game...`; the host's intel gets the commission and the guest's military market opens; resigning asks Yes or No, then both lose it | Nothing reaches the host, or two commissions (two salaries) |
| NX4 | Guest wins its first battle of the campaign | Shared story points rise once for Nexerelin's "first battle" milestone | They rise twice |
| NX5 | Guest hires an agent and orders sabotage at an NPC market; let time pass until it succeeds | The industry shows disrupted on both games; host log `Coop ran the guest's Nexerelin action agent.sabotage ... ok=true` | Disrupted on the guest only |
| NX6 | Guest forms an alliance with an NPC faction at its market (Nexerelin's diplomacy options) | Within about 2 s the guest's feed `Partner's game (Nexerelin): formed ...`; both games' alliance intel lists the same members | The alliance shows on one game only |
| NX7 | Guest buys an NPC colony, then grants autonomy to one of the player's colonies | Credits leave once; both games show the bought colony as governed and the other as autonomous | Paid twice, or the games differ |
| NX8 | Guest requests a raid fleet from its own colony | Guest feed `... a raid fleet of N points is organizing at ...`; the host's game launches it once and the guest sees it on the map; credits leave once | Two fleets, or none |
| NX9 | Guest buys a stabilization package at its own colony | Stability rises on both games' copy of the colony; credits leave once | It rises on one game only |
| NX10 | Guest creates a task group at a military base with two ships, then disbands it from its intel entry | One group on both intel screens; after Disband its ships are back in the guest's fleet once | Two groups, none, or ships lost or doubled |

If something fails, send back `starsector-core/starsector.log` from both machines. Search it for
`shared treasury`, `shared XP`, `shared story points`, `free respec`, `gift`, `FLEET_REFIT`,
`partner officer XP`, `Coop recovery`, `partner flagship`, `joint`, `follow`, `market owner`,
`NPC market`, `Nexerelin`, `put mirror`, `BOUNTY_SET`, `partner's kill`, `teleport`, `MISSION_SET` and
`partner's battle`.

The joint-command probe answers nine engine questions in one battle. Turn it on with
`-Dcoop.joint.probe=read,order` on the fighting machine. See `docs/JOINT_COMMAND.md`, "Live checks".

## Known limits

- The recovery offer is gone if you reload before answering it.
- A gift the partner can't take (full hold, no fleet) is retried for about 5 seconds, then sent back. If the session ends first, it returns to the giver. A gift can still be lost if both games crash in the same second.
- The free respec spots a respec by skill levels dropping; if vanilla applies a respec differently,
  test 17 fails and the point stays spent.
- Two purchases in the same instant can take the wallet below zero for a moment.
- With Nexerelin, play the campaign only together: a host that plays alone moves markets the guest's
  save lacks, and the reconnect is refused. Nexerelin's intel and NPC-built industries stay
  on the host; respawn bases and the player outpost are not copied.
- With Nexerelin, use the same new-game settings on both computers. Nexerelin remembers each
  computer's last choices, so check them (random sector or Corvus, number of systems, factions,
  starting faction, hard mode, quest skips) before the first session. Either player can take every
  Nexerelin action; the guest's is carried out on the host's game, so its intel shows there.
- Cooperative Combat's shared-screen limits still apply: one camera on the fighting player,
  forward-only aiming and AI-aimed shields.

## Licences

starsector-coop is CC BY-NC 4.0 (AyoKeito): fine to modify and share non-commercially, with credit.
Cooperative Combat is MIT (Nick XR). Both credits are kept in the changed files.
