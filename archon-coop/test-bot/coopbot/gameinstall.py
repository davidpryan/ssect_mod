"""Finding a Starsector install and reading how it starts its JVM.

The bot never edits, starts or copies the install. It reads the launch script (macOS app bundle,
Linux starsector.sh) or vmparams (Windows) to learn the java command line: which -D flags are set,
the classpath, and where the game keeps mods, saves and logs.
"""

import glob
import os
import plistlib
import re
import shlex
import subprocess
from dataclasses import dataclass, field

from coopbot.util import BotError, expand

MAIN_CLASS = "com.fs.starfarer.StarfarerLauncher"

# The four folders Starsector reads from these properties (they are on every platform's own
# launch line).
PATH_PROPS = {
    "saves": "com.fs.starfarer.settings.paths.saves",
    "screenshots": "com.fs.starfarer.settings.paths.screenshots",
    "mods": "com.fs.starfarer.settings.paths.mods",
    "logs": "com.fs.starfarer.settings.paths.logs",
}

MAC_CANDIDATES = [
    "/Applications/Starsector.app",
    "~/Applications/Starsector.app",
    "~/Desktop/Starsector.app",
    "~/Downloads/Starsector.app",
    "~/Games/Starsector.app",
    "/Applications/Starsector/Starsector.app",
]


@dataclass
class LaunchSpec:
    layout: str            # mac-script, mac-plist, linux, windows
    source: str            # the file the command line came from
    cwd: str               # the JVM's working directory
    java: str              # absolute path of the java binary
    args: list = field(default_factory=list)  # everything after the java binary

    def prop(self, name):
        """Value of -D<name>=... on the line, or None."""
        prefix = "-D" + name + "="
        for token in self.args:
            if token.startswith(prefix):
                return token[len(prefix):]
        return None

    def path_prop(self, key):
        """A PATH_PROPS folder resolved against the JVM's working directory, or None if absent."""
        value = self.prop(PATH_PROPS[key])
        if value is None:
            return None
        return os.path.normpath(os.path.join(self.cwd, value.replace("\\", "/")))


@dataclass
class GameInstall:
    root: str              # the .app bundle, or the install folder
    layout: str
    core: str              # folder holding starfarer.api.jar
    launch: LaunchSpec

    def default_dir(self, key):
        """Where the unmodified game keeps mods/saves/logs/screenshots."""
        resolved = self.launch.path_prop(key)
        if resolved:
            return resolved
        if key == "logs":
            return self.launch.cwd
        return os.path.normpath(os.path.join(self.launch.cwd, "..", key))

    def describe(self):
        return {
            "root": self.root,
            "layout": self.layout,
            "core": self.core,
            "launchSource": self.launch.source,
            "javaCwd": self.launch.cwd,
            "java": self.launch.java,
            "args": self.launch.args,
            "defaultDirs": {key: self.default_dir(key) for key in PATH_PROPS},
        }


# ---- discovery --------------------------------------------------------------------------------

def find_game(explicit=None, mdfind=True):
    """The install to use: explicit path, else the usual places, else Spotlight (macOS)."""
    candidates = []
    if explicit:
        path = expand(explicit)
        if os.path.isdir(path) and not path.endswith(".app"):
            inner = sorted(glob.glob(os.path.join(path, "*.app")))
            inner = [p for p in inner if "starsector" in os.path.basename(p).lower()]
            candidates.extend(inner)
        candidates.append(path)
    else:
        candidates.extend(expand(p) for p in MAC_CANDIDATES)
        if mdfind and os.path.exists("/usr/bin/mdfind"):
            try:
                found = subprocess.run(
                    ["/usr/bin/mdfind", "kMDItemFSName == 'Starsector.app'"],
                    capture_output=True, text=True, timeout=15).stdout.split("\n")
                candidates.extend(p for p in found if p.strip())
            except (OSError, subprocess.SubprocessError):
                pass
    tried = []
    for candidate in candidates:
        if candidate in tried:
            continue
        tried.append(candidate)
        install = inspect(candidate)
        if install:
            return install
    raise BotError("No Starsector install found. Looked in:\n  " + "\n  ".join(tried)
                   + "\nPass --host or --guest with the path to Starsector.app or the install folder.")


def inspect(path):
    """A GameInstall for a path, or None when it is not a Starsector install."""
    if not path or not os.path.isdir(path):
        return None
    if path.endswith(".app") or os.path.isdir(os.path.join(path, "Contents")):
        return inspect_mac_app(path)
    if os.path.isfile(os.path.join(path, "starsector.sh")):
        return inspect_linux(path)
    if os.path.isfile(os.path.join(path, "vmparams")) and os.path.isdir(os.path.join(path, "starsector-core")):
        return inspect_windows(path)
    return None


def find_core(root, cwd_hint=None):
    """The folder holding starfarer.api.jar (the -PstarsectorCore folder for builds)."""
    if cwd_hint and os.path.isfile(os.path.join(cwd_hint, "starfarer.api.jar")):
        return cwd_hint
    for folder, dirs, files in os.walk(root):
        if "starfarer.api.jar" in files:
            return folder
        depth = folder[len(root):].count(os.sep)
        if depth >= 5:
            dirs[:] = []
    return None


def inspect_mac_app(app):
    plist_path = os.path.join(app, "Contents", "Info.plist")
    info = {}
    if os.path.isfile(plist_path):
        try:
            with open(plist_path, "rb") as handle:
                info = plistlib.load(handle)
        except (OSError, plistlib.InvalidFileException, ValueError):
            info = {}
    macos_dir = os.path.join(app, "Contents", "MacOS")
    executable = info.get("CFBundleExecutable")
    script = os.path.join(macos_dir, executable) if executable else None
    if not (script and os.path.isfile(script)):
        scripts = sorted(glob.glob(os.path.join(macos_dir, "*.sh")))
        script = scripts[0] if scripts else script
    spec = None
    if script and os.path.isfile(script) and _is_text(script):
        with open(script, encoding="utf-8", errors="replace") as handle:
            spec = parse_launch_script(handle.read(), script, layout="mac-script")
    if spec is None and info:
        spec = parse_mac_plist(info, app, plist_path)
    if spec is None:
        return None
    core = find_core(app, spec.cwd)
    if core is None:
        return None
    spec.cwd = fit_cwd(spec, [spec.cwd, core, macos_dir, os.path.join(app, "Contents", "Resources"),
                              os.path.join(app, "Contents"), app])
    return GameInstall(root=app, layout=spec.layout, core=core, launch=spec)


def fit_cwd(spec, candidates):
    """The working folder in which the launch line's relative classpath entries exist.

    A launch script can reach its folder in ways the parser does not follow; the game itself runs
    where its jars resolve, so that folder wins. Keeps the parsed folder on a tie.
    """
    classpath = []
    for flag in ("-classpath", "-cp"):
        if flag in spec.args and spec.args.index(flag) + 1 < len(spec.args):
            classpath = spec.args[spec.args.index(flag) + 1].split(":")
            break
    relative = [e for e in classpath if e and not os.path.isabs(e)]
    if not relative:
        return spec.cwd

    def score(folder):
        return sum(os.path.isfile(os.path.normpath(os.path.join(folder, e))) for e in relative)
    best, best_score = spec.cwd, score(spec.cwd)
    for folder in candidates:
        if folder and os.path.isdir(folder) and score(folder) > best_score:
            best, best_score = folder, score(folder)
    return best


def inspect_linux(root):
    script = os.path.join(root, "starsector.sh")
    with open(script, encoding="utf-8", errors="replace") as handle:
        spec = parse_launch_script(handle.read(), script, layout="linux")
    if spec is None:
        return None
    core = find_core(root, spec.cwd)
    return GameInstall(root=root, layout="linux", core=core, launch=spec) if core else None


def inspect_windows(root):
    vmparams = os.path.join(root, "vmparams")
    with open(vmparams, encoding="utf-8", errors="replace") as handle:
        line = " ".join(handle.read().split())
    tokens = shlex.split(line.replace("\\", "/"), posix=True)
    if not tokens or MAIN_CLASS not in tokens:
        return None
    cwd = os.path.join(root, "starsector-core")
    java = os.path.join(root, "jre", "bin", "java.exe")
    spec = LaunchSpec("windows", vmparams, cwd, java, tokens[1:])
    return GameInstall(root=root, layout="windows", core=cwd, launch=spec)


def _is_text(path):
    with open(path, "rb") as handle:
        head = handle.read(512)
    return head.startswith(b"#!") or (b"\0" not in head and b"java" in head)


# ---- launch-script parsing --------------------------------------------------------------------

_SCRIPT_DIR_IDIOMS = [
    r'\$\(\s*cd\s+"?\$\(\s*dirname\s+"?\$0"?\s*\)"?\s*(?:&&|;)\s*pwd(?:\s+-P)?\s*\)',
    r'\$\(\s*dirname\s+"?\$\{?0\}?"?\s*\)',
    r'`\s*dirname\s+"?\$0"?\s*`',
    r'\$\{0%/\*\}',
]


def _expand(text, env, script_path):
    script_dir = os.path.dirname(os.path.abspath(script_path))
    for idiom in _SCRIPT_DIR_IDIOMS:
        text = re.sub(idiom, lambda _m: script_dir, text)
    text = re.sub(r'\$\{?0\}?(?![\w%])', lambda _m: script_path, text)

    def var(match):
        name = match.group(1) or match.group(2)
        if name in env:
            return env[name]
        return os.environ.get(name, match.group(0) if name not in ("@", "*") else "")
    return re.sub(r'\$\{(\w+)\}|\$(\w+|@|\*)', var, text)


def _split_command(line):
    """Cut a shell line at the first ; && || that is outside quotes."""
    out, quote, i = [], None, 0
    while i < len(line):
        c = line[i]
        if quote:
            if c == quote:
                quote = None
        elif c in "'\"":
            quote = c
        elif c == ";" or line.startswith("&&", i) or line.startswith("||", i):
            break
        out.append(c)
        i += 1
    return "".join(out).strip()


def parse_launch_script(text, script_path, layout="mac-script"):
    """Reads the java command out of a launch script: tracks cd and VAR= lines up to the java line.

    Returns None when no line starts the game's main class.
    """
    script_path = os.path.abspath(script_path)
    joined = re.sub(r"\\\r?\n", " ", text)
    env = {}
    cwd = os.path.dirname(script_path)
    for raw in joined.splitlines():
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        line = _split_command(line) if MAIN_CLASS not in line else line
        cd = re.match(r"^cd\s+(.+)$", line)
        if cd:
            target = shlex.split(_expand(cd.group(1), env, script_path))
            if target:
                cwd = os.path.normpath(os.path.join(cwd, os.path.expanduser(target[0])))
            continue
        if MAIN_CLASS in line:
            tokens = shlex.split(_expand(line, env, script_path))
            # "$@" (the script's own arguments) expands to nothing here; drop what is left of it.
            tokens = [t for t in tokens if t not in ("$@", '"$@"', "")]
            while tokens and (tokens[0] in ("exec", "nohup", "command") or re.match(r"^\w+=", tokens[0])):
                tokens.pop(0)
            if not tokens:
                return None
            java = tokens[0]
            if not os.path.isabs(java):
                candidate = os.path.normpath(os.path.join(cwd, java))
                java = candidate if os.path.exists(candidate) or "/" in tokens[0] else tokens[0]
            return LaunchSpec(layout, script_path, cwd, java, tokens[1:])
        assign = re.match(r"^(?:export\s+)?(\w+)=(.*)$", line)
        if assign:
            value = shlex.split(_expand(assign.group(2), env, script_path) or "''")
            env[assign.group(1)] = value[0] if value else ""
    return None


def parse_mac_plist(info, app, plist_path):
    """Java-application-bundler style bundles keep the JVM options in Info.plist."""
    java_dict = info.get("Java") if isinstance(info.get("Java"), dict) else {}
    main = info.get("JVMMainClassName") or java_dict.get("MainClass")
    if main != MAIN_CLASS:
        return None
    options = list(info.get("JVMOptions") or java_dict.get("VMOptions") or [])
    if isinstance(options, str):
        options = options.split()
    classpath = info.get("JVMClassPath") or java_dict.get("ClassPath") or []
    if isinstance(classpath, list):
        classpath = ":".join(classpath)
    app_root = os.path.join(app, "Contents")
    workdir = info.get("WorkingDirectory") or java_dict.get("WorkingDirectory") or "$APP_ROOT/Contents/Resources/Java"
    workdir = workdir.replace("$APP_ROOT", app).replace("$JAVAROOT", os.path.join(app_root, "Java"))
    classpath = classpath.replace("$APP_ROOT", app).replace("$JAVAROOT", os.path.join(app_root, "Java"))
    javas = sorted(glob.glob(os.path.join(app_root, "PlugIns", "*", "Contents", "Home", "bin", "java"))
                   + glob.glob(os.path.join(app_root, "Home", "bin", "java")))
    java = javas[0] if javas else "java"
    args = [o.replace("$APP_ROOT", app) for o in options]
    if classpath:
        args += ["-classpath", classpath]
    args.append(MAIN_CLASS)
    return LaunchSpec("mac-plist", plist_path, workdir, java, args)


# ---- facts the doctor reports ------------------------------------------------------------------

VERSION_LINE = re.compile(r"Starting Starsector (\S+)")


def version_from_log(path):
    """The game version from the first 'Starting Starsector <v>' line of a starsector.log."""
    try:
        with open(path, encoding="utf-8", errors="replace") as handle:
            for _ in range(400):
                line = handle.readline()
                if not line:
                    break
                match = VERSION_LINE.search(line)
                if match:
                    return match.group(1)
    except OSError:
        return None
    return None
