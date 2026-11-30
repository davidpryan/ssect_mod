#!/bin/bash
# Installs the Starsector co-op mod from the release zip (issue #148). Double-click it in Finder.
#
# What it does, in order (every file it adds, changes or moves goes into install-log.txt next to it,
# and "Uninstall Starsector Coop.command" undoes exactly that list):
#   1. finds Starsector (/Applications/Starsector.app, or asks where it is);
#   2. checks the game's version is the one this build is for (payload/release.json);
#   3. copies the co-op mod and Cooperative Combat into the game's mods folder; a mod already there
#      with the same id is moved aside into <game>/coop-install-backup, not deleted;
#   4. downloads LazyLib and LunaLib from their own GitHub pages when they are not installed yet,
#      and checks the download is the version their authors published;
#   5. puts coop-forks.jar first on the game's classpath (the launch file is backed up first);
#   6. ticks the four mods in mods/enabled_mods.json and leaves every other ticked mod as it was;
#   7. asks once: host or join? and writes the answer into saves/common/coop_options.json.data,
#      the settings file the mod reads (the in-game Coop Options page edits the same file).
# Saves are never touched. Nothing here needs git, Java, Xcode or python3: the file edits run in
# JavaScript through osascript (payload/lib/coop-install.js), and the game lookup is coop-mac.sh's.
#
# Testing without a Mac (archon-coop/test-bot/tests/test_mac_release.py): COOP_NONINTERACTIVE=1 takes
# the answers from COOP_APP, COOP_ROLE (host|guest|later), COOP_HOST_ADDRESS and COOP_SEED, and
# COOP_JS_RUNNER=node runs the same JavaScript without osascript.
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
PAYLOAD="$HERE/payload"
LIB="$PAYLOAD/lib"
LOG_FILE="$HERE/install-log.txt"
JS_RUNNER="${COOP_JS_RUNNER:-osascript -l JavaScript}"
NONINTERACTIVE="${COOP_NONINTERACTIVE:-}"
PORT=7777

if [ ! -f "$LIB/coop-mac.sh" ] || [ ! -f "$LIB/coop-install.js" ] || [ ! -f "$PAYLOAD/release.json" ]; then
  printf 'STOP: the payload folder next to this installer is missing or incomplete.\n'
  printf 'Unzip the whole release zip again and double-click the installer inside the unzipped folder.\n'
  exit 1
fi

# resolve_app (finds the game's jars, mods folder and launch file), launch_head_ok, show_addresses
# and say come from coop-mac.sh, so the installer finds the game exactly the way the script does.
# shellcheck disable=SC2034
COOP_MAC_SOURCED=1
# shellcheck source=../coop-mac.sh
. "$LIB/coop-mac.sh"

# ---------------------------------------------------------------- dialogs

# dialog TEXT DEFAULT BUTTON...: shows a dialog, prints the button pressed. Cancel ends the install.
dialog() {
  if [ -n "$NONINTERACTIVE" ]; then printf '%s' "$2"; return 0; fi
  osascript - "$@" <<'AS' 2>/dev/null || { say "Cancelled. Nothing more was changed."; exit 1; }
on run argv
  set msg to item 1 of argv
  set dflt to item 2 of argv
  set btns to items 3 thru -1 of argv
  set r to display dialog msg buttons btns default button dflt with title "Starsector Coop"
  return button returned of r
end run
AS
}

# ask_text TEXT DEFAULT: a dialog with a text field, prints what was typed.
ask_text() {
  if [ -n "$NONINTERACTIVE" ]; then printf '%s' "$2"; return 0; fi
  osascript - "$@" <<'AS' 2>/dev/null || { say "Cancelled. Nothing more was changed."; exit 1; }
on run argv
  set r to display dialog (item 1 of argv) default answer (item 2 of argv) buttons {"Cancel", "OK"} default button "OK" with title "Starsector Coop"
  return text returned of r
end run
AS
}

# pick KIND: a Finder chooser for the game (app or folder); prints its POSIX path.
pick() {
  osascript - "$1" <<'AS' 2>/dev/null || { say "Cancelled. Nothing was changed."; exit 1; }
on run argv
  if item 1 of argv is "app" then
    return POSIX path of (choose file with prompt "Pick Starsector.app" of type {"com.apple.application-bundle"} default location (path to applications folder))
  else
    return POSIX path of (choose folder with prompt "Pick the Starsector game folder (the one with the mods folder in it)")
  end if
end run
AS
}

die() {
  printf '\nSTOP: %s\n' "$*" >&2
  if [ -z "$NONINTERACTIVE" ]; then
    osascript - "$*" <<'AS' >/dev/null 2>&1 || true
on run argv
  display dialog ("The install stopped:" & return & return & item 1 of argv & return & return & "Anything already changed is listed in install-log.txt; Uninstall Starsector Coop.command undoes it.") buttons {"OK"} default button "OK" with title "Starsector Coop" with icon caution
end run
AS
  fi
  exit 1
}

# jsv VAR COMMAND ARGS...: runs one command of coop-install.js and puts its output in VAR. A
# "STOP: ..." from it stops the install. Never called inside $(...), so die really ends the install.
jsv() {
  local __var="$1" __out
  shift
  # shellcheck disable=SC2086
  if ! __out="$($JS_RUNNER "$LIB/coop-install.js" "$@" 2>&1)"; then
    die "$(printf '%s' "$__out" | sed -e 's/^.*STOP: //' -e 's/ (-[0-9]*)$//')"
  fi
  printf -v "$__var" '%s' "$__out"
}

# js COMMAND ARGS...: the same, printing the output.
js() {
  local __shown
  jsv __shown "$@"
  [ -z "$__shown" ] || say "$__shown"
}

# ---------------------------------------------------------------- the install log

# Tab-separated, one change per line, in the order made. The uninstaller undoes them last to first:
#   added   PATH            created by the installer: removed
#   moved   PATH  ASIDE     was in the way: moved back
#   backup  PATH  COPY      changed by the installer: COPY is put back
#   kept    PATH            already there (a library): left alone
#   madedir PATH            a folder the installer made: removed if empty
recorded() { [ -f "$LOG_FILE" ] && awk -F'\t' -v p="$1" '$2 == p { found = 1 } END { exit !found }' "$LOG_FILE"; }
record() {
  local line
  line="$(printf '%s\t' "$@")"
  printf '%s\n' "${line%$'\t'}" >> "$LOG_FILE"
  [ -z "${BACKUP_DIR:-}" ] || [ ! -d "$BACKUP_DIR" ] || cp "$LOG_FILE" "$BACKUP_DIR/install-log.txt"
}

# The file the installer saves before its first change to PATH, so the uninstaller can put it back.
backup_once() {
  local path="$1" copy
  recorded "$path" && return 0
  if [ -e "$path" ]; then
    mkdir -p "$BACKUP_DIR/files"
    copy="$BACKUP_DIR/files/$(date +%s)-$RANDOM-$(basename "$path")"
    cp -p "$path" "$copy"
    record backup "$path" "$copy"
  else
    record added "$path"
  fi
}

# Moves something in the way into the backup folder (never deletes it).
move_aside() {
  local path="$1" aside
  mkdir -p "$BACKUP_DIR/moved"
  aside="$BACKUP_DIR/moved/$(date +%s)-$RANDOM-$(basename "$path")"
  mv "$path" "$aside"
  record moved "$path" "$aside"
  say "Moved aside:  $path (to $aside)"
}

# mkdir -p that records the topmost folder it made ("madedir": the uninstaller removes it only if
# it is empty by then, since the game writes its own files into saves/common too).
make_dir() {
  local dir="$1" top=""
  while [ ! -d "$dir" ]; do top="$dir"; dir="$(dirname "$dir")"; done
  [ -n "$top" ] || return 0
  mkdir -p "$1"
  record madedir "$top"
}

unquarantine() { command -v xattr >/dev/null 2>&1 && xattr -dr com.apple.quarantine "$1" 2>/dev/null || true; }

# ---------------------------------------------------------------- steps

find_game() {
  local app="${COOP_APP:-}" choice
  if [ -z "$app" ]; then
    for app in /Applications/Starsector.app "$HOME/Applications/Starsector.app" ""; do
      [ -z "$app" ] || [ ! -d "$app" ] || break
    done
  fi
  if [ -n "$app" ] && [ -z "$NONINTERACTIVE" ] && [ -z "${COOP_APP:-}" ]; then
    choice="$(dialog "Install the co-op mod into this copy of Starsector?

$app" "Use this one" "Pick another" "Use this one")"
    [ "$choice" = "Use this one" ] || app=""
  fi
  if [ -z "$app" ]; then
    [ -z "$NONINTERACTIVE" ] || die "no game found; set COOP_APP"
    choice="$(dialog "Where is Starsector? Pick the app, or the game folder if your copy is a folder." "Pick the app" "Cancel" "Pick a folder" "Pick the app")"
    case "$choice" in
      "Pick the app") app="$(pick app)" ;;
      *) app="$(pick folder)" ;;
    esac
  fi
  app="${app%/}"
  resolve_app "$app"
  GAME_ROOT="$(dirname "$MODS")"
  BACKUP_DIR="$GAME_ROOT/coop-install-backup"
  say "Game:         $APP"
  say "Mods folder:  $MODS"
}

# The installer's own log belongs to the game it was last run on; a log for another game, or a copy
# of this game's log kept in its backup folder, is picked up so a second run adds to the same record.
open_log() {
  if [ -f "$LOG_FILE" ] && ! awk -F'\t' -v g="$APP" '$1 == "game" && $2 == g { f = 1 } END { exit !f }' "$LOG_FILE"; then
    mv "$LOG_FILE" "$HERE/install-log-$(date +%Y%m%d-%H%M%S).txt"
  fi
  if [ ! -f "$LOG_FILE" ] && [ -f "$BACKUP_DIR/install-log.txt" ]; then
    cp "$BACKUP_DIR/install-log.txt" "$LOG_FILE"
  fi
  if [ ! -f "$LOG_FILE" ]; then
    {
      printf '# Starsector Coop install log. Uninstall Starsector Coop.command reads it: do not edit.\n'
      printf 'version\t1\n'
      printf 'game\t%s\n' "$APP"
      printf 'mods\t%s\n' "$MODS"
    } > "$LOG_FILE"
  fi
  printf '# run\t%s\n' "$(date '+%Y-%m-%d %H:%M:%S')" >> "$LOG_FILE"
  if [ ! -d "$BACKUP_DIR" ]; then
    mkdir -p "$BACKUP_DIR"
    record added "$BACKUP_DIR"
  fi
  cp "$LOG_FILE" "$BACKUP_DIR/install-log.txt"
}

game_not_running() {
  command -v pgrep >/dev/null 2>&1 || return 0
  while pgrep -f 'com.fs.starfarer.StarfarerLauncher' >/dev/null 2>&1; do
    [ -z "$NONINTERACTIVE" ] || die "Starsector is running. Quit it first"
    dialog "Starsector is running. Quit it (in the game: Exit), then press Go on." "Go on" "Cancel" "Go on" >/dev/null
  done
}

# The game's version: the newest "Starting Starsector <v>" line of its log (the line coopbot doctor
# reads), else the app's Info.plist, else the version string inside the game's jar.
game_version() {
  local log v=""
  log="$(find "$APP" -name starsector.log -not -path '*/mods/*' 2>/dev/null | head -1 || true)"
  if [ -n "$log" ]; then
    v="$(grep -ao 'Starting Starsector [^ ]*' "$log" 2>/dev/null | tail -1 | awk '{print $3}' || true)"
  fi
  if [ -z "$v" ] && [ -f "$APP/Contents/Info.plist" ] && command -v defaults >/dev/null 2>&1; then
    v="$(defaults read "$APP/Contents/Info" CFBundleShortVersionString 2>/dev/null || true)"
    case "$v" in 0.9*a*) ;; *) v="" ;; esac
  fi
  if [ -z "$v" ] && [ -f "$CORE/starfarer_obf.jar" ] && command -v unzip >/dev/null 2>&1; then
    v="$( (unzip -p "$CORE/starfarer_obf.jar" 2>/dev/null || true) | LC_ALL=C grep -aoE '0\.9[0-9](\.[0-9]+)?a-RC[0-9]+' 2>/dev/null | head -1 || true)"
  fi
  printf '%s' "$v"
}

check_version() {
  local want have same
  jsv want json "$PAYLOAD/release.json" gameVersion
  have="$(game_version)"
  if [ -z "$have" ]; then
    say "Game version: could not be read (start the game once, then run this again to have it checked)"
    [ -n "$NONINTERACTIVE" ] && return 0
    dialog "This installer could not read your Starsector version. This build of the co-op mod is for Starsector $want only.

Open Starsector: its launcher shows the version in the corner. Go on only if it says $want." "Cancel" "Cancel" "It says $want" >/dev/null
    return 0
  fi
  jsv same samegame "$have" "$want"
  if [ "$same" != yes ]; then
    die "this is Starsector $have, and this build of the co-op mod is for Starsector $want only. Update the game (or get the co-op release made for $have), then run the installer again. Nothing was changed"
  fi
  say "Game version: $have (the version this build is for)"
}

install_mods() {
  local i=0 id folder dest other
  while :; do
    jsv id json "$PAYLOAD/release.json" "mods.$i.id"
    [ -n "$id" ] || break
    jsv folder json "$PAYLOAD/release.json" "mods.$i.folder"
    dest="$MODS/$folder"
    [ -d "$PAYLOAD/mods/$folder" ] || die "the release is missing payload/mods/$folder. Unzip the release again"
    jsv other moddir "$MODS" "$id"
    if [ -n "$other" ] && [ "$other" != "$dest" ]; then
      recorded "$other" || move_aside "$other"
    fi
    if [ -e "$dest" ]; then
      if recorded "$dest"; then rm -rf "$dest"; else move_aside "$dest"; fi
    fi
    cp -R "$PAYLOAD/mods/$folder" "$dest"
    unquarantine "$dest"
    recorded "$dest" || record added "$dest"
    say "Installed:    $dest"
    i=$((i + 1))
  done
}

# Fetches one library from the link its author publishes in the library's Version Checker file.
fetch_library() {
  local i="$1" id name vf page have tmp line version url dir info got dest same scope=""
  jsv id json "$PAYLOAD/libraries.json" "libraries.$i.id"
  jsv name json "$PAYLOAD/libraries.json" "libraries.$i.name"
  jsv vf json "$PAYLOAD/libraries.json" "libraries.$i.versionFile"
  jsv page json "$PAYLOAD/libraries.json" "libraries.$i.page"
  jsv have moddir "$MODS" "$id"
  if [ -n "$have" ]; then
    jsv info modinfo "$have"
    say "$(printf '%-14s' "$name:")already installed ($(printf '%s' "$info" | cut -f2)) in $have; left as it is"
    recorded "$have" || record kept "$have"
    return 0
  fi
  [ -z "${COOP_TEST_LIBRARIES:-}" ] || scope=any
  tmp="$(mktemp -d)"
  say "$(printf '%-14s' "$name:")downloading (from $vf)"
  curl -fsSL --retry 2 --max-time 60 -o "$tmp/version" "$vf" \
    || die "could not download $name's version file. Check the internet connection, or download $name from $page, unzip it into $MODS, and run the installer again"
  jsv line versionfile "$tmp/version" $scope
  version="$(printf '%s' "$line" | cut -f1)"; url="$(printf '%s' "$line" | cut -f2)"
  curl -fsSL --retry 2 --max-time 300 -o "$tmp/lib.zip" "$url" \
    || die "could not download $name from $url. Download it from $page, unzip it into $MODS, and run the installer again"
  mkdir "$tmp/unzipped"
  unzip -q "$tmp/lib.zip" -d "$tmp/unzipped" || die "the $name download is not a zip that opens. Download it from $page instead"
  jsv dir findmod "$tmp/unzipped" "$id"
  [ -n "$dir" ] || die "the $name download has no mod with id $id in it. Download it from $page instead"
  jsv info modinfo "$dir"; got="$(printf '%s' "$info" | cut -f2)"
  jsv same sameversion "$got" "$version"
  if [ "$same" != yes ]; then
    say "$(printf '%-14s' "$name:")the download says version $got; its author's version file says $version"
    dialog "The $name download says it is version $got, but $name's version file says $version. That usually means its author is part way through an update.

Install $name $got anyway?" "Install it" "Cancel" "Install it" >/dev/null
  fi
  dest="$MODS/$(basename "$dir")"
  if [ -e "$dest" ]; then move_aside "$dest"; fi
  mv "$dir" "$dest"
  rm -rf "$tmp"
  unquarantine "$dest"
  record added "$dest"
  say "$(printf '%-14s' "$name:")installed $got in $dest"
}

fetch_libraries() {
  local i=0 id nex magic
  while :; do
    jsv id json "$PAYLOAD/libraries.json" "libraries.$i.id"
    [ -n "$id" ] || break
    fetch_library "$i"
    i=$((i + 1))
  done
  jsv nex moddir "$MODS" nexerelin
  jsv magic moddir "$MODS" MagicLib
  if [ -n "$nex" ] && [ -z "$magic" ]; then
    say "MagicLib:     NOT FOUND. Nexerelin needs it: download MagicLib, unzip it into $MODS"
  fi
}

patch_launch() {
  local entry
  [ -n "$LAUNCH" ] || die "could not find the file that starts the game inside $APP"
  case "$LAUNCH" in *.plist) die "this copy of the game keeps its classpath in $LAUNCH, which the installer does not edit. Ask for help with the co-op install" ;; esac
  case "$MODS" in
    "$APP"/*) jsv entry relpath "$MODS/coop/jars/coop-forks.jar" "$CORE" ;;
    *) entry="$MODS/coop/jars/coop-forks.jar" ;;
  esac
  case "$entry" in *" "*) die "the path to coop-forks.jar has a space in it ($entry), which the game's launch line cannot take. Move the game to a folder without spaces" ;; esac
  backup_once "$LAUNCH"
  local was_exec=""
  [ ! -x "$LAUNCH" ] || was_exec=yes
  js classpath "$LAUNCH" "$entry"
  # The edit writes a new file in place of the old one (an atomic write), which gets plain 0644
  # permissions; macOS cannot start an app whose executable script is not executable.
  if [ -n "$was_exec" ] && [ ! -x "$LAUNCH" ]; then
    chmod +x "$LAUNCH" || true
    [ -x "$LAUNCH" ] || die "$LAUNCH is no longer executable, so macOS cannot start the game. Run the uninstaller to put it back"
  fi
  launch_head_ok || die "the first line of $LAUNCH no longer starts with #!. Run the uninstaller to put it back"
}

enable_all() {
  local ids="" i=0 id=""
  backup_once "$MODS/enabled_mods.json"
  while :; do jsv id json "$PAYLOAD/libraries.json" "libraries.$i.id"; [ -n "$id" ] || break; ids="$ids,$id"; i=$((i + 1)); done
  i=0
  while :; do jsv id json "$PAYLOAD/release.json" "mods.$i.id"; [ -n "$id" ] || break; ids="$ids,$id"; i=$((i + 1)); done
  js enable "$MODS/enabled_mods.json" "${ids#,}"
}

# A fresh sector seed: MN- and 63 random bits, the shape CoopNetStartupConfig accepts (coop-mac.sh
# new_seed makes the same with python3, which this Mac may not have).
fresh_seed() {
  local hex
  hex="$(od -An -N8 -tx1 /dev/urandom | tr -d ' \n')"
  printf 'MN-%d' "$(( 0x$hex & 0x7FFFFFFFFFFFFFFF ))"
}

choose_role() {
  local options role address seed=""
  options="$GAME_ROOT/saves/common/coop_options.json.data"
  role="${COOP_ROLE:-}"
  if [ -z "$NONINTERACTIVE" ]; then
    case "$(dialog "Will this computer host the co-op game, or join a partner who hosts?

Host: your partner joins you; you need to give them your address.
Join: you type the host's address next.

To change it later, run this installer again." "Host" "Decide later" "Join" "Host")" in
      Host) role=host ;;
      Join) role=guest ;;
      *) role=later ;;
    esac
  fi
  case "$role" in
    host)
      seed="${COOP_SEED:-$(fresh_seed)}"
      make_dir "$(dirname "$options")"
      backup_once "$options"
      js role "$options" host "" "$seed" "$PORT"
      ROLE_SUMMARY="host on port $PORT, sector seed $seed"
      ;;
    guest)
      address="${COOP_HOST_ADDRESS:-}"
      while :; do
        address="$(ask_text "The host's address (their installer showed it in its last window). A Tailscale address looks like 100.x.y.z." "$address")"
        address="$(printf '%s' "$address" | tr -d ' \t')"
        case "$address" in ""|*[!A-Za-z0-9.:-]*) [ -z "$NONINTERACTIVE" ] || die "'$address' is not an address" ;; *) break ;; esac
      done
      seed="${COOP_SEED:-}"
      if [ -z "$NONINTERACTIVE" ]; then
        seed="$(ask_text "The host's sector seed, if they gave you one (MN- and digits). Leave it empty and your game takes the host's seed the first time you connect." "")"
        seed="$(printf '%s' "$seed" | tr -d ' \t')"
      fi
      local valid=yes
      [ -z "$seed" ] || jsv valid validseed "$seed"
      if [ "$valid" != yes ]; then
        say "Seed:         '$seed' is not a sector seed (MN- and digits); left empty, so it comes from the host"
        seed=""
      fi
      make_dir "$(dirname "$options")"
      backup_once "$options"
      js role "$options" guest "$address" "$seed" "$PORT"
      ROLE_SUMMARY="join $address:$PORT"
      ;;
    *)
      ROLE_SUMMARY="none yet (run this installer again to host or join)"
      ;;
  esac
  record role "$role"
}

finish() {
  local addresses="" msg
  say ""
  say "Done. Role: $ROLE_SUMMARY"
  say "The full list of what changed is in $LOG_FILE"
  case "$ROLE_SUMMARY" in
    host*) addresses="$(show_addresses 2>/dev/null || true)"; say "$addresses" ;;
  esac
  [ -z "$NONINTERACTIVE" ] || return 0
  msg="The co-op mod is installed.

Role: $ROLE_SUMMARY"
  [ -z "$addresses" ] || msg="$msg

$addresses"
  msg="$msg

Start Starsector, press Play, then New Game (or Load Game for a campaign you already share). PLAYING.md next to this installer explains the rest."
  if [ "$(dialog "$msg" "Open Starsector" "Done" "Open Starsector")" = "Open Starsector" ]; then
    open "$APP" || true
  fi
}

say "== Starsector Coop installer"
find_game
game_not_running
check_version
open_log
install_mods
fetch_libraries
patch_launch
enable_all
choose_role
finish
