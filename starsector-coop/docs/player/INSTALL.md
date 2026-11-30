# Installing the co-op mod

Two people, two copies of Starsector, one shared campaign. Both of you do everything on this page.
There is no "client-only" install; the two machines run the same mod and check each other at
connect time.

## Quick start

1. Unzip so `mod_info.json` sits in `<Starsector>\mods\coop`.
2. Double-click `<Starsector>\mods\coop\Coop Launcher.cmd`.
3. Open **Details** beside the installation status and press **Fix** on each repairable problem.
   That is the classpath entry in `vmparams` and
   the mod tick in `enabled_mods.json`, the two things the mod cannot do for itself once the game is
   running.
4. Host: press **Host a game**, leave **Campaign** on `New campaign`, press **Copy invite**, and
   send that line to your partner.
5. Guest: press **Join a game**, then **Paste invite**. Address, port, password, seed,
   sector size and star age all come out of the line.
6. Both press **Launch Starsector**, then **Play** in the vanilla launcher window that follows.
7. Both start a New Game, or load the save named on the line under the card, whichever that line
   says.

Everything below is the same thing at length, plus what to do when a step does not go through.

---

## 1. What has to match on both PCs

| Thing | Requirement |
|---|---|
| Starsector version | `0.98.5a-RC9` on both. Other versions are refused for co-op. |
| The co-op mod | The same packaged download, unzipped on both. Different build identities are refused even when the version number matches. |
| Mod folder name | Exactly `coop`, so the path reads `<Starsector>\mods\coop` on both. |
| Every other mod | Same list, same versions, on both. |
| Ironman | Off on both. A session where either side is in Ironman mode is refused. |
| Campaign mode | Normal on both. Co-op new games use Normal mode automatically. Loading a Survival save blocks the co-op connection. |

Section 8 explains what the refusal message looks like and how the check works.

## 2. Unpack the mod

Download `coop-0.2.1.zip` from the [0.2.1 preview release](https://github.com/AyoKeito/starsector-coop/releases/tag/v0.2.1).
Both players need this packaged ZIP, which contains the launcher, game jars and data. Install it
manually. The launcher's update check follows stable releases.

Unzip so that `mod_info.json` sits directly in `<Starsector>\mods\coop`:

```text
K:\Starsector\mods\coop\mod_info.json
K:\Starsector\mods\coop\jars\coop.jar
K:\Starsector\mods\coop\jars\coop-forks.jar
K:\Starsector\mods\coop\jars\coop-launcher.jar
K:\Starsector\mods\coop\jars\flatlaf.jar
K:\Starsector\mods\coop\Coop Launcher.cmd
K:\Starsector\mods\coop\data\
```

If your unzip produced `mods\coop\coop\mod_info.json`, move the inner folder up one level. If it
produced `mods\starsector-coop-1.0\`, rename it to `coop`. The folder name travels over the wire as
part of the install comparison, so `coop-v1` on one PC and `coop` on the other will not connect.

## 3. Put `coop-forks.jar` on the classpath

**Press Fix in the launcher and it is done.** Start `Coop Launcher.cmd` (section 5). Installation details
shows a red row reading `coop-forks.jar first on the JVM classpath`, with a **Fix** button on it. The
button copies `<Starsector>\vmparams` to `vmparams.backup`, then puts one 33-character entry at the
front of the classpath. Nothing else on the line changes, the file stays one line, and no newline is
added to the end of it. If a `vmparams.backup` is already sitting there it is left alone, so the copy
you took before your first edit is the one that survives.

A Starsector update overwrites `vmparams` and the row goes red again. Press **Fix** again; there is
nothing else to redo.

Why the file has to be touched at all: `jars/coop.jar` loads the way every mod's jar loads, from
`mod_info.json`. `jars/coop-forks.jar` cannot. It holds modified engine classes, including native
NPC managers and the ambient-world hooks, and the JVM only prefers
a copy over the original if the copy comes earlier on the system classpath. Starsector's mod loader is
a child classloader, which is too late. So the jar has to be named in `vmparams`, the file holding
the JVM command line the game starts with.

This release requires those hooks. Correct a missing or misplaced classpath entry before launching;
stock engine classes do not provide the co-op NPC and ambient-world behavior.

### When Fix cannot do it

Two cases send you to the manual edit. On an install under `Program Files`, Windows refuses the write
to an ordinary process: the launcher asks whether to restart itself as administrator, and if you
approve the Windows prompt a second launcher window opens and makes the edit. Refuse the prompt and
nothing is written. On a modded-JRE install the game starts from a `.bat` file carrying its own
`-classpath` and `vmparams` is never read at all, so the launcher refuses to touch it and prints these
instructions instead.

**Back up the file first.** Copy `<Starsector>\vmparams` to `vmparams.backup`.

Open `<Starsector>\vmparams` in a text editor. It has no extension and holds one very long line.
Find the text ` -classpath ` and insert this immediately after it, semicolon included:

```text
..\mods\coop\jars\coop-forks.jar;
```

The classpath on a stock 0.98.5a-RC9 Windows install starts like this:

```text
 -classpath janino.jar;commons-compiler.jar;commons-compiler-jdk.jar;starfarer.api.jar;...
```

After the edit:

```text
 -classpath ..\mods\coop\jars\coop-forks.jar;janino.jar;commons-compiler.jar;commons-compiler-jdk.jar;starfarer.api.jar;...
```

Rules for the edit:

- The relative path is correct as written. The launcher runs the JVM from `starsector-core`, so `..`
  is the install root.
- It must be first in the list. Behind `starfarer.api.jar` it does nothing.
- Save as plain text. Do not let the editor turn the single line into several, and do not change
  anything else on it. A `vmparams` that arrives split over several lines is one the launcher's Fix
  button will refuse, because it cannot tell which line the JVM reads.
- Redo the edit after any Starsector update; the installer overwrites `vmparams`.
- On a modded JRE setup where the launcher is a `.bat` file instead, put the same entry at the front
  of that file's `-classpath`.

## 4. Enable the mod

The co-op launcher's `co-op enabled in mods\enabled_mods.json` row carries the same **Fix** button,
which adds `"coop"` to `<Starsector>\mods\enabled_mods.json` and leaves every other mod in the list
where it was. It writes the file the vanilla launcher would have written, so ticking and unticking
mods afterwards works as normal.

By hand instead: start Starsector's own launcher (`starsector.exe`), click MODS, tick **Starsector
Coop V1**, click OK. Both players. If either of you has other mods ticked, the other must tick the
identical set.

## 5. The launcher

Double-click `Coop Launcher.cmd` in `<Starsector>\mods\coop`. It runs on the JRE that ships with the
game, in `<Starsector>\jre`, so there is nothing to install and no Java to set up. Windows only in
this release.

The first time you run it after a download, Windows may put up an "Open File - Security Warning" box
for the `.cmd`. Press Run. That prompt comes from the download flag Windows puts on the file, and it
appears once.

The launcher works out where the game is from its own location, so leave `Coop Launcher.cmd` in
`<Starsector>\mods\coop`; a shortcut to it is fine, a copy on the desktop is not. If it guesses
wrong anyway, open the footer's **Details** and use **Folder** to select the installation.

What it does: it writes your settings into `saves\common\coop_options.json.data`, tells you about
anything wrong with the install, and starts `starsector.exe`. It does not replace the vanilla
launcher; that window still comes up and you still press Play in it. The only files it edits outside
`saves\common` are `vmparams` and `mods\enabled_mods.json`, and only when you press **Fix** on the row
that names one of them. Every other red row is reported with the fix and left to you.

### Hosting a game

1. Press **Host a game** and choose **Campaign**. Leave it on `New campaign` for a fresh sector,
   or pick a saved campaign to continue. The advice below the invite names the save to load.
2. **Customize** opens the new campaign's seed, sector size and star age. A seed is generated for
   you; **Generate seed** replaces it. Saved campaigns show **Details** instead, with their world
   settings read-only and the full save advice.
3. The **Edit connection** pencil beside **Copy invite** opens your address, port, password and full invite. Leave the port at 7777
   unless another program uses it. The address is looked up automatically; use **Look up** to retry,
   or enter the address you use over a LAN or VPN.
4. The password is generated and included in the invite. The reveal button shows it; deliberately
   clearing it creates an open session and stops the launcher generating another one.
5. Press **Copy invite** and send the line to your partner. **Copied** confirms the clipboard write.
   Changing the campaign or connection reminds you to copy a fresh invite.

Settings windows have a **Done** button and close with Escape. Edits stay in the launcher and are
written to the options file when you press **Launch Starsector**. Opening details does not resize
the setup screen or move its Launch button.

The invite looks like this, and it carries the password in clear text, so send it the way you would
send a password:

```text
coop://203.0.113.9:7777/?seed=MN-1234567890123456789&pw=hullmod&size=normal&age=mixed
```

Picking an existing campaign adds one more part on the end, `cid`, which is that campaign's id. It is
what lets your partner's launcher name the save they should load. An invite for a new campaign does
not carry it.

### The line that says which save to load

The launcher cannot load or edit a campaign save for you. It reads the co-op save index and
names the right one, under the card, in a single line:

```text
Load the save "Kaz Alba", level 12, saved 2026-05-28 18:16 (folder save_Kaz_1402953574686505955).
```

Start the game, press **Load Game**, and pick the slot that matches. The folder name in brackets is
there for the case the load screen shows you two saves that look alike; it is the folder under
`<install>\saves`.

The other two things it can say are just as literal. `Start a New Game with the seed above` means
this session is a fresh campaign, so neither of you loads anything. `No co-op save for this campaign
on this machine: start a New Game with the seed above` means the campaign your partner picked has
never been saved on your PC, which is what a first session looks like from the guest's side.

In **New Game**, hover over the co-op **Continue** button to see the seed used for world generation.
Starsector's **Domain sector registry ID** field can show a different ID.

If the launcher cannot read `saves\common\coop_saves.json.data`, or that file was written by a newer
version of the mod than the launcher, it says so on that same line and stops naming saves. Nothing
else changes and **Launch Starsector** still works.

The mod checks the same thing from inside the game. Load a save that is not the campaign the
launcher was pointed at and a message names the save you meant to load instead. A save that has
never been in a co-op session counts as the wrong one too, and the message says so. It is a warning,
not a refusal: it appears, you close it, and the game carries on. Loading an unrelated save on
purpose is allowed.

### Joining a game

Press **Join a game**, then **Paste invite**, or paste the host's `coop://` line into the invite
field. An accepted invite fills the connection and campaign settings and shows a readable session
summary. The save advice tells you whether to start a New Game or load a matching save.

An invalid invite shows an explanation beside the field and blocks launching with that invite.
Clear the invite to use a manual connection instead. The **Edit connection** pencil on the session card exposes the host address,
port, password and seed. Sector size and star age come from the invite and remain read-only;
invitations without those values use `normal` and `mixed`.

### Check connection

Both roles use **Check connection**. The host checks first and leaves the launcher open; the guest
then checks with the invite pasted in. The main screen shows progress and the next action in a
reserved status area. Click the circular status icon to open **Connection details**, including TCP and UDP pass/fail labels,
the responding launcher version and the round trip in milliseconds.

The host keeps the temporary router mapping open while the guest checks the connection. It is
released before launching. Changing the role or endpoint discards the old result.
**Launch Starsector** waits for an active check or mapping cleanup to finish.
`CONNECT.md` explains the results and how to fix a failed connection.

### The install check

The footer shows **Install ready**, or the number of problems and warnings. Its **Details** button
opens the installation window, initially showing only checks that need attention. **Show all
checks** reveals passed checks. **Refresh** rechecks the installation, **Guide** opens this file,
and **Folder** selects a different Starsector folder. **Fix** applies a supported repair and
rechecks automatically; its result is recorded in **Logs**.

| Row | Fails when |
|---|---|
| `Starsector install` | The folder the launcher is looking at has no `starsector.exe`, `vmparams` and `starsector-core` in it. |
| `starsector.exe` | The executable is not next to the `mods` folder. |
| `jre\bin\javaw.exe` | The install has no bundled JRE. A modded-JRE install starts the game from a `.bat` instead; launch it that way and use this window for settings only. |
| `starsector-core` | The folder is missing. |
| `mods\coop\jars\coop.jar` | The mod is unpacked wrong or incompletely. |
| `mods\coop\jars\coop-forks.jar` | Same. |
| `coop-forks.jar first on the JVM classpath` | Section 3 was skipped, or the entry is on the line but behind another jar, where it does nothing. Any way of writing the path counts (relative or absolute, either slash, any capitalisation); only its position on the line matters. **Fix** makes the edit, moving an entry that is in the wrong place rather than adding a second copy. |
| `no leftover -Dcoop.* in vmparams` | See below. No **Fix** button: these are flags somebody put there deliberately, and the launcher does not delete them. |
| `co-op enabled in mods\enabled_mods.json` | The mod is not ticked. **Fix** ticks it. |
| `mod_info.json version matches coop.jar` | Two builds got mixed in one folder. Delete `mods\coop` and unzip once. |
| `coop-forks.jar matches coop.jar` | The two jars carry different versions or different git commits. The row names the file it read, which is the jar the classpath entry points at rather than this folder's own when those differ. Delete `mods\coop` and unzip once. |
| `Game version` | Your Starsector is not the one the mod was built for. Part of the mod is compiled against the game's own classes, so the mod refuses to start a session on any other version and says `COOP-GAME`. The version is read out of the `Starting Starsector <version> launcher` line the game writes at the top of `starsector-core\starsector.log`, so before the game has run once here the row reads `unknown until the game has run once`. Ticking **Allow game version mismatch** under Settings → Developer drops it to a `WARN` and lets Launch Starsector work. |
| `settings file saves\common\coop_options.json.data` | The file exists and is not readable as plain JSON. The launcher refuses to overwrite it, because that would throw away every setting in it. |
| `Update available: <version>` | Not a failure. One request to GitHub's releases API at start, compared against the version baked into your jar, with an **Open release page** button on the row. It reads `Up to date: <version>` when you have the newest release, and `Update check: unavailable` with the reason when the request did not go through. |

**The `-Dcoop.*` warning is the one that will bite you.** A `-D` property on the `vmparams` line
outranks the settings file, so a leftover entry silently wins over everything you typed in the
launcher: an old port, an old address, a seed from a campaign you finished. The row names the exact
entries to delete. They get left behind by the developer launch scripts, so a normal install will not
have any.

Every row that says `FAIL` is a reason the session will not work, and Launch Starsector refuses while one is
outstanding, naming each one. A `WARN` row is a reason it will work differently than you meant.

### Settings, launching and logs

**Settings** in the header opens a separate window. **General** contains port mapping, HUD corner,
the log marker key and reconnect grace. **Developer** starts with the **Agent bridge** checkbox and
its port on one row, and goes on to wiretap sampling, interaction delay, diagnostics, frame profiling
and the existing developer flags. **Agent bridge** is off for normal play; ticking it starts the game
with a 127.0.0.1 socket open for the developer tooling, on port 7801 when this launcher hosts and
7802 when it joins, unless you type a port of your own in the field beside it. Unticking the box
leaves that port in the field for next time. **Allow game version mismatch** is
an unsupported testing override; **Start over inside the host's campaign** is a one-launch
consent that discards the guest's co-op progress. Its checkbox is cleared after a successful launch.

**Launch Starsector** writes the settings, releases the launcher's listener and starts
`starsector.exe`. Press **Play** in the vanilla launcher that follows, then start or load the
campaign named on the setup screen. The button reads **Game running** while that process is open.
Closing the co-op launcher does not close the game.

**Logs** opens a separate, movable and resizable window. It can stay open during play and never
shrinks the setup screen. The launcher collects co-op log lines after launch even when this window
is closed. **Save a bug report** writes a ZIP to the Desktop; **Include my newest save** controls
whether the save is included. **Open log folder** opens `starsector-core`, and **Clear** clears the
display. `REPORTING.md` explains the report contents.

## 6. First session

1. Both of you: `vmparams` edited, mod ticked, and every install-check row reading `OK`.
2. Host: open `Coop Launcher.cmd`, press **Host a game**, select the campaign, and press
   **Check connection**. Use **Copy invite** to send the invitation to your partner.
3. Guest: press **Join a game**, **Paste invite**, then **Check connection**. The status area shows
   the result; **Details** explains any problem. The footer explains anything blocking launch.
4. Both press **Launch Starsector**, then **Play** in the vanilla launcher window.
5. Follow the save advice under each launcher's session card. Start **New Game** for a fresh campaign
   or load the named co-op save to continue. For a new game, the guest's **Continue** option names
   the host and its tooltip shows the seed applied from the invite.
6. Both games load paused into the lobby, with the guest's join steps listed as they pass. The host
   presses Start; a three second countdown runs; the clock starts.
7. The status line in the corner reads `HOST · waiting for guest`, then `session active` on both.

If it does not get that far, `CONNECT.md` is the next stop, and `REPORTING.md` says what to send.

## 7. Updating and uninstalling

**Both of you install the same download.** The handshake compares build identities as well as version
strings, so a matching version label alone does not make different builds compatible. A mismatch is
refused with `COOP-MODS`. A new release means both of you update before the next session.

The launcher checks at start and puts the answer in the install-check panel: `Update available:
<version>`, `Up to date: <version>`, or `Update check: unavailable` with the reason. It is one request
to GitHub's releases API and it never blocks the window. In the Archon build it reads the Archon
repository's releases (github.com/whryan/ssect_mod), never the upstream starsector-coop ones: an
upstream release is not this build, and installing it would remove the Archon features. The Archon
repository has published no release yet, so the row reads `Update check: unavailable (no release
published yet)`; that is expected. This build also lists no file in
`data/config/version/version_files.csv`, so Version Checker and LunaLib stay quiet; `coop.version`
stays for the release packager.

The launcher checks GitHub's latest stable release. A preview marked **Pre-release** is outside that
check; use its release page and install its packaged ZIP manually on both PCs.

**A mod update can invalidate a co-op campaign in progress.** Save compatibility across releases is
not promised. Unless a release note says a save carries over, finish a campaign on the build you
started it on, or update together and start a new one.

A Starsector update overwrites `vmparams`, which drops the classpath entry from section 3. The
install check goes red again at the next launcher start and the **Fix** button on that row puts the
entry back.

To uninstall, delete `<Starsector>\mods\coop`. The classpath entry in `vmparams` can stay where it
is: the JVM ignores an entry pointing at a jar that is not there, so it costs nothing. Remove it if
you prefer a clean file. Two things do not go with the folder.
`saves\common\coop_options.json.data` lives in a Starsector folder rather than a mod folder, so
delete it by hand if you want your settings gone. And a campaign that was played in co-op needs the
mod to load at all, on both sides, from then on.

---

## 8. Why identical installs are required

Before a session starts, both games send each other a manifest and compare it field by field. One
difference in any field ends the connection with the difference printed as the reason. What gets
compared, from `coop.handshake.CoopHandshakeManifest` and `CoopHandshakeDiff`:

- The Starsector version string.
- The co-op mod's own build version and git commit, so the same version label on different source
  revisions does not pass. A build made from a modified checkout is stamped `<hash>-dirty`, which
  differs from the clean build's identity.
- The version and git commit reported by `coop-forks.jar`, separately from `coop.jar`.
- For every enabled mod: id, display name, version, declared game version, folder path as
  `mods/<name>`, and the list of jars it declares.
- For every enabled mod: a SHA-256 of its `mod_info.json` text, with line endings normalised so a
  CRLF/LF difference does not read as a mismatch.

Jar contents are not hashed. Starsector's script sandbox hands the mod no way to read jar bytes, so
two people who edited a mod's jar without touching its `mod_info.json` would pass this check. Install
mods from the same downloads and it does not come up.

Ironman is checked separately and rejects the session on its own, on either side.

## 9. Changing settings without the launcher

The launcher writes `saves\common\coop_options.json.data`, and that file is not private to it. The
in-game options page writes the same file, the mod reads it at every launch, and you can edit it in a
text editor. Everything below is that same set of values reached another way; a normal session needs
none of it.

### The "Coop Options" page

Open the intel screen, pick the **Coop** tag in the filter list, and open **Coop Options**. It sits
under the same tag as the session and stats pages and it is there from the first frame of a campaign
running under the mod, session or no session.

The groups on it:

- **Session rules (host).** The rules this campaign is played under. They live in the campaign's own
  save and the host sends them to the guest, so both of you read the same value. The host presses the
  buttons; the guest reads each value with `(host setting)` after it and no button next to it.
  **Archon mode (host)** and **Partner menus and the pause (host)** are session rules too, in their
  own groups. The second decides which of either player's screens stop time for both: by default
  your own screens (map, intel, cargo, fleet, refit, character, the game menu) and quick actions (a
  jump point, a confirmation popup) do not, and dialogs do. A dialog at a market, a battle and the
  pause key always pause both.
- **Your preferences.** Local to your install and never sent to your partner: whether the link HUD is
  drawn, which corner it sits in, which key writes a log marker.
- **Connection (read at launch).** Host port, join address and port, router port mapping, password,
  display name. Nothing reads these once a session has started, so the buttons work only while no
  session is running; during a session each row says `takes effect at next launch` instead.

Changes in the last two groups are written to `saves\common\coop_options.json.data` for you, and
the page creates that file if you do not have one. A session rule goes into the campaign's save,
and your partner is told in their event feed: `Co-op: the host set <name> to <value>.` The host's
change to a session rule is also written to that same file, as the rule the host's next new campaign
starts with, so the file holds every setting on the page (see "Copying your settings to another
PC").

Every setting row is a button rather than a text field, so the vocabulary is short: `Turn on` /
`Turn off` for a yes-or-no setting, `Change to <value>` to walk an enum, `Less` / `More` in 15 second
steps for the reconnect window, and `Clear` for the password. An address, a name, a marker key or a
new password still has to be typed into the settings file, and those rows print
`text setting - edit saves/common/coop_options.json.data` with no button. `Reset to defaults` at the
bottom puts everything back to the shipped values; pressed by a guest it resets only that guest's own
preferences.

Three changes stop and ask first, with a dialog that names what you lose rather than asking whether
you are sure: the master switch for partner menus and the pause, clearing the password, and moving
the reconnect grace.

### Archon track: shared wallet, joint command, following

These session rules and ability bar buttons let you play as one faction with two fleets. Archon
mode is on in a new campaign, so all of them start on. The host turns it off under **Session rules**
on the Coop Options page, and the guest sees the host's value there. A few seconds after a session
first goes live, the message feed on each side names your co-op abilities and says where these rules
are, once per load.

- **Archon mode**, a session rule, on by default. One switch for all of the shared rules below
  (wallet, experience, story points, free respec, ship recovery), the guest's own quests and the
  host's bounties, the guest's faction relation changes, and Nexerelin support, plus joint command
  with both players able to order every ship. Only the experimental joint command stays off. With
  Archon mode off, each rule's own switch still works on its own.

- **Shared treasury (one wallet)**, a session rule. Both players spend from and earn into one
  balance. The first session with it on adds your two balances together, once. While it is on, the
  Send credits block is replaced by a note, because there is nothing to send.
- **Shared experience (level up together)**, a session rule. Every experience gain either of you
  makes is added to the other, so you level up together. The first session brings whoever is behind
  up to the one ahead, once. When your ships fight in your partner's battle, your officers also get
  the experience share they would have had in your own.
- **Shared story points**, a session rule. One story point pool: a point gained or spent by either
  of you is gained or spent for both. The first session keeps the higher of your two pools.
- **Free skill respec**, a session rule. Respec on the Character screen as usual; the story point it
  costs comes back a moment later. Each of you still picks your own skills.
- **Recover ships lost in your partner's battles**, a session rule. Ships you lose fighting
  alongside your partner may be offered back afterwards, with the same chance and the same damage
  and D-mods as after your own battle. Answer the offer before you save and quit: it does not
  survive a reload.
- **Partner Exchange**, an ability bar button. Give ships (pick several at once; never your
  flagship) or some of your cargo straight to your partner. A ship arrives with its fit, D-mods and
  damage. Its officer stays with you. Your partner has to be connected; when the button is greyed
  out, its tooltip says why. Both of you see what was sent, by name and count. It can also show you
  your partner's ships (their fleet beside yours) and cargo (the game's cargo screen), look only,
  with their station storage and officers without a ship; pick items in their cargo to ask for them,
  and answer your partner's requests with Send or Say no. The Coop Partner intel entry lists the
  same (`coop.partnerInventory`).
- **Teleport to Partner**, an ability bar button. Your fleet jumps straight to your partner's fleet,
  in the same system, in another one or out in hyperspace, and lands just beside it (behind it if
  it is moving). It is free: no fuel, supplies or combat readiness. While your partner is docked at a
  market that is not hostile to you, it lands you beside that station and docks you there too, so you
  can both be in the dialog at once (see "While your partner is in a menu" in `LIMITATIONS.md`).
  Otherwise it does not work while either of you is in a battle, a dialog or a menu, and the message
  feed says why. After a jump it needs a day to recharge; a jump that does not happen costs nothing.
  The host's game approves each jump.
  Fight Alongside, Follow Partner, Partner Exchange and Teleport to Partner always go on the first
  ability bar; when it is full, its last game ability moves to bar 2 and the message feed names it.
- **Shared doctrine**, its own block on the Coop Options page, which both of you can change. It
  sets rules your ships follow in every joint battle without anyone giving an order: retreat ships
  below a hull line (20 to 50%) or a combat-readiness line (20 to 40%), a combat stance (steady,
  aggressive or cautious, or each officer's own), and whether it covers both fleets or only one.
  The host's campaign keeps it. When the guest presses a button, the block says `Sent to the host`
  until the change comes back, and both feeds then say `Co-op: the shared doctrine is now ...`.
- **Joint command in battle (experimental)**, a session rule that is read at the start of each
  battle. When your partner's fleet fights alongside yours, the player fighting the battle can order
  the partner's ships from the tactical map. It may not take effect in every battle yet. Leave it off
  if orders to the partner's ships are ignored.
- **Follow Partner**, an ability bar toggle next to **Fight Alongside**. While it is on, your fleet
  keeps pace behind your partner's fleet in the same system or in hyperspace, so their fights can
  pull you in, and parks beside them when they stop. Click anywhere to steer yourself: following
  waits while you stay within range and picks up again once you leave it. When your partner jumps,
  your fleet flies to the same jump point (or gate, if your game can use it) and jumps after them,
  paying its own fuel; a click on the way cancels that jump, and without the fuel it waits and says
  why. The range is the **Follow distance** setting (100 to 2000, default 250), which each
  player sets for themselves; behind a moving partner your fleet keeps about half that distance.
- While **Fight Alongside** is on, your ships fight in your partner's battles with your own
  weapons and hullmods, not the stock versions.
- When you connect, the game also checks that both PCs loaded the same ships, weapons, hullmods and
  factions. If one of you edited a mod's files, the connection is refused with a line naming what
  differs.

### Reading a row

Every value carries a tag saying where it came from:

| Tag | Means |
|---|---|
| `(host setting)` | You are the guest, and this is one of the host's session rules. The missing button is the design, not a fault. |
| `(shared rule)` | You are the guest, and this session rule is one either of you can change: the shared doctrine, in its own block lower on the page. |
| `(this campaign)` | A session rule this campaign has stored in its save. |
| `(command line)` | Set as `-Dcoop.<key>=` in `vmparams`, and that layer is the one supplying the value on screen, so the row is read-only. A campaign that has already stored its own value for a session rule reads `(this campaign)` instead, and the host can still change it. |
| `(your settings)` | It comes from your `saves\common\coop_options.json.data`. |
| `(default)` | Nothing has set it and you are reading the value the mod ships with. |

A session rule that cannot take effect the instant it changes shows `pending - applies <when>` under
it until the moment arrives: `next screen open/close`, `next connection attempt`, `next drop`, `next
battle result`, `next month tick`, `next colonization`. Nothing here applies backwards. The one that
comes up in play is the partner-menu pause: flip Personal screens while your partner has the map open
and it waits for them to close it, rather than pulling the pause out from under them.

### Rows that do nothing yet

Seven rows are on the page with the setting stored and the behaviour not built. They carry the note
`no effect in this build (key not wired; owner <phase>)`, and pressing the button changes the stored
value and nothing else. The phase in brackets is the part of the mod the key belongs to, not a
promise that it will start reading it. Five of them are session rules:

| Row | Owner in the note |
|---|---|
| Guest may pause the world | `Phase 25` |
| Allow joining a session in progress | `Phase 27` |
| Battle loot split | `Phase 22` |
| Colony income split | `Phase 24` |
| Guest asks before colonizing | `Phase 24` |

The other two are preferences: **Event feed detail** (`Phase 20.6`) and **Partner marker colour**
(`Phase 8`).

Two further session rules work, but not the way the rest of the group does. **Maximum guests** and
**Reconnect grace** both print
`each install reads its own value at launch; shown here so both players can see it`, because both are
read before any campaign exists. They are on the page so the two of you can compare them. Maximum
guests has no buttons at all: 1 is both its bounds in this build.

### The settings file

The same `coop.*` names live in a JSON file. Yours is here. The launcher updates it when you press
**Launch Starsector**, preserving preferences changed in-game that it does not control. The options
page creates it the first time you change a setting there, and you can write it yourself:

```text
<Starsector>\saves\common\coop_options.json.data
```

The `.data` on the end comes from Starsector, not from the mod: the engine appends it to every file
a mod writes into `saves\common`, so that is the name to look for and to type into your editor. What
is inside is plain JSON whatever the extension says.

Flat JSON, only the keys you want to change:

```json
{
	"coop.hostPort": 7777,
	"coop.password": "hullmod",
	"coop.playerName": "Ayo",
	"coop.hudCorner": "BL"
}
```

Numbers, booleans and strings are all accepted for any key; the value is validated after it is read,
not before. `saves\common` is a Starsector folder rather than a mod folder, which is the entire
reason the file lives there: it survives updating or reinstalling the mod.

The mod also ships a reference copy at `<Starsector>\mods\coop\data\config\coop_options.json`,
listing every file-backed key with its type, its range, its default, when a change takes effect and
which phase owns the behaviour. It is overwritten on every mod update, so your values do not go in
it.

Precedence, highest first:

1. `-Dcoop.<key>=<value>` on the launch command line
2. `saves\common\coop_options.json.data`
3. `mods\coop\data\config\coop_options.json`
4. the default compiled into the mod

Both files are read once at launch, so anything you type into them by hand needs a relaunch. A change
made on the options page skips that: the page rewrites your file and the mod re-reads the key on the
spot, though a connection setting is still only picked up when a session starts. A bad value never
stops the game: an integer outside its range is clamped to the nearest bound, anything else unusable
falls back to the default, and either way one warning goes to the log. An unrecognised key is also
logged and skipped.

**The role keys carry one extra rule.** If any of `coop.hostPort`, `coop.connectHost` or
`coop.connectPort` is given as `-D`, the role is decided by the `-D` layer alone and the file's role
keys are ignored. Without that, a `coop.hostPort` sitting in your settings file would combine with a
`-Dcoop.connectHost` on the command line into "Configure either host or guest coop startup
properties, not both", and a machine set up to host could never be launched as a guest. Every other
key keeps plain per-key precedence.

### Copying your settings to another PC

Every row on the Coop Options page is a `coop.*` key in your settings file, so copying
`<Starsector>\saves\common\coop_options.json.data` to the same place on another PC carries all of
them: connection, your preferences, and the session rules you last set as host. On the other PC the
file is read when the game starts. Session rules in it seed the next new campaign hosted there; a
campaign already in progress keeps the rules in its own save. A key the mod does not know, or a
value it cannot use, is skipped with one warning in `starsector.log` and the default is used; the
game never fails to start over it.

### Every setting

The same names work as JSON keys in the settings file and as `-D` properties on the `vmparams` line,
anywhere before ` -classpath `:

```text
... -Xss4m -Dcoop.hostPort=7777 -Dcoop.newGameSeed=MN-1234567890123456789 -classpath ..\mods\coop\jars\coop-forks.jar;janino.jar;...
```

That layer outranks the launcher, the options page and both files, which is the whole reason the
install check warns about a leftover `-Dcoop.*`. It is a developer path; a player has no reason to
use it.

**Connection, read at launch.** Per install, never synced.

| Key | Default | Meaning |
|---|---|---|
| `coop.hostPort` | unset | The TCP and UDP port to listen on, 1 to 65535. Setting it is what makes this install the host. Empty means "not hosting". |
| `coop.connectHost` | unset | The host's address to join as guest. Hostname, IPv4, or IPv6 (bare `2001:db8::1` or bracketed `[2001:db8::1]`, never with the port glued on). Empty means "not joining". |
| `coop.connectPort` | unset | The host's port. Required whenever `coop.connectHost` is set. |
| `coop.portMapping` | `auto` | `auto` asks the router to open the host port (UPnP first, NAT-PMP second). `off` skips it. Any other value as a `-D` stops the game at startup. Guests never map anything. |
| `coop.password` | none | Lobby password. Same string on both, empty for none. The guest proves it knows the password without sending it, but the rest of the traffic is plaintext: this stops strangers from joining an open port, it does not encrypt the session. |
| `coop.playerName` | your character's name | The name your partner sees in the HUD and on the session page. |

**Session rules.** The host owns these. A new campaign takes them from the host's install at its
first frame and stores them in its own save from then on, so editing them here does nothing to a
campaign already in progress; use the options page for that. A change the host makes on the page is
written back here as well, so the next new campaign starts with it.

| Key | Default | Meaning |
|---|---|---|
| `coop.maxGuests` | `1` | Peer capacity. Anything other than 1 is clamped back to 1 with a warning in the log. |
| `coop.reconnectGraceSeconds` | `60` | How long a dropped link is held open before the session ends, 0 to 3600. `0` ends it on the first drop. Each side sets its own. |
| `coop.safetySaveMinutes` | `10` | Host. Every this many minutes of play the host's game autosaves and the guest's game saves the matching copy, so a crash loses at most about this much. Any other save restarts the count. It waits while a screen is open or either player is in a battle, and skips a paused game whose date has not moved. `0` turns it off, 0 to 60. Takes effect immediately. |
| `coop.pause.partnerMenus` | `true` | Master switch: `true` lets the five switches below decide which of either player's screens pause both; `false` means none do. Market dialogs, battles and the pause key pause both either way. |
| `coop.pause.personalScreens` | `false` | Intel, map, cargo, fleet, refit, character, the codex and the game menu, opened from the campaign map. |
| `coop.pause.quickActions` | `false` | A jump point's or warning beacon's dialog, a confirmation or ability popup. |
| `coop.pause.entityDialogs` | `true` | Every other dialog: planets, derelicts and salvage, NPC fleets, stations that are not markets. |
| `coop.pause.colonyScreen` | `true` | The colony management screen. |
| `coop.pause.listenIn` | `true` | Watching your partner's conversation through Listen in. |
| `coop.allowGuestPause` | `true` | Whether the guest may pause the shared world. No effect in this build. |
| `coop.allowMidSessionJoin` | `true` | Whether a guest may join a campaign already in progress. No effect in this build. |
| `coop.lootSplit` | `equal` | How salvage from a jointly fought battle is divided. No effect in this build. |
| `coop.incomeSplit` | `equal` | `equal` splits colony income 50/50; `host-banks` pays it all to the host. No effect in this build. |
| `coop.guestColonizationConsent` | `false` | `true` makes a guest founding a colony ask the host first. No effect in this build. |
| `coop.archonMode` | `true` | Archon track. One switch for every sharing rule: the shared wallet, experience, story points, free respec, ship recovery, joint command (`coop.joint.mode`), and the rows below it. Each of those keeps its own switch, `true` by default, and is in force only while both are on: set one rule `false` to stop just that rule. With Archon mode `false` all of them are off, whatever their own value says. The Coop Options page shows them in their own Archon mode section. A campaign saved by an older build is moved over once on its first load, with every rule kept as it was. |
| `coop.sharedMissions` | `true` (needs Archon mode) | Archon track. `true` shares missions. Each player's missions, bounties, commission and story steps show on the other's intel screen and map with the owner's own words, marked as your partner's, and turn Completed, Failed or Ended there when they do. The mission still runs on the game of the player who took it and pays once (into the shared wallet, or to that player with `coop.sharedTreasury` off). A battle the guest fights against the host's fleets counts for the host's missions, system bounties and commission as the host's own battle would, and the payout goes on to the guest when credits are not shared. A story fight that leads into the next scene can only be started by the player who holds the story; the partner joins it. If both of you take the same job from the same contact, the one who took it second gets it handed back without penalty. Talking, delivering and travelling steps stay with the player who holds the mission. `false` keeps each player's missions to themselves. |
| `coop.sharedIntel` | `true` (needs Archon mode) | Archon track. `true` shows each player the other's intel entries that are not missions: reports and news, raids and expeditions on other factions, discoveries and survey data, deals, production reports and Nexerelin's entries. Each is a read-only copy in the owner's words, on the same intel tab and map spot, marked `From your partner's intel`, and it goes when the owner's does. An entry both games hold shows once. Whatever an entry pays or changes happens once, on the game that holds it. Entries another rule already shares (contacts, the crisis meter, bases, wars, expedition warnings) and missions are left to that rule. `false` shows only your own. Takes effect within a few seconds. |
| `coop.guestQuests` | `true` (needs Archon mode) | Archon track. `true` lets the guest take quests and bounties on its own game. A fleet the guest's own missions spawn (marked mission-important, watched by a bounty or quest intel, or opted in by a mod with `$coopGuestOwned`) is kept instead of swept, and the guest fights it on its own game; the host sees it on the map as a fleet it cannot engage, and can join the fight with Fight Alongside. Turning it off removes those fleets on the guest within a second, which fails their quests. The same option shares the host's person bounties: the guest sees them on its intel screen, and its kill of a target pays once (to the shared wallet, or to the guest alone with `coop.sharedTreasury` off). |
| `coop.guestFactionActions` | `true` (needs Archon mode) | Archon track. `true` sends relation changes the guest's own game makes between NPC factions (a Nexerelin agent, a peace the guest brokered, a quest outcome) to the host, which applies them and shares the result with both players. With Nexerelin installed it also needs `coop.nexerelinCompat`, so the guest's own Nexerelin diplomacy never counts. |
| `coop.shareStations` | `true` (needs Archon mode) | Archon track. `true` lets both players be docked at one market at once: while one of you is docked at a market that is not hostile to the player faction, the other's Teleport to Partner lands beside it and docks too. The dialog, bar and missions are open to both; the shop (trade, ships, refit) serves one of you at a time. `false` keeps the old rule, one player per dock. Takes effect at the next dock. |
| `coop.sharedAbilities` | `true` (needs Archon mode) | Archon track. `true` teaches each player every campaign ability the other has learned: Transverse Jump from the Galatia Academy story (which only the host can play), Reverse Polarity and Generate Slipsurge from the hyperspace topography survey, and any a mod grants. Nothing is ever taken away. |
| `coop.sharedMapKnowledge` | `true` (needs Archon mode) | Archon track. `true` puts what either player has explored on both maps: the star systems they have entered and the derelicts, caches, probes, beacons and stations they have discovered. The discovery experience is paid only to the player who found it. |
| `coop.sharedTopography` | `true` (needs Archon mode) | Archon track. `true` gives both players one hyperspace topography survey: every reading either takes moves both bars, and each stage's reward comes to both. The Topographic Data for a full bar goes to the player whose own reading fills it; both bars then restart together. The first session adds the two bars together. |
| `coop.sharedFactionIdentity` | `true` (needs Archon mode) | Archon track. `true` keeps one name, flag and colours for your faction: whoever sets them last in the faction screen sets them for both. At the start the host's stand. The main faction colour stays each player's own (the game offers no way to set it). |
| `coop.sharedFleetDoctrine` | `true` (needs Archon mode) | Archon track. `true` keeps one fleet doctrine (fleet composition, officer and ship quality, numbers, ship size, aggression): whoever changes it last sets it for both. At the start the host's stands. |
| `coop.sharedContacts` | `true` (needs Archon mode) | Archon track. `true` makes a contact either player develops a contact of the other too, at the same market; over the contact limit it arrives suspended. Priority, suspension and losing a contact stay each player's own. |
| `coop.nexerelinCompat` | `true` (needs Archon mode) | Archon track. `true` makes a Nexerelin campaign playable in co-op: market owners, market sizes and new NPC colonies are copied from the host, the guest stops running Nexerelin's invasions, diplomacy and colony growth, and fleets Nexerelin's battle dialog pulls in are put back out. A guest's own capture of a market for the player's faction is kept. The guest can take every Nexerelin action (alliances, colony deals, autonomy, fleet requests, agents, a commission, task groups); the host's game carries it out once. Turning it off stops the copying at once; the guest's Nexerelin sims come back at its next load. |
| `coop.sharedBlueprints` | `true` (needs Archon mode) | Archon track. `true` gives both players one set of known blueprints: a ship, weapon, fighter, hull mod or industry blueprint either of you learns is known on both games, and the Doctrine and Blueprints screen's priority marks and auto-enable switches are the same on both. The sharing never removes a blueprint. `false` keeps each game's own. |
| `coop.sharedDesigns` | `true` (needs Archon mode) | Archon track. `true` puts the ship designs saved on either refit screen on both games, so a design one of you saves (or removes) shows for the other. The recently-removed list and autofit settings stay each player's own. `false` keeps each game's own designs. |
| `coop.sharedProduction` | `true` (needs Archon mode) | Archon track. `true` gives both players one custom production order book, which either can edit. The host's game produces the orders at the month's end and pays for them once (from the shared wallet, or from the host's with separate wallets); the guest's game produces nothing. `false` lets each game produce its own orders. |
| `coop.sharedAdmins` | `true` (needs Archon mode) | Archon track. `true` gives both players one roster of colony administrators: either can hire, let go or assign one, and the other's game follows. Each salary is paid once between you (half each). `false` keeps each player's own roster and salaries. |
| `coop.sharedCrisisMeter` | `true` (needs Archon mode) | Archon track. `true` gives the guest a read-only copy of the host's colony crisis meter for the shared colonies, on the intel screen under Colonies and Coop: the progress, what is coming next, the factors pushing it and the hardest-hit systems. The crises still run only in the host's game, and nothing on the copy can change them. `false` leaves the guest with only the warnings for attacks on the way. Takes effect within a few seconds. |
| `coop.listenIn` | `true` (needs Archon mode) | Archon track. `true` lets you watch your partner's conversations. While one of you is talking to someone, at a market or planet, or meeting a fleet, the other gets a message-feed line and can press the listen-in key (`coop.listenKey`, `L`) on the map to open a read-only copy. The copy follows the text, the portrait and the options live, and flashes the option your partner picks. Only the player in the conversation chooses: clicking an option in the copy flashes it on your partner's screen as a suggestion. `Stop listening` or ESC closes the copy. Takes effect at once. |
| `coop.partnerInventory` | `true` (needs Archon mode) | Archon track. `true` lets each of you look at the other's cargo and ships. The Coop Partner intel entry (Intel, Coop) lists your partner's fuel, supplies, crew, marines and cargo space, draws their cargo and ship icons, and says how long ago the cargo list came. Partner Exchange on the ability bar gains `View <partner>'s ships` (their fleet beside yours, with the game's ship tooltips) and `View <partner>'s cargo` (the game's cargo screen), plus their station storage and officers without a ship. Look only: these are copies, so nothing can be taken or changed from them; to move something, the owner sends it with Partner Exchange. Picking items in the partner's cargo screen asks for them: the partner gets a message and `Requests from <you>` in Partner Exchange, and chooses Send or Say no. Each game sends its cargo list when it changes (checked every five seconds) and every half minute, and its real ship loadouts even with Fight Alongside off. `false` sends neither. Takes effect within a few seconds. |
| `coop.guestSupportFleets` | `true` (needs Archon mode) | Archon track. `true` lets both of you call support fleets (0.98.5a's resupply fleets and task forces, from a colony with a military base or high command). The guest's call is carried out once, on the host's game, and costs only what the guest's own dialog charged. Every support fleet shows on both intel screens. Talk to one to give it orders: follow (it follows whichever of you said so), hold position, extend its time, or take its supplies, which sends it home. A task force does not yet join battles the guest fights. `false` leaves the guest's calls as before: they spawn nothing. Takes effect within a few seconds. |
| `coop.sharedTreasury` | `true` (needs Archon mode) | Archon track. `true` gives both players one wallet: every credit change on either side is mirrored to the other, and the first session with it on adds the two balances together. `false` keeps separate wallets and the Send credits block. |
| `coop.sharedXp` | `true` (needs Archon mode) | Archon track. `true` mirrors every experience gain to the partner, so you level up together. The first session brings the player behind up to the one ahead. |
| `coop.sharedStoryPoints` | `true` (needs Archon mode) | Archon track. `true` gives both players one story point pool. The first session keeps the higher of the two. |
| `coop.freeRespec` | `true` (needs Archon mode) | Archon track. `true` gives back the story point the vanilla skill respec costs. |
| `coop.allyRecovery` | `true` (needs Archon mode) | Archon track. `true` offers you the ships you lost fighting alongside your partner, to recover as after your own battle. |
| `coop.joint.mode` | `CO_ADMIRALS` (needs Archon mode) | Archon track. How the partner commands their own ships in a battle the other player fights: `OWN_SHIPS`, `CO_ADMIRALS`, `FIGHTER_ADMIRAL`, `PARTNER_ADMIRAL` or `OFF`. Reads `OFF` while Archon mode is off. |
| `coop.joint.cp` | `FREE` | Archon track. What a partner order costs: `FREE`, `VANILLA_POOLS` (the allied command-point pool) or `MOD_LEDGER` (a pool the mod keeps). |
| `coop.jointCommand` | `false` | Archon track, experimental. `true` lets the player fighting a battle order the partner's ships from the tactical map. Read when each battle starts. |
| `coop.joint.doctrine` | none | The shared doctrine block on the Coop Options page, in its stored text form. Either player sets it there; editing the text by hand is not recommended. Empty means none. |
| `coop.partnerInventory` | `true` (needs Archon mode) | Archon track. `true` lets each of you look at the other's cargo and ships. The Coop Partner intel entry (Intel, Coop) lists your partner's fuel, supplies, crew, marines and cargo space, draws their cargo and ship icons, and says how long ago the cargo list came. Partner Exchange on the ability bar gains `View <partner>'s ships` (their fleet beside yours, with the game's ship tooltips) and `View <partner>'s cargo` (the game's cargo screen). Look only: these are copies, so nothing can be taken or changed from them; to move something, the owner sends it with Partner Exchange. Each game sends its cargo list when it changes (checked every five seconds) and every half minute, and its real ship loadouts even with Fight Alongside off. `false` sends neither. Takes effect within a few seconds. |
| `coop.guestSupportFleets` | `true` (needs Archon mode) | Archon track. `true` lets both of you call support fleets (0.98.5a's resupply fleets and task forces, from a colony with a military base or high command). The guest's call is carried out once, on the host's game, and costs only what the guest's own dialog charged. Every support fleet shows on both intel screens. Talk to one to give it orders: follow (it follows whichever of you said so), hold position, extend its time, or take its supplies, which sends it home. A task force joins battles the guest fights only with `coop.friendlyFleetsJoinGuestBattles` on. `false` leaves the guest's calls as before: they spawn nothing. Takes effect within a few seconds. |
| `coop.friendlyFleetsJoinGuestBattles` | `false` | Experimental, off until its in-game checks pass. `true` lets friendly host fleets near the guest (patrols, task forces, a support fleet) join a battle the guest fights, on the guest's game, the way they join the host's. When the guest's battle ends its result carries their losses and the host applies them to the real fleets once; until then the host holds those fleets where they were. `false` keeps every host fleet out of the guest's battles. Read when each battle starts. |

**Your preferences.** Local, never sent to your partner.

| Key | Default | Meaning |
|---|---|---|
| `coop.hud.disable` | `false` | `true` removes the co-op status line. Re-read while the game runs. |
| `coop.hudCorner` | `TR` | Which corner the status line sits in: `TR`, `TL`, `BR`, `BL`. Re-read while the game runs. |
| `coop.feedVerbosity` | `all` | How much of the co-op event feed is shown: `all`, `important`, `minimal`. No effect in this build. |
| `coop.partnerColor` | unset | Colour of your partner's presence marker. No effect in this build. |
| `coop.markKey` | `F10` | Which key writes a `COOP-MARK` line into both logs. An LWJGL key name (`F10`, `F12`, `HOME`); an unknown name is warned about in the log and falls back to `F10`. On a Mac, press fn with an F-key. Read once when the game loads. |
| `coop.listenKey` | `L` | Which key opens the copy of your partner's conversation (`coop.listenIn`) and closes it. An LWJGL key name (`L`, `F9`, `HOME`); an unknown name is warned about in the log and falls back to `L`. The key is only taken while your partner is in a conversation and you are on the map with nothing of your own open, so it does its usual job the rest of the time. Read once when the game loads. |
| `coop.followDistance` | `250` | How close Follow Partner keeps your fleet to your partner's, 100 to 2000 campaign units. |
| `coop.wallet.feedThreshold` | `10000` | With the shared wallet on, a change your partner makes of at least this many credits also posts a message-feed line saying who, how much and what for. `0` turns the lines off. The Coop Partner intel entry lists every change either way. Each player sets their own. |
| `coop.partner.hudLine` | `true` | `true` draws a second HUD line under the link line: where your partner is, what they are doing and how many ships they have. |
| `coop.partner.arrow` | `true` | `true` draws an arrow at the edge of the campaign view pointing at your partner when they are off screen. |
| `coop.partner.intel` | `true` | `true` lists a **Coop Partner** entry under Intel, Coop, and marks your partner on the sector map. |
| `coop.partner.notices` | `true` | `true` posts a feed line when your partner arrives in or leaves your star system. |

**One-shot and diagnostic keys.** These never appear in the shipped defaults file, and a value for
one of them in `data\config\coop_options.json` is skipped with a warning. Your own settings file is
not off limits to them: the launcher's setup and Settings windows write them there, and at the next
launch the mod republishes each one it finds as the matching `-D` system property, unless a real `-D`
for that key is already on the `vmparams` line, which still wins. Editing one in by hand works the
same way.

| Key | Default | Meaning |
|---|---|---|
| `coop.newGameSeed` | unset | The sector seed used for world generation. Set the same value on both PCs, for example `MN-1234567890123456789`. |
| `coop.sectorSize` | unset | `small` or `normal`. Omit for the panel default (`normal`). Must match. |
| `coop.sectorAge` | unset | `young`, `average`, `old` or `mixed`. Omit for the panel default (`mixed`). Must match. |
| `coop.adoptCampaignId` | `false` | Guest only. Overrides the seed lock and adopts the host's in-flight campaign id, at the cost of this save's progress. Struck from your settings file as soon as it has been published, so it applies to one launch and no other. |
| `coop.expectedCampaignId` | unset | The campaign id the invite is for. The mod says so when the save you load belongs to a different campaign or to none at all, and names the right one; it warns, never blocks. Struck from the file the same way. |
| `coop.allowGameVersionMismatch` | `false` | Lets the mod run on a Starsector other than the one it was built for. For testing a release candidate; nothing on that version is supported. |
| `coop.fullFidelityGuestSystem` | `true` | Kill switch for the full-fidelity guest-system driver. |
| `coop.ff.disable` | `false` | Forces the shared fast-forward lock unavailable. |
| `coop.clock.disable` | `false` | Turns off the clock reconciler and leaves calendar drift uncorrected. |
| `coop.debug.diagnostics` | `false` | Master switch for the dormant diagnostics: orbit dumps, dialog state, probes. |
| `coop.debug.bridge` | `0` | Port for the 127.0.0.1 agent bridge. `0` means no socket. The launcher writes it from the **Agent bridge** checkbox in Settings: unticked it is left out of the file, ticked with the port field at `0` it is `7801` on a host launch and `7802` on a guest one. |
| `coop.launcher.bridgeEnabled` | `false` | The **Agent bridge** checkbox, remembered between launches. The launcher reads it; the game does not. |
| `coop.launcher.bridgePort` | `0` | The port typed beside that checkbox, remembered between launches, `0` for the port that goes with the role. The launcher reads it; the game does not. |
| `coop.debug.wiretap` | `false` | Sampled message payloads plus per-type size histograms. |
| `coop.debug.wiretapSample` | `10` | With the wiretap on, log every Nth datagram per direction and type. |
| `coop.debug.frameProfile` | `false` | Per-frame pump profiler in the log. |
| `coop.debug.interactionDelayMs` | `0` | Makes the host hold every inbound interaction claim this many ms. A test instrument. |

Seed, size and age all feed the sector fingerprint the two games compare, so a difference in any of
them is caught at connect rather than discovered hours later. Setting host and guest properties on
the same install stops the game at startup with "Configure either host or guest coop startup
properties, not both".

The launcher's Settings window sets `coop.portMapping`, `coop.hudCorner`, `coop.markKey`,
`coop.reconnectGraceSeconds`, `coop.launcher.bridgeEnabled`, `coop.launcher.bridgePort`,
`coop.debug.bridge`, `coop.debug.wiretapSample`, `coop.debug.interactionDelayMs` and every Developer
flag checkbox. The Developer tab's checkboxes and spinners reach your settings file only when you
move them off their default; the General tab's four go in whatever you leave them at.
`coop.expectedCampaignId` is set by the host's **Campaign** drop-down and by the `cid` part of a
pasted invite, not by a field you can type into. `coop.password` and `coop.playerName` are Session
launcher fields. `coop.hud.disable`, `coop.maxGuests` and the session rules have no launcher field at all.

**Start over inside the host's campaign** is the Settings → Developer form of `coop.adoptCampaignId`, and
it is never remembered between launches: ticking it is one-shot consent for that single launch, and
it discards the guest's co-op progress. That is the same escape the dev scripts call `-AdoptCampaign`.
The rejoin path it exists for is the ordinary one: load the co-op autosave the mod wrote, not New
Game, because a fresh campaign on the same seed is refused while the host's campaign is in flight.

Cadences, gate semantics, the seed and campaign checks, combat auto-pause, host authority itself: not
options, and not going to become options. The shipped file names that list too, so you can tell a
missing setting from a deliberate one.
