#!/bin/bash
# Build and install the Archon co-op stack on a Mac, and set up a second copy of the game for a
# two-window test on one machine. Run it from anywhere inside the ssect_mod checkout.
#
# Two windows on one Mac, the short way:
#   coop-mac.sh setup                  first time: build, install, make the guest copy, set both roles
#   coop-mac.sh launch both            open the host, then the guest, each brought to the front
#   coop-mac.sh seed new               before a new campaign: one fresh sector seed for both copies
#   coop-mac.sh install                after a git pull: rebuild; the guest copy is refreshed too
#   coop-mac.sh logs                   zip both logs, the recordings and the newest test run's report and
#                                      screenshots onto the Desktop, to send back
#
# A partner on a Windows PC, after install on this Mac (see archon-coop/WINDOWS_QUICKSTART.md):
#   coop-mac.sh pack                   zip this copy's ticked mods with the Windows setup script, to send
#   coop-mac.sh role APP host          host on port 7777 (APP: /Applications/Starsector.app)
#   coop-mac.sh address                the address to give your partner (Tailscale, or the same network)
#   coop-mac.sh password APP PW [NAME] the session password (the same on both computers) and your name
#   coop-mac.sh testoff                before playing for real: every test flag off (bridge, self-test, ...)
#
# Record a real session for debugging afterwards (nothing is checked or driven; see
# archon-coop/PLAY_AND_RECORD_TWO_MACS.md):
#   coop-mac.sh record host on         this Mac's copy logs more and takes a screenshot now and then
#   coop-mac.sh logs                   after playing: the logs, state timeline and screenshots in one zip
#   coop-mac.sh record host off        back to normal logging
#
# The semi-automated test (the runner drives both games through the mod's in-game test bridge):
#   coop-mac.sh bridge both on         give both copies the test bridge (loopback only, random token);
#                                      "basic" instead of "on" leaves out the campaign checks' verbs;
#                                      "full" adds the expanded run's verbs (fulltest)
#   coop-mac.sh launch both            start both games, then load the campaign in each
#   coop-mac.sh drive                  run the test; it says when it needs you and in which window
#   coop-mac.sh burst                  record every frame both games draw for 4 s (fly or follow first)
#   coop-mac.sh testsave               the expanded run: first copy each copy's newest save as a test copy
#   coop-mac.sh bridge both full       give both copies the expanded run's verbs too, then load the copy
#   coop-mac.sh fulltest               run the expanded test (seeding, rule-off, refit, auto-deploy)
#   coop-mac.sh bridge both off        take the bridge off again when you are done testing
#   coop-mac.sh testoff                or take every test flag off both copies at once
#
# Every command:
#   coop-mac.sh check   [APP]          show what the script finds in the app, change nothing
#   coop-mac.sh install [APP]          build both mods, install them, patch the classpath, enable mods,
#                                      and bring an existing guest copy's mods up to date. Another
#                                      folder holding either mod is moved to <game>/coop-mac-moved
#   coop-mac.sh setup   [APP]          install, then make the guest copy if there is none, then set the
#                                      host and guest roles
#   coop-mac.sh selftest APP record|script|off   the test bot's recorder flag (see archon-coop/test-bot)
#   coop-mac.sh viewcheck [host|guest|both|APP] on|off   the battle view's content check
#                                      (-Dcoop.viewcheck=1; default host): load a save, start a Simulator
#                                      battle, then send saves/common/coop_viewcheck.json.data. testoff
#                                      takes it off too
#   coop-mac.sh bridge  host|guest|both|APP on|basic|full|off [PORT]   the mod's in-game test bridge on this
#                                      copy's launch line: 127.0.0.1 only, a fresh random token (host 7801,
#                                      guest 7802). On allows the runner's verbs and the campaign checks'
#                                      small wallet, gift, standing and trade changes (verbs=test,campaign);
#                                      basic allows the runner's verbs only (verbs=test); full adds the
#                                      expanded run's test-campaign mark, seeding, host options and refit
#                                      (verbs=test,campaign,full; the game seeds only a marked campaign
#                                      with the partner on this Mac). Off removes all three flags
#   coop-mac.sh record [host|guest|both|APP] on|off   record mode for real play (-Dcoop.record=1;
#                                      default host): debug logging, the state timeline and an in-game
#                                      screenshot every 60 s on the map and 20 s in battle, into
#                                      saves/common. Checks and changes nothing; testoff leaves it on
#   coop-mac.sh testoff [host|guest|both|APP]   take every test-only flag off (default: both copies):
#                                      the bridge, the self-test, -Dcoop.viewcheck, -Dcoop.joint.probe and
#                                      the -Dcoop.debug.* switches. The role, seed and stream stay. A copy
#                                      keeps its test flags until this (or bridge/selftest off) runs, and
#                                      the game says so in its message feed when a session starts
#   coop-mac.sh drive   [OPTIONS]      run the semi-automated test (coopbot drive; --help lists options)
#   coop-mac.sh fulltest [OPTIONS]     the expanded test run on a test campaign (coopbot full; --help
#                                      lists options). Needs bridge both full
#   coop-mac.sh testsave [host|guest|both|APP] [SAVE]   copy a save (default: each copy's newest) into
#                                      a new save folder whose character is "<name> (test copy)", for the
#                                      expanded run to mark and seed; the original is never changed
#   coop-mac.sh burst   [OPTIONS]      one motion burst in both games now, to measure jerkiness
#                                      (coopbot burst; --help lists options)
#   coop-mac.sh stream  APP low|medium|high|off|default [thread] [pbo]   battle stream quality on this
#                                      copy (it only matters on the machine that fights the battle)
#   coop-mac.sh enable  [APP]          tick the mods (and their libraries) without rebuilding
#   coop-mac.sh test    [APP]          run the starsector-coop unit tests against this game's jars
#   coop-mac.sh guest-copy [APP] [COPY]  copy the app for a second window (default ~/Applications/Starsector-Guest.app);
#                                      the copy gets the guest role
#   coop-mac.sh launch  host|guest|both|APP   open that copy and bring its window to the front
#   coop-mac.sh role    APP host|guest|off [HOST]   host on 7777, join HOST:7777 (default 127.0.0.1), or neither;
#                                      the copy keeps its sector seed (or takes the other copy's)
#   coop-mac.sh seed    [new|show|SEED]   the sector seed a New Game uses, on both copies at once:
#                                      new rolls a fresh one (setup does too), SEED sets your partner's
#                                      (MN- and digits). Loading a save ignores it
#   coop-mac.sh doctor                 the test bot's read-only check of both copies
#   coop-mac.sh pack    [APP] [DIR]    every mod ticked in APP, as installed there, plus
#                                      archon-coop/windows/ (coop-win.bat), in one zip (default DIR:
#                                      ~/Desktop). The partner unzips it and runs coop-win.bat
#   coop-mac.sh release [APP] [DIR]    the prebuilt Mac release zip (default DIR: ~/Desktop): the co-op
#                                      mod and Cooperative Combat as installed in APP, the double-click
#                                      installer and uninstaller, and the player guides. LazyLib and
#                                      LunaLib are fetched by the installer; no game file goes in it
#   coop-mac.sh password APP PASSWORD|off [NAME]   the session password and player name, in
#                                      <saves>/common/coop_options.json.data (same password on both)
#   coop-mac.sh address                this Mac's addresses: Tailscale, then the same network
#   coop-mac.sh saves   [APP]          which save to load to carry on or rejoin: each co-op campaign's
#                                      newest save on this copy, from the game's own save index
#   coop-mac.sh logs    [HOST_APP] [GUEST_APP]   collect both logs, the recordings and the newest test
#                                      run's report folder (report.md, screenshots, bursts) into one zip
#   coop-mac.sh help                   this list
#
# APP defaults to /Applications/Starsector.app (or $COOP_HOST_APP), the guest copy to
# ~/Applications/Starsector-Guest.app (or $COOP_GUEST_APP). Quit both games before install, setup or role.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"
COOP_SRC="$REPO/starsector-coop"
CC_SRC="$REPO/cooperative-combat/CoOpCombat"
BOT="$REPO/archon-coop/test-bot/coopbot.sh"
FORKS_MARK="coop-forks.jar"
HOST_APP="${COOP_HOST_APP:-/Applications/Starsector.app}"
GUEST_APP="${COOP_GUEST_APP:-$HOME/Applications/Starsector-Guest.app}"

say()  { printf '%s\n' "$*"; }
die()  { printf 'STOP: %s\n' "$*" >&2; exit 1; }

resolve_app() {
  local app="${1:-$HOST_APP}"
  [ -d "$app" ] || die "no app at '$app'. Run: ls -d /Applications/*tar* ~/Applications/*tar* 2>/dev/null"
  APP="$(cd "$app" && pwd)"
  CORE="$(dirname "$(find "$APP" -name starfarer.api.jar -not -path '*/mods/*' 2>/dev/null | head -1 || true)")"
  [ -f "$CORE/starfarer.api.jar" ] || die "starfarer.api.jar not found inside $APP"
  if [ -d "$APP/mods" ]; then MODS="$APP/mods"
  elif [ -d "$(dirname "$APP")/mods" ]; then MODS="$(dirname "$APP")/mods"
  else die "no mods folder found in $APP or next to it. Start the game once, then try again"; fi
  # The file that starts the JVM: a script in Contents/MacOS, else Info.plist, else a vmparams file.
  LAUNCH=""
  local f
  for f in "$APP"/Contents/MacOS/* "$APP/Contents/Info.plist" "$CORE/vmparams" "$APP/vmparams"; do
    [ -f "$f" ] || continue
    case "$f" in *.jar|*.dylib|*.log) continue ;; esac
    if LC_ALL=C grep -q 'starfarer.api.jar' "$f" 2>/dev/null; then LAUNCH="$f"; break; fi
  done
  JAVA_BIN="$(find "$APP" -path '*/bin/java' -type f 2>/dev/null | head -1 || true)"
}

# The folder holding the mod with this id (from its mod_info.json), or nothing. With "all" as the
# second argument: every folder holding it, one per line.
mod_dir() {
  python3 - "$MODS" "$1" "${2:-}" <<'PY'
import os, re, sys
mods, want = sys.argv[1], sys.argv[2].lower()
every = len(sys.argv) > 3 and sys.argv[3] == "all"
for d in sorted(os.listdir(mods)):
    p = os.path.join(mods, d, "mod_info.json")
    try: s = open(p, encoding="utf-8", errors="replace").read()
    except OSError: continue
    s = re.sub(r'"dependencies"\s*:\s*\[.*?\]', '', s, flags=re.S)   # a dependency's id is not the mod's
    m = re.search(r'"id"\s*:\s*"([^"]+)"', s)
    if m and m.group(1).lower() == want:
        print(os.path.join(mods, d))
        if not every: break
PY
}

# Moves every folder in the mods folder that holds the mod with id $1, other than $2, out of the
# mods folder into <game>/coop-mac-moved (never deletes it). Two folders with one id clash in the
# game, and check, pack and release would pick whichever sorts first, the stale one included.
move_aside_same_id() {
  local id="$1" keep="$2" other aside
  while IFS= read -r other; do
    [ -n "$other" ] && [ "$other" != "$keep" ] || continue
    aside="$(dirname "$MODS")/coop-mac-moved/$(date +%Y%m%d-%H%M%S)-$(basename "$other")"
    mkdir -p "$(dirname "$aside")"
    mv "$other" "$aside" || die "could not move $other out of the way. Move it out of $MODS by hand, then run install again"
    say "Moved aside:  $other (also id $id; now $aside)"
  done <<EOF_DIRS
$(mod_dir "$id" all)
EOF_DIRS
}

# Mods the stack needs: LunaLib (Cooperative Combat's settings) and LazyLib (LunaLib's Kotlin
# runtime; without it the game stops at load with "kotlin/jvm/internal/Intrinsics").
REQUIRED_MODS="lunalib:LunaLib lw_lazylib:LazyLib"
# Nexerelin also needs MagicLib; both are checked only when Nexerelin is installed.
NEX_MODS="MagicLib:MagicLib"

check_libs() {
  local missing="" entry id name dir
  for entry in $REQUIRED_MODS; do
    id="${entry%%:*}"; name="${entry#*:}"; dir="$(mod_dir "$id")"
    say "$(printf '%-14s' "$name:")${dir:-NOT FOUND - download it and unzip it into $MODS}"
    [ -n "$dir" ] || missing="$missing $name"
  done
  if [ -n "$(mod_dir nexerelin)" ]; then
    say "Nexerelin:    $(mod_dir nexerelin)"
    for entry in $NEX_MODS; do
      id="${entry%%:*}"; name="${entry#*:}"; dir="$(mod_dir "$id")"
      say "$(printf '%-14s' "$name:")${dir:-NOT FOUND - Nexerelin needs it}"
      [ -n "$dir" ] || missing="$missing $name"
    done
  fi
  MISSING_LIBS="$missing"
}

show() {
  say "App:          $APP"
  say "Game jars:    $CORE"
  say "Mods folder:  $MODS"
  bash "$BOT" buildcheck --installed "$(mod_dir coop)" --copy "$APP"
  local dup; dup="$(mod_dir coop all | sed -n '2,$p')"
  if [ -n "$dup" ]; then
    say "Co-op mod:    WARNING: more than one folder holds it: $(mod_dir coop all | tr '\n' ' ')"
    say "              Run coop-mac.sh install (it moves the extra one aside), or move it out of $MODS"
  fi
  say "Launch file:  ${LAUNCH:-NOT FOUND}"
  if ! launch_head_ok; then
    say "Launch file:  BROKEN: its first line does not start with #!, so macOS will not open the game"
    say "              (\"incorrect executable format\"). Run: coop-mac.sh testoff  (it repairs stray -Dcoop flags there)"
  fi
  say "Game Java:    ${JAVA_BIN:-NOT FOUND}"
  if [ -n "$JAVA_BIN" ]; then "$JAVA_BIN" -version 2>&1 | head -1 | sed 's/^/              /' || true; fi
  check_libs
  if [ -n "$LAUNCH" ]; then
    if grep -q "$FORKS_MARK" "$LAUNCH"; then say "Classpath:    coop-forks.jar is on it"
    else say "Classpath:    coop-forks.jar is NOT on it yet"; fi
    say "Coop flags:   $(grep -o -- '-Dcoop\.[A-Za-z.]*=[^ ]*' "$LAUNCH" | sed -E 's/(bridge\.token=).*/\1(set)/' | tr '\n' ' ' || true)"
    say "Plays as:     $(plays_as)"
    say "Sector seed:  $(flag_value newGameSeed || echo 'none (no role)')"
    say "Self-test:    $(flag_value selftest || echo off)"
    say "Record mode:  $(flag_value record >/dev/null && echo 'on (coop-mac.sh logs collects it)' || echo off)"
    if flag_value debug.bridge >/dev/null; then
      say "Test bridge:  on, 127.0.0.1:$(flag_value debug.bridge) ($(flag_value debug.bridge.token >/dev/null && echo 'token set' || echo 'NO token'), verbs=$(flag_value debug.bridge.verbs || echo all))"
    else
      say "Test bridge:  off"
    fi
    local tf; tf="$(test_flags)"
    if [ -n "$tf" ]; then say "Test tools:   ON: $tf (for test runs; before real play: coop-mac.sh testoff)"
    else say "Test tools:   none (ready for real play)"; fi
  fi
  say "Password:     $(password_state)"
  local m; for m in xstream-1.4.10.jar log4j-1.2.9.jar json.jar lwjgl.jar lwjgl_util.jar; do
    [ -f "$CORE/$m" ] || say "Missing:      $CORE/$m (the build needs it)"
  done
}

# The value of -Dcoop.NAME=... on this copy's launch line; fails when the flag is absent.
flag_value() {
  [ -n "$LAUNCH" ] || return 1
  local v
  v="$(grep -o -- "-Dcoop\.$1=[^ \"']*" "$LAUNCH" | head -1 | cut -d= -f2- || true)"
  [ -n "$v" ] || return 1
  printf '%s' "$v"
}

# The test-only flags on this copy's launch line, as one short list ("bridge selftest=script"), or
# nothing. The role, the seed, the password and the stream quality are real-play settings: not listed.
test_flags() {
  [ -n "$LAUNCH" ] || return 0
  grep -Eo -- '-Dcoop\.(debug\.[A-Za-z.]+|selftest|viewcheck|joint\.probe)=[^ "'"'"']*' "$LAUNCH" 2>/dev/null \
    | grep -Ev -- '^-Dcoop\.debug\.bridge\.(token|verbs)=' \
    | sed -E -e 's/^-Dcoop\.//' -e 's/^debug\.bridge=.*/bridge/' | tr '\n' ' ' | sed 's/ $//' || true
}

# A fresh sector seed: MN- and a random number that fits a signed 64-bit long, the only shape the
# mod takes (CoopNetStartupConfig.validateNewGameSeed; the launcher's CoopSeeds makes the same).
new_seed() { python3 -c 'import secrets; print("MN-%d" % secrets.randbits(63))'; }

valid_seed() {
  python3 -c 'import re, sys; s = sys.argv[1]; sys.exit(0 if re.fullmatch(r"MN-[0-9]{1,19}", s) and int(s[3:]) < 2**63 else 1)' "$1"
}

# The sector seed on another copy's launch line, or nothing.
seed_of() {
  [ -d "$1" ] || return 0
  ( resolve_app "$1" >/dev/null 2>&1 && flag_value newGameSeed ) 2>/dev/null || true
}

# The seed a role keeps: this copy's own, else the host copy's or the guest copy's, else a new one.
# Host and guest must start a New Game on the same seed, so a copy never picks one on its own.
shared_seed() {
  local s
  s="$(flag_value newGameSeed || true)"
  [ -n "$s" ] && valid_seed "$s" && { printf '%s' "$s"; return 0; }
  for s in "$(seed_of "$HOST_APP")" "$(seed_of "$GUEST_APP")"; do
    [ -n "$s" ] && valid_seed "$s" && { printf '%s' "$s"; return 0; }
  done
  new_seed
}

# What this copy does when a New Game or a load starts, in words.
plays_as() {
  local port host
  if port="$(flag_value hostPort)"; then
    printf 'host, on port %s' "$port"
  elif host="$(flag_value connectHost)"; then
    printf 'guest, joining %s:%s' "$host" "$(flag_value connectPort || echo 7777)"
  else
    printf 'single player (no role; set one with: coop-mac.sh role APP host|guest)'
  fi
}

find_jdk17() {
  if [ -x /usr/libexec/java_home ] && /usr/libexec/java_home -v 17 >/dev/null 2>&1; then
    export JAVA_HOME="$(/usr/libexec/java_home -v 17)"
  fi
  [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/javac" ] \
    || die "JDK 17 not found. Install it with: brew install --cask temurin@17"
  say "Building with $("$JAVA_HOME/bin/javac" -version 2>&1)"
}

# The classpath entry, relative to the folder the game runs from when the mods folder is in the
# bundle, so a copied app keeps working and no path with a space ends up on an unquoted line.
forks_entry() {
  case "$MODS" in
    "$APP"/*) python3 -c 'import os,sys; print(os.path.relpath(sys.argv[1], sys.argv[2]))' \
                "$MODS/coop/jars/coop-forks.jar" "$CORE" ;;
    *) printf '%s' "$MODS/coop/jars/coop-forks.jar" ;;
  esac
}

patch_classpath() {
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game. Send the output of: ls -R '$APP/Contents/MacOS'"
  case "$LAUNCH" in *.plist) die "the classpath is in $LAUNCH, which this script does not edit. Send that file's ClassPath entry" ;; esac
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  local entry; entry="$(forks_entry)"
  python3 - "$LAUNCH" "$entry" <<'PY'
import re, sys
path, entry = sys.argv[1], sys.argv[2]
s = open(path, encoding='utf-8', errors='surrogateescape').read()
s = re.sub(r'[^\s:"\']*coop-forks\.jar:', '', s)          # drop an old entry, wherever it was
new, n = re.subn(r'(-classpath|-cp)(\s+"?)', lambda m: m.group(1) + m.group(2) + entry + ':', s, count=1)
if n != 1:
    sys.exit('STOP: no -classpath or -cp found in ' + path)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(new)
PY
  say "Classpath:    $entry is first (backup at $LAUNCH.coop-backup)"
}

# set_role ROLE [ADDRESS] [SEED]: without SEED the copy keeps the seed it shares (shared_seed).
set_role() {
  local role="$1" address="${2:-127.0.0.1}" seed="${3:-}"
  case "$address" in *[!A-Za-z0-9.:-]*|"") die "'$address' is not an address" ;; esac
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  [ -n "$seed" ] || seed="$(shared_seed)"
  valid_seed "$seed" || die "'$seed' is not a sector seed: MN- and digits, at most 9223372036854775807"
  local flags=""
  case "$role" in
    host)  flags="-Dcoop.hostPort=7777 -Dcoop.newGameSeed=$seed" ;;
    guest) flags="-Dcoop.connectHost=$address -Dcoop.connectPort=7777 -Dcoop.newGameSeed=$seed" ;;
    off)   flags="" ;;
    *) die "role must be host, guest or off" ;;
  esac
  python3 - "$LAUNCH" "$flags" <<'PY'
import re, sys
path, flags = sys.argv[1], sys.argv[2]
s = open(path, encoding='utf-8', errors='surrogateescape').read()
# Drop every earlier role flag, whatever whitespace (space, tab, newline) sits before it.
s = re.sub(r'(?<=\s)-Dcoop\.(hostPort|connectHost|connectPort|newGameSeed)=\S*[ \t]*', '', s)
if flags:
    s, n = re.subn(r'(\s)(-classpath|-cp)(\s)', lambda m: m.group(1) + flags + ' ' + m.group(2) + m.group(3), s, count=1)
    if n != 1:
        sys.exit('STOP: no -classpath or -cp found in ' + path)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(s)
PY
  say "Role:         $role (${flags:-no role flags})"
}

# coop-mac.sh seed [new|show|SEED]: the sector seed on both copies' launch lines at once, so host and
# guest generate the same sector. A seed only matters at New Game; a loaded save keeps its own.
seed_cmd() {
  local arg="${1:-show}" seed="" app host="" guest="" port
  case "$arg" in
    show) ;;
    new)  seed="$(new_seed)" ;;
    *)    valid_seed "$arg" || die "'$arg' is not a sector seed: MN- and digits, at most 9223372036854775807 (or say new)"
          seed="$arg" ;;
  esac
  for app in "$HOST_APP" "$GUEST_APP"; do
    [ -d "$app" ] || continue
    resolve_app "$app"
    if [ -n "$seed" ]; then
      if port="$(flag_value hostPort)"; then set_role host 127.0.0.1 "$seed" >/dev/null
      elif host="$(flag_value connectHost)"; then set_role guest "$host" "$seed" >/dev/null
      else say "Seed:         $APP has no role, so it plays single player and gets no seed"; continue; fi
    fi
    say "Seed:         $(flag_value newGameSeed || echo 'none (no role)') on $APP ($(plays_as))"
  done
  [ -n "$seed" ] || return 0
  say "A New Game in both windows (host first) now makes a sector neither of you has played."
  say "Loading a save is unaffected. A partner on another computer sets the same seed:"
  say "  Mac: coop-mac.sh seed $seed    Windows: coop-win.bat seed $seed"
}

# True unless the launch file is a script in Contents/MacOS whose first bytes are not "#!". macOS
# refuses to open an app whose executable script lost its first line ("incorrect executable
# format"); a flag typed at the top of the file by hand does exactly that.
launch_head_ok() {
  [ -n "$LAUNCH" ] || return 0
  case "$LAUNCH" in */Contents/MacOS/*) ;; *) return 0 ;; esac
  [ "$(head -c 2 "$LAUNCH" 2>/dev/null)" = "#!" ]
}

# Python that every launch-line edit below runs first: -Dcoop flags that ended up in front of the
# script's "#!" line (typed there by hand) are taken off again, so the script starts with "#!".
HEAL_HEAD_PY='
def heal_head(s):
    m = re.match(r"(?:\s*-Dcoop\.\S+)+\s*(?=#!)", s)
    return s[m.end():] if m else s
'

# Sets -Dcoop.viewcheck=1 on this copy's launch line (on) or removes it (off). Same edit as
# set_selftest; it also repairs a launch file whose first line a hand edit broke.
set_viewcheck() {
  local mode="$1"
  case "$mode" in on|off) ;; *) die "viewcheck must be on or off" ;; esac
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  local flag=""; [ "$mode" = off ] || flag="-Dcoop.viewcheck=1"
  python3 - "$LAUNCH" "$flag" "$HEAL_HEAD_PY" <<'PY'
import re, sys
path, flag, heal = sys.argv[1], sys.argv[2], sys.argv[3]
exec(heal)
s = open(path, encoding='utf-8', errors='surrogateescape').read()
s = heal_head(s)
s = re.sub(r'(?<![^\s])-Dcoop\.viewcheck=\S*[ \t]*', '', s)
if flag:
    s, n = re.subn(r'(\s)(-classpath|-cp)(\s)', lambda m: m.group(1) + flag + ' ' + m.group(2) + m.group(3), s, count=1)
    if n != 1:
        sys.exit('STOP: no -classpath or -cp found in ' + path)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(s)
PY
  launch_head_ok || die "the first line of $LAUNCH still does not start with #!. Copy $LAUNCH.coop-backup over it, then run install and role again"
  say "View check:   $mode on $APP"
}

viewcheck_cmd() {
  local which="${1:-host}" mode="${2:-}"
  case "$which" in on|off) mode="$which"; which=host ;; esac
  case "$which" in
    host)  resolve_app "$HOST_APP"; set_viewcheck "$mode" ;;
    guest) need_guest_copy; resolve_app "$GUEST_APP"; set_viewcheck "$mode" ;;
    both)  resolve_app "$HOST_APP"; set_viewcheck "$mode"
           if [ -d "$GUEST_APP" ]; then resolve_app "$GUEST_APP"; set_viewcheck "$mode"; fi ;;
    *)     resolve_app "$which"; set_viewcheck "$mode" ;;
  esac
  if [ "$mode" = on ]; then
    say "Start the game, load a save, open a ship's refit screen and start a Simulator battle. About"
    say "20 seconds in, a battle message says the check is done. The report is saves/common/coop_viewcheck.json.data"
    say "inside the app. coop-mac.sh testoff (or viewcheck ... off) takes the flag off again."
  fi
}

# Sets -Dcoop.record=1 on this copy's launch line (on) or removes it (off). Same edit as set_viewcheck.
set_record() {
  local mode="$1"
  case "$mode" in on|off) ;; *) die "record must be on or off" ;; esac
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  local flag=""; [ "$mode" = off ] || flag="-Dcoop.record=1"
  python3 - "$LAUNCH" "$flag" "$HEAL_HEAD_PY" <<'PY5'
import re, sys
path, flag, heal = sys.argv[1], sys.argv[2], sys.argv[3]
exec(heal)
s = open(path, encoding='utf-8', errors='surrogateescape').read()
s = heal_head(s)
s = re.sub(r'(?<![^\s])-Dcoop\.record=\S*[ \t]*', '', s)
if flag:
    s, n = re.subn(r'(\s)(-classpath|-cp)(\s)', lambda m: m.group(1) + flag + ' ' + m.group(2) + m.group(3), s, count=1)
    if n != 1:
        sys.exit('STOP: no -classpath or -cp found in ' + path)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(s)
PY5
  launch_head_ok || die "the first line of $LAUNCH still does not start with #!. Copy $LAUNCH.coop-backup over it, then run install and role again"
  say "Record mode:  $mode for $APP"
}

record_cmd() {
  local which="${1:-host}" mode="${2:-}"
  case "$which" in on|off) mode="$which"; which=host ;; esac
  case "$which" in
    host)  resolve_app "$HOST_APP"; set_record "$mode" ;;
    guest) need_guest_copy; resolve_app "$GUEST_APP"; set_record "$mode" ;;
    both)  resolve_app "$HOST_APP"; set_record "$mode"
           if [ -d "$GUEST_APP" ]; then resolve_app "$GUEST_APP"; set_record "$mode"; fi ;;
    *)     resolve_app "$which"; set_record "$mode" ;;
  esac
  if [ "$mode" = on ]; then
    say "Restart the game for it to take effect. Play as usual; nothing is checked or driven."
    say "Afterwards: coop-mac.sh logs (zips the logs, the state timeline and the screenshots)."
  fi
}

# Sets -Dcoop.selftest on this copy's launch line (record, script) or removes it (off). Same edit as
# set_role: any earlier value goes, whatever whitespace precedes it, and the new one goes before
# -classpath. The role flags are left alone.
set_selftest() {
  local mode="$1"
  case "$mode" in record|script|off) ;; *) die "selftest mode must be record, script or off" ;; esac
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  local flag=""; [ "$mode" = off ] || flag="-Dcoop.selftest=$mode"
  python3 - "$LAUNCH" "$flag" <<'PY'
import re, sys
path, flag = sys.argv[1], sys.argv[2]
s = open(path, encoding='utf-8', errors='surrogateescape').read()
s = re.sub(r'(?<=\s)-Dcoop\.selftest=\S*[ \t]*', '', s)
if flag:
    s, n = re.subn(r'(\s)(-classpath|-cp)(\s)', lambda m: m.group(1) + flag + ' ' + m.group(2) + m.group(3), s, count=1)
    if n != 1:
        sys.exit('STOP: no -classpath or -cp found in ' + path)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(s)
PY
  say "Self-test:    $mode"
}

# Sets the battle stream's -Dcoop.joint.stream* flags on this copy's launch line (see
# archon-coop/BATTLE_STREAM.md). low/medium/high pick a preset, off turns the stream off on this
# machine, default removes every stream flag. "thread" encodes on a worker thread, "pbo" reads the
# screen back without stalling the frame. Same edit as set_selftest; other flags are left alone.
set_stream() {
  local preset="$1"; shift || true
  local flags=""
  case "$preset" in
    low|medium|high) flags="-Dcoop.joint.stream.preset=$preset" ;;
    off)     flags="-Dcoop.joint.stream=false" ;;
    default) flags="" ;;
    *) die "stream quality must be low, medium, high, off or default" ;;
  esac
  local extra
  for extra in "$@"; do
    case "$extra" in
      thread) flags="$flags -Dcoop.joint.stream.thread=true" ;;
      pbo)    flags="$flags -Dcoop.joint.stream.pbo=true" ;;
      "") ;;
      *) die "unknown stream option '$extra' (thread, pbo)" ;;
    esac
  done
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  python3 - "$LAUNCH" "$flags" <<'PY2'
import re, sys
path, flags = sys.argv[1], sys.argv[2].strip()
s = open(path, encoding='utf-8', errors='surrogateescape').read()
s = re.sub(r'(?<=\s)-Dcoop\.joint\.stream(\.[A-Za-z]+)?=\S*[ \t]*', '', s)
if flags:
    s, n = re.subn(r'(\s)(-classpath|-cp)(\s)', lambda m: m.group(1) + flags + ' ' + m.group(2) + m.group(3), s, count=1)
    if n != 1:
        sys.exit('STOP: no -classpath or -cp found in ' + path)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(s)
PY2
  say "Stream:       ${flags:-defaults (medium, on)}"
}

# Sets the in-game test bridge's three flags on this copy's launch line (on, basic) or removes them (off).
# Same edit as set_selftest. A fresh random token every time, so only the runner, which reads it back
# from this same line, can use the bridge. verbs=test keeps it to the runner's verbs; on adds the
# campaign checks' verbs (verbs=test,campaign: bounded wallet, XP, story point, gift, standing and
# trade changes, each one undone by the runner).
set_bridge() {
  local mode="$1" port="${2:-7801}" flags="" token="" verbs="test,campaign"
  case "$mode" in on|off) ;; basic) verbs="test" ;; full) verbs="test,campaign,full" ;;
    *) die "bridge must be on, basic, full or off" ;; esac
  case "$port" in ""|*[!0-9]*) die "'$port' is not a port number" ;; esac
  [ "$port" -ge 1024 ] && [ "$port" -le 65535 ] || die "pick a port between 1024 and 65535"
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  if [ "$mode" != off ]; then
    token="$(python3 -c 'import secrets; print(secrets.token_hex(16))')"
    flags="-Dcoop.debug.bridge=$port -Dcoop.debug.bridge.token=$token -Dcoop.debug.bridge.verbs=$verbs"
  fi
  python3 - "$LAUNCH" "$flags" <<'PY3'
import re, sys
path, flags = sys.argv[1], sys.argv[2]
s = open(path, encoding='utf-8', errors='surrogateescape').read()
s = re.sub(r'(?<=\s)-Dcoop\.debug\.bridge(\.[A-Za-z]+)?=\S*[ \t]*', '', s)
if flags:
    s, n = re.subn(r'(\s)(-classpath|-cp)(\s)', lambda m: m.group(1) + flags + ' ' + m.group(2) + m.group(3), s, count=1)
    if n != 1:
        sys.exit('STOP: no -classpath or -cp found in ' + path)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(s)
PY3
  if [ "$mode" = on ]; then say "Test bridge:  on, 127.0.0.1:$port (fresh token, test and campaign-check verbs)"
  elif [ "$mode" = basic ]; then say "Test bridge:  on, 127.0.0.1:$port (fresh token, test verbs only)"
  elif [ "$mode" = full ]; then say "Test bridge:  on, 127.0.0.1:$port (fresh token, test, campaign-check and full-run verbs)"
  else say "Test bridge:  off"; fi
}

# Takes every test-only flag off this copy's launch line: the test bridge (port, token and verbs), the
# self-test, the battle view content check, the joint command probe and the -Dcoop.debug.* switches.
# The role, the seed and the stream quality stay: they are how this copy plays for real.
set_testoff() {
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  local before; before="$(test_flags)"
  if [ -z "$before" ] && launch_head_ok; then say "Test tools:   none on $APP"; return 0; fi
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  python3 - "$LAUNCH" "$HEAL_HEAD_PY" <<'PY4'
import re, sys
path, heal = sys.argv[1], sys.argv[2]
exec(heal)
s = open(path, encoding='utf-8', errors='surrogateescape').read()
s = heal_head(s)
s = re.sub(r'(?<![^\s])-Dcoop\.(debug\.[A-Za-z.]+|selftest|viewcheck|joint\.probe)=\S*[ \t]*', '', s)
open(path, 'w', encoding='utf-8', errors='surrogateescape').write(s)
PY4
  launch_head_ok || die "the first line of $LAUNCH still does not start with #!. Copy $LAUNCH.coop-backup over it, then run install and role again"
  say "Test tools:   off on $APP (took off: ${before:-nothing; repaired the first line})"
}

testoff_cmd() {
  case "${1:-both}" in
    host)  resolve_app "$HOST_APP"; set_testoff ;;
    guest) need_guest_copy; resolve_app "$GUEST_APP"; set_testoff ;;
    both)  resolve_app "$HOST_APP"; set_testoff
           if [ -d "$GUEST_APP" ]; then resolve_app "$GUEST_APP"; set_testoff; fi ;;
    *)     resolve_app "$1"; set_testoff ;;
  esac
  say "Restart a running game for it to take effect. The role, seed and stream settings are unchanged."
}

bridge_cmd() {
  local which="${1:-}" mode="${2:-}" port="${3:-}"
  case "$which" in
    host)  resolve_app "$HOST_APP"; set_bridge "$mode" "${port:-7801}" ;;
    guest) need_guest_copy; resolve_app "$GUEST_APP"; set_bridge "$mode" "${port:-7802}" ;;
    both)  need_guest_copy
           resolve_app "$HOST_APP"; set_bridge "$mode" 7801
           resolve_app "$GUEST_APP"; set_bridge "$mode" 7802 ;;
    "")    die "say which copy: coop-mac.sh bridge host|guest|both|APP on|basic|full|off" ;;
    *)     resolve_app "$which"; set_bridge "$mode" "${port:-7801}" ;;
  esac
  if [ "$mode" = full ]; then say "Restart the game(s) for it to take effect. Then: coop-mac.sh fulltest"
  elif [ "$mode" != off ]; then say "Restart the game(s) for it to take effect. Then: coop-mac.sh drive"; fi
}

# Copies one save folder of this copy (the newest, or the one named) into a new save folder, with
# " (test copy)" after the character name in its descriptor, so the expanded run marks and seeds a copy
# and never the player's own save. Nothing in the original folder is changed.
set_testsave() {
  local saves; saves="$(dirname "$MODS")/saves"
  [ -d "$saves" ] || die "no saves folder at $saves. Start the game and save once first"
  python3 - "$saves" "${1:-}" <<'PY6'
import os, re, shutil, sys, time
saves, want = sys.argv[1], sys.argv[2]
found = sorted(os.path.join(saves, d) for d in os.listdir(saves)
               if d.startswith("save_") and os.path.isfile(os.path.join(saves, d, "descriptor.xml")))
if want:
    pick = os.path.join(saves, os.path.basename(want.rstrip("/")))
    if pick not in found:
        sys.exit("STOP: no save folder %s in %s (there: %s)" % (want, saves, ", ".join(os.path.basename(f) for f in found) or "none"))
elif not found:
    sys.exit("STOP: no save in %s. Save the campaign once first" % saves)
else:
    pick = max(found, key=lambda p: os.path.getmtime(os.path.join(p, "descriptor.xml")))
name = os.path.basename(pick)
if "-testcopy" in name:
    print("Test save:    %s is a test copy already; load it in this game" % name)
    sys.exit(0)
base, number = re.match(r"(.*?)(?:_(\d+))?$", name).groups()
target = os.path.join(saves, "%s-testcopy%s_%d" % (base, number or "", int(time.time())))
if os.path.exists(target):
    sys.exit("STOP: %s is there already; run testsave again in a second" % target)
shutil.copytree(pick, target)
descriptor = os.path.join(target, "descriptor.xml")
s = open(descriptor, encoding="utf-8", errors="surrogateescape").read()
s, n = re.subn(r"(<characterName>)(.*?)(</characterName>)", lambda m: m.group(1) + m.group(2) + " (test copy)" + m.group(3), s, count=1, flags=re.S)
if n:
    open(descriptor, "w", encoding="utf-8", errors="surrogateescape").write(s)
print("Test save:    %s copied to %s%s" % (name, os.path.basename(target), "" if n else " (no character name found to label)"))
PY6
}

testsave_cmd() {
  case "${1:-both}" in
    host)  resolve_app "$HOST_APP"; set_testsave "${2:-}" ;;
    guest) need_guest_copy; resolve_app "$GUEST_APP"; set_testsave "${2:-}" ;;
    both)  resolve_app "$HOST_APP"; set_testsave "${2:-}"
           if [ -d "$GUEST_APP" ]; then resolve_app "$GUEST_APP"; set_testsave "${2:-}"; fi ;;
    *)     resolve_app "$1"; set_testsave "${2:-}" ;;
  esac
  say "In each game load the save whose character ends in (test copy). Then: coop-mac.sh bridge both full and coop-mac.sh fulltest"
}

enable_mods() {
  python3 - "$MODS/enabled_mods.json" <<'PY'
import json, os, sys
path = sys.argv[1]
data = {"enabledMods": []}
if os.path.exists(path):
    # Never fall back to an empty list here: writing it would untick every other mod the player had.
    try: data = json.load(open(path))
    except Exception: sys.exit("STOP: " + path + " is not plain JSON, so it was left alone. Tick the mods in the game's launcher, or fix that file, then run enable")
    if not isinstance(data, dict) or not isinstance(data.get("enabledMods", []), list):
        sys.exit("STOP: " + path + " has no enabledMods list, so it was left alone")
mods = data.setdefault("enabledMods", [])
want = ["lunalib", "lw_lazylib", "CoOpCombat", "coop"]
if "nexerelin" in [m.lower() for m in mods]:
    want.append("MagicLib")        # Nexerelin stays as you set it; MagicLib follows it
for m in want:
    if m not in mods: mods.append(m)
json.dump(data, open(path, "w"), indent=2)
print("Enabled:      " + ", ".join(mods))
PY
}

build_coop() {
  say "== Building starsector-coop"
  (cd "$COOP_SRC" && sh ./gradlew clean build -x test -PstarsectorCore="$CORE") \
    || die "starsector-coop did not build; send the errors above"
  move_aside_same_id coop "$MODS/coop"
  mkdir -p "$MODS/coop"
  rsync -a --delete --exclude .git --exclude build --exclude .gradle --exclude tmp_ff_analysis \
    "$COOP_SRC/" "$MODS/coop/"
  say "Installed:    $MODS/coop"
}

build_cc() {
  say "== Building Cooperative Combat (Archon fork)"
  local lunadir luna; lunadir="$(mod_dir lunalib)"
  luna="$(find "${lunadir:-/nonexistent}" -name '*.jar' 2>/dev/null | head -1 || true)"
  [ -n "$luna" ] || die "LunaLib is not in $MODS. Download it, unzip it into that folder, then run install again"
  local out; out="$(mktemp -d)"
  # Every game jar, because the mod touches two engine classes (combat Ship, util Pair) outside the API.
  local cp; cp="$(find "$CORE" -maxdepth 1 -name '*.jar' | tr '\n' ':')$luna"
  # One array entry per source file, so a checkout path with a space stays one argument (bash 3.2:
  # no mapfile, and an empty array is "unbound" under set -u, so it is counted by hand).
  local srcs=() src n=0
  while IFS= read -r src; do
    [ -z "$src" ] || { srcs[n]="$src"; n=$((n + 1)); }
  done <<EOF_SRCS
$(find "$CC_SRC/src" -name '*.java')
EOF_SRCS
  [ "$n" -gt 0 ] || die "no Cooperative Combat sources under $CC_SRC/src. Run git pull"
  "$JAVA_HOME/bin/javac" -nowarn --release 17 -encoding UTF-8 -cp "$cp" -d "$out" \
    "${srcs[@]}" || die "Cooperative Combat did not compile; send the errors above"
  local dest="$MODS/CoOpCombat"
  move_aside_same_id CoOpCombat "$dest"
  rm -rf "$dest"; mkdir -p "$dest/jars"
  cp -R "$CC_SRC/data" "$CC_SRC/graphics" "$dest/"
  cp "$CC_SRC"/text/* "$dest/"
  "$JAVA_HOME/bin/jar" cf "$dest/jars/StarSectorCoOpCombat.jar" -C "$out" .
  rm -rf "$out"
  say "Installed:    $dest"
}

# Builds and installs into $APP, then brings an existing guest copy up to date.
do_install() {
  show
  [ -z "$MISSING_LIBS" ] || die "missing:$MISSING_LIBS. Unzip each into $MODS, then run install again"
  find_jdk17; build_coop; build_cc; patch_classpath; enable_mods
  refresh_guest
}

# After an install, the guest copy still holds the old build, and the two would refuse each other at
# connect ("The two installs do not have the same mods"). This makes the guest copy's mods folder the
# same as the host's: the new build, the same libraries, the same ticked list. The copy keeps its
# own launch line (role and self-test flags) and its saves.
refresh_guest() {
  local host_app="$APP" host_mods="$MODS" guest="$GUEST_APP"
  [ -d "$guest" ] || return 0
  guest="$(cd "$guest" && pwd)"
  [ "$guest" != "$host_app" ] || return 0
  resolve_app "$guest"
  if [ "$MODS" = "$host_mods" ]; then
    say "Guest copy:   uses the same mods folder as $host_app, so it is already current"
  else
    say "== Refreshing the guest copy at $APP"
    rsync -a --delete "$host_mods/" "$MODS/"
    patch_classpath
    say "Guest copy:   its mods now match $host_mods; it plays as $(plays_as)"
  fi
  resolve_app "$host_app"
}

# Copies $APP to $1 for a second window and gives the copy the guest role.
make_guest_copy() {
  local src="$APP" dst="$1"
  case "$dst" in *" "*) die "pick a copy path without spaces" ;; esac
  [ ! -e "$dst" ] || die "$dst already exists. 'install' keeps its mods up to date, so you rarely need a new one. To start over, quit it, run: rm -rf '$dst', then run guest-copy again"
  say "== Copying $src to $dst (a full second game; this takes a minute)"
  mkdir -p "$(dirname "$dst")"; cp -R "$src" "$dst"
  xattr -dr com.apple.quarantine "$dst" 2>/dev/null || true
  # Start the copy with an empty log, so its starsector.log holds only the guest's own runs.
  find "$dst" -name starsector.log -type f -exec sh -c ': > "$1"' _ {} \;
  resolve_app "$dst"; patch_classpath
  # The copy came with the host's launch line. Left as it is, both windows would try to host on the
  # same port; as a guest it joins the host on this Mac. A self-test flag carries over unchanged.
  set_role guest 127.0.0.1
  show
  say "Copied to $dst. Its mods and saves are separate only if they live inside the app; check 'Mods folder' above."
}

# Opens $APP as a new instance and brings its window to the front. A window opened from Terminal can
# come up without focus, so clicks do nothing until the game is activated.
launch_one() {
  local tf; tf="$(test_flags)"
  if [ -n "$tf" ]; then
    say "Test tools ON in $APP: $tf"
    say "  They are for test runs. Playing with your partner for real? Quit it and run: coop-mac.sh testoff"
  fi
  launch_head_ok || die "macOS cannot open $APP: the first line of $LAUNCH does not start with #! (a hand edit put text in front of it). Run: coop-mac.sh testoff, then launch again"
  open -n "$APP"
  say "Started $APP ($(plays_as)). Waiting for its window..."
  sleep "${COOP_LAUNCH_WAIT:-8}"
  if osascript -e "tell application \"$APP\" to activate" >/dev/null 2>&1; then
    say "Brought it to the front. If clicks still do nothing, click its icon in the Dock once."
  else
    say "Could not bring it to the front. Click its icon in the Dock (or Cmd+Tab to it) once before clicking in the game."
  fi
}

need_guest_copy() {
  [ -d "$GUEST_APP" ] || die "there is no guest copy at $GUEST_APP yet. Make one with: coop-mac.sh setup"
}

say_how_to_connect() {
  say ""
  say "Host window first, then the guest window: press Play, then either"
  say "  New Game, make your character, and press the Continue option, which names the role:"
  say "    host: Continue (host coop game on port 7777)   guest: Continue (join coop host 127.0.0.1:7777)"
  say "  or Load Game and pick the co-op save from the campaign you are both playing."
  say "Both games then show the co-op lobby. The guest presses Ready, then the host presses Start session."
}

# The options file the game reads before a session: saves/common next to the mods folder.
options_file() { printf '%s' "$(dirname "$MODS")/saves/common/coop_options.json.data"; }

password_state() {
  local f; f="$(options_file)"
  [ -f "$f" ] || { printf 'none'; return 0; }
  python3 - "$f" <<'PY'
import json, sys
try: data = json.load(open(sys.argv[1], encoding="utf-8"))
except Exception: print("unreadable (" + sys.argv[1] + " is not plain JSON)"); sys.exit(0)
print("set (in " + sys.argv[1] + ")" if isinstance(data, dict) and data.get("coop.password") else "none")
PY
}

# Sets coop.password (or removes it with off) and, given a name, coop.playerName in this copy's
# saves/common/coop_options.json.data. Other keys in the file stay as they are.
set_password() {
  local pw="${1:-}" name="${2:-}" f
  [ -n "$pw" ] || die "say the password, or off: coop-mac.sh password APP PASSWORD|off [NAME]"
  f="$(options_file)"
  mkdir -p "$(dirname "$f")"
  python3 - "$f" "$pw" "$name" <<'PY'
import json, os, sys
path, pw, name = sys.argv[1:4]
data = {}
if os.path.exists(path):
    text = open(path, encoding="utf-8").read()
    if text.strip():
        try: data = json.loads(text)
        except ValueError: sys.exit("STOP: " + path + " is not plain JSON, so it was left alone. Fix or delete it, then try again")
        if not isinstance(data, dict): sys.exit("STOP: " + path + " is not a JSON object, so it was left alone")
if pw in ("off", "none"):
    data.pop("coop.password", None)
    print("Password:     none (an open session)")
else:
    data["coop.password"] = pw
    print("Password:     set (your partner sets the same one)")
if name:
    data["coop.playerName"] = name
    print("Player name:  " + name)
with open(path, "w", encoding="utf-8") as out:
    json.dump(data, out, indent=2)
    out.write("\n")
print("Saved in:     " + path)
PY
}

# Which save to load (issue #36): the game's own co-op save index, saves/common/coop_saves.json.data
# next to the mods folder, newest campaign first, each campaign's newest save whose folder is still
# there. The Windows launcher reads the same file (CoopSaveIndexReader). Reads only.
show_saves() {
  python3 - "$(dirname "$MODS")/saves" <<'PY'
import json, os, sys, time
saves = sys.argv[1]
index = os.path.join(saves, "common", "coop_saves.json.data")
def out(line=""): print(line)
if not os.path.isfile(index):
    out("No co-op saves yet: " + index + " is not there. The game writes it the first time a co-op")
    out("game saves. To carry on a campaign from before, use Load Game and pick it by its character.")
    sys.exit(0)
try:
    data = json.load(open(index, encoding="utf-8"))
    rows = data.get("saves", [])
    if not isinstance(rows, list): raise ValueError("no saves list")
except Exception as ex:
    out("Could not read " + index + " (" + str(ex).splitlines()[0][:80] + "). Nothing was changed.")
    out("Use Load Game and pick your newest co-op save by its character and date.")
    sys.exit(0)
def num(v):
    try: return int(v)
    except Exception: return 0
def text(v): return str(v).strip() if v is not None else ""
newest = {}
for r in rows:
    if not isinstance(r, dict): continue
    cid = text(r.get("campaignId"))
    folder = text(r.get("saveDirName"))
    if not cid: continue
    if folder and not os.path.isdir(os.path.join(saves, folder)): continue
    if cid not in newest or num(r.get("savedAtMillis")) > num(newest[cid].get("savedAtMillis")):
        newest[cid] = r
if not newest:
    out("No co-op save in " + index + " is still in the saves folder.")
    out("Use Load Game and pick your newest co-op save by its character and date.")
    sys.exit(0)
order = sorted(newest.values(), key=lambda r: num(r.get("savedAtMillis")), reverse=True)
def describe(r):
    when = num(r.get("savedAtMillis"))
    saved = time.strftime("%Y-%m-%d %H:%M", time.localtime(when / 1000.0)) if when > 0 else "at an unknown time"
    who = text(r.get("characterName")) or "(no name)"
    date = text(r.get("gameDate")) or "an unknown game date"
    role = text(r.get("role")).lower() or "none"
    if role == "none": role = "no role"
    seed = text(r.get("seedString"))
    folder = text(r.get("saveDirName"))
    lines = ["  %s, level %d, %s, saved %s" % (who, num(r.get("level")), date, saved),
             "  played as %s%s%s" % (role, ", seed " + seed if seed else "",
                                     ", folder saves/" + folder if folder else "")]
    return lines
out("To carry on your latest co-op campaign, use Load Game and pick:")
for line in describe(order[0]): out(line)
if len(order) > 1:
    out("")
    out("Older co-op campaigns on this copy, newest save of each:")
    for r in order[1:]:
        for line in describe(r): out(line)
out("")
out("Your partner loads their newest co-op save of the same campaign. If the two saves are from")
out("different points, the game says which one to load when the session starts.")
PY
}

# This Mac's IPv4 addresses, Tailscale's 100.64.0.0/10 range first, then the same network.
show_addresses() {
  local ip kind lines=""
  for ip in $(ifconfig 2>/dev/null | awk '/inet /{print $2}'); do
    case "$ip" in
      127.*|169.254.*) continue ;;
      100.6[4-9].*|100.[7-9][0-9].*|100.1[01][0-9].*|100.12[0-7].*) kind="1Tailscale" ;;
      10.*|192.168.*|172.1[6-9].*|172.2[0-9].*|172.3[01].*) kind="2Same network" ;;
      *) kind="3Other" ;;
    esac
    lines="$lines$kind|$ip
"
  done
  [ -n "$lines" ] || { say "This Mac has no network address right now."; return 0; }
  say "Give your partner the address that fits how you connect:"
  printf '%s' "$lines" | sort | while IFS='|' read -r kind ip; do
    [ -n "$ip" ] && printf '  %-13s %s\n' "${kind#?}" "$ip"
  done
  say ""
  say "Tailscale: both computers signed in to one tailnet; the 100.x.y.z address works from anywhere."
  say "Same network: only when both computers are in the same house."
  say "Anything else needs port 7777 forwarded for TCP and UDP on your router (starsector-coop/docs/player/CONNECT.md)."
  say "The first time this Mac hosts, macOS asks whether java may accept incoming connections. Allow it."
}

# Python that pack and release share: which folder in a mods folder holds which mod, and which of a
# mod folder's files go into a zip (never .git, Finder litter or AppleDouble files).
MODS_PY='
def mod_id(folder):
    try: s = open(os.path.join(folder, "mod_info.json"), encoding="utf-8", errors="replace").read()
    except OSError: return None
    s = re.sub(r"\"dependencies\"\s*:\s*\[.*?\]", "", s, flags=re.S)   # a dependency id is not the mod id
    m = re.search(r"\"id\"\s*:\s*\"([^\"]+)\"", s)
    return m.group(1) if m else None

def mod_folders(mods):
    folders = {}
    for d in sorted(os.listdir(mods)):
        if os.path.isdir(os.path.join(mods, d)):
            i = mod_id(os.path.join(mods, d))
            if i and i.lower() not in folders:
                folders[i.lower()] = d
    return folders

def same_id_folders(mods, ids):
    """Stops when two folders in mods hold one of these mod ids: the zip would carry whichever sorts first."""
    seen = {}
    for d in sorted(os.listdir(mods)):
        if os.path.isdir(os.path.join(mods, d)):
            i = mod_id(os.path.join(mods, d))
            if i and i.lower() in [x.lower() for x in ids]:
                seen.setdefault(i.lower(), []).append(d)
    for i, ds in sorted(seen.items()):
        if len(ds) > 1:
            sys.exit("STOP: " + " and ".join(ds) + " in " + mods + " both hold the mod with id " + i
                     + ". Keep one (coop-mac.sh install moves the other aside), then try again")

def mod_files(mods, folder):
    for base, dirs, files in os.walk(os.path.join(mods, folder)):
        dirs[:] = sorted(d for d in dirs if d not in (".git", "__MACOSX"))
        for f in sorted(files):
            if f in (".DS_Store", "Thumbs.db") or f.startswith("._"):
                continue
            full = os.path.join(base, f)
            yield full, "mods/" + os.path.relpath(full, mods).replace(os.sep, "/")

def coop_build(coop_dir):
    try:
        with zipfile.ZipFile(os.path.join(coop_dir, "jars", "coop.jar")) as jar:
            m = re.search(r"^Coop-Git-Commit:\s*(\S+)", jar.read("META-INF/MANIFEST.MF").decode("utf-8", "replace"), re.M)
            if m: return m.group(1)
    except Exception:
        pass
    return "unknown"
'

# One zip for a partner's PC: every mod ticked in this copy, exactly as installed here (the connect
# check compares the two mod lists, versions and folder names), plus archon-coop/windows/, whose
# coop-win.bat installs them on Windows. pack.json records the ticked list, the co-op build and this
# copy's sector seed, which coop-win.bat puts on the PC so a New Game makes the same sector on both.
make_pack() {
  local out_dir="${1:-$HOME/Desktop}" win="$REPO/archon-coop/windows" seed
  seed="$(flag_value newGameSeed || true)"
  [ -f "$win/coop-win.ps1" ] && [ -f "$win/coop-win.bat" ] \
    || die "the Windows scripts are missing from this checkout ($win). Run git pull"
  [ -f "$MODS/enabled_mods.json" ] || die "no $MODS/enabled_mods.json yet. Run: coop-mac.sh install"
  mkdir -p "$out_dir"
  python3 - "$MODS" "$win" "$out_dir" "$seed" "$MODS_PY" <<'PY'
import json, os, re, sys, time, zipfile
mods, win, out_dir, seed = sys.argv[1:5]
exec(sys.argv[5])

folders = mod_folders(mods)
try:
    enabled = json.load(open(os.path.join(mods, "enabled_mods.json"))).get("enabledMods", [])
except Exception:
    sys.exit("STOP: could not read " + os.path.join(mods, "enabled_mods.json") + ". Run: coop-mac.sh enable")
packed = [(str(e), folders[str(e).lower()]) for e in enabled if str(e).lower() in folders]
same_id_folders(mods, [e for e, _ in packed])
for e in enabled:
    if str(e).lower() not in folders:
        print("Not packed:   " + str(e) + " is ticked but no folder in " + mods + " has that id")
if "coop" not in [e.lower() for e, _ in packed]:
    sys.exit("STOP: the co-op mod is not ticked in " + mods + ". Run: coop-mac.sh install")
coop_dir = os.path.join(mods, folders["coop"])
if not os.path.isfile(os.path.join(coop_dir, "jars", "coop-forks.jar")):
    sys.exit("STOP: " + coop_dir + " has no jars/coop-forks.jar. Run: coop-mac.sh install")

build = coop_build(coop_dir)

out = os.path.join(out_dir, "coop-pack-%s-%s.zip" % (build, time.strftime("%Y%m%d-%H%M")))
count = 0
with zipfile.ZipFile(out + ".part", "w", zipfile.ZIP_DEFLATED) as z:
    for mid, folder in packed:
        for full, arc in mod_files(mods, folder):
            z.write(full, arc)
            count += 1
    # cmd.exe and Windows PowerShell want Windows line endings in the scripts.
    for f in ("coop-win.bat", "coop-win.ps1", "README.txt"):
        data = open(os.path.join(win, f), "rb").read().replace(b"\r\n", b"\n").replace(b"\n", b"\r\n")
        z.writestr(f, data)
    info = {"made": time.strftime("%Y-%m-%d %H:%M %z"), "madeOn": "Mac", "coopBuild": build,
            "seed": seed or None, "enabledMods": [e for e, _ in packed], "folders": {e: f for e, f in packed}}
    z.writestr("pack.json", json.dumps(info, indent=2) + "\n")
os.replace(out + ".part", out)
print("Packed:       " + ", ".join("%s (%s)" % (f, e) for e, f in packed) + " - %d files" % count)
print("Co-op build:  " + build)
print("Seed:         " + (seed + " (the PC takes it for a New Game)" if seed else
      "none on this copy, which has no role. Run role APP host first, or give the PC a seed with coop-win.bat seed"))
print("Zip:          %s (%.1f MB)" % (out, os.path.getsize(out) / 1e6))
PY
  say "Send that zip to your partner. On Windows they unzip it (Extract All) and double-click coop-win.bat."
  say "Make a new pack after every install here, so the two games stay the same."
}

# The prebuilt release zip for players without git, Java or Terminal (issue #148). It holds the
# co-op mod and Cooperative Combat exactly as installed in this copy (the same file walk as pack),
# the double-click installer and uninstaller from archon-coop/mac/release/, this script (the
# installer sources it for resolve_app and friends), and the player guides. LazyLib and LunaLib are
# not in it: the installer fetches them from their own GitHub homes. Nothing from the game goes in:
# a file whose name or contents match a file in the game's jar folder stops the build.
make_release() {
  local out_dir="${1:-$HOME/Desktop}" rel="$REPO/archon-coop/mac/release"
  local f
  for f in "Install Starsector Coop.command" "Uninstall Starsector Coop.command" coop-install.js \
           libraries.json README.md PLAYING.md FIRST-SESSION.md; do
    [ -f "$rel/$f" ] || die "$rel/$f is missing from this checkout. Run git pull"
  done
  mkdir -p "$out_dir"
  python3 - "$MODS" "$CORE" "$rel" "$REPO/archon-coop/mac/coop-mac.sh" "$out_dir" "$MODS_PY" <<'PY'
import hashlib, json, os, re, sys, time, zipfile
mods, core, rel, coop_mac, out_dir = sys.argv[1:6]
exec(sys.argv[6])

WANT = ["coop", "CoOpCombat"]
folders = mod_folders(mods)
same_id_folders(mods, WANT)
for want in WANT:
    if want.lower() not in folders:
        sys.exit("STOP: no mod with id " + want + " in " + mods + ". Run: coop-mac.sh install")
coop_dir = os.path.join(mods, folders["coop"])
for jar in ("coop.jar", "coop-forks.jar"):
    if not os.path.isfile(os.path.join(coop_dir, "jars", jar)):
        sys.exit("STOP: " + coop_dir + " has no jars/" + jar + ". Run: coop-mac.sh install")
if not os.path.isfile(os.path.join(mods, folders["coopcombat"], "jars", "StarSectorCoOpCombat.jar")):
    sys.exit("STOP: Cooperative Combat in " + mods + " has no jars/StarSectorCoOpCombat.jar. Run: coop-mac.sh install")

def sha(path):
    h = hashlib.sha256()
    with open(path, "rb") as fh:
        for block in iter(lambda: fh.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()

# Every file in the game's own jar folder, by name and by content. The mods are built against these
# jars and must never carry one; the guard is by content too, so a renamed copy is caught as well.
game_names, game_hashes = set(), {}
for name in os.listdir(core):
    full = os.path.join(core, name)
    if os.path.isfile(full):
        game_names.add(name.lower())
        game_hashes[sha(full)] = name

def guard(full, arc):
    base = os.path.basename(full).lower()
    if base in game_names and base.endswith((".jar", ".dylib", ".so", ".dll", ".jnilib")):
        sys.exit("STOP: " + full + " has the name of the game file " + base + "; the release never carries game files")
    if "starsector-core/" in arc.lower() or "/saves/" in arc.lower():
        sys.exit("STOP: " + arc + " looks like game data or a save; the release never carries those")
    h = sha(full)
    if h in game_hashes:
        sys.exit("STOP: " + full + " is a copy of the game file " + game_hashes[h] + "; the release never carries game files")

info_text = open(os.path.join(coop_dir, "mod_info.json"), encoding="utf-8", errors="replace").read()
game_version = (re.search(r'"gameVersion"\s*:\s*"([^"]+)"', info_text) or [None, ""])[1]
coop_version = (re.search(r'"version"\s*:\s*"([^"]+)"', info_text) or [None, ""])[1]
build = coop_build(coop_dir)
top = "Starsector Coop"
out = os.path.join(out_dir, "starsector-coop-mac-%s-%s.zip" % (build, time.strftime("%Y%m%d-%H%M")))

def add(z, full, arc, mode=0o644):
    zi = zipfile.ZipInfo(top + "/" + arc, time.localtime(os.path.getmtime(full))[:6])
    zi.compress_type = zipfile.ZIP_DEFLATED
    zi.external_attr = (0o100000 | mode) << 16
    with open(full, "rb") as fh:
        z.writestr(zi, fh.read())

count = 0
with zipfile.ZipFile(out + ".part", "w", zipfile.ZIP_DEFLATED) as z:
    for name in ("Install Starsector Coop.command", "Uninstall Starsector Coop.command"):
        add(z, os.path.join(rel, name), name, 0o755)
    for name in ("README.md", "PLAYING.md", "FIRST-SESSION.md"):
        add(z, os.path.join(rel, name), name)
    add(z, os.path.join(rel, "coop-install.js"), "payload/lib/coop-install.js")
    add(z, coop_mac, "payload/lib/coop-mac.sh", 0o755)
    add(z, os.path.join(rel, "libraries.json"), "payload/libraries.json")
    packed = []
    for want in WANT:
        folder = folders[want.lower()]
        packed.append({"id": want, "folder": folder})
        for full, arc in mod_files(mods, folder):
            guard(full, arc)
            add(z, full, "payload/" + arc, 0o755 if os.access(full, os.X_OK) else 0o644)
            count += 1
    release = {"made": time.strftime("%Y-%m-%d %H:%M %z"), "coopBuild": build, "coopVersion": coop_version,
               "gameVersion": game_version, "mods": packed}
    zi = zipfile.ZipInfo(top + "/payload/release.json", time.localtime()[:6])
    zi.external_attr = (0o100644) << 16
    z.writestr(zi, json.dumps(release, indent=2) + "\n")
os.replace(out + ".part", out)
print("Release:      " + ", ".join("%s (%s)" % (p["folder"], p["id"]) for p in packed) + " - %d files" % count)
print("Co-op build:  " + build + " for Starsector " + (game_version or "?"))
print("Checked:      no file matches the %d files in %s" % (len(game_hashes), core))
print("Zip:          %s (%.1f MB)" % (out, os.path.getsize(out) / 1e6))
PY
  say "Attach that zip to a GitHub release. Players unzip it and double-click Install Starsector Coop.command;"
  say "README.md in the zip walks them through it. The zip is unsigned (see the README's Gatekeeper section)."
}

# The newest test run's report folder (coop-mac.sh drive writes ./coopbot-reports/drive-<time>), or nothing.
newest_run_report() {
  local d newest
  for d in "$PWD/coopbot-reports" "$REPO/coopbot-reports"; do
    [ -d "$d" ] || continue
    newest="$(ls -td "$d"/drive-*/ "$d"/full-*/ 2>/dev/null | head -1 || true)"
    if [ -n "$newest" ]; then printf '%s\n' "${newest%/}"; return 0; fi
  done
  return 0
}

# Copies a run report folder ($1) into a new folder ($2), all but its logs: those are collected anyway.
copy_run_report() {
  local item
  mkdir -p "$2" || return 1
  for item in "$1"/*; do
    [ -e "$item" ] || continue
    [ "$(basename "$item")" = logs ] && continue
    cp -R "$item" "$2/" || return 1
  done
}

# Both copies' logs and recordings, and the newest run report, in one zip on the Desktop, ready to
# drag into a chat.
collect_logs() {
  local host="${1:-$HOST_APP}" guest="${2:-$GUEST_APP}" base="$HOME/Desktop/coop-logs" dir zip run
  [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
  sh "$BOT" collect --host "$host" --guest "$guest" --out "$base" \
    || die "found no log or recording to collect. Play a session in both copies first"
  dir="$(ls -td "$base"/collected-* 2>/dev/null | head -1 || true)"
  [ -n "$dir" ] || die "the test bot wrote nothing under $base"
  # The newest run's report and its in-game screenshots go into the same zip. The first Mac run's logs
  # zip had no picture in it: they were in the runner's own zip, which was not the one sent.
  run="$(newest_run_report)"
  if [ -n "$run" ] && copy_run_report "$run" "$dir/$(basename "$run")" 2>/dev/null; then
    say "Run report:   $(basename "$run") added (report.md, screenshots, motion bursts)"
  elif [ -n "$run" ]; then
    say "Run report:   could not copy $run; send $run.zip as well"
  else
    say "Run report:   none under ./coopbot-reports (run coop-mac.sh logs from the folder you ran drive in)"
  fi
  zip="$base/$(basename "$dir").zip"
  (cd "$(dirname "$dir")" && zip -qr "$zip" "$(basename "$dir")") || die "could not zip $dir"
  open -R "$zip" >/dev/null 2>&1 || true
  say "Zipped:       $zip"
  say "Drag that file into the chat, along with a few lines on what you did and what looked wrong."
}

usage() {
  sed -n '2,/^set -euo pipefail/p' "$0" | sed -e '/^set -euo pipefail/d' -e 's/^# \{0,1\}//'
}

# The release installer (archon-coop/mac/release/) sources this file for resolve_app, launch_head_ok,
# flag_value, plays_as and show_addresses, and runs no command.
[ "${COOP_MAC_SOURCED:-}" = 1 ] && return 0

cmd="${1:-check}"; shift || true
case "$cmd" in
  check)   resolve_app "${1:-}"; show ;;
  install) resolve_app "${1:-}"; do_install
           say "Done. The mod list should show Starsector Coop V1, Cooperative Combat, LunaLib and LazyLib ticked."
           if [ -d "$GUEST_APP" ]; then say "Next: coop-mac.sh launch both"
           else say "For two windows on this Mac: coop-mac.sh setup"; fi ;;
  setup)   resolve_app "${1:-}"; host="$APP"
           do_install
           seed="$(new_seed)"   # a new pair of copies starts a new campaign
           set_role host 127.0.0.1 "$seed"
           if [ -d "$GUEST_APP" ]; then
             resolve_app "$GUEST_APP"; set_role guest 127.0.0.1 "$seed"
           else
             make_guest_copy "$GUEST_APP"
           fi
           resolve_app "$host"
           say "Done. Host: $host ($(plays_as)). Guest: $GUEST_APP."
           say "Next: coop-mac.sh launch both"
           say_how_to_connect ;;
  guest-copy)
           resolve_app "${1:-}"; make_guest_copy "${2:-$GUEST_APP}" ;;
  enable)  resolve_app "${1:-}"; check_libs
           [ -z "$MISSING_LIBS" ] || die "missing:$MISSING_LIBS. Unzip each into $MODS first"
           enable_mods ;;
  test)    resolve_app "${1:-}"; find_jdk17
           (cd "$COOP_SRC" && sh ./gradlew test -PstarsectorCore="$CORE") ;;
  launch)  case "${1:-}" in
             host)  resolve_app "$HOST_APP"; launch_one ;;
             guest) need_guest_copy; resolve_app "$GUEST_APP"; launch_one ;;
             both)  need_guest_copy
                    resolve_app "$HOST_APP"; launch_one
                    resolve_app "$GUEST_APP"; launch_one
                    say_how_to_connect ;;
             *)     resolve_app "${1:-}"; launch_one ;;
           esac ;;
  role)    resolve_app "${1:-}"; set_role "${2:-}" "${3:-}"; show ;;
  seed)    seed_cmd "${1:-}" ;;
  selftest) resolve_app "${1:-}"; set_selftest "${2:-}"; show ;;
  viewcheck) viewcheck_cmd "${1:-}" "${2:-}" ;;
  record)  record_cmd "${1:-}" "${2:-}" ;;
  stream)  resolve_app "${1:-}"; shift || true; set_stream "${1:-}" "${@:2}"; show ;;
  bridge)  bridge_cmd "${1:-}" "${2:-}" "${3:-}" ;;
  testoff) testoff_cmd "${1:-}" ;;
  drive)   [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
           sh "$BOT" drive --host "$HOST_APP" --guest "$GUEST_APP" "$@" ;;
  fulltest) [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
           sh "$BOT" full --host "$HOST_APP" --guest "$GUEST_APP" "$@" ;;
  testsave) testsave_cmd "${1:-}" "${2:-}" ;;
  burst)   [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
           sh "$BOT" burst --host "$HOST_APP" --guest "$GUEST_APP" "$@" ;;
  doctor)  [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
           sh "$BOT" doctor --host "$HOST_APP" --guest "$GUEST_APP" "$@" ;;
  logs)    collect_logs "${1:-}" "${2:-}" ;;
  pack)    resolve_app "${1:-}"; make_pack "${2:-}" ;;
  release) resolve_app "${1:-}"; make_release "${2:-}" ;;
  password) resolve_app "${1:-}"; set_password "${2:-}" "${3:-}" ;;
  address) show_addresses ;;
  saves)   resolve_app "${1:-}"; show_saves ;;
  help|-h|--help) usage ;;
  *) die "unknown command '$cmd'. Run: coop-mac.sh help" ;;
esac
