# Still in development
It is possible that none of this will work. The hope is that you are essentially two fleets within the same faction, with totally shared resources and responsibilities. It is also attempting to be compatible with Nexerelin as well, and allow all of those features to be used by both multiplayer player also. 


# Starsector Archon coop

Two players, two fleets, one faction. Each player flies their own fleet in one shared Starsector
campaign. They share the wallet, experience, story points, planets and the clock, and they fight
each other's battles together. This repo holds everything built for that so far.

Everything targets **Starsector 0.98.5a-RC9**. Both mods compile against the real RC9 game jars and
their unit tests pass. It has run in two-window test sessions on one Mac (`archon-coop/TEST_RUN.md`),
but it has **not yet been played on two computers over the internet**, and most live checks in
`starsector-coop/docs/ARCHON_TRACK.md` are still owed.

## Layout

| Folder | What it is | Upstream and licence |
| --- | --- | --- |
| `starsector-coop/` | The co-op mod with the Archon track: shared treasury, XP and story points, free respec, ship recovery, Partner Exchange, Follow Partner, Teleport to Partner, joint fleet command and the partner's tactical map, real loadouts in joint battles, content fingerprint, Nexerelin support | [AyoKeito/starsector-coop](https://github.com/AyoKeito/starsector-coop), on the community RC9 port in its pull request #7 (`22f8ef5`), CC BY-NC 4.0 (`starsector-coop/LICENSE`). Non-commercial, with credit to AyoKeito |
| `cooperative-combat/` | Fork of Cooperative Combat that pairs with the mod: partner-ships-only, auto-pilot flagship, fleet orders on Right Ctrl plus your own keys | [NickWWest/starsectorcoopcombat](https://bitbucket.org/NickWWest/starsectorcoopcombat) at `734daac`, MIT, by Nick XR |
| `archon-coop/` | Install and test plan, API and mod-compatibility research, joint-command design and decisions, review findings, and the three Claude skills used to build this | written for this project |

Both mod folders were added with their full git history, so `git log -- starsector-coop` shows every
upstream and Archon commit.

## Start here

- On a Mac: `archon-coop/MAC_QUICKSTART.md` (one script builds, installs and sets up a two-window test).
- A partner on Windows: `archon-coop/WINDOWS_QUICKSTART.md` (`archon-coop/windows/coop-win.bat` installs the host Mac's pack).
- To install and test: `archon-coop/INSTALL_AND_TEST.md`.
- For the design and the live checks still owed: `starsector-coop/docs/ARCHON_TRACK.md`.
- For the joint-command design: `starsector-coop/docs/JOINT_COMMAND.md` and `archon-coop/joint-command/`.
- To contribute: `CONTRIBUTING.md` (an issue first, then a PR that says `Closes #N`; owed in-game checks are under issue #52).
- Picking this up as a new agent or person: `HANDOFF.md` (current state, open work, build and test, the rules). Codex and other agents also read `AGENTS.md`.
- Moving the work to ChatGPT, Codex or another Claude session: `archon-coop/MOVE_TO_ANOTHER_AGENT.md`.

## Building

On a Mac, run `archon-coop/mac/coop-mac.sh install` (see the Mac quickstart). Elsewhere:
`starsector-coop` is a mod folder. Put it at `<Starsector>/mods/coop`, then run
`./gradlew clean test build -PstarsectorCore=<folder holding starfarer.api.jar>`; the jars land in
`starsector-coop/jars/`. For `cooperative-combat`, follow step 3 of `archon-coop/INSTALL_AND_TEST.md`.
Install LunaLib and LazyLib as well (LunaLib needs LazyLib).
