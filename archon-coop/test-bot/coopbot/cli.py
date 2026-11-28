"""coopbot: checks, recordings and logs for a two-copy coop test. It reads files; it never drives a game.

  coopbot doctor     are both copies set up the same way (mods, classpath, roles, self-test switch)
  coopbot analyze    grade a session from both copies' self-test recordings and logs
  coopbot checklist  walk through the test plan row by row, with the files' verdict for each row
  coopbot logs       problem lines in both logs
  coopbot runs       the self-test recordings each copy has
  coopbot collect    copy both copies' recordings and logs into one folder to send back
"""

import argparse
import json
import os
import shutil
import sys
import time

from coopbot import __version__, analyze, checklist, doctor, logscan, report, selftest
from coopbot.util import BotError, say, stamp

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


def cmd_collect(args):
    directory = _out(args, "collected")
    copied = 0
    for name in ("host", "guest"):
        copy = doctor.locate(name, getattr(args, name), getattr(args, f"{name}_log"))
        target = os.path.join(directory, name)
        os.makedirs(target, exist_ok=True)
        if copy.log and os.path.isfile(copy.log):
            shutil.copy2(copy.log, os.path.join(target, "starsector.log"))
            copied += 1
        if copy.common and os.path.isdir(copy.common):
            for path in sorted(os.listdir(copy.common)):
                if path.startswith(("coop_selftest_", "coop_options")):
                    shutil.copy2(os.path.join(copy.common, path), os.path.join(target, path))
                    copied += 1
    say(f"Copied {copied} file(s) into {directory}. Analyze them anywhere with:\n"
        f"  coopbot analyze --host {directory}/host --guest {directory}/guest")
    return 0 if copied else 1


def parser():
    top = argparse.ArgumentParser(prog="coopbot", description=__doc__.split("\n\n")[0],
                                  formatter_class=argparse.RawDescriptionHelpFormatter, epilog=__doc__)
    top.add_argument("--version", action="version", version=f"coopbot {__version__}")
    sub = top.add_subparsers(dest="command", required=True)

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
