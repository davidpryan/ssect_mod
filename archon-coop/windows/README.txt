Starsector co-op: setting up a Windows PC
=========================================

This pack holds the host's co-op mods, exactly as they run on the host's computer, and a script
that installs them. It is for Starsector 0.98.5a-RC9.

Before you start
  1. Install Starsector 0.98.5a-RC9, start it once and quit.
  2. If you and the host are in different houses, install Tailscale (https://tailscale.com/download),
     sign in, and accept the host's invitation to their tailnet.
  3. Ask the host for their address (on their Mac: coop-mac.sh address) and the session password,
     if they set one.

Set up
  1. Right-click the pack's zip and choose Extract All. Open the folder it made.
  2. Double-click coop-win.bat. If Windows asks whether to run it, press Run (or More info, then
     Run anyway).
  3. Answer the questions: press Enter to join (guest), type the host's address, then the password.
     If Windows asks for permission to change files in the Starsector folder, press Yes.
  4. Let it start Starsector. Press Play, then New Game and the last option, Continue (join coop
     host ...), or Load Game and your co-op save. In the co-op lobby press Ready.

When something goes wrong
  coop-win.bat check     shows what is installed and how this PC plays, changes nothing
  coop-win.bat logs      puts one zip on your Desktop; send it to the host
  coop-win.bat help      every command

The full guide is archon-coop/WINDOWS_QUICKSTART.md in github.com/whryan/ssect_mod.
