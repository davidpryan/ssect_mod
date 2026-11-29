# Joint fleet command add-on (`coop.joint`)

This lets both players command the two fleets in a shared battle and steer each other's fleets on
the campaign map. It is a separate package in starsector-coop.

## Status

- **Merged:** the integration branch (`archon/shared-treasury-coopcombat`, `08a356d`, in
  `../starsector-coop-archon.bundle`) has the hotkeys, the partner's own tactical map (route A), the
  paused-combat keepalive, the `JOINT_*` messages with the mid-combat order drain, and the design
  answers J2, J4 and J9 (Right Ctrl plus your Cooperative Combat keys). The fork's
  `coop-partner-pilot` is at `bffd9d1` (`../coopcombat-partner-pilot.bundle`).
- **Waiting to merge:** `starsector-coop-joint-doctrine.bundle`, branch `archon/joint-doctrine`, two
  commits on `08a356d`:
  - `7ca22d9`: J8, either player edits the shared doctrine on the Coop Options page. It still needs
    the integration branch to add the `JOINT_DOCTRINE` message type, its policy rows and its dispatch
    to `JointHooks.offerDoctrine`.
  - `ad8a56d`: the shared full retreat also pulls partner ships that deploy after it began, and
    deploy-next is refused while it lasts.
  - The same commits are in `patch/` as `starsector-coop-0002` and `-0003`.
- Tests: 118 `coop.joint` tests pass against the public 0.98a-RC7 API source (`verify.sh`). The
  options page, view and every `coop.config` test pass too (143). The older bundles and patches here
  are records of commits already merged.
- **It has never run in a game.** The probe plugin is built to answer the open engine questions in
  one battle (see "Live checks" in `JOINT_COMMAND.md`).

## What's here

| File | What it is |
| --- | --- |
| `JOINT_COMMAND.md` | Design: features, engine facts, how an order flows, live-check tables (probe, hotkeys, map), known limits |
| `HOOKS.md` | What the main mod wires, step by step. Steps 1 to 5 are done; 6 (campaign request controls) and 7 are not |
| `DECISIONS.md` | The answers to J1 to J18, and what the code does for each |
| `starsector-coop-joint-doctrine.bundle` | J8 (shared doctrine, either player) and the late-ship retreat fix (to merge) |
| `starsector-coop-joint-decisions.bundle` | J2, J4 and J9 for starsector-coop (merged as `0700412`) |
| `coopcombat-partner-orders.bundle` | The fork's side of J4 (merged as `bffd9d1`) |
| `patch/` | Every commit above as a patch |
| `starsector-coop-joint-map.bundle` | Record of the map commit `34bf31e` (already merged) |
| `verify.sh` | Compiles the package against the API source and runs its tests, with no game install |
| `src/main/joint`, `src/test/joint` | Plain copies of the current `coop.joint` sources, for reading |

## Apply it

Fetch branch `archon/shared-treasury-coopcombat` from `../starsector-coop-archon.bundle`; it already
contains this add-on and the Right Ctrl keys. Then fetch `archon/joint-doctrine` from
`starsector-coop-joint-doctrine.bundle` until it is merged. To check `coop.joint` without a game install, run `./verify.sh <checkout>`
(needs git, curl and JDK 17+). On Windows with the game installed, run the normal
`.\gradlew.bat clean test build`.

## Quick test over Parsec (hotkeys)

1. Build the integration branch and deploy it to both test clients.
2. On the host, keep `coop.archonMode` on with `coop.joint.mode` at `CO_ADMIRALS` (both defaults). Then add
   `-Dcoop.joint.probe=read` to the host's JVM flags, so the probe answers the engine questions in
   the log.
3. The partner turns on `coop_ally` and stays close. The host engages a fleet, and the partner
   streams the host's screen.
4. Pass:
   - The log shows `Coop joint command active: mode CO_ADMIRALS`.
   - The log shows `Coop joint keys: partner 9 on their own Cooperative Combat keys, modifier 157`.
   - Over the stream, the partner holds Right Ctrl and presses Numpad 5: 3 of their own ships escort
     the ship they fly, and that ship does not slow down.
   - Right Ctrl + Insert deploys their next ship.
   - The host holds Right Ctrl and presses Home: the partner's nearby ships escort the host's ship.
   - Every order shows an accepted or refused line on screen, and the log has a matching
     `Coop joint order` line.
5. Fail: a key press does nothing, the partner's ship also fires or turns on an order press, a ship
   ignores an order the log says was applied, or the battle ends with an error. Send the host's
   `starsector.log`.

Then test the map with the table "Then the partner's map" in `JOINT_COMMAND.md`.
