# Play co-op on two Macs

A short guide for two players, each on their own Mac. One player hosts and the other joins. Every
command runs in Terminal, from the `ssect_mod` folder. Building from source, two windows on one Mac
and a partner on Windows are in `MAC_QUICKSTART.md`. To test the connection between two Macs check by
check, follow `TEST_GUIDE_TWO_MACS.md`. To play while both games record logs and screenshots for
debugging afterwards, follow `PLAY_AND_RECORD_TWO_MACS.md`.

A player who does not want Terminal at all uses the prebuilt release zip instead: it installs with a
double-click and the guest's game takes the host's seed by itself. Its guide is
`archon-coop/mac/release/README.md` (the copy inside the zip is the same file); the zip is made with
`coop-mac.sh release`, see `MAC_QUICKSTART.md` section 7.

## What both players need

- Starsector **0.98.5a-RC9** in `/Applications`. Start it once and quit, so its `mods` folder exists.
- **LazyLib** and **LunaLib**, from their forum threads. With Nexerelin, add **MagicLib** too.
- The build tools: run `xcode-select --install`, then `brew install --cask temurin@17`.
- If you live in different houses: **Tailscale** from <https://tailscale.com/download>, signed in on
  both Macs and on the same tailnet. In the same house you can skip it.

## 1. Install (both Macs)

```sh
cd ~ && git clone https://github.com/whryan/ssect_mod.git && cd ssect_mod
./archon-coop/mac/coop-mac.sh check
```

`check` prints where the game's `mods` folder is. Unzip LazyLib and LunaLib into it, then run:

```sh
./archon-coop/mac/coop-mac.sh install
```

The first run takes a few minutes. Both players must build the same version of the code. Before
every session where either of you updated, both run `git pull` and then `install` again.

## 2. Set up the host

Set the host role, roll a seed (only before a new campaign), and print the address your partner
types:

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app host
./archon-coop/mac/coop-mac.sh seed new
./archon-coop/mac/coop-mac.sh address
```

Send your partner two things: the address (Tailscale's starts with `100.`) and the seed that
`seed new` printed. To use a password, run
`./archon-coop/mac/coop-mac.sh password /Applications/Starsector.app <password> <your name>`.

## 3. Set up the guest

```sh
./archon-coop/mac/coop-mac.sh role /Applications/Starsector.app guest <host's address>
./archon-coop/mac/coop-mac.sh seed <host's seed>
```

If the host set a password, run the same `password` command with the same password and your own
name.

## 4. Connect (the host goes first)

1. Both open Starsector the usual way. In the launcher, check that **LazyLib**, **LunaLib**,
   **Cooperative Combat** and **Starsector Coop V1** are ticked, then press **Play**.
2. **Host:** start a **New Game**. Its last option reads **Continue (host coop game on port 7777)**.
   To carry on an old campaign, use **Load Game** and pick your co-op save. The first time you host,
   macOS asks whether java may accept incoming connections. Choose **Allow**.
3. **Guest:** start a **New Game**. Its last option reads **Continue (join coop host ...)**. To carry
   on an old campaign, use **Load Game** and pick your newest co-op save.
4. The co-op lobby opens in both games. The guest presses **Ready**, then the host presses
   **Start session**. Play starts after a three second countdown.

It worked if the status line in the corner reads `HOST · session active` on one Mac and
`GUEST · session active` on the other, and both maps show the same sector.

The shared rules are under Intel (`E`), the **Coop** tag, **Coop Options**. Archon mode is on by
default and only the host can change it.

## Ending a session

Starsector does not save when you quit, and neither does the mod. So before either of you quits:

1. **Host:** save the game (Esc, then save). Every host save makes the guest's game save its matching
   copy a moment later. If the guest has a screen open, the host's feed says
   `Co-op: <name> has a screen open; their save will run when it closes.`; the guest closes it.
2. Then both quit. If the guest quits first, the host's game says so and ends the session at once.

Quitting without that save loses what both of you did since the last co-op save (the co-op safety
save makes one every 10 minutes by default).

## Next time

Both load your co-op saves, host first. To see which save that is, run
`./archon-coop/mac/coop-mac.sh saves`: it names your newest co-op save of each campaign by
character, level, game date and the time you saved it, as Load Game lists them. If the two saves are not a pair, the game says which one is
older and which save to load. Only a brand-new campaign needs `seed new` again, with the guest setting
the same seed.

If you ever ran test tools on your Mac, run `./archon-coop/mac/coop-mac.sh testoff` before playing
for real.

## If a game crashes

- **The guest's game crashed:** the host leaves its game running and waits. The guest opens Starsector
  again and loads its newest co-op save (`coop-mac.sh saves` names it); it connects by itself.
- **The host's game crashed:** the guest keeps its game running. The host opens Starsector again and
  loads its newest co-op save; the guest connects to it by itself.
- If the guest's game is a day or more ahead of the host's when the session starts, both games show
  a message. The guest's names the save to load: quit to the main menu and load it before the host
  unpauses. Carrying on also works, but the shared world, wallet and standings go back to the host's
  save while the guest's own fleet keeps what it has now.
- Anything since the crashed game's last save is lost on that side.

## If it does not connect

| What you see | What to do |
| --- | --- |
| The guest is refused because the two games' mods differ | Both run `git pull` and `install`, then try again |
| The guest is refused with `password rejected` | Use the same password on both Macs, or none on both |
| A seed mismatch dialog, on a brand-new campaign | The dialog names the host's seed. The guest quits Starsector, runs `./archon-coop/mac/coop-mac.sh seed <that seed>`, starts Starsector again and makes a **New Game**. A New Game without the restart builds the old sector again |
| A seed mismatch dialog, on a campaign you played before | The guest does not make a New Game: it uses **Load Game** and its newest co-op save from that campaign |
| The guest waits and nothing happens | Check the address. With Tailscale, both Macs must show it as connected. The host must have allowed java to accept connections |
| Anything else | Both run `./archon-coop/mac/coop-mac.sh logs` and send the zip it puts on the Desktop |
