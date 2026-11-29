"""Is the mod the two games run built from this checkout?

The first Mac run of the drive runner had both games on a mod built 87 commits earlier: the guide said
`git pull` and left out `coop-mac.sh install`, so the runner was new and the games were not. Half the
campaign checks came back "skipped: this build has no ..." and nobody could tell from the report why.
Each game's `hello` names the commit its mod was built from (CoopBuildInfo); this compares it with the
checkout the runner runs from, and only counts commits that changed the mod's own code.
"""

import os
import re
import subprocess
import zipfile

# The checkout: archon-coop/test-bot/coopbot/ is three folders down.
REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
# The folders whose code ends up in the installed mods.
MOD_DIRS = ("starsector-coop", "cooperative-combat")


def installed(mod):
    """Read the installed mod's stamp, without loading classes or extracting the jar."""
    try:
        with zipfile.ZipFile(os.path.join(mod, "jars", "coop.jar")) as jar:
            manifest = jar.read("META-INF/MANIFEST.MF").decode("utf-8", "replace")
        # Manifest continuation lines belong to the preceding attribute.
        manifest = manifest.replace("\r\n", "\n").replace("\n ", "")
        fields = dict(line.split(": ", 1) for line in manifest.splitlines() if ": " in line)
        return fields.get("Coop-Git-Commit", "").strip() or None
    except (OSError, KeyError, zipfile.BadZipFile):
        return None


def check_installed(mod, copy="game", repo=REPO):
    build = installed(mod)
    lines = [f"Co-op build:  {copy}: {build or 'unknown (no readable jar stamp)'}"]
    why = stale(build, repo=repo) if build else "the installed mod's build could not be read"
    if why:
        lines.append(f"WARNING: {copy}: {why}. Run ./archon-coop/mac/coop-mac.sh install "
                     "and restart both games before testing; make a new pack for a Windows partner.")
    return "\n".join(lines)


def commit_of(build):
    """'0.2.2 5973f6d44412-dirty' -> '5973f6d44412'; None when the build names no commit."""
    match = re.search(r"(?<![0-9a-zA-Z])([0-9a-f]{7,40})(?:-dirty)?(?![0-9a-zA-Z])", build or "")
    return match.group(1) if match else None


def _git(repo, *args):
    try:
        return subprocess.run(["git", "-C", repo, *args], capture_output=True, text=True, timeout=15)
    except (OSError, subprocess.SubprocessError):
        return None


def stale(build, repo=REPO):
    """None when the games' mod is this checkout's (or it cannot be told), else why it is not, in words."""
    commit = commit_of(build)
    if not commit:
        return None
    head = _git(repo, "rev-parse", "--short=12", "HEAD")
    if head is None or head.returncode != 0:
        return None
    head = head.stdout.strip()
    if head.startswith(commit) or commit.startswith(head):
        return None
    known = _git(repo, "cat-file", "-e", commit + "^{commit}")
    if known is None:
        return None
    if known.returncode != 0:
        return (f"the games run the mod built from commit {commit}, which this checkout ({head}) does not have; "
                "it was built from another checkout")
    changed = _git(repo, "diff", "--quiet", commit, "HEAD", "--", *MOD_DIRS)
    if changed is None or changed.returncode == 0:
        # Only the docs or the runner moved on since the build: the mod is the same.
        return None
    count = _git(repo, "rev-list", "--count", f"{commit}..HEAD")
    behind = count.stdout.strip() if count is not None and count.returncode == 0 else "some"
    return (f"the games run the mod built from commit {commit}, {behind} commits behind this checkout ({head}), "
            "and the mod's code changed since")
