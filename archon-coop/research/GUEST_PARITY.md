# Guest parity: quests, bounties and Nexerelin actions on both games

2026-11-28. Branch `archon/guest-parity`, one commit (`89eade6`) on `archon/rc9` `0eba50b`, for
Starsector 0.98.5a-RC9 and Nexerelin 0.12.3. Patch and bundle in `../features/guest-parity/`.
**Unit-tested against stubs and compiled against the 0.98.5a API source; not built against the game
or run in a live game yet.**

## The ask

The limits text said: the host's game runs the wars, invasions by either player count, but "do mod
quests and bounties on the host, because the guest's game removes fleets it didn't receive from the
host". The goal: both players can do these things, with the host still the one authority for the
shared world.

## What works now (two new host options, both on by default through Archon mode)

| Option | What the guest can now do | How |
| --- | --- | --- |
| *Guest's own quests and bounties* (`coop.guestQuests`) | Take contact missions, MagicLib bounties and mod quests on its own game and finish them | The guest's sweep keeps the quest's target fleet instead of deleting it. The guest fights it in an ordinary local battle, so the quest completes and pays as in solo play. The host sees the fleet on its map ("the partner's quest") but cannot attack it; it helps with Fight Alongside |
| *Guest's faction relation changes count* (`coop.guestFactionActions`) | Use Nexerelin agents to raise or lower relations, broker peace, and have quest outcomes that move NPC relations | The guest sends each change as a difference; the host applies it and sends the result to both games, the same way the guest's own reputation already works |

Already symmetric before this change: invasions (a market the guest takes for the player's faction
is kept, merged earlier), the player's own reputation, markets, colonies and the clock.

### Which guest fleets count as the guest's

A fleet the guest's own game made, which is not the player, a station, a co-op mirror or a staged
encounter, and which carries one of these marks:

- `$missionImportant`. `Misc.makeImportant` sets it; vanilla HubMission contact missions, vanilla
  person bounties and MagicLib's bounties all use it, as do most mod quests built on them.
- An intel object listening to it (how bounty and quest intels watch their target).
- `$coopGuestOwned`, which any mod can set on a fleet it spawns to opt in.

Once kept, a fleet is stamped (`$coopGuestQuestFleet`), so it stays the guest's after the quest flag
lapses and across a save and reload. Ordinary traffic, patrols and raiders carry none of these marks
and are still removed, so the guest's switched-off world spawners cannot leak back in.

### Safety

- The host accepts only ids starting `guest:` on this channel and keeps them in a registry of their
  own, so the guest cannot touch a fleet the host simulates.
- The host never lowers the mirrors' engagement shield, so one fleet is never fought on both games.
- Relation changes are refused unless both factions exist on the host, neither is the player's
  faction, and the change is a real number between -2 and 2.
- With Nexerelin installed but *Nexerelin support* off, the guest reports no relation changes,
  because its own Nexerelin diplomacy is then running as a second war.
- No new message types. A fleet set now also flows guest to host, and the reputation message gains
  a faction-pair target.

## What is not covered, and what it would take

| Gap | Feasible? | What it would take |
| --- | --- | --- |
| A bounty the **host** posted, killed by the guest, pays nobody | **Built for vanilla person bounties** (William picked "Share the host's bounties") | Branch `archon/shared-bounties`, `637932d` on `18a93c7`, in `../features/shared-bounties/`. Same option `coop.guestQuests`. The guest sees the host's person bounties on its intel screen; the host pays the guest's kill through vanilla's own payout before the battle result removes the target, into the shared wallet, or to the guest alone with separate wallets. Compiled and unit-tested against the RC9 game jars, not run in a live game. Still open: MagicLib and mod bounties the host took |
| Vanilla person bounties for the guest (its bounty board is off) | Covered by the row above | The guest's own board stays off; it sees and collects the host's instead |
| A mod quest fleet with no mark | Only with the mod's help | The mod sets `$coopGuestOwned`; otherwise it is removed as before. The alternative, keeping every fleet the guest's game makes, lets the guest's world leak back in. **Decision card** |
| Nexerelin alliances | Yes, medium | Copy Nexerelin's alliance list host to guest, like market owners. Not needed for war and peace, which are relations |
| An agent's market effects (unrest, sabotage, rebellion) | Yes, medium | Forward the action to the host and run it there, or copy market stability host to guest |
| Nexerelin's intel for the host's invasions, on the guest | Small | Show the market transfer notice on the guest when it applies the host's owner change |
| An agent's side effect on the player's own standing (commissioner propagation) | Small | Nexerelin sets it without the reputation event, so it is overwritten by the host's 30 s snapshot; the watcher could cover player pairs too |
| Host mirrors of guest fleets under fast-forward | Cosmetic | They step about once a second instead of gliding |

## Checked against source

- Nexerelin 0.12.3: `LowerRelations` / `RaiseRelations` go through `DiplomacyManager.adjustRelations`,
  which calls `FactionAPI.adjustRelationship` and reads the manager from sector persistent data, so it
  works on the guest after the manager's script is removed.
- 0.98.5a API: `CampaignFleetAPI.getEventListeners()` and `MemFlags.ENTITY_MISSION_IMPORTANT` exist
  as used.
- Still to see in a game: that quest fleets carry their mark when they first appear (the sweep runs
  every 250 ms), that a kept fleet's AI leaves the host's mirrors alone on the guest, and that the
  host builds the mirror correctly. These are checks 32 to 37 in `../INSTALL_AND_TEST.md` (26 to 31
  in `../TEST_PLAN_MAC.md`).

## Tests

- 64 new tests: the quest rules, the guest send cadence and the host's filter, the guest and host
  sides through proxy fleets, the sweep's exception, the host's message routing in the pump, the
  relation watcher, a two-sided simulation of both games moving one relation at once, and the
  replicator's host and guest halves including the Nexerelin guard.
- Seven mutation checks: each breaks one guard (the sweep exception, the `guest:` filter, the no-echo
  record, the host routing, the shield, the pending-move send, the Nexerelin guard) and a test fails.
- Full suite against the 0.98.5a API source on `0eba50b` plus this commit: 4,646 tests, 4,622 pass,
  and the same 21 container-only failures as without it.
