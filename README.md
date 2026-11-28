# Starsector Archon coop

Two players, two fleets, one faction. Each player flies their own fleet in one shared Starsector
campaign. They share the wallet, experience, story points, planets and the clock, and they fight
each other's battles together. This repo holds everything built for that so far.

**Nothing here has been run in a live game yet.** Everything compiles against the Starsector 0.98a
API, and the starsector-coop test suite passes outside Gradle. The only failures are 6 Linux-only
tests that fail the same way on the untouched upstream.

## Layout

| Folder | What it is | Upstream and licence |
| --- | --- | --- |
| `starsector-coop/` | The co-op mod with the Archon track: shared treasury, XP and story points, free respec, ship recovery, Partner Exchange, Follow Partner, joint fleet command and the partner's tactical map, real loadouts in joint battles, content fingerprint, Nexerelin support | [AyoKeito/starsector-coop](https://github.com/AyoKeito/starsector-coop) at `18d93b9`, CC BY-NC 4.0 (`starsector-coop/LICENSE`). Non-commercial, with credit to AyoKeito |
| `cooperative-combat/` | Fork of Cooperative Combat that pairs with the mod: partner-ships-only, auto-pilot flagship, fleet orders on Right Ctrl plus your own keys | [NickWWest/starsectorcoopcombat](https://bitbucket.org/NickWWest/starsectorcoopcombat) at `734daac`, MIT, by Nick XR |
| `archon-coop/` | Install and test plan, API and mod-compatibility research, joint-command design and decisions, review findings, and the three Claude skills used to build this | written for this project |

Both mod folders were added with their full git history, so `git log -- starsector-coop` shows every
upstream and Archon commit.

## Start here

- To install and test: `archon-coop/INSTALL_AND_TEST.md`.
- For the design and the live checks still owed: `starsector-coop/docs/ARCHON_TRACK.md`.
- For the joint-command design: `starsector-coop/docs/JOINT_COMMAND.md` and `archon-coop/joint-command/`.

## Building

`starsector-coop` is a mod folder: put it (or a symlink to it) at `<Starsector>/mods/coop`, then run
`./gradlew clean test build -PstarsectorCore=<folder holding starfarer.api.jar>`. The jars land in
`starsector-coop/jars/`. For `cooperative-combat`, see the `javac` line in `cooperative-combat/CoOpCombat/CLAUDE.md` and pack the
output into `jars/StarSectorCoOpCombat.jar`. Install LunaLib as well.
