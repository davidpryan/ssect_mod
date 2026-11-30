# What is and is not shared

Two Starsector installs, each running its own copy of the game engine, kept in agreement by messages
over the network. The host's engine is the authority. This page lists deliberate differences from
solo play and the preview features that still need in-game checking.

## The short list

- **Whoever is engaged fights the battle, and the other can fly a ship in it.** With Cooperative
  Combat enabled on the fighting game, the other player gets a prompt to fly one ship of that
  battle from their own game, wherever their fleet is (Join any battle, below). With Fight Alongside
  on, your fleet can also join your partner's fight as an AI ally, with real losses.
- **Ambient world synchronization is a preview.** Host slipstreams, floating hyperspace wrecks,
  supported abyssal encounters, lights and storm phases now reach the guest. Matching visuals and
  the full range of native storm effects still need in-game checking.
- **Sensor ghosts stay local.** The guest runs a restricted cosmetic subset; the host's ghosts are
  not mirrored. Star-corona and pulsar flares also remain local.
- **The Galatia Academy chain is the host's.** The mod removes the guest's entry points.
  Contacts are shared while the host's **Shared contacts** rule is on (the default on the Archon
  track). With the host's **Shared missions and bounties** option, each of you sees the other's
  missions, bounties and story steps, and the guest's battles count for the host's; every reward is
  paid once. With **Guest's own quests and bounties**, the guest's quest and bounty fleets survive and
  the host sees them, and either kill pays the host's person bounties.
- **Partner Exchange moves ships and cargo between you.** It is on the ability bar. With Archon
  mode on you share one wallet, so there are no credits to send; with separate wallets, credits go
  through a row on the Coop Options page.
- **The host's save is the campaign.** The guest's save is co-op material and needs the mod and a
  host to be worth loading.
- **Rejoin by loading the co-op save,** never by starting a New Game on the same seed.
- **Turn the mod off for solo campaigns.** With it enabled the game is under co-op rules whether or
  not a session exists.
- **One guest.** Traffic is plaintext; the lobby password is a gate, not encryption.

---

## Battles

**Whoever gets engaged fights the battle** on their own game, as normal. Your partner's campaign is
paused for the duration; their own screens still open while they wait.

**Join any battle: fly a ship in your partner's fight.** When your partner starts a battle, your game
offers to let you fly one ship of it, whether or not your fleet is there: one of your own ships when
your fleet is in the battle, one of your partner's ships on the field, or a reserve deployed for you
while there are deployment points left. Never the ship your partner flies or their flagship. You fly
it as Cooperative Combat's player 2, from your own game: **Watch and fly** shows your partner's
screen inside your game (beta), and **Fly it from here (battle view)** draws the battle with your own
camera. Parsec, Steam Remote Play or one shared keyboard work too. If your ship is lost, the list
comes back; **Stop flying** hands it back to the AI, and **Not this battle** puts the offer away until
the next one. Your partner is not asked; their screen says which ship you now fly. This needs
Cooperative Combat enabled on the game that is fighting: without it there is no offer, and that
game's log says why. If your connection drops while you fly, your partner's battle pauses once and
says so. Details are in `docs/ARCHON_TRACK.md`, "Join any battle".

**Your fleet can join as an AI ally.** The **Fight Alongside** toggle on your ability bar decides it:
off, your fleet is a mirror on your partner's screen and nothing pulls it in; on, your partner's
encounters pull it in the way a friendly patrol is pulled in, within the same 700 unit radius. The
fleet AI runs your ships and deploys what it wants, your flagship included, except a ship you fly
yourself through Join any battle. Your ships fight with their real loadouts.

**The ally joins only against a side your fleet is already hostile to.** This is vanilla's rule for
allies, not a co-op restriction: a player-faction fleet under AI control wants no part of a fight
against someone it is not hostile to. If your partner opens on a neutral independent trader, the
fight is solo even with your fleet next to it and the toggle on.

**Orders for your ships.** With joint command on (`coop.joint.mode`, Co-admirals with Archon mode on),
the player who joined can order their own ships during the fight: with the order modifier (Right
Ctrl, or Right Option on a Mac) and their Cooperative Combat keys, or, when their fleet is in the
battle, on their own copy of the tactical map, offered once per battle. The fighting player can order the
partner's ships with the same modifier. `docs/JOINT_COMMAND.md` has the keys and what still needs
checking in a game.

**Losses are real, and you are offered them back.** Ships destroyed in your partner's battle are
removed from your fleet, and the hull and CR the fight left your survivors at are written onto your
real ships. You get a line naming what you lost. With Archon mode on (`coop.allyRecovery`), you are
then offered the lost ships back, as vanilla offers recovery after your own battle: one at a time,
**Recover all** or **Leave them**, with vanilla's own check of which hulls can be recovered and its
D-mods.

**The pilot keeps the spoils.** Salvage, loot and the recovery of enemy ships go to the player who
fought, as vanilla does for a battle with allies. With Archon mode on, experience and credits are
shared anyway, and your officers get the share of battle experience vanilla would have given them as
the fighting player's own.

**Your partner gets a banner**, one when a battle starts, one when it ends, and one more if their
fleet was in it.

## Saves

The host's save is the campaign. It carries the world, the colonies, the markets, and a record of
what the guest owned as of the last time the guest reported in.

The guest's save is co-op material only. It is not a solo campaign you can load later: the scripts
that generate the world are not in it, so opening it without a host is unsupported.

Both saves need the mod. Once a campaign has been played in co-op it cannot be loaded without the
mod enabled.

**Rejoining is by loading the co-op autosave, not by starting a New Game.** The mod writes a
coordinated autosave carrying the campaign's id. A fresh campaign on the same seed is refused,
because the host's campaign is already in flight and a brand new one is not it. There is an override
for the case where the guest's save is genuinely gone, and it costs the guest everything they had.

The launcher names the save to load, down to the character, the level, the save time and the folder,
so two campaigns' autosaves cannot be confused. Load a save from a different campaign, or one that
has never been in a co-op session, and the mod says so in game and names the right one; it is a
warning you close, not a refusal.

**Both of you load the newest pair.** Every host save makes the guest's game save at the same moment,
and both files carry the same pair tag. When you connect, the two tags are compared. If one of you
loaded an older save, both of you get a message once the lobby closes, saying whose save is older,
by game date, and which save to load. It is a warning: carry on and the world, the wallet and your
standings follow the host's game, the guest's clock follows the host's (it jumps forward when
behind, and runs slow when ahead, never backwards), and the guest's own fleet keeps what its save
had. When the gap changed a planet's owner or a colony's size, the
connection is refused instead, with "Your save and the host's save are from different points in this
campaign." and the save to load; it never tells you to start over. Saves from before this check carry
no tag, so they are not judged.

**A crash costs at most about ten minutes.** Every 10 minutes of play the host's game autosaves and
the guest's game saves the matching copy (the co-op safety save). Any save restarts that count. It
waits while a screen is open or either of you is in a battle, and a paused game whose date has not
moved is not saved again. The host sets the interval, or turns it off with 0, as "Co-op safety save
every" on the Coop Options page (`coop.safetySaveMinutes`). The game's own autosave (30 minutes by
default) still runs as well; the guest can set it longer than the safety save, or off, so its own
saves do not push the matching copies out of the three autosave slots.

**A check once a minute.** While you play, the host's game sends a short fingerprint of what you
share: relations between factions, your standings, the shared wallet, experience and story points,
and planet owners and colony sizes. If the guest's game differs two checks in a row, the host sends
that part over again in full. If it still differs after three tries, both of you are told once which
part disagrees, and told again when it is back in step. Relations between factions are also sent in
full at the start of every session, so a war one save had and the other did not cannot outlive the
first minute.

**A mod update can end a campaign in progress.** Save compatibility across releases is not promised,
because the co-op state written into a save is versioned with the code that wrote it. Unless a
release note says a save carries over, finish a campaign on the build you started it on. And update
together either way: the handshake compares the git commit baked into the jar, so one of you
updating alone refuses the session with `COOP-MODS`.

## Nexerelin

Nexerelin works only with the host's **Nexerelin support** option on (`coop.nexerelinCompat`, Archon
track). Archon mode, on in a new campaign, turns it on; with Archon mode off, turn it on yourself
before the first session. With it on, the host runs the war: invasions, diplomacy,
rebellions, colony expeditions and market growth happen on the host, and the guest sees their results
(who owns each market, how big it is, new NPC colonies, faction relations) within a few seconds. A
market the guest invades for the player's faction is kept. Without the option, the first market
Nexerelin moves ends the campaign for the guest: the next reconnect is refused.

**The guest's own diplomacy** needs the host's **Guest's faction relation changes count** option as
well (`coop.guestFactionActions`), which Archon mode also turns on. With it on, a relation change the guest's game makes between two
NPC factions (a Nexerelin agent raising or lowering relations, a peace or ceasefire the guest
brokered, a mod quest's outcome) goes to the host, which applies it and sends the result to both of
you, within a couple of seconds. Changes to your own faction's standing already travel this way
without the option.

**Either of you can take every Nexerelin action.** On the guest, joining or forming an alliance,
buying, ceding or handing over a colony, autonomy, a fleet request and a commission are sent to the
host's game, which carries them out once for both of you; the result reaches the guest's feed in a
moment. A stabilization package, a donated administrator and an agent's market action (unrest,
sabotage, destroyed stocks, a rebellion, a disrupted Pather cell) run on the guest's game and are
applied to the host's market too. A task group is built in Nexerelin's own screen on the guest and
runs on the host's game; the guest gives it orders or disbands it (its ships join the guest's fleet)
from its intel entry. Reviving its lost ships and reconfiguring it stay in Nexerelin's menus on the
host's game.

Things that stay the host's alone: Nexerelin's intel entries (including those for the guest's own
fleet requests, colony purchases and alliances), NPC agent actions and industries an NPC builds
after founding a colony. Respawn bases and the player outpost are not copied.
Use Nexerelin 0.12.3, the release for Starsector 0.98.5a, and start a Normal campaign (co-op refuses
Survival). Both players need the same Nexerelin version and the same Nexerelin settings; the handshake checks the
version but not the settings. Play the campaign only together: a host that plays alone moves markets
the guest's save does not have.

## Playing alone

Turn the mod off for solo campaigns. With it enabled the game is under co-op rules whether or not a
session exists, and three of those are visible immediately:

- Difficulty is forced to Normal and the difficulty question is never asked.
- The tutorial is skipped. The vanilla tutorial rewrites Galatia system state, which would pull two
  seed-locked campaigns apart.
- The career list has a sixth entry, "COOP TEST", that starts you in a Ziggurat with a million
  credits. It exists so a test session has something worth fighting over.

## Fast-forward

Fast-forward works for both of you and both clocks move together. Either player's fast-forward key
sets the speed for both games, and the last press wins. Each of you keeps your own feel for the key:
with vanilla's "speed up time is a toggle" ticked, Shift is a tap; without it (the vanilla default),
time runs fast while you hold Shift and stops when you let go, and switching to another window
counts as letting go. The campaign speed multiplier is forced to 2, the engine default, on both
sides for the session, so a `campaignSpeedupMult` you raised in `settings.json` does not apply while
you are playing together.

Underneath, the mod switches Starsector to toggle mode for the session and puts back your own toggle
setting and speed multiplier when it ends, including when you leave the campaign mid-session (exit to
menu, load another save). One edge remains: opening the vanilla settings menu during a session and
clicking apply writes the forced toggle value into your settings file. It breaks nothing, and it
explains a "my Shift became a toggle" surprise.

## While your partner is in a menu

**Your own screens do not stop your partner's game.** The intel screen, the map, cargo, the fleet,
refit, the character screen, the codex, the game menu, small popups and a jump point's dialog stay
on your game: your partner's world keeps running while you read them. (A save still stops the saving
game while it writes, and a host save makes the guest's game save too.)

**Dialogs, markets, the colony screen, battles and the pause key stop both games.** Time stops for
both of you while either of you is docked at a market, talks to a planet, a derelict, a fleet or a
station, manages a colony, fights, or presses pause. A market is traded against the stock it had
when it opened, so the world cannot move underneath it. The one waiting is not locked out of their
own game, though: their own screens still open, so they can plan, sort cargo or read intel. Only
clicks on the campaign map itself are held, so their fleet does not set off, and a feed line says
what their partner is doing. Under `Partner menus and the pause` on Coop Options the host can change
which screens and dialogs pause both games; a market, a battle and the pause key always do.
`docs/PAUSE_SITUATIONS.md` lists every case.

**Two of you can be docked at one market.** While your partner is docked at a market that is not
hostile to you, press Teleport to Partner: your fleet lands beside the station and docks there too.
You can both read the dialog, visit the bar and take missions at the same time. The shop (trade,
buying and selling ships, refit at the dock) serves one of you at a time. The second to open it is
sent back to the dock with a line naming who has it, and the trade options stay greyed until they
step away; then your copy of the stock is refreshed, so what they bought is gone. The host can turn
this off with `Two players at one station` in the Archon mode section of Coop Options, and then the
second player waits outside as before. Hiring from the comm directory also serves one of you at a
time: while your partner is talking to someone for hire, your hire options stay greyed with a line
saying so, and someone they hire is gone from your list too.

What it does not cover: a hidden base, a market hostile to you and colony management still take one
player at a time, and Teleport to Partner while your partner is in any other dialog or menu is still
refused. If a shared station turns hostile while you are both docked (one of you raids it or starts a
fight there), the other is undocked with a line saying who started it.

**You can listen in on your partner's conversation.** When your partner starts talking to someone
(a bar visit, a contact, a mission, a market, a fleet), your feed says so; press **L** on the
campaign map to open a live copy of it. You see the text as it comes, who they are talking to, their
options and which one they pick. Only your partner can choose: click an option in the copy to
suggest it, and it flashes on their screen. Stop listening (or Escape) closes the copy; it also
closes by itself when the conversation ends or your partner goes into battle. The host can turn this
off with `Listen in on partner conversations`, and you can move the key with `Listen in key`, both on
Coop Options. Its limits: some dialogs do not show the moment of a pick, only what comes after it;
coloured words inside a paragraph show in the paragraph's colour; you cannot see what your partner
hovers over; and a very long conversation shows only its last 80 paragraphs.

**You can look at your partner's cargo and ships, but not take from them.** The Coop Partner intel
entry lists their fuel, supplies, crew, marines and cargo space and shows their cargo and ships, and
Partner Exchange has View partner's ships and View partner's cargo. These are copies: to move
something, its owner sends it with Partner Exchange. You can ask for an item by picking it in your
partner's cargo screen; your partner chooses to send it or say no, and nothing moves until they do.
The cargo list is at most a few seconds old (the intel entry says how old) and at most 400 stacks
long. Their officers without a ship and their station storage show too, as their game last saw
them (storage up to half a minute old); storage at abandoned stations does not show. The host can
turn this off with `See your partner's cargo and ships` on Coop Options.

---

## Shared, per-player, and neither

**Shared.** Host-owned campaign state: NPC fleets, markets and their stock, colonies and their
industries, survey levels, explored ruins, salvaged wrecks, guardians beaten at a salvage site, a
repaired hypershunt or opened cryosleeper (and the colony bonus it gives), faction reputation, and
the campaign clock. Markets share four counters, not one: the open market, the black market, the military
submarket and the storage locker. On the Archon track, with Archon mode on, its rules also share the
abilities either of you learns, the systems and discoveries either explores, one hyperspace
topography survey, the faction's name, flag and colours, the fleet doctrine and contacts; each has
its own switch on the Coop Options page.

**Per-player.** Your fleet, your cargo, your officers and which skills you pick. On the Archon track
with Archon mode on (the default in a new campaign) your credits, experience level and story points
are shared; with it off they are yours alone, and the Coop Options page's Send credits row is the only
thing that moves money between you. The player who salvages keeps the loot; consuming a shared wreck
removes it from the other map. Survey data stays with the player who performed the survey.

**The faction you run together.** With Archon mode on, the rest of the player faction is one for
both of you as well: the blueprints you know (and the priorities and auto-enable switches on the
Doctrine and Blueprints screen), the ship designs you save on the refit screen, the custom production
order book, and the colony administrators. Either of you can learn, save, order, hire, let go or
assign, and the other's game follows within a few seconds. Each has its own switch under Archon mode
on the Coop Options page. Custom production is made once, by the host's game, at the month's end, and
paid once from the shared wallet (with separate wallets the host pays for the whole order); the
production report appears only on the host's screen. Administrators' salaries are paid once between
you. Sharing never takes a blueprint away: once either of you knows one, both do. The refit screen's
recently-removed list and the autofit settings stay your own.

**Neither, in this release.** A mission runs on the game of whoever took it, and each game offers its
own missions (with **Shared contacts** on you both have the contact, but not the same offers). The
guest's game posts no person bounties or system bounties of its own; the scripts that generate them
are among the ones held back so they do not spawn a second copy of the host's world. With the options
below on, the guest sees the host's instead and its kills in them pay.

**The guest's own quests and bounties** need the host's option of that name (`coop.guestQuests`,
Archon track), which Archon mode turns on in a new campaign. Without it the guest's game removes every NPC fleet the host did not send it, a
quarter of a second after it appears, and that includes the target of a contact mission or a mod's
bounty, so those quests cannot be finished on the guest. With it on, a fleet the guest's own mission
spawns is kept: one marked mission-important (vanilla missions, MagicLib bounties and most mod quests
do this), one a bounty or quest intel is watching, or one a mod opted in. The guest flies to it and
fights it on its own game, and the quest pays the guest as it would solo. The host sees that fleet on
its map, labelled as the partner's quest, but cannot engage it; to help, turn on Fight Alongside and
join the guest's battle. Ordinary traffic, patrols and raiders the guest's game makes are still
removed.

The same option shares the host's person bounties. They appear on the guest's intel screen with the
host's reward, deadline and hideout, and the target shows as hostile on the guest's map while the
guest is in its system. Whoever kills it, the bounty is paid once: into the shared wallet when credits
are shared, and to the guest alone when they are not (the host's credits do not move). The host's
reputation changes as it would if the host had made the kill. If the target fleet has two ships of
the same hull, kill the one the target is flying; killing the other one is not the kill.

What this does not cover: a quest fleet that carries none of the marks above. System bounties,
contact missions and mod bounties are the next option's.

**Shared missions and bounties** (`coop.sharedMissions`, on with Archon mode) puts each player's
missions on the other's intel screen within a few seconds of taking them, under the same tabs and in
the same words, with the deadline and reward. They are read-only there: the mission runs on the game
of whoever took it, and it completes, fails or expires for both at once, paid once into the shared
wallet (or, with separate wallets, to whoever fought the battle that earned it). What carries over:

- The guest's battles count for the host's missions: a system bounty, the host's commission, a
  contact bounty, a pirate or Pathers base, and any mission whose target is a fleet. The host's
  targets show as hostile on the guest's map so the guest can attack them.
- The host cannot start a fight against the guest's mission targets; join the guest's battle with
  Fight Alongside instead.
- A story fight (the Academy, Askonia, the Luddic and Planetkiller lines) has to be started by the
  player whose story it is, because the scene after it plays only on their game. The other player's
  map refuses the engagement with a line saying why; join it instead.
- Talking to people, carrying and delivering cargo, raids and going places stay with the player who
  took the mission. Standing at the right place for your partner does not count.
- If both of you take the same job from the same contact, the one who took it second gets it handed
  back with no penalty and a line saying so.
- Each player's story progress is their own; the Academy chain is the host's.

**The Galatia Academy chain is the host's.** The chain and the missions it unlocks run on one
engine only, the host's, and their rewards go to the host. The mod enforces this on the guest: the
bar offer that introduces the Academy, the provost meeting at the station, the data core a survey
turns up, the relay message that can appear after day 600 and the Hamatsu recovery are all removed
on the guest's game, because the story flags and the places those missions create live in each game's own
memory and are not copied across. The guest can still dock at the Academy and ask about it. One-of-a-kind
finds in the shared world are a different matter: a derelict, a ruin, a cryosleeper or a one-time bar offer goes to whoever gets there first,
and the other player sees it taken.

The Sindrian Diktat storyline added in 0.98.5a has no dedicated co-op synchronization. Its behavior
across players remains unverified.

**Support fleets work for both of you** with Archon mode on (`coop.guestSupportFleets`). Either of you
can call a resupply fleet or a task force from a colony with a military base or high command. The
guest's call is carried out once, on the host's game: the guest pays what its own dialog shows, and
the host pays nothing. Every support fleet shows in both intel screens, with who asked for it. Once it
arrives, either of you can talk to it: tell it to follow (it follows whoever said so), to hold
position, to stay longer, or take its supplies, which sends it home. The game's limit on how many
support fleets you can have counts both players' fleets on the host's game and each player's own on
the guest's. A task force joins the host's battles as in single player. In a battle the guest fights,
friendly host fleets nearby (a task force, a patrol) join only with the host's option `Friendly
fleets join the guest's battles (experimental)` on Coop Options (`coop.friendlyFleetsJoinGuestBattles`),
which is off by default until its in-game checks pass. With
the rule off, a guest's call spawns nothing, as before.

## Trading with each other

**Partner Exchange gives ships and sends cargo.** Use the Partner Exchange ability on your ability
bar: **Give ships** (several at once, any but your flagship) or **Send cargo**. A ship arrives with
its refit, D-mods and S-mods, hull, CR and name; its officer stays with you, and an AI core goes back
into your cargo. The Send cargo picker shows both fleets' free space before you send. Ship gifts
wait while your partner is in a battle. You can also ask for something: pick it in your partner's
cargo screen (View partner's cargo), and they send it or say no. The old vanilla way still works
too: jettison cargo, and the pod appears on your partner's map for them to pick up.

**Storage is one locker, at every market that has one.** Whichever of you pays the 5000 credits opens
that market's storage for both, and from then on what one of you parks the other can take out. A ship
comes back the way it went in: refit, weapon groups, hull damage, modules. Two things follow from
sharing it. With the shared treasury on (the Archon default) only the host pays the monthly storage
fee; with it off, each game bills its own fee against the same contents, so one locker costs two
fees. And it opens from the trade screen, which serves one of you at a time even when you are both
docked, so you take turns.

**Upgrading after storing items at an abandoned station on an older build (#111).** The host's
locker is authoritative, including Corvus, Yma and Mairaath. Your first dock after connecting on
the fixed build replaces the guest's old local quantities and ship listing with the host's. There
is no automatic merge: some items may already be shared, including Corvus's initial Hermes.
Keep both saves backed up before connecting. Using disposable copies first, recover only items
known to exist solely in the old guest locker while disconnected, save them in the guest's fleet,
then connect and deposit them again. Compare with the host so you do not recover shared items
twice. If you already saved over the guest locker, recover from the retained old guest save;
without it, the host cannot infer what the guest used to store. This recovery procedure has not
yet been checked in a live game (AS6 in issue #129); ask william before setting up that check.

**The black market and the military submarket are shared as well.** You buy from the same shelf your
partner does, refreshed from the host's game each time either of you docks, so what they bought is
gone when you get there. What a trade *causes* stays local: your smuggling suspicion, your odds of
being scanned, blueprints learned from a sale and the price impact of a big trade are each game's
own, so the two of you can read different suspicion strings at the same market.

**A commission is the host's, and the guest gets the door it opens.** While the host holds one, the
guest can buy the commission-gated items at that faction's military submarket. The salary and the
commission's own bounties are paid to the host. The guest cannot sign or resign a commission of its
own; those dialog options are removed on the guest's game.

**With separate wallets, credits move from the Coop Options page.** With Archon mode's shared
treasury on (the default) you have one wallet and the page shows it as `Credits (shared)`; there is
nothing to send. With it off, open the intel screen, Coop Options, the Send credits block: type the amount into the field, press Send credits, confirm. The money leaves your account
when you press it and lands once on the other side, including when it was sent during a dropped
link, in which case it arrives with the rest of the queued traffic on the resume. If it can never be
delivered, because the session ended first or the game is closing, it is put back in your account
and the message feed says so.

One catch with pods. A pod is owned by whoever dropped it, and only that game runs its expiry timer.
If the pod expires while neither of you is in that system, the partner's copy is never told and stays
on their map, and it can still be looted. The other way round was worse: letting both games run the
timer deleted live pods out from under the player who had just dropped them.

## Talking to fleets

When a hostile fleet catches the guest, the guest gets the normal vanilla encounter on their own PC:
fight, try to disengage, spend the story point, or leave. Only a fight reaches the host, as the
reconciled result. A disengage does not, and does not need to: vanilla tells the pursuing fleet
nothing after a disengage either, and its pursuit patience decides whether it tries again. The one
difference is timing. Vanilla gives you about three seconds of grace after an encounter; the co-op
handoff waits fifteen before the same fleet can catch the guest again. A fleet the guest beat in
battle leaves the guest alone for about a day, as in vanilla.

A customs scan or inspection against the guest is the one dialog the host does drive. The host
notices the patrol's intent, tells the guest's game, and the guest resolves the scan against their
own cargo; the fine and the standing change are reported back.

Pirate and Pather fleets that spawn around the guest, in a system the host is not in, are placed at
the same distance vanilla keeps from the host. Vanilla only knows about one player; the mod applies
the same spacing to the guest.

## Divergences you will actually run into

**Colonies.** Both of you govern the same colonies under one faction. Only one of you can have the
colony screen open at a time: the second player to open it is bounced back to the intel tab with a
banner naming `colony management`, the same way the second of you at a market's trade screen is sent
back to the dock. Walk back in once the other player leaves.

Two things still do not line up. A construction bar can read differently on the two screens until the
industry finishes, at which point the lagging side is forced to completion; the drift never grows
past the gap between the two starts. And a colony's commodity shortage markers can disagree, because
each engine solves supply for the whole sector on its own schedule. The host's reading is the one to
trust.

An open refit or custom production screen may not show your partner's change until you close and
reopen it. A blueprint or saved design from a mod only one of you runs stays on that player's game.
When the game drops a queued construction it can no longer build, it refunds the cost; each game
keeps half, so the shared wallet gets the refund back once (with separate wallets, each of you gets
half).

Colony crises are the host's. The guest's game runs no crisis meter of its own, because the fleets
it would have sent are held back; with the host's **Colony crisis meter for the guest** option (on
with Archon mode) the guest sees a read-only copy of the host's. The co-op expedition warning, the
one with a countdown, shows the fleets actually coming, on both screens.

Luddic Path cells are the host's too. Cells the host's game plants on a market, your colonies
included, appear on the guest's within a few seconds, with the same "Active Luddic Path cells"
condition, the same stability cost and the same intel entry, and they go when the host's go. What
the cells do is rolled on the host's game and copied to the guest's: a sabotage disrupts the same
industry for the same days on both, a successful attack costs the same stability on both, and both
of you get the "Incident" or "Incident Averted" line. A guest who was away when it happened gets the
disruption and the entry's "Recent events", but not the stability cost, which the host's game has
already started to wear off.

**NPC wars on the intel screen.** When two NPC factions go to war on the host's game, the guest gets
the same "Hostilities" entry under the same tab, and "Hostilities Ended" when they make peace. A few
entries still appear on the host's screen only: an important trade fleet's departure notice and
Nexerelin's entries (see Nexerelin). The monthly income report is each game's own reckoning, so
its colony lines can differ by the shortage drift above, and the fleet lines are each player's own.

**Bar offers.** The same offers appear for both of you, from the same people, for the same
commodities, at different tonnage and different pay. The wire carries the offer's seed and each game
sizes the numbers against the local fleet and the local market. Both of you completing the same job is
the point; both being quoted the same fee is not.

Two smaller effects on the same screen. An offer the host has already taken keeps showing on the
guest until the next pool update drops it, so an accept can come back "already taken". And a pirate or
Pather base rumour is generated locally on each side, which can shuffle the whole list into a
different order, so the two bars occasionally show different picks out of the same pool.

**Hidden bases are in one place under one name.** A pirate or Luddic Path base exists in the same
star system on both games. Each game builds its own copy, and the guest's game then moves its copy to
where the host's game put the base: the host's name, the same body to orbit, the same distance and
the same point on the orbit, within a few seconds of the base appearing. If the host's body cannot
be found on the guest's game, the base sits at the host's position, orbiting the star. The base's
size and the market underneath are shared too: dock in turn and the second of you sees the first's
leftovers. The station's commander is still each game's own. A base carries an open market and a
black market and nothing else, so there is no storage locker to share there.

**Surveying.** A system can be remote-surveyed once by each of you, where a solo campaign allows one
sweep. The survey data commodity goes to whoever ran the survey; the other player gets the survey
level without the cargo. A survey contract completes and pays when the target reads fully surveyed,
without asking who did it, so a contract the guest is holding pays out when the host surveys the
planet. And either player entering a system marks its planets as seen on both maps.

**Ambient world preview.** The host now supplies seasonal slipstreams, Host-created slipsurges,
floating native hyperspace wrecks, supported abyssal encounters and lights. Leviathan trails update
in checkpoints, so growth can arrive late on the guest. Discovery remains local, and a slipsurge
created by the guest stays on that PC. Custom terrain and custom wreck or light plugins are outside
this synchronization.

**Weather.** The host supplies the hyperspace storm grid and storm phases. Each player's own game
still rolls the strikes, boosts and damage that affect their fleet; a mirrored fleet is not struck
again. Flash brightness can differ. Star-corona and pulsar flares remain independently generated.
Visual checks of shared storm phases and the full range of physical storm effects are still open.
Report a persistent phase or terrain mismatch rather than treating it as an expected difference.

**The abyss.** Newly captured native rogue-object and dire-hint systems and hyperspace lights are
replicated. Names and catalog labels can differ. Older systems without capture data, other encounter
creators and custom plugins are not copied. Exploring near the guest alone does not trigger new
Host abyssal encounters. Light rewards belong to the consuming player. If a native reward fails
partway through, automatic repetition is refused to avoid giving it twice; keep the save and both
logs when reporting it. Late replies after a session change and simultaneous Dweller interactions
still need checking.

**Sensor ghosts** are local effects. The guest gets only a restricted cosmetic subset that cannot
create real fleets or change shared weather or slipstreams. The host keeps its native ghosts, which
are not copied to the guest. Guest cosmetic activity restarts after loading, and its appearance still
needs in-game checking.

**Markets neither of you has visited recently** can drift apart, because Starsector rerolls shop stock
on save when the last roll is over 30 days old, and the two of you save at different moments. Docking
converges them. Right after a guest opens a market, mercenary captains and their levels can differ for
the second or two before the host's snapshot lands.

**Console Commands and dev mode: cheat on the host's game.** What the host changes with a console
command or in dev mode reaches the guest the way any other change does: a fleet the host spawns
appears on the guest's map, a relation the host sets is copied over. On the guest's game, money,
experience and story points work too, because every change to the shared wallet and pools is copied
to the other player once, however it happened; ships and cargo the guest adds to their own fleet stay
theirs. Changes to the shared world made on the guest do not stick. A fleet the guest spawns is
removed at once, because the guest's game keeps only the host's fleets; a relation the guest changes
is put back by the once-a-minute check; and any other world edit (a market, a planet, a condition)
stays on the guest's computer, where the host never sees it.

**Two abilities behave slightly differently for the guest.** An interdiction pulse the guest fires
charges its reputation cost when the charge-up starts rather than when the pulse lands, and only for
the fleets the guest's own game could see at the time. And a distress call the guest makes brings the
responding fleet in near the host, though it does route to the right system; there it waits at the
jump point rather than coming to meet the guest, so fly to it to take its help. A ship in distress may
ask the two of you for a different amount of fuel.

## Clocks

The two campaign clocks are not identical to the second. Starsector advances its calendar in whole
seconds per frame, so two machines drift apart structurally even at the same speed. The guest corrects
itself continuously and the status line shows the gap once it reaches an hour of game time.

Running both games on one PC has its own version of this: Starsector caps its per-frame step, so a
background window that is still visible runs its clock slow and looks from the other side like the
other client running fast. Keep both windows visible and the drift pulls back together within a
minute.

Minimising a window or switching to another app does not stop the game. Vanilla freezes a paused
game whose window is not active, and the shared pause often has you paused, so the mod turns that off
for co-op launches and a background game keeps talking to your partner. If a game does stop for
another reason, the other side hears nothing from it, and after about 15 seconds of silence declares
the link dead: a guest sees `Connection to <name> lost`, a host sees the `disconnected, holding the
game` dialog, and either way its world is held paused (see "When the link drops" in `CONNECT.md`).
Bringing the window back resumes the stalled game on its own within a few seconds, with nothing
rolled back. Not yet checked live: minimising from fullscreen on Windows, and macOS slowing a hidden
window to save power (App Nap).

## Networking

Traffic is plaintext. Message payloads are readable by anyone on the path between you. The lobby
password stops strangers from joining an open port; it is a gate, not encryption. A VPN (see
`CONNECT.md`, tier 0) is the only thing that encrypts the session.

One guest. The wire format can carry more and the setting exists, but any value other than 1 is
clamped back to 1 with a warning, because the gameplay side of a third player is not built.

A game that stops running looks like the link going dead, not the clock running slow. See Clocks, above.

The 60 second reconnect wait, and every five-minute extension of it up to the thirty minute ceiling,
ends for whoever clears the lobby password first. The host runs the password gate on an incoming
hello and nothing else: it does not check that the client knocking is the partner who dropped. With
no `coop.password` set that means anyone who can reach the port while the countdown is on screen.

If the host's game crashes rather than exits, the port mapping it asked the router for outlives it.
Most routers expire it within the hour. At the next launch the mod hits the conflict, asks the router
who owns that external port, and deletes the entry only when the router names this machine; a port
held by another device is reported and left alone, and you pick a different `coop.hostPort`. A router
that refuses timed leases keeps the port open until you next start the game.

## The launcher

**Windows only.** `Coop Launcher.cmd` is a Windows batch file that starts `jre\bin\javaw.exe`, a
Windows executable at a Windows path. On a Mac there is no launcher: the prebuilt release installs
with a double-click and asks host or join once (`archon-coop/mac/release/README.md`), and a build
from source uses `archon-coop/mac/coop-mac.sh` (`archon-coop/PLAY_ON_TWO_MACS.md`). Neither gives the
Mac the launcher's invite line or its line naming the save to load; the game itself says which save
to load when the two saves do not pair. A Linux install sets connection values in
`saves/common/coop_options.json.data` or with `-D` properties, and makes the classpath and
enabled-mod edits by hand. `INSTALL.md` section 9 covers the settings.

**It edits two install files, and only when you press Fix.** The two things that have to be right
and are outside the mod's reach are the classpath entry in `vmparams` and the mod tick in
`enabled_mods.json`. The launcher reads both, and when one is wrong the red row carries a Fix button
that makes the exact edit described in `INSTALL.md`: `vmparams` is backed up to `vmparams.backup`
first and rewritten as the same single line with the entry moved to the front, and `enabled_mods.json`
gains `coop` with the other mods left in their order. An install under Program Files may refuse the
write; the launcher then offers to restart itself as administrator, and if you decline it shows the
manual edit instead. Beyond those two, it writes settings under `saves\common` and
`coop-launcher.log` in the mod folder.

**The invite carries the password in clear text.** The `pw=` part of that one line is the password
itself, so whatever you send the line through can read it. Send it the way you would send a password.
The guest can read it out of their own launcher afterwards, which is the point.

**Look up asks an outside service.** Finding your public address means asking a
machine on the Internet what address your packets arrive from; the launcher asks `api.ipify.org`, and
`icanhazip.com` if the first does not answer. That service learns your IP address, which it would
also learn from any web page you open. If you would rather not, leave the button alone and type the
address in yourself. The update check asks GitHub for the latest stable release when the window
opens; it does not offer prereleases such as this preview. Connection checks also contact your
router and the selected peer.

**A green Check connection is not a promise the session will start.** It proves the port is reachable
and that the thing answering is the co-op launcher. Mod lists, versions and seeds are compared later,
by the games, at connect.
