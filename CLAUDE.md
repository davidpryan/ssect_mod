# ssect_mod

Two-player Starsector co-op (Archon track): `starsector-coop/` (the mod), `cooperative-combat/`
(the paired combat fork), `archon-coop/` (guides, research, test tools). See `README.md`.

## Issue-driven development (standing rule)

Every feature, fix or follow-up starts as a GitHub issue in `whryan/ssect_mod`, and its PR says
`Closes #N`. Leftover follow-ups, open decisions and owed in-game checks become issues too, so the
next person or agent can pick them up from GitHub alone. Search open issues before opening one.
Details, labels and the issue shape: `CONTRIBUTING.md`. Owed in-game checks: tracker issue #52.

## Hard rules

- Never merge a PR; william reviews and merges.
- Never commit, push or attach the game jars, extracted game classes or game data.
- Both players can do every action; forward guest actions to the host and run them once there.
- Before working inside `starsector-coop/`, read `starsector-coop/CLAUDE.md`.
