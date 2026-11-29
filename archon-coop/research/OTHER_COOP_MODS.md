# Problems other Starsector co-op mods hit, checked against ours

Researched 2026-11-29. Each row is a problem players or authors of another co-op or multiplayer mod
reported, checked against this mod's code on the 0.98.5a-RC9 port. "Fixed" rows are in the pull
requests from the `claude/project-thread-nmtd3b` branch (PR #47, then the follow-up for issues #49
and #50), compiled and unit-tested against the RC9 jars but not yet run in a game (live checks OC1
to OC6, HB1 to HB4 and SF1 to SF11 in `starsector-coop/docs/ARCHON_TRACK.md`).

Already handled elsewhere and not repeated here: NPC sensors, pursuit and spawns around the guest,
guest journal and monthly messages, alt-tab desyncs, the 2x speed key, colony quirks (PR #45), and
Pather cell sabotage for the guest (its own thread).

## Sources

- Our base: [AyoKeito/starsector-coop](https://github.com/AyoKeito/starsector-coop) (releases,
  changelog, `docs/player/LIMITATIONS.md`, issues) and its forum thread
  [Starsector Co-op 0.1.5](https://fractalsoftworks.com/forum/index.php?topic=36148.0).
- [openmans/starsector-coop](https://github.com/openmans/starsector-coop), another fork of the same
  base: its `CHANGELOG.md` (0.2.x releases) and `docs/player/LIMITATIONS.md` were the richest source,
  because it fixes bugs our code shares.
- Nick XR's [Cooperative Multiplayer Combat](https://fractalsoftworks.com/forum/index.php?topic=11598.0)
  (the base of our Cooperative Combat fork), pages 6 to 8.
- [The Wingman Project](https://github.com/scardwell15/TheWingmanProject)
  ([forum](https://fractalsoftworks.com/forum/index.php?topic=36153.0)), online co-op battles.
- SSMP ([forum](https://fractalsoftworks.com/forum/index.php?topic=36147.0),
  [GitHub](https://github.com/blazingblazed1/Star-Sector-Multiplayer---SSMP-)) and
  [moi75ts/multiplayer](https://github.com/moi75ts/multiplayer).

The Fractal forum serves a bot check to automated readers, so forum pages were read through search
results and cached copies only. Discord is not searchable.

## Applies to us, fixed

| Problem | Seen in | What was wrong here | Fix |
| --- | --- | --- | --- |
| A battle is declared over after 30 s with no status, though the link is fine | openmans 0.2.25 | A fighting game that is minimized or sitting in a menu stops sending `BATTLE_STATUS`. After 30 s the waiting side dropped the battle: shared pause released, link-death exemption gone, a spurious "connection lost", and the fleets in it came back early | The 30 s limit now applies only once the link itself is down; while it is up the wait is 10 minutes. A status or end that arrives after an expiry restores the battle and its fleet ids (`CoopBattleBridge`) |
| Fast-forward settings stay changed after leaving a session | openmans `LIMITATIONS.md`; ours documented it | Loading another save mid-session left vanilla's toggle mode on and the speed multiplier forced to 2 (a raised `campaignSpeedupMult` was lost) until the game restarted | The lock remembers the player's own multiplier and puts both back when the session ends, including when the old session is torn down by a load (`CoopFastForwardLock`, `CoopModPlugin.tearDownPreviousPump`) |
| The partner's connection drops while they fly a ship in the other's battle, with no notice | Wingman (pauses the battle on a drop), openmans 0.2.32 | The fighting player saw nothing: the partner's ship just stopped answering | After 6 s with nothing at all from a partner who was flying, the battle pauses once and says so; a "back in contact" line follows. Watching-only partners get a line, no pause; stepping away on purpose never triggers it (`JointPilotDropWatch`) |
| Hidden pirate and Pather bases have a different name and orbit on each game | openmans | The guest's copy rolled its own name and orbit in the same system | Issue #49, follow-up PR: the base record carries the host's name and orbit (`CoopBasePlace`) and the guest's copy is moved onto it after each reconcile; the moving angle is kept out of the set hash |
| RC9 support fleets (requested from a colony) do not work for the guest | Our own code, found while checking spawn suppression | The guest's request made a route that never became a fleet | Issue #50, same PR: the request runs once on the host's game, the fleet follows whoever ordered it, and the guest's copy of every support fleet takes the game's own conversations (`CoopSupportFleets`). Task forces in the guest's own battles: issue #51 |

## Applies to us, not fixed in this pass (follow-ups)

| Problem | Seen in | Here | Why not now |
| --- | --- | --- | --- |
| Friendly host fleets (patrols, task forces) cannot join a battle the guest fights | Found while fixing support fleets | NPC mirrors on the guest are held out of every fight | Issue #51: needs losses carried back to the host's real fleets |
| Sindrian Diktat storyline in co-op | Unverified in every co-op mod | Unknown | Needs a live run |

## Does not apply to us

| Problem | Seen in | Why it does not apply |
| --- | --- | --- |
| NIO connect race on slow links | AyoKeito early releases | Fixed in our base before the fork; the stuck-connect pass (PR #22) covers the rest |
| `java.lang.reflect` crashes under the script classloader | several | We use `MethodHandles` only (`CLAUDE.md` engine rules) |
| Port still in use after returning to the menu | openmans | Our listener and UDP socket bind with address reuse (`CoopNetService`) |
| Test flags left on for real play | openmans | `coop-mac.sh testoff` takes every test flag off both copies (PR #36) |
| Ghost ships in the battle view | Wingman | The battle view draws only streamed live ships (PR #21, #29) |
| Target lock not reaching the remote ship | Wingman | The partner's next and previous target keys travel with their pilot input (`JointPilotInput`) and act on the fighting machine |
| Two battles at once | openmans | The shared pause holds both clocks while either side fights |
| Storage fee billed twice | AyoKeito `LIMITATIONS.md` | With the shared treasury (the default) only the host pays; the player doc now says so |
| A trade applied on one side only | openmans | `CoopGift` and the market transaction path were fixed earlier (PR #2) |
| The host's trade not showing in the guest's market | openmans | Shared stations refresh on every dock |
| Two players editing one colony | openmans | One-at-a-time colony lock |
| False seed-mismatch warnings | openmans | By design since PR #38 (save pair tags) |
| Map tab not pausing | openmans | william's menu decision: the map stays paused while anyone is in a menu |
| Clock drift between games | several | The clock reconciler and shared fast-forward |
| Minimize or alt-tab freezing the link | several | PR #22 and `CoopBackgroundRun` |
| Joined ships at 0% CR | Cooperative Combat forum | Fixed upstream in 0.1.1 |
| Mouse aim and camera limits for player 2 | Cooperative Combat forum | Design limit; the battle view and stream (PRs #19, #21) are our answer |

## Documented, harmless

- A jettisoned pod that expires can linger on the partner's map until the next refresh.
- Bar offers can show a different pay on each game.
- Survey data and weather or flares are each game's own.
- Reconnect identity and plaintext traffic: the partner is trusted, and internet play goes over a VPN.
