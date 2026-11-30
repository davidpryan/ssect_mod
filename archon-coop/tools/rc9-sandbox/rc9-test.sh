#!/bin/bash
# Compile the co-op mod against the Starsector RC9 game jars and run its full JUnit 5 suite, without
# Gradle or Maven Central (for sandboxes where those are blocked). See README.md in this folder.
#
# usage: rc9-test.sh <checkout root> <work dir> [comma-separated fully qualified test classes]
#
# Environment (defaults in brackets):
#   RC9_JARS   folder holding the game's jars, copied from Starsector.app/Contents/Resources/Java
#              (or starsector-core on Windows) [/home/claude/rc9-jars]. Keep it OUTSIDE every
#              checkout: the jars are proprietary and must never be committed.
#   JUNIT_JAR  JUnit 5 platform + jupiter jar (see README: build it from source) [/home/claude/junitsrc/build/junit5-local.jar]
#   FLATLAF_JAR FlatLaf 3.6 jar for the launcher (see README) [/home/claude/buildtools/flatlaf-3.6.jar]
#   RC9_XVFB   1 runs the tests under xvfb-run so the launcher layout tests run; 0 runs headless [1 if xvfb-run exists]
#
# Runs queue on /tmp/rc9.lock, one at a time per machine.
set -u
exec 9>/tmp/rc9.lock; flock 9
REPO=$(cd "$1" && pwd); W=$2
MOD=$REPO/starsector-coop
HERE=$(cd "$(dirname "$0")" && pwd)
JARS=${RC9_JARS:-/home/claude/rc9-jars}
JUNIT=${JUNIT_JAR:-/home/claude/junitsrc/build/junit5-local.jar}
FLATLAF=${FLATLAF_JAR:-/home/claude/buildtools/flatlaf-3.6.jar}
if [ -z "${RC9_XVFB:-}" ]; then command -v xvfb-run >/dev/null 2>&1 && RC9_XVFB=1 || RC9_XVFB=0; fi
for f in "$JARS/starfarer.api.jar" "$JUNIT" "$FLATLAF"; do
  [ -f "$f" ] || { echo "missing: $f (see archon-coop/tools/rc9-sandbox/README.md)"; exit 2; }
done
rm -rf "$W"; mkdir -p "$W"/{gen,forks,main,launcher,test,runner}
GAMECP=$(ls "$JARS"/*.jar | grep -v -- -sources | tr '\n' ':')
VERSION=$(python3 -c "import re;s=open('$MOD/mod_info.json').read();print(re.search(r'\"version\"\s*:\s*\"([^\"]+)\"',s).group(1))")
COMMIT=$(git -C "$REPO" rev-parse --short=12 HEAD 2>/dev/null || echo dev-uncommitted)
mkdir -p "$W/gen/coop/build"
cat > "$W/gen/coop/build/CoopBuildInfo.java" <<EOF
package coop.build;

public final class CoopBuildInfo {
    public static final String VERSION = "$VERSION";
    public static final String GIT_COMMIT = "$COMMIT";

    private CoopBuildInfo() {
    }
}
EOF
cat > "$W/gen/coop/build/CoopForksBuildInfo.java" <<EOF
package coop.build;

public final class CoopForksBuildInfo {
    private static final String VERSION_VALUE = "$VERSION";
    private static final String GIT_COMMIT_VALUE = "$COMMIT";

    private CoopForksBuildInfo() {
    }

    public static String version() {
        return VERSION_VALUE;
    }

    public static String gitCommit() {
        return GIT_COMMIT_VALUE;
    }
}
EOF
JC="javac -nowarn -encoding UTF-8 -proc:none --release 17"
# 1. forks (what build.gradle puts in coop-forks.jar)
{ find "$MOD/forks" "$MOD/src/main/java/coop/rng" "$MOD/src/main/java/coop/presence" \
       "$MOD/src/main/java/coop/ambient" "$MOD/src/main/java/coop/storm" -name '*.java'
  echo "$W/gen/coop/build/CoopForksBuildInfo.java"; } > "$W/forks.list"
$JC -cp "$GAMECP" -d "$W/forks" @"$W/forks.list" > "$W/forks.log" 2>&1 || { echo "FORKS COMPILE FAILED"; grep -A2 error: "$W/forks.log" | head -40; exit 2; }
# 2. main (coop.jar)
{ find "$MOD/src/main/java" -name '*.java' | grep -v -e '/coop/ambient/' -e '/coop/storm/'
  echo "$W/gen/coop/build/CoopBuildInfo.java"; echo "$W/gen/coop/build/CoopForksBuildInfo.java"; } > "$W/main.list"
$JC -cp "$W/forks:$GAMECP" -d "$W/main" @"$W/main.list" > "$W/main.log" 2>&1 || { echo "MAIN COMPILE FAILED"; grep -A2 error: "$W/main.log" | head -60; exit 2; }
# 3. launcher
find "$MOD/src/launcher/java" -name '*.java' > "$W/launcher.list"
$JC -cp "$W/main:$JARS/json.jar:$JARS/log4j-1.2.9.jar:$FLATLAF" -d "$W/launcher" @"$W/launcher.list" > "$W/launcher.log" 2>&1 || { echo "LAUNCHER COMPILE FAILED"; grep -A2 error: "$W/launcher.log" | head -40; exit 2; }
[ -d "$MOD/src/launcher/resources" ] && cp -r "$MOD/src/launcher/resources/." "$W/launcher/"
[ -d "$MOD/src/main/resources" ] && cp -r "$MOD/src/main/resources/." "$W/main/"
# 4. tests (HANDOFF: leave out CoopLightDeferredEngagementTest, which extends a forked class the real jar shadows)
find "$MOD/src/test/java" -name '*.java' | grep -v CoopLightDeferredEngagementTest > "$W/test.list"
CP="$W/forks:$W/main:$W/launcher:$GAMECP$JUNIT:$FLATLAF"
$JC -cp "$CP" -d "$W/test" @"$W/test.list" > "$W/test.log" 2>&1 || { echo "TEST COMPILE FAILED"; grep -A2 error: "$W/test.log" | head -60; exit 2; }
[ -d "$MOD/src/test/resources" ] && cp -r "$MOD/src/test/resources/." "$W/test/"
$JC -cp "$JUNIT" -d "$W/runner" "$HERE/CoopTestMain.java" > "$W/runner.log" 2>&1 || { cat "$W/runner.log"; exit 2; }
echo "compiled: forks $(wc -l < "$W/forks.list") main $(wc -l < "$W/main.list") launcher $(wc -l < "$W/launcher.list") test $(wc -l < "$W/test.list") files"
# 5. run from the mod folder (tests read data/ and docs/ relative to it), forks first as in the game
cd "$MOD"
if [ "$RC9_XVFB" = 1 ]; then RUN=(xvfb-run -a -s "-screen 0 1920x1080x24" java); else RUN=(java -Djava.awt.headless=true); fi
timeout 3000 "${RUN[@]}" -Dcoop.spike.upnp=false \
  --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED \
  --add-opens=java.base/java.lang.reflect=ALL-UNNAMED --add-opens=java.base/java.text=ALL-UNNAMED \
  --add-opens=java.desktop/java.awt=ALL-UNNAMED --add-opens=java.desktop/java.awt.font=ALL-UNNAMED \
  -cp "$W/test:$CP:$W/runner" CoopTestMain "$W/test" "${3:-}" > "$W/run.txt" 2>&1
RC=$?
grep -E '^(FAIL|CONTAINER-FAIL) ' "$W/run.txt" | sort > "$W/fails.txt"
grep -E '^ABORT ' "$W/run.txt" | sort > "$W/aborts.txt"
grep '^TOTAL' "$W/run.txt"
echo "exit=$RC  failures listed in $W/fails.txt"
