# Joint command: what the main mod wires up

All new files are under `src/main/java/coop/joint`, `src/test/java/coop/joint` and these two docs, so
the patch applies on any branch that has the first-pass `coop.combat.CoopPartnerPilot`. The only
references out of the package are `coop.util.CoopLog`, `coop.campaign.CoopDelimited`,
`coop.fleet.CoopMirrorTags.PLAYER_MIRROR_TAG` and `CoopPartnerPilot`'s ship keys and spawn burn.
**Step 1 alone is enough for route B (hotkeys, deploy-next) and the probe**, using
`-Dcoop.joint.mode=OWN_SHIPS`; the rest unlock options, the remote map and campaign requests.

The deploy-next hotkey builds on `CoopPartnerPilotCombatPlugin`: it picks the flagship first, so
whichever of the two runs first deploys it and the other finds it on the field. Nothing to wire.

## 1. Register the combat plugins (`data/config/settings.json`)

```json
"coopJointCommandPlugin":"coop.joint.JointCommandCombatPlugin",
"coopJointProbePlugin":"coop.joint.JointCommandProbePlugin"
```

plus sibling `"comment_coopJointCommandPlugin"` / `"comment_coopJointProbePlugin"` keys (no comments
inside the plugins map). Both are inert by default: the first until `coop.joint.mode` is set and the
partner's mirror is on side 0, the second unless `-Dcoop.joint.probe` is set.

## 2. Options (`CoopOptionsRegistry`, `data/config/coop_options.json`)

Registered host policies (`Tier.POLICY`, saved with the campaign, synced by `OPTIONS_SNAPSHOT`)
are `coop.joint.mode`, `coop.joint.cp` and `coop.joint.doctrine`; `CoopNetPump.jointSettings()`
overlays them on the `-Dcoop.joint.*` flags. The rest of this table is read from `-D` flags only
until it is registered:

| Key | Values | Default |
| --- | --- | --- |
| `coop.joint.mode` | `OFF`, `OWN_SHIPS`, `CO_ADMIRALS`, `FIGHTER_ADMIRAL`, `PARTNER_ADMIRAL` (`on` = `CO_ADMIRALS`) | `CO_ADMIRALS` as host policy, in force only while `coop.archonMode` is on; `OFF` from `-D` alone |
| `coop.joint.cp` | `FREE`, `VANILLA_POOLS`, `MOD_LEDGER` | `FREE` |
| `coop.joint.ledgerMax` / `coop.joint.ledgerSecondsPerPoint` / `coop.joint.ledgerShared` | int / float / bool | 6 / 20 / true |
| `coop.joint.maxOrdersPerSecond` | 1 to 60 | 4 |
| `coop.joint.transferIntoPartner` | `ALLOW`, `WARN`, `BLOCK` | `WARN` |
| `coop.joint.sharedFullRetreat` | bool | true |
| `coop.joint.quietAllyAdmiral` | bool | false |
| `coop.joint.doctrine` | `JointDoctrine.encode()` text, e.g. `JD1|30|0|steady|1|1`; either player edits it (step 6) | empty (none) |

Client preferences, `Tier.CLIENT`: `coop.joint.partnerKeys` and `coop.joint.fighterKeys`
(`ACTION=keycode,...` over the defaults, `MODIFIER=keycode` for the held key, 0 for none; see
`JointKeyBindings` and "Keys" in `JOINT_COMMAND.md`), `coop.joint.steering` (`NEVER`, `ASK`,
`ALWAYS`; default `ASK`). The partner's defaults are Right Ctrl or Right Option plus their
Cooperative Combat keys, which the fork publishes as `coop.ccKeys.p2` (Mac keys on a Mac); the
plugin publishes the modifiers as `coop.orderModifierKeys` and the first as `coop.orderModifierKey`,
so the fork ignores its keys while one is held. The literals are pinned in `CoopPartnerPilot` and
its test, and in the fork's `PartnerShips`.

Your experimental `coop.jointCommand` (the `ShipAPI.setAlly(false)` flip) is independent; probe
check 6 decides whether it stays.

## 3. `CoopModPlugin.onGameLoad`

```java
JointHooks.reset();
JointHooks.setSettingsSource(() -> optionsRegistry.effectiveValuesWithPrefix("coop.joint."));
JointHooks.setIdentity(mirrorMemberId -> CoopFleetMirror.ownerMemberIdFor(mirrorMemberId)); // Phase 22 identity
JointHooks.setPartnerName(() -> session.partnerDisplayName());
JointHooks.setOutboundSink(out -> netService.send(CoopMessages.joint(out.type(), out.body())));
JointHooks.setFollowToggle(on -> {               // drives CoopFollowPartnerAbility (coop_follow)
    AbilityPlugin follow = followAbility();
    if (follow == null) return;
    if (on && !follow.isActive() && follow.isUsable()) follow.activate();
    if (!on && follow.isActive()) follow.deactivate();
}, () -> followAbility() != null && followAbility().isActive());
sector.addTransientScript(new JointCampaignSteeringScript());

static AbilityPlugin followAbility() {
    CampaignFleetAPI fleet = Global.getSector().getPlayerFleet();
    return fleet == null ? null : fleet.getAbility(CoopFollowPartnerAbility.ABILITY_ID);
}
```

`getAbility`, `isActive`, `isUsable`, `activate` and `deactivate` are on `SectorEntityToken` and
`AbilityPlugin` in the 0.98a API. The other right-hand sides (`effectiveValuesWithPrefix`,
`ownerMemberIdFor`, `partnerDisplayName`, `CoopMessages.joint`) are placeholders for whatever the mod
already has. Until `setSettingsSource` is called, settings come from `-Dcoop.joint.*` flags.

## 4. Messages (`CoopMessages.Type` and the eight policy tables)

Eight types, each one string field `body` (constants in `JointWire`):

| Type | From, to | Delivery | On receive |
| --- | --- | --- | --- |
| `JOINT_ORDER` | partner, fighter | reliable; **must be dispatched during combat** | `JointHooks.offerRemoteOrder(body)`; also carries the map's `JV1` and the battle view's `JW1` open and closed lines, join requests (`JP1`, queued apart for `JoinBattleHost`), the remote pilot's keys (`JK1`) and the battle stream's watch and ack lines (`JS1`, queued apart for `JointStreamCombatPlugin`) |
| `JOINT_ORDER_ACK` | fighter, partner | reliable | `JointHooks.offerOrderAck(body)` |
| `JOINT_TACTICAL` | fighter, partner | latest wins, droppable, about 10 KB at 6 to 7 Hz while the partner's map is open, 1 Hz otherwise | `JointHooks.offerTactical(body)` |
| `JOINT_VIEW` | fighter, partner | latest wins, droppable; 20 frames a second (`coop.joint.viewRate`, 5 to 30) only while the partner's battle view is open, typically 5 to 30 KB a frame, capped at 48 KB | `JointHooks.offerView(body)`; the last 8 are kept for playback |
| `JOINT_FLEET_REQUEST` | either | reliable | `JointHooks.offerFleetRequest(body)` |
| `JOINT_FLEET_REPLY` | either | reliable | `JointHooks.offerFleetReply(body)` |
| `JOINT_DOCTRINE` | guest, host (campaign) | latest wins: coalesced, plain TCP, survives a drop | `JointHooks.offerDoctrine(body)`: the host writes it into `coop.joint.doctrine` through `setDoctrineWriter` |
| `JOINT_FRAME` | fighter, partner | latest wins: coalesced, high frequency, never replayed; at most `coop.joint.stream.inFlight` frames unacknowledged, about 100 KB each at 15 Hz while the partner's battle stream is open | `JointHooks.offerFrame(body)`: a `JI1` JPEG frame or a `JI0` notice for `JointStreamView` |

`JOINT_ORDER` needs the Phase 22 combat-frame inbound drain: call `service.beginFrame()` from the
combat frame, and dispatch a whitelist (`JOINT_ORDER`, `PING`, `PONG`) from
`CoopNetPump.deferredInbound`, re-queueing the rest with its connection-generation stamp. Outbound
from the combat frame already works through the battle bridge flush. Everything else is dispatched
by the campaign pump on the partner's side, which is running (paused) during the battle.

## 5. Partner's map (built; needs step 4 to carry data)

Wired in `CoopNetPump` by three calls to `coop.joint.JointMapController`:
- `onPartnerBattleJoined(pilot)` in `handleAllyBattleJoin`.
- `tick(battleBridge.isRemoteBattleActive(), anyOtherCoopDialogRequested)` after `tickMarkDialog`.
- `dialogs()` in `coopDialogsForBridge`.

When joint command is on, the partner gets a small dialog once per battle: "Open tactical map" or
"Close". The map opens as a large custom visual dialog (vanilla's duel-panel route) with a status
line on top. Esc closes the map, and Close ends it for that battle. The dialog ranks last in
`CoopDialogArbiter` (`JOINT_MAP`): it closes for any other coop dialog and comes back when the slot
is free. It also comes down by itself when the battle ends.

The fighter's snapshot streams whenever joint command is on: every 150 ms while the partner's map
is open, once a second otherwise, to leave the fighter's upload to the Parsec video. The partner's map
says it is open with a `JV1|open` line in a `JOINT_ORDER` body (`JointMapWatch`), repeated every 4 s,
and `JV1|closed` when it closes; without a repeat for 12 s the fighter drops back to once a second.

The 30 s expiry (`maybeExpireRemoteBattle`) is covered on the fighter's side. If the engine stops
calling `advance` while combat is paused, `CoopBattleStatusCombatPlugin` and
`JointCommandCombatPlugin` keep `BATTLE_STATUS`, remote orders and the map stream going from
`renderInUICoords` (`coop.combat.CoopStalledAdvance`). The first time that happens, each logs it once.

## 5a. Join any battle (built)

Wired in `CoopNetPump` by three calls: `battleBridge.setJoinHost(new JoinBattleHost())` next to the
mid-combat drain; `joinBattle.tick(remoteBattleId(), remoteStatus(), remoteStatusBody(),
higherDialog)` just before the map's tick (the map then also yields to `joinBattle.isRequested()`);
and `joinBattle.dialogs()` in `coopDialogsForBridge`. No message type is new: the fighting machine
adds `J`, `F`, `R` and `P` lines to every `BATTLE_STATUS` body (`JoinBattleWire`, skipped by
`CoopBattleStatus.decode`), and the other player's picks are `JP1` lines in `JOINT_ORDER`. The
hand-over to Cooperative Combat goes through engine custom data, pinned in `CoopPartnerPilotTest`
and the fork's `PartnerShipsTest`. See `docs/ARCHON_TRACK.md` "Join any battle".

## 6. Campaign controls (Coop Options page or intel)

- Follow: your `coop_follow` ability stays the one control. With `setFollowToggle` wired (step 3), a
  partner's FOLLOW_ME or STOP_FOLLOWING request switches it, and the module's built-in follow never
  runs, so only one controller steers the fleet.
- Pending asks: list `current().pendingAsks()` with `describe(partnerName)`; Accept and Decline call
  `current().answer(seq, yes)`.
- Requests to the partner, e.g. "Ask partner to follow me":
  `JointHooks.send(JointWire.JOINT_FLEET_REQUEST, new JointFleetRequest(nextSeq++, Type.FOLLOW_ME, "", 0, 0, "", "").encode())`.
  `GO_TO_ENTITY` takes a planet, station or jump point id (the same on both clients); `INTERCEPT`
  takes the NPC fleet's coop id, which the receiver maps to its local mirror before it reaches
  `JointCampaignSteeringScript`.
- Replies (`JOINT_FLEET_REPLY`) can be shown as a campaign message; nothing in the module needs them.
- Shared doctrine (design J8): a "Shared doctrine" block on the Coop Options page, with one button
  each for the hull line, the combat-readiness line, the stance and which fleets it covers
  (`JointDoctrineEdit`). Both players can press them. The host's press writes the policy. A guest's
  press sends the whole new line as `JOINT_DOCTRINE` (`JointHooks.proposeDoctrine`), and the block
  says "Sent to the host" until the snapshot brings it back. The change feed line names nobody:
  "Co-op: the shared doctrine is now ...".

## 7. Optional: Cooperative Combat fork

Set ship custom data `coop.flownByPlayer` to the player index when a player takes a ship and remove
it on release. `JointRosterReader` already detects `CoOpShipAI` through `ShipAIWrapper.getAI()`
with `java.lang.invoke`; the key makes it independent of that class name.

## 8. Tests

`src/test/java/coop/joint` is plain JUnit 5 with no game types. It runs in the normal
`gradlew test`. To check against the API source without a game install, see `verify.sh` in the
project folder.

## 9. Docs to touch when this merges

- `docs/CODEBASE_MAP.md`: add a `coop.joint` entry under "Packages by Responsibility" (pure order
  rules, `JointHooks` seam, the two combat plugins and the campaign steering script), the five
  `JOINT_*` types under "Wire Protocol", and bump the "Last checked" line.
- `docs/ARCHON_TRACK.md`: add the probe rows from `JOINT_COMMAND.md` ("Live checks") to "Live checks
  still owed", so one play session settles both lists.
- `docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md`: fold the 11 design answers (2026-11-28) and whatever comes back from
  `DECISIONS.md` into the ledger.
