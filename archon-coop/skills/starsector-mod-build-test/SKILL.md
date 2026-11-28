---
name: starsector-mod-build-test
description: Build, unit-test, API-check and install the Starsector coop stack (starsector-coop, Cooperative Combat fork, LunaLib) on a real game install, and report only checks that ran.
---

# Build and test the Starsector coop stack

Use this whenever a change to starsector-coop or the Cooperative Combat fork has to be compiled,
tested, installed, or handed over for a play session. Pair it with `starsector-coop-shared-feature`
(writing campaign features) and `starsector-joint-battles` (anything inside a battle).

## Facts that decide where work can happen

- **Compiling needs the game's own jars** (`starfarer.api.jar`, `lwjgl.jar`, `log4j-1.2.9.jar`,
  `json.jar`, `xstream-1.4.10.jar`). A cloud container has no Starsector install, so no real
  compile or test run happens there. From the cloud you can read, edit, and compile pure classes
  against hand-written stubs. Say exactly that in reports ("checked against stubs only").
- **Never copy game jars or other game files** into project files, a repository, a pull request or
  a cloud container. Build on the machine that has the game.
- **The owner's machine is a Mac (Apple Silicon).** Upstream starsector-coop scripts
  (`scripts/*.ps1`, `gradlew.bat`, `Coop Launcher.cmd`) are Windows-only. On the Mac use
  `./gradlew` and the shell commands below. The partner may be on Windows, where the upstream
  scripts work as documented.
- **Delivery is git bundles plus format-patch files** in `/mnt/project-files/archon-coop/`, because
  no repository is attached with push access. Bases: starsector-coop at `18d93b9`
  (github.com/AyoKeito/starsector-coop, `main`) and Cooperative Combat at `734daac`
  (bitbucket.org/NickWWest/starsectorcoopcombat). Both clone anonymously from a cloud container.
- **Read each repo's own instructions before building**: starsector-coop `CLAUDE.md` and
  `README_DEV.md` ("Build, Test, And Package", "Two-Client Local Coop Test", "Release Checklist"),
  `docs/CODEBASE_MAP.md` ("Tests", "Traps"); the Cooperative Combat fork's `CoOpCombat/CLAUDE.md`.

## Where to run each step

| Step | Where |
| --- | --- |
| Clone, apply bundles, read, edit, stub-compile pure logic, export bundles | cloud container |
| Real compile, the full test suite, `javap` checks, packaging, install | the owner's Mac, through a Remote Control session in a folder they approve |
| Long full-suite runs (starsector-coop has about 4,450 tests) | wherever project memory's "where long runs go" answer says; ask once if it is missing |

Ask before installing anything on the owner's machine (a JDK, Homebrew packages, tools) and before
editing anything inside their game install.

## 1. Locate the install and record its identity

```sh
ls -d /Applications/Starsector.app ~/Applications/Starsector.app 2>/dev/null
GAME=/Applications/Starsector.app            # whichever exists
CORE=$(dirname "$(find "$GAME" -maxdepth 5 -name starfarer.api.jar | head -1)")
MODS=$(find "$GAME" "$(dirname "$GAME")" -maxdepth 3 -type d -name mods | head -1)
LOG=$(find "$GAME" -maxdepth 5 -name starsector.log | head -1)
ls "$CORE" | grep -E 'jar$|zip$'; ls "$MODS"
```

`CORE` is the folder passed as `-PstarsectorCore` (on a Mac usually
`Starsector.app/Contents/Resources/Java`). Do not assume the `mods` and log locations; find them.
Record the Starsector version (starsector-coop pins `0.98.5a-RC9` in
`CoopPresenceRegistry.PINNED_VERSION`), the JDK (`/usr/libexec/java_home -V`), and the three paths
in project memory so the next thread does not ask again.

## 2. Get the source

```sh
git clone https://github.com/AyoKeito/starsector-coop && cd starsector-coop
git fetch <path>/starsector-coop-archon.bundle archon/shared-treasury-coopcombat:archon
git checkout archon && chmod +x gradlew
```

Cooperative Combat: clone `https://bitbucket.org/NickWWest/starsectorcoopcombat`, fetch
`coopcombat-partner-pilot.bundle` branch `coop-partner-pilot` the same way. If a later thread made
its own feature bundle, fetch that branch instead and check `git log --oneline <base>..HEAD`.

## 3. Build and test starsector-coop

```sh
./gradlew clean test build -PstarsectorCore="$CORE"
./gradlew test --tests coop.combat.CoopPartnerPilotTest -PstarsectorCore="$CORE"   # one class
```

- `build.gradle` asks for a Java 17 toolchain. If `java_home -V` shows none, ask before installing
  one (for example Temurin 17).
- Outputs: `jars/coop.jar`, `jars/coop-forks.jar`, `jars/coop-launcher.jar`.
- While fixing failures, re-run only the failing classes. Run the whole suite once before handing over.
- `CoopMessageTypePolicyTest`, the options-registry tests and the sandbox compatibility tests are the
  ones a new feature most often breaks; read their failure text, it names the missing table row.

## 4. Build and test the Cooperative Combat fork (no Gradle)

From `CoOpCombat/`. The classpath separator is `:` on macOS and `;` on Windows.

```sh
LUNA=$(find "$MODS" -maxdepth 3 -iname 'lunalib*.jar' | head -1)
CP="$CORE/starfarer.api.jar:$CORE/log4j-1.2.9.jar:$CORE/lwjgl.jar:$CORE/lwjgl_util.jar:$CORE/json.jar:$LUNA"
rm -rf out && javac --release 17 -cp "$CP" -d out/production $(find src -name '*.java')
mkdir -p jars && jar cf jars/StarSectorCoOpCombat.jar -C out/production .
T="test/lib/junit-4.12.jar:test/lib/hamcrest-core-1.3.jar"
javac --release 17 -cp "$CP:$T:out/production" -d out/test $(find test/src -name '*.java')
java -cp "$CP:$T:out/production:out/test" org.junit.runner.JUnitCore \
  data.scripts.coopcombat.PartnerShipsTest data.scripts.coopcombat.CoOpShipAITest
```

Compile every source file, not only the entry point: classes named only from
`data/config/settings.json` are missed by `-sourcepath` compilation. The installed mod folder takes
`mod_info.json`, `CoOpCombat.version`, `CoOpCombatSettings.json` and the readme from `text/` at its
root, plus `data/`, `graphics/` and `jars/`.

## 5. Check every engine assumption you can without launching the game

For each engine call the change makes that is not already used by working code:

```sh
javap -cp "$CORE/starfarer.api.jar" com.fs.starfarer.api.combat.CombatFleetManagerAPI | grep spawnFleetMember
unzip -l "$CORE/starfarer.api.zip" 2>/dev/null | head      # API source, if the install ships it
```

`javap` proves the signature exists; it does not prove what a parameter means. Meaning comes from
the API source, the javadoc (https://fractalsoftworks.com/starfarer.api/) or a log line in a live
run. Keep the list of still-unverified assumptions in `docs/ARCHON_TRACK.md`. The first pass left
three: the fourth argument of `spawnFleetMember` as an initial burn, allied members sitting in fleet
manager 0's reserves, and `CombatUIAPI.addMessage(int, Object...)` showing a line.

## 6. Sandbox scan: code that compiles and crashes in game

```sh
git diff 18d93b9 --name-only -- '*.java' | grep '/main/' | xargs grep -n -E \
  'java\.io\.|java\.nio\.file\.(Files|FileSystems)|java\.lang\.reflect|new Thread|Executor|ByteArrayOutputStream|StringWriter|UncheckedIOException'
```

Any hit needs a reason or a rewrite: the script classloader refuses `java.io` (small allow-list),
`java.nio.file.Files` and `java.lang.reflect`; mod threads die silently; `InputEventAPI` control
names must be the real enum constants. The full rules are in
`docs/starsector-runtime-limitations.md`, "Script sandbox".

## 7. Install for a play session

- **Both players run byte-identical builds.** The handshake compares the git commit (a dirty tree
  reports `<hash>-dirty`) and the enabled mod lists. Commit, build once, zip the result and give
  the same zip to both players. Never build on each machine separately.
- Mod folders: starsector-coop in `mods/coop`, the fork in `mods/CoOpCombat`, plus LunaLib. Add all
  three ids (`coop`, `CoOpCombat`, `lunalib`) to `mods/enabled_mods.json`.
- `coop-forks.jar` must be on the JVM classpath ahead of the API jar. On Windows the coop launcher's
  Fix button edits `vmparams`. On a Mac the classpath lives in the app bundle's launch files; find
  it with `grep -rl starfarer.api.jar "$GAME/Contents"`, back the file up, and ask before editing.
  Prefer a copy of the app for testing over the owner's main install.
- Diagnostics for a test session: `-Dcoop.debug.bridge=7801` (host) / `7802` (guest) enables the
  agent bridge that `tools/starsector-mcp` (`ss_status`, `ss_dump`, `ss_diff`) reads.

## 8. Run the test plan and report honestly

- Use the table in `/mnt/project-files/archon-coop/INSTALL_AND_TEST.md` and add rows for any new
  feature. Every row ends as pass, fail or not run, with evidence.
- Evidence order: bridge state, then log lines, then what the players saw. Grep both machines'
  `starsector.log` for the feature's log strings (for the first pass: `Coop shared treasury`,
  `partner flagship`, `partner-pilot`, `ALLY_BATTLE_JOIN`).
- Separate a real defect from vanilla behaviour before calling it a bug.
- Two copies of the game on one Mac is untested; two machines is the known-good setup.
- In the report keep three lists apart: verified in a run, checked against stubs or `javap` only,
  and still unverified. Never write "works in game" without a run behind it.

## Export after a fix

```sh
git format-patch <base>..HEAD -o <out-dir>
git bundle create <out>.bundle <base>..<branch> && git bundle verify <out>.bundle
```

Verify the bundle in a fresh upstream clone before saying it is ready. Read the target file in
`/mnt/project-files/` again just before overwriting it, because other threads write there too.

## References

- starsector-coop docs: `CLAUDE.md`, `README_DEV.md`, `docs/CODEBASE_MAP.md`,
  `docs/starsector-runtime-limitations.md`, `docs/ARCHON_TRACK.md` (archon branch)
- Starsector API javadoc: https://fractalsoftworks.com/starfarer.api/
- Community API docs: https://starsectorcommunityapidocs.github.io/CommunityApiDocs/
- Modding wiki: https://starsector.wiki.gg/wiki/Modding_Plugins and
  https://starsector.wiki.gg/wiki/Miscellaneous_modding_tidbits
- Gradle mod template for comparison: https://github.com/wispborne/starsector-mod-template
- LunaLib: https://github.com/Lukas22041/LunaLib
- Test discipline (mutation twins, fast iteration):
  https://github.com/cranebeaker/coop-anything `playbook/automated-qa.md`, `playbook/fast-iteration.md`
