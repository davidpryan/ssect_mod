# First session checklist

Tick these off together, the host and the guest each on their own Mac.

## Before you start

- [ ] Both: Starsector **0.98.5a-RC9**, started once and quit.
- [ ] Both: the **same** release zip, unzipped, **Install Starsector Coop.command** run (`README.md`).
- [ ] Host: picked **Host**; sent the guest the address the last window showed.
- [ ] Guest: picked **Join** and typed that address.
- [ ] Different houses: Tailscale on both Macs, signed in, both shown as connected.
- [ ] Both: in the Starsector launcher, **LazyLib**, **LunaLib**, **Cooperative Combat** and
      **Starsector Coop V1** are ticked.

## Connect

- [ ] Host: **Play**, **New Game**, character, **Continue (host coop game on port 7777)**.
- [ ] Host, first time only: macOS asks about java and incoming connections: **Allow**.
- [ ] Guest: **Play**, **New Game**, character, **Continue (join coop host ...)**.
- [ ] Guest, first time only: a window says the game has taken the host's seed. Quit Starsector,
      start it again, **New Game** again. The host waits in their game.
- [ ] Both: the co-op lobby. Guest presses **Ready**, host presses **Start session**.

**It worked** when the corner line reads `HOST · session active` on the host's Mac and
`GUEST · session active` on the guest's, and both maps show the same sector.

## First things to try

- [ ] Both: the credits match.
- [ ] Guest: **Partner Exchange** on the ability bar, **Send cargo**, a few supplies. They arrive in
      the host's cargo.
- [ ] Guest: **Follow Partner**; host flies somewhere. The guest's fleet follows.
- [ ] Guest: **Fight Alongside**; host attacks a small pirate fleet. The banner says the partner's
      fleet joined.
- [ ] Both: open Intel (`E`), the **Coop** tag, **Coop Options** and read the shared rules.

## Stopping

- [ ] Save the game (the co-op save is made in both games together), then quit both.
- [ ] Next time: both **Load Game**, host first, and pick that save.

If something on this list fails, write down which line, and send `install-log.txt` and both games'
`starsector.log`.
