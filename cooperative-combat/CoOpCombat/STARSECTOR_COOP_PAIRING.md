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

Fleet orders on your own keys: with starsector-coop's joint command on, holding **Right Ctrl or
Right Option** (Right Alt on a PC; either one works on every computer, because a Mac keyboard has no
Right Ctrl) and pressing one of your player 2 keys gives your AI ships an order instead of flying
your ship (for example the modifier + your Fire key sends your ships at your target, the modifier +
Pilot Next Ship deploys your next ship). While the modifier is held this mod ignores every player's
keys, so the ship you fly does not also fire, turn or vent. In a battle without starsector-coop
nothing changes.

Mac keyboards: player 2's shipped keys are on the numpad and Insert, which a Mac keyboard lacks. The
per-player LunaLib choice **Keyboard layout** (`pN_KEY_LAYOUT`) decides what keys still at those
defaults mean:

| Choice | Keys still at the PC defaults |
| --- | --- |
| Automatic (default) | the Mac keys below when the game runs on a Mac, the PC keys otherwise |
| PC | always the PC keys (a PC keyboard plugged into a Mac) |
| Mac | the Mac keys on any computer (a partner typing on a Mac keyboard over Parsec into a PC) |

A key you change in LunaLib is always used as you set it, and a Mac key that one of your changed keys
already uses stays where it is.

Some of player 2's keys are also the game's own: Enter retreats player 1's flagship in its retreat
zone, and on the Mac keys N, I, M, H and L are tactical-map shortcuts. While player 2 or 3 flies a
ship, the game does not see the keys they have bound (Escape aside), so a press only moves their
ship. That is the General setting **Hide player keys from the game**, on by default; with it off,
the game acts on those presses too. Map panning on the numpad and arrows reads the keyboard
directly and cannot be hidden. The Mac keys:

| Action | PC (shipped) | Mac |
| --- | --- | --- |
| Accelerate, Accelerate Backwards | Numpad 8, Numpad 2 | I, K |
| Turn Left, Turn Right | Numpad 4, Numpad 6 | J, L |
| Strafe Left, Strafe Right | Numpad 7, Numpad 9 | H, ' |
| Decelerate | Numpad 5 | M |
| Fire | Numpad 0 | ; |
| Pilot Next Ship | Insert | N |
| Toggle Shield or Phase Cloak | Numpad + | , |
| Use System | Numpad . | . |
| Vent Flux | Numpad / | / |
| Hold Fire | Numpad - | - |
| Toggle Autofire | Numpad * | = |
| Toggle Fighter Behavior | Numpad 3 | P |
| Next Weapon Group, Next Target, Previous Target | Enter, ], [ | the same |

The battle log line `Player 2 keys: Mac keys for any left at the PC defaults [...]` (or `as set`)
says which keys a battle uses.

Flying from your own computer: when starsector-coop sends your keys and mouse from your own game
(its battle view or battle stream), they count as player 2's keys exactly as if they were pressed on
the host's keyboard, and your mouse aims. Your mouse becomes the ship's cursor, so the game turns the
selected weapon group toward it (each weapon at its own turn rate, inside its arc) instead of the
fork locking it forward. Fire shoots at your mouse, an omni shield faces your mouse instead of the
nearest enemy, and a ring with a cross marks where you aim. With no input for 0.7 seconds the ship
goes back to forward-locked weapons, so a dropped link lets go of it, and in a normal game the ship
then waits for you. Test runs only (starsector-coop's test bridge on and the partner's game on the same computer,
which writes `coop.remotePilot.testAiWhenAway`): after 3 seconds with no input the ship's own AI flies it, with
the weapon groups back on their default autofire, and the next input hands it straight back (log
lines `(test run) ... the AI flies <ship> until they are back` and `is back; they fly <ship> again`),
so a test battle keeps moving while the runner has the other window in front. A seat nobody flew
from another computer is never handed over. The host's own player 2 keys
keep working at the same time, and `coop.pilotedShip.p2` tells starsector-coop which ship to centre
the partner's view on.

Join any battle: with starsector-coop, when either player fights, the other gets a prompt in their
own (paused) game listing the ships of that battle they may fly, even with their fleet far away.
starsector-coop hands the pick to player 2 here: it writes `coop.pilotRequest.p2`, and this mod gives
player 2 that ship (letting go of the one they flew) in its render pass, so a pick also lands while
combat is paused. It answers in `coop.pilotResult.p2` and says every frame which ship each player
flies. A ship deployed a moment ago is waited for until it has an AI. A pick is honoured even with
Partner ships only on (that filters only Pilot Next Ship), and after one the auto-pilot hand-off and
the last-ship restore leave that player alone for the battle. In a battle without starsector-coop
nothing is written and nothing changes.

The contract is engine and ship custom data only. Neither mod depends on the other at compile time.

| Key | Written by | What it is |
| --- | --- | --- |
| `coop.partnerShip`, `coop.partnerFlagship` (ship custom data, `Boolean.TRUE`) | starsector-coop | the partner's ships and flagship |
| `coop.ccKeys.p2`, `coop.ccKeys.p3` (engine custom data, `Map<String, Integer>`) | this mod, at combat start | each player's bindings, action name to LWJGL key code, so starsector-coop's orders follow them |
| `coop.orderModifierKeys` (engine custom data, `List<Integer>`) | starsector-coop, when its order keys are live | every key that, while held, pauses this mod's keys (Right Ctrl and Right Option by default) |
| `coop.orderModifierKey` (engine custom data, `Integer`) | starsector-coop, beside the list | the first of them, for an older fork that reads one key |
| `coop.ccPilotRequests` (engine custom data, `Boolean.TRUE`) | this mod, at combat start | it takes pilot requests |
| `coop.pilotRequest.p2`, `.p3` (engine custom data, `String`) | starsector-coop | `"<seq>\|<shipId>"`: that player flies the ship; `"<seq>\|"`: they let go of theirs. Removed here once answered |
| `coop.pilotResult.p2`, `.p3` (engine custom data, `String`) | this mod | `"<seq>\|OK\|<shipId>"` or `"<seq>\|REFUSED\|<reason>"` |
| `coop.pilotedShip.p2`, `.p3` (engine custom data, `String`) | this mod, every frame | the id of the ship that player flies; absent when none. Join any battle's list and the partner's battle view both read it |
| `coop.remotePilot.p2`, `coop.remotePilot.p3` (engine custom data, `Map`) | starsector-coop, each frame while the partner flies from their own game | `actions` (`Set<String>` of action names held now), `aim` (`float[2]` world point, absent when not aiming), `atMillis` (`Long` wall clock it arrived), `seq` (`Long`); older than 700 ms counts as nothing held |
| `coop.remotePilot.testAiWhenAway` (engine custom data, `Boolean.TRUE`) | starsector-coop, each frame of a joint battle, only while its test bridge is on and the partner is on the same computer | the AI may fly a remotely flown ship whose pilot sent nothing for 3 s; never written in a normal game |
| `coop.remotePilot.seenAt.p2`, `.p3` (engine custom data, `Long`) | this mod, in a test run, while that seat has live remote input | when it last had some; 3 s past it the AI flies the ship. starsector-coop never reads it |

Changed files: `util/PartnerShips.java` (new), `util/MacKeys.java` (new), `util/RemotePilot.java` (new),
`util/KeyToCommand.java`, `settings/PlayerConfig.java`, `CoOpShipAI.java`, `PlayerShip.java`,
`CoOpEveryFrameCombatPlugin.java` (pilot requests in `handleShipChange`), `data/config/LunaSettings.csv`,
and the tests `PartnerShipsTest.java`, `MacKeysTest.java` and `RemotePilotTest.java`.

Build as before (IntelliJ module, classpath: `starfarer.api.jar`, `lwjgl.jar`, `lwjgl_util.jar`,
`log4j-1.2.9.jar` from `starsector-core`, plus LunaLib's jar). Output: `jars/StarSectorCoOpCombat.jar`.
