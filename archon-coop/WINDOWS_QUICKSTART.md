# Windows quickstart: play the Archon co-op from a Windows PC

For Starsector **0.98.5a-RC9**. The host's Mac builds the mods as usual. The Windows PC gets them in
one zip and sets itself up with one script, `coop-win.bat`. **None of this has been run on Windows
yet.** The last section lists what was checked and what to confirm on the first evening.

## How it fits together

- On the host's Mac, `coop-mac.sh install` builds and installs the mods. Then `coop-mac.sh pack`
  zips every mod ticked on that Mac, exactly as installed there, together with the Windows script.
- On the Windows PC, `coop-win.bat` copies those mods into the game under the same folder names. It
  ticks the same mod list and puts `coop-forks.jar` first on the classpath in `vmparams`. Then it
  sets the same role flags that `coop-mac.sh role` sets, with the host's sector seed from the pack.
  Nothing is built on Windows, so the PC needs no Java, Git or Python.
- When the guest connects, the game compares the two installs: the mod list, each mod's version and
  folder name, and the co-op build. A pack made after the host's latest install makes them match. So
  **make a new pack after every `install` on the Mac**, and install it on the PC again.

## 1. On the host's Mac

```sh
cd ~/ssect_mod
./archon-coop/mac/coop-mac.sh install
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host
./archon-coop/mac/coop-mac.sh seed new
./archon-coop/mac/coop-mac.sh pack
./archon-coop/mac/coop-mac.sh address
```

`seed new` rolls a fresh sector seed (only before a new campaign), `pack` writes
`coop-pack-<build>-<time>.zip` to the Desktop, and `address` prints the address your partner types.
A password is optional: `./archon-coop/mac/coop-mac.sh password /Applications/Starsector.app pick-one Host`.

The pack carries the Mac's sector seed, and the PC takes it, so a New Game on both makes the same
sector. If you roll a new seed after sending the pack, `seed new` prints a line for the other
computer, `coop-win.bat seed MN-...`; your partner runs that line. (`coop-mac.sh seed` arrives with
the random-seed change to `coop-mac.sh`; until then the Mac keeps one fixed seed and the pack carries
that.)

Send the zip to your partner, for example through a shared drive or a chat app. With LunaLib,
LazyLib and the two co-op mods it is a few megabytes; Nexerelin adds much more. Tell your partner
the address and the password. `password ... off` removes the password again. Use the same password
on both computers, or none on both.

`setup` already gave the Mac's original copy the host role, so `role ... host` only matters if you
changed it. The two-window guest copy keeps its own role.

## 2. Connecting from two houses: Tailscale

Tailscale gives both computers a private `100.x.y.z` address that works from anywhere, with nothing
to change on either router.

1. Both install Tailscale from <https://tailscale.com/download> and sign in.
2. Put both computers on one tailnet. Either sign in with the same account on both, or the host
   invites the partner from the Tailscale admin console (<https://login.tailscale.com/admin>, then
   **Users**, then **Invite users**).
3. Find the host's address:
   - **Mac host:** click the Tailscale icon in the menu bar. The Mac's own name shows its `100.x.y.z`
     address; clicking it copies the address. `coop-mac.sh address` prints it too.
   - **Windows host:** click the Tailscale icon by the clock, or run `coop-win.bat address`.
4. Check the route from the Windows PC: open Command Prompt and run `ping 100.x.y.z`, using the
   host's address. Replies mean the two can reach each other. No reply is not proof of a problem,
   because a firewall can drop pings; the game's own connect is the real test.

**Same house:** skip Tailscale and use the host's home-network address. On a Mac host that is
`ipconfig getifaddr en0` (Wi-Fi), or `coop-mac.sh address`. On a Windows host, run
`coop-win.bat address`.

**Two houses without Tailscale:** the host forwards port 7777 for **both TCP and UDP** on the router.
See `starsector-coop/docs/player/CONNECT.md`, which also covers ZeroTier, Radmin VPN and IPv6.

Only the host has to be reachable: the guest connects out to it. When a Mac hosts for the first
time, macOS asks whether java may accept incoming connections; allow it. When a Windows PC hosts,
Windows Defender Firewall asks the same about the game's Java. Press **Allow access**. If the guest
still cannot connect over Tailscale, tick **Public** as well as **Private** in that window. You can
reopen it from Windows Security, **Firewall & network protection**, **Allow an app through
firewall**.

## 3. On the Windows PC

1. Install Starsector **0.98.5a-RC9**, the same version as the host. Start it once and quit.
2. Right-click the pack's zip and choose **Extract All**. Open the folder it made. Double-clicking a
   file while it is still inside the zip does not work.
3. Double-click **`coop-win.bat`**. If Windows warns about a downloaded file, press **Run**. If it
   shows "Windows protected your PC", press **More info**, then **Run anyway**.
4. The script finds Starsector by itself. The installer's default place is
   `C:\Program Files (x86)\Fractal Softworks\Starsector`. If yours is somewhere else, it asks you to
   paste the folder that holds `starsector.exe`.
5. Answer the questions:
   - **Who hosts:** press Enter if your partner hosts (you join as the guest), or type `host`.
   - **The host's address**, for example `100.101.102.103`.
   - **The password**: the one the host set. Press Enter if there is none.
   - **Your name** in the game, or Enter to skip.
6. If Starsector is under Program Files, Windows asks for permission to change files there. Press
   **Yes**. A second window does the install; press Enter in it when it says Done.
7. When it asks **Start Starsector now?**, press Enter.

**Pass:** the summary shows every mod with a path, `Classpath: coop-forks.jar is first on it`, and
`Plays as: guest, joining <address>:7777`. In the Starsector launcher's mod list, **Starsector Coop
V1**, **Cooperative Combat**, **LunaLib** and **LazyLib** are ticked, and nothing the host lacks.
**Fail:** a `STOP:` line. It says what to do. If it does not, run `coop-win.bat logs` and send the
zip to the host.

Everything the script changes is in the Starsector folder:

| What | Change | Undo |
| --- | --- | --- |
| `mods\<folder>` | Every mod in the pack, under the host's folder names. Your own copy of one of those mods is moved to `coop-win\replaced\<time>\` | Delete the folders, or move yours back |
| `mods\enabled_mods.json` | Exactly the host's mod list | `undo` restores your list from before the first install (`coop-win\enabled_mods.original.json`) |
| `vmparams` | `..\mods\coop\jars\coop-forks.jar;` first on the classpath, which is the same edit as the Fix button in the mod's own `Coop Launcher.cmd`. The role flags go before `-classpath`. The first edit saves `vmparams.coop-backup` | `undo` takes the co-op entries out; `role off` takes out only the role |
| `saves\common\coop_options.json.data` | The password and your name, if you typed them; other settings in it stay | `password off` |

## 4. Play

1. **Host first.** Press Play, then either start a **New Game**, whose last option reads
   **Continue (host coop game on port 7777)**, or **Load Game** and pick the co-op save.
2. **Then the guest.** Press Play, then **New Game**, whose last option reads
   **Continue (join coop host 100.x.y.z:7777)**, or **Load Game** and your co-op save.
3. Both games show the co-op lobby. The guest presses **Ready**, then the host presses
   **Start session**.

A New Game builds its sector from the seed on the launch line, so both sides need the same one.
`setup` takes the host's seed from the pack, and `role` keeps the seed already there. Before a new
campaign, the host runs `seed new` and the other computer runs the line it prints: `coop-win.bat seed
MN-...` on a PC, `coop-mac.sh seed MN-...` on a Mac. `coop-win.bat seed show` prints this PC's seed
and that line. A loaded save keeps its own sector and ignores the seed.

**Pass:** the corner status line reads `HOST · session active` on the host and the same with `GUEST`
on the guest, and both maps show the same sector. Then follow the checks in `MAC_QUICKSTART.md`
section 5 and `INSTALL_AND_TEST.md`; they are the same on Windows.
**Fail:** a refusal message (it names what differs), or the guest still waiting after a minute. See
the next table.

**Keys on a PC keyboard.** Player 2's keys default to PC keys on Windows (LunaLib, Player 2 tab,
**Keyboard layout**: Automatic). The order modifier is Right Ctrl. To order your ships in a joint
battle, hold Right Ctrl and press Numpad 5 (escort), Numpad 0 (engage) or Insert (deploy the next
ship). The fighting player holds the modifier and presses Home to have nearby partner ships escort
them. This is check 11 in `INSTALL_AND_TEST.md`.

## Every command

Run these from a Command Prompt in the pack's folder (`cd` into it first), or double-click
`coop-win.bat` for the step by step setup.

| Command | What it does |
| --- | --- |
| `coop-win.bat` | The step by step setup above |
| `coop-win.bat check` | Shows what is installed and how this PC plays. Changes nothing |
| `coop-win.bat setup guest ADDRESS` | Install the pack, then join `ADDRESS:7777` |
| `coop-win.bat setup host` | Install the pack, then host on port 7777 |
| `coop-win.bat install` | Install the pack only (mods, mod list, classpath) |
| `coop-win.bat enable` | Tick the host's mod list again without copying |
| `coop-win.bat role host`, `role guest ADDRESS`, `role off` | Change the role only. `off` is single player. The role keeps this PC's seed, else takes the pack's, else rolls a fresh one |
| `coop-win.bat seed show`, `seed new`, `seed MN-DIGITS` | The sector seed a New Game uses. `new` rolls a fresh one (the host, before a new campaign); `MN-DIGITS` takes the partner's. Both print the line to run on the other computer. Changes only the seed flag, and only once a role is set |
| `coop-win.bat password PASSWORD [NAME]`, `password off` | The session password and, optionally, your name |
| `coop-win.bat name NAME` | Your player name only |
| `coop-win.bat address` | This PC's addresses, Tailscale first, to give your partner when you host |
| `coop-win.bat launch` | Start Starsector |
| `coop-win.bat logs` | One zip on the Desktop with `starsector.log`, the recordings, the mod list and the launch line. The password and the bridge token are taken out |
| `coop-win.bat bridge on`, `bridge off` | The mod's in-game test bridge (127.0.0.1 only, fresh token). Only useful when the test runner runs on this PC. It stays on until `bridge off`; `launch` warns while it is on, and a co-op session says `Test tools are on in this game` in the message feed |
| `coop-win.bat stream low\|medium\|high\|off\|default [thread] [pbo]` | Battle stream quality on this PC (`BATTLE_STREAM.md`) |
| `coop-win.bat undo` | Take the co-op edits out of `vmparams` and put your old mod list back |
| `coop-win.bat help` | This list |

Options for any command: `--game "D:\Games\Starsector"` when the script cannot find the game,
`--pack "C:\Downloads\coop-pack-....zip"` to install from a zip or another folder, and
`--launch-file <file>.bat` when a modded Java setup starts the game from a `.bat` file instead of
`vmparams`. Quit Starsector before any command that changes something.

The script sets the same flags as `coop-mac.sh role`: `-Dcoop.hostPort=7777` for the host,
`-Dcoop.connectHost=ADDRESS -Dcoop.connectPort=7777` for the guest, and
`-Dcoop.newGameSeed=MN-<digits>` for both, with the same seed on both. They go just before `-classpath` on the one
line in `vmparams`. These `-D` flags beat whatever the mod's own launcher wrote into
`coop_options.json.data`, so the two cannot fight.

## When something goes wrong

| What you see | What to do |
| --- | --- |
| The guest is refused with `Mod mismatch`, or told the two installs do not have the same mods | On the Mac, run `install`, then `pack`, and send the new zip. On the PC, run `coop-win.bat` from the new folder. `check` on both sides shows the co-op build on its `Pack:` line |
| After a New Game the two maps show different sectors | The seeds differ. Run `coop-win.bat seed show` here and `coop-mac.sh seed show` on the Mac, run the printed line on one of them, then start the New Game again on both |
| The guest waits and never reaches the lobby | Start the host first and wait for its lobby. Check the address with `coop-win.bat check` (`Plays as`), that Tailscale shows both computers as connected, and `ping` (section 2) |
| `Fatal: kotlin/jvm/internal/Intrinsics` at load | LazyLib is missing or unticked. Run `coop-win.bat enable`; if it says `Not found`, install the pack again |
| `is coop-forks.jar on the JVM classpath?` in the log | Run `coop-win.bat check`. If `Classpath` is not `first`, run `install` again. A Starsector update rewrites `vmparams`, so redo `install` after one |
| `STOP: Starsector is running` | Quit the game, including the launcher window, then run the command again |
| The black window closes before you can read it | Open Command Prompt, `cd` to the pack's folder, and run `coop-win.bat check` there |
| `could not find Starsector` | Add `--game "<the folder with starsector.exe>"` to the command |
| `Windows did not give permission` | Run it again and press Yes in the Windows box. Without that, an install under Program Files cannot be changed |
| Password refused at connect | Both sides need the same password, or none on both. `coop-win.bat check` and `coop-mac.sh check` show `Password: set` or `none` |
| You need to send logs | `coop-win.bat logs`. It puts `coop-logs\collected-<time>-windows.zip` on the Desktop and opens the folder |

## What has not been tested

- **Nothing here has run on Windows.** The script was written and checked on Linux, where PowerShell
  could not be run, so the script's own lines have not been run even once. Expect the first run
  to turn up a mistake or two; `STOP:` lines and `logs` say where.
- What was checked: the `vmparams` edits (classpath entry, role, bridge, stream, undo) were run with
  the same regular expressions in Python on a stock-shaped RC9 Windows `vmparams` line, including
  running each edit twice. The result matches the classpath entry the mod's own launcher writes.
  The Mac's new `pack`, `password` and `address` commands were run against a stand-in app folder
  on Linux, not on a Mac. The seed handling was checked the same way: the seed-only edit leaves the
  role alone, the seed check takes exactly `MN-` and digits up to 9223372036854775807, and the pack
  carries the Mac copy's seed.
- To confirm on the first evening:
  - The layout of a 0.98.5a-RC9 Windows install: `starsector.exe`, `vmparams`, `starsector-core`,
    `jre`, `mods` and `saves` in one folder, and `starsector.log` in `starsector-core`.
  - That the Windows permission prompt appears, and is needed, for an install under Program Files.
  - That `coop-win.bat address` labels the Tailscale address, which it recognises by the adapter
    name or the `100.64.0.0/10` range.
  - That a pack made on the Mac connects at the first try, with no mod mismatch. Its jars are
    byte for byte the host's, so only the folder names and the mod list could differ, and the
    script copies both from the host.
- A Windows host with a Mac guest uses the same flags, so it should work too. It has not been tried.
