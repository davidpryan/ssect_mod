#!/bin/bash
# Undoes exactly what "Install Starsector Coop.command" did, from its install-log.txt (issue #148).
# Double-click it in Finder. It reads the log next to it, or, when that is gone, the copy the
# installer keeps in <game>/coop-install-backup/install-log.txt.
#
# Last change first: every file the installer added is removed, every file it changed is put back
# from the copy it saved before changing it (the game's launch file, mods/enabled_mods.json,
# saves/common/coop_options.json.data), and every mod it moved aside is moved back. A library that
# was already installed is left alone. Nothing outside the game folder named in the log is touched,
# and saves are never touched.
#
# Testing without a Mac: COOP_NONINTERACTIVE=1 skips the dialogs (COOP_APP names the game when the
# log next to this file is gone).
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
LOG_FILE="$HERE/install-log.txt"
NONINTERACTIVE="${COOP_NONINTERACTIVE:-}"

say() { printf '%s\n' "$*"; }

dialog() {
  if [ -n "$NONINTERACTIVE" ]; then printf '%s' "$2"; return 0; fi
  osascript - "$@" <<'AS' 2>/dev/null || { say "Cancelled. Nothing was changed."; exit 1; }
on run argv
  set msg to item 1 of argv
  set dflt to item 2 of argv
  set btns to items 3 thru -1 of argv
  set r to display dialog msg buttons btns default button dflt with title "Starsector Coop"
  return button returned of r
end run
AS
}

die() {
  printf '\nSTOP: %s\n' "$*" >&2
  if [ -z "$NONINTERACTIVE" ]; then
    osascript - "$*" <<'AS' >/dev/null 2>&1 || true
on run argv
  display dialog ("The uninstall stopped:" & return & return & item 1 of argv) buttons {"OK"} default button "OK" with title "Starsector Coop" with icon caution
end run
AS
  fi
  exit 1
}

find_log() {
  local app="${COOP_APP:-}" root
  [ -f "$LOG_FILE" ] && return 0
  if [ -z "$app" ]; then
    [ -z "$NONINTERACTIVE" ] || die "no install-log.txt next to the uninstaller; set COOP_APP"
    for app in /Applications/Starsector.app "$HOME/Applications/Starsector.app" ""; do
      [ -z "$app" ] || [ -f "$app/coop-install-backup/install-log.txt" ] || [ -f "$(dirname "$app")/coop-install-backup/install-log.txt" ] || continue
      break
    done
    if [ -z "$app" ]; then
      app="$(osascript -e 'POSIX path of (choose file with prompt "There is no install-log.txt next to the uninstaller. Pick the Starsector app the co-op mod was installed into" of type {"com.apple.application-bundle"} default location (path to applications folder))' 2>/dev/null)" \
        || { say "Cancelled. Nothing was changed."; exit 1; }
    fi
  fi
  app="${app%/}"
  for root in "$app" "$(dirname "$app")"; do
    if [ -f "$root/coop-install-backup/install-log.txt" ]; then
      LOG_FILE="$root/coop-install-backup/install-log.txt"
      return 0
    fi
  done
  die "found no install log for $app. Only an install made by Install Starsector Coop.command can be undone this way"
}

# Only paths inside the game folder the log names, and never that folder itself.
inside_game() {
  case "$1" in
    "$GAME"/?*|"$GAME_ROOT"/?*) case "$1" in *"/../"*|*"/.."|*/./*) return 1 ;; esac; return 0 ;;
    *) return 1 ;;
  esac
}

find_log
GAME="$(awk -F'\t' '$1 == "game" { print $2; exit }' "$LOG_FILE")"
MODS="$(awk -F'\t' '$1 == "mods" { print $2; exit }' "$LOG_FILE")"
[ -n "$GAME" ] && [ -n "$MODS" ] || die "$LOG_FILE has no game or mods line, so it is not an install log this uninstaller can read"
GAME_ROOT="$(dirname "$MODS")"

if command -v pgrep >/dev/null 2>&1; then
  while pgrep -f 'com.fs.starfarer.StarfarerLauncher' >/dev/null 2>&1; do
    [ -z "$NONINTERACTIVE" ] || die "Starsector is running. Quit it first"
    dialog "Starsector is running. Quit it (in the game: Exit), then press Go on." "Go on" "Cancel" "Go on" >/dev/null
  done
fi

if [ -z "$NONINTERACTIVE" ]; then
  dialog "Remove the co-op mod from $GAME and put back everything the installer changed?

Your saves are not touched. LazyLib and LunaLib go too if the installer downloaded them; if they were already there, they stay." "Remove it" "Cancel" "Remove it" >/dev/null
fi

say "== Starsector Coop uninstaller"
say "Log:          $LOG_FILE"
STATE="$(mktemp)"
cp "$LOG_FILE" "$STATE"
problems=0

# Last line first. awk prints the change lines in reverse; the comment lines and headers are skipped.
while IFS=$'\t' read -r kind path other; do
  [ -n "$path" ] || continue
  if ! inside_game "$path"; then
    say "Skipped:      $path is outside $GAME_ROOT"
    problems=$((problems + 1))
    continue
  fi
  case "$kind" in
    added)
      if [ -e "$path" ]; then rm -rf "$path"; say "Removed:      $path"; fi ;;
    moved)
      if [ -e "$other" ]; then
        if [ -e "$path" ]; then rm -rf "$path"; fi
        mv "$other" "$path"
        say "Moved back:   $path"
      else
        say "Missing:      $other (was $path); left as it is"
        problems=$((problems + 1))
      fi ;;
    backup)
      if [ -f "$other" ]; then
        cp -p "$other" "$path"
        say "Restored:     $path"
      else
        say "Missing:      the saved copy of $path ($other); left as it is"
        problems=$((problems + 1))
      fi ;;
    madedir)
      if [ -d "$path" ] && rmdir "$path" 2>/dev/null; then say "Removed:      $path (empty)"; fi ;;
    kept)
      say "Left alone:   $path (it was there before the install)" ;;
  esac
done < <(awk -F'\t' '$1 == "added" || $1 == "moved" || $1 == "backup" || $1 == "kept" || $1 == "madedir" { lines[++n] = $0 } END { for (i = n; i >= 1; i--) print lines[i] }' "$STATE")
rm -f "$STATE"

if [ "$LOG_FILE" = "$HERE/install-log.txt" ]; then
  mv "$LOG_FILE" "$HERE/install-log-undone-$(date +%Y%m%d-%H%M%S).txt"
fi

say ""
if [ "$problems" -eq 0 ]; then
  say "Done. The game is back as it was before the install."
  [ -n "$NONINTERACTIVE" ] || dialog "Done. The co-op mod is removed and the game is back as it was before the install." "OK" "OK" >/dev/null
else
  say "Done, with $problems line(s) above that could not be undone."
  [ -n "$NONINTERACTIVE" ] || dialog "Done, but $problems change(s) could not be undone. The Terminal window lists them." "OK" "OK" >/dev/null
fi
