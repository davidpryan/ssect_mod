# Joint battles without Parsec: the options

Written 2026-11-28 for william's question: is there any way for the partner to fly in the other
player's battle other than watching it over Parsec, perhaps something Parsec-like inside the game?

Short answer: yes, two. Both are built as beta branches on a shared base:

| Branch | What it is |
| --- | --- |
| `archon/remote-pilot` | The shared base: the partner's own keyboard and mouse fly Cooperative Combat's player 2 on the fighting machine, with mouse aiming |
| `archon/battle-view` | Option 1 below: the partner's game draws the battle from streamed state. Install and test: `archon-coop/features/battle-view/README.md` |
| `claude/project-thread-37xlvh` (pull request #19) | Option 2 below, "Watch and fly": the fighting machine's screen as video inside the partner's game. Install and test: `archon-coop/BATTLE_STREAM.md` on that branch |

Both open from main's *join any battle* prompt once the partner flies a ship (the battle view also
from the joint tactical map dialog), so the partner's fleet does not have to be in the battle.

## Why this is hard

A Starsector battle runs on one machine only. The partner's fleet joins as AI allies
(*Fight Alongside*), or the partner takes one ship of the battle (*join any battle*), and the
partner's campaign waits paused until it ends. Anything the partner sees
of the battle, and anything they do in it, has to cross the network.

## The options

| # | Option | Feasible? | Effort | Feel for the partner | Network | Main risk |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | **Battle view from streamed state**: the fighter streams ships, shields, weapons, shots, beams and asteroids; the partner's game draws them with the real sprites | Yes, with the public API | Large (built) | Own camera and zoom on their own ship; real sprites; simpler effects; about 100 to 150 ms to respond | 1 to 5 Mbit/s up from the fighter | Visual gaps (no particles); modded oddities |
| 2 | **Built-in video stream**: the fighter's screen as JPEG frames over the mod's own link, shown full screen in the partner's game | Yes | Medium (being built) | Exactly the real picture, but the fighter's camera, like Parsec | 12 to 15 Mbit/s at 960x540 and 15 fps | Upload on a home connection; frame rate on the fighter |
| 3 | Both machines run the battle in lockstep | **No** | Very large | Would be perfect | Tiny | RC9's combat code calls an unseeded random number generator at 326 places in 91 engine classes and 218 in vanilla scripts, and frame time varies, so two copies drift apart within seconds |
| 4 | Command only: tactical map and order hotkeys | Already built | Done | Admiral, not pilot | Small | None new |
| 5 | Off-the-shelf streaming | Works today | None | Depends on the tool | Depends | See below |

Off-the-shelf tools (option 5):
- Steam Remote Play Together needs a Steam game, and Starsector is not on Steam.
- Parsec hosting from a Mac passes the keyboard but not gamepads. That is fine here, because
  Cooperative Combat's player 2 uses the keyboard.
- Sunshine plus Moonlight works, but Mac hosting is beta (`brew install sunshine-beta`), and it
  needs port forwarding or Tailscale.
- Apple's High Performance screen sharing needs two Apple silicon Macs, about 75 Mbit/s and UDP
  5900 to 5902.
- Chrome Remote Desktop and RustDesk are free fallbacks with more lag.

## What the engine allows (checked against the RC9 jars)

- **Lockstep is out** (option 3), for the reason in the table.
- **Drawing the battle elsewhere is possible with public calls** (option 1). Every ship's hull
  sprite name, size and centre, each weapon's sprite and angle, shield arc and colours, engine
  nozzles, projectile and missile sprites and colours, beams and asteroids are all readable. On the
  partner's side, `SpriteAPI` draws them, and a texture the game has not used yet loads the first
  time it is bound. The engine aims a ship's selected weapon group at that ship's mouse target even
  under AI control (`Ship.advance` passes it to `WeaponGroup.advance`), which is how mouse aiming
  works for the remote pilot.
- **Screen capture is possible** (option 2). RC9 ships LWJGL 2.9 with framebuffer objects, blits
  and pixel buffers, and the engine itself uses `glReadPixels` for screenshots. The script
  sandbox allows `javax.imageio`, so JPEG needs no extra library.
- The sandbox still refuses `java.io` (bar an allow-list), `java.nio.file.Files`,
  `java.lang.reflect`, `javax.script` and `java.util.prefs`. Threads are allowed but a mod thread
  that throws dies silently, so all of this runs on the game thread.

## Measured

- JPEG at 960x540: about 4 ms to encode and 4 ms to decode a frame, about 100 KB each, so 12 to
  15 Mbit/s at 15 fps.
- Pure-Java H.264 (JCodec): about 50 ms a frame at 720p. Too slow.
- Battle view frames: a few KB in an empty field to about 30 KB in a busy one, capped at 48 KB, 20
  a second by default.

## Recommendation and path

1. **Beta-test both branches** (this step). The battle view is the better long-term answer: it costs
   a fraction of the upload, gives the partner their own camera, and degrades gracefully over the
   internet. The video stream is the safer fallback where the simplified picture is not good
   enough, mainly on one Mac or a LAN.
2. After the first live test, fix what it shows: missing sprites, input feel, the playback delay.
3. Then polish the winner: particles and hit flashes for the battle view (the engine exposes enough
   to fake the common ones), or better compression and a lower resolution option for the stream.
4. Possible later: a "puppet battle" where the partner's game runs a real combat engine whose ships
   are posed from the stream every frame. The API has every setter it needs (positions, facing,
   hitpoints, phase, shield facing, forced weapon fire, an external camera), so it would show the
   real effects, but it is a large job and only worth it if the battle view's visuals are the
   blocker.
