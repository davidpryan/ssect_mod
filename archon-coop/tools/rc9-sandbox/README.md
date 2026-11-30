# Running the full test suite against the RC9 jars without Gradle

For a Mac with the game, use `archon-coop/mac/coop-mac.sh test` as usual. This folder is for a
sandbox or cloud container where Maven Central is blocked, so Gradle cannot fetch JUnit or FlatLaf,
but git can reach GitHub. It is how the davidpryan/ssect_mod fork was tested on 2026-11-29:
`main` at that point had 6,539 tests, 0 failures, 2 aborts (IPv6 spike tests) and 1 skip.

`rc9-test.sh` compiles `forks/`, the mod, the launcher and the tests the same way `build.gradle`
splits them, and runs them with a small JUnit Platform launcher (`CoopTestMain.java`).

## 1. The game jars

Copy every `.jar` (not the `-sources` one) from `Starsector.app/Contents/Resources/Java` (Mac) or
`starsector-core` (Windows) into a folder outside every checkout, for example `/home/claude/rc9-jars`.
They are proprietary: never commit them, attach them or put them in a checkout.

## 2. JUnit 5 from source (Maven Central blocked)

```sh
mkdir -p ~/junitsrc && cd ~/junitsrc
git clone -q --depth 1 --branch r5.10.3 https://github.com/junit-team/junit5.git junit5
git clone -q --depth 1 --branch r1.3.0 https://github.com/ota4j-team/opentest4j.git
git clone -q --depth 1 --branch r1.1.2 https://github.com/apiguardian-team/apiguardian.git
find apiguardian/src/main/java opentest4j/src/main/java junit5/junit-platform-commons/src/main/java junit5/junit-platform-engine/src/main/java junit5/junit-platform-launcher/src/main/java junit5/junit-jupiter-api/src/main/java junit5/junit-jupiter-engine/src/main/java -name "*.java" ! -name module-info.java > srcs.txt
mkdir -p build/classes
javac -nowarn -encoding UTF-8 -proc:none --release 17 -d build/classes @srcs.txt
for m in junit-platform-commons junit-platform-engine junit-platform-launcher junit-jupiter-api junit-jupiter-engine; do [ -d junit5/$m/src/main/resources ] && cp -r junit5/$m/src/main/resources/. build/classes/; done
cd build/classes && jar cf ../junit5-local.jar .
```

`--release 17` matters: on a newer JDK, `TestIdentifier.SerializedForm` does not compile against the
newer `ObjectInputStream.GetField` signature. The tests use only `org.junit.jupiter.api` (plus `io`
and `condition`), so the params, suite and console modules are not needed.

## 3. FlatLaf 3.6 from source (the launcher's look and feel)

```sh
git clone -q --depth 1 --branch 3.6 https://github.com/JFormDesigner/FlatLaf.git flatlaf-src
cd flatlaf-src/flatlaf-core
mkdir -p /tmp/flc && find src/main/java -name "*.java" ! -name module-info.java > /tmp/fl.txt
javac -nowarn -encoding UTF-8 -proc:none --release 17 -d /tmp/flc @/tmp/fl.txt
cp -r src/main/resources/. /tmp/flc/ && (cd /tmp/flc && jar cf ~/flatlaf-3.6.jar .)
```

## 4. Run

```sh
RC9_JARS=/home/claude/rc9-jars JUNIT_JAR=~/junitsrc/build/junit5-local.jar FLATLAF_JAR=~/flatlaf-3.6.jar \
  archon-coop/tools/rc9-sandbox/rc9-test.sh . /tmp/rc9-run
```

- A third argument runs only the listed classes: `... /tmp/rc9-run coop.net.CoopNetPumpTest,coop.config.CoopOptionsStoreTest`
- Results: `/tmp/rc9-run/run.txt`, failures in `fails.txt`, aborts in `aborts.txt`.
- With `xvfb-run` installed the launcher layout tests run under a virtual display; otherwise they
  skip as headless. `RC9_XVFB=0` forces headless.
- Runs take a machine-wide lock (`/tmp/rc9.lock`), so several agents can share one 2-CPU box.
- A full run is about 80 seconds on 2 CPUs.

Report a pass as "compiled and unit-tested against the RC9 game jars", never as "tested in the game".
