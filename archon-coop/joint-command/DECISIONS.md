# Joint command: design decisions (answered)

All eighteen were answered on 2026-11-28. Everything not listed as changed stayed at the recommended
option (a), which is what the code already did. Commit `0700412` (merged) applies J2, J4 and J9, and
`7ca22d9` (waiting to merge) builds J8.

## Changed from the recommendation

| # | Question | Answer | What the code does now |
| --- | --- | --- | --- |
| J2 | How does the fighting player order the partner's ships? | a, "if possible": the war room if the live check allows, hotkeys otherwise | The war room route is the integration thread's `coop.jointCommand` switch, still off until probe check 6 shows the partner's ships become selectable. The fallback is built: Right Ctrl plus the navigation block orders the partner's ships (the war room already shows your own). |
| J4 | Where are the order keys? | Right Ctrl plus your own Cooperative Combat keys | Right Ctrl + Fire = engage my target, + Decelerate = escort me, + Pilot Next Ship = deploy the next ship, and so on (table in `JOINT_COMMAND.md`, "Keys"). The keys follow each player's Cooperative Combat bindings, and while Right Ctrl is held the Cooperative Combat fork ignores its keys, so the ship does not also fire or turn. |
| J9 | When the fighting player orders a full retreat, what do the partner's ships do? | b: everyone leaves together | `coop.joint.sharedFullRetreat` now defaults to on. |

## Kept at the recommendation

| # | Question | Answer |
| --- | --- | --- |
| J1 | Who can order whom? | Co-admirals: both players order every ship of both fleets, latest order wins (Archon mode sets this) |
| J3 | Which ships do the partner's hotkeys order? | Only the partner's own |
| J5 | How many ships does "Escort me" send? | The nearest 3 |
| J6 | Can the partner change their ships' stance? | Yes, a hotkey cycles their own free ships |
| J7 | Shared doctrine out of the box | Nothing until a player sets it |
| J8 | Who can change the shared doctrine? | Either player, synced. Built in `7ca22d9`: a "Shared doctrine" block on the Coop Options page (hull line, combat-readiness line, stance, which fleets) that both players can press; the host's campaign keeps it |
| J10 | The fighter transfers command into a partner ship | Warn once, then allow |
| J11 | Keep the allied AI admiral once the partner orders? | Keep it for the ships nobody ordered |
| J12 | Can anyone order NPC allies? | No |
| J13 | Map orders on an objective with nothing selected | Not in the first version |
| J14 | Deploy-next respects the deployment-point limit | Yes, with the reason shown |
| J15 | How the partner's map opens | An "Open tactical map" button, closable any time |
| J16 | What the map shows | What the fighting side can see; fogged enemies stay hidden |
| J17 | Default for campaign requests from the partner | Ask each time |
| J18 | Which campaign requests exist | All of them |

## Settled earlier (the first 11 answers)

- Hotkeys over the stream come first, then the remote map (now both built).
- The owner gets the recovery offer, and the fighting player picks loot with credits shared.
- Officer XP goes to the partner.
- The treasury items are all (a).
- The allied admiral deploys and the flagship is always added. The partner also has a deploy-next
  key.
- Partner orders are free.
- There is a follow toggle (`coop_follow`).
