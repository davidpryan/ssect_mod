# Playing Starsector Coop together

One player hosts, the other joins. The host's game runs the campaign; the guest's game mirrors it.
Both of you can do everything: trade, fight, explore, run colonies. When the guest does something
that only the host's game can carry out, the guest's game asks the host's game to do it, and it
happens once, for both of you.

## Before the first session

- Both install the same release with **Install Starsector Coop.command** (see `README.md`). One
  picks **Host**, the other **Join** and types the host's address.
- **Living in different houses?** Install **Tailscale** (<https://tailscale.com/download>) on both
  Macs and sign in to the same account or tailnet. The host's address is then the Tailscale one,
  starting with `100.`. In the same house, the address on your home network (`192.168.x.y` or
  `10.x.y.z`) works without Tailscale.
- The host's installer shows the addresses in its last window. To see them again later, the host
  opens System Settings, **Network**, or the Tailscale menu.
- The first time the host's game hosts, macOS asks whether **java** may accept incoming network
  connections. Choose **Allow**, or the guest cannot connect.

## Starting a new campaign together

1. **Host first.** Open Starsector, press **Play**, then **New Game**. Make your character. The last
   option reads **Continue (host coop game on port 7777)**: press it. The sector seed is set for you.
2. **Guest.** Open Starsector, **Play**, **New Game**, make your character, and press the last option,
   **Continue (join coop host ...)**.
3. Both games show the co-op lobby. The guest presses **Ready**, then the host presses **Start
   session**. Play starts after a three second countdown.

**The very first time**, the guest's game does not know the host's sector seed yet (unless the
guest typed it into the installer). It connects, sees the two sectors differ, and says so in a window:
*"This game has taken the host's seed (MN-...) for its next New Game."* The guest then quits
Starsector, starts it again and starts a **New Game**; this time it builds the host's sector and
joins. The host keeps their game running meanwhile. Nobody types a seed.

## Carrying on a campaign

Both press **Load Game** and pick the co-op save from your last session, host first. The co-op saves
are made together, so they always come in pairs. If the two saves are not a pair, the game says which
one is older and which save to load.

## What is shared

- One sector on one clock. The host's pause pauses both games.
- Archon mode (on by default): a shared treasury, shared experience and the shared rules. They are
  listed under Intel (`E`), the **Coop** tag, **Coop Options**.
- On the ability bar:
  - **Partner Exchange**: send credits, cargo or ships to your partner.
  - **Fight Alongside**: your fleet joins your partner's battle.
  - **Follow Partner**: your fleet trails your partner's.
- Each of you flies your own ships in battle. When your partner is off screen, the corner line names
  where they are and a blue arrow at the screen edge points at them.

## Changing who hosts, or the address

Quit Starsector and run the installer again: answer the host-or-join question differently (or type
the new address). The mods it already installed are refreshed and nothing else changes. Coop Options in
the game (Intel, `E`, the **Coop** tag) shows what is set.

To start a different sector later, the host runs the installer again and picks **Host**: that rolls
a new sector seed, and the guest's game takes it at the first connect as above.

## If it does not connect

| What you see | What to do |
| --- | --- |
| The guest is refused because the mods differ | Both install the same release, then try again |
| A window saying the sectors were built from different seeds | The guest quits Starsector, starts it again and starts a New Game, as above |
| The guest waits and nothing happens | Check the address. With Tailscale, both Macs must show it as connected. The host must have allowed java to accept connections |
| Anything else | Both send `install-log.txt` and the game's log: in Finder, right-click Starsector, **Show Package Contents**, then search for `starsector.log` |
