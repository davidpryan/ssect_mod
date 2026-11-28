"""Reading starsector.log: what a scenario's own lines say, and what went wrong anywhere.

A scenario marks the log's length before it acts and reads only what was written after, so lines
from earlier scenarios never count as evidence. A shrunken file (the game restarted and rotated it)
is read from the start.
"""

import os
import re
import time

LEVEL = re.compile(r"\b(ERROR|WARN|INFO|DEBUG|FATAL)\b")

# Lines that mean a session is up. Any one is enough.
SESSION_UP = [
    re.compile(r"Coop handshake accepted"),
    re.compile(r"Coop session \S+ resumed"),
]

# Lines that are always a finding, whatever the scenario. (kind, pattern)
PROBLEMS = [
    ("game-version", re.compile(r"COOP-GAME")),
    ("mod-mismatch", re.compile(r"COOP-MODS")),
    ("handshake-rejected", re.compile(r"Coop handshake rejected")),
    ("lobby-rejected", re.compile(r"Coop lobby rejected")),
    # "Coop desync dialog closed" is the dialog that also reports an ordinary session end.
    ("desync", re.compile(r"Coop desync(?! dialog closed)|could not classify a desync", re.I)),
    ("link-died", re.compile(r"Coop (host|guest) link died mid-session")),
    ("peer-disconnected", re.compile(r"Coop peer disconnected")),
    ("tick-failed", re.compile(r"Coop .* (tick|check|hook|step) failed")),
    ("could-not", re.compile(r"Coop shared (treasury|XP|story points): could not")),
    ("refused", re.compile(r"\brefus(ed|ing)\b.*\b(guest|partner|order|market)", re.I)),
    ("out-of-memory", re.compile(r"OutOfMemoryError")),
    ("harness-failed", re.compile(r"Coop harness combat step failed")),
]

# A warning that names its own retry; the stack trace printed under it is the same event.
EXPECTED_RETRY = re.compile(r"\bwill retry\b", re.I)
EXCEPTION_HEAD = re.compile(r"\b([\w$.]+(?:Exception|Error))\b(?::|$)")
COOP_FRAME = re.compile(r"^\s+at (coop\.|data\.scripts\.coop|com\.fs\.starfarer\.api\.impl\.)")
ANY_FRAME = re.compile(r"^\s+at [\w$.<>/@-]+\(")   # java.base/java.lang... on Java 9+


class LogTail:
    def __init__(self, path, fallback=None):
        self.path = path
        # Read these instead while path does not exist or is empty (console.log, a clone's own log).
        self.fallbacks = [fallback] if isinstance(fallback, str) else list(fallback or [])

    def _source(self):
        for candidate in [self.path] + self.fallbacks:
            if candidate and os.path.isfile(candidate) and os.path.getsize(candidate) > 0:
                return candidate
        return None

    def mark(self):
        """The log's current end, as a token for since()."""
        source = self._source()
        return (source, os.path.getsize(source) if source else 0)

    def since(self, mark):
        """Text written after mark (all of it when the file was replaced or shrank)."""
        source = self._source()
        if source is None:
            return ""
        marked_source, offset = mark if isinstance(mark, tuple) else (source, mark)
        size = os.path.getsize(source)
        if marked_source != source or size < offset:
            offset = 0
        with open(source, "rb") as handle:
            handle.seek(offset)
            return handle.read().decode("utf-8", errors="replace")

    def lines_since(self, mark):
        return self.since(mark).splitlines()

    def wait_for(self, pattern, mark, timeout, every=1.0, sleep=time.sleep, clock=time.monotonic,
                 stop=None):
        """The first line after mark matching pattern, or None after timeout (or when stop() is true)."""
        regex = re.compile(pattern) if isinstance(pattern, str) else pattern
        deadline = clock() + timeout
        while True:
            for line in self.lines_since(mark):
                if regex.search(line):
                    return line
            if clock() >= deadline or (stop and stop()):
                return None
            sleep(every)


def grep(lines, pattern):
    regex = re.compile(pattern) if isinstance(pattern, str) else pattern
    return [line for line in lines if regex.search(line)]


def session_up(lines):
    return any(p.search(line) for line in lines for p in SESSION_UP)


def problems(lines, allow=()):
    """[{kind, line, context}] for every known-bad line and every exception with a coop frame.

    allow: kinds to leave out (a scenario that cuts the link on purpose allows link-died).
    """
    found = []
    for index, line in enumerate(lines):
        for kind, pattern in PROBLEMS:
            if kind not in allow and pattern.search(line):
                found.append({"kind": kind, "line": line.strip(), "context": []})
                break
        head = EXCEPTION_HEAD.search(line)
        if head and index > 0 and EXPECTED_RETRY.search(lines[index - 1]):
            # The trace under a line that already says it will try again (the guest dialling before the
            # host listens): older builds printed it, it is not a finding.
            continue
        if head and not ANY_FRAME.match(line):
            frames = []
            for follow in lines[index + 1:index + 40]:
                if ANY_FRAME.match(follow) or follow.strip().startswith(("Caused by", "...")):
                    frames.append(follow.rstrip())
                    continue
                break
            if any(COOP_FRAME.match(f) for f in frames) and "exception" not in allow:
                found.append({"kind": "exception", "line": line.strip(), "context": frames[:12]})
    return found


def error_lines(lines):
    """Lines logged at ERROR or FATAL level (any source)."""
    out = []
    for line in lines:
        level = LEVEL.search(line[:80])
        if level and level.group(1) in ("ERROR", "FATAL"):
            out.append(line.strip())
    return out


# A partner leaving on purpose: the disconnect that follows is expected, not a finding.
LEFT_ON_PURPOSE = re.compile(r"told the partner this player is leaving|partner left the game on purpose")


def summarize(lines, allow=()):
    found = problems(lines, allow)
    kinds = {}
    for item in found:
        kinds[item["kind"]] = kinds.get(item["kind"], 0) + 1
    return {"lines": len(lines), "problems": found[:50], "problemCounts": kinds,
            "errorLines": error_lines(lines)[:50], "sessionUp": session_up(lines)}
