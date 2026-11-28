# Mac quickstart: build, install and smoke-test the Archon co-op

For Starsector **0.98.5a-RC9** on a Mac. One script, `archon-coop/mac/coop-mac.sh`, does the build,
the install and the two-window setup. Nothing here has been run on a Mac yet, so the first command
only looks and changes nothing. If any line it prints says `NOT FOUND`, send the output back before
going further.

## 0. One-time setup

1. Install the build tools: `xcode-select --install` (gives you git and python3), then
   `brew install --cask temurin@17` (Java 17 for building; the game keeps its own Java).
2. Get the code:
   ```sh
   cd ~ && git clone https://github.com/whryan/ssect_mod.git && cd ssect_mod
   ```
   Use the `main` branch.
3. Start Starsector once and quit, so its `mods` folder exists.
4. Download **LunaLib** and **LazyLib** from their forum threads, and unzip both into the game's
   `mods` folder. Step 1 below prints where that folder is. LunaLib needs LazyLib: without it the
   game stops at load with `Fatal: kotlin/jvm/internal/Intrinsics`. With Nexerelin, add
   **MagicLib** too.

## 1. Look before changing anything

```sh
cd ~/ssect_mod
./archon-coop/mac/coop-mac.sh check
```

If your app is not at `/Applications/Starsector.app`, put its path after `check`.
`ls -d /Applications/*tar*` shows the exact name.

**Pass:** every line has a path, and `Game Java` names a version of 17 or higher.
**Fail:** any `NOT FOUND` or `Missing:` line. Send the output and stop here.

## 2. Build and install

```sh
./archon-coop/mac/coop-mac.sh install
```

This does five things:
- builds starsector-coop with Gradle against your game's jars;
- builds the Cooperative Combat fork against your game's jars and LunaLib;
- copies both into `mods/coop` and `mods/CoOpCombat`;
- puts `coop-forks.jar` first on the game's classpath (the original launch file is saved next to
  it as `.coop-backup`);
- ticks `lunalib`, `lw_lazylib`, `CoOpCombat` and `coop` in `enabled_mods.json`, plus `MagicLib` when
  Nexerelin is ticked.

`install` stops before building if LunaLib or LazyLib is missing. `enable` ticks the mods again
without rebuilding.

The first run downloads Gradle, so it takes a few minutes.

**Optional:** to run the unit tests, use `./archon-coop/mac/coop-mac.sh test`. Expect about 4,800
tests. A few tests that check Windows paths may fail on a Mac; send the names of any that fail.

## 3. Single-window check

1. Open Starsector the usual way.
2. In the launcher, untick **Fullscreen**, then check the mod list. **LazyLib**, **LunaLib**,
   **Cooperative Combat** and **Starsector Coop V1** should all be ticked, with no red version warning.
3. Press **Play**, start a **New Game**, and get to the campaign map.
4. Open the intel screen (`E`), pick the **Coop** tag, and open **Coop Options**.

**Pass:** the page lists *Archon mode*, *Shared treasury*, *Shared experience* and the rest, and
*Partner Exchange*, *Fight Alongside* and *Follow Partner* are on the ability bar.

Then search the log (`find /Applications/Starsector.app -name starsector.log` prints where it is):

```sh
grep -E "CoopModPlugin loaded|game version check|CoopNetPump registered|ERROR" <that log>
```

**Pass:** `CoopModPlugin loaded`, `Coop game version check: mod built for 0.98.5a-RC9, game is
0.98.5a-RC9`, `CoopNetPump registered`, and no `ERROR` line naming coop.
**Fail:** a crash at load, the version line naming two different versions, or
`is coop-forks.jar on the JVM classpath?`. Send the log.

## 4. Two windows on one Mac (host and guest over 127.0.0.1)

```sh
./archon-coop/mac/coop-mac.sh guest-copy        # makes ~/Applications/Starsector-Guest.app
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host
./archon-coop/mac/coop-mac.sh role ~/Applications/Starsector-Guest.app guest
```

These commands set up the two windows:
- The copy is a full second game, about the size of the install. Check the `Mods folder` line the
  copy prints. If it is inside the copy, the two games have separate mods and saves, which is what
  you want.
- `role` puts the connection flags (port 7777, address 127.0.0.1) and one shared sector seed on each
  copy's launch line.
- `role <app> off` removes the flags again, for normal play.
- For two Macs, skip the copy. Run `role <app> host` on one, and `role <app> guest <host's address>`
  on the other.

Two games need a lot of memory, so close other apps first. Then:

1. Open the host app with `./archon-coop/mac/coop-mac.sh launch host`, press **Play**, and start a **New
   Game**.
2. Open the guest app with `./archon-coop/mac/coop-mac.sh launch guest`, press **Play**, and start a
   **New Game**.
3. Both games load paused into the co-op lobby. In the host window, press **Start**.

**Pass:** the corner status line reads `HOST · waiting for guest`, then `session active` in both
windows, and the two campaign maps show the same sector.
**Fail:** a refusal message (it names what differs), or the guest still waiting after a minute.
Send both `starsector.log` files.

## 5. First Archon checks (both windows)

| # | Do this | Pass | Fail |
| --- | --- | --- | --- |
| 1 | Host: Coop Options, turn on **Archon mode** | Every shared rule reads on, in both windows | Any rule stays off |
| 2 | Compare credits in both windows | The same sum in both | Different numbers after 15 s |
| 3 | Guest: **Partner Exchange**, send 10 supplies | They arrive in the host's cargo | Nothing arrives |
| 4 | Guest: **Follow Partner**; host flies somewhere | The guest's fleet trails the host | It stays put |
| 5 | Guest: **Fight Alongside**; host attacks a small pirate fleet nearby | The banner says the partner's fleet joined | No banner |

The longer test plan, with 25 checks, is in `INSTALL_AND_TEST.md`. Search the logs for `shared
treasury`, `gift`, `follow` and `joint` when a check fails.

## Undo

- To get the original launch file back, copy `<launch file>.coop-backup` over it; the `check`
  output names the launch file.
- To remove the mods, delete `mods/coop` and `mods/CoOpCombat`.
- To remove the second game, delete `~/Applications/Starsector-Guest.app`.

## If a window opens but nothing can be clicked

A game opened from Terminal can come up without focus, so clicks do nothing. `launch` brings the
window to the front after 8 seconds. If that does not work, click the game's icon in the Dock once
(or Cmd+Tab to it). Opening the app from Finder also works.

## If macOS refuses to open a copy

Run `xattr -dr com.apple.quarantine ~/Applications/Starsector-Guest.app`, then right-click the app
and choose **Open**. The original was set to open under Rosetta; check the copy's Get Info has the
same box ticked.
