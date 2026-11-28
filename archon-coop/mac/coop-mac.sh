#!/bin/bash
# Build and install the Archon co-op stack on a Mac, and set up a second copy of the game for a
# two-window test on one machine. Run it from anywhere inside the ssect_mod checkout.
#
# Two windows on one Mac, the short way:
#   coop-mac.sh setup                  first time: build, install, make the guest copy, set both roles
#   coop-mac.sh launch both            open the host, then the guest, each brought to the front
#   coop-mac.sh seed new               before a new campaign: one fresh sector seed for both copies
#   coop-mac.sh install                after a git pull: rebuild; the guest copy is refreshed too
#   coop-mac.sh logs                   zip both logs and recordings onto the Desktop, to send back
#
# The semi-automated test (the runner drives both games through the mod's in-game test bridge):
#   coop-mac.sh bridge both on         give both copies the test bridge (loopback only, random token)
#   coop-mac.sh launch both            start both games, then load the campaign in each
#   coop-mac.sh drive                  run the test; it says when it needs you and in which window
#   coop-mac.sh bridge both off        take the bridge off again when you are done testing
#
# Every command:
#   coop-mac.sh check   [APP]          show what the script finds in the app, change nothing
#   coop-mac.sh install [APP]          build both mods, install them, patch the classpath, enable mods,
#                                      and bring an existing guest copy's mods up to date
#   coop-mac.sh setup   [APP]          install, then make the guest copy if there is none, then set the
#                                      host and guest roles
#   coop-mac.sh selftest APP record|script|off   the test bot's recorder flag (see archon-coop/test-bot)
#   coop-mac.sh bridge  host|guest|both|APP on|off [PORT]   the mod's in-game test bridge on this copy's
#                                      launch line: 127.0.0.1 only, a fresh random token, the test verbs
#                                      only (host 7801, guest 7802). Off removes all three flags
#   coop-mac.sh drive   [OPTIONS]      run the semi-automated test (coopbot drive; --help lists options)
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
#   coop-mac.sh logs    [HOST_APP] [GUEST_APP]   collect both logs and recordings into one zip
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

# The folder holding the mod with this id (from its mod_info.json), or nothing.
mod_dir() {
  python3 - "$MODS" "$1" <<'PY'
import os, re, sys
mods, want = sys.argv[1], sys.argv[2].lower()
for d in sorted(os.listdir(mods)):
    p = os.path.join(mods, d, "mod_info.json")
    try: s = open(p, encoding="utf-8", errors="replace").read()
    except OSError: continue
    m = re.search(r'"id"\s*:\s*"([^"]+)"', s)
    if m and m.group(1).lower() == want:
        print(os.path.join(mods, d)); break
PY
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
  say "Launch file:  ${LAUNCH:-NOT FOUND}"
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
    if flag_value debug.bridge >/dev/null; then
      say "Test bridge:  on, 127.0.0.1:$(flag_value debug.bridge) ($(flag_value debug.bridge.token >/dev/null && echo 'token set' || echo 'NO token'), verbs=$(flag_value debug.bridge.verbs || echo all))"
    else
      say "Test bridge:  off"
    fi
  fi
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

# Sets the in-game test bridge's three flags on this copy's launch line (on) or removes them (off).
# Same edit as set_selftest. A fresh random token every time, so only the runner, which reads it back
# from this same line, can use the bridge; verbs=test keeps it to the runner's verbs.
set_bridge() {
  local mode="$1" port="${2:-7801}" flags="" token=""
  case "$mode" in on|off) ;; *) die "bridge must be on or off" ;; esac
  case "$port" in ""|*[!0-9]*) die "'$port' is not a port number" ;; esac
  [ "$port" -ge 1024 ] && [ "$port" -le 65535 ] || die "pick a port between 1024 and 65535"
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  if [ "$mode" = on ]; then
    token="$(python3 -c 'import secrets; print(secrets.token_hex(16))')"
    flags="-Dcoop.debug.bridge=$port -Dcoop.debug.bridge.token=$token -Dcoop.debug.bridge.verbs=test"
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
  if [ "$mode" = on ]; then say "Test bridge:  on, 127.0.0.1:$port (fresh token, test verbs only)"
  else say "Test bridge:  off"; fi
}

bridge_cmd() {
  local which="${1:-}" mode="${2:-}" port="${3:-}"
  case "$which" in
    host)  resolve_app "$HOST_APP"; set_bridge "$mode" "${port:-7801}" ;;
    guest) need_guest_copy; resolve_app "$GUEST_APP"; set_bridge "$mode" "${port:-7802}" ;;
    both)  need_guest_copy
           resolve_app "$HOST_APP"; set_bridge "$mode" 7801
           resolve_app "$GUEST_APP"; set_bridge "$mode" 7802 ;;
    "")    die "say which copy: coop-mac.sh bridge host|guest|both|APP on|off" ;;
    *)     resolve_app "$which"; set_bridge "$mode" "${port:-7801}" ;;
  esac
  [ "$mode" = off ] || say "Restart the game(s) for it to take effect. Then: coop-mac.sh drive"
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
  "$JAVA_HOME/bin/javac" -nowarn --release 17 -encoding UTF-8 -cp "$cp" -d "$out" \
    $(find "$CC_SRC/src" -name '*.java') || die "Cooperative Combat did not compile; send the errors above"
  local dest="$MODS/CoOpCombat"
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

# Both copies' logs and recordings, in one zip on the Desktop, ready to drag into a chat.
collect_logs() {
  local host="${1:-$HOST_APP}" guest="${2:-$GUEST_APP}" base="$HOME/Desktop/coop-logs" dir zip
  [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
  sh "$BOT" collect --host "$host" --guest "$guest" --out "$base" \
    || die "found no log or recording to collect. Play a session in both copies first"
  dir="$(ls -td "$base"/collected-* 2>/dev/null | head -1 || true)"
  [ -n "$dir" ] || die "the test bot wrote nothing under $base"
  zip="$base/$(basename "$dir").zip"
  (cd "$(dirname "$dir")" && zip -qr "$zip" "$(basename "$dir")") || die "could not zip $dir"
  open -R "$zip" >/dev/null 2>&1 || true
  say "Zipped:       $zip"
  say "Drag that file into the chat, along with a few lines on what you did and what looked wrong."
}

usage() {
  sed -n '2,/^set -euo pipefail/p' "$0" | sed -e '/^set -euo pipefail/d' -e 's/^# \{0,1\}//'
}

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
  stream)  resolve_app "${1:-}"; shift || true; set_stream "${1:-}" "${@:2}"; show ;;
  bridge)  bridge_cmd "${1:-}" "${2:-}" "${3:-}" ;;
  drive)   [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
           sh "$BOT" drive --host "$HOST_APP" --guest "$GUEST_APP" "$@" ;;
  doctor)  [ -f "$BOT" ] || die "the test bot is missing from this checkout ($BOT). Run git pull"
           sh "$BOT" doctor --host "$HOST_APP" --guest "$GUEST_APP" "$@" ;;
  logs)    collect_logs "${1:-}" "${2:-}" ;;
  help|-h|--help) usage ;;
  *) die "unknown command '$cmd'. Run: coop-mac.sh help" ;;
esac
