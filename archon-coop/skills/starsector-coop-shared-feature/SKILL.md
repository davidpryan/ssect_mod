---
name: starsector-coop-shared-feature
description: Add or change a shared co-op campaign feature in starsector-coop: authority, wire message, host policy option, save state, tests with fakes, docs, and bundle export.
---

# Add a shared feature to starsector-coop

starsector-coop (AyoKeito, CC BY-NC 4.0) runs one campaign on two machines: the host owns the
simulation and the guest mirrors it. Every shared feature is a decision about who owns a piece of
state and how changes to it cross the wire. This skill is the checklist for that. Building and
testing on a real install is `starsector-mod-build-test`; anything inside a battle is
`starsector-joint-battles`.

## Read first, in this order

1. The repo's `CLAUDE.md` (short, and every line is a past mistake).
2. `docs/CODEBASE_MAP.md`: "Runtime Flow" (the per-frame pump order), "Wire Protocol", "Saves and
   State", "Read-First Files by Task" (pick your row), "Traps".
3. The sections of `docs/starsector-runtime-limitations.md` that touch your feature.
4. The owning phase in `docs/COOP_MP_IMPLEMENTATION_PLAN_V1.md`: decisions already agreed there are
   not reopened silently.
5. `docs/ARCHON_TRACK.md` on the archon branch, and the project memory (`archon-coop-feasibility`
   and any design choices the owner has made).

## Settle the design before writing code

Write a short table for the feature, one row per piece of state:

| Question | Default in this mod |
| --- | --- |
| Who is authoritative? | Host owns the clock, NPC fleets, markets, missions, reputation, colonies and the canonical save. Each player owns their own fleet and pilots their own battles. |
| Shared or per player? | The owner's direction: separate fleets in one shared faction, with shared planets, time, credits and ship swaps, and shared control during battles. |
| Opt-in? | Yes. New behaviour ships behind a host policy that defaults off, so a campaign that never turns it on plays exactly as before. |
| Edges | What happens on reconnect, save and reload, during a battle, on a fleet wipe, and when only one side sees the event. |
| Does it change market size, faction ownership or market existence? | Then it must replicate that change, or the next reconnect fails the sector fingerprint ("Mutability contract" in the limitations doc). Never relax the fingerprint. |
| Is it on the correctness list? | Cadences, pause and fast-forward semantics, claim arbitration, seed lock and host authority are design changes, not options. |

When a choice is genuinely the owner's (it changes how the game plays), ask once with a
multiple-choice decision card, recommend one option, and keep building the recommended option.

## Transport: reuse before you add

- **Reuse an existing reliable one-shot when the meaning fits.** The shared treasury rides
  `CREDITS_GRANT` with a `treasury:in:` / `treasury:out:` reason prefix and so gets acks, resend
  across a reconnect, the grace hold and ledger dedup for free. Pin the reuse with a codec test
  (see `CoopSharedTreasuryCodecPinTest`), and route the prefix before the old handler runs.
- **A new `CoopMessages.Type` is eight table rows, not one.** `CoopMessageTypePolicyTest` fails until
  the new constant is argued onto each table: the test's own `ALL_KNOWN_TYPES`, `COALESCED`,
  `CONNECTION_SCOPED_CONTROL`, `RESUME_VERDICT`, `RELIABLE_ONE_SHOT`,
  `ALLOWED_DURING_RECONNECT_GRACE`, `SURVIVES_DROP_EDGE`, and the
  `TERMINAL_REJECT` / `CONTROL_PLANE` / `HIGH_FREQUENCY` logging tables. A reliable one-shot is never
  coalesced, never connection-scoped, and always survives the drop edge.
- Payloads are flat primitive text through the record codec; lists go through `CoopDelimited`.
  Frames cap at 1 MB on TCP and 1200 bytes per datagram.
- **Nothing inbound is handled during a battle.** The campaign pump does not run in combat and
  inbound is deliberately not drained until the battle ends. Outbound from the combat frame works.
  Anything that must arrive mid-battle needs the Phase 22 work described in
  `starsector-joint-battles`.

## The host policy switch (five places)

The first pass's `coop.sharedTreasury` is the worked example.

1. `coop/config/CoopOptionsRegistry.java`: a key constant and
   `boolOption(KEY, Tier.POLICY, "false", "<phase>", "<applies>", ApplyBoundary.<X>, "<what true and false do>")`.
   Pick the `ApplyBoundary` honestly (`IMMEDIATE`, `NEXT_BATTLE_RESULT`, `NEXT_MONTH_TICK`, ...).
2. `data/config/coop_options.json`: the commented entry in the policy block, in the file's
   `# true|false | applies: ... | <phase>` format.
3. `coop/ui/CoopOptionsView.java`: the player-facing label in `LABELS`.
4. `docs/player/INSTALL.md`, "Every setting": key, default, what it does.
5. Read it with `CoopOptionsPolicy.active().effectiveBool(KEY)` on both sides. The guest follows the
   host once the options snapshot lands, so decide what the guest does in the frames before that
   (the treasury applies incoming deltas whatever its own policy says).

Then run `coop.config` tests (`CoopOptionsRegistryTest`, `CoopOptionsShippedFileTest`,
`CoopOptionsPolicyTest`); the shipped-file test catches a registry entry with no JSON line.

## Where the code goes

- **Pure core, thin adapter.** Put the rules in a class that talks to the game only through a small
  interface (`CoopSharedTreasury.Engine`: `credits()`, `addCredits()`, `seeded()`, `markSeeded()`).
  The live adapter lives beside the replicator and only calls the API. The core gets unit tests; the
  adapter stays too small to hide a bug.
- **Tick it from `CoopNetPump.advanceFrame`** next to its nearest neighbour (the treasury ticks with
  colony income) instead of adding a profiler section, which the frame profiler pins.
- **Gate first.** Policy off: return before touching any state. Session not active (between
  sessions, inside a reconnect gap): keep the baseline and send nothing.
- **Never throw from a script frame.** Catch `RuntimeException | LinkageError` around engine calls,
  log with `CoopLog.warn`, carry on.
- **Sandbox rules:** no `java.io` beyond the allow-list, no `java.nio.file.Files`, no
  `java.lang.reflect` (use `MethodHandles`), no threads, plain arrays and strings in network code.
- **Saved state:** never store transport objects. Persistent flags go in
  `sector.getPersistentData()` under `coop.<feature>.<name>` and get a row in `README_DEV.md`
  "Save-Visible State". (The first pass's `coop.sharedTreasury.seeded` still needs that row.)
  Renaming a saved class needs an XStream alias in `CoopModPlugin.configureXStream`.
- **Identity:** key on the owner's `fleetMemberId` from snapshots, never on positional mirror lists
  (a mirror rebuild recreates members with new ids). Bridge dumps use `c_<playerId>_<memberId>`.
- **Player messages:** anything updating every second is a HUD line (`CoopHudNotice`); the event
  feed (`CoopFeed`) flashes the vanilla text panel if written that often.

## What is already shared, and the known gaps

Already shared upstream: planets, colonies and raids; station storage (also how ships move between
fleets); reputation; markets; the clock and fast-forward; the Phase 33 `coop_ally` toggle that pulls
the partner's fleet into a battle as an AI ally. Archon first pass: the shared treasury (policy) and
partner-ship tagging for Cooperative Combat.

Known gaps worth checking before designing: orders to allied ships in battle (Phase 22, feasible),
recovering allied wrecks (the engine skips own-side allied casualties), XP going only to the player
who fought, storage fees billed on each engine, two spends in the same instant dipping the shared
wallet below zero, guest-proximity encounter triggering.

## Tests

- One unit test per rule in the pure core, using the `coop.testing` fixtures: `ApiProxies`,
  `FakeCreditEngine`, `RecordingNetService`, `TestSessions`, `LogCapture`.
- A two-sided simulation: two instances of the core wired through a fake link, covering first use,
  normal changes on both sides, a discarded message, a reconnect, and save and reload
  (`CoopSharedTreasuryTest` is the pattern).
- A policy-off test: nothing sent, nothing changed.
- A pin test for every literal another component or mod reads.
- A mutation twin for every fix: break the line, see a test fail, restore it. A test that cannot
  fail is not evidence.
- For heavier sync logic, the seeded fuzzer and fake-world patterns in
  https://github.com/cranebeaker/coop-anything (`tools/fuzz`, `tools/fakeworld`, `tools/flight`) are
  worth adapting. Read the tool's README first, run its scripts with `python -I`, and never run a
  downloaded script you have not read.

## Docs, in the same commit

- `docs/CODEBASE_MAP.md`: the package entry, class counts, and the "Last checked" line.
- `docs/ARCHON_TRACK.md`: the feature row, design notes, live checks still owed, unverified API
  assumptions.
- `docs/starsector-runtime-limitations.md` for a new engine fact; `docs/player/LIMITATIONS.md` for a
  limit players will notice; `docs/player/INSTALL.md` for a new option.
- The implementation plan's ledger for decisions. Never hand-edit `docs/roadmap.html`; if
  `docs/roadmap.data.json` changes, run `node docs/roadmap_gen.js`.
- Edit wrong text in place. These docs are current instructions, not a history log.

## Ship it

1. Commit on its own branch cut from the archon branch tip, named for the feature
   (`archon/<feature>`), one commit per feature, with the session's attribution lines.
2. Export into its own files so parallel threads do not overwrite each other:
   `git format-patch <archon-tip>..HEAD -o /mnt/project-files/archon-coop/features/<feature>/` and
   `git bundle create /mnt/project-files/archon-coop/features/<feature>/<feature>.bundle <archon-tip>..archon/<feature>`.
   Verify the bundle in a fresh upstream clone that first fetched the archon bundle.
3. Add the feature's rows to the test plan in `/mnt/project-files/archon-coop/INSTALL_AND_TEST.md`
   (read it again just before writing; other threads edit it too).
4. Hand off to `starsector-mod-build-test` for the real compile. Until that runs, report the feature
   as "unit-tested against stubs, not built against the game".
