# Starsector Coop for Mac

Two people play one Starsector campaign together, each on their own Mac. This folder installs
everything with a double-click: no git, Java, Xcode or Terminal typing.

It is for Starsector **0.98.5a-RC9** only. The installer checks this and stops if your game is
another version.

## Install

1. Start Starsector once and quit it, so its `mods` folder exists.
2. Double-click **Install Starsector Coop.command**. A Terminal window opens and shows what it does;
   the questions come up as small windows.
   - If macOS says it "cannot be opened" or "cannot verify the developer", see
     [If macOS blocks the installer](#if-macos-blocks-the-installer) below.
3. Confirm the game it found (or pick yours if it is not in Applications).
4. Answer **Host** or **Join**:
   - **Host**: your partner joins you. The last window shows your address to send them.
   - **Join**: type the host's address (a Tailscale address looks like `100.x.y.z`).
   - **Decide later**: the game plays single player until you run the installer again and answer.
5. Press **Open Starsector**. In the launcher, **LazyLib**, **LunaLib**, **Cooperative Combat** and
   **Starsector Coop V1** are ticked.

`PLAYING.md` explains how you play together. `FIRST-SESSION.md` is a short checklist for the first
evening.

Both players install the same release. When one of you updates, the other updates too, or the game
refuses the connection and says the mods differ.

## Starting the game

Open Starsector the usual way (Applications, or the Dock). The installer does not replace the game's
icon or add a new app.

## Coop Options

In the campaign, open Intel (`E`), pick the **Coop** tag, then **Coop Options**. It lists the shared
rules and shows the connection settings (host port, join address). To switch between host and join,
or to change the address, run the installer again: it asks only that question again and changes
nothing else that is already in place.

## What the installer changes, and where

Everything below is inside your Starsector app (or game folder). The installer writes each change into
`install-log.txt` next to itself, and keeps a copy in `coop-install-backup/install-log.txt` inside the
game.

| What | Where | How it is undone |
| --- | --- | --- |
| The co-op mod | `mods/coop` | removed |
| Cooperative Combat | `mods/CoOpCombat` | removed |
| LazyLib and LunaLib, when you did not have them | `mods/LazyLib`, `mods/LunaLib` (the folder names inside their zips) | removed |
| A mod already there with the same name | moved to `coop-install-backup/moved` | moved back |
| The game's launch file: `coop-forks.jar` first on the classpath | `Contents/MacOS/` (the file that starts Java) | the saved copy is put back |
| The ticked-mods list: the four mods added, every other ticked mod kept | `mods/enabled_mods.json` | the saved copy is put back |
| Host or join, the port and the sector seed | `saves/common/coop_options.json.data` | the saved copy is put back, or the file is removed if it was not there before |
| Saved copies of the three files above, and the log | `coop-install-backup/` | removed last |

LazyLib and LunaLib are downloaded from their authors' GitHub pages (the link each library publishes
for the Version Checker mod). The installer checks that the download is the version the author
published. If you already have them, they are left as they are.

**Your saves are not touched.** `saves/common/coop_options.json.data` is the co-op settings file, not
a saved game. If you play Nexerelin, install **MagicLib** yourself; the installer says so when it is
missing.

## Remove everything

Quit Starsector and double-click **Uninstall Starsector Coop.command**. It undoes the list in
`install-log.txt`, last change first. If you deleted this folder, download the release again and run
its uninstaller: it finds the copy of the log inside the game.

## If macOS blocks the installer

This release is not signed by Apple yet, so macOS stops it the first time. Either way below works:

- **System Settings**: double-click the installer once and close the warning. Open **System
  Settings**, **Privacy & Security**, scroll down to the message about "Install Starsector
  Coop.command", and press **Open Anyway**. Double-click the installer again and confirm.
- **Terminal**: open Terminal (Applications, Utilities), type `bash` and a space, drag
  **Install Starsector Coop.command** into the Terminal window, and press Return.

The same goes for the uninstaller.

## When something goes wrong

| What you see | What to do |
| --- | --- |
| `this is Starsector X, and this build ... is for Starsector 0.98.5a-RC9 only` | Update the game to 0.98.5a-RC9, then install again. Nothing was changed |
| `no mods folder found` | Start Starsector once and quit, then install again |
| `could not download LazyLib` (or LunaLib) | Check the internet connection and install again, or download it from its forum page (the message names it), unzip it into the game's `mods` folder and install again |
| `Fatal: kotlin/jvm/internal/Intrinsics` when the game loads | LazyLib is missing or unticked. Install again |
| Anything else | Send `install-log.txt` and the text in the Terminal window |
