"""Read-only checks of the two game copies before a test evening.

Nothing here writes to a game copy, starts it or changes a setting. Every finding names the file it
came from, so the fix (usually `coop-mac.sh install`, `guest-copy` or `role`) is the person's call.
"""

import glob
import os
from dataclasses import dataclass, field

from coopbot import gameinstall, logscan, selftest
from coopbot.util import load_loose_file, tree_digest

OK, WARN, FAIL, INFO = "ok", "warn", "FAIL", "info"

HOST_APP = "/Applications/Starsector.app"
GUEST_APP = "~/Applications/Starsector-Guest.app"
GAME_VERSION = "0.98.5a-RC9"
NEEDED_MODS = {"coop": "Starsector Coop V1", "CoOpCombat": "Cooperative Combat", "lunalib": "LunaLib"}


@dataclass
class Copy:
    """Where one copy of the game keeps everything the bot reads."""
    name: str
    path: str
    install: object = None
    mods: str = None
    saves: str = None
    log: str = None
    role: str = None
    seed: str = None
    mod_ids: dict = field(default_factory=dict)
    enabled: list = field(default_factory=list)
    common: str = None     # saves/common, or the folder of sent files that holds the recordings
    looked: list = field(default_factory=list)   # every saves/common folder considered
    findings: list = field(default_factory=list)

    def add(self, status, what, detail=""):
        self.findings.append({"status": status, "what": what, "detail": detail})


def locate(name, path, log=None):
    """A Copy for an app bundle, an install folder, or a folder of files someone sent back."""
    path = os.path.abspath(os.path.expanduser(path)) if path else None
    copy = Copy(name=name, path=path)
    if not path or not os.path.exists(path):
        copy.log = log
        return copy
    copy.install = gameinstall.inspect(path) if os.path.isdir(path) else None
    if copy.install:
        mods = copy.install.default_dir("mods")
        for candidate in (mods, os.path.join(path, "mods"), os.path.join(os.path.dirname(path), "mods")):
            if candidate and os.path.isdir(candidate):
                copy.mods = candidate
                break
        launch_saves = copy.install.default_dir("saves")
        saves = [launch_saves, os.path.join(path, "saves")]
        if copy.mods:
            saves.append(os.path.join(os.path.dirname(copy.mods), "saves"))
        saves += [os.path.join(path, "Contents", "saves"), os.path.join(os.path.dirname(path), "saves")]
        copy.looked = _unique(os.path.join(s, "common") for s in saves)
        copy.common = _best_common(copy.looked) or os.path.join(launch_saves, "common")
        copy.saves = os.path.dirname(copy.common)
        logs = copy.install.default_dir("logs")
        candidates = _unique(os.path.join(d, "starsector.log") for d in
                             [logs, os.path.join(path, "logs"), copy.install.launch.cwd, copy.install.core, path]
                             + ([os.path.join(os.path.dirname(copy.mods), "logs")] if copy.mods else []))
    else:
        # A folder of files: saves/common contents and a starsector.log, as `collect` writes them.
        copy.common = selftest.common_folder(path)
        copy.saves = os.path.dirname(copy.common) if os.path.basename(copy.common) == "common" else None
        candidates = [os.path.join(path, "starsector.log")] if os.path.isdir(path) else [path]
    found = sorted((c for c in candidates if os.path.isfile(c)), key=os.path.getmtime, reverse=True)
    if not found and os.path.isdir(path):
        found = _find(path, "starsector.log", depth=6)
    copy.log = log or (found[0] if found else candidates[0])
    return copy


def _unique(items):
    out = []
    for item in items:
        item = os.path.normpath(item)
        if item not in out:
            out.append(item)
    return out


def _best_common(folders):
    """The saves/common folder the game really writes: one with recordings, else one with the
    mod's options file or any .data file, else the first that exists."""
    existing = [f for f in folders if os.path.isdir(f)]
    for test in (lambda f: selftest.runs(f),
                 lambda f: os.path.isfile(os.path.join(f, "coop_options.json.data")),
                 lambda f: any(n.endswith(".data") for n in os.listdir(f))):
        for folder in existing:
            if test(folder):
                return folder
    return existing[0] if existing else None


def find_recordings(root, depth=6, limit=20):
    """Self-test files anywhere under root (mods and graphics skipped), for when none are where expected."""
    out = []
    if not root or not os.path.isdir(root):
        return out
    for folder, dirs, files in os.walk(root):
        if folder[len(root):].count(os.sep) >= depth:
            dirs[:] = []
        dirs[:] = [d for d in dirs if d not in ("mods", "graphics", "sounds", "data", "Home", "native")]
        out += [os.path.join(folder, n) for n in files if selftest.FILE.search(n)]
        if len(out) >= limit:
            break
    return sorted(out)[:limit]


def _find(root, name, depth):
    out = []
    for folder, dirs, files in os.walk(root):
        if folder[len(root):].count(os.sep) >= depth:
            dirs[:] = []
        dirs[:] = [d for d in dirs if d not in ("mods", "saves", "graphics", "sounds", "data")]
        if name in files:
            out.append(os.path.join(folder, name))
    return out


def _classpath(args):
    for flag in ("-classpath", "-cp"):
        if flag in args:
            index = args.index(flag)
            if index + 1 < len(args):
                return args[index + 1].split(":")
    return []


def _mod_info(folder):
    path = os.path.join(folder, "mod_info.json")
    try:
        return load_loose_file(path)
    except (OSError, ValueError):
        return None


def _mods_by_id(mods):
    out = {}
    for info_path in glob.glob(os.path.join(mods, "*", "mod_info.json")):
        folder = os.path.dirname(info_path)
        info = _mod_info(folder)
        if isinstance(info, dict) and info.get("id"):
            out[info["id"]] = (folder, info)
    return out


def _version_matches(game, wanted):
    if not game or not wanted:
        return None
    game, wanted = game.strip().lower(), str(wanted).strip().lower()
    return game == wanted or game.startswith(wanted) or wanted.startswith(game)


def check_copy(copy, expected_version=GAME_VERSION):
    if not copy.path or not os.path.exists(copy.path):
        copy.add(FAIL, "game copy", f"nothing at {copy.path}")
        return copy
    if copy.install is None:
        copy.add(INFO, "game copy", f"{copy.path} is not a game install; reading it as a folder of sent files")
    else:
        launch = copy.install.launch
        copy.add(OK, "game copy", f"{copy.install.root} (start file {launch.source})")
        classpath = _classpath(launch.args)
        forks = [i for i, entry in enumerate(classpath) if entry.endswith("coop-forks.jar")]
        if not forks:
            copy.add(FAIL, "coop-forks.jar on the classpath", f"not on the -classpath line of {launch.source}; "
                     "run coop-mac.sh install (or guest-copy for the second copy)")
        elif forks[0] != 0:
            copy.add(FAIL, "coop-forks.jar on the classpath", f"entry {forks[0] + 1}, it must be first")
        else:
            jar = os.path.normpath(os.path.join(launch.cwd, classpath[0]))
            copy.add(OK if os.path.isfile(jar) else FAIL, "coop-forks.jar on the classpath",
                     "first" + ("" if os.path.isfile(jar) else f", but {jar} does not exist"))
        host_port, connect = launch.prop("coop.hostPort"), launch.prop("coop.connectHost")
        role = "both" if host_port and connect else "host" if host_port else "guest" if connect else "off"
        copy.add(FAIL if role == "both" else INFO, "role", {
            "host": f"host on port {host_port}",
            "guest": f"joins {connect}:{launch.prop('coop.connectPort') or '?'}",
            "off": "no role flags (both role and lobby work from the menu too)",
            "both": "host and guest flags on one copy"}[role])
        copy.role = role
        copy.seed = launch.prop("coop.newGameSeed")
        mode = launch.prop("coop.selftest")
        parsed = (mode or "").strip().lower()
        known = parsed in ("record", "on", "true", "script")
        copy.add(OK if known else WARN, "self-test switch",
                 f"-Dcoop.selftest={mode}" + ("" if known else " is not record or script, so nothing is recorded")
                 if mode is not None else "not on the launch line; add -Dcoop.selftest=record next to the role "
                 "flags for coopbot analyze (README, Turning the recorder on)")
    if copy.mods and os.path.isdir(copy.mods):
        by_id = _mods_by_id(copy.mods)
        enabled_path = os.path.join(copy.mods, "enabled_mods.json")
        try:
            enabled = load_loose_file(enabled_path).get("enabledMods") or []
        except (OSError, ValueError, AttributeError):
            enabled = []
        for mod_id, label in NEEDED_MODS.items():
            if mod_id not in by_id:
                copy.add(FAIL, f"{label} installed", f"no mod with id {mod_id} in {copy.mods}")
            elif mod_id not in enabled:
                copy.add(FAIL, f"{label} enabled", f"installed but not ticked ({enabled_path})")
            else:
                folder, info = by_id[mod_id]
                missing = [j for j in info.get("jars") or [] if not os.path.isfile(os.path.join(folder, j))]
                copy.add(FAIL if missing else OK, f"{label}", f"{info.get('version', '?')} in {folder}"
                         + (f"; missing jar(s) {missing}" if missing else ""))
        if "nexerelin" in by_id:
            copy.add(INFO, "Nexerelin", f"{by_id['nexerelin'][1].get('version', '?')} installed, "
                     + ("ticked" if "nexerelin" in enabled else "not ticked"))
        copy.mod_ids = by_id
        copy.enabled = enabled
    elif copy.install is not None:
        copy.add(FAIL, "mods folder", f"not found for {copy.path}")
    version = gameinstall.version_from_log(copy.log) if copy.log else None
    if version:
        coop = copy.mod_ids.get("coop")
        wanted = coop[1].get("gameVersion") if coop else None
        matches = _version_matches(version, wanted)
        copy.add(OK if _version_matches(version, expected_version) else WARN, "game version",
                 f"{version} (from {copy.log})" + ("" if _version_matches(version, expected_version)
                                                   else f"; the Archon track targets {expected_version}"))
        if matches is False:
            copy.add(FAIL, "coop mod built for this game", f"mod_info gameVersion {wanted}, game {version}")
    else:
        copy.add(WARN, "starsector.log", f"no 'Starting Starsector' line in {copy.log}; start the game once")
    if copy.log and os.path.isfile(copy.log):
        with open(copy.log, encoding="utf-8", errors="replace") as handle:
            lines = handle.read().splitlines()
        summary = logscan.summarize(lines)
        selftest_on = [line for line in lines if "Coop selftest " in line and " on: writing " in line]
        if selftest_on:
            copy.add(OK, "self-test ran", selftest_on[-1].strip()[-160:])
        if summary["problemCounts"]:
            copy.add(WARN, "problems in the log", ", ".join(f"{k} x{v}" for k, v in summary["problemCounts"].items())
                     + "; coopbot logs shows them")
    if copy.common and os.path.isdir(copy.common):
        found = selftest.runs(copy.common)
        if found:
            newest = selftest.load(copy.common)
            copy.add(INFO, "self-test recordings", f"{len(found)} run(s) in {copy.common}; newest: {newest.describe()}")
        else:
            copy.add(INFO, "self-test recordings", f"none yet in {copy.common}")
    return copy


def compare(host, guest):
    """Findings about the pair: same mods, matching roles and seed, separate saves."""
    out = []
    if not (host.install and guest.install):
        return out
    if os.path.realpath(host.path) == os.path.realpath(guest.path):
        out.append({"status": FAIL, "what": "two copies", "detail": "host and guest are the same app"})
        return out
    roles = (host.role, guest.role)
    if roles not in (("host", "guest"), ("off", "off"), ("host", "off"), ("off", "guest")):
        out.append({"status": WARN, "what": "roles", "detail": f"host copy is {roles[0]}, guest copy is {roles[1]}; "
                    "run coop-mac.sh role APP host and role COPY guest"})
    if host.install.launch.prop("coop.hostPort") and guest.install.launch.prop("coop.connectPort") and \
            host.install.launch.prop("coop.hostPort") != guest.install.launch.prop("coop.connectPort"):
        out.append({"status": FAIL, "what": "port", "detail": "the guest joins a different port than the host opens"})
    if host.seed != guest.seed:
        out.append({"status": WARN, "what": "new game seed",
                    "detail": f"{host.seed} vs {guest.seed}; a New Game on both needs the same seed"})
    if host.saves and guest.saves and os.path.realpath(host.saves) == os.path.realpath(guest.saves):
        out.append({"status": INFO, "what": "saves", "detail": "both copies share one saves folder; analyze picks "
                    "each copy's run by its role"})
    for mod_id, label in NEEDED_MODS.items():
        a = host.mod_ids.get(mod_id)
        b = guest.mod_ids.get(mod_id)
        if not a or not b:
            continue
        if os.path.realpath(a[0]) == os.path.realpath(b[0]):
            out.append({"status": OK, "what": f"{label} identical", "detail": "both copies read the same folder"})
            continue
        same = tree_digest(a[0], skip_names=_SKIP) == tree_digest(b[0], skip_names=_SKIP)
        out.append({"status": OK if same else FAIL, "what": f"{label} identical",
                    "detail": "same files in both copies" if same else
                    f"{a[0]} and {b[0]} differ; the handshake will refuse the guest. Reinstall into both"})
    ticked = [m for m in host.enabled if m not in guest.enabled] + [m for m in guest.enabled if m not in host.enabled]
    if ticked:
        out.append({"status": WARN, "what": "enabled mods", "detail": "ticked in one copy only: " + ", ".join(sorted(set(ticked)))})
    return out


_SKIP = ("enabled_mods.json", ".DS_Store", "coop_options.json")


def run(host_path=HOST_APP, guest_path=GUEST_APP, host_log=None, guest_log=None):
    host = check_copy(locate("host", host_path, host_log))
    guest = check_copy(locate("guest", guest_path, guest_log)) if guest_path else None
    pair = compare(host, guest) if guest else []
    return host, guest, pair


def text(host, guest, pair):
    out = []
    for copy in (host, guest):
        if copy is None:
            continue
        out.append(f"== {copy.name}: {copy.path}")
        out += [f"  {f['status']:<4} {f['what']}: {f['detail']}" for f in copy.findings]
    if pair:
        out.append("== both")
        out += [f"  {f['status']:<4} {f['what']}: {f['detail']}" for f in pair]
    bad = sum(f["status"] == FAIL for f in (host.findings + (guest.findings if guest else []) + pair))
    out.append("")
    out.append(f"{bad} problem(s) to fix before testing." if bad else "Nothing blocks a test. The bot changed nothing.")
    return "\n".join(out)


def as_json(host, guest, pair):
    def one(copy):
        return None if copy is None else {"path": copy.path, "mods": copy.mods, "saves": copy.saves, "log": copy.log,
                                          "findings": copy.findings}
    return {"host": one(host), "guest": one(guest), "both": pair}

