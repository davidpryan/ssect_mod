"""Writing an analysis: report.md for a person, report.json for a later thread or a diff between evenings."""

import os
import platform
import time

from coopbot import analyze
from coopbot.util import write_json

# What the files cannot show, and how each row is covered instead.
NOT_AUTOMATED = [
    ("-", "Starting both games, the lobby and the connect", "you; doctor checks the setup first, the session check confirms it worked"),
    ("1", "Unit tests", "you run coop-mac.sh test; checklist --repo reads the results"),
    ("8", "A click on the map steers the partner", "eyes (the distance is checked from the recordings)"),
    ("9", "The banner and the stream hint", "eyes (allied ships on the field are counted)"),
    ("10", "Player 2 flies the partner's flagship", "eyes, plus the flagship log line"),
    ("11", "Joint-command hotkeys obey", "eyes, plus order and refusal log lines"),
    ("13", "The recovery dialog and the damage", "eyes, plus the recovery log line"),
    ("17", "Story points after a respec", "eyes, plus the respec log line"),
    ("20", "The partner's tactical map", "eyes, plus the map log line"),
    ("21-25", "Nexerelin", "market owners and sizes are compared and its log lines found; needs Nexerelin and a long campaign"),
    ("28", "The AI core stays in the giver's cargo", "eyes"),
    ("-", "Two real computers", "the recordings assume one clock; on two Macs the timing checks can be off by the clock gap"),
]


def _cell(text):
    return str(text).replace("|", "\\|").replace("\n", " ")


def build(host, guest, checks, host_lines=None, guest_lines=None, sources=None):
    counts = {}
    for check in checks:
        counts[check["status"]] = counts.get(check["status"], 0) + 1
    seen = analyze.evidence(host_lines, guest_lines)
    failed_by_log = analyze.evidence(host_lines, guest_lines, analyze.FAIL_EVIDENCE)
    return {
        "written": time.strftime("%Y-%m-%d %H:%M:%S"),
        "machine": {"platform": platform.platform(), "python": platform.python_version()},
        "host": host.describe() if host else None,
        "guest": guest.describe() if guest else None,
        "sources": sources or {},
        "counts": counts,
        "checks": checks,
        "logEvidence": {str(k): v for k, v in sorted(seen.items())},
        "logFailures": {str(k): v for k, v in sorted(failed_by_log.items())},
    }


def markdown(report):
    counts = report["counts"]
    out = ["# Coop session analysis", "",
           f"Written {report['written']}.", "",
           f"- Host: {_cell(report['host'] or 'no recording')}",
           f"- Guest: {_cell(report['guest'] or 'no recording')}", "",
           "**" + ", ".join(f"{counts.get(k, 0)} {k}" for k in (analyze.PASS, analyze.FAIL, analyze.NOT_SEEN)) + "**",
           "", "| Check | Plan rows | Result | What the files show |", "| --- | --- | --- | --- |"]
    for check in report["checks"]:
        status = check["status"].upper() if check["status"] == analyze.FAIL else check["status"]
        out.append(f"| {check['name']} | {_cell(', '.join(map(str, check['rows'])))} | {status} | "
                   f"{_cell(check['detail'])[:600]} |")
    out += ["", "## Log lines that are a row's evidence", ""]
    if report["logEvidence"]:
        out += ["| Row | What | Log | Times | First line |", "| --- | --- | --- | --- | --- |"]
        for row, hits in report["logEvidence"].items():
            for label, side, count, line in hits:
                out.append(f"| {row} | {label} | {side} | {count} | `{_cell(line)[:200]}` |")
    else:
        out.append("None found.")
    if report["logFailures"]:
        out += ["", "## Log lines that fail a row", "", "| Row | What | Log | Times | First line |",
                "| --- | --- | --- | --- | --- |"]
        for row, hits in report["logFailures"].items():
            for label, side, count, line in hits:
                out.append(f"| {row} | {label} | {side} | {count} | `{_cell(line)[:200]}` |")
    problems = [c for c in report["checks"] if c["name"].endswith(" log") and c["evidence"]]
    if problems:
        out += ["", "## Problem lines", ""]
        for check in problems:
            out.append(f"{check['name']}:")
            out.append("")
            out += [f"    {line}" for line in check["evidence"]]
            out.append("")
    out += ["", "## Not judged from files", "", "| Plan row | What | How it is covered |", "| --- | --- | --- |"]
    out += [f"| {row} | {what} | {how} |" for row, what, how in NOT_AUTOMATED]
    out.append("")
    return "\n".join(out)


def write(directory, report):
    os.makedirs(directory, exist_ok=True)
    write_json(os.path.join(directory, "report.json"), report)
    path = os.path.join(directory, "report.md")
    with open(path, "w", encoding="utf-8") as handle:
        handle.write(markdown(report))
    return path
