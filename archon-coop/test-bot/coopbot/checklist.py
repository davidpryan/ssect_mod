"""Walking a person through the test plan one row at a time, and grading what the files show.

The person does each step in the games. The runner never touches the games: when they press Enter
it waits for both copies to write their self-test files, reads the log lines written since the step
started and the recordings cut to the same window, and suggests pass or fail. The person has the last
word on every row. Results are saved after every row, so quitting part way keeps what was done.
"""

import json
import os
import re
import time
from dataclasses import dataclass

from coopbot import analyze, logscan, selftest

PLAN_FILES = ("TEST_PLAN_MAC.md", "INSTALL_AND_TEST.md")   # the one with the most rows wins
HEADER = re.compile(r"^\|\s*#\s*\|\s*Do this\s*\|\s*Pass\s*\|\s*Fail\s*\|", re.I)

# Which analyzer checks speak for a row. Rows not listed are judged from log lines and eyes only.
ROW_CHECKS = {
    2: [analyze.check_treasury], 3: [analyze.check_treasury],
    6: [analyze.check_xp], 7: [analyze.check_xp, analyze.check_battles],
    8: [analyze.check_follow], 9: [analyze.check_battles], 14: [analyze.check_battles],
    15: [analyze.check_rules], 16: [analyze.check_storypoints],
    18: [analyze.check_exchange], 19: [analyze.check_loadout],
    22: [analyze.check_markets], 23: [analyze.check_markets],
    26: [analyze.check_treasury], 27: [analyze.check_xp], 31: [analyze.check_treasury],
}

# What the person cannot skip looking at, even when the files look right.
EYES = {
    8: "The bot checks the distance; you check that a click on the map steers the partner.",
    9: "The bot checks the allied ships; you check the banner and the stream hint.",
    10: "Only you can see who flies the partner's flagship.",
    11: "Only you can see the ships obey; the bot only sees orders and refusals in the log.",
    13: "Only you can see the recovery dialog and the damage.",
    17: "Look at the story points on the Character screen a moment after the respec.",
    20: "Only you can see the ship obey on the fighter's screen.",
    28: "Only you can see the AI core in the giver's cargo.",
}

# Problems a row causes on purpose (quitting and reconnecting drops the link).
ALLOW = {4: ("link-died", "peer-disconnected"), 22: ("link-died", "peer-disconnected")}

RESULTS = {"p": "pass", "f": "fail", "n": "not run"}


@dataclass
class Row:
    number: int
    do: str
    passes: str
    fails: str


def _plain(cell):
    return re.sub(r"[*`]", "", cell).strip()


def parse_plan(text):
    """The numbered rows of the first '| # | Do this | Pass | Fail |' table in a Markdown file."""
    rows, inside = [], False
    for line in text.splitlines():
        if HEADER.match(line):
            inside = True
            continue
        if not inside:
            continue
        if not line.startswith("|"):
            if rows:
                break
            continue
        cells = [c.strip() for c in line.strip().strip("|").split("|")]
        if len(cells) < 4 or not cells[0].isdigit():
            continue
        rows.append(Row(int(cells[0]), cells[1], cells[2], cells[3]))
    return rows


def find_plan(explicit=None, near=None):
    """The plan file to read: explicit, else next to the bot or the current folder, else the bot's copy."""
    if explicit:
        return explicit
    here = os.path.dirname(os.path.abspath(__file__))
    folders = [near, os.getcwd(), os.path.dirname(os.path.dirname(here)), os.path.dirname(here)]
    for folder in folders:
        best, most = None, 0
        for name in PLAN_FILES:
            path = os.path.join(folder, name) if folder else None
            if path and os.path.isfile(path):
                with open(path, encoding="utf-8", errors="replace") as handle:
                    count = len(parse_plan(handle.read()))
                if count > most:
                    best, most = path, count
        if best:
            return best
    return os.path.join(here, "plan.md")


def pick_rows(rows, spec):
    """'2,3,8-10' -> those rows, in plan order. None or '' -> all."""
    if not spec:
        return rows
    wanted = set()
    for part in str(spec).split(","):
        part = part.strip()
        if "-" in part:
            low, high = part.split("-", 1)
            wanted.update(range(int(low), int(high) + 1))
        elif part:
            wanted.add(int(part))
    return [row for row in rows if row.number in wanted]


# ---- one row's evidence ---------------------------------------------------------------------------

class Sources:
    """Both copies' logs and self-test folders, read again for every row."""

    def __init__(self, host_log=None, guest_log=None, host_common=None, guest_common=None, repo=None):
        self.tails = {"host": logscan.LogTail(host_log) if host_log else None,
                      "guest": logscan.LogTail(guest_log) if guest_log else None}
        self.common = {"host": host_common, "guest": guest_common}
        self.repo = repo

    def marks(self):
        return {side: tail.mark() if tail else None for side, tail in self.tails.items()}

    def lines_since(self, marks):
        return {side: (tail.lines_since(marks[side]) if tail else None) for side, tail in self.tails.items()}

    def timelines(self):
        out = {}
        for side, role in (("host", "HOST"), ("guest", "GUEST")):
            folder = self.common.get(side)
            out[side] = selftest.load(folder, role=role) if folder else None
            if out[side] is None and folder:
                out[side] = selftest.load(folder)
        if out["host"] and out["guest"] and out["host"].folder == out["guest"].folder \
                and out["host"].run_id == out["guest"].run_id:
            out["guest"] = None  # one folder, one run: not two copies
        return out

    def host_runs(self):
        folder = self.common.get("host")
        return [t for t in selftest.load_all(folder) if t.role in ("HOST", "")] if folder else []


def wait_for_files(sources, since_ms, timeout=20.0, sleep=time.sleep, clock=time.monotonic):
    """Waits until both recordings have a sample at or after since_ms (they write every 15 s)."""
    deadline = clock() + timeout
    while True:
        timelines = sources.timelines()
        fresh = [t for t in timelines.values() if t is not None]
        if not fresh or all(t.end is not None and t.end >= since_ms for t in fresh):
            return timelines
        if clock() >= deadline:
            return timelines
        sleep(1.0)


def junit_summary(repo, since_ms=0):
    """(tests, failures, [failed names]) from Gradle's JUnit XML under repo/build/test-results/test."""
    folder = os.path.join(repo, "build", "test-results", "test")
    if not os.path.isdir(folder):
        return None
    tests = failures = 0
    names = []
    for name in sorted(os.listdir(folder)):
        path = os.path.join(folder, name)
        if not name.endswith(".xml") or os.path.getmtime(path) * 1000 < since_ms - 3_600_000:
            continue
        with open(path, encoding="utf-8", errors="replace") as handle:
            text = handle.read()
        head = re.search(r"<testsuite\b[^>]*>", text)
        if not head:
            continue
        attrs = dict(re.findall(r'(\w+)="([^"]*)"', head.group(0)))
        tests += int(attrs.get("tests", 0))
        failures += int(attrs.get("failures", 0)) + int(attrs.get("errors", 0))
        for case in re.finditer(r'<testcase\b[^>]*name="([^"]*)"[^>]*classname="([^"]*)"[^>]*>(.*?)</testcase>',
                                text, re.S):
            if "<failure" in case.group(3) or "<error" in case.group(3):
                names.append(f"{case.group(2).rsplit('.', 1)[-1]}.{case.group(1)}")
    return tests, failures, names


def grade_row(row, lines, timelines, started_ms, ended_ms, host_runs=None, repo=None):
    """(suggestion or None, [notes]) for one row from what was written while it was being done."""
    notes, verdicts = [], []
    host_lines, guest_lines = lines.get("host"), lines.get("guest")
    for number, label, side, count, line in _hits(row.number, host_lines, guest_lines, analyze.EVIDENCE):
        notes.append(f"seen: {label} ({side} log, {count}x): {line}")
        verdicts.append(analyze.PASS)
    for number, label, side, count, line in _hits(row.number, host_lines, guest_lines, analyze.FAIL_EVIDENCE):
        notes.append(f"FAIL: {label} ({side} log, {count}x): {line}")
        verdicts.append(analyze.FAIL)
    for side, side_lines in (("host", host_lines), ("guest", guest_lines)):
        if side_lines is None:
            continue
        found = logscan.problems(side_lines, allow=ALLOW.get(row.number, ()))
        for item in found[:4]:
            notes.append(f"problem in the {side} log: {item['kind']}: {item['line'][:200]}")
        if found:
            verdicts.append(analyze.FAIL)
    host, guest = timelines.get("host"), timelines.get("guest")
    if row.number in ROW_CHECKS and host and guest:
        cut_host = analyze.window(host, started_ms, ended_ms)
        cut_guest = analyze.window(guest, started_ms, ended_ms)
        for check in ROW_CHECKS[row.number]:
            try:
                outcome = check(cut_host, cut_guest)
            except Exception as ex:  # noqa: BLE001 - a bad recording must not end the walk-through
                notes.append(f"{check.__name__}: analyzer error {ex!r}")
                continue
            notes.append(f"{outcome['name']}: {outcome['status']}: {outcome['detail']}")
            if outcome["status"] != analyze.NOT_SEEN:
                verdicts.append(outcome["status"])
    elif row.number in ROW_CHECKS:
        notes.append("no self-test recording from " + ("either copy" if not host and not guest else
                     "the " + ("host" if not host else "guest")) + "; add -Dcoop.selftest=record to judge this row")
    if row.number == 4 and host_runs:
        outcome = analyze.check_reload(host_runs[-2:])
        notes.append(f"reload: {outcome['status']}: {outcome['detail']}")
        if outcome["status"] != analyze.NOT_SEEN:
            verdicts.append(outcome["status"])
    if row.number == 1 and repo:
        summary = junit_summary(repo, started_ms)
        if summary is None:
            notes.append(f"no test results under {repo}/build/test-results/test")
        else:
            tests, failures, names = summary
            notes.append(f"unit tests: {tests} run, {failures} failed" + (": " + ", ".join(names[:10]) if names else ""))
            verdicts.append(analyze.FAIL if failures else analyze.PASS)
    if row.number in EYES:
        notes.append("eyes: " + EYES[row.number])
    if analyze.FAIL in verdicts:
        return "fail", notes
    if analyze.PASS in verdicts and row.number not in EYES:
        return "pass", notes
    return None, notes


def _hits(number, host_lines, guest_lines, table):
    rows = [entry for entry in table if entry[0] == number]
    found = analyze.evidence(host_lines, guest_lines, rows) if rows else {}
    return [(number, label, side, count, line) for label, side, count, line in found.get(number, [])]


# ---- the walk-through ---------------------------------------------------------------------------

def save(path_base, plan_path, results, meta):
    data = {"plan": plan_path, "meta": meta, "results": results}
    with open(path_base + ".json", "w", encoding="utf-8") as handle:
        json.dump(data, handle, indent=2)
        handle.write("\n")
    out = ["# Test plan results", "", f"Plan: `{plan_path}`. Started {meta.get('started')}. "
           f"Host: `{meta.get('host')}`. Guest: `{meta.get('guest')}`.", "",
           "| # | Do this | Result | Bot suggested | Note |", "| --- | --- | --- | --- | --- |"]
    for r in results:
        out.append(f"| {r['row']} | {_cell(r['do'])} | {r['result']} | {r.get('suggested') or '-'} | {_cell(r.get('note', ''))} |")
    out += ["", "## What the bot saw", ""]
    for r in results:
        out.append(f"### {r['row']}: {r['result']}")
        out.append("")
        out += [f"- {_cell(n)}" for n in r.get("notes") or ["nothing in the files for this row"]]
        out.append("")
    with open(path_base + ".md", "w", encoding="utf-8") as handle:
        handle.write("\n".join(out))


def _cell(text):
    return str(text).replace("|", "\\|").replace("\n", " ")


def run(rows, sources, out_base, plan_path, meta, ask=input, say=print, now_ms=None, sleep=time.sleep,
        clock=time.monotonic, wait_timeout=20.0):
    """Walks through rows. ask(prompt) returns the person's answer. Returns the results list."""
    now_ms = now_ms or (lambda: int(time.time() * 1000))
    results = []
    say(f"{len(rows)} row(s) from {plan_path}. At each row: do it in the games, then press Enter here.")
    say("Type s to skip a row, q to stop (what is done so far is saved).")
    for index, row in enumerate(rows, 1):
        say("")
        say(f"Row {row.number} ({index} of {len(rows)}): {_plain(row.do)}")
        say(f"  Pass: {_plain(row.passes)}")
        say(f"  Fail: {_plain(row.fails)}")
        marks = sources.marks()
        started = now_ms()
        answer = ask("Enter when done, s to skip, q to stop > ").strip().lower()
        if answer == "q":
            break
        if answer == "s":
            results.append({"row": row.number, "do": _plain(row.do), "result": "not run", "suggested": None,
                            "notes": [], "note": "skipped", "started": started, "ended": now_ms()})
            save(out_base, plan_path, results, meta)
            continue
        ended = now_ms()
        say("  reading both copies' files...")
        timelines = wait_for_files(sources, ended, timeout=wait_timeout, sleep=sleep, clock=clock)
        suggestion, notes = grade_row(row, sources.lines_since(marks), timelines, started, ended + 1000,
                                      host_runs=sources.host_runs() if row.number == 4 else None,
                                      repo=sources.repo)
        for note in notes:
            say("  bot: " + note)
        default = suggestion or ""
        prompt = "Result: p pass, f fail, n not run" + (f" (Enter = {default})" if default else "") + " > "
        while True:
            choice = ask(prompt).strip().lower()
            if not choice and default:
                result = default
                break
            if choice[:1] in RESULTS:
                result = RESULTS[choice[:1]]
                break
            if choice == "q":
                save(out_base, plan_path, results, meta)
                return results
            say("  p, f or n")
        note = ask("Note (optional) > ").strip()
        results.append({"row": row.number, "do": _plain(row.do), "result": result, "suggested": suggestion,
                        "notes": notes, "note": note, "started": started, "ended": ended})
        save(out_base, plan_path, results, meta)
    say("")
    counts = {}
    for r in results:
        counts[r["result"]] = counts.get(r["result"], 0) + 1
    say("Done: " + (", ".join(f"{v} {k}" for k, v in counts.items()) or "nothing recorded")
        + f". Saved {out_base}.md and .json")
    return results
