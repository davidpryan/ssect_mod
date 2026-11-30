"""The prebuilt Mac release (issue #148): coop-mac.sh release, the double-click installer and the
uninstaller, run here against a fake game with node standing in for osascript's JavaScript.

What this cannot cover: osascript itself (the dialogs and the JXA file calls in coop-install.js),
macOS's bash 3.2, Gatekeeper, and the real LazyLib/LunaLib downloads. Those are live checks.
"""

import hashlib
import json
import os
import re
import shutil
import stat
import subprocess
import tempfile
import unittest
import zipfile

from tests import fakes

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
MAC = os.path.join(REPO, "archon-coop", "mac")
COOP_MAC = os.path.join(MAC, "coop-mac.sh")
RELEASE = os.path.join(MAC, "release")
JS = os.path.join(RELEASE, "coop-install.js")
NODE = shutil.which("node")
GAME = "0.98.5a-RC9"


def read(path):
    with open(path, encoding="utf-8") as handle:
        return handle.read()


def load(path):
    return json.loads(read(path))


def save(path, data):
    with open(path, "w", encoding="utf-8") as handle:
        json.dump(data, handle)


def node(*args, check=True):
    result = subprocess.run([NODE, JS, *args], capture_output=True, text=True)
    if check and result.returncode != 0:
        raise AssertionError("coop-install.js %s failed: %s" % (args[0], result.stderr))
    return result


def coop_mac_python(function):
    """The python heredoc inside one coop-mac.sh function, so the JavaScript can be held to it."""
    text = read(COOP_MAC)
    body = text[text.index("\n%s() {" % function):]
    match = re.search(r"<<'(PY\d*)'\n(.*?)\n\1\n", body, re.S)
    return match.group(2)


def snapshot(root):
    """Every file under root with its bytes' hash and mode, for "back as it was" checks."""
    seen = {}
    for base, dirs, files in os.walk(root):
        for name in dirs + files:
            path = os.path.join(base, name)
            rel = os.path.relpath(path, root)
            if os.path.isdir(path):
                seen[rel + "/"] = "dir"
            else:
                with open(path, "rb") as handle:
                    seen[rel] = (hashlib.sha256(handle.read()).hexdigest(), stat.S_IMODE(os.stat(path).st_mode))
    return seen


def fake_game(root, version=GAME):
    app = fakes.mac_app(root, "Starsector.app")
    mods = os.path.join(app, "mods")
    fakes.plain_mod(mods, "SomeOtherMod", "someothermod")
    fakes.write(os.path.join(mods, "enabled_mods.json"), json.dumps({"enabledMods": ["someothermod"]}, indent=2))
    fakes.write(os.path.join(app, "Contents", "Resources", "Java", "starsector.log"),
                "1 [main] INFO x - Starting Starsector %s launcher\n" % version)
    os.makedirs(os.path.join(app, "saves", "save_Someone_123"), exist_ok=True)
    fakes.write(os.path.join(app, "saves", "save_Someone_123", "campaign.xml"), "<campaign/>")
    return app


def built_mods(app):
    """mods/coop and mods/CoOpCombat as coop-mac.sh install leaves them."""
    mods = os.path.join(app, "mods")
    fakes.coop_mod(mods, "coop", game_version=GAME)
    with zipfile.ZipFile(os.path.join(mods, "coop", "jars", "coop.jar"), "w") as jar:
        jar.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nCoop-Git-Commit: abc1234\n")
    shutil.rmtree(os.path.join(mods, "coop", ".git"))
    shutil.rmtree(os.path.join(mods, "coop", "build"))
    cc = fakes.plain_mod(mods, "CoOpCombat", "CoOpCombat")
    fakes.write(os.path.join(cc, "jars", "StarSectorCoOpCombat.jar"), "cc")


def library_source(root, folder, ident, version, published=None):
    """A library zip and the Version Checker file pointing at it, both as file:// links."""
    staging = os.path.join(root, "staging-" + ident)
    fakes.write(os.path.join(staging, folder, "mod_info.json"),
                '{\n  # a comment, as real mod_info files have\n  "id": "%s",\n  "version": "%s",\n}\n' % (ident, version))
    zip_path = os.path.join(root, ident + ".zip")
    with zipfile.ZipFile(zip_path, "w") as z:
        z.write(os.path.join(staging, folder, "mod_info.json"), folder + "/mod_info.json")
    major, minor, patch = ((published or version).split(".") + ["", ""])[:3]
    version_file = fakes.write(os.path.join(root, ident + ".version"), """{
    "masterVersionFile":"https://example.invalid/x.version",
    "modVersion": { "major":%s, "minor":%s, "patch":"%s" # a comment
    },
    #Link towards a direct download
    "directDownloadURL":"file://%s",
}
""" % (major, minor or 0, patch, zip_path))
    return "file://" + version_file


@unittest.skipUnless(NODE, "node is needed to run coop-install.js outside osascript")
class InstallJsTest(unittest.TestCase):
    """coop-install.js makes the same edits coop-mac.sh makes."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)

    def run_python(self, function, *args):
        result = subprocess.run(["python3", "-", *args], input=coop_mac_python(function), capture_output=True, text=True)
        return result

    def test_enable_matches_coop_mac_enable_mods(self):
        cases = [
            {"enabledMods": ["someothermod", "lunalib"]},
            {"enabledMods": ["nexerelin"], "other": 1},
            {"enabledMods": []},
            {},
        ]
        for case in cases:
            a = fakes.write(os.path.join(self.tmp, "a", "enabled_mods.json"), json.dumps(case))
            b = fakes.write(os.path.join(self.tmp, "b", "enabled_mods.json"), json.dumps(case))
            self.assertEqual(self.run_python("enable_mods", a).returncode, 0)
            node("enable", b, "lunalib,lw_lazylib,CoOpCombat,coop")
            self.assertEqual(read(a), read(b), case)

    def test_enable_refuses_a_file_it_cannot_read_like_coop_mac(self):
        for text in ("not json", "[1, 2]", '{"enabledMods": "coop"}'):
            path = fakes.write(os.path.join(self.tmp, "enabled_mods.json"), text)
            self.assertNotEqual(self.run_python("enable_mods", path).returncode, 0)
            result = node("enable", path, "coop", check=False)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("STOP:", result.stderr)
            self.assertEqual(read(path), text, "the file is left alone")

    def test_enable_creates_a_missing_file(self):
        path = os.path.join(self.tmp, "enabled_mods.json")
        node("enable", path, "lunalib,coop")
        self.assertEqual(load(path), {"enabledMods": ["lunalib", "coop"]})

    def test_classpath_matches_coop_mac_patch_classpath(self):
        entry = "../../../mods/coop/jars/coop-forks.jar"
        scripts = [fakes.MAC_SCRIPT,
                   fakes.MAC_SCRIPT.replace("-classpath ", "-classpath ../old/coop-forks.jar:"),
                   fakes.MAC_SCRIPT.replace("-classpath ", '-cp "')]
        for script in scripts:
            a = fakes.write(os.path.join(self.tmp, "a.sh"), script)
            b = fakes.write(os.path.join(self.tmp, "b.sh"), script)
            body = coop_mac_python("patch_classpath")
            self.assertEqual(subprocess.run(["python3", "-", a, entry], input=body, text=True).returncode, 0)
            node("classpath", b, entry)
            self.assertEqual(read(a), read(b))
            self.assertEqual(read(b).count("coop-forks.jar"), 1)
        none = fakes.write(os.path.join(self.tmp, "c.sh"), "#!/bin/sh\njava -jar x.jar\n")
        self.assertIn("STOP:", node("classpath", none, entry, check=False).stderr)

    def test_relpath_and_moddir_match_coop_mac(self):
        for target, base in [("/a/b/mods/coop/jars/coop-forks.jar", "/a/b/Contents/Resources/Java"),
                             ("/a/x", "/a/x"), ("/a/b", "/a/b/c")]:
            self.assertEqual(node("relpath", target, base).stdout.strip(), os.path.relpath(target, base))
        mods = os.path.join(self.tmp, "mods")
        fakes.coop_mod(mods, "Starsector Coop", game_version=GAME)
        fakes.write(os.path.join(mods, "Dep", "mod_info.json"),
                    '{"id": "dep", "dependencies": [{"id": "coop"}]}')
        self.assertEqual(node("moddir", mods, "COOP").stdout.strip(), os.path.join(mods, "Starsector Coop"))
        self.assertEqual(node("moddir", mods, "dep").stdout.strip(), os.path.join(mods, "Dep"))
        self.assertEqual(node("moddir", mods, "nope").stdout.strip(), "")

    def test_seed_rule_matches_the_mod(self):
        # CoopNetStartupConfig.validateNewGameSeed and coop-mac.sh valid_seed.
        for seed, ok in [("MN-0", True), ("MN-9223372036854775807", True), ("MN-9223372036854775808", False),
                         ("MN-00000000000000000001", False), ("MN-", False), ("mn-1", False), ("MN-1 ", False),
                         ("coop-00ff", False)]:
            self.assertEqual(node("validseed", seed).stdout.strip(), "yes" if ok else "no", seed)

    def test_role_writes_the_options_file_and_keeps_other_keys(self):
        path = fakes.write(os.path.join(self.tmp, "coop_options.json.data"),
                           json.dumps({"coop.connectHost": "1.2.3.4", "coop.connectPort": "7777", "coop.hudCorner": "BL"}))
        node("role", path, "host", "", "MN-42", "7777")
        self.assertEqual(load(path), {"coop.hudCorner": "BL", "coop.hostPort": "7777", "coop.newGameSeed": "MN-42"})
        node("role", path, "guest", "100.64.1.2", "", "7777")
        self.assertEqual(load(path), {"coop.hudCorner": "BL", "coop.newGameSeed": "MN-42",
                                                 "coop.connectHost": "100.64.1.2", "coop.connectPort": "7777"})
        for bad in (["guest", "a b"], ["guest", ""], ["host", "", "MN-x"], ["boss"]):
            self.assertIn("STOP:", node("role", path, *bad, check=False).stderr, bad)
        broken = fakes.write(os.path.join(self.tmp, "broken.data"), "{ # comments are not allowed here\n}")
        self.assertIn("STOP:", node("role", broken, "host", check=False).stderr)
        self.assertEqual(read(broken), "{ # comments are not allowed here\n}")

    def test_version_files_as_the_libraries_publish_them(self):
        luna = fakes.write(os.path.join(self.tmp, "LunaLib.version"), """{
    "masterVersionFile":"https://raw.githubusercontent.com/Lukas22041/LunaLib/main/LunaLib.version",
	"modVersion":
    {
        "major":2,
        "minor":0,
        "patch":5 # Can be a number, character or string (1, 2, a, b, "-RC2", etc)
    },
    "modName":"LunaLib",
	#Link towards a direct download, fetched from the online version file
	"directDownloadURL":"https://github.com/Lukas22041/LunaLib/releases/latest/download/LunaLib.zip",
	"changelogURL":"https://raw.githubusercontent.com/Lukas22041/LunaLib/main/changelog.txt",


}
""")
        self.assertEqual(node("versionfile", luna).stdout.strip(),
                         "2.0.5\thttps://github.com/Lukas22041/LunaLib/releases/latest/download/LunaLib.zip")
        lazy = fakes.write(os.path.join(self.tmp, "lazylib.version"), """{
    "masterVersionFile":"https://raw.githubusercontent.com/LazyWizard/lazylib/master/mod/lazylib.version",
    "modName":"LazyLib",
    "modVersion":
    {
        "major":3,
        "minor":0,
        "patch":0
    },
    "directDownloadURL":"https://github.com/LazyWizard/lazylib/releases/download/3.0/LazyLib.3.0.zip",
}
""")
        self.assertEqual(node("versionfile", lazy).stdout.strip(),
                         "3.0.0\thttps://github.com/LazyWizard/lazylib/releases/download/3.0/LazyLib.3.0.zip")
        self.assertEqual(node("sameversion", "3.0", "3.0.0").stdout.strip(), "yes")
        self.assertEqual(node("sameversion", "2.0.4", "2.0.5").stdout.strip(), "no")
        elsewhere = fakes.write(os.path.join(self.tmp, "x.version"),
                                '{"modVersion": {"major": 1}, "directDownloadURL": "https://example.com/x.zip"}')
        self.assertIn("not on GitHub", node("versionfile", elsewhere, check=False).stderr)

    def test_release_libraries_point_at_the_libraries_own_files(self):
        libs = load(os.path.join(RELEASE, "libraries.json"))["libraries"]
        self.assertEqual([lib["id"] for lib in libs], ["lw_lazylib", "lunalib"])
        for lib in libs:
            self.assertTrue(lib["versionFile"].startswith("https://raw.githubusercontent.com/"), lib)


class ScriptSyntaxTest(unittest.TestCase):
    def test_every_release_script_parses(self):
        for path in (COOP_MAC, os.path.join(RELEASE, "Install Starsector Coop.command"),
                     os.path.join(RELEASE, "Uninstall Starsector Coop.command")):
            self.assertEqual(subprocess.run(["bash", "-n", path]).returncode, 0, path)

    def test_no_hash_comments_in_the_player_docs_shell_blocks(self):
        for name in ("README.md", "PLAYING.md", "FIRST-SESSION.md"):
            text = read(os.path.join(RELEASE, name))
            for block in re.findall(r"```(?:sh|bash|zsh)?\n(.*?)```", text, re.S):
                for line in block.splitlines():
                    self.assertNotIn("#", line, "%s: zsh passes # on as an argument: %s" % (name, line))


class CoopMacBuildTest(unittest.TestCase):
    """coop-mac.sh build_cc with a fake javac, from a checkout whose path has spaces (fork issue #42)."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)

    def test_every_source_reaches_javac_as_one_argument_when_the_checkout_path_has_spaces(self):
        checkout = os.path.join(self.tmp, "claude ss coopy", "ssect mod")
        cc = os.path.join(checkout, "cooperative-combat", "CoOpCombat")
        sources = [os.path.join(cc, "src", "data", "scripts", name) for name in ("A.java", "B C.java")]
        for path in sources:
            fakes.write(path, "class X {}\n")
        fakes.write(os.path.join(cc, "data", "config", "x.json"), "{}")
        fakes.write(os.path.join(cc, "graphics", "x.png"), "png")
        fakes.write(os.path.join(cc, "text", "mod_info.json"), '{"id": "CoOpCombat"}')
        core = os.path.join(self.tmp, "core")
        fakes.write(os.path.join(core, "starfarer.api.jar"), "jar")
        mods = os.path.join(self.tmp, "game", "mods")
        luna = fakes.plain_mod(mods, "LunaLib", "lunalib")
        fakes.write(os.path.join(luna, "jars", "LunaLib.jar"), "jar")
        jdk = os.path.join(self.tmp, "jdk")
        args_file = os.path.join(self.tmp, "javac-args")
        fakes.write(os.path.join(jdk, "bin", "javac"),
                    '#!/bin/bash\nfor a in "$@"; do printf "%%s\\n" "$a"; done > "%s"\n' % args_file, mode=0o755)
        fakes.write(os.path.join(jdk, "bin", "jar"), "#!/bin/sh\nexit 0\n", mode=0o755)
        script = ('COOP_MAC_SOURCED=1; . "$1"; CC_SRC="$2"; CORE="$3"; MODS="$4"; JAVA_HOME="$5"; '
                  'build_cc')
        result = subprocess.run(["bash", "-c", script, "-", COOP_MAC, cc, core, mods, jdk],
                                capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        with open(args_file, encoding="utf-8") as handle:
            args = handle.read().splitlines()
        self.assertEqual(sorted(a for a in args if a.endswith(".java")), sorted(sources))
        self.assertTrue(os.path.isfile(os.path.join(mods, "CoOpCombat", "mod_info.json")))


@unittest.skipUnless(NODE and shutil.which("unzip"), "node and unzip are needed")
class ReleaseRoundTripTest(unittest.TestCase):
    """coop-mac.sh release, then install and uninstall from the zip it made."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp)
        self.home = os.path.join(self.tmp, "home")
        os.makedirs(self.home)
        builder = os.path.join(self.tmp, "builder")
        os.makedirs(builder)
        self.builder_app = fake_game(builder)
        built_mods(self.builder_app)

    def env(self, **extra):
        env = dict(os.environ, HOME=self.home, COOP_NONINTERACTIVE="1", COOP_JS_RUNNER=NODE,
                   COOP_TEST_LIBRARIES="1")
        env.update(extra)
        return env

    def release(self, app=None):
        out = os.path.join(self.tmp, "out")
        result = subprocess.run(["bash", COOP_MAC, "release", app or self.builder_app, out],
                                capture_output=True, text=True, env=self.env())
        return result, out

    def unpacked_release(self):
        result, out = self.release()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        zips = [f for f in os.listdir(out) if f.endswith(".zip")]
        self.assertEqual(len(zips), 1)
        dest = os.path.join(self.tmp, "Downloads")
        subprocess.run(["unzip", "-q", os.path.join(out, zips[0]), "-d", dest], check=True)
        folder = os.path.join(dest, "Starsector Coop")
        libs = os.path.join(folder, "payload", "libraries.json")
        data = load(libs)
        sources = os.path.join(self.tmp, "sources")
        data["libraries"][0]["versionFile"] = library_source(sources, "LazyLib", "lw_lazylib", "3.0", "3.0.0")
        data["libraries"][1]["versionFile"] = library_source(sources, "LunaLib", "lunalib", "2.0.5")
        save(libs, data)
        return out, zips[0], folder

    def test_the_zip_holds_the_two_mods_the_scripts_and_the_guides_and_no_game_file(self):
        result, out = self.release()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        zip_path = os.path.join(out, os.listdir(out)[0])
        self.assertIn("abc1234", zip_path)
        with zipfile.ZipFile(zip_path) as z:
            names = z.namelist()
            modes = {i.filename: (i.external_attr >> 16) & 0o777 for i in z.infolist()}
            release = json.loads(z.read("Starsector Coop/payload/release.json"))
        top = "Starsector Coop/"
        for name in ("Install Starsector Coop.command", "Uninstall Starsector Coop.command"):
            self.assertEqual(modes[top + name], 0o755, name)
        for name in ("README.md", "PLAYING.md", "FIRST-SESSION.md", "payload/lib/coop-install.js",
                     "payload/lib/coop-mac.sh", "payload/libraries.json",
                     "payload/mods/coop/jars/coop-forks.jar", "payload/mods/CoOpCombat/jars/StarSectorCoOpCombat.jar"):
            self.assertIn(top + name, names)
        self.assertFalse([n for n in names if "starfarer" in n.lower() or "SomeOtherMod" in n or "saves/" in n])
        self.assertEqual(release["gameVersion"], GAME)
        self.assertEqual(release["mods"], [{"id": "coop", "folder": "coop"}, {"id": "CoOpCombat", "folder": "CoOpCombat"}])

    def test_a_game_jar_anywhere_in_the_mods_stops_the_release(self):
        java = os.path.join(self.builder_app, "Contents", "Resources", "Java")
        renamed = os.path.join(self.builder_app, "mods", "coop", "jars", "renamed.jar")
        shutil.copy(os.path.join(java, "starfarer_obf.jar"), renamed)
        result, out = self.release()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("is a copy of the game file starfarer_obf.jar", result.stdout + result.stderr)
        os.remove(renamed)
        fakes.write(os.path.join(self.builder_app, "mods", "CoOpCombat", "jars", "starfarer.api.jar"), "other bytes")
        result, out = self.release()
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("has the name of the game file", result.stdout + result.stderr)
        self.assertFalse(os.path.isdir(out) and [f for f in os.listdir(out) if f.endswith(".zip")])

    def stale_coop_folder(self):
        """A second folder holding the co-op mod (an older unzip), next to the fresh mods/coop."""
        old = fakes.coop_mod(os.path.join(self.builder_app, "mods"), "Starsector Coop V1", game_version=GAME)
        with zipfile.ZipFile(os.path.join(old, "jars", "coop.jar"), "w") as jar:
            jar.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\nCoop-Git-Commit: 0dd0dd0\n")
        shutil.rmtree(os.path.join(old, ".git"))
        shutil.rmtree(os.path.join(old, "build"))
        return old

    def test_two_folders_with_the_coop_id_stop_release_and_pack(self):
        # Fork issue #33: mod_folders took whichever folder sorts first, here the stale one.
        self.stale_coop_folder()
        result, out = self.release()
        self.assertNotEqual(result.returncode, 0, result.stdout)
        self.assertIn("Starsector Coop V1 and coop", result.stdout + result.stderr)
        self.assertFalse(os.path.isdir(out) and [f for f in os.listdir(out) if f.endswith(".zip")])
        save(os.path.join(self.builder_app, "mods", "enabled_mods.json"), {"enabledMods": ["coop", "CoOpCombat"]})
        windows = os.path.join(REPO, "archon-coop", "windows")
        if os.path.isfile(os.path.join(windows, "coop-win.ps1")):
            pack_out = os.path.join(self.tmp, "pack")
            result = subprocess.run(["bash", COOP_MAC, "pack", self.builder_app, pack_out],
                                    capture_output=True, text=True, env=self.env())
            self.assertNotEqual(result.returncode, 0, result.stdout)
            self.assertIn("both hold the mod with id coop", result.stdout + result.stderr)

    def test_install_moves_a_second_coop_folder_aside_and_keeps_it(self):
        old = self.stale_coop_folder()
        mods = os.path.join(self.builder_app, "mods")
        script = 'COOP_MAC_SOURCED=1; . "$1"; MODS="$2"; move_aside_same_id coop "$MODS/coop"; move_aside_same_id CoOpCombat "$MODS/CoOpCombat"'
        result = subprocess.run(["bash", "-c", script, "-", COOP_MAC, mods], capture_output=True, text=True, env=self.env())
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertFalse(os.path.exists(old))
        self.assertTrue(os.path.isfile(os.path.join(mods, "coop", "jars", "coop.jar")), "the target folder stays")
        self.assertTrue(os.path.isdir(os.path.join(mods, "CoOpCombat")))
        moved = os.path.join(self.builder_app, "coop-mac-moved")
        kept = os.listdir(moved)
        self.assertEqual(len(kept), 1)
        self.assertTrue(kept[0].endswith("-Starsector Coop V1"))
        self.assertTrue(os.path.isfile(os.path.join(moved, kept[0], "jars", "coop.jar")), "moved, never deleted")
        self.assertIn("Moved aside:", result.stdout)
        result, out = self.release()
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertIn("abc1234", result.stdout)

    def install(self, folder, app, **extra):
        return subprocess.run(["bash", os.path.join(folder, "Install Starsector Coop.command")],
                              capture_output=True, text=True, env=self.env(COOP_APP=app, **extra))

    def uninstall(self, folder, **extra):
        return subprocess.run(["bash", os.path.join(folder, "Uninstall Starsector Coop.command")],
                              capture_output=True, text=True, env=self.env(**extra))

    def assert_executable(self, path):
        # The classpath edit writes a new file in place of the launch script (an atomic write); macOS
        # cannot start an app whose executable script lost its x bit (fork issue #21).
        mode = stat.S_IMODE(os.stat(path).st_mode)
        self.assertTrue(mode & 0o100, "%s lost its executable bit: %o" % (path, mode))

    def test_install_as_host_then_uninstall_puts_everything_back(self):
        out, zip_name, folder = self.unpacked_release()
        player = os.path.join(self.tmp, "player")
        app = fake_game(player)
        before = snapshot(app)

        result = self.install(folder, app, COOP_ROLE="host", COOP_SEED="MN-424242")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        mods = os.path.join(app, "mods")
        for name in ("coop", "CoOpCombat", "LazyLib", "LunaLib"):
            self.assertTrue(os.path.isfile(os.path.join(mods, name, "mod_info.json")), name)
        self.assertEqual(load(os.path.join(mods, "enabled_mods.json"))["enabledMods"],
                         ["someothermod", "lw_lazylib", "lunalib", "coop", "CoOpCombat"])
        launch = read(os.path.join(app, "Contents", "MacOS", "starsector_mac.sh"))
        self.assertIn("-classpath ../../../mods/coop/jars/coop-forks.jar:../../Resources/Java/janino.jar", launch)
        self.assertTrue(launch.startswith("#!"))
        self.assert_executable(os.path.join(app, "Contents", "MacOS", "starsector_mac.sh"))
        options = load(os.path.join(app, "saves", "common", "coop_options.json.data"))
        self.assertEqual(options, {"coop.hostPort": "7777", "coop.newGameSeed": "MN-424242"})
        log = read(os.path.join(folder, "install-log.txt"))
        self.assertIn("added\t" + os.path.join(mods, "coop"), log)
        self.assertIn("backup\t" + os.path.join(mods, "enabled_mods.json") + "\t", log)
        self.assertIn("role\thost", log)
        self.assertTrue(os.path.isfile(os.path.join(app, "coop-install-backup", "install-log.txt")))
        self.assertEqual(snapshot(os.path.join(app, "saves", "save_Someone_123")),
                         {"campaign.xml": before["saves/save_Someone_123/campaign.xml"]})

        result = self.uninstall(folder)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(snapshot(app), before)
        self.assertFalse(os.path.exists(os.path.join(folder, "install-log.txt")))

    def test_a_second_run_as_guest_adds_to_the_same_log_and_still_undoes_to_the_start(self):
        out, zip_name, folder = self.unpacked_release()
        app = fake_game(os.path.join(self.tmp, "player"))
        mods = os.path.join(app, "mods")
        fakes.plain_mod(mods, "LunaLib-old", "lunalib")
        old_coop = fakes.coop_mod(mods, "Starsector Coop dev", game_version=GAME)
        fakes.write(os.path.join(app, "saves", "common", "coop_options.json.data"), '{"coop.hudCorner": "BL"}')
        before = snapshot(app)

        self.assertEqual(self.install(folder, app, COOP_ROLE="host").returncode, 0)
        result = self.install(folder, app, COOP_ROLE="guest", COOP_HOST_ADDRESS="100.64.0.9")
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertFalse(os.path.exists(old_coop), "a second coop mod would clash with the new one")
        self.assertTrue(os.path.isdir(os.path.join(mods, "LunaLib-old")), "an installed library is kept")
        self.assertFalse(os.path.exists(os.path.join(mods, "LunaLib")))
        self.assertIn("already installed", result.stdout)
        options = load(os.path.join(app, "saves", "common", "coop_options.json.data"))
        self.assertEqual(options["coop.connectHost"], "100.64.0.9")
        self.assertNotIn("coop.hostPort", options)
        self.assertEqual(options["coop.hudCorner"], "BL")
        launch = read(os.path.join(app, "Contents", "MacOS", "starsector_mac.sh"))
        self.assertEqual(launch.count("coop-forks.jar"), 1)
        self.assert_executable(os.path.join(app, "Contents", "MacOS", "starsector_mac.sh"))

        os.remove(os.path.join(folder, "install-log.txt"))
        result = self.uninstall(folder, COOP_APP=app)
        self.assertEqual(result.returncode, 0, result.stdout + result.stderr)
        self.assertEqual(snapshot(app), before)

    def test_a_game_of_another_version_is_refused_before_anything_changes(self):
        out, zip_name, folder = self.unpacked_release()
        app = fake_game(os.path.join(self.tmp, "player"), version="0.98a-RC8")
        before = snapshot(app)
        result = self.install(folder, app, COOP_ROLE="host")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("this is Starsector 0.98a-RC8", result.stderr)
        self.assertEqual(snapshot(app), before)
        self.assertFalse(os.path.exists(os.path.join(folder, "install-log.txt")))

    def test_a_library_download_that_is_not_the_library_stops_the_install(self):
        out, zip_name, folder = self.unpacked_release()
        libs = os.path.join(folder, "payload", "libraries.json")
        data = load(libs)
        data["libraries"][0]["versionFile"] = library_source(os.path.join(self.tmp, "bad"), "LazyLib", "something_else", "3.0")
        save(libs, data)
        app = fake_game(os.path.join(self.tmp, "player"))
        result = self.install(folder, app, COOP_ROLE="host")
        self.assertNotEqual(result.returncode, 0)
        self.assertIn("has no mod with id lw_lazylib", result.stderr)
        self.assertEqual(self.uninstall(folder).returncode, 0)


if __name__ == "__main__":
    unittest.main()
