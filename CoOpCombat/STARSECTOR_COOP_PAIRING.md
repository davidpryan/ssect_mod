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

The contract is two ship custom-data keys, `coop.partnerShip` and `coop.partnerFlagship`, written by
starsector-coop. Neither mod depends on the other at compile time.

Changed files: `util/PartnerShips.java` (new), `settings/PlayerConfig.java`,
`CoOpEveryFrameCombatPlugin.java`, `data/config/LunaSettings.csv`, and the test
`PartnerShipsTest.java`.

Build as before (IntelliJ module, classpath: `starfarer.api.jar`, `lwjgl.jar`, `lwjgl_util.jar`,
`log4j-1.2.9.jar` from `starsector-core`, plus LunaLib's jar). Output: `jars/StarSectorCoOpCombat.jar`.
