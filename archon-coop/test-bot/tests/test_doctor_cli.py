import base64
import contextlib
import io
import json
import os
import shutil
import tempfile
import unittest

from coopbot import cli, doctor, gameinstall
from tests import fakes
from tests import recordings as R


def coop_app(root, name, role_flags, classpath_first="../../../mods/coop/jars/coop-forks.jar:", selftest="record",
             version="0.98.5a-RC9"):
    flags = role_flags + (f" -Dcoop.selftest={selftest}" if selftest else "")
    script = fakes.MAC_SCRIPT.replace("-Dcoop.hostPort=9999 \\\n", flags + " \\\n").replace(
        "-classpath ../../Resources/Java/janino.jar", "-classpath " + classpath_first + "../../Resources/Java/janino.jar")
    app = fakes.mac_app(root, name, script=script)
    mods = os.path.join(app, "mods")
    fakes.coop_mod(mods, "coop", game_version="0.98.5a-RC9")
    for folder, ident in (("CoOpCombat", "CoOpCombat"), ("LunaLib", "lunalib")):
        fakes.plain_mod(mods, folder, ident)
    fakes.write(os.path.join(mods, "enabled_mods.json"), json.dumps({"enabledMods": ["lunalib", "CoOpCombat", "coop"]}))
    fakes.write(os.path.join(app, "Contents", "Resources", "Java", "starsector.log"),
                f"1 [main] INFO x - Starting Starsector {version} launcher\n")
    return app


class DoctorTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def statuses(self, copy):
        return {f["what"]: f["status"] for f in copy.findings}

    def test_a_good_pair_has_nothing_to_fix(self):
        host = coop_app(self.root, "Starsector.app", "-Dcoop.hostPort=7777 -Dcoop.newGameSeed=MN-1")
        guest = coop_app(os.path.join(self.root, "g"), "Starsector-Guest.app",
                         "-Dcoop.connectHost=127.0.0.1 -Dcoop.connectPort=7777 -Dcoop.newGameSeed=MN-1")
        h, g, pair = doctor.run(host, guest)
        report = doctor.text(h, g, pair)
        self.assertIn("Nothing blocks a test", report, report)
        self.assertEqual("ok", self.statuses(h)["coop-forks.jar on the classpath"])
        self.assertEqual("ok", self.statuses(h)["self-test switch"])
        self.assertEqual("host", h.role)
        self.assertEqual("guest", g.role)
        self.assertTrue(any(f["what"] == "Starsector Coop V1 identical" and f["status"] == "ok" for f in pair))
        self.assertEqual(os.path.join(host, "saves", "common"), h.common)

    def test_what_is_wrong_is_named(self):
        host = coop_app(self.root, "Starsector.app", "-Dcoop.hostPort=7777", classpath_first="", selftest=None)
        guest = coop_app(os.path.join(self.root, "g"), "Starsector-Guest.app",
                         "-Dcoop.connectHost=127.0.0.1 -Dcoop.connectPort=7778", version="0.98a-RC8")
        with open(os.path.join(guest, "mods", "coop", "data", "config", "settings.json"), "a") as handle:
            handle.write("# changed\n")
        h, g, pair = doctor.run(host, guest)
        self.assertEqual("FAIL", self.statuses(h)["coop-forks.jar on the classpath"])
        self.assertEqual("warn", self.statuses(h)["self-test switch"])
        self.assertEqual("FAIL", self.statuses(g)["coop mod built for this game"])
        both = {f["what"]: f["status"] for f in pair}
        self.assertEqual("FAIL", both["port"])
        self.assertEqual("FAIL", both["Starsector Coop V1 identical"])
        self.assertIn("problem(s) to fix", doctor.text(h, g, pair))

    def test_a_missing_or_unticked_mod_fails(self):
        host = coop_app(self.root, "Starsector.app", "-Dcoop.hostPort=7777")
        shutil.rmtree(os.path.join(host, "mods", "LunaLib"))
        fakes.write(os.path.join(host, "mods", "enabled_mods.json"), json.dumps({"enabledMods": ["coop"]}))
        h, _g, _pair = doctor.run(host, None)
        self.assertEqual("FAIL", self.statuses(h)["LunaLib installed"])
        self.assertEqual("FAIL", self.statuses(h)["Cooperative Combat enabled"])

    def test_doctor_writes_nothing(self):
        host = coop_app(self.root, "Starsector.app", "-Dcoop.hostPort=7777")
        before = {os.path.join(d, f): os.path.getmtime(os.path.join(d, f)) for d, _, fs in os.walk(host) for f in fs}
        doctor.run(host, None)
        after = {os.path.join(d, f): os.path.getmtime(os.path.join(d, f)) for d, _, fs in os.walk(host) for f in fs}
        self.assertEqual(before, after)

    def test_install_layouts_are_recognised(self):
        # Each stand-in gets its own root: linux's `starsector` and windows' `Starsector` are one
        # folder on a case-insensitive (macOS) volume.
        installs = {
            "mac-script": fakes.mac_app(os.path.join(self.root, "mac")),
            "mac-plist": fakes.plist_app(os.path.join(self.root, "plist")),
            "linux": fakes.linux_install(os.path.join(self.root, "linux")),
            "windows": fakes.windows_install(os.path.join(self.root, "windows")),
        }
        self.assertEqual([], fakes.case_only_clashes(installs.values()))
        for layout, path in installs.items():
            self.assertEqual(layout, gameinstall.inspect(path).layout, path)
        self.assertIsNone(gameinstall.inspect(os.path.join(self.root, "nothing")))

    def test_fixtures_refuse_folders_that_differ_only_by_case(self):
        # Caught on every filesystem, so a Mac-only collision fails on Linux CI too.
        fakes.linux_install(self.root)
        with self.assertRaises(AssertionError):
            fakes.windows_install(self.root)
        self.assertEqual([("a/Starsector", "a/starsector")],
                         fakes.case_only_clashes(["a/Starsector", "b/starsector", "a/starsector"]))


class CliTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def sent_files(self, breaks=()):
        """Folders shaped like what `collect` writes: recordings and a starsector.log side by side."""
        R.write(self.root, R.session(breaks))
        R.write_logs(self.root)
        out = []
        for side in ("host", "guest"):
            folder = os.path.join(self.root, "sent", side)
            shutil.copytree(os.path.join(self.root, side, "saves", "common"), folder)
            shutil.copy(os.path.join(self.root, side, "starsector.log"), folder)
            out.append(folder)
        return out

    def run_cli(self, *argv):
        stdout, stderr = io.StringIO(), io.StringIO()
        with contextlib.redirect_stdout(stdout), contextlib.redirect_stderr(stderr):
            code = cli.main(list(argv))
        return code, stdout.getvalue() + stderr.getvalue()

    def test_analyze_writes_a_report_and_exits_by_the_result(self):
        host, guest = self.sent_files()
        code, out = self.run_cli("analyze", "--host", host, "--guest", guest, "--out", os.path.join(self.root, "r"))
        self.assertEqual(0, code, out)
        self.assertIn("0 fail", out)
        reports = [os.path.join(d, f) for d, _, fs in os.walk(os.path.join(self.root, "r")) for f in fs]
        md = next(p for p in reports if p.endswith("report.md"))
        with open(md) as handle:
            text = handle.read()
        self.assertIn("| treasury |", text)
        self.assertIn("refunded this side's storage fee", text)
        self.assertIn("Not judged from files", text)

    def test_analyze_fails_on_a_broken_session(self):
        host, guest = self.sent_files(("double_xp",))
        code, out = self.run_cli("analyze", "--host", host, "--guest", guest, "--out", os.path.join(self.root, "r"))
        self.assertEqual(1, code)
        self.assertIn("1 fail", out)

    def test_analyze_without_recordings_says_how_to_turn_them_on(self):
        empty = os.path.join(self.root, "empty")
        os.makedirs(empty)
        code, out = self.run_cli("analyze", "--host", empty, "--guest", empty)
        self.assertEqual(2, code)
        self.assertIn("-Dcoop.selftest=record", out)
        self.assertIn("Looked in", out)

    def test_collect_then_analyze_the_collected_folder(self):
        host = coop_app(self.root, "Starsector.app", "-Dcoop.hostPort=7777")
        guest = coop_app(os.path.join(self.root, "g"), "Starsector-Guest.app", "-Dcoop.connectHost=127.0.0.1")
        data = R.session()
        R.write(os.path.join(self.root, "rec"), data)
        R.write_logs(os.path.join(self.root, "rec"))
        for side, app in (("host", host), ("guest", guest)):
            shutil.copytree(os.path.join(self.root, "rec", side, "saves", "common"), os.path.join(app, "saves", "common"))
            shutil.copy(os.path.join(self.root, "rec", side, "starsector.log"),
                        os.path.join(app, "Contents", "Resources", "Java", "starsector.log"))
        with open(os.path.join(host, "saves", "common", "coop_viewcheck.json.data"), "w") as handle:
            handle.write("{}")
        # Record mode (issue #132): a base64 JPEG shot, a junk one, and a rolled log.
        with open(os.path.join(guest, "saves", "common", "coop_rec_1_0000.jpg.b64.data"), "w") as handle:
            handle.write(base64.b64encode(b"\xff\xd8\xff\xe0 fake jpeg").decode("ascii"))
        with open(os.path.join(guest, "saves", "common", "coop_rec_1_0001.jpg.b64.data"), "w") as handle:
            handle.write("not a picture")
        with open(os.path.join(host, "Contents", "Resources", "Java", "starsector.log.1"), "w") as handle:
            handle.write("older\n")
        out = os.path.join(self.root, "c")
        code, said = self.run_cli("collect", "--host", host, "--guest", guest, "--out", out)
        self.assertEqual(0, code, said)
        collected = os.path.join(out, os.listdir(out)[0])
        self.assertTrue(os.path.isfile(os.path.join(collected, "host", "coop_viewcheck.json.data")),
                        "the battle view check's report rides in the logs zip")
        shots = os.path.join(collected, "guest", "record-shots")
        self.assertEqual(["coop_rec_1_0000.jpg"], os.listdir(shots), "record shots come back as .jpg files")
        self.assertTrue(os.path.isfile(os.path.join(collected, "host", "starsector.log.1")), "rolled logs too")
        code, said = self.run_cli("analyze", "--host", os.path.join(collected, "host"),
                                  "--guest", os.path.join(collected, "guest"), "--out", out)
        self.assertEqual(0, code, said)
        code, said = self.run_cli("analyze", "--host", host, "--guest", guest, "--out", out)
        self.assertEqual(0, code, said)

    def test_logs_and_runs_list_what_is_there(self):
        host, guest = self.sent_files()
        with open(os.path.join(guest, "starsector.log"), "a") as handle:
            handle.write("9 [x] WARN Coop guest link died mid-session\n")
        code, out = self.run_cli("logs", "--host", host, "--guest", guest)
        self.assertEqual(0, code)
        self.assertIn("link-died", out)
        code, out = self.run_cli("runs", "--host", host, "--guest", guest)
        self.assertIn("HOST", out)
        self.assertIn("GUEST", out)

    def test_the_log_is_cut_to_the_recordings_own_launch(self):
        lines = ["Starting Starsector 0.98.5a-RC9", "old problem",
                 "Coop selftest record on: writing saves/common/coop_selftest_111_0.json.data", "run 111 line",
                 "Coop selftest record on: writing saves/common/coop_selftest_222_0.json.data", "run 222 line",
                 "Starting Starsector 0.98.5a-RC9", "next launch"]
        self.assertEqual(lines[0:4], cli.log_for_run(lines, "111"), "from the game start, version line included")
        self.assertEqual([lines[4], "run 222 line"], cli.log_for_run(lines, "222"))
        self.assertEqual(lines, cli.log_for_run(lines, "999"))


if __name__ == "__main__":
    unittest.main()


# A launch script whose folder change the parser cannot follow (the game's real script may do this).
OPAQUE_SCRIPT = """#!/bin/bash
HERE="$( cd "$( dirname "${BASH_SOURCE[0]}" )" && pwd )"
cd "$HERE/../Resources/Java" || exit 1
../../Home/bin/java -XstartOnFirstThread -classpath ../../../mods/coop/jars/coop-forks.jar:../../Resources/Java/janino.jar:../../Resources/Java/starfarer.api.jar \\
  -Dcom.fs.starfarer.settings.paths.saves=../../../saves -Dcom.fs.starfarer.settings.paths.mods=../../../mods \\
  -Dcom.fs.starfarer.settings.paths.logs=. -Dcoop.hostPort=7777 -Dcoop.selftest=record \\
  com.fs.starfarer.StarfarerLauncher "$@"
"""


class MacPathsTest(unittest.TestCase):
    """william's Mac: the recordings were in <App>/saves/common while the bot looked in Contents/saves."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def app_with_recordings(self, script):
        app = fakes.mac_app(self.root, "Starsector.app", script=script)
        fakes.coop_mod(os.path.join(app, "mods"), "coop")
        fakes.write(os.path.join(app, "mods", "coop", "jars", "coop-forks.jar"), "forks")
        R.write(os.path.join(self.root, "rec"), R.session())
        shutil.copytree(os.path.join(self.root, "rec", "host", "saves", "common"), os.path.join(app, "saves", "common"))
        fakes.write(os.path.join(app, "Contents", "Resources", "Java", "starsector.log"), "Starting Starsector 0.98.5a-RC9\n")
        return app

    def test_the_working_folder_comes_from_where_the_jars_are(self):
        app = self.app_with_recordings(OPAQUE_SCRIPT)
        install = gameinstall.inspect(app)
        self.assertEqual(os.path.join(app, "Contents", "Resources", "Java"), install.launch.cwd)
        copy = doctor.locate("host", app)
        self.assertEqual(os.path.join(app, "saves", "common"), copy.common)
        self.assertTrue(copy.log.endswith(os.path.join("Resources", "Java", "starsector.log")))

    def test_the_folder_with_recordings_wins_over_the_launch_line(self):
        # The launch line says ../../saves (Contents/saves), but the files are in <App>/saves/common.
        app = self.app_with_recordings(fakes.MAC_SCRIPT.replace("paths.saves=../../../saves", "paths.saves=../../saves"))
        os.makedirs(os.path.join(app, "Contents", "saves", "common"))
        copy = doctor.locate("host", app)
        self.assertEqual(os.path.join(app, "saves", "common"), copy.common)
        self.assertIn(os.path.join(app, "Contents", "saves", "common"), copy.looked)

    def test_not_found_lists_where_it_looked_and_what_is_nearby(self):
        app = self.app_with_recordings(fakes.MAC_SCRIPT)
        os.rename(os.path.join(app, "saves"), os.path.join(app, "old-saves"))
        copy = doctor.locate("host", app)
        text = cli.not_found([("host", copy)])
        self.assertIn(os.path.join(app, "saves", "common"), text)
        self.assertIn(os.path.join(app, "old-saves", "common"), text)
        self.assertIn("--host " + os.path.join(app, "old-saves", "common"), text)
        self.assertIn("no 'Coop selftest' line", text)


class PairingTest(unittest.TestCase):
    def test_the_guest_run_that_overlaps_the_host_is_taken(self):
        with tempfile.TemporaryDirectory() as root:
            R.write(root, R.session(), run_id=str(R.T0))
            host_dir = os.path.join(root, "host", "saves", "common")
            guest_dir = os.path.join(root, "guest", "saves", "common")
            # The guest copy was made with cp -R after an older host run: that run says HOST inside.
            older = R.session()
            for side in ("host", "guest"):
                for sample in older["samples"][side]:
                    sample["t"] -= 3_600_000   # an hour before: no overlap with this host run
            later = os.path.join(root, "older")
            R.write(later, older, run_id=str(R.T0 - 3_600_000))
            for name in os.listdir(os.path.join(later, "host", "saves", "common")):
                shutil.copy(os.path.join(later, "host", "saves", "common", name), guest_dir)
            # And a guest run recorded an hour before but with a newer id, that never overlapped this host run.
            for name in os.listdir(os.path.join(later, "guest", "saves", "common")):
                shutil.copy(os.path.join(later, "guest", "saves", "common", name),
                            os.path.join(guest_dir, name.replace(str(R.T0 - 3_600_000), str(R.T0 + 9_000_000))))
            host, guest = cli.selftest.pair(host_dir, guest_dir)
            self.assertEqual((str(R.T0), "HOST"), (host.run_id, host.role))
            self.assertEqual((str(R.T0), "GUEST"), (guest.run_id, guest.role))
