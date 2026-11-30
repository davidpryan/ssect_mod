# Mac quickstart: build, install and play the Archon co-op

For Starsector **0.98.5a-RC9** on a Mac. One script, `archon-coop/mac/coop-mac.sh`, does the build,
the install and the two-window setup. `coop-mac.sh help` lists every command.

Two players, each on their own Mac, only need the short guide in `PLAY_ON_TWO_MACS.md`.

## The short way (two windows on one Mac)

After the one-time setup in section 0, these are the only commands you need:

- First time: `./archon-coop/mac/coop-mac.sh setup` builds, installs, makes the guest copy and sets both roles.
- Every time you play: `./archon-coop/mac/coop-mac.sh launch both`.
- After each `git pull`: `./archon-coop/mac/coop-mac.sh install`. It updates the guest copy too.
- When something goes wrong: `./archon-coop/mac/coop-mac.sh logs` puts one zip on your Desktop to send back.

Run them from `~/ssect_mod`.

Quit both games before `setup`, `install` or `role`. The rest of this page explains each step and
what pass and fail look like.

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
./archon-coop/mac/coop-mac.sh check
```

If your app is not at `/Applications/Starsector.app`, put its path after `check`.
`ls -d /Applications/*tar*` shows the exact name.

**Pass:** every line has a path, and `Game Java` names a version of 17 or higher. `Plays as` reads
`single player` until you set a role.
**Fail:** any `NOT FOUND` or `Missing:` line. Send the output and stop here.

## 2. Build and install

```sh
./archon-coop/mac/coop-mac.sh install
```

This does six things:
- builds starsector-coop with Gradle against your game's jars;
- builds the Cooperative Combat fork against your game's jars and LunaLib;
- copies both into `mods/coop` and `mods/CoOpCombat`;
- puts `coop-forks.jar` first on the game's classpath (the original launch file is saved next to
  it as `.coop-backup`);
- ticks `lunalib`, `lw_lazylib`, `CoOpCombat` and `coop` in `enabled_mods.json`, plus `MagicLib` when
  Nexerelin is ticked;
- if the guest copy exists, copies the new mods into it, so the two games never differ.

`install` stops before building if LunaLib or LazyLib is missing. `enable` ticks the mods again
without rebuilding. The first run downloads Gradle, so it takes a few minutes.

**Optional:** to run the unit tests, use `./archon-coop/mac/coop-mac.sh test`. Expect about 4,800
tests. A few tests that check Windows paths may fail on a Mac; send the names of any that fail.

## 3. Single-window check

1. Open Starsector with `./archon-coop/mac/coop-mac.sh launch host`, or the usual way.
2. In the launcher, untick **Fullscreen**, then check the mod list. **LazyLib**, **LunaLib**,
   **Cooperative Combat** and **Starsector Coop V1** should all be ticked. A yellow version note on
   LazyLib is fine; a red one is not.
3. Press **Play**, start a **New Game**, and get to the campaign map.
4. Open the intel screen (`E`), pick the **Coop** tag, and open **Coop Options**.

**Pass:** the page lists *Archon mode* (on by default), *Shared treasury*, *Shared experience* and
the rest, and *Partner Exchange*, *Fight Alongside* and *Follow Partner* are on the ability bar.
Hover over Partner Exchange: outside a session its tooltip says
`Unavailable: there is no co-op session. Host or join one to use it.`

Then search the log (`find /Applications/Starsector.app -name starsector.log` prints where it is):

```sh
grep -E "CoopModPlugin loaded|game version check|CoopNetPump registered|ERROR" <that log>
```

**Pass:** `CoopModPlugin loaded`, `Coop game version check: mod built for 0.98.5a-RC9, game is
0.98.5a-RC9`, `CoopNetPump registered`, and no `ERROR` line naming coop. `ERROR` lines about
`flare` or `module_hightech_decor` come from the game itself and are harmless.
**Fail:** a crash at load, the version line naming two different versions, or
`is coop-forks.jar on the JVM classpath?`. Send the log.

## 4. Two windows on one Mac (host and guest over 127.0.0.1)

```sh
./archon-coop/mac/coop-mac.sh setup
```

`setup` runs `install`, makes the guest copy at `~/Applications/Starsector-Guest.app` if there is
none, and sets both roles: the original hosts on port 7777, the copy joins 127.0.0.1:7777, and both
get one fresh sector seed. The copy is a full second game, about the size of the install, with its
own mods and saves. `check ~/Applications/Starsector-Guest.app` shows `Plays as: guest`.

Before each new campaign, run `./archon-coop/mac/coop-mac.sh seed new`. It writes one fresh random
seed onto both copies, so the next New Game in both windows makes a sector you have not played. A
loaded save keeps its own sector whatever the seed says, so continuing a campaign needs nothing.

- `role <app> off` removes the flags again, for normal play.
- For two Macs, skip the copy. Run `install` and `role <app> host` on one, and `install` and
  `role <app> guest <host's address>` on the other.
- For a partner on a Windows PC, see section 6.

Two games need a lot of memory, so close other apps first. Then:

```sh
./archon-coop/mac/coop-mac.sh launch both
```

1. The host window opens first, then the guest window. In each, untick **Fullscreen** and press
   **Play**.
2. Start the host first. Either start a **New Game**, whose last option reads
   **Continue (host coop game on port 7777)**, or **Load Game** and pick the co-op save.
3. Then the guest: **New Game**, whose last option reads
   **Continue (join coop host 127.0.0.1:7777)**, or **Load Game** and the guest's co-op save.
4. Both games show the co-op lobby. The guest presses **Ready**. The host's Start option changes from
   `Waiting for ...` to **Start session**; press it, and play starts after a three second countdown.

**Pass:** the corner status line reads `HOST · session active` in the host window and the same with
`GUEST` in the guest window, and the two campaign maps show the same sector. A few seconds later
the message feed on each side says co-op is live, names the co-op abilities, and says where the
shared rules are.
**Fail:** a refusal message (it names what differs), or the guest still waiting after a minute.
Run `./archon-coop/mac/coop-mac.sh logs` and send the zip.

## 5. First Archon checks (both windows)

| # | Do this | Pass | Fail |
| --- | --- | --- | --- |
| 1 | Host: Coop Options; Archon mode is on by default | Every shared rule reads on, in both windows | Any rule stays off |
| 2 | Compare credits in both windows | The same sum in both | Different numbers after 15 s |
| 3 | Guest: hover over **Partner Exchange** | The tooltip says `Ready: <host's name> is connected.` | It says `Unavailable` during a live session |
| 4 | Guest: **Partner Exchange**, **Send cargo**, pick 10 supplies | The guest reads `Sent 10 Supplies to ...`; the host's feed reads `... sent you 10 Supplies.` and they are in its cargo | Nothing arrives |
| 5 | Guest: **Partner Exchange**, **Give ships**, pick two ships | Both ships move to the host's fleet; the guest reads `Gave the ... and the ... to ...` | A ship vanishes from both fleets |
| 6 | Guest: **Follow Partner**; host flies somewhere | The guest's fleet trails the host | It stays put |
| 7 | Guest: **Fight Alongside**; host attacks a small pirate fleet nearby | The banner says the partner's fleet joined | No banner |
| 8 | Fly the two fleets apart until the partner is off screen | Under the status line, `Partner <name> · <system>, ... su <direction>`; a blue arrow at the screen edge points at the partner | No partner line or arrow |

The step-by-step test guides are `TEST_GUIDE_ONE_MAC.md` (both windows on this Mac, the automated
run first) and `TEST_GUIDE_TWO_MACS.md` (a second Mac on the same Wi-Fi). The longer test plan, with
25 checks, is in `INSTALL_AND_TEST.md`. When a check fails, run `./archon-coop/mac/coop-mac.sh logs`
and send the zip with the check's number.

## 6. A partner on a Windows PC

The Windows PC does not build anything. This Mac sends it the mods it runs, in one zip:

- `./archon-coop/mac/coop-mac.sh pack` puts `coop-pack-<build>-<time>.zip` on the Desktop.
- `./archon-coop/mac/coop-mac.sh address` prints the address your partner types (Tailscale first).
- Optional: `./archon-coop/mac/coop-mac.sh password /Applications/Starsector.app pick-one Host`.
- After a test run, `./archon-coop/mac/coop-mac.sh testoff` takes the test bridge and self-test off again.

The copy you test with is the copy you play with, and a test flag stays on its launch line until it
is taken off. `coop-mac.sh check` lists any under `Test tools:`, `launch` warns about them, and a co-op
session that still has one says `Test tools are on in this game` in orange in the message feed.
`testoff` takes them all off and keeps the role, the seed and the stream quality.

The partner unzips it and double-clicks `coop-win.bat`, which installs the same mods, ticks the same
list and joins this Mac. Make a new pack after every `install`. The whole walk-through, with
Tailscale, is `WINDOWS_QUICKSTART.md`.

## 7. A release zip for players without Terminal

After `install` on this Mac, make the zip that players install with a double-click:

```sh
./archon-coop/mac/coop-mac.sh release
```

It puts `starsector-coop-mac-<build>-<time>.zip` on the Desktop. Inside: the co-op mod and
Cooperative Combat as installed in this copy, **Install Starsector Coop.command**,
**Uninstall Starsector Coop.command**, `README.md`, `PLAYING.md` and `FIRST-SESSION.md` (from
`archon-coop/mac/release/`). LazyLib and LunaLib are not in it; the installer downloads them from
their GitHub pages. No game file goes in: the build stops if any file has the name or the contents
of a file in the game's jar folder. Attach the zip to a GitHub release.

The installer writes the role into `saves/common/coop_options.json.data`, not onto the launch line,
so `coop-mac.sh check` shows `Plays as: single player` for such a copy; the game itself reads the
file. A role or seed set with `coop-mac.sh role` or `seed` on the launch line still wins over it.

## When something goes wrong

| What you see | What to do |
| --- | --- |
| A window opens but nothing can be clicked | `launch` brings each window to the front after 8 seconds. If that misses, click the game's icon in the Dock once, or Cmd+Tab to it. |
| The guest is refused with `Mod mismatch`, or asked to match the host's mod list | Quit both games and run `install`; it brings the guest copy's mods up to date. |
| `Fatal: kotlin/jvm/internal/Intrinsics` at load | LazyLib is missing or unticked. Unzip it into `mods` and run `enable`. |
| Partner Exchange is greyed out | Hover over it: the tooltip says why, for example `the session has not started`. |
| You can't find the shared rules | Intel (`E`), the **Coop** tag, then **Coop Options**. Only the host can change them. |
| You need to send logs or a recording | `logs` zips both `starsector.log` files and the recordings (kept in `<App>.app/saves/common`) into one file on your Desktop, and shows it in Finder. |

To check that both copies are set up the same way without changing anything, run
`./archon-coop/mac/coop-mac.sh doctor`. It compares their mods, classpath, roles and self-test switch.

## Undo

- To get the original launch file back, copy `<launch file>.coop-backup` over it; the `check`
  output names the launch file.
- To remove the mods, delete `mods/coop` and `mods/CoOpCombat`.
- To remove the second game, delete `~/Applications/Starsector-Guest.app`.

## If macOS refuses to open the copy

Run `xattr -dr com.apple.quarantine ~/Applications/Starsector-Guest.app`, then right-click the app
and choose **Open**. The original was set to open under Rosetta; check the copy's Get Info has the
same box ticked.
