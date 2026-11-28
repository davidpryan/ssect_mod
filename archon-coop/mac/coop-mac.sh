#!/bin/bash
# Build and install the Archon co-op stack on a Mac, and set up a second copy of the game for a
# two-window test on one machine. Run it from anywhere inside the ssect_mod checkout.
#
#   coop-mac.sh check   [APP]          show what the script finds in the app, change nothing
#   coop-mac.sh install [APP]          build both mods, install them, patch the classpath, enable mods
#   coop-mac.sh selftest APP record|script|off   the test bot's recorder flag (see archon-coop/test-bot)
#   coop-mac.sh stream  APP low|medium|high|off|default [thread] [pbo]   battle stream quality on this
#                                      copy (it only matters on the machine that fights the battle)
#   coop-mac.sh enable  [APP]          tick the mods (and their libraries) without rebuilding
#   coop-mac.sh test    [APP]          run the starsector-coop unit tests against this game's jars
#   coop-mac.sh guest-copy [APP] [COPY]  copy the app for a second window (default ~/Applications/Starsector-Guest.app)
#   coop-mac.sh launch  host|guest|APP   open that copy and bring its window to the front
#   coop-mac.sh role    APP host|guest|off [HOST]   host on 7777, join HOST:7777 (default 127.0.0.1), or neither;
#                                      both roles get one fixed seed
#
# APP defaults to /Applications/Starsector.app.
set -euo pipefail

REPO="$(cd "$(dirname "$0")/../.." && pwd)"
COOP_SRC="$REPO/starsector-coop"
CC_SRC="$REPO/cooperative-combat/CoOpCombat"
FORKS_MARK="coop-forks.jar"
SEED="MN-1234567890123456789"   # the same sector seed on both copies, so a New Game matches

say()  { printf '%s\n' "$*"; }
die()  { printf 'STOP: %s\n' "$*" >&2; exit 1; }

resolve_app() {
  local app="${1:-/Applications/Starsector.app}"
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
    say "Coop flags:   $(grep -o -- '-Dcoop\.[A-Za-z.]*=[^ ]*' "$LAUNCH" | tr '\n' ' ' || true)"
  fi
  local m; for m in xstream-1.4.10.jar log4j-1.2.9.jar json.jar lwjgl.jar lwjgl_util.jar; do
    [ -f "$CORE/$m" ] || say "Missing:      $CORE/$m (the build needs it)"
  done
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

set_role() {
  local role="$1" address="${2:-127.0.0.1}"
  case "$address" in *[!A-Za-z0-9.:-]*|"") die "'$address' is not an address" ;; esac
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game"
  [ -f "$LAUNCH.coop-backup" ] || cp "$LAUNCH" "$LAUNCH.coop-backup"
  local flags=""
  case "$role" in
    host)  flags="-Dcoop.hostPort=7777 -Dcoop.newGameSeed=$SEED" ;;
    guest) flags="-Dcoop.connectHost=$address -Dcoop.connectPort=7777 -Dcoop.newGameSeed=$SEED" ;;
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

enable_mods() {
  python3 - "$MODS/enabled_mods.json" <<'PY'
import json, os, sys
path = sys.argv[1]
data = {"enabledMods": []}
if os.path.exists(path):
    try: data = json.load(open(path))
    except Exception: pass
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

cmd="${1:-check}"; shift || true
case "$cmd" in
  check)   resolve_app "${1:-}"; show ;;
  install) resolve_app "${1:-}"; show
           [ -z "$MISSING_LIBS" ] || die "missing:$MISSING_LIBS. Unzip each into $MODS, then run install again"
           find_jdk17; build_coop; build_cc; patch_classpath; enable_mods
           say "Done. Start the game; the mod list should show Starsector Coop V1, Cooperative Combat, LunaLib and LazyLib ticked." ;;
  guest-copy)
           resolve_app "${1:-}"; src="$APP"; dst="${2:-$HOME/Applications/Starsector-Guest.app}"
           case "$dst" in *" "*) die "pick a copy path without spaces" ;; esac
           [ -e "$dst" ] && die "$dst already exists; delete it first or pick another name"
           mkdir -p "$(dirname "$dst")"; cp -R "$src" "$dst"
           xattr -dr com.apple.quarantine "$dst" 2>/dev/null || true
           # Start the copy with an empty log, so its starsector.log holds only the guest's own runs.
           find "$dst" -name starsector.log -type f -exec sh -c ': > "$1"' _ {} \;
           resolve_app "$dst"; patch_classpath; show
           say "Copied to $dst. Its mods and saves are separate only if they live inside the app; check 'Mods folder' above." ;;
  enable)  resolve_app "${1:-}"; check_libs
           [ -z "$MISSING_LIBS" ] || die "missing:$MISSING_LIBS. Unzip each into $MODS first"
           enable_mods ;;
  test)    resolve_app "${1:-}"; find_jdk17
           (cd "$COOP_SRC" && sh ./gradlew test -PstarsectorCore="$CORE") ;;
  launch)  # A window opened from Terminal can come up without focus, so clicks do nothing until the
           # game is brought to the front. Open a new instance, wait for its window, then activate it.
           case "${1:-}" in
             host)  resolve_app "/Applications/Starsector.app" ;;
             guest) resolve_app "$HOME/Applications/Starsector-Guest.app" ;;
             *)     resolve_app "${1:-}" ;;
           esac
           open -n "$APP"
           say "Started $APP. Waiting for its window..."
           sleep "${COOP_LAUNCH_WAIT:-8}"
           if osascript -e "tell application \"$APP\" to activate" >/dev/null 2>&1; then
             say "Brought it to the front. If clicks still do nothing, click its icon in the Dock once."
           else
             say "Could not bring it to the front. Click its icon in the Dock (or Cmd+Tab to it) once before clicking in the game."
           fi ;;
  role)    resolve_app "${1:-}"; set_role "${2:-}" "${3:-}"; show ;;
  selftest) resolve_app "${1:-}"; set_selftest "${2:-}"; show ;;
  stream)  resolve_app "${1:-}"; shift || true; set_stream "${1:-}" "${@:2}"; show ;;
  *) die "unknown command '$cmd' (check, install, enable, test, guest-copy, role, selftest, stream, launch)" ;;
esac
