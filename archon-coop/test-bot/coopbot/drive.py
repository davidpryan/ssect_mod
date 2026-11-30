"""The semi-automated two-window test: the runner drives both games through the mod's in-game test bridge.

You start both games and load the campaign; the runner does the rest it can do from inside the games:
the lobby presses, the session check, Teleport to Partner, a test battle on the host, the guest joining
it and opening the battle view, the checks after the battle and the log collection. Around the battle it
checks what the two players share in the campaign (coopbot/campaign.py): the shared wallet, story points
and experience, Partner Exchange gifts, faction standing and bounties, a trade at a market in each game,
and a co-op save. Where only a person
can act (the deployment screen, flying), it says exactly what to do in which window and carries on as
soon as the game shows it was done.

Every step is written to report.md and report.json as it finishes, so a run that stops halfway still
leaves its evidence. Each game shows the run's current step on its own screen, and says "YOUR TURN" in
the window that needs the person. Both games take screenshots of their own frame at every step and every
few seconds of the battle (shots/, with shots/index.html to page through them). For jerkiness, a few
short motion bursts record every frame both games draw while a fleet flies (and while player 2 flies in
the battle view): bursts/, with bursts/index.html to play them back and the measurements beside them.
The whole report folder is zipped at the end for sending. Control never leaves the two Starsector games: the bridge is a
loopback socket inside the mod, the runner sends it only the verbs on the test list, and a screenshot is
the game reading back its own picture, never the screen.
"""

import base64
import binascii
import html
import json
import math
import os
import re
import select
import shutil
import sys
import time

from coopbot import buildcheck
from coopbot import burst as bursts
from coopbot.bridge import BridgeDown, BridgeRefused
from coopbot.campaign import CampaignSteps
from coopbot.util import say, write_json

PASS, FAIL, SKIP, WARN = "pass", "FAIL", "skipped", "warn"

# Seconds the session step gives the shared wallet to settle after the lobby releases.
SETTLE_SECONDS = 20.0
STEP_ORDER = ["preflight", "games", "connect", "session", "shared", "teleport", "motion", "battle", "join", "fly",
              "after", "trade", "save", "logs"]
# What each game's screen says the run is doing.
STEP_TITLES = {"preflight": "checking the setup", "games": "waiting for both campaigns",
               "connect": "connecting the two games", "session": "checking the shared session",
               "shared": "the shared wallet, story points, experience, gifts and standing",
               "trade": "a trade at a market in each game, and listening in", "save": "a co-op save",
               "motion": "recording the partner fleet on the move",
               "teleport": "Teleport to Partner", "battle": "a test battle on the host",
               "join": "the guest joins the battle", "fly": "flying in the battle",
               "after": "checks after the battle", "logs": "collecting the logs"}

# How far the runner moves the guest fleet from the host's before the teleport check: far enough that
# the partner is off screen at the usual zoom, so the teleport-before shot shows the partner arrow.
MOVEAWAY_DISTANCE = 7000
# Screenshots: the folder inside the report, how long a game gets to hand one over, and the default
# seconds between two battle shots.
SHOT_DIR = "shots"
SHOT_WAIT_SECONDS = 8.0
SHOT_EVERY_SECONDS = 5.0
SHOT_WIDTH = 1280
# Seconds a step's screenshot waits first, so a dialog that just opened or closed has finished fading.
SHOT_SETTLE_SECONDS = 0.8
# Seconds the battle-view shot waits for the guest's prompt to say the view is open.
VIEW_OPEN_WAIT = 5.0

# Motion bursts (coop.debug.CoopTestBurst): the folder, how long each records, pictures a second and
# their width, how far a fleet is sent so it is still flying at full speed when its burst ends, how
# long it gets to reach that speed, and how long after the battle view opens its burst starts.
BURST_DIR = "bursts"
BURST_SECONDS = 4.0
BURST_FPS = 15.0
BURST_WIDTH = 640
BURST_QUALITY = 0.6
BURST_FINISH_WAIT = 8.0
MOTION_DISTANCE = 6000
SPEED_UP_SECONDS = 2.5
VIEW_BURST_DELAY = 6.0
# The test battle's enemies deal this share of their damage, so the host's idle fleet lives through it.
ENEMY_DAMAGE = 0.15

# Options of the join prompt that are not ships (JoinBattleDialog).
JOIN_CONTROLS = ("More ships", "Not this battle", "Close", "Pick another ship", "Stop flying",
                 "Back to", "Fly it from here (battle view)", "Watch and fly")
VIEW_TEXT = {"view": "Fly it from here (battle view)", "stream": "Watch and fly"}

# Vanilla fleet encounter options, in the order the runner would press them to start the fight. It takes
# more than one: "Move in to engage" (ENGAGE) opens a second page whose button is "Continue"
# (CONTINUE_INTO_BATTLE), and an encounter that opens with text first has a "Continue" of its own
# (BEGIN_FLEET_ENCOUNTER_2, REINIT_CONTINUE). The first Mac run pressed ENGAGE only, so the person had to
# press Continue (FleetInteractionDialogPluginImpl.updatePreCombat).
ENGAGE_OPTIONS = ["ENGAGE", "CONTINUE_INTO_BATTLE", "FORCE_ENGAGE", "INITIATE_BATTLE", "BEGIN_FLEET_ENCOUNTER_2",
                  "REINIT_CONTINUE"]
# After the fight: options that close the encounter without opening the loot screen.
LEAVE_OPTIONS = ["LEAVE", "CONTINUE_LEAVE", "LET_THEM_GO"]
# The rest of vanilla's post-battle pages, in the order the runner presses them (FleetInteractionDialogPlugin-
# Impl.winningPath): the text after a victory, the ship recovery offer (declined: only when none of the
# host's own ships was lost, else the person decides), then "Pick through the wreckage", whose loot screen
# the runner closes without taking anything. Leave comes only when there is no loot.
AFTER_PRESSES = [(name, "pressed Leave") for name in LEAVE_OPTIONS] + [
    ("CONTINUE_FROM_VICTORY_TRIGGERS", "pressed Continue after the victory text"),
    ("RECOVERY_CONTINUE", "declined ship recovery (Continue)"),
    ("CONTINUE_LOOT", "opened the loot screen (Pick through the wreckage)"),
]
AFTER_CANDIDATES = ENGAGE_OPTIONS + LEAVE_OPTIONS + [
    "CONTINUE", "CONTINUE_LOOT", "CONTINUE_FROM_VICTORY_TRIGGERS", "RECOVERY_SELECT", "RECOVERY_CONTINUE",
    "PURSUE", "GO_TO_MAIN"]
ENCOUNTER_PLUGIN = "FleetInteractionDialogPluginImpl"
# The message-feed line that follows a "YOUR TURN" once the game shows it was done.
TURN_DONE = "Done, thanks: the run carries on by itself"
# What the person is asked when the runner cannot finish the post-battle screens: (text, short=...).
AFTER_TODO = {
    "recovery": ("one of your own ships was disabled: press Consider ship recovery and recover it, then Continue. "
                 "The runner closes the loot screen after that by itself",
                 "recover your disabled ship (Consider ship recovery), then Continue"),
    "recovery-unknown": ("this game's build does not say whether one of your own ships was disabled: press "
                         "Consider ship recovery, recover any ship of yours it lists, then Continue. The runner "
                         "closes the loot screen after that by itself",
                         "press Consider ship recovery and recover any ship of yours, then Continue"),
    "loot": ("close the loot screen (Escape or its close button); taking the loot or leaving it is fine",
             "close the loot screen (Escape)"),
    None: ("finish the post-battle screens: Continue to skip ship recovery, then Pick through the wreckage (or "
           "Leave) and close the loot screen with Escape",
           "finish the post-battle screens: Continue, then close the loot screen"),
}
# With auto-deploy, seconds the battle gets to show both fleets on the field before the person is asked.
AUTO_DEPLOY_WAIT = 15.0
# Tries at closing the loot screen before the runner asks the person to.
LOOT_CLOSE_TRIES = 2
# Seconds the runner presses through the host's encounter pages before it asks the person to.
ENGAGE_WAIT = 30.0


class Stop(Exception):
    """The person asked to stop (q)."""


class Console:
    """What the person sees and types. Non-blocking: a waiting step checks for 's' or 'q' each poll."""

    def __init__(self, out=None, stdin=None):
        self.out = out or sys.stdout
        self.stdin = stdin if stdin is not None else sys.stdin

    def line(self, text=""):
        stamp = time.strftime("%H:%M:%S")
        print(f"[{stamp}] {text}" if text else "", file=self.out, flush=True)

    def todo(self, window, text):
        """A thing only the person can do, set apart so it is not missed: which window first, then what."""
        print("", file=self.out)
        print(f"  >>> YOUR TURN {where_words(window)}: {text}", file=self.out)
        print("      (the run carries on by itself once the game shows it; type s + Enter to skip this step,"
              " q + Enter to stop)", file=self.out, flush=True)

    def key(self):
        """'s', 'q' or '' without waiting."""
        try:
            if not self.stdin.isatty():
                return ""
            ready, _, _ = select.select([self.stdin], [], [], 0)
        except (OSError, ValueError, AttributeError):
            return ""
        if not ready:
            return ""
        text = self.stdin.readline().strip().lower()
        return text[:1]


class Run(CampaignSteps):
    # The steps in order and what each game's screen calls them; a subclass (coopbot/fullrun.py) sets its own.
    step_order = STEP_ORDER
    step_titles = STEP_TITLES
    # How the run names itself on each game's screen and in the report.
    run_title = "Coop test run"
    # The test battle opens with both fleets deployed and no deployment screen (battle autoDeploy=true, a
    # full verb list build); the deploy request to the person is then only a fallback.
    auto_deploy = False

    def __init__(self, host, guest, out_dir, console=None, clock=time.monotonic, sleep=time.sleep,
                 fight_seconds=90.0, view="view", every=1.0, load_wait=900.0, connect_wait=180.0,
                 teleport=True, collect=None, apps=None, shots=True, shot_every=SHOT_EVERY_SECONDS,
                 shot_width=SHOT_WIDTH, zip_report=True, bursts=True, burst_seconds=BURST_SECONDS,
                 burst_fps=BURST_FPS, campaign=True):
        self.host = host
        self.guest = guest
        self.out_dir = out_dir
        self.console = console or Console()
        self.clock = clock
        self.sleep = sleep
        self.fight_seconds = float(fight_seconds)
        self.view = view
        self.every = every
        self.load_wait = load_wait
        self.connect_wait = connect_wait
        self.teleport_on = teleport
        self.collect = collect
        self.apps = apps or {}
        self.steps = []
        self.checks = []
        self.campaign_on = bool(campaign)
        self._campaign_why = "unasked"
        self.facts = {}
        self.started = time.strftime("%Y-%m-%d %H:%M:%S")
        self.shots_on = bool(shots)
        self.shot_every = max(1.0, float(shot_every))
        self.shot_width = int(shot_width)
        self.zip_on = bool(zip_report)
        self.shots = []
        self.bursts_on = bool(bursts)
        self.burst_seconds = max(1.0, min(15.0, float(burst_seconds)))
        self.burst_fps = max(0.0, min(30.0, float(burst_fps)))
        self.bursts = []
        self._no_burst = {}
        self._burst_due = None
        self.zip_path = None
        self.wanted = list(self.step_order)
        self._step = ""
        self._step_line = ""
        self._turn = None
        self._no_shot = {}
        self._no_notice = {}
        self._periodic_from = None
        self._next_periodic = None
        # Whether the games' mod is this checkout's (buildcheck.stale; tests swap it out).
        self.build_check = buildcheck.stale

    # ---- bookkeeping ------------------------------------------------------------------------------

    def record(self, name, status, detail, evidence=None):
        entry = {"step": name, "status": status, "detail": detail, "at": time.strftime("%H:%M:%S")}
        if evidence is not None:
            entry["evidence"] = evidence
        self.steps.append(entry)
        mark = {PASS: "PASS", FAIL: "FAIL", SKIP: "skip", WARN: "warn"}.get(status, status)
        self.console.line(f"{mark:<5} {name}: {detail}")
        self.write_report()
        return status

    def write_report(self):
        if not self.out_dir:
            return
        os.makedirs(self.out_dir, exist_ok=True)
        write_json(os.path.join(self.out_dir, "report.json"),
                   {"started": self.started, "steps": self.steps, "checks": self.checks, "facts": self.facts,
                    "shots": self.shots,
                    "bursts": [_burst_brief(b) for b in self.bursts],
                    "bridges": {"host": self.host.describe(), "guest": self.guest.describe()}})
        lines = [f"# {self.run_title}, {self.started}", "",
                 f"- host bridge: {self.host.describe()}", f"- guest bridge: {self.guest.describe()}", "",
                 "| Step | Result | Detail |", "| --- | --- | --- |"]
        for s in self.steps:
            detail = str(s["detail"]).replace("|", "/").replace("\n", " ")
            lines.append(f"| {s['step']} | {s['status']} | {detail} |")
        if self.checks:
            lines += ["", "## Campaign checks", "", "| Step | Check | Result | Detail |", "| --- | --- | --- | --- |"]
            for c in self.checks:
                detail = str(c["detail"]).replace("|", "/").replace("\n", " ")
                lines.append(f"| {c['step']} | {c['check']} | {c['status']} | {detail} |")
        if self.shots:
            saved = [s for s in self.shots if s.get("file")]
            lines += ["", f"## Screenshots ({len(saved)} saved, open {SHOT_DIR}/index.html to page through them)", ""]
            for s in self.shots:
                what = s.get("file") or f"not taken: {s.get('state')}, {s.get('error') or ''}".rstrip(", ")
                lines.append(f"- {s['n']:03d} {s['window']} {s['label']} ({s['step']}, {s['at']}): {what}")
        if self.bursts:
            lines += ["", f"## Motion bursts (open {BURST_DIR}/index.html to play them back)", ""]
            for b in self.bursts:
                lines.append(f"- {b['name']} ({b['about']}, {b['at']}):")
                for window, summary in b["windows"].items():
                    lines.append(f"  - {summary.get('line') or window}")
        with open(os.path.join(self.out_dir, "report.md"), "w", encoding="utf-8") as handle:
            handle.write("\n".join(lines) + "\n")
        if self.shots:
            write_shot_index(os.path.join(self.out_dir, SHOT_DIR), self.shots, self.started)
        if self.bursts:
            bursts.write_index(os.path.join(self.out_dir, BURST_DIR), self.bursts, self.started)

    def wait(self, check, timeout, describe=None):
        """Polls check() until it returns something truthy, the time runs out, or the person types s/q.
        Returns (value, why) with why in {"ok", "timeout", "skip"}. Prints describe() when it changes."""
        start = self.clock()
        shown = None
        value = None
        done = False
        try:
            while True:
                value = check()
                if value:
                    done = True
                    return value, "ok"
                if describe is not None:
                    text = describe()
                    if text and text != shown:
                        self.console.line("      " + text)
                        shown = text
                key = self.console.key()
                if key == "q":
                    raise Stop()
                if key == "s":
                    return value, "skip"
                if self.clock() - start >= timeout:
                    return value, "timeout"
                self._periodic_shot()
                self._scheduled_burst()
                self.sleep(self.every)
        finally:
            if self._turn is not None:
                # Whatever the person was asked to do is done (or skipped): back to the step's line. When it
                # is done, the window's message feed also says so, or its last line stays the old request.
                if done:
                    names = ("host", "guest") if self._turn == "both" else (self._turn,)
                    for b in self.bridges():
                        if b.name in names:
                            self._notice(b, TURN_DONE, turn=True)
                self._turn = None
                self._show_step_line()

    # ---- what the games show ----------------------------------------------------------------------

    def bridges(self):
        return (self.host, self.guest)

    def todo(self, window, text, short=None):
        """A thing only the person can do: in the Terminal, and on the screen of the window that needs it
        ("YOUR TURN in this window"), with the other window saying what the run waits on."""
        self.console.todo(window, text)
        line = short or text
        names = ("host", "guest") if window == "both" else (window,)
        for b in self.bridges():
            if b.name in names:
                self._notice(b, f"YOUR TURN in this window: {line}", turn=True)
            else:
                self._notice(b, f"Waiting on {where_words(window, short=True)}: {line}")
        self._turn = window

    def _announce(self, name):
        self._step = name
        steps = [s for s in self.step_order if s in self.wanted]
        title = self.step_titles.get(name, name)
        self._step_line = (f"{self.run_title}, step {steps.index(name) + 1} of {len(steps)}: {title}"
                           if name in steps else f"{self.run_title}: {title}")
        self._show_step_line()

    def _show_step_line(self):
        if self._step_line:
            for b in self.bridges():
                self._notice(b, self._step_line)

    def _notice(self, b, text, turn=False, ttl=None):
        """Best effort: a game on the title screen, or a build without the verb, simply shows nothing."""
        if b.name in self._no_notice:
            return
        args = {"text": text, "yourTurn": bool(turn)}
        if ttl:
            args["ttl"] = ttl
        data, why = b.poll("notice", timeout=min(b.timeout, 2.0), **args)
        if data is None and _missing_verb(why):
            self._no_notice[b.name] = why

    # ---- screenshots ------------------------------------------------------------------------------

    def shot(self, label, windows=("host", "guest"), settle=SHOT_SETTLE_SECONDS):
        """Has each named game take one picture of its own frame and saves it under shots/. Both are asked
        first and collected after, so the two pictures are of the same moment. A step's shot first waits
        `settle` seconds: the first run caught three screens halfway through a dialog's fade."""
        if not self.shots_on or not self.out_dir:
            return []
        if settle:
            self.sleep(settle)
        armed = []
        for b in self.bridges():
            if b.name not in windows or b.name in self._no_shot:
                continue
            data, why = b.poll("screenshot", timeout=min(b.timeout, 3.0), label=label, width=self.shot_width)
            if data is None:
                if _missing_verb(why):
                    self._no_shot[b.name] = why
                    self.console.line(f"      the {b.name} build takes no in-game screenshots ({why}); "
                                      "carrying on without them")
                continue
            armed.append((b, data.get("id")))
        return [self._collect_shot(b, shot_id, label) for b, shot_id in armed]

    def _collect_shot(self, b, shot_id, label):
        deadline = self.clock() + SHOT_WAIT_SECONDS
        data, why = None, None
        while True:
            data, why = b.poll("screenshotget", id=shot_id)
            if data and data.get("state") != "pending":
                break
            if self.clock() >= deadline:
                break
            self.sleep(0.2)
        data = data or {}
        n = len(self.shots) + 1
        entry = {"n": n, "window": b.name, "label": label, "step": self._step, "at": time.strftime("%H:%M:%S"),
                 "state": data.get("state") or "no answer", "where": data.get("where") or ""}
        raw = None
        if entry["state"] == "ready":
            try:
                raw = base64.b64decode(data.get("jpegBase64") or "", validate=True)
            except (ValueError, binascii.Error):
                raw = None
            if not raw:
                entry["state"] = "unreadable"
        if raw:
            name = f"{n:03d}-{b.name}-{file_label(label)}.jpg"
            folder = os.path.join(self.out_dir, SHOT_DIR)
            os.makedirs(folder, exist_ok=True)
            with open(os.path.join(folder, name), "wb") as handle:
                handle.write(raw)
            entry.update({"file": f"{SHOT_DIR}/{name}", "width": data.get("width"), "height": data.get("height"),
                          "bytes": len(raw)})
        else:
            entry["error"] = data.get("error") or why or ""
        self.shots.append(entry)
        return entry

    def _start_battle_shots(self):
        self._periodic_from = self.clock()
        self._next_periodic = self.clock() + self.shot_every

    def _stop_battle_shots(self):
        self._periodic_from = None
        self._next_periodic = None

    def _periodic_shot(self):
        if self._periodic_from is None or not self.shots_on:
            return
        now = self.clock()
        if now < self._next_periodic:
            return
        self._next_periodic = now + self.shot_every
        self.shot(f"battle-{int(now - self._periodic_from):03d}s", settle=0)

    # ---- motion bursts ----------------------------------------------------------------------------

    def burst(self, name, about, windows=("host", "guest")):
        """Has each named game record every frame for a few seconds (and a small picture every few frames),
        then fetches and saves it under bursts/<name>/<window>/ with its measurements. Both games start
        together, so their rows cover the same seconds. None when no game could record."""
        if not self.bursts_on or not self.out_dir:
            return None
        started = []
        for b in self.bridges():
            if b.name not in windows or b.name in self._no_burst:
                continue
            data, why = b.poll("burst", timeout=min(b.timeout, 3.0), label=name, seconds=self.burst_seconds,
                               fps=self.burst_fps, width=BURST_WIDTH, quality=BURST_QUALITY)
            if data is None:
                if _missing_verb(why):
                    self._no_burst[b.name] = why
                    self.console.line(f"      the {b.name} build records no motion bursts ({why}); carrying on "
                                      "without them")
                else:
                    self.console.line(f"      the {b.name} game could not start a burst: {why}")
                continue
            started.append(b)
        if not started:
            return None
        self.console.line(f"      recording every frame for {self.burst_seconds:g} s in "
                          f"{' and '.join(b.name for b in started)} ({name})")
        end = self.clock() + self.burst_seconds + 0.3
        while self.clock() < end:
            self.sleep(min(0.5, max(0.05, end - self.clock())))
        result = {"name": name, "about": about, "step": self._step, "at": time.strftime("%H:%M:%S"),
                  "dir": file_label(name), "windows": {}}
        for b in started:
            fetched = self._fetch_burst(b)
            folder = os.path.join(self.out_dir, BURST_DIR, result["dir"], b.name)
            result["windows"][b.name] = bursts.save(folder, b.name, fetched)
            self.console.line(f"      {result['windows'][b.name]['line']}")
        self.bursts.append(result)
        self.write_report()
        return result

    def _fetch_burst(self, b):
        """Every row, event and picture of b's burst, a page at a time."""
        deadline = self.clock() + BURST_FINISH_WAIT
        status, why = None, None
        while True:
            status, why = b.poll("burstget", maxShots=0, rowFrom=1 << 30, eventFrom=1 << 30)
            if status and status.get("state") != "recording":
                break
            if self.clock() >= deadline:
                # A window that stopped drawing (minimised, or a screen without the hook) never ends it.
                b.poll("burst", stop=True)
                status, why = b.poll("burstget", maxShots=0, rowFrom=1 << 30, eventFrom=1 << 30)
                break
            self.sleep(0.3)
        if not status:
            return {"error": why or "no answer", "rows": [], "events": [], "shots": []}
        rows, events, shots = [], [], []
        want = (status.get("rows") or 0, status.get("events") or 0, status.get("shots") or 0)
        error = None
        for _ in range(400):
            if len(rows) >= want[0] and len(events) >= want[1] and len(shots) >= want[2]:
                break
            page, why = b.poll("burstget", timeout=max(b.timeout, 10.0), rowFrom=len(rows), eventFrom=len(events),
                               shotFrom=len(shots), maxShots=8 if len(shots) < want[2] else 0)
            if not page:
                error = why or "no answer"
                break
            got = (page.get("rowList") or [], page.get("eventList") or [], page.get("shotList") or [])
            if not any(got):
                break
            rows += got[0]
            events += got[1]
            shots += got[2]
        out = {"status": status, "rows": rows, "events": events, "shots": shots}
        if error:
            out["error"] = error
        return out

    def _burst_support(self):
        """True when at least one game has the burst verbs; asks before any fleet is sent anywhere."""
        for b in self.bridges():
            if b.name in self._no_burst:
                continue
            data, why = b.poll("burstget", maxShots=0, rowFrom=1 << 30, eventFrom=1 << 30)
            if data is None and _missing_verb(why):
                self._no_burst[b.name] = why
        return len(self._no_burst) < 2

    def _schedule_host_screen_burst(self):
        """Without the battle view, one burst of the battle as the host's own game draws it."""
        if self.bursts_on and self.out_dir:
            self._burst_due = (self.clock() + VIEW_BURST_DELAY, "battle-host-screen",
                               "the battle on the host's own screen; player 2 flies there")

    def _speed_up(self):
        """Lets a fleet just sent off reach full speed before its burst."""
        end = self.clock() + SPEED_UP_SECONDS
        while self.clock() < end:
            self.sleep(min(0.5, max(0.05, end - self.clock())))

    def _scheduled_burst(self):
        if self._burst_due is None or self.clock() < self._burst_due[0]:
            return
        _, name, about = self._burst_due
        self._burst_due = None
        self.burst(name, about)

    # ---- the run ----------------------------------------------------------------------------------

    def run(self, steps=None):
        wanted = steps or self.step_order
        self.wanted = list(wanted)
        self.console.line(f"{self.run_title}. Report: {os.path.join(self.out_dir, 'report.md') if self.out_dir else '-'}")
        try:
            for name in self.step_order:
                if name not in wanted:
                    continue
                self._announce(name)
                status = getattr(self, "step_" + name)()
                if status == FAIL and name in ("preflight", "games", "connect"):
                    self.console.line("Stopping: the steps after this one need it to pass.")
                    break
        except Stop:
            self.record("stopped", SKIP, "stopped by you (q)")
        except KeyboardInterrupt:
            self.record("stopped", SKIP, "stopped by you (Ctrl+C)")
        finally:
            self._stop_battle_shots()
        if not any(s["step"] == "logs" for s in self.steps):
            try:
                self._announce("logs")
                self.step_logs()
            except Exception as ex:  # noqa: BLE001 - logs are best effort at the end
                self.console.line(f"could not collect logs: {ex}")
        failed = [s for s in self.steps if s["status"] == FAIL]
        passed = sum(s["status"] == PASS for s in self.steps)
        self.console.line("")
        self.console.line(f"Done: {passed} pass, {len(failed)} fail, "
                          f"{sum(s['status'] in (SKIP, WARN) for s in self.steps)} skipped or warned.")
        for b in self.bridges():
            self._notice(b, f"{self.run_title} finished: {passed} pass, {len(failed)} fail. The report is in the "
                            "runner's Terminal.", ttl=600)
        if self.out_dir:
            self.console.line(f"Report: {os.path.join(self.out_dir, 'report.md')}")
            saved = sum(1 for s in self.shots if s.get("file"))
            if saved:
                self.console.line(f"Screenshots: {saved} in {os.path.join(self.out_dir, SHOT_DIR)} "
                                  f"(open index.html there to page through them)")
            self.zip_path = self.zip_report()
            if self.zip_path:
                self.console.line(f"Zipped for sending: {self.zip_path}")
        return 1 if failed else 0

    def zip_report(self):
        """The whole report folder (report, logs, screenshots) as one zip beside it; None if off or it failed."""
        if not self.zip_on or not self.out_dir or not os.path.isdir(self.out_dir):
            return None
        parent, base = os.path.split(os.path.abspath(self.out_dir))
        try:
            return shutil.make_archive(os.path.join(parent, base), "zip", root_dir=parent, base_dir=base)
        except OSError as ex:
            self.console.line(f"could not zip the report folder: {ex}")
            return None

    # 1 ------------------------------------------------------------------------------------------------
    def step_preflight(self):
        problems = []
        basic = []
        for b in (self.host, self.guest):
            if not b.token:
                problems.append(f"{b.name} has no bridge token on its launch line")
            if b.verbs == "test":
                basic.append(b.name)
            elif b.verbs not in ("test,campaign",):
                problems.append(f"{b.name} bridge answers verbs={b.verbs}; the test lists are safer "
                                "(verbs=test,campaign)")
        if basic and self.campaign_on:
            problems.append(" and ".join(basic) + " answer only the test list (verbs=test), so the campaign checks "
                            "will be skipped; coop-mac.sh bridge both on adds them")
        if self.host.port == self.guest.port:
            return self.record("preflight", FAIL, f"both copies use bridge port {self.host.port}; "
                               "run coop-mac.sh bridge both on (host 7801, guest 7802)")
        if any("token" in p for p in problems):
            return self.record("preflight", FAIL, "; ".join(problems) + ". Run: coop-mac.sh bridge both on")
        return self.record("preflight", WARN if problems else PASS,
                           "; ".join(problems) or f"host on {self.host.port}, guest on {self.guest.port}, tokens set")

    # 2 ------------------------------------------------------------------------------------------------
    def step_games(self):
        hello = {}
        notes = {}

        def check():
            for b in (self.host, self.guest):
                data, why = b.poll("hello")
                if data and data.get("campaignLoaded"):
                    hello[b.name] = data
                    notes[b.name] = (f"{b.name}: campaign loaded, {data.get('role')}, "
                                     f"player {data.get('player') or '?'}")
                elif data:
                    hello.pop(b.name, None)
                    notes[b.name] = f"{b.name}: title screen or loading"
                elif b.name in hello:
                    # Loaded once and silent now: the connect step names why (a stopped window).
                    notes[b.name] = f"{b.name}: loaded, not answering right now"
                else:
                    notes[b.name] = f"{b.name}: {why}"
            return len(hello) == 2

        self.console.line("Waiting for both games to load the campaign.")
        self.todo("both", "start both games (coop-mac.sh launch both). In the HOST window press Play, then "
                          "Load Game and pick the co-op save (or New Game and the Continue option that says host). "
                          "Then do the same in the GUEST window (Continue says join). Click nothing else.")
        _, why = self.wait(check, self.load_wait, lambda: " | ".join(notes.get(n, "") for n in ("host", "guest")))
        if why != "ok":
            return self.record("games", FAIL if why == "timeout" else SKIP,
                               "both games did not load a campaign in time: " + " | ".join(notes.values()))
        self.facts["hello"] = hello
        problems = []
        if hello["host"].get("role") != "HOST":
            problems.append(f"the host copy plays as {hello['host'].get('role')} (coop-mac.sh role host host)")
        if hello["guest"].get("role") != "GUEST":
            problems.append(f"the guest copy plays as {hello['guest'].get('role')} (coop-mac.sh role guest guest)")
        if problems:
            return self.record("games", FAIL, "; ".join(problems), hello)
        old = self._old_build(hello)
        if old:
            self.shot("campaign-loaded")
            return self.record("games", WARN, old, hello)
        idle = [n for n, h in hello.items() if h.get("keepsRunningInBackground") is False]
        if idle:
            return self.record("games", WARN, "loaded, but " + ", ".join(idle) + " still idles when its window is in "
                               "the background (an old build?): click into that window if it stops answering", hello)
        self.shot("campaign-loaded")
        return self.record("games", PASS, "both campaigns loaded, roles right, both keep running in the background",
                           hello)

    def _old_build(self, hello):
        """Why the games' mod is not this checkout's, with what to do, or '' when it is (or cannot be told)."""
        seen = {}
        for name in ("host", "guest"):
            build = (hello.get(name) or {}).get("build") or ""
            try:
                why = self.build_check(build)
            except Exception:  # noqa: BLE001 - a check that cannot run says nothing
                why = None
            if why:
                seen.setdefault(why, []).append(name)
        if not seen:
            return ""
        text = "; ".join(f"{' and '.join(names)}: {why}" for why, names in seen.items())
        self.console.line("      " + text)
        self.console.line("      Quit both games, run coop-mac.sh install (after git pull it rebuilds the mod), then "
                          "start them again. The run goes on; checks the older build lacks come back skipped.")
        return (text + ". After git pull, run coop-mac.sh install before the run; checks the older build lacks "
                "come back skipped")

    # 3 ------------------------------------------------------------------------------------------------
    def step_connect(self):
        state = {"host": None, "guest": None, "hostErr": "", "guestErr": "", "pressed": set(),
                 "guestTcpSince": None, "hostSilentSince": None, "lobbyShot": False}

        def check():
            now = self.clock()
            for b in (self.host, self.guest):
                data, why = b.poll("connect")
                state[b.name] = data
                state[b.name + "Err"] = why or ""
            h, g = state["host"], state["guest"]
            if h is None:
                state["hostSilentSince"] = state["hostSilentSince"] or now
            else:
                state["hostSilentSince"] = None
            g_tcp = bool(g and (g.get("link") or {}).get("tcpConnected"))
            state["guestTcpSince"] = (state["guestTcpSince"] or now) if g_tcp else None
            if _past_lobby(h) and _past_lobby(g):
                return True
            if not state["lobbyShot"] and h and g and h.get("lobbyOpen") and g.get("lobbyOpen"):
                state["lobbyShot"] = True
                self.shot("lobby")
            if g and "ready" in (g.get("lobbyActions") or []) and "ready" not in state["pressed"]:
                if self._press_lobby(self.guest, "ready"):
                    state["pressed"].add("ready")
            if h and "start" in (h.get("lobbyActions") or []) and "start" not in state["pressed"]:
                if self._press_lobby(self.host, "start"):
                    state["pressed"].add("start")
            return False

        def describe():
            parts = []
            for name in ("host", "guest"):
                d = state[name]
                stage = (d.get("stage") if d else "no answer") or "?"
                if d and d.get("lobbyOpen") and stage != "lobby":
                    stage += ", lobby still open"
                parts.append(f"{name}: {stage}")
            stall = self._connect_stall(state)
            return " | ".join(parts) + (f"  <- {stall}" if stall else "")

        _, why = self.wait(check, self.connect_wait, describe)
        evidence = {"host": state["host"], "guest": state["guest"]}
        if why == "ok":
            self.shot("session-live")
            return self.record("connect", PASS, "both games are in one live session"
                               + (" (the runner pressed " + " and ".join(sorted(state["pressed"])) + ")"
                                  if state["pressed"] else ""), evidence)
        stall = self._connect_stall(state, force=True)
        return self.record("connect", FAIL if why == "timeout" else SKIP, stall, evidence)

    def _press_lobby(self, bridge, action):
        data, why = bridge.poll("lobby", press=action)
        if data and data.get("pressed"):
            self.console.line(f"      pressed {action} in the {bridge.name} lobby")
            return True
        return False

    def _connect_stall(self, state, force=False):
        """The likeliest reason the connect is stuck, or '' while it still looks like progress."""
        now = self.clock()
        h, g = state["host"], state["guest"]
        g_link = (g or {}).get("link") or {}
        h_link = (h or {}).get("link") or {}
        since = state.get("guestTcpSince")
        silent = state.get("hostSilentSince")
        if g and g_link.get("tcpConnected") and (h is None) and silent and now - silent >= 10:
            return ("the guest reached the host's port but the HOST game stopped answering: its window is not "
                    "running (Starsector idles a paused game whose window is in the background). This build "
                    "should prevent it; click once in the host window, and send the logs if it happens again")
        if g and g_link.get("tcpConnected") and h and not h_link.get("tcpConnected") and since and now - since >= 10:
            return ("the guest's connection is waiting in the host's accept queue and the host has not taken it: "
                    "the host game was not running its frames (the background idle). Click the host window once")
        if not force:
            return ""
        if h is None:
            return f"the host game does not answer: {state['hostErr']}"
        if g is None:
            return f"the guest game does not answer: {state['guestErr']}"
        if h.get("stage") == "host_not_listening":
            return "the host is not listening on its port: " + h.get("hint", "")
        if g.get("stage") == "guest_connecting":
            return (f"the guest never reached {g_link.get('connectHost')}:{g_link.get('connectPort')}; "
                    f"host stage {h.get('stage')}. Check both roles with coop-mac.sh check")
        if h.get("stage") == "lobby" or g.get("stage") == "lobby":
            return ("both reached the lobby but the session did not start; lobby buttons host "
                    f"{h.get('lobbyActions')}, guest {g.get('lobbyActions')}")
        return f"stuck at host {h.get('stage')} / guest {g.get('stage')}: {h.get('hint', '')}"

    # 4 ------------------------------------------------------------------------------------------------
    def step_session(self):
        # The shared wallet settles a few seconds after the lobby releases (the guest resyncs to the
        # host's pot; on the first Mac run that took 14 s), so a mismatch gets SETTLE_SECONDS to clear.
        seen = {}

        def check():
            seen.update(zip(("problems", "evidence", "summary"), self._session_view()))
            return not seen["problems"]

        _, how = self.wait(check, SETTLE_SECONDS,
                           lambda: ("waiting for: " + "; ".join(seen["problems"])) if seen.get("problems") else "")
        problems, evidence = seen.get("problems") or [], seen.get("evidence") or {}
        self.facts["session"] = evidence
        if how == "skip":
            return self.record("session", SKIP, "skipped by you", evidence)
        if problems:
            return self.record("session", WARN if len(problems) == 1 and "clocks" in problems[0] else FAIL,
                               "; ".join(problems), evidence)
        return self.record("session", PASS, seen["summary"], evidence)

    def _session_view(self):
        """(problems, evidence, summary) from both games' status and archon answers, read once."""
        hs, herr = self.host.poll("status")
        gs, gerr = self.guest.poll("status")
        if hs is None or gs is None:
            return [f"status did not answer: {herr or gerr}"], {}, ""
        ha, _ = self.host.poll("archon")
        ga, _ = self.guest.poll("archon")
        evidence = {"host": _brief_status(hs), "guest": _brief_status(gs),
                    "hostArchon": ha, "guestArchon": ga}
        problems = []
        if not hs.get("sessionActive") or not gs.get("sessionActive"):
            problems.append("a side does not report the session as active")
        still_lobby = [n for n, st in (("host", hs), ("guest", gs)) if st.get("sessionPlaying") is False]
        if still_lobby:
            problems.append("the lobby has not released on " + " and ".join(still_lobby)
                            + " (Ready and Start not pressed yet)")
        if hs.get("sessionId") and gs.get("sessionId") and hs.get("sessionId") != gs.get("sessionId"):
            problems.append(f"session ids differ ({hs.get('sessionId')} / {gs.get('sessionId')})")
        hd = (hs.get("clock") or {}).get("date")
        gd = (gs.get("clock") or {}).get("date")
        if hd and gd and hd != gd:
            problems.append(f"clocks differ: host {hd}, guest {gd} (a day apart can be timing; more is drift)")
        h_force = (ha or {}).get("inForce") or {}
        g_force = (ga or {}).get("inForce") or {}
        differ = sorted(k for k in set(h_force) | set(g_force) if h_force.get(k) != g_force.get(k))
        if ha and ga and differ:
            problems.append("rules in force differ between the games: " + ", ".join(differ))
        shared = h_force.get("coop.sharedTreasury")
        if ha and ga and shared and abs((ha.get("credits") or 0) - (ga.get("credits") or 0)) > 1:
            problems.append(f"shared treasury on but wallets differ: host {ha.get('credits')}, guest {ga.get('credits')}")
        mode = h_force.get("coop.archonMode")
        summary = (f"same session {hs.get('sessionId') or '?'}, date {hd}"
                   + (f", Archon mode {'on' if mode else 'off'}" if mode is not None else "")
                   + (f", joint command {ha.get('jointMode')}" if ha and ha.get('jointMode') else "")
                   + (f", wallets match ({ha.get('credits')})" if shared else ""))
        return problems, evidence, summary

    # 6 (after the teleport, which puts both fleets on one spot) --------------------------------------
    def step_motion(self):
        """Short bursts of every frame in both games while one fleet flies straight at full speed: the
        host watching the guest with Follow off, then with Follow on, then the guest watching the host.
        It measures; it does not judge, so it passes whenever the bursts came back."""
        if not self.bursts_on:
            return self.record("motion", SKIP, "turned off (--no-bursts)")
        if not self.out_dir:
            return self.record("motion", SKIP, "no report folder to save the bursts in")
        if not self._burst_support():
            return self.record("motion", SKIP, "these builds record no motion bursts: "
                               + "; ".join(f"{k}: {v}" for k, v in self._no_burst.items()))
        start = self._positions()
        if start is None:
            return self.record("motion", WARN, "could not read both fleets' positions, so no motion was recorded")
        self.host.poll("pause", on=False)
        for b in self.bridges():
            b.poll("ability", abilityId="coop_follow", on=False)
        notes = []
        taken = []
        host_at = start.get("host") or {}
        moved, why = self.guest.poll("moveaway", fromX=host_at.get("x") or 0, fromY=host_at.get("y") or 0,
                                     distance=MOTION_DISTANCE, travel=True)
        if not moved:
            return self.record("motion", SKIP if _missing_verb(why) else WARN,
                               f"the guest could not fly its fleet by itself ({why}), so no motion was recorded")
        if not moved.get("travel"):
            return self.record("motion", SKIP, "this build's moveaway jumps the fleet instead of flying it, so no "
                               "motion was recorded")
        self._speed_up()
        taken.append((self.burst("guest-flies", "the guest fleet flies straight; the host watches; Follow off"),
                      "host"))
        follow, why = self.host.poll("ability", abilityId="coop_follow", on=True)
        if follow is None:
            notes.append(f"the host could not turn Follow Partner on ({why})")
        else:
            self._speed_up()
            taken.append((self.burst("host-follows", "the guest fleet flies on; the host has Follow Partner on"),
                          "host"))
            self.host.poll("ability", abilityId="coop_follow", on=False)
        now = self._positions() or {}
        guest_at = now.get("guest") or {}
        moved, why = self.host.poll("moveaway", fromX=guest_at.get("x") or 0, fromY=guest_at.get("y") or 0,
                                    distance=MOTION_DISTANCE, travel=True)
        if moved:
            self._speed_up()
            taken.append((self.burst("host-flies", "the host fleet flies straight; the guest watches; Follow off"),
                          "guest"))
        else:
            notes.append(f"the host could not fly its fleet by itself ({why})")
        taken = [(b, watcher) for b, watcher in taken if b]
        if not taken:
            return self.record("motion", WARN, "no burst came back from either game" +
                               (": " + "; ".join(notes) if notes else ""))
        parts = []
        for b, watcher in taken:
            summary = b["windows"].get(watcher)
            parts.append(f"{b['name']}: " + (_watch_words(summary) if summary else f"nothing from the {watcher}"))
        detail = "; ".join(parts + notes) + f" (bursts in {BURST_DIR}/, play them in {BURST_DIR}/index.html)"
        return self.record("motion", WARN if notes else PASS, detail,
                           {"bursts": [_burst_brief(b) for b, _ in taken]})

    # 5 ------------------------------------------------------------------------------------------------
    def step_teleport(self):
        if not self.teleport_on:
            return self.record("teleport", SKIP, "turned off (--no-teleport)")
        before = self._positions()
        if before is None:
            return self.record("teleport", FAIL, "could not read both fleets' positions")
        if before["together"]:
            # A new game starts both fleets on the same spot (the first Mac run: 0 units apart), and a
            # jump between fleets already together proves nothing. The guest game moves its own fleet
            # away (moveaway); a build without that verb asks the person to.
            apart, how = self._move_apart(before)
            if not apart:
                return self.record("teleport", WARN if how == "timeout" else SKIP,
                                   "the fleets stayed together, so Teleport to Partner was not tested", before)
            before = apart
        self.shot("teleport-before")
        ui_apart = self._partner_line("apart", before)
        ga, _ = self.guest.poll("archon")
        button = ((ga or {}).get("abilities") or {}).get("coop_teleport") or {}
        if ga and not button.get("present"):
            return self.record("teleport", FAIL, "the guest has no Teleport to Partner button on its ability bar")
        if ga and button.get("usable") is False and not before["together"]:
            return self.record("teleport", WARN, "Teleport to Partner is not usable on the guest right now "
                               "(cooling down after an earlier jump, or in a jump already); skipped", button)
        data, why = self.guest.poll("ability", abilityId="coop_teleport")
        if data is None:
            return self.record("teleport", FAIL, f"the guest could not press Teleport to Partner: {why}")
        after, how = self.wait(lambda: (lambda p: p if p and p["together"] and p != before else None)(self._positions()),
                               20.0, lambda: "waiting for the guest fleet to land beside the host")
        final = after or self._positions() or {}
        evidence = {"before": before, "after": final, "press": data}
        self.shot("teleport-after")
        ui_together = self._partner_line("together", final) if final.get("together") else None
        if final.get("together"):
            detail = (f"the guest fleet is beside the host in {final.get('host', {}).get('locationId')} "
                      f"({final.get('distance'):.0f} units apart)")
            ui_failed = [row for row in (ui_apart, ui_together) if row and row[1] == FAIL]
            if ui_failed:
                return self.record("teleport", WARN, detail + "; but " + "; ".join(f"{n}: {d}" for n, _, d in ui_failed),
                                   evidence)
            return self.record("teleport", PASS, detail, evidence)
        return self.record("teleport", FAIL if how == "timeout" else SKIP,
                           f"the guest fleet did not land beside the host (distance {final.get('distance')}); "
                           "look for 'Coop teleport' lines in both logs", evidence)

    def _move_apart(self, before):
        """(positions once apart, why): the guest moves itself, or the person does it on an older build."""
        host_at = before.get("host") or {}
        moved, why = self.guest.poll("moveaway", fromX=host_at.get("x") or 0, fromY=host_at.get("y") or 0,
                                     distance=MOVEAWAY_DISTANCE)
        if moved:
            self.console.line(f"      moved the guest fleet {MOVEAWAY_DISTANCE} units away from the host "
                              "(the fleets started on one spot)")
        else:
            self.console.line(f"      the guest could not move its fleet by itself: {why}")
            self.todo("guest", "the fleets are on the same spot, so a jump would prove nothing. Move your fleet "
                      "away: click a spot on the map well away from the host's fleet. The runner presses "
                      "Teleport to Partner once the fleets are apart",
                      short="click a spot on the map well away from the host's fleet")
        return self.wait(lambda: (lambda p: p if p and not p["together"] else None)(self._positions()),
                         20.0 if moved else 120.0, lambda: "waiting for the guest fleet to move away from the host")

    def _positions(self):
        hs, _ = self.host.poll("status")
        gs, _ = self.guest.poll("status")
        if not hs or not gs:
            return None
        hf, gf = hs.get("playerFleet") or {}, gs.get("playerFleet") or {}
        same = hf.get("locationId") and hf.get("locationId") == gf.get("locationId")
        distance = math.hypot((hf.get("x") or 0) - (gf.get("x") or 0), (hf.get("y") or 0) - (gf.get("y") or 0)) \
            if same else float("inf")
        return {"host": hf, "guest": gf, "distance": distance, "together": bool(same and distance <= 1500)}

    # 7 ------------------------------------------------------------------------------------------------
    def step_battle(self):
        self.host.poll("cleanup")
        kill = self.fight_seconds
        # The enemies hit softly: the host's fleet sits idle, and in the first run it was wiped out and
        # respawned somewhere else, so every check after the battle looked at the wrong place.
        extra = {"autoDeploy": True} if self.auto_deploy else {}
        data, why = self.host.poll("battle", variants=["kite_Standard", "kite_Standard"],
                                   killEnemiesAfter=kill, endAfter=kill + 10, killPartnerShips=0, unpause=True,
                                   enemyDamage=ENEMY_DAMAGE, **extra)
        if data is None:
            if "open dialog" in (why or ""):
                why += " (a dialog is open on the host: the lobby, an encounter or a market screen)"
            return self.record("battle", FAIL, f"the host could not start the test battle: {why}")
        self.facts["battle"] = data
        self.console.line(f"      spawned {data.get('fleetId')} beside the host; the test script destroys the "
                          f"enemies {kill:.0f} s into the battle and ends it at {kill + 10:.0f} s")
        self.shot("encounter")
        self._engage_pressed = []
        in_combat, how = self.wait(lambda: self._press_engage(), ENGAGE_WAIT,
                                   lambda: "pressing through the host's encounter into the battle")
        if not in_combat and how == "timeout":
            self.todo("host", "press Move in to engage, then Continue, in the encounter dialog",
                      short="press Move in to engage, then Continue")
            in_combat, how = self.wait(lambda: (self.host.poll("combat")[0] or {}).get("inCombat"), 90.0,
                                       lambda: "waiting for the host's battle to start")
        if not in_combat:
            return self.record("battle", FAIL if how == "timeout" else SKIP,
                               "the host never entered the battle", data)
        self.facts["battleRan"] = True
        self.shot("deployment")
        self._start_battle_shots()
        auto = ""
        if self.auto_deploy:
            # Both fleets should be on the field already; the person deploys only if they are not.
            deployed, how = self.wait(self._deployed, AUTO_DEPLOY_WAIT, self._combat_line)
            report, _ = self.host.poll("combat")
            auto = (report or {}).get("autoDeploy") or "not reported by this build"
            if deployed and not deployed.get("ended"):
                self.shot("battle-start")
                how_deployed = ("both fleets deployed by themselves" if auto == "applied" else
                                "the fleets are deployed, though the game does not say the auto-deploy applied")
                return self.record("battle", PASS, f"battle running on the host, {how_deployed} (auto-deploy {auto}): "
                                   f"{self._combat_line()}", report)
            if how == "skip":
                return self.record("battle", SKIP, f"skipped by you (auto-deploy {auto})", report)
            self.console.line(f"      the fleets were not deployed by themselves (auto-deploy {auto}); asking the "
                              "person to deploy")
            auto = f" (auto-deploy {auto}, so the person deployed)"
        self.todo("host", "deploy your ships: pick them on the deployment screen and press Done/Deploy. The "
                  "runner starts the battle by itself (no need to press Space) and leaves the rest to the script",
                  short="deploy your ships and press Done; the battle then starts by itself")
        deployed, how = self.wait(self._deployed, 240.0, self._combat_line)
        report, _ = self.host.poll("combat")
        if deployed:
            self.shot("battle-start")
            return self.record("battle", PASS, f"battle running on the host{auto}: {self._combat_line()}", report)
        return self.record("battle", FAIL if how == "timeout" else SKIP,
                           f"the host's ships were not deployed{auto}: {self._combat_line()}", report)

    def _press_engage(self):
        """One poll of the host's encounter: presses the engage option on screen, if any. True once the host
        is in the battle; the encounter's pages are pressed one per poll until then."""
        options, _ = self.host.poll("dialog", candidates=AFTER_CANDIDATES)
        if not options or not options.get("open"):
            # In the battle (the dialog verb is refused there), or moved into it by a forced engagement.
            return (self.host.poll("combat")[0] or {}).get("inCombat")
        present = options.get("options") or []
        for name in ENGAGE_OPTIONS:
            if name in present:
                data, why = self.host.poll("dialog", select=name)
                if data:
                    self._engage_pressed.append(name)
                    self.console.line(f"      pressed {name} on the host's encounter")
                else:
                    self.console.line(f"      could not press {name} on the host's encounter: {why}")
                return None
        return None

    def _deployed(self):
        data, _ = self.host.poll("combat")
        if not data:
            return None
        if not data.get("inCombat"):
            return {"ended": True}
        return data if data.get("player", 0) > 0 and not data.get("deploymentDialog") else None

    def _combat_line(self):
        data, why = self.host.poll("combat")
        if not data:
            return f"host: {why}"
        if not data.get("inCombat"):
            return "host: battle over" + (f" ({data.get('lastRun')})" if data.get("lastRun") else "")
        elapsed = int(data.get("elapsed") or 0) // 10 * 10
        return (f"host t>={elapsed}s: own {data.get('player')}, allies {data.get('allies')}, "
                f"enemies {data.get('enemies')}, deployment screen {'up' if data.get('deploymentDialog') else 'closed'}"
                + (", player 2 flies a ship" if data.get("player2ShipId") else ""))

    # 8 ------------------------------------------------------------------------------------------------
    def step_join(self):
        if not self._host_in_combat():
            return self.record("join", SKIP, "no battle on the host to join")
        prompt, how = self.wait(lambda: self._join_dialog(), 60.0,
                                lambda: "waiting for the join prompt in the guest window")
        if not prompt:
            return self.record("join", FAIL if how == "timeout" else SKIP,
                               "the join prompt did not come up on the guest (look for 'Coop join' lines in both logs)")
        self.shot("join-prompt")
        ships = [o for o in prompt.get("options", []) if not o.startswith("(disabled)")
                 and not o.startswith(JOIN_CONTROLS)]
        if not ships:
            return self.record("join", FAIL, "the join prompt offers no ship to fly: " + "; ".join(prompt.get("options", [])),
                               prompt)
        pick = choose_ship(ships)
        data, why = self.guest.poll("press", text=press_text(pick, ships))
        if not data or not data.get("pressed"):
            return self.record("join", FAIL, f"could not press '{pick}' on the guest: {why}", prompt)
        self.console.line(f"      the guest asked to fly: {pick}")
        pick = pick.split(", hull ")[0]
        flying, how = self.wait(lambda: (lambda d: d if d and "(flying" in d.get("dialog", "") else None)(
            self.guest.poll("press")[0]), 40.0, lambda: "waiting for the host to hand the ship over")
        host_report, _ = self.host.poll("combat")
        p2 = (host_report or {}).get("player2ShipId") or ""
        evidence = {"picked": pick, "guestDialog": flying, "hostCombat": host_report}
        self.shot("join-flying")
        if flying and p2:
            return self.record("join", PASS, f"the guest flies {pick.replace('Fly ', '', 1)}; the host's player 2 has "
                               f"ship {p2}", evidence)
        if flying:
            return self.record("join", WARN, "the guest's prompt says it is flying, but the host did not report a "
                               "player 2 ship (Cooperative Combat not enabled on the host?)", evidence)
        return self.record("join", FAIL if how == "timeout" else SKIP,
                           "the host did not hand the ship over (look for 'Coop join' lines in the host log)", evidence)

    def _join_dialog(self):
        data, _ = self.guest.poll("press")
        if data and str(data.get("dialog", "")).startswith("Join battle"):
            return data
        return None

    def _host_in_combat(self):
        data, _ = self.host.poll("combat")
        return bool(data and data.get("inCombat"))

    # 9 ------------------------------------------------------------------------------------------------
    def step_fly(self):
        if self.view == "none":
            self.console.line("      not opening a view (--view none); waiting for the battle to end")
            self._schedule_host_screen_burst()
        elif not self._host_in_combat():
            return self.record("fly", SKIP, "the battle already ended")
        else:
            self._open_view(VIEW_TEXT[self.view])
        ended, how = self.wait(lambda: not self._host_in_combat() and (self.host.poll("status")[0] is not None),
                               self.fight_seconds + 240.0, self._combat_line)
        self._stop_battle_shots()
        self._burst_due = None
        if not ended:
            return self.record("fly", FAIL if how == "timeout" else SKIP,
                               f"the battle did not end in time: {self._combat_line()}")
        script, _ = self.host.poll("combatscript")
        return self.record("fly", PASS, "the battle ended" + (f": {script.get('lastRun')}" if script and
                                                              script.get("lastRun") else "") + self._fly_note(),
                           script)

    def _fly_note(self):
        """More for the fly step's line (who flew); the drive run says nothing more."""
        return ""

    def _open_view(self, text):
        """Opens the battle view (or stream) on the guest, or says where player 2 flies without one."""
        page, _ = self.guest.poll("press")
        offered = (page or {}).get("options")
        if offered is not None and text not in offered:
            other = next((t for t in VIEW_TEXT.values() if t != text and t in offered), None)
            if other:
                # One of the two is merged and the other not yet: fly with the one this build has.
                self.console.line(f"      this build has no '{text}' on the join prompt; using '{other}'")
                text = other
        if offered is not None and text not in offered:
            # A build without the battle view and stream: player 2 flies on the fighter's own screen.
            self.console.line(f"      this build has no '{text}' on the join prompt (no battle view or stream)")
            self.todo("host", "player 2 flies on the host's screen in this build: click into the HOST window and "
                      "fly with the player-2 keys the guest's join prompt names. The script ends the battle by itself",
                      short="player 2 flies here: use the player-2 keys from the guest's join prompt")
            self._schedule_host_screen_burst()
            return
        data, why = self.guest.poll("press", text=text)
        if not data or not data.get("pressed"):
            self.record("fly", WARN, f"could not open '{text}' on the guest: {why or (data or {}).get('options')}")
            return
        self.console.line(f"      opened '{text}' in the guest window")
        # The prompt's title says "(battle view open)" once the view is up; the first run's shot was
        # taken a frame too early and caught the prompt instead.
        if text == VIEW_TEXT["view"]:
            self.wait(lambda: "(battle view open)" in str((self.guest.poll("press")[0] or {}).get("dialog", "")),
                      VIEW_OPEN_WAIT)
        self.shot("battle-view")
        if self.bursts_on and self.out_dir:
            name = "battle-view" if text == VIEW_TEXT["view"] else "battle-stream"
            self._burst_due = (self.clock() + VIEW_BURST_DELAY, name,
                               "player 2 flies straight ahead in the guest's " +
                               ("battle view" if name == "battle-view" else "stream") +
                               "; the host records the same ship on its own battle screen")
            self.todo("guest", "fly the ship: first hold W to fly straight ahead at full speed for about 10 "
                      "seconds (the runner records that motion), then fly as you like: W A S D to move, the mouse "
                      "to aim, left button to fire, F for the ship system. Esc goes back to the list. The script "
                      "ends the battle by itself",
                      short="fly the ship: hold W for 10 s to fly straight (recording), then as you like")
            return
        self.todo("guest", "fly the ship for a bit: W A S D to move, the mouse to aim, left button to fire, F for "
                  "the ship system. Esc goes back to the list. The script ends the battle by itself",
                  short="fly the ship: W A S D, mouse to aim, left button fires, F ship system")

    # 10 -----------------------------------------------------------------------------------------------
    def step_after(self):
        # Only after a battle this run started: with none, any open dialog is something else (the
        # lobby, a market), and asking the person to close "post-battle screens" sends them looking
        # for one that is not there.
        no_battle = "battle" in getattr(self, "wanted", self.step_order) and not self.facts.get("battleRan")
        cleared = True
        self._after_done = []
        self._loot_tries = 0
        self._loot_opened = False
        if no_battle:
            self.console.line("      no battle ran, so there is no post-battle screen to close")
        else:
            self.shot("post-battle")
            result, how = self.wait(lambda: self._close_host_encounter(ask=True), 60.0,
                                    lambda: "closing the host's post-battle screens")
            cleared = result is True
            if not cleared:
                need = result.get("person") if isinstance(result, dict) else None
                self.todo("host", *AFTER_TODO.get(need, AFTER_TODO[None]))
                result, how = self.wait(lambda: self._close_host_encounter(ask=False), 180.0,
                                        lambda: "waiting for the host's post-battle screens to close")
                cleared = result is True
        self.host.poll("cleanup")
        hs, herr = self.host.poll("status")
        gs, gerr = self.guest.poll("status")
        join_left = self._join_dialog()
        self.shot("after")
        evidence = {"host": _brief_status(hs) if hs else herr, "guest": _brief_status(gs) if gs else gerr,
                    "guestJoinPromptStillOpen": bool(join_left), "postBattle": list(self._after_done)}
        problems = []
        if not hs or not hs.get("sessionActive"):
            problems.append("the host lost the session")
        if not gs or not gs.get("sessionActive"):
            problems.append("the guest lost the session")
        if join_left:
            problems.append("the join prompt is still open on the guest after the battle")
        if not cleared:
            problems.append("the host's post-battle dialog was left open")
        if problems:
            return self.record("after", FAIL, "; ".join(problems), evidence)
        if no_battle:
            return self.record("after", WARN, "no battle ran; both games are still in the session", evidence)
        done = f" The runner {', '.join(self._after_done)} on the host." if self._after_done else ""
        return self.record("after", PASS, "after the battle both games are still in the session and the guest's "
                           "join prompt is gone." + done, evidence)

    def _close_host_encounter(self, ask):
        """One press through the host's post-battle pages. True once the dialog is closed; with `ask`, a
        {"person": why} when only the person can go on (their own ships to recover, a loot screen that would
        not close); else None to poll again."""
        data, _ = self.host.poll("dialog", candidates=AFTER_CANDIDATES)
        if data is None:
            return None
        if not data.get("open"):
            return True
        present = data.get("options") or []
        post = data.get("postBattle")
        # A build that does not report its own losses (older than the runner's post-battle work) could have
        # lost a ship: the first Mac run's did, the runner declined recovery and the ship was gone for good.
        # Unknown counts as lost.
        lost = (post or {}).get("ownLost") if isinstance(post, dict) and "ownLost" in post else 1
        for name, said in AFTER_PRESSES:
            if name not in present:
                continue
            if name == "RECOVERY_CONTINUE" and lost:
                # Continue would lose the host's own disabled ships for good; recovering them is the
                # person's call (the recovery picker is not something the bridge drives).
                return {"person": "recovery" if isinstance(post, dict) and "ownLost" in post
                        else "recovery-unknown"} if ask else None
            got, why = self.host.poll("dialog", select=name)
            if got:
                self._after_done.append(said)
                if name == "CONTINUE_LOOT":
                    self._loot_opened = True
                self.console.line(f"      {said} on the host")
            else:
                self.console.line(f"      could not press {name} on the host: {why}")
            return None
        loot_up = data.get("hasOptions") is False or getattr(self, "_loot_opened", False)
        if loot_up and ENCOUNTER_PLUGIN in str(data.get("plugin", "")):
            # The encounter clears its options while its loot screen is up. Not every build reports that
            # (the first Mac run's answered hasOptions true there and the runner waited for the person),
            # so once the runner itself pressed "Pick through the wreckage", the next page is the loot
            # screen whatever hasOptions says.
            if self._loot_tries >= LOOT_CLOSE_TRIES:
                return {"person": "loot"} if ask else None
            self._loot_tries += 1
            got, why = self.host.poll("dialog", closeCore=True)
            if got and got.get("closedCore"):
                self._after_done.append("closed the loot screen, leaving the salvage")
                self.console.line("      closed the loot screen on the host, leaving the salvage")
            else:
                self.console.line(f"      could not close the loot screen on the host: {why}")
        return None

    # 11 -----------------------------------------------------------------------------------------------
    def step_logs(self):
        if self.collect is None:
            return self.record("logs", SKIP, "no log collector")
        try:
            folder, problems = self.collect()
        except Exception as ex:  # noqa: BLE001
            return self.record("logs", WARN, f"could not collect the logs: {ex}")
        detail = f"logs and recordings copied to {folder}"
        if problems:
            detail += "; problem lines: " + ", ".join(f"{k} {v}" for k, v in problems.items())
        paired = self._paired_save(folder)
        if paired:
            detail += f"; guest paired save: {paired[1]}"
        return self.record("logs", WARN if paired and paired[1] == FAIL else PASS, detail,
                           {"folder": folder, "problems": problems})


def where_words(window, short=False):
    """'in the GUEST window' / 'in BOTH windows' (short: 'the GUEST window' / 'both windows')."""
    if window == "both":
        return "both windows" if short else "in BOTH windows"
    return f"the {window.upper()} window" if short else f"in the {window.upper()} window"


def _watch_words(summary):
    """What the watching game saw of the partner fleet, in a few words for the step's line."""
    track = (summary.get("tracks") or {}).get("mirror")
    timing = summary.get("timing") or {}
    bits = [f"the {summary['window']} drew {timing.get('fps')} fps"]
    if track:
        bits.append(f"the partner fleet {track['jerkFrames']} of {track['frames']} frames off a smooth path "
                    f"(worst {track['offMaxPx']} px)")
    tl = summary.get("timeline")
    if tl:
        bits.append(f"coasting {tl['coastingFrames']} frames")
    return ", ".join(bits)


def _burst_brief(b):
    """A burst for report.json: its name and each game's measurements, without the picture list."""
    return {"name": b["name"], "about": b["about"], "step": b["step"], "at": b["at"], "dir": f"{BURST_DIR}/{b['dir']}",
            "windows": {w: {k: v for k, v in s.items() if k != "pictures"} for w, s in b["windows"].items()}}


def _missing_verb(why):
    """The game's build does not have this verb (older than the runner), as opposed to a passing refusal."""
    return bool(why) and ("unknown command" in why or "is not allowed here" in why)


def file_label(label):
    """A label as part of a file name: letters, digits, '-' and '_' only."""
    return re.sub(r"[^A-Za-z0-9_-]+", "-", str(label)).strip("-")[:60] or "shot"


def write_shot_index(folder, shots, started):
    """shots/index.html: every screenshot in order, captioned, to page through in a browser."""
    os.makedirs(folder, exist_ok=True)
    rows = []
    for s in shots:
        caption = html.escape(f"{s['n']:03d} {s['window'].upper()} - {s['label']} - step {s['step']} - {s['at']}")
        if s.get("file"):
            name = html.escape(os.path.basename(s["file"]))
            size = f"{s.get('width')}x{s.get('height')}" if s.get("width") else ""
            rows.append(f'<figure id="s{s["n"]}"><a href="{name}"><img src="{name}" loading="lazy" alt="{caption}"></a>'
                        f'<figcaption>{caption} <span>{html.escape(size)} {html.escape(s.get("where") or "")}</span>'
                        f'</figcaption></figure>')
        else:
            why = html.escape(f"{s.get('state')}: {s.get('error') or ''}")
            rows.append(f'<figure class="miss" id="s{s["n"]}"><div>not taken ({why})</div>'
                        f'<figcaption>{caption}</figcaption></figure>')
    page = ("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
            f"<title>Coop test screenshots</title><style>"
            "body{margin:0;padding:16px;background:#111418;color:#d8dde3;font:14px -apple-system,Helvetica,Arial,sans-serif}"
            "h1{font-size:18px;margin:0 0 12px}"
            "main{display:grid;grid-template-columns:repeat(auto-fill,minmax(420px,1fr));gap:14px}"
            "figure{margin:0;background:#1b2027;border-radius:6px;overflow:hidden}"
            "img{display:block;width:100%;height:auto}"
            "figcaption{padding:6px 8px;font-size:12px}figcaption span{color:#8a96a3}"
            ".miss div{padding:40px 8px;color:#e0a060;text-align:center}"
            ".note{color:#8a96a3;margin:0 0 12px}"
            "</style></head><body>"
            f"<h1>Coop test run {html.escape(started)}: {sum(1 for s in shots if s.get('file'))} screenshots</h1>"
            "<p class=\"note\">The host's battle shots show the battle without the game's own battle HUD and "
            "deployment screen: the game draws those after every mod has drawn, so a mod cannot picture them.</p>"
            "<main>" + "".join(rows) + "</main></body></html>\n")
    with open(os.path.join(folder, "index.html"), "w", encoding="utf-8") as handle:
        handle.write(page)


def _past_lobby(connect):
    """A side's `connect` answer says the session is playing: live stage and no lobby on screen.

    The lobby check is not redundant. The first Mac run's build called the session live at the
    handshake, while the lobby still waited for Ready and Start, so the runner never pressed them.
    """
    return bool(connect and connect.get("stage") == "session_live" and not connect.get("lobbyOpen"))


def choose_ship(ships):
    """The guest's own ship already on the field, else its own from reserve, else the first offered."""
    for want in (lambda o: o.startswith("Fly ") and "your ship" in o, lambda o: "your ship" in o):
        for option in ships:
            if want(option):
                return option
    return ships[0]


def press_text(option, ships):
    """What to send to press `option`: its name without the hull percentage, which changes as the ship takes
    damage and redraws the list; the whole label when that would match another ship too."""
    short = option.split(", hull ")[0].split(", from reserve")[0]
    clashes = [o for o in ships if o.lower().startswith(short.lower())]
    return short if len(clashes) == 1 else option


def _brief_status(status):
    if not status:
        return status
    return {"role": status.get("role"), "sessionActive": status.get("sessionActive"),
            "sessionId": status.get("sessionId"), "paused": status.get("paused"),
            "date": (status.get("clock") or {}).get("date"), "fleet": status.get("playerFleet")}


def parse_steps(text, order=None):
    """'connect,battle-after' -> the named steps, a-b meaning every step from a to b (of `order`, default
    the drive run's)."""
    order = list(order or STEP_ORDER)
    if not text:
        return list(order)
    out = []
    for part in text.split(","):
        part = part.strip()
        if not part:
            continue
        if "-" in part:
            a, b = (p.strip() for p in part.split("-", 1))
            if a not in order or b not in order:
                raise ValueError(f"unknown step in '{part}' (steps: {', '.join(order)})")
            out += order[order.index(a):order.index(b) + 1]
        elif part in order:
            out.append(part)
        else:
            raise ValueError(f"unknown step '{part}' (steps: {', '.join(order)})")
    return out


def dump(value):
    return json.dumps(value, indent=2, sort_keys=True)


def say_bridges(host, guest):
    say(host.describe())
    say(guest.describe())
