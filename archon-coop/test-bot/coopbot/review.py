"""Reviewing a recorded two-Mac session from the two `coop-mac.sh logs` zips (issue #144).

`coopbot review ZIP_A ZIP_B` reads both zips (or the folders they unzip to), works out which copy
was the host and which the guest from what the logs and timelines say (on two Macs each zip keeps
its own game in `host/`, whatever its role), turns each log's launch-relative milliseconds into
wall-clock times, and prints one findings block per target issue: the build each side ran, every
line that bears on each suspect with its time, the record-mode screenshot nearest to it on both
sides, and a few derived checks (lag spikes against the shot and digest timers, Follow Partner
stops from the state timeline, pauses that held both players). `PLAYTEST_LOG_REVIEW_CHECKLIST.md`
in archon-coop/research says what each line means and which issue comment it goes in.

Only reads. The zips are unpacked into a temporary folder that is removed afterwards; nothing is
written into the checkout.
"""

import calendar
import datetime
import json
import os
import re
import shutil
import statistics
import tempfile
import zipfile

from coopbot import analyze, buildcheck, logscan, selftest

LINE = re.compile(r"^(\d+)\s+\[([^\]]*)\]\s+(TRACE|DEBUG|INFO|WARN|ERROR|FATAL)\s+(\S+)\s+-\s?(.*)$")
GAME_START = "Starting Starsector"
SELFTEST_ANCHOR = re.compile(r"Coop selftest \w+ on: writing saves/common/coop_selftest_(\d{12,})_0")
RECORD_ANCHOR = re.compile(r"Coop record mode on \(run (\d{12,})\)")
SHOT_LINE = re.compile(r"Coop record shot (\d+) \((\w+)\)")
SHOT_FILE = re.compile(r"coop_rec_(\d+)_(\d+)\.jpg$")
ROLLED = re.compile(r"^starsector\.log(?:\.(\d+))?$")
HANDSHAKE = re.compile(r"Coop handshake accepted sessionId=(\S+)")
BUILD_PATTERNS = [
    # A handshake refused over the build: the dialog's diff names both commits.
    ("handshake diff", re.compile(r"coopGitCommit: host=(\S+) guest=(\S+)")),
    # The test bridge's hello / a drive report: "build": "0.2.2 5973f6d44412-dirty".
    ("build field", re.compile(r"\"?build\"?\s*[:=]\s*\"?(\d+\.\d+[\w.\-]*\s+[0-9a-f]{7,40}(?:-dirty)?)")),
    # A jar manifest copied into the zip, or a future log line "Coop build <version> <commit>".
    ("jar stamp", re.compile(r"Coop-Git-Commit:\s*([0-9a-f]{7,40}(?:-dirty)?|dev-uncommitted)")),
    ("build line", re.compile(r"Coop build (\S+ [0-9a-f]{7,40}(?:-dirty)?)")),
]
GAME_VERSION = re.compile(r"Starting Starsector (\S+)")
MOD_GAME_CHECK = re.compile(r"Coop game version check: mod built for (\S+), game is (\S+)")

NEAR_SHOT_MS = 90_000      # a screenshot further than this from a line is not "its" picture
NEAR_EVENT_MS = 1_500      # a lag spike this close to a shot or a digest is put down to it
FAR_UNITS = 1_000          # Follow Partner: further than this from the partner, in one location
STRETCH_MS = 10_000        # ... for at least this long counts as "stopped following"

# (issue, suspect, label, pattern, side). side: host, guest or either. A suspect of "-" is context.
PATTERNS = [
    # #136 / PR #137: does the game load on this build, with and without Nexerelin?
    ("136", "crash", "bare Nex_ command missing (pre-#137 rules.csv)", r"Command \[Nex_\w+\] not found", "either"),
    ("136", "fix", "CoopNexAction: Nexerelin command absent (row fired with Nex off)", r"Nexerelin command \S+ not found for", "either"),
    ("136", "fix", "CoopNexAction: rules command failed", r"Coop rules command failed in", "either"),
    ("136", "nex", "Nexerelin classes in the log (Nexerelin loaded)", r"\bexerelin\.", "either"),
    ("136", "nex", "Nexerelin support warning", r"Nexerelin is enabled but", "either"),
    ("136", "loaded", "campaign loaded (record/selftest on)", r"Coop record mode on \(run|Coop selftest \w+ on: writing", "either"),
    ("136", "loaded", "session went live", r"Coop handshake accepted sessionId=", "either"),
    ("136", "-", "fatal or uncaught error", r"\bFATAL\b|Fatal error|Exception in thread", "either"),
    # #132: record mode REC1-REC4
    ("132", "REC1", "record mode on", r"Coop record mode on \(run", "either"),
    ("132", "REC1", "record mode could not raise the log level", r"Coop record mode could not raise the log level", "either"),
    ("132", "REC2", "record shot written", r"Coop record shot \d+ \(", "either"),
    ("132", "REC2", "record shot not taken", r"Coop record shot in \w+ (?!\d)|Coop record mode could not write shot", "either"),
    ("132", "REC3", "record shot cost (#139 build)", r"Coop record shot \d+ .* written in \d+ ms|screenshot .* KB in \d+ ms", "either"),
    # #139: guest view jerky after join, recurring spikes
    ("139", "join", "session up (handshake accepted)", r"Coop handshake accepted sessionId=", "either"),
    ("139", "join", "guest connected / session resumed", r"Coop TCP guest connected to|Coop session \S+ resumed", "either"),
    ("139", "join", "busy inbound drain spread over frames (#139 build)", r"Coop spread a busy inbound drain", "either"),
    ("139", "shots", "record shot", r"Coop record shot \d+ \(", "either"),
    # The host's replicator sends the digest without a log line; the guest logs every inbound message.
    ("139", "digest", "state digest received (guest)", r"Coop net GUEST inbound STATE_DIGEST", "guest"),
    ("139", "digest", "state repair asked by the guest", r"Coop net HOST inbound STATE_REPAIR", "host"),
    ("139", "digest", "state check outcome / repair", r"Coop state check: |STATE_REPAIR", "either"),
    ("139", "digest", "state check cost (#139 build)", r"Coop state check timing: ", "either"),
    ("139", "spike", "record hitch (#139 build)", r"Coop record hitch: \d+ ms", "either"),
    ("139", "spike", "frame profile window with frames over 33 ms", r"Coop frame profile window=.* over33ms=[1-9]", "either"),
    ("139", "wifi", "interpolation delay changed (jitter)", r"Coop interpolation delay -> ", "either"),
    ("139", "wifi", "state stream cadence changed", r"Coop state stream cadence -> ", "either"),
    ("139", "wifi", "stall announced", r"Coop announced a local stall|Coop partner announced a stall", "either"),
    ("139", "wifi", "link trouble", r"Coop (host|guest) link died|Coop peer disconnected|Coop TCP holding session traffic|"
                                    r"Coop declaring the TCP link dead|Coop link dropped again", "either"),
    ("139", "wifi", "guest clock snapped forward", r"Coop clock unpaused snap", "guest"),
    # #141: Follow Partner stops or loses the partner
    ("141", "ability", "Follow Partner frame/stop failed", r"Coop follow-partner (frame|stop) failed", "either"),
    ("141", "jump", "Follow Partner jumped after the partner (#141 build)", r"Coop Follow Partner jumped after the partner", "either"),
    ("141", "jump", "Follow Partner notice (#141 build)", r"Coop Follow Partner [A-Z_]+ toward", "either"),
    ("141", "lookup", "partner mirror moved location", r"Coop mirror fleet moved to location", "either"),
    ("141", "lookup", "partner mirror rebuilt / put back / swept", r"Coop mirror roster rebuilt|Coop put mirror .* back out|"
                                                                  r"Coop orphan mirror sweep|Coop player mirror kept", "either"),
    ("141", "lookup", "state check repair", r"Coop state check: .*repair", "either"),
    ("141", "lookup", "teleport", r"Coop teleport: ", "either"),
    ("141", "ability", "ability toggled on the world (transponder, burn, ...)", r"Coop ABILITY_ACTIVATE \(world\)", "either"),
    ("141", "ability", "battle or join prompt", r"Coop join: offering battle|Coop ally mirror pulled into a battle|"
                                                r"Coop selftest battle census", "either"),
    # #142: menus and quick actions pause both players
    ("142", "guest-screen", "guest screen pause applied on the host", r"Coop guest pause intent applied source=SCREEN", "host"),
    ("142", "guest-key", "guest pause key applied on the host", r"Coop guest pause intent applied source=KEY", "host"),
    ("142", "host-screen", "host screen kept the partner running (#142 build)", r"Coop host opened .*keeps running", "host"),
    ("142", "host-screen", "host clock stalled under a screen (#142 build)", r"Coop host: the clock did not advance under|"
                                                                            r"Coop host: the game re-paused itself", "host"),
    ("142", "clock", "clock drift line (paused flags)", r"Coop clock drift: median=", "guest"),
    # #140: intel not shared
    ("140", "shared", "missions / intel sent", r"Coop sent MISSION_SET", "either"),
    ("140", "shared", "missions / intel received", r"Coop received MISSION_SET|Coop reconciled the partner's (missions|intel)", "either"),
    ("140", "shared", "bounties", r"Coop (sent|received) BOUNTY_SET", "either"),
    ("140", "shared", "knowledge / contacts", r"Coop KNOWLEDGE_SET applied", "either"),
    ("140", "shared", "crisis meter", r"Coop crisis meter", "either"),
    ("140", "broken", "an intel entry failed", r"Coop partner intel entry failed|Coop could not read one (mission|intel entry) for sharing|"
                                               r"Coop session intel page failed", "either"),
]
COMPILED = [(i, s, label, re.compile(p), side) for i, s, label, p, side in PATTERNS]

ISSUES = [
    ("136", "#136 / PR #137: the game loads on this build, with or without Nexerelin"),
    ("132", "#132: record mode (REC1-REC4)"),
    ("139", "#139: guest view jerky after join, recurring lag spikes"),
    ("141", "#141: Follow Partner stops or loses the partner"),
    ("142", "#142: menus and quick actions pause both players"),
    ("140", "#140: intel not shared between players"),
]


# ---- reading the zips ---------------------------------------------------------------------------

class Copy:
    """One game's files inside a zip: its log(s), state timeline and record shots."""

    def __init__(self, source, folder, label, root=None):
        self.source = source          # the zip or folder given on the command line
        self.root = root or folder    # where that zip was unpacked
        self.folder = folder          # where its files are on disk now
        self.label = label            # its path inside the zip, e.g. collected-.../host
        self.logs = []                # oldest first
        self.entries = []
        self.launches = []
        self.shots = []
        self.timelines = []
        self.role = ""
        self.role_why = ""
        self.side = ""                # "host" or "guest" once paired

    def has_anything(self):
        return bool(self.logs or self.timelines or self.shots)


def _safe_extract(zip_path, target):
    """Unzips into target, skipping entries that would land outside it. {relative path: zip time}."""
    times = {}
    with zipfile.ZipFile(zip_path) as archive:
        for info in archive.infolist():
            name = info.filename.replace("\\", "/")
            parts = [p for p in name.split("/") if p not in ("", ".")]
            if not parts or ".." in parts or name.startswith("/") or ":" in parts[0]:
                continue
            out = os.path.join(target, *parts)
            if info.is_dir():
                os.makedirs(out, exist_ok=True)
                continue
            os.makedirs(os.path.dirname(out), exist_ok=True)
            with archive.open(info) as src, open(out, "wb") as dst:
                shutil.copyfileobj(src, dst)
            # A zip keeps the file's local time with no zone: kept as "naive" epoch millis here.
            times["/".join(parts)] = calendar.timegm(tuple(info.date_time) + (0, 0, 0)) * 1000
    return times


def open_source(path, workdir):
    """[Copy] found in one zip or folder."""
    path = os.path.abspath(os.path.expanduser(path))
    naive_times = {}
    if os.path.isfile(path) and zipfile.is_zipfile(path):
        root = tempfile.mkdtemp(prefix="src-", dir=workdir)
        naive_times = _safe_extract(path, root)
    elif os.path.isdir(path):
        root = path
    else:
        raise ValueError(f"{path} is neither a zip nor a folder")
    copies = []
    for folder, dirs, files in os.walk(root):
        dirs.sort()
        logs = [f for f in files if ROLLED.match(f)]
        timeline = any(selftest.FILE.search(f) for f in files)
        shots_dir = os.path.join(folder, "record-shots")
        shots = os.path.isdir(shots_dir)
        if not (logs or timeline or shots):
            continue
        label = os.path.relpath(folder, root).replace(os.sep, "/")
        copy = Copy(path, folder, label if label != "." else os.path.basename(path), root)
        copy.logs = sorted((os.path.join(folder, f) for f in logs), key=_log_age)
        if timeline:
            copy.timelines = [t for t in selftest.load_all(folder) if t.samples]
        if shots:
            for name in sorted(os.listdir(shots_dir)):
                match = SHOT_FILE.search(name)
                if not match:
                    continue
                full = os.path.join(shots_dir, name)
                rel = os.path.relpath(full, root).replace(os.sep, "/")
                copy.shots.append({"file": full, "name": f"{copy.label}/record-shots/{name}", "run": match.group(1),
                                   "n": int(match.group(2)), "where": "", "wall": None, "naive": naive_times.get(rel),
                                   "epoch": None if naive_times else int(os.path.getmtime(full) * 1000), "from": ""})
        copies.append(copy)
    return copies


def _log_age(path):
    """Sort key: starsector.log.3 (oldest) before .2, .1, then starsector.log (newest)."""
    match = ROLLED.match(os.path.basename(path))
    number = match.group(1) if match else None
    return -int(number) if number else 0


# ---- the log: launches and wall-clock times ------------------------------------------------------

def parse_log(copy):
    """Fills copy.entries and copy.launches. An entry's wall time is None when its launch has no anchor."""
    entries, launches = [], []
    current, last_rel = None, None

    def new_launch(reason):
        launch = {"index": len(launches), "offset": None, "anchor": "", "record_run": None, "first": None,
                  "last": None, "start_reason": reason}
        launches.append(launch)
        return launch

    for path in copy.logs:
        with open(path, encoding="utf-8", errors="replace") as handle:
            for number, raw in enumerate(handle, 1):
                line = raw.rstrip("\n")
                match = LINE.match(line)
                if match:
                    rel = int(match.group(1))
                    text = match.group(5)
                    if current is None or GAME_START in text or (last_rel is not None and rel < last_rel - 1000):
                        current = new_launch("game start" if GAME_START in text else "log restart")
                    last_rel = rel
                    entry = {"file": os.path.basename(path), "line": number, "rel": rel, "level": match.group(3),
                             "logger": match.group(4), "text": text, "launch": current["index"], "wall": None,
                             "raw": line}
                    current["first"] = rel if current["first"] is None else current["first"]
                    current["last"] = rel
                    anchor = SELFTEST_ANCHOR.search(text)
                    if anchor and current["anchor"] != "selftest":
                        current["offset"] = int(anchor.group(1)) - rel
                        current["anchor"] = "selftest"
                    record = RECORD_ANCHOR.search(text)
                    if record:
                        current["record_run"] = record.group(1)
                        if current["offset"] is None:
                            current["offset"] = int(record.group(1)) - rel
                            current["anchor"] = "record"
                    entries.append(entry)
                elif entries and current is not None:
                    # A stack frame or a wrapped message: it belongs to the line above.
                    entries.append(dict(entries[-1], line=number, text=line.strip(), raw=line, cont=True))
    for entry in entries:
        offset = launches[entry["launch"]]["offset"]
        if offset is not None:
            entry["wall"] = entry["rel"] + offset
    copy.entries, copy.launches = entries, launches


def place_shots(copy):
    """A shot's time from its own log line (exact), else from its file time once the zone is known."""
    by_key = {}
    for entry in copy.entries:
        if entry.get("cont"):
            continue
        match = SHOT_LINE.search(entry["text"])
        if match:
            run = copy.launches[entry["launch"]]["record_run"]
            by_key[(run, int(match.group(1)))] = (entry["wall"], match.group(2))
    for shot in copy.shots:
        wall, where = by_key.get((shot["run"], shot["n"]), (None, ""))
        shot["where"] = where
        if wall is not None:
            shot["wall"], shot["from"] = wall, "log"
        elif shot["epoch"] is not None:
            shot["wall"], shot["from"] = shot["epoch"], "file"


def zone_offset(copies):
    """Minutes the Macs' local clock is ahead of UTC, from shots that have a log time and a zip time."""
    gaps = [s["naive"] - s["wall"] for c in copies for s in c.shots
            if s["from"] == "log" and s["naive"] is not None and s["wall"] is not None]
    if not gaps:
        return None
    return int(round(statistics.median(gaps) / 60_000 / 15.0)) * 15


def finish_shot_times(copies, zone_minutes):
    if zone_minutes is None:
        return
    for copy in copies:
        for shot in copy.shots:
            if shot["wall"] is None and shot["naive"] is not None:
                shot["wall"], shot["from"] = shot["naive"] - zone_minutes * 60_000, "zip time"


def detect_role(copy):
    texts = [e["text"] for e in copy.entries if not e.get("cont")]
    host = sum(1 for t in texts if t.startswith("Coop net HOST ")) + 50 * sum(1 for t in texts if "Coop TCP host listening" in t)
    guest = sum(1 for t in texts if t.startswith("Coop net GUEST ")) + 50 * sum(1 for t in texts if "Coop TCP guest connected" in t)
    roles = [t.role for t in copy.timelines if t.role in ("HOST", "GUEST")]
    host += 100 * roles.count("HOST")
    guest += 100 * roles.count("GUEST")
    if host > guest:
        copy.role, copy.role_why = "host", f"log and timeline say HOST (score {host} vs {guest})"
    elif guest > host:
        copy.role, copy.role_why = "guest", f"log and timeline say GUEST (score {guest} vs {host})"
    else:
        copy.role, copy.role_why = "", "nothing in the log or timeline says which"


def load(paths, workdir):
    """(host Copy or None, guest Copy or None, [notes]) from the zips/folders given."""
    copies, notes = [], []
    for path in paths:
        found = [c for c in open_source(path, workdir) if c.has_anything()]
        if not found:
            notes.append(f"{path}: no starsector.log, state timeline or record-shots folder inside")
        copies += found
    for copy in copies:
        parse_log(copy)
        place_shots(copy)
        detect_role(copy)
    zone = zone_offset(copies)

    def best(role):
        cands = [c for c in copies if c.role == role]
        return max(cands, key=lambda c: (len(c.entries), len(c.timelines))) if cands else None

    host, guest = best("host"), best("guest")
    unknown = [c for c in copies if not c.role and c.entries]
    for copy in unknown:
        if host is None:
            host = copy
            notes.append(f"{copy.label}: role unknown; taken as the host (first given)")
        elif guest is None:
            guest = copy
            notes.append(f"{copy.label}: role unknown; taken as the guest")
    for copy, side in ((host, "host"), (guest, "guest")):
        if copy is not None:
            copy.side = side
    left = [c for c in copies if c is not host and c is not guest]
    for copy in left:
        notes.append(f"{copy.source} :: {copy.label} ({copy.role or 'role unknown'}) not used")
    return host, guest, zone, notes


# ---- formatting ---------------------------------------------------------------------------------

def _utc(seconds):
    return datetime.datetime.fromtimestamp(seconds, datetime.timezone.utc)


class Clock:
    def __init__(self, zone_minutes, guest_shift_ms=0):
        self.zone = zone_minutes
        self.guest_shift = guest_shift_ms   # subtracted from guest wall times to put them on the host's clock

    def fmt(self, wall, with_date=False):
        if wall is None:
            return "time ?"
        if self.zone is None:
            moment = _utc(wall / 1000)
            return moment.strftime("%Y-%m-%d %H:%M:%SZ" if with_date else "%H:%M:%SZ")
        moment = _utc(wall / 1000 + self.zone * 60)
        return moment.strftime("%Y-%m-%d %H:%M:%S" if with_date else "%H:%M:%S")

    def entry_time(self, entry, copy):
        """An entry's time on the host's clock (guest lines shifted by the measured clock gap)."""
        if entry["wall"] is not None:
            return self.fmt(self.common(entry["wall"], copy.side))
        return f"launch {entry['launch'] + 1} +{entry['rel'] / 1000:.1f}s"

    def common(self, wall, side):
        """A wall time on the host's clock (the guest Mac's clock may run a little off)."""
        if wall is None:
            return None
        return wall - self.guest_shift if side == "guest" else wall


def _short(text, limit=170):
    text = " ".join(text.split())
    return text if len(text) <= limit else text[:limit - 3] + "..."


def nearest_shot(copy, wall, side, clock):
    if copy is None or wall is None:
        return None
    best = None
    for shot in copy.shots:
        if shot["wall"] is None:
            continue
        gap = clock.common(shot["wall"], copy.side) - wall
        if abs(gap) <= NEAR_SHOT_MS and (best is None or abs(gap) < abs(best[1])):
            best = (shot, gap)
    return best


def shot_note(copies, wall, clock):
    """'pictures: host .../coop_rec_..._0012.jpg (+14s), guest ... (-3s)' for a line at wall (host clock)."""
    parts = []
    for copy in copies:
        hit = nearest_shot(copy, wall, copy.side, clock) if copy else None
        if hit:
            parts.append(f"{copy.side} {os.path.basename(hit[0]['name'])} ({hit[1] / 1000:+.0f}s)")
    return "pictures: " + ", ".join(parts) if parts else "no picture within 90 s"


# ---- matching -----------------------------------------------------------------------------------

def matches(copy, regex):
    if copy is None:
        return []
    # The whole line: a few patterns name the logger (Nexerelin's own classes) or the level.
    return [e for e in copy.entries if not e.get("cont") and regex.search(e["raw"])]


def pattern_hits(host, guest, issue):
    """[(suspect, label, side, [entries])] for one issue's patterns, sides as listed."""
    out = []
    for i, suspect, label, regex, side in COMPILED:
        if i != issue:
            continue
        for copy in (host, guest):
            if copy is None or side not in ("either", copy.side):
                continue
            out.append((suspect, label, copy, matches(copy, regex)))
    return out


def _intervals(walls):
    walls = sorted(w for w in walls if w is not None)
    return [(b - a) / 1000 for a, b in zip(walls, walls[1:])]


# ---- build stamps ------------------------------------------------------------------------------

def build_info(copy):
    info = {"game": None, "modFor": None, "commits": [], "sessions": [], "rejected": []}
    if copy is None:
        return info
    seen = set()
    for entry in copy.entries:
        text = entry["text"]
        if info["game"] is None:
            m = GAME_VERSION.search(text)
            if m:
                info["game"] = m.group(1)
        m = MOD_GAME_CHECK.search(text)
        if m:
            info["modFor"] = m.group(1)
        m = HANDSHAKE.search(text)
        if m and m.group(1) not in info["sessions"]:
            info["sessions"].append(m.group(1))
        if "Coop handshake rejected" in text:
            info["rejected"].append(entry)
        for name, regex in BUILD_PATTERNS:
            m = regex.search(text)
            if m:
                value = " vs ".join(m.groups())
                if (name, value) not in seen:
                    seen.add((name, value))
                    info["commits"].append((name, value, f"{entry['file']}:{entry['line']}"))
    # Other small text files that came in the same zip (a drive report, a copied jar manifest).
    for folder, _dirs, files in os.walk(copy.root):
        for name in sorted(files):
            full = os.path.join(folder, name)
            if (ROLLED.match(name) or selftest.FILE.search(name) or not name.endswith((".md", ".json", ".txt", ".MF"))
                    or os.path.getsize(full) > 2_000_000):
                continue
            with open(full, encoding="utf-8", errors="replace") as handle:
                text = handle.read()
            where = os.path.relpath(full, copy.root).replace(os.sep, "/")
            for label, regex in BUILD_PATTERNS:
                for m in regex.finditer(text):
                    value = " vs ".join(m.groups())
                    if (label, value) not in seen:
                        seen.add((label, value))
                        info["commits"].append((label, value, where))
    return info


def build_section(host, guest, out):
    out.append("== Build each side ran")
    infos = {}
    for copy in (host, guest):
        if copy is None:
            continue
        info = build_info(copy)
        infos[copy.side] = info
        out.append(f"  {copy.side}: game {info['game'] or '?'}" + (f", mod built for {info['modFor']}" if info["modFor"] else ""))
        if info["commits"]:
            for label, value, where in info["commits"]:
                dirty = " (DIRTY build)" if "-dirty" in value else ""
                commit = buildcheck.commit_of(value.split(" vs ")[0])
                why = buildcheck.stale(value.split(" vs ")[0]) if commit else None
                out.append(f"    {label}: {value}{dirty} [{where}]")
                out.append(f"      vs this checkout: {why or 'same mod code as this checkout (or cannot tell)'}")
        else:
            out.append("    no build stamp in this log (main logs none; see the checklist's Build section)")
        out.append(f"    sessions that went live: {', '.join(info['sessions']) or 'none'}")
        for entry in info["rejected"][:3]:
            out.append(f"    HANDSHAKE REJECTED at {entry['file']}:{entry['line']}: {_short(entry['text'])}")
    if host is not None and guest is not None:
        shared = set(infos["host"]["sessions"]) & set(infos["guest"]["sessions"])
        if shared:
            out.append(f"  Both logs share session {sorted(shared)[0]}: the handshake compares coopGitCommit (with -dirty),")
            out.append("  coop-forks.jar and the enabled mods, so both Macs ran the same build string.")
        else:
            out.append("  The two logs share no session id: they may not be the same evening, or one log rolled over.")
    out.append("")


# ---- issue-specific checks -----------------------------------------------------------------------

def spikes(copy):
    """[(wall, what, size ms)] from hitch lines and profile windows with slow frames."""
    out = []
    for entry in copy.entries if copy else []:
        if entry.get("cont"):
            continue
        m = re.search(r"Coop record hitch: (\d+) ms", entry["text"])
        if m:
            out.append((entry["wall"], "hitch", int(m.group(1)), entry))
            continue
        m = re.search(r"Coop frame profile window=.* over33ms=(\d+) frameMax=([\d.]+)ms", entry["text"])
        if m and int(m.group(1)) > 0:
            out.append((entry["wall"], "profile", float(m.group(2)), entry))
    return out


def digest_times(host, guest, clock):
    """Digest runs on the host's clock: the guest's inbound STATE_DIGEST lines (the host does not log
    its send) and either side's own timing line (#139 build)."""
    out = []
    for copy, pattern in ((guest, r"Coop net GUEST inbound STATE_DIGEST|Coop state check timing"),
                          (host, r"Coop state check timing")):
        out += [clock.common(e["wall"], copy.side) for e in matches(copy, re.compile(pattern)) if e["wall"] is not None]
    return sorted(out)


def check_139(host, guest, clock, out):
    digests = digest_times(host, guest, clock)
    for copy in (host, guest):
        if copy is None:
            continue
        # Everything on the host's clock, so the guest's digest times compare with the host's spikes.
        found = [(clock.common(w, copy.side), what, size, e) for w, what, size, e in spikes(copy)]
        shots = [s["wall"] for s in copy.shots if s["wall"] is not None]
        shot_lines = [e["wall"] for e in matches(copy, SHOT_LINE) if e["wall"] is not None]
        shots = sorted(clock.common(w, copy.side) for w in set(shots) | set(shot_lines))
        recording = bool(matches(copy, RECORD_ANCHOR))
        out.append(f"  {copy.side}: {len(found)} lag spike line(s); {len(shots)} record shots; {len(digests)} digest runs"
                   f" (as the guest received them);"
                   f" record mode {'on' if recording else 'OFF'}")
        if shots:
            gaps = _intervals(shots)
            if gaps:
                out.append(f"    shot spacing median {statistics.median(gaps):.0f}s")
        if digests:
            gaps = _intervals(digests)
            if gaps:
                out.append(f"    digest spacing median {statistics.median(gaps):.0f}s")
        if not found:
            out.append("    no hitch or slow-frame line: this build logs none unless it has #139's record-mode"
                       " hitch lines or -Dcoop.debug.frameProfile; use william's noted times (--at)")
            continue
        near_shot = near_digest = 0
        for wall, what, size, entry in found:
            window = 5_000 if what == "profile" else 0   # a profile line closes a 5 s window
            if wall is None:
                continue

            def close(times):
                return any(wall - window - NEAR_EVENT_MS <= t <= wall + NEAR_EVENT_MS for t in times)
            near_shot += close(shots)
            near_digest += close(digests)
        walls = [w for w, *_ in found]
        gaps = _intervals(walls)
        minute = sum(1 for g in gaps if 55 <= g <= 65)
        out.append(f"    spikes near a record shot: {near_shot}/{len(found)}; near a digest run: {near_digest}/{len(found)};"
                   f" spacing median {statistics.median(gaps):.0f}s, {minute}/{len(gaps)} spacings 55-65 s"
                   if gaps else f"    spikes near a record shot: {near_shot}/{len(found)}; near a digest run: {near_digest}/{len(found)}")
        verdicts = []
        if near_shot and near_shot >= len(found) / 2:
            verdicts.append("suspect 2 (record shots) fits most spikes")
        if near_digest and near_digest >= len(found) / 2:
            verdicts.append("suspect 3 (STATE_DIGEST) fits most spikes")
        if gaps and minute < len(gaps) / 3 and near_shot < len(found) / 2 and near_digest < len(found) / 2:
            verdicts.append("spikes are off the 60 s cadence: look at suspect 4 (Wi-Fi) and the join")
        if not recording:
            verdicts.append("record mode was off on this side: any spike here is not record mode's")
        for verdict in verdicts:
            out.append(f"    -> {verdict}")
        biggest = sorted(found, key=lambda f: -f[2])[:5]
        for wall, what, size, entry in biggest:
            out.append(f"    biggest: {clock.entry_time(entry, copy)} {what} {size:.0f} ms: {_short(entry['text'], 120)}")
    if guest is not None:
        joins = [e for e in matches(guest, HANDSHAKE) if e["wall"] is not None]
        inbound = [e["wall"] for e in guest.entries if e["text"].startswith("Coop net GUEST inbound") and e["wall"]]
        guest_spikes = spikes(guest)
        for join in joins:
            start = join["wall"]
            burst = [w for w in inbound if start <= w <= start + 30_000]
            per_second = {}
            for w in burst:
                per_second[(w - start) // 1000] = per_second.get((w - start) // 1000, 0) + 1
            peak = max(per_second.items(), key=lambda kv: kv[1]) if per_second else (0, 0)
            after = [s for s in guest_spikes if s[0] is not None and start <= s[0] <= start + 30_000]
            out.append(f"  guest join at {clock.fmt(clock.common(start, 'guest'))}: {len(burst)} logged inbound messages in the first 30 s"
                       f" (peak {peak[1]} in second {peak[0]}), {len(after)} spike line(s) in those 30 s")


def _follow_on(sample):
    return analyze._active(sample, "coop_follow")


def _nearest_sample(samples, t, within=3_000):
    best = None
    for s in samples:
        gap = abs(s["t"] - t)
        if gap <= within and (best is None or gap < abs(best["t"] - t)):
            best = s
    return best


def follow_events(follower, leader, clock):
    """[(start, end, kind, detail)] on the host clock: Follow Partner switched off, partner elsewhere,
    or far from the partner for STRETCH_MS or more."""
    events = []
    lead = [dict(s, t=clock.common(s["t"], leader.side)) for t in leader.timelines for s in t.session_samples()]
    lead.sort(key=lambda s: s["t"])
    for timeline in follower.timelines:
        samples = [dict(s, t=clock.common(s["t"], follower.side)) for s in timeline.session_samples()]
        run_kind, run_start, run_rows = None, None, []

        def close_run():
            if run_kind and run_rows and run_rows[-1][0]["t"] - run_start >= (4_000 if run_kind == "elsewhere" else STRETCH_MS):
                f0, l0, d0 = run_rows[0]
                f1, l1, d1 = run_rows[-1]
                moved_f = analyze.math.hypot(f1.get("x", 0) - f0.get("x", 0), f1.get("y", 0) - f0.get("y", 0))
                moved_l = analyze.math.hypot(l1.get("x", 0) - l0.get("x", 0), l1.get("y", 0) - l0.get("y", 0))
                if run_kind == "far":
                    detail = (f"{max(r[2] for r in run_rows):.0f} units from the partner at most; follower moved {moved_f:.0f},"
                              f" partner moved {moved_l:.0f} in {f0.get('loc')}")
                else:
                    detail = f"follower in {f0.get('loc')}, partner in {l0.get('loc')}" + (
                        f" then {l1.get('loc')}" if l1.get("loc") != l0.get("loc") else "")
                events.append((run_start, run_rows[-1][0]["t"], run_kind, detail))

        previous = None
        for s in samples:
            if previous is not None and _follow_on(previous) and not _follow_on(s):
                l = _nearest_sample(lead, s["t"])
                where = f"own {previous.get('loc')}" + (f", partner {l.get('loc')}" if l else "")
                events.append((s["t"], s["t"], "switched off", where))
            previous = s
            kind, row = None, None
            if _follow_on(s):
                l = _nearest_sample(lead, s["t"])
                if l is not None:
                    if l.get("loc") != s.get("loc"):
                        kind, row = "elsewhere", (s, l, 0.0)
                    else:
                        d = analyze.math.hypot(float(s.get("x", 0)) - float(l.get("x", 0)), float(s.get("y", 0)) - float(l.get("y", 0)))
                        if d > FAR_UNITS:
                            kind, row = "far", (s, l, d)
            if kind != run_kind:
                close_run()
                run_kind, run_start, run_rows = kind, s["t"], []
            if row:
                run_rows.append(row)
        close_run()
    return sorted(events)


CONTEXT_141 = re.compile("|".join(p for i, s, l, p, side in PATTERNS if i == "141"))


def check_141(host, guest, clock, out):
    any_on = False
    for follower, leader in ((guest, host), (host, guest)):
        if follower is None or leader is None or not follower.timelines:
            continue
        on = [s for t in follower.timelines for s in t.session_samples() if _follow_on(s)]
        if not on:
            continue
        any_on = True
        events = follow_events(follower, leader, clock)
        out.append(f"  {follower.side} had Follow Partner on for about {len(on) * 2 / 60:.1f} min of samples;"
                   f" {len(events)} event(s)")
        for start, end, kind, detail in events[:15]:
            out.append(f"    {clock.fmt(start)}-{clock.fmt(end)} {kind}: {detail}")
            context = []
            for copy in (host, guest):
                for e in matches(copy, CONTEXT_141):
                    t = clock.common(e["wall"], copy.side)
                    if t is not None and start - 15_000 <= t <= start + 5_000:
                        context.append(f"{copy.side} {clock.entry_time(e, copy)} {_short(e['text'], 110)}")
            for line in context[:6]:
                out.append(f"      before/at: {line}")
            if not context:
                out.append("      no mirror, teleport, repair, ability or battle line within 15 s before")
            out.append(f"      {shot_note((host, guest), start, clock)}")
        if len(events) > 15:
            out.append(f"    ... {len(events) - 15} more (--json has all)")
    if not any_on:
        out.append("  Follow Partner was never on in either state timeline (or no timeline in the zips)")


def pause_runs(copy, clock):
    runs = []
    for timeline in copy.timelines:
        start = None
        last = None
        for s in timeline.session_samples():
            t = clock.common(s["t"], copy.side)
            if s.get("paused") and start is None:
                start = t
            if not s.get("paused") and start is not None:
                runs.append((start, t))
                start = None
            last = t
        if start is not None:
            runs.append((start, last))
    return runs


def check_142(host, guest, clock, out):
    if host is None or guest is None or not host.timelines or not guest.timelines:
        out.append("  needs both state timelines to tell a one-side pause from a shared one")
        return
    hr, gr = pause_runs(host, clock), pause_runs(guest, clock)
    both = []
    for a0, a1 in hr:
        for b0, b1 in gr:
            s, e = max(a0, b0), min(a1, b1)
            if e - s >= 2_000:
                both.append((s, e, a0, b0))
    host_only = sum(1 for a0, a1 in hr if not any(min(a1, b1) - max(a0, b0) > 0 for b0, b1 in gr))
    guest_only = sum(1 for b0, b1 in gr if not any(min(a1, b1) - max(a0, b0) > 0 for a0, a1 in hr))
    out.append(f"  paused stretches: host {len(hr)}, guest {len(gr)}; both paused together {len(both)};"
               f" host alone {host_only}; guest alone {guest_only}")
    screen = [(clock.common(e["wall"], "host"), e) for e in matches(host, re.compile(r"Coop guest pause intent applied source=(SCREEN|KEY) paused=true"))]
    opened = [(clock.common(e["wall"], "host"), e) for e in matches(host, re.compile(r"Coop host opened "))]
    by_cause = {}
    rows = []
    for s, e, a0, b0 in both:
        cause = None
        for t, entry in screen:
            if t is not None and s - 4_000 <= t <= s + 1_000:
                cause = "guest " + ("screen" if "SCREEN" in entry["text"] else "pause key")
        if cause is None:
            for t, entry in opened:
                if t is not None and s - 4_000 <= t <= s + 1_000:
                    cause = "host " + _short(entry["text"].replace("Coop host opened ", ""), 40)
        if cause is None:
            cause = "host side (own screen, dialog, pause key or auto-pause)" if a0 <= b0 else "guest first, no intent line"
        by_cause[cause.split(";")[0]] = by_cause.get(cause.split(";")[0], 0) + 1
        rows.append((e - s, s, e, cause))
    for cause, count in sorted(by_cause.items(), key=lambda kv: -kv[1]):
        out.append(f"    {count} x {cause}")
    for length, s, e, cause in sorted(rows, reverse=True)[:8]:
        out.append(f"    {clock.fmt(s)} both paused {length / 1000:.0f}s ({cause}); {shot_note((host, guest), s, clock)}")
    if not both:
        out.append("    no stretch where both were paused: menus did not hold the partner in these samples")


def check_132(host, guest, clock, out):
    for copy in (host, guest):
        if copy is None:
            continue
        on = matches(copy, RECORD_ANCHOR)
        debug = sum(1 for e in copy.entries if e["level"] == "DEBUG" and e["logger"].startswith("coop") and not e.get("cont"))
        out.append(f"  {copy.side}: REC1 record-mode line x{len(on)}, coop DEBUG lines {debug}"
                   + ("" if on else " -> record mode was not on in this log")
                   + (" -> no DEBUG lines: per-logger levels (see #132 comment)" if on and not debug else ""))
        lines = matches(copy, SHOT_LINE)
        where = {}
        for e in lines:
            m = SHOT_LINE.search(e["text"])
            where.setdefault(m.group(2), []).append(e["wall"])
        cadence = ", ".join(f"{w} {len(ts)} shots, spacing median {statistics.median(_intervals(ts)):.0f}s"
                            if len(ts) > 1 else f"{w} {len(ts)} shot" for w, ts in sorted(where.items()))
        files = len(copy.shots)
        logged = {(copy.launches[e["launch"]]["record_run"], int(SHOT_LINE.search(e["text"]).group(1))) for e in lines}
        on_disk = {(s["run"], s["n"]) for s in copy.shots}
        out.append(f"    REC2 {len(lines)} shot lines ({cadence or 'none'}); {files} .jpg in record-shots;"
                   f" logged but missing {len(logged - on_disk)}, on disk but not in this log {len(on_disk - logged)}"
                   " (newest 300 a launch are kept; a rolled log loses lines)")
        costs = [int(m.group(1)) for e in copy.entries for m in [re.search(r"(?:written in|KB in) (\d+) ms", e["text"])] if m]
        if costs:
            out.append(f"    REC3 shot cost median {statistics.median(costs)} ms, max {max(costs)} ms ({len(costs)} timed)")
        else:
            out.append("    REC3 no shot timing on this build (#139's branch adds it); judge by feel and the #139 block")
        bad = []
        for shot in copy.shots:
            with open(shot["file"], "rb") as handle:
                data = handle.read()
            if not (data.startswith(b"\xff\xd8") and data.rstrip(b"\x00").endswith(b"\xff\xd9")):
                bad.append(os.path.basename(shot["file"]))
        out.append(f"    REC4 {files - len(bad)}/{files} pictures are whole JPEGs" + (f"; broken: {', '.join(bad[:5])}" if bad else ""))


def check_140(host, guest, clock, out):
    out.append("  The log never lists the game's IntelManager, so a missing entry cannot be seen here: compare the two")
    out.append("  intel screens in the record shots nearest william's noted time (--at), same tab on both.")


def check_136(host, guest, clock, out):
    for copy in (host, guest):
        if copy is None:
            continue
        nex = bool(matches(copy, re.compile(r"\bexerelin\.")))
        crash = matches(copy, re.compile(r"Command \[Nex_\w+\] not found"))
        loaded = matches(copy, re.compile(r"Coop record mode on \(run|Coop selftest \w+ on: writing|Coop handshake accepted"))
        verdict = ("CRASHED on a bare Nex_ command (a build before PR #137)" if crash and not loaded else
                   "loaded a campaign" if loaded else "no sign that a campaign loaded")
        out.append(f"  {copy.side}: Nexerelin {'loaded' if nex else 'not seen (off?)'}; {verdict};"
                   f" {len(copy.launches)} launch(es) in the log")


CHECKS = {"136": check_136, "132": check_132, "139": check_139, "141": check_141, "142": check_142, "140": check_140}


# ---- the review ---------------------------------------------------------------------------------

def parse_at(values, clock, host, guest):
    """William's noted times 'HH:MM[:SS]' (Mac local time) as wall millis on the session's day."""
    if not values:
        return []
    walls = [e["wall"] for c in (host, guest) if c for e in c.entries if e["wall"] is not None]
    if not walls:
        return []
    zone = clock.zone or 0
    day = _utc(min(walls) / 1000 + zone * 60).date()
    out = []
    for value in values:
        for part in str(value).split(","):
            part = part.strip()
            if not part:
                continue
            bits = [int(b) for b in part.split(":")]
            while len(bits) < 3:
                bits.append(0)
            moment = datetime.datetime(day.year, day.month, day.day, bits[0], bits[1], bits[2])
            wall = calendar.timegm(moment.timetuple()) * 1000 - zone * 60_000
            if wall < min(walls) - 6 * 3600_000:
                wall += 86_400_000   # after midnight
            out.append((part, wall))
    return out


def clock_gap(host, guest):
    """Guest wall minus host wall at the shared handshake (ms), or None."""
    if host is None or guest is None:
        return None
    hosts = {HANDSHAKE.search(e["text"]).group(1): e["wall"] for e in matches(host, HANDSHAKE)}
    gaps = [e["wall"] - hosts[HANDSHAKE.search(e["text"]).group(1)] for e in matches(guest, HANDSHAKE)
            if hosts.get(HANDSHAKE.search(e["text"]).group(1)) is not None and e["wall"] is not None]
    return int(statistics.median(gaps)) if gaps else None


def review(paths, at=None, zone=None, show=5, workdir=None):
    """(text, data) for the zips/folders in paths."""
    own_tmp = workdir is None
    workdir = workdir or tempfile.mkdtemp(prefix="coopbot-review-")
    try:
        return _review(paths, at, zone, show, workdir)
    finally:
        if own_tmp:
            shutil.rmtree(workdir, ignore_errors=True)


def _review(paths, at, zone_override, show, workdir):
    host, guest, zone, notes = load(paths, workdir)
    zone_source = "from the zip's file times"
    if zone_override is not None:
        zone, zone_source = zone_override, "given with --utc-offset"
    finish_shot_times([c for c in (host, guest) if c], zone)
    gap = clock_gap(host, guest)
    clock = Clock(zone, gap if gap is not None and abs(gap) >= 1_000 else 0)
    out = ["coopbot review: a recorded two-Mac session (issue #144). Times are "
           + (f"Mac local time (UTC{zone / 60:+g}, {zone_source})" if zone is not None
              else "UTC (no zone found; pass --utc-offset)") + "."]
    data = {"zoneMinutes": zone, "clockGapMs": gap, "sides": {}, "issues": {}, "notes": notes}
    out.append("")
    out.append("== What was read")
    for copy in (host, guest):
        if copy is None:
            out.append("  (a side is missing: give both zips, one from each Mac)")
            continue
        walls = [e["wall"] for e in copy.entries if e["wall"] is not None]
        anchors = ", ".join(f"launch {l['index'] + 1}: {l['anchor'] or 'NO ANCHOR'}" for l in copy.launches)
        out.append(f"  {copy.side}: {os.path.basename(copy.source)} :: {copy.label} ({copy.role_why})")
        out.append(f"    logs {', '.join(os.path.basename(p) for p in copy.logs) or 'none'}; {len(copy.entries)} lines;"
                   f" {len(copy.launches)} launch(es) [{anchors}]")
        if walls:
            out.append(f"    from {clock.fmt(min(walls), True)} to {clock.fmt(max(walls), True)}")
        out.append(f"    timelines: {len(copy.timelines)} run(s), {sum(len(t.samples) for t in copy.timelines)} samples;"
                   f" record shots: {len(copy.shots)}")
        data["sides"][copy.side] = {"source": copy.source, "label": copy.label, "roleWhy": copy.role_why,
                                    "logs": [os.path.basename(p) for p in copy.logs], "lines": len(copy.entries),
                                    "launches": copy.launches, "shots": len(copy.shots)}
    for note in notes:
        out.append(f"  note: {note}")
    if gap is not None:
        out.append(f"  Clocks: the guest Mac logged the shared handshake {gap / 1000:+.2f} s after the host"
                   + (" (guest times below are shifted onto the host's clock)" if clock.guest_shift else " (close enough; not shifted)"))
    out.append("")
    build_section(host, guest, out)
    for issue, title in ISSUES:
        out.append(f"== {title}")
        issue_data = []
        CHECKS[issue](host, guest, clock, out)
        for suspect, label, copy, hits in pattern_hits(host, guest, issue):
            issue_data.append({"suspect": suspect, "label": label, "side": copy.side, "count": len(hits),
                               "matches": [{"time": clock.entry_time(e, copy), "wall": e["wall"],
                                            "at": f"{e['file']}:{e['line']}", "text": e["text"][:400]} for e in hits]})
            if not hits:
                continue
            out.append(f"  [{suspect}] {label} ({copy.side}): {len(hits)}")
            chosen = hits if show <= 0 or len(hits) <= show else hits[:show - 1] + hits[-1:]
            for e in chosen:
                if e is hits[-1] and len(hits) > show > 0:
                    out.append(f"      ... {len(hits) - show} more ...")
                wall = clock.common(e["wall"], copy.side)
                out.append(f"      {clock.entry_time(e, copy)} {e['file']}:{e['line']} {_short(e['text'], 140)}")
                out.append(f"        {shot_note((host, guest), wall, clock)}")
        silent = sorted({label for suspect, label, copy, hits in pattern_hits(host, guest, issue) if not hits}
                        - {label for suspect, label, copy, hits in pattern_hits(host, guest, issue) if hits})
        if silent:
            out.append("  not in either log: " + "; ".join(silent))
        data["issues"][issue] = issue_data
        out.append("")
    out.append("== Other problem lines (candidates for new issues; search open issues first)")
    for copy in (host, guest):
        if copy is None:
            continue
        lines = [e["raw"] for e in copy.entries]
        summary = logscan.summarize(lines)
        counts = ", ".join(f"{k} x{v}" for k, v in summary["problemCounts"].items()) or "none"
        out.append(f"  {copy.side}: {counts}; ERROR lines {len(summary['errorLines'])}")
        for item in summary["problems"][:show if show > 0 else 50]:
            out.append(f"    {item['kind']}: {_short(item['line'], 150)}")
        data["sides"][copy.side]["problems"] = summary["problemCounts"]
    out.append("")
    marks = parse_at(at, clock, host, guest)
    if marks:
        out.append("== Around william's noted times (2 min either side)")
        everything = re.compile("|".join(p for i, s, l, p, side in PATTERNS))
        for label, wall in marks:
            out.append(f"  {label} ({clock.fmt(wall, True)}): {shot_note((host, guest), wall, clock)}")
            near = []
            for copy in (host, guest):
                for e in matches(copy, everything) + [e for e in (copy.entries if copy else []) if e["level"] in ("WARN", "ERROR")
                                                      and not e.get("cont")]:
                    t = clock.common(e["wall"], copy.side)
                    if t is not None and abs(t - wall) <= 120_000:
                        near.append((t, copy.side, e))
            closest = sorted(near, key=lambda x: abs(x[0] - wall))[:25]
            for t, side, e in sorted(closest, key=lambda x: x[0]):
                out.append(f"    {side} {clock.fmt(t)} {_short(e['text'], 130)}")
            if not near:
                out.append("    no line from the issue patterns or any warning within 2 minutes")
        out.append("")
    return "\n".join(out), data


def write_json(path, data):
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(data, handle, indent=2, default=str)
