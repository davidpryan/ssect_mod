# Moving this work to ChatGPT, Codex or another Claude session

For william. Use this when a Claude session runs out of usage, or when you want a second agent
working in parallel. It takes about ten minutes. Nothing here has to be done in advance.

## What moves by itself, and what you have to carry

| Thing | Where it lives | Moves by itself? |
| --- | --- | --- |
| All code, guides, test tools | GitHub, `whryan/ssect_mod` | Yes, once the new agent can reach the repo |
| All open work, with state and next steps | GitHub issues and PRs | Yes |
| The rules and how to work | `HANDOFF.md`, `AGENTS.md`, `CLAUDE.md`, `CONTRIBUTING.md` in the repo | Yes |
| The RC9 game jars (needed to compile away from your Mac) | Claude project files, `private-game-jars/rc9-jars.zip`; also inside your own game install | **No.** Private. Hand them over yourself, never through the repo |
| Claude's project memory (notes from every thread) | The Claude project | **No.** The rules and decisions are already written into the repo files above. A full copy is in the project's files as `archon-coop/project-memory-export.zip` if a new agent wants the detail |
| Test logs and screenshots you uploaded | The Claude project's files | **No.** The issues quote the lines that matter. Only needed to dig further into #99, #107 or #111 |
| The two game copies for testing | Your Mac, `/Users/whr2033/Documents/claude ss coopy` | Stays on your Mac |

## Step 1: give the new agent the repo

Pick the row that matches the tool.

**Another Claude session in the same project.** Nothing to do. Start a new thread and say "read
HANDOFF.md and pick up issue #N".

**A new Claude project or Claude Code session.** Add the repository `whryan/ssect_mod` when you
create the session. The Claude GitHub app is already installed on the repo. If Claude says it cannot
reach GitHub, connect it at <https://claude.ai/connect-github>.

**ChatGPT with Codex (runs in the cloud).** In ChatGPT open Codex, connect your GitHub account when
it asks, and give its GitHub app access to `whryan/ssect_mod` only. Create an environment for that
repo. Codex reads `AGENTS.md` by itself at the start of every task.

**Codex CLI, Claude Code CLI or another agent running on your Mac.** In Terminal:

```
cd ~
git clone https://github.com/whryan/ssect_mod.git
cd ssect_mod
gh auth login
```

`gh auth login` signs the GitHub command line tool in through your browser, so the agent can open
issues and pull requests as you. If a tool asks for a token instead, make a fine-grained personal
access token at GitHub, Settings, Developer settings, limited to the one repository
`whryan/ssect_mod`, with read and write on Contents, Issues and Pull requests. Paste it only into
that tool's own settings. Never paste a token into a chat, an issue or a file in the repo.

**Plain ChatGPT chat without Codex.** It can read the repo and help you think, but it cannot push
code or open pull requests. Use Codex for real work.

## Step 2: give it the game jars, only if it will compile away from your Mac

The mod compiles against Starsector's own jar files, which must never go into the repo.

- An agent working **on your Mac** needs nothing: `archon-coop/mac/coop-mac.sh test` compiles and
  tests against the game copy on the Mac.
- An agent working **in the cloud** needs the jars as a private upload. Download
  `private-game-jars/rc9-jars.zip` from the Claude project's files, or zip the `.jar` files from
  `Starsector.app/Contents/Resources/Java/` in your own install, and upload that zip to the new
  tool's private files or environment. Tell the agent: "these are proprietary, unzip them outside
  the checkout, never commit them".
- Without the jars a cloud agent can still write code, read logs and run the Python runner tests,
  but it cannot prove the Java compiles. `HANDOFF.md`, "Build and test", has the exact recipe either
  way.

## Step 3: the first message to paste

```
You are taking over work on the GitHub repo whryan/ssect_mod, a two-player co-op mod for
Starsector 0.98.5a-RC9. I am william, the owner.

1. Read HANDOFF.md, then AGENTS.md (or CLAUDE.md), then CONTRIBUTING.md. Follow their rules exactly.
2. List the open issues labelled "for another agent". Tell me which three you would take first
   and why, then wait for my answer.
3. When I pick one: swap its label to your own claim label, comment "Taking this" with your
   branch name, and work on a new branch from main.
4. Open a pull request that says "Closes #N". Never merge it; I review and merge.
5. Never commit the Starsector game jars or anything extracted from them.
6. Tell me plainly what you verified: compiled, unit-tested, or seen working in the game. Do not
   tick an in-game check you did not see pass.
7. If you are close to your usage limit, stop, push your branch, and write the state and next
   steps on the issue, then put the "for another agent" label back.
```

To continue something a Claude thread left half done, replace line 2 with: "Continue issue #N from
branch `<branch named in the issue's last comment>`."

## Step 4: which issues to hand over

- Ready to pick up cold: everything labelled
  [`for another agent`](https://github.com/whryan/ssect_mod/issues?q=is%3Aissue+is%3Aopen+label%3A%22for+another+agent%22).
- Still held by a Claude thread:
  [`claimed: claude`](https://github.com/whryan/ssect_mod/issues?q=is%3Aissue+is%3Aopen+label%3A%22claimed%3A+claude%22).
  If Claude is out of usage, these can be taken over too: the last comment on each says the state and
  the branch.
- Good for running in parallel, because they touch different files: the Nexerelin issues (#82, #83),
  the guest-gap issues (#51, #80, #93, #94, #95), the small features (#84, #85), the docs issue
  (#88). The test runner issues (#59, #105, #101) share files with each other, so give them to one
  agent. The same goes for the crash and reconnect issues (#99, #107 and its sub-issues).
- The `live-check` issues under #52 need the real game on your Mac. An agent can only do them if it
  runs on the Mac and drives the test runner; otherwise they are yours.

Give two agents different issues, and one branch per issue, and they will not collide. You stay the
only one who merges.

## Step 5: how the Mac test runner works

Everything goes through one script, `archon-coop/mac/coop-mac.sh`, run from the repo folder on the
Mac. The two game copies are a host and a guest on the same Mac. Run these one line at a time.

```
git pull
archon-coop/mac/coop-mac.sh install
archon-coop/mac/coop-mac.sh check
archon-coop/mac/coop-mac.sh drive
archon-coop/mac/coop-mac.sh logs
archon-coop/mac/coop-mac.sh testoff
```

- `install` rebuilds both mods and installs them into both game copies. **Run it after every
  `git pull`.** The test of 2026-11-29 skipped it and tested a build 91 commits old (issue #105).
- `check` shows what is installed and how each copy is set up.
- `drive` starts the semi-automated test. It talks to a small test bridge inside each game (on this
  Mac only, port 7801 for the host and 7802 for the guest), walks through connect, shared wallet,
  teleport, a test battle, a trade and a save, and takes screenshots from inside the game. The
  Terminal says YOUR TURN when it needs you. The report and screenshots go to
  `coopbot-reports/drive-<time>.zip` in the repo folder.
- `logs` zips both games' logs onto the Desktop, together with the newest `drive` report and its
  screenshots. Run it from the folder you ran `drive` in.
- `testoff` removes every test-only setting, so a real play session is clean.
- The step-by-step version, with the hand checks, is `archon-coop/TEST_GUIDE_ONE_MAC.md`. Two Macs
  on one Wi-Fi: `archon-coop/TEST_GUIDE_TWO_MACS.md`.

An agent that cannot reach your Mac can still read a zip you send it. Tell it which issue the run
was for.

## Step 6: coming back to Claude

Nothing to undo. Claude reads the same issues and files. Say "read HANDOFF.md and the issues, another
agent worked on #N" and it carries on.
