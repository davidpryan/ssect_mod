# Combat review: Archon coop battles

Adversarial review of the battle side of Archon mode (Starsector 0.98a-RC8, starsector-coop on the
archon branch at 08a356d, the Cooperative Combat fork at bffd9d1, partner joining by Parsec). Every
area in the brief was read end to end: the partner fleet joining as allies, the flagship deploy and
duplicate ships, real fits, Cooperative Combat's player 2 rules, Right Ctrl orders, the war-room
flip, the partner's tactical map and its messages mid-battle, free command-point orders, shared full
retreat, loot, XP and recovery, pause and timeouts, and other combat mods.

**Nothing here ran in a game.** Fixes were compiled against the public API source with stand-ins
for the game core, and their rules are unit-tested. The live checks at the end settle the rest.

## What to merge

| Repo | Branch in bundle | Base | Commits | Files |
| --- | --- | --- | --- | --- |
| starsector-coop | `archon/combat-review` | 08a356d | 4 (beeb204, f527d50, 5570af7, c8792de) | `starsector-coop-combat-review.bundle`, `starsector-coop-patch/` |
| Cooperative Combat fork | `coop-combat-review` | bffd9d1 (`coop-partner-pilot`) | 1 (bd136d9) | `coopcombat-combat-review.bundle`, `coopcombat-patch/` |

- The four starsector-coop commits apply without conflict both on the integration tip (30675cb,
  Nexerelin) and on the joint-command thread's `archon/joint-doctrine` (ad8a56d). The combat test set
  gives 138 of 138 on the first and 148 of 148 on the second.
- The fork commit fast-forwards `coop-partner-pilot`. Its 9 tests pass and the whole fork compiles
  against stand-ins.
- No new message types, no new options, no contract change between the two mods.

## Fixed, most severe first

1. **High: the partner's map orders were refused as duplicates after the map reopened.** The map
   dialog is rebuilt from scratch whenever any other coop dialog takes the slot (reconnect, desync
   warning, the marker key), and each new map counted its order numbers from 1 again. The fighting
   machine refuses any order numbered at or below the highest it has seen this battle, so every order
   after the first reopen came back "duplicate" for the rest of the fight. Order numbers now come
   from one source per game process that never goes below the clock (`JointOrderSeq`). Test:
   `JointOrderSeqTest.aReopenedMapIsNotRefusedAsAReplay` runs a reopen through the real authority.
2. **High: the partner's flagship could be the wrong ship, or none.** The fleet stream does not say
   which ship is the flagship, so the mirror fleet's flagship was whatever the engine guessed, or
   nothing. "Auto-pilot my flagship" could hand the partner another ship, the held-back deploy could
   push the wrong ship in, and Right Ctrl + Pilot Next Ship skipped the real flagship. The ship-fit
   message (`FLEET_REFIT`) now carries a first line `@flagship|<member id>`, and tagging, the deploy
   and deploy-next all pick by it, falling back to the engine's guess. An older build reads the extra
   line as a fit for a ship that does not exist and ignores it; a newer build with no line falls back.
3. **Medium: the partner's map was clipped at any UI scale but 100%.** The clip box was given to
   OpenGL in UI units, not pixels, so at 150% or 200% (and on Retina screens) part of the map and
   its buttons were cut off. Now scaled and rounded outwards (`JointTacticalMapPanel.scissorBox`).
4. **Medium: multi-module ships confused the roster and the flagship tag.** With station-style
   ships (common in ship packs) a module can report its parent's fleet member, so it took the
   parent's key and an order to the parent could land on a module, and the flagship tag could go on
   a module. Modules are now left out of the roster and of tagging, and the first ship on a key wins.
5. **Medium (fork): ships flown by another mod's AI broke player 2's ship pick.** The fork assumed
   every wrapped ship AI was its own and cast it. With an AI-swap mod, or a ship pack that sets its
   own AI, the auto-pilot and last-ship restore threw on every frame of their window, showed "Error
   while rendering coop combat mod UI" and never gave the partner a ship. Now an `instanceof` check.
6. **Medium (fork): the "fly last battle's ship" restore ignored the pairing options.** At 1 to 2
   seconds it picked any ship with last battle's name, ignored "partner ships only", and beat the
   flagship auto-pilot to the partner, who then could not get their flagship (the deploy lands 4 to
   15 s in). With two ships of the same name (two fleets), it put the player AI on both and left one
   with nobody flying it. Now it follows both options and takes one ship.
7. **Low: the held-back flagship deploy could push a mothballed or zero-readiness ship into the
   fight.** It now refuses those, as the deploy-next key already did, and logs why.

## Fixed by the joint-command thread (ad8a56d, not yet merged)

- Shared full retreat ran once, so partner ships deployed after the retreat order kept fighting. It
  now re-runs on every doctrine pass while side 0 retreats.
- Deploy-next is refused while everyone is retreating.

## Open, not fixed here

| Severity | Finding | Suggested fix |
| --- | --- | --- |
| Medium | `JOINT_TACTICAL` goes out every 0.15 s for the whole battle even when the partner's map is closed, up to about 80 KB/s at the 12 KB cap, on the same uplink as the Parsec stream. | Send only while the partner reports the map open, or at 1 Hz when closed. |
| Low | Messages consumed mid-battle (`drainJointOrdersMidCombat`) skip `linkQuality.noteInboundTcp`, so the link-quality clock does not see them. Little effect today because link death is evaluated by the campaign pump, which is frozen in combat. | Call it in the drain loop. |
| Low | `CoopPartnerRecovery.hold` is given a null partner name, so the dialog says "your partner" instead of their name. | Pass the session's partner name. |
| Low | The officer XP share is measured across the after-battle dialog, so other XP gained while it is open is shared too. | Snapshot XP when the battle ends, not when the dialog closes. |
| Unverified | War-room flip (J2a). Vanilla most likely routes orders by `isAlly()`, so moving partner ships to the player's side may not work. It is off by default and kept out of Archon mode. | Leave off until probe check 6 passes live. |
| Inherent | While one player holds Right Ctrl, everyone's Cooperative Combat keys pause, because Parsec puts both players on one keyboard. | Document it, as now. |
| Low | The fork never sets the "flown by" key starsector-coop looks for; detection falls back to the class name, which works. | Optional. |
| Cosmetic | A javadoc in `CoopFleetMirror` sits on the wrong member. | Move it. |

## Checked and fine

- Pause and timeouts: combat plugins advance while paused, and `CoopStalledAdvance` keeps the
  partner's 30 s expiry from firing during a long pause.
- MagicLib and GraphicsLib: no shared state, and the map saves and restores all GL state around its
  drawing.
- Plugin order in `settings.json` is unordered, so an order can apply one frame late. Harmless.
- Ships spawned on side 0 by other mods have no campaign owner, so they show as the fighting
  player's and the partner's orders to them are refused. Harmless.
- Loot and recovery: the ally reconciler applies losses by owner member id; nothing new found
  beyond the two Low items above.

## Live checks this adds

Run with Cooperative Combat installed on the fighting machine and the partner on Parsec.

1. **Order numbers.** Partner opens the tactical map, gives one order, presses the marker key (or
   forces a reconnect dialog), reopens the map and gives another. Pass: both orders are accepted.
   Fail: the second shows "duplicate".
2. **Flagship.** Partner sets a flagship that is not their biggest ship, with auto-pilot on. Pass:
   the fighting machine's log has `Coop partner flagship is the <name> (reported by the partner)`,
   and player 2 gets it in the first seconds. Fail: another ship, or none.
3. **UI scale.** Partner sets the game's UI scale to 150% and opens the map. Pass: the whole map and
   its buttons are visible.
4. **Modules.** Partner brings a multi-module ship (a station-style hull from a ship pack). Pass: it
   appears once on the map, orders reach the hull, and the flagship tag is on the hull.
5. **Restore.** Partner flies a ship, wins, starts a second battle with auto-pilot on. Pass: they get
   their flagship, not last battle's ship.
