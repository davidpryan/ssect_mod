# The expanded test run (two windows on one Mac, a test campaign)

`coop-mac.sh fulltest` (`coopbot full`) is a second, longer test run, started separately from
`coop-mac.sh drive` ([TEST_RUN.md](TEST_RUN.md)), which stays as it is. It does every drive step
and then the things a seeded test campaign makes possible, so far fewer steps need you. Read
TEST_RUN.md first: the game windows, the bridge and the report work the same way.

Not run in a game yet: the runner is tested against fake games only (`tests/test_fullrun.py`). The
first real runs are the FT9 to FT14 checks in `starsector-coop/docs/ARCHON_TRACK.md`.

## Before the first run

Use a test save or a copy, never the campaign you play for real. The run marks the campaign as a
test campaign for good and gives it a million credits, supplies, fuel and two ships. Quit both
games, then:

```sh
coop-mac.sh testsave
coop-mac.sh bridge both full
coop-mac.sh launch both
```

`testsave` copies each copy's newest save into a new save folder (`save_<name>-testcopy<n>_<time>`)
whose character is called `<name> (test copy)`; the original folder is not changed. To copy another
save, name its folder: `coop-mac.sh testsave host save_Bob_391`. In each window load the save whose
character ends in `(test copy)`, as for a drive run. Then:

```sh
coop-mac.sh fulltest
```

When the campaign is not marked yet, the run asks in the Terminal whether it is a test save or a
copy (`y` + Enter, or `n` + Enter; no answer in 5 minutes is a no). `--test-campaign yes` answers
for you, `--test-campaign no` never marks. A campaign marked before is not asked about again.

When you are done, `coop-mac.sh testoff` takes every test flag off both copies, as after a drive
run. The mark stays in the test copy's save, and every later co-op session on it says in orange that
it is a test campaign.

## What it runs

In order (`--steps` takes the names, e.g. `--steps seed-refit`):

| Step | What the runner does | Passes when |
| --- | --- | --- |
| preflight | reads both launch lines | tokens set, ports differ, the host has the full verb list (a warning names the fix if not) |
| games, connect, session | as in drive | as in drive |
| testcampaign | asks the host whether the campaign is marked; marks it after your yes | marked; the game refuses unless the session is live and the partner's game is on this Mac |
| seed | gives the host 1,000,000 credits (`--seed-credits`), 500 supplies, 500 fuel and a Wolf and a Lasher | the host has them; with the shared wallet on, the guest's wallet follows (off: it stays put) |
| shared | drive's shared checks, with a supplies gift of up to 100 | as in drive |
| inventory | reads each game's partner inventory view | each view shows the partner's supplies within 40 s |
| knowledge | compares both games' shared knowledge (abilities, systems, discovered places) | the same in both within 30 s; a difference is a warning, not a failure |
| rules | switches `coop.sharedStoryPoints` off on the host, checks a story point on the host stays there, switches it on | both games show each change in force; the rule ends at its starting value, even after a failure or `q` |
| refit | adds Reinforced Bulkheads to a seeded ship on the host | the guest's copy of the host's fleet shows it within 20 s |
| teleport, motion | as in drive | as in drive |
| battle | the test battle with `autoDeploy`: both fleets start on the field | the battle runs; if the game does not deploy them within 15 s, you get drive's deploy request |
| join | as in drive | as in drive |
| fly | opens the battle view on the guest and asks nobody to fly: the test-only AI flies the guest's ship once its pilot is quiet (`--fly person` asks you, as drive does) | the battle ends |
| after | as in drive | as in drive |
| battlexp | compares the experience each game gained in the battle | with shared experience on, the guest gained what the host gained |
| trade | drive's trade, buying 50 units instead of 5 | as in drive |
| save, logs | as in drive | as in drive |

A step that cannot run says why and is skipped: the full list missing, an unmarked campaign, a build
without the verb. A missing answer is never a pass. The report folder is `coopbot-reports/full-<time>`,
and `coop-mac.sh logs` picks it up like a drive report.

## The safety gates

- Only `coop-mac.sh bridge both full` writes `verbs=test,campaign,full`. `bridge both on`, `basic`
  and `off` do not, and `testoff` removes it with the rest.
- The game refuses the mark unless a co-op session is live and the partner's game runs on this same
  computer, and refuses the seed unless the campaign carries the mark too. Real play is two
  computers, so a full list left on a launch line seeds nothing there.
- The runner marks a campaign only after your yes (or `--test-campaign yes`), and seeds only a
  marked one.
- The AI flies the guest's ship only in a test run: Cooperative Combat lets it only while the test
  bridge is on and both games are on this computer.
- Everything still goes through the in-game bridge on 127.0.0.1. Nothing presses keys, moves the
  mouse or looks at the screen; the screenshots are each game reading back its own frame.

## What stays with you

The bridge cannot do these yet; they stay on the hand checklists ([TEST_GUIDE_ONE_MAC.md](TEST_GUIDE_ONE_MAC.md),
#52, #101):

- quitting and reconnecting, and a Wi-Fi cut in the middle of a session
- the tactical map and orders to the partner's ships
- a Simulator battle, and the ship recovery picker after a battle where your own ship was disabled
- Nexerelin and colony screens, storage fees, hotkeys, and dialogs other than market and encounter
