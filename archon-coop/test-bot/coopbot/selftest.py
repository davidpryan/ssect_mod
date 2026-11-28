"""Reading the timelines the mod's self-test writes (-Dcoop.selftest=record|script).

Each copy writes saves/common/coop_selftest_<run>_<n>.json.data (up to 300 samples each) and
coop_selftest_<run>_markets.json.data (the latest market owners). A run is one game load.
"""

import glob
import json
import os
import re
from dataclasses import dataclass, field

FILE = re.compile(r"coop_selftest_(\d+)_(\d+|markets)\.json(\.data)?$")


@dataclass
class Timeline:
    run_id: str
    folder: str
    mode: str = ""
    role: str = ""
    samples: list = field(default_factory=list)
    marks: list = field(default_factory=list)
    battles: list = field(default_factory=list)
    markets: dict = None
    files: list = field(default_factory=list)

    @property
    def start(self):
        return self.samples[0]["t"] if self.samples else None

    @property
    def end(self):
        return self.samples[-1]["t"] if self.samples else None

    def session_samples(self):
        return [s for s in self.samples if s.get("session")]

    def at(self, t, within=3000):
        """The sample nearest to epoch-millis t, or None if none is within `within` ms."""
        best = None
        for sample in self.samples:
            gap = abs(sample["t"] - t)
            if gap <= within and (best is None or gap < abs(best["t"] - t)):
                best = sample
        return best

    def mark(self, step):
        for row in self.marks:
            if row.get("step") == step:
                return row
        return None

    def describe(self):
        span = (self.end - self.start) / 1000 if self.samples else 0
        return (f"run {self.run_id} ({self.role or '?'}, {self.mode or '?'}): {len(self.samples)} samples over "
                f"{span / 60:.1f} min, {len(self.marks)} script marks, {len({b.get('battle') for b in self.battles})} "
                f"battle(s), files in {self.folder}")


def common_folder(path):
    """Accepts an app, a saves folder, a saves/common folder or a single file; returns saves/common."""
    path = os.path.abspath(os.path.expanduser(path))
    if os.path.isfile(path):
        return os.path.dirname(path)
    for candidate in (path, os.path.join(path, "common"), os.path.join(path, "saves", "common")):
        if os.path.isdir(candidate) and glob.glob(os.path.join(candidate, "coop_selftest_*")):
            return candidate
    for candidate in (os.path.join(path, "saves", "common"), os.path.join(path, "common"), path):
        if os.path.isdir(candidate):
            return candidate
    return path


def runs(folder):
    """{run_id: [paths]} of every self-test file in a saves/common folder."""
    out = {}
    for path in glob.glob(os.path.join(folder, "coop_selftest_*")):
        match = FILE.search(os.path.basename(path))
        if match:
            out.setdefault(match.group(1), []).append(path)
    return out


def load(path, run_id=None, role=None):
    """The newest run (or run_id) under path, merged from its chunk files. None when there is none.

    role ("HOST" or "GUEST") picks the newest run recorded in that role, for when both copies share
    one saves folder.
    """
    folder = common_folder(path)
    found = runs(folder)
    if not found:
        return None
    if run_id is not None:
        return _load(folder, str(run_id), found[str(run_id)]) if str(run_id) in found else None
    for candidate in sorted(found, key=int, reverse=True):
        timeline = _load(folder, candidate, found[candidate])
        if role is None or timeline.role == role:
            return timeline
    return None


def load_all(path):
    """Every run under path, oldest first."""
    folder = common_folder(path)
    found = runs(folder)
    return [_load(folder, run_id, found[run_id]) for run_id in sorted(found, key=int)]


def _load(folder, run_id, paths):
    timeline = Timeline(run_id=run_id, folder=folder)
    chunks = []
    for file_path in sorted(paths):
        match = FILE.search(os.path.basename(file_path))
        try:
            with open(file_path, encoding="utf-8", errors="replace") as handle:
                data = json.load(handle)
        except (OSError, ValueError):
            continue  # a chunk caught mid-write or truncated: the others still count
        if not isinstance(data, dict):
            continue
        timeline.files.append(file_path)
        if match.group(2) == "markets":
            timeline.markets = data
        else:
            chunks.append((int(match.group(2)), data))
    for _index, data in sorted(chunks, key=lambda item: item[0]):
        timeline.mode = data.get("mode") or timeline.mode
        timeline.samples.extend(s for s in data.get("samples") or [] if isinstance(s, dict) and "t" in s)
        timeline.marks.extend(data.get("marks") or [])
        timeline.battles.extend(data.get("battles") or [])
    timeline.samples.sort(key=lambda s: s["t"])
    roles = [s.get("role") for s in timeline.samples if s.get("role") not in (None, "", "NONE")]
    timeline.role = roles[-1] if roles else (chunks[-1][1].get("role") if chunks else "")
    return timeline


def overlap(a, b):
    """Milliseconds two recordings ran at the same time (negative: the gap between them)."""
    if not a.samples or not b.samples:
        return float("-inf")
    return min(a.end, b.end) - max(a.start, b.start)


def pair(host_path, guest_path, host_run=None, guest_run=None):
    """(host, guest) recordings of one session. The host is its newest HOST run (or host_run); the
    guest is the GUEST run that overlaps it most (or guest_run). A guest copy made with cp -R also
    holds the host's older runs; those say HOST inside and are never taken as the guest's."""
    host = load(host_path, run_id=host_run, role=None if host_run else "HOST")
    if host is None and host_run is None:
        host = load(host_path)
    if guest_run is not None:
        return host, load(guest_path, run_id=guest_run)
    guests = [t for t in load_all(guest_path) if t.role == "GUEST"] if guest_path else []
    if host is not None:
        guests = [t for t in guests if not (t.folder == host.folder and t.run_id == host.run_id)]
    if not guests:
        return host, None
    if host is None or not host.samples:
        return host, guests[-1]
    return host, max(guests, key=lambda t: (overlap(host, t), int(t.run_id)))
