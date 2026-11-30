"""coopbot: checks, recordings and logs for a two-copy coop test, and the semi-automated test run.

  coopbot drive      run the semi-automated test through the mod's in-game test bridge (both games)
  coopbot full       the expanded run on a test campaign: drive plus seeding, rule-off, refit, auto-deploy
  coopbot burst      record every frame both games draw for a few seconds, to measure jerkiness
  coopbot bridge     send one bridge command to one game and print the answer (for a look by hand)
  coopbot doctor     are both copies set up the same way (mods, classpath, roles, self-test switch)
  coopbot analyze    grade a session from both copies' self-test recordings and logs
  coopbot checklist  walk through the test plan row by row, with the files' verdict for each row
  coopbot logs       problem lines in both logs
  coopbot runs       the self-test recordings each copy has
  coopbot collect    copy both copies' recordings and logs into one folder to send back
  coopbot review     per-issue findings from the two `coop-mac.sh logs` zips of a two-Mac session
"""

import argparse
import base64
import json
import os
import shutil
import sys
import time

from coopbot import __version__, analyze, bridge, buildcheck, checklist, doctor, drive, logscan, report, review, selftest
from coopbot.util import BotError, say, stamp
from coopbot import fullrun

RUN_MARKER = " on: writing saves/common/coop_selftest_"
GAME_START = "Starting Starsector"


def _add_copies(parser):
    parser.add_argument("--host", default=doctor.HOST_APP,
                        help=f"host copy: an app, an install folder or a folder of sent files (default {doctor.HOST_APP})")
    parser.add_argument("--guest", default=doctor.GUEST_APP,
                        help=f"guest copy, the same kinds of path (default {doctor.GUEST_APP})")
    parser.add_argument("--host-log", help="the host's starsector.log, when it is not where the copy keeps it")
    parser.add_argument("--guest-log", help="the guest's starsector.log")


def _out(args, prefix):
    base = args.out or os.path.join(os.getcwd(), "coopbot-reports")
    return os.path.join(base, f"{prefix}-{stamp()}")


def _read_lines(path):
    if not path or not os.path.isfile(path):
        return None
    with open(path, encoding="utf-8", errors="replace") as handle:
        return handle.read().splitlines()


def log_for_run(lines, run_id):
    """The part of a log that belongs to one recording: from its game start (or, after a reload in the
    same launch, its own first line) to the next recording or launch. All of it when the run is not in
    the log."""
    if lines is None or not run_id:
        return lines
    marker = f"coop_selftest_{run_id}_0"
    starts = [i for i, line in enumerate(lines) if marker in line and RUN_MARKER in line]
    if not starts:
        return lines
    at = starts[-1]
    begin = 0
    for i in range(at - 1, -1, -1):
        if GAME_START in lines[i]:
            begin = i
            break
        if RUN_MARKER in lines[i]:
            begin = at   # a reload in the same launch: what came before belongs to the earlier run
            break
    end = len(lines)
    for i in range(at + 1, len(lines)):
        if RUN_MARKER in lines[i] or GAME_START in lines[i]:
            end = i
            break
    return lines[begin:end]


def not_found(missing):
    """Why analyze has nothing to read: where it looked, what it found nearby, what the log says."""
    out = []
    for name, copy in missing:
        out.append(f"No {name} recording. Looked in:")
        out += [f"  {folder}{'' if os.path.isdir(folder) else ' (no such folder)'}"
                for folder in (copy.looked or [copy.common or copy.path])]
        nearby = doctor.find_recordings(copy.path) if copy.path and os.path.isdir(copy.path) else []
        nearby = [p for p in nearby if os.path.dirname(p) not in (copy.looked or [copy.common])]
        if nearby:
            out.append(f"  Recordings elsewhere in {copy.path}:")
            out += [f"    {p}" for p in nearby[:6]]
            out.append(f"  Analyze those with --{name} {os.path.dirname(nearby[0])}")
        lines = _read_lines(copy.log)
        if lines is None:
            out.append(f"  No log at {copy.log} (pass --{name}-log)")
        else:
            said = [line.strip() for line in lines if "Coop selftest " in line][-3:]
            out += [f"  log: {line[:200]}" for line in said] or [
                f"  {copy.log} has no 'Coop selftest' line: was -Dcoop.selftest on the launch line "
                "(coop-mac.sh selftest APP record), was a campaign loaded, and was the mod reinstalled "
                "after the recorder was added (coop-mac.sh install)?"]
    out.append("Turn the recorder on with coop-mac.sh selftest APP record (it adds -Dcoop.selftest=record), "
               "load a campaign in both copies, play, then run analyze again. Or point --host and --guest at "
               "the folders that hold the coop_selftest files.")
    return "\n".join(out)


# ---- commands -----------------------------------------------------------------------------------

def cmd_doctor(args):
    host, guest, pair = doctor.run(args.host, args.guest, args.host_log, args.guest_log)
    if args.json:
        print(json.dumps(doctor.as_json(host, guest, pair), indent=2))
    else:
        say(doctor.text(host, guest, pair))
    bad = [f for f in host.findings + (guest.findings if guest else []) + pair if f["status"] == doctor.FAIL]
    return 1 if bad else 0


def cmd_buildcheck(args):
    say(buildcheck.check_installed(args.installed, args.copy))
    return 0


def cmd_analyze(args):
    host_copy = doctor.locate("host", args.host, args.host_log)
    guest_copy = doctor.locate("guest", args.guest, args.guest_log)
    host, guest = None, None
    host_dir = host_copy.common if host_copy.common and os.path.isdir(host_copy.common) else None
    guest_dir = guest_copy.common if guest_copy.common and os.path.isdir(guest_copy.common) else None
    if host_dir:
        host, guest = selftest.pair(host_dir, guest_dir, args.host_run, args.guest_run)
    elif guest_dir:
        guest = selftest.load(guest_dir, run_id=args.guest_run, role=None if args.guest_run else "GUEST")
    missing = [(name, c) for name, t, c in (("host", host, host_copy), ("guest", guest, guest_copy)) if t is None]
    if missing:
        raise BotError(not_found(missing))
    host_lines = log_for_run(_read_lines(host_copy.log), host.run_id)
    guest_lines = log_for_run(_read_lines(guest_copy.log), guest.run_id)
    host_runs = [t for t in selftest.load_all(host.folder) if t.role in ("HOST", "")]
    host_runs = [t for t in host_runs if int(t.run_id) <= int(host.run_id)]
    checks = analyze.analyze(host, guest, host_lines, guest_lines, host_runs=host_runs)
    built = report.build(host, guest, checks, host_lines, guest_lines,
                         sources={"hostLog": host_copy.log, "guestLog": guest_copy.log,
                                  "hostFiles": host.files, "guestFiles": guest.files})
    directory = _out(args, "analysis")
    path = report.write(directory, built)
    if not args.quiet:
        say(host.describe())
        say(guest.describe())
        say("")
        for check in checks:
            say(f"  {check['status']:<8} {check['name']:<12} {check['detail'][:160]}")
        say("")
    counts = built["counts"]
    say(f"{counts.get(analyze.PASS, 0)} pass, {counts.get(analyze.FAIL, 0)} fail, "
        f"{counts.get(analyze.NOT_SEEN, 0)} not seen. Report: {path}")
    return 1 if counts.get(analyze.FAIL) else 0


def cmd_checklist(args):
    host_copy = doctor.locate("host", args.host, args.host_log)
    guest_copy = doctor.locate("guest", args.guest, args.guest_log)
    plan_path = checklist.find_plan(args.plan)
    with open(plan_path, encoding="utf-8", errors="replace") as handle:
        rows = checklist.pick_rows(checklist.parse_plan(handle.read()), args.rows)
    if not rows:
        raise BotError(f"No plan rows to walk through in {plan_path} (rows {args.rows or 'all'}).")
    sources = checklist.Sources(host_copy.log, guest_copy.log, host_copy.common, guest_copy.common, args.repo)
    for name, copy in (("host", host_copy), ("guest", guest_copy)):
        if not copy.log or not os.path.isfile(copy.log):
            say(f"note: no {name} log at {copy.log}; that side's log lines will not count")
        if not copy.common or not selftest.runs(copy.common):
            say(f"note: no self-test recording yet for the {name} in {copy.common}; rows that need one get eyes only")
    base = _out(args, "checklist")
    os.makedirs(os.path.dirname(base), exist_ok=True)
    meta = {"started": time.strftime("%Y-%m-%d %H:%M:%S"), "host": host_copy.path, "guest": guest_copy.path}
    checklist.run(rows, sources, base, plan_path, meta, wait_timeout=args.wait)
    return 0


def cmd_logs(args):
    paths = [("host", doctor.locate("host", args.host, args.host_log).log),
             ("guest", doctor.locate("guest", args.guest, args.guest_log).log)]
    paths += [(os.path.basename(p), p) for p in args.files]
    found_any = False
    for name, path in paths:
        lines = _read_lines(path)
        if lines is None:
            say(f"== {name}: no log at {path}")
            continue
        found_any = True
        summary = logscan.summarize(lines)
        say(f"== {name}: {path} ({summary['lines']} lines, session up: {summary['sessionUp']})")
        for item in summary["problems"][: args.limit]:
            say(f"  {item['kind']}: {item['line'][:220]}")
            for frame in item["context"][:4]:
                say(f"      {frame.strip()[:160]}")
        if not summary["problems"]:
            say("  no problem lines")
    return 0 if found_any else 1


def cmd_runs(args):
    for name in ("host", "guest"):
        copy = doctor.locate(name, getattr(args, name), getattr(args, f"{name}_log"))
        say(f"== {name}: {copy.common}")
        if not copy.common or not os.path.isdir(copy.common):
            say("  no saves/common folder")
            continue
        timelines = selftest.load_all(copy.common)
        if not timelines:
            say("  no recordings")
        for timeline in timelines:
            when = time.strftime("%Y-%m-%d %H:%M", time.localtime(int(timeline.run_id) / 1000))
            say(f"  {when}  {timeline.describe()}")
    return 0


def _save_record_shot(source, target):
    """Record mode's screenshot (base64 JPEG text, coop_rec_<run>_<n>.jpg.b64.data) as a .jpg in
    target/record-shots. False when the file is not one or does not decode."""
    name = os.path.basename(source)
    if not name.endswith(".jpg.b64.data"):
        return False
    try:
        with open(source, "r", encoding="ascii", errors="ignore") as handle:
            data = base64.b64decode("".join(handle.read().split()), validate=False)
    except (OSError, ValueError):
        return False
    if not data.startswith(b"\xff\xd8"):
        return False
    folder = os.path.join(target, "record-shots")
    os.makedirs(folder, exist_ok=True)
    out = os.path.join(folder, name[:-len(".b64.data")])
    with open(out, "wb") as handle:
        handle.write(data)
    shutil.copystat(source, out)
    return True


def collect_into(directory, host, guest, host_log=None, guest_log=None):
    """Copies both copies' logs and recordings into directory/host and directory/guest. Returns the count."""
    copied = 0
    for name, path, log in (("host", host, host_log), ("guest", guest, guest_log)):
        copy = doctor.locate(name, path, log)
        target = os.path.join(directory, name)
        os.makedirs(target, exist_ok=True)
        if copy.log and os.path.isfile(copy.log):
            shutil.copy2(copy.log, os.path.join(target, "starsector.log"))
            copied += 1
            # Older rolled logs (starsector.log.1, ...): record mode's debug logging fills one fast.
            folder, base = os.path.split(copy.log)
            for rolled in sorted(os.listdir(folder)):
                if rolled.startswith(base + ".") and rolled[len(base) + 1:].isdigit():
                    shutil.copy2(os.path.join(folder, rolled), os.path.join(target, "starsector.log." + rolled[len(base) + 1:]))
                    copied += 1
        if copy.common and os.path.isdir(copy.common):
            for path in sorted(os.listdir(copy.common)):
                # The recordings, the options, and the battle view check's report (coop_viewcheck).
                if path.startswith(("coop_selftest_", "coop_options", "coop_viewcheck")):
                    shutil.copy2(os.path.join(copy.common, path), os.path.join(target, path))
                    copied += 1
                elif path.startswith("coop_rec_") and _save_record_shot(os.path.join(copy.common, path), target):
                    copied += 1
    return copied


def cmd_collect(args):
    directory = _out(args, "collected")
    copied = collect_into(directory, args.host, args.guest, args.host_log, args.guest_log)
    say(f"Copied {copied} file(s) into {directory}. Analyze them anywhere with:\n"
        f"  coopbot analyze --host {directory}/host --guest {directory}/guest")
    return 0 if copied else 1


def cmd_review(args):
    try:
        text, data = review.review(args.zips, at=args.at, zone=args.utc_offset, show=args.show)
    except (ValueError, OSError) as ex:
        raise BotError(str(ex))
    say(text)
    if args.out:
        os.makedirs(args.out, exist_ok=True)
        with open(os.path.join(args.out, "review.txt"), "w", encoding="utf-8") as handle:
            handle.write(text + "\n")
        review.write_json(os.path.join(args.out, "review.json"), data)
        say(f"Wrote review.txt and review.json into {args.out} (keep them out of the checkout: they quote the logs)")
    return 0 if data["sides"] else 1


def _drive_collector(directory, args):
    """For the run's last step: copy both logs next to the report and count each log's problem lines."""
    def collect():
        folder = os.path.join(directory, "logs")
        collect_into(folder, args.host, args.guest, args.host_log, args.guest_log)
        problems = {}
        for name in ("host", "guest"):
            lines = _read_lines(os.path.join(folder, name, "starsector.log"))
            if lines is None:
                problems[name] = "no log"
                continue
            # Only this launch: from the last game start on.
            starts = [i for i, line in enumerate(lines) if GAME_START in line]
            summary = logscan.summarize(lines[starts[-1]:] if starts else lines)
            problems[name] = len(summary["problems"])
        return folder, problems
    return collect


def _run_options(args, directory):
    """The options drive and full share, as Run keyword arguments."""
    return dict(fight_seconds=args.fight_seconds, view=args.view, load_wait=args.load_wait,
                connect_wait=args.connect_wait, teleport=not args.no_teleport,
                collect=_drive_collector(directory, args), shots=not args.no_shots, shot_every=args.shot_every,
                zip_report=not args.no_zip, bursts=not args.no_bursts, burst_seconds=args.burst_seconds,
                burst_fps=args.burst_fps, campaign=not args.no_campaign)


def cmd_drive(args):
    host = bridge.from_app("host", args.host, timeout=args.timeout)
    guest = bridge.from_app("guest", args.guest, timeout=args.timeout)
    try:
        steps = drive.parse_steps(args.steps)
    except ValueError as ex:
        raise BotError(str(ex))
    directory = _out(args, "drive")
    run = drive.Run(host, guest, directory, **_run_options(args, directory))
    return run.run(steps)


def cmd_full(args):
    try:
        steps = drive.parse_steps(args.steps, fullrun.FULL_STEP_ORDER)
    except ValueError as ex:
        raise BotError(str(ex))
    if not 0 <= args.seed_credits <= fullrun.MAX_SEED_CREDITS:
        raise BotError(f"--seed-credits must be 0 to {fullrun.MAX_SEED_CREDITS} (the game's limit for one seed)")
    host = bridge.from_app("host", args.host, timeout=args.timeout)
    guest = bridge.from_app("guest", args.guest, timeout=args.timeout)
    directory = _out(args, "full")
    run = fullrun.FullRun(host, guest, directory, test_campaign=args.test_campaign, seed_credits=args.seed_credits,
                          fly=args.fly, **_run_options(args, directory))
    return run.run(steps)


def cmd_burst(args):
    """One motion burst now, of whatever both games are showing: fly, follow or watch, then run this."""
    host = bridge.from_app("host", args.host, timeout=args.timeout)
    guest = bridge.from_app("guest", args.guest, timeout=args.timeout)
    directory = _out(args, "burst")
    run = drive.Run(host, guest, directory, shots=False, zip_report=not args.no_zip,
                    burst_seconds=args.seconds, burst_fps=args.fps)
    windows = ("host", "guest") if args.window == "both" else (args.window,)
    result = run.burst(args.name, args.about or "recorded by hand (coopbot burst)", windows=windows)
    if not result:
        say("No game recorded a burst: both need a campaign loaded and the test bridge on "
            "(coop-mac.sh bridge both on), with a build that has the burst verbs.")
        return 1
    run.write_report()
    say(f"Saved in {os.path.join(directory, drive.BURST_DIR)}; open index.html there to play it back.")
    zipped = run.zip_report()
    if zipped:
        say(f"Zipped for sending: {zipped}")
    return 0


def _arg_value(text):
    try:
        return json.loads(text)
    except ValueError:
        return text


def cmd_bridge(args):
    path = args.host if args.game == "host" else args.guest
    b = bridge.from_app(args.game, path, timeout=args.timeout)
    pairs = {}
    for item in args.args:
        if "=" not in item:
            raise BotError(f"'{item}' is not key=value")
        key, value = item.split("=", 1)
        pairs[key] = _arg_value(value)
    try:
        data = b.call(args.verb, **pairs)
    except (bridge.BridgeDown, bridge.BridgeRefused) as ex:
        raise BotError(str(ex))
    print(json.dumps(data, indent=2, sort_keys=True))
    return 0


def _add_run_options(p, order):
    """drive's options, which full shares."""
    _add_copies(p)
    p.add_argument("--steps", help="which steps, e.g. connect-battle or teleport,battle (default all: "
                   + ", ".join(order) + ")")
    p.add_argument("--view", choices=["view", "stream", "none"], default="view",
                   help="what the guest flies with once it has a ship: the battle view (default), Watch and fly, or none")
    p.add_argument("--fight-seconds", type=float, default=90.0,
                   help="seconds into the battle before the script destroys the enemies (default 90)")
    p.add_argument("--load-wait", type=float, default=900.0, help="seconds to wait for both campaigns to load")
    p.add_argument("--connect-wait", type=float, default=180.0, help="seconds to wait for the session to start")
    p.add_argument("--no-teleport", action="store_true", help="skip the Teleport to Partner step")
    p.add_argument("--no-campaign", action="store_true",
                   help="skip the shared and trade steps (by default the run moves a few credits, story points, "
                        "supplies, a ship and one standing between the games and back, adds 200 experience and "
                        "trades 5 units at a market in each game)")
    p.add_argument("--no-shots", action="store_true",
                   help="take no in-game screenshots (by default both games picture their own window at every "
                        "step and every few seconds of the battle, into shots/ in the report)")
    p.add_argument("--shot-every", type=float, default=drive.SHOT_EVERY_SECONDS,
                   help=f"seconds between two battle screenshots (default {drive.SHOT_EVERY_SECONDS:g})")
    p.add_argument("--no-zip", action="store_true", help="do not zip the report folder at the end")
    p.add_argument("--no-bursts", action="store_true",
                   help="record no motion bursts (by default both games record every frame for a few seconds "
                        "while a fleet flies, and in the battle view, into bursts/ in the report)")
    p.add_argument("--burst-seconds", type=float, default=drive.BURST_SECONDS,
                   help=f"seconds each burst records (default {drive.BURST_SECONDS:g}, at most 15)")
    p.add_argument("--burst-fps", type=float, default=drive.BURST_FPS,
                   help=f"pictures a second in a burst; every frame is measured either way "
                        f"(default {drive.BURST_FPS:g}, 0 for none, at most 30)")
    p.add_argument("--timeout", type=float, default=6.0, help="seconds a game has to answer one command")
    p.add_argument("--out", help="folder for the report (default ./coopbot-reports)")


def parser():
    top = argparse.ArgumentParser(prog="coopbot", description=__doc__.split("\n\n")[0],
                                  formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__)
    top.add_argument("--version", action="version", version=f"coopbot {__version__}")
    sub = top.add_subparsers(dest="command", required=True)

    p = sub.add_parser("buildcheck", help="compare an installed mod's jar stamp with this checkout (reads only)")
    p.add_argument("--installed", required=True, help="installed coop mod folder")
    p.add_argument("--copy", default="game", help="copy name or path for the warning")
    p.set_defaults(fn=cmd_buildcheck)

    p = sub.add_parser("drive", help="run the semi-automated test through both games' test bridges")
    _add_run_options(p, drive.STEP_ORDER)
    p.set_defaults(fn=cmd_drive)

    p = sub.add_parser("full", help="the expanded run on a test campaign (needs coop-mac.sh bridge both full)")
    _add_run_options(p, fullrun.FULL_STEP_ORDER)
    p.add_argument("--test-campaign", choices=fullrun.CONSENT_CHOICES, default="ask",
                   help="mark the loaded campaign as a test campaign, for good, so the run may seed it: ask in the "
                        "Terminal (default), yes (it is a test save or a copy: coop-mac.sh testsave) or no "
                        "(nothing is seeded). A campaign marked before needs no answer")
    p.add_argument("--seed-credits", type=int, default=fullrun.SEED_CREDITS,
                   help=f"credits the seed step gives the host (default {fullrun.SEED_CREDITS}, at most "
                        f"{fullrun.MAX_SEED_CREDITS}; 0 for none). Supplies, fuel and two spare ships come too")
    p.add_argument("--fly", choices=fullrun.FLY_CHOICES, default="ai",
                   help="who flies the guest's ship in the battle: the test-only AI (default; nobody is asked) or "
                        "you (the drive run's request in the guest window)")
    p.set_defaults(fn=cmd_full)

    p = sub.add_parser("burst", help="record every frame both games draw for a few seconds (jerkiness)")
    _add_copies(p)
    p.add_argument("--name", default="by-hand", help="the burst's name in the report (default by-hand)")
    p.add_argument("--about", help="what was on screen, for the report (e.g. 'guest follows, host flies')")
    p.add_argument("--window", choices=["both", "host", "guest"], default="both")
    p.add_argument("--seconds", type=float, default=drive.BURST_SECONDS,
                   help=f"how long to record (default {drive.BURST_SECONDS:g}, at most 15)")
    p.add_argument("--fps", type=float, default=drive.BURST_FPS,
                   help=f"pictures a second (default {drive.BURST_FPS:g}, 0 for none, at most 30)")
    p.add_argument("--no-zip", action="store_true", help="do not zip the folder at the end")
    p.add_argument("--timeout", type=float, default=6.0, help="seconds a game has to answer one command")
    p.add_argument("--out", help="folder for the report (default ./coopbot-reports)")
    p.set_defaults(fn=cmd_burst)

    p = sub.add_parser("bridge", help="send one command to one game's test bridge and print the answer")
    _add_copies(p)
    p.add_argument("game", choices=["host", "guest"])
    p.add_argument("verb", help="hello, connect, status, screen, lobby, press, dialog, combat, ...")
    p.add_argument("args", nargs="*", help="key=value arguments; values are JSON when they parse as JSON")
    p.add_argument("--timeout", type=float, default=6.0)
    p.set_defaults(fn=cmd_bridge)

    p = sub.add_parser("doctor", help="check both copies' setup (reads only)")
    _add_copies(p)
    p.add_argument("--json", action="store_true")
    p.set_defaults(fn=cmd_doctor)

    p = sub.add_parser("analyze", help="grade a session from the recordings and logs")
    _add_copies(p)
    p.add_argument("--host-run", help="a recording id instead of the newest (coopbot runs lists them)")
    p.add_argument("--guest-run")
    p.add_argument("--out", help="folder for reports (default ./coopbot-reports)")
    p.add_argument("--quiet", action="store_true")
    p.set_defaults(fn=cmd_analyze)

    p = sub.add_parser("checklist", help="walk through the test plan")
    _add_copies(p)
    p.add_argument("--plan", help="the plan file (default: TEST_PLAN_MAC.md or INSTALL_AND_TEST.md nearby)")
    p.add_argument("--rows", help="which rows, e.g. 2,3,8-10 (default all)")
    p.add_argument("--repo", help="the starsector-coop checkout, to read unit test results for row 1")
    p.add_argument("--out", help="folder for results (default ./coopbot-reports)")
    p.add_argument("--wait", type=float, default=20.0, help="seconds to wait for fresh recordings (default 20)")
    p.set_defaults(fn=cmd_checklist)

    p = sub.add_parser("logs", help="problem lines in both logs, or in the files given")
    _add_copies(p)
    p.add_argument("files", nargs="*")
    p.add_argument("--limit", type=int, default=20)
    p.set_defaults(fn=cmd_logs)

    p = sub.add_parser("runs", help="list the self-test recordings")
    _add_copies(p)
    p.set_defaults(fn=cmd_runs)

    p = sub.add_parser("collect", help="copy recordings and logs into one folder")
    _add_copies(p)
    p.add_argument("--out", help="folder (default ./coopbot-reports)")
    p.set_defaults(fn=cmd_collect)

    p = sub.add_parser("review", help="per-issue findings from the two coop-mac.sh logs zips (issue #144)")
    p.add_argument("zips", nargs="+", help="the coop-mac.sh logs zip from each Mac (or the folders they unzip to)")
    p.add_argument("--at", action="append", help="a time william noted, HH:MM or HH:MM:SS Mac time "
                   "(repeat, or comma-separate): lines and pictures within 2 minutes of it")
    p.add_argument("--utc-offset", type=lambda v: int(round(float(v) * 60)), dest="utc_offset",
                   help="the Macs' zone in hours, e.g. -8 (default: worked out from the zip's file times)")
    p.add_argument("--show", type=int, default=5, help="matches shown per pattern (default 5, 0 for all)")
    p.add_argument("--out", help="also write review.txt and review.json into this folder")
    p.set_defaults(fn=cmd_review)
    return top


def main(argv=None):
    args = parser().parse_args(argv)
    try:
        return args.fn(args)
    except BotError as ex:
        say(f"coopbot: {ex}", err=True)
        return 2
    except KeyboardInterrupt:
        say("\nstopped", err=True)
        return 130
