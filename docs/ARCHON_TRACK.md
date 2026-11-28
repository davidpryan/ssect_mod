# Archon track: separate fleets, one faction, shared battles

First pass, 2026-11-28, branch `archon/shared-treasury-coopcombat`. Pairs this mod with a small fork
of Nick XR's Cooperative Combat (MIT, https://bitbucket.org/NickWWest/starsectorcoopcombat), branch
`coop-partner-pilot`. **Not yet run in a live game.** Unit tests for the new logic pass; the game
API calls were checked only against hand-written stubs, because no Starsector install was
available where this was written.

## What it adds

| Feature | Where | Default |
| --- | --- | --- |
| Shared treasury: one wallet for both players | `coop.campaign.CoopSharedTreasury`, host policy `coop.sharedTreasury` | off |
| Partner ships tagged for Cooperative Combat in joint battles | `coop.combat.CoopPartnerPilotCombatPlugin` | on only when `CoOpCombat` is enabled |
| Partner flagship deployed if the allied admiral held it back | same plugin, once, 4 to 15 s into the battle | same |
| "Open your stream" hints on both screens | combat message on the pilot's screen; campaign feed line on the owner's when `ALLY_BATTLE_JOIN` lands | same |
| Player 2 can cycle only their own ships | Cooperative Combat fork, LunaLib `p2_PARTNER_SHIPS_ONLY` | off |
| Player 2 gets their flagship automatically | Cooperative Combat fork, LunaLib `p2_AUTO_PILOT_PARTNER_FLAGSHIP` | off |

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
  reconnect, the grace hold and ledger dedup all come for free.
- **Discards.** A discarded treasury grant is re-sent under the same ledger id, never refunded.
  `CoopCreditTransfer.refund` already skips it because the id is not in its sent set.
- **First session.** Each side sends its whole balance once, so both end at the sum. The
  persistent key `coop.sharedTreasury.seeded` stops a second merge.
- **Colony income.** Unchanged and still correct: each engine banks the full net and deducts half
  (+50% each); mirrored, each wallet gains the full net.
- **Gift row.** Refuses with "you share one treasury" while the treasury runs.
- **Known edges.** Two spends in the same instant can dip below zero for a moment. A fleet wipe's
  20% respawn loss comes out of the shared pot. Storage unlocks still bill a fee on each engine.
  Drift is logged (`Coop shared treasury drift`), never corrected.

## Joint battle flow

1. Partner turns on `coop_ally` and stays near. Either player engages.
2. The fighting machine runs the battle. `CoopPartnerPilotCombatPlugin` tags the partner's ships,
   shows the stream hint, and deploys the partner flagship if needed.
3. The partner opens Parsec or Steam Remote Play to that screen. Keys sent over the stream reach the
   game as local keys, so Cooperative Combat's player 2 bindings work.
4. With the fork's options on, player 2 gets the flagship automatically and can only cycle their own
   ships. Losses return to the partner's real fleet through the existing ally reconciler.

## Live checks still owed

| # | Check | Pass looks like |
| --- | --- | --- |
| 1 | Full `gradlew clean test build` on a machine with the game | green, including the two new test classes |
| 2 | Treasury: host and guest each buy and sell, then compare wallets | identical after each trade; one `running` log line per side |
| 3 | Treasury first merge, then save, quit and reload both | sum after the first session; no second merge after reload |
| 4 | Joint battle with `coop_ally` on | partner ships carry `coop.partnerShip`; the banner shows once |
| 5 | Flagship held in reserve by the allied admiral | log line `Coop deployed the partner's flagship` and the ship enters from the player edge |
| 6 | Over Parsec, player 2 auto-pilots the flagship and Pilot Next Ship cycles only partner ships | as described; with the options off, the old cycle |
| 7 | Battle with no partner fleet, Cooperative Combat installed | nothing tagged, no banner, old behaviour |

Unverified API assumptions: the fourth argument of `CombatFleetManagerAPI.spawnFleetMember` is
treated as an initial burn duration; allied members are assumed to be in fleet manager 0's
reserves; `CombatUIAPI.addMessage(int, Object...)` is assumed to show a line.
