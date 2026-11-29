# Test guide 2: two Macs on the same Wi-Fi

For Starsector **0.98.5a-RC9**. **Mac A** is the Mac from guide 1 and hosts. **Mac B** is the second
Mac and joins. Both are on the same Wi-Fi network, so this tests the real network connection between
two computers: the same code path as over the internet, without the internet's delay. The end of
this guide says what changes over the internet, and how to try a real internet path from home.

Do guide 1 (`TEST_GUIDE_ONE_MAC.md`) Part 1 first, so the basics are known to work. The test runner
only drives two games on one Mac (its bridge is 127.0.0.1 only), so everything here is by hand. The
check IDs that start with NET are this guide's own; the rest are from
`starsector-coop/docs/ARCHON_TRACK.md`, "Live checks still owed".

Every command runs in Terminal from `~/ssect_mod`. Quit the game before `install`, `role`, `seed` or
`testoff`. On Mac A, only open the main game (`/Applications/Starsector.app`); leave the guest copy
closed.

| Part | What | About |
| --- | --- | --- |
| 1 | Install on Mac B | 20 min, first time only |
| 2 | The same build on both Macs | 5 min |
| 3 | Roles and the address | 5 min |
| 4 | Connect | 5 min |
| 5 | Network smoke checks | 30 min |
| 6 | Link drops (only two computers can do these) | 20 min |
| 7 | Hidden bases and support fleets | one check, in issue #100 |
| 8 | Over the real internet | reading, plus an optional 20 min try |

## Part 1. Install on Mac B (first time only)

1. Install Starsector 0.98.5a-RC9 in `/Applications`. Start it once and quit, so its `mods` folder
   exists.
2. Install the build tools: `xcode-select --install`, then `brew install --cask temurin@17`.
3. Get the code and look:
   ```sh
   cd ~ && git clone https://github.com/whryan/ssect_mod.git && cd ssect_mod
   ./archon-coop/mac/coop-mac.sh check
   ```
4. Unzip **the same LazyLib and LunaLib zips Mac A uses** (AirDrop them over) into the `mods` folder
   that `check` printed. For the Nexerelin checks, add the same **Nexerelin 0.12.3** and **MagicLib**,
   and tick Nexerelin in the launcher. Both Macs need exactly the same mods ticked.
5. Build and install:
   ```sh
   ./archon-coop/mac/coop-mac.sh install
   ```

**Pass:** `check` shows no `NOT FOUND` or `Missing:` line, and `install` ends with `Done.`

## Part 2. The same build on both Macs

The connect compares the two builds. A checkout with any changed or extra file builds as
`<commit>-dirty`, and the other Mac then refuses it. On **both** Macs:

```sh
cd ~/ssect_mod
git checkout main
git pull
git status --short
```

`git status --short` must print nothing. On Mac A it often lists `coopbot-reports/`, the runner's
reports from guide 1: move them out with `mv coopbot-reports ~/Desktop/`. A `.DS_Store` file left by
Finder counts too: delete it. Then, on both:

```sh
./archon-coop/mac/coop-mac.sh install
git log -1 --oneline
```

**Pass:** `git log` prints the same line on both Macs.

Do this after every `git pull`, on both Macs. A pull alone does not change the mod inside the game,
so without `install` the game keeps running the old build.

## Part 3. Roles and the address

**Mac A** (host): guide 1's test tools off, the host role, a fresh seed (it prints the seed for
Mac B), and this Mac's addresses (use the "Same network" line, for example 192.168.1.20):

```sh
./archon-coop/mac/coop-mac.sh testoff
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host
./archon-coop/mac/coop-mac.sh seed new
./archon-coop/mac/coop-mac.sh address
```

**Mac B** (guest), with Mac A's address and seed:

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app guest 192.168.1.20
./archon-coop/mac/coop-mac.sh seed MN-1234567890
./archon-coop/mac/coop-mac.sh check
```

**Pass:** Mac B's `check` shows `Plays as: guest` with Mac A's address and the same seed, and both
Macs show `Test tools:   none (ready for real play)`.

A password is optional at home. To set one, run
`./archon-coop/mac/coop-mac.sh password /Applications/Starsector.app <password> <your name>` on both
Macs, with the same password and different names.

To carry on guide 1's campaign instead of starting a new one, copy that campaign's save folder from
Mac A's guest copy (`~/Applications/Starsector-Guest.app/saves/`) into Mac B's
`/Applications/Starsector.app/saves/`, skip `seed`, and use **Load Game** below. This has not been
tried yet; if the pair is refused, start a new campaign.

## Part 4. Connect

1. **Mac A:** open Starsector. In the launcher check that **LazyLib**, **LunaLib**,
   **Cooperative Combat** and **Starsector Coop V1** are ticked (plus Nexerelin and MagicLib if you
   use them), then **Play**, **New Game**, and the last option, **Continue (host coop game on port
   7777)**. If macOS asks whether java may accept incoming connections, choose **Allow**.
2. **Mac B:** the same, with **Continue (join coop host 192.168.1.20:7777)**.
3. In the lobby, the guest presses **Ready** and the host presses **Start session**.

On each Mac, keep a short name for its log in the Terminal window (later checks search it):

```sh
LOG="$(find /Applications/Starsector.app -name starsector.log | head -1)"
```

| ID | Check | Pass |
| --- | --- | --- |
| NET1 | Read the corner line on both Macs | `HOST · session active · N ms · loss 0% · udp` on Mac A and the same with `GUEST` on Mac B, with N under about 20; both maps show the same sector |

If it does not connect:

| What you see | What to do |
| --- | --- |
| The guest waits, then times out | With the host's lobby open, run `nc -vz 192.168.1.20 7777` on Mac B (Mac A's address). `succeeded` means the network is fine: send both logs. Anything else: check the address with `address` on Mac A; on Mac A, System Settings, Network, Firewall, Options must list java as allowing incoming connections; and both Macs must be on the same network, not a guest network (those often keep devices apart) |
| `tcp fallback` instead of `udp` in the corner line | UDP is blocked between the two Macs (the firewall entry for java, or the router). It still plays, with more lag |
| Refused because the mods differ | The refusal names what differs: match the mods, then Part 2 again |
| Refused because the builds differ, with the same `git log` line | One Mac's `git status --short` was not empty: Part 2 again |
| A seed mismatch dialog | Mac B: `seed <Mac A's seed>`, then New Game again |
| `password rejected` | The same password on both Macs, or none on both |

## Part 5. Network smoke checks (30 min)

What the runner checks on one Mac, now over the network. Archon mode is on by default.

| ID | Do this | Pass |
| --- | --- | --- |
| NET2 | Compare credits on both | The same sum within 15 s |
| NET3 | Guest: **Partner Exchange**, **Send cargo**, 10 supplies; then **Give ships**, one ship | Both arrive on the host, with a feed line on each side; the ship keeps its fit |
| NET4 | Guest: **Follow Partner**; the host flies around for a minute, then stops | The guest's fleet trails at an even pace with no jumps or stutter, and parks once when the host stops |
| NET5 | Fly the fleets apart; the guest presses **Teleport to Partner** | The guest lands beside the host; while apart, the partner line under the corner line and the edge arrow point at the partner |
| NET6 | Host attacks a small fleet with the guest close by and **Fight Alongside** on. The guest joins and picks **Fly it from here (battle view)**, then flies for a minute | The ship answers the keys at once; the view's top line shows a steady `N ms behind`, about 70 to 150 on Wi-Fi (400 is the ceiling); the host sees the guest's ship move smoothly |
| NET7 | The same the other way: the guest attacks, the host joins and flies | The same |
| NET8 | LI2 to LI4 from guide 1: the host docks at a market, the guest presses L, follows and suggests an option | The copy keeps up within a moment of the host's reading |
| NET9 | INV1: the guest opens Intel, Coop, **Partner: `<host>`** | The host's cargo and ships, updated a few seconds ago |
| NET10 | M1: the host takes a contact mission | It shows on the guest within about 3 s |
| NET11 | Host saves. Both quit; load host first, then guest, and connect | It connects with no pair warning; the same date and wallets on both |

## Part 6. Link drops (20 min)

Turn Wi-Fi off and on from the menu bar of the Mac named in the check. Leave the game running.

| ID | Do this | Pass |
| --- | --- | --- |
| NET12 | On the map, Mac B's Wi-Fi off for 30 s, then on | After about 15 s both show a reconnect countdown and the map holds paused. With Wi-Fi back the session carries on by itself: fleets in place, wallets equal, nothing bought or given twice |
| NET13 | The same with Mac A's Wi-Fi | The same |
| NET14 | Mac B's Wi-Fi off; on the countdown press **End session now**; then Wi-Fi on | The session ends on both; the guest's game reconnects through the lobby (Ready, Start again) and play goes on in the same world |
| NET15 | On the map, close Mac B's lid for 30 s, then open it | Either a countdown and a resume as in NET12, or the session ends once and the guest reconnects; nothing doubled. Not tried live yet, so note which one happened |
| OC4 | The guest flies a ship in the host's battle from the battle view; Mac B's Wi-Fi off | Within about 6 s the host's battle pauses once with `<name> lost connection while flying a ship. Battle paused.`; after the host unpauses, the guest's ship sits still |
| OC5 | The same, then Mac B's Wi-Fi back on within the reconnect wait | The host sees `<name> is back in contact.` and the guest can fly again |
| LI10 | The guest listens in on the host's market dialog; Mac A's Wi-Fi off | The copy closes with `Lost the link to <host>.`; after the reconnect, the host's next conversation gives the guest a fresh feed line |
| INV8 | Mac B's Wi-Fi off for 30 s, then on | The cargo view on the guest's Partner entry is back within about 5 s of the resume |
| NX13 | Nexerelin campaign only: the guest forms or joins an alliance and turns Mac B's Wi-Fi off at once, before the feed line comes; then on | The action runs once: on Mac A, `grep "ran the guest's Nexerelin action" "$LOG"` has one line for it (a resend says `already handled; same answer`); the guest's feed line comes after the reconnect |

## Part 7. Hidden bases and support fleets

The fix is on `main` since pull request #102 ("Hidden bases in one place; support fleets work for the
guest"). Do HB1 to HB4 and SF1 to SF10 on one Mac first (guide 1, Part 5). The one check that needs
two computers is **SF11**, written out in issue #100: the guest calls a support fleet and Mac B's
Wi-Fi goes off for 20 seconds straight after.

## Part 8. Over the real internet

What changes when the guest is in another house:

- **The address.** Use **Tailscale** on both Macs, signed in to the same tailnet, and give the guest
  the host's `100.x.y.z` address (`address` lists it first). Or forward port 7777 for **both TCP
  and UDP** on the host's router and use the router's public address; then set a password, because
  anyone who can reach the port can knock. `starsector-coop/docs/player/CONNECT.md` has the details.
- **Delay.** Wi-Fi adds a few ms; the internet often adds 20 to 150. The partner's fleet shows up a
  little later, the battle view's `ms behind` grows by about the one-way trip, and flying from the
  battle view feels later.
- **Upload.** The computer that fights sends the battle view's pictures, up to about 0.6 MB/s. A
  slow home upload shows as a `ms behind` that keeps rising.
- **Loss.** If UDP stops getting through for 10 s, the link falls back to TCP and the corner line
  says `tcp fallback`: laggier, but still playing.
- **Not tried live yet:** a router's port mapping expiring during a long session (Tailscale avoids
  this), and a Mac going to sleep and reconnecting (NET15 tries the second at home).

**A real internet path without leaving the house (optional).** Put Mac B on a phone's hotspot
instead of the Wi-Fi, install Tailscale on both Macs, and point the guest at Mac A's Tailscale
address with `role /Applications/Starsector.app guest 100.x.y.z`. The traffic then goes over the
mobile network. Repeat NET1, NET6 and NET12. **Pass:** it connects, the corner line shows a higher
`ms` with `udp`, the battle view's `ms behind` stays steady, and the drop resumes. Afterwards, set the
guest back to Mac A's same-network address.

## What to send back

- The IDs that failed.
- From **both** Macs: `./archon-coop/mac/coop-mac.sh logs` (a zip on each Desktop). Say which zip is
  Mac A and which is Mac B.
- If the connect failed: the output of `./archon-coop/mac/coop-mac.sh check` on both Macs, and
  what `nc -vz` printed.
