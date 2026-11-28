# Pairing with starsector-coop

This fork of Cooperative Combat (Nick XR, MIT) adds two per-player options for use with
[starsector-coop](https://github.com/AyoKeito/starsector-coop), the two-machine co-op campaign mod.
Both are **off by default**, and both fall back to normal behaviour in any battle where
starsector-coop has not tagged ships, so the mod plays exactly as before unless you turn them on.

| LunaLib setting (per player) | What it does |
| --- | --- |
| Partner ships only (`pN_PARTNER_SHIPS_ONLY`) | Pilot Next Ship cycles only the ships starsector-coop tagged as your fleet's |
| Auto-pilot my flagship (`pN_AUTO_PILOT_PARTNER_FLAGSHIP`) | Between 1 and 20 seconds into the battle, if you have no ship, you get your flagship |

How it is used: your fleet joins your partner's battle as AI allies (starsector-coop's ally toggle).
You watch their screen over Parsec or Steam Remote Play, and your keys reach their game as player 2.

The shipped "fly the ship you flew last battle" restore follows both options: with partner ships
only on it picks only a partner ship, and with auto-pilot on it waits until the flagship hand-off
has run. Ships flown by another mod's AI (AI-swap mods, ship packs) are not mistaken for this
mod's player AI.

Fleet orders on your own keys: with starsector-coop's joint command on, holding **Right Ctrl** and
pressing one of your player 2 keys gives your AI ships an order instead of flying your ship (for
example Right Ctrl + your Fire key sends your ships at your target, Right Ctrl + Pilot Next Ship
deploys your next ship). While Right Ctrl is held this mod ignores every player's keys, so the ship
you fly does not also fire, turn or vent. In a battle without starsector-coop nothing changes.

The contract is engine and ship custom data only. Neither mod depends on the other at compile time.

| Key | Written by | What it is |
| --- | --- | --- |
| `coop.partnerShip`, `coop.partnerFlagship` (ship custom data, `Boolean.TRUE`) | starsector-coop | the partner's ships and flagship |
| `coop.ccKeys.p2`, `coop.ccKeys.p3` (engine custom data, `Map<String, Integer>`) | this mod, at combat start | each player's bindings, action name to LWJGL key code, so starsector-coop's orders follow them |
| `coop.orderModifierKey` (engine custom data, `Integer`) | starsector-coop, when its order keys are live | the key that, while held, pauses this mod's keys |

Changed files: `util/PartnerShips.java` (new), `util/KeyToCommand.java`, `settings/PlayerConfig.java`,
`CoOpEveryFrameCombatPlugin.java`, `data/config/LunaSettings.csv`, and the test
`PartnerShipsTest.java`.

Build as before (IntelliJ module, classpath: `starfarer.api.jar`, `lwjgl.jar`, `lwjgl_util.jar`,
`log4j-1.2.9.jar` from `starsector-core`, plus LunaLib's jar). Output: `jars/StarSectorCoOpCombat.jar`.
