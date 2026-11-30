"""coopbot review on made-up two-Mac zips (tests/playtest_zips.py). No real log is used anywhere."""

import contextlib
import io
import json
import os
import tempfile
import unittest
import zipfile

from coopbot import cli, review
from tests import playtest_zips as Z


class ReviewTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="coopbot-review-test-")
        self.root = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def zips(self, **kw):
        # Each test writes into its own fresh folder, so no two fixtures share a name.
        return Z.session_zips(tempfile.mkdtemp(prefix="zips-", dir=self.root), **kw)

    def run_review(self, paths, **kw):
        return review.review(paths, workdir=tempfile.mkdtemp(prefix="work-", dir=self.root), **kw)

    def test_roles_come_from_the_logs_not_the_folder_names(self):
        host_zip, guest_zip = self.zips()
        for order in ((host_zip, guest_zip), (guest_zip, host_zip)):
            text, data = self.run_review(list(order))
            self.assertEqual(data["sides"]["host"]["source"], host_zip)
            self.assertEqual(data["sides"]["guest"]["source"], guest_zip)
            # Both Macs keep their own game in host/; the guest Mac's is still the guest.
            self.assertTrue(data["sides"]["guest"]["label"].endswith("/host"))
            self.assertIn("log and timeline say GUEST", text)

    def test_times_are_mac_local_and_the_guest_clock_is_lined_up(self):
        text, data = self.run_review(list(self.zips()))
        self.assertEqual(data["zoneMinutes"], Z.ZONE_MINUTES)
        self.assertIn("UTC-8", text)
        self.assertAlmostEqual(data["clockGapMs"], 2550, delta=5)
        self.assertIn("guest times below are shifted onto the host's clock", text)
        # The handshake: host 21:01:00; the guest's (2.55 s later on its own clock) lands on 21:01:00 too.
        joins = [m for i in data["issues"]["139"] if i["label"].startswith("session up") for m in i["matches"]]
        self.assertEqual({m["time"] for m in joins}, {"21:01:00"})
        self.assertIn("from 2026-11-29 21:00:01", text)

    def test_139_spikes_line_up_with_the_guests_record_shots(self):
        text, _data = self.run_review(list(self.zips()))
        block = text.split("== #139")[1].split("== #141")[0]
        self.assertIn("spikes near a record shot: 6/6; near a digest run: 0/6", block)
        self.assertIn("suspect 2 (record shots) fits most spikes", block)
        self.assertNotIn("suspect 3 (STATE_DIGEST) fits", block)
        self.assertIn("guest join at 21:01:00: 201 logged inbound messages", block)
        self.assertIn("host: 0 lag spike line(s)", block)

    def test_139_spikes_after_each_digest_point_at_the_digest(self):
        text, _data = self.run_review(list(self.zips(spikes="digest")))
        block = text.split("== #139")[1].split("== #141")[0]
        self.assertIn("spikes near a record shot: 0/7; near a digest run: 7/7", block)
        self.assertIn("suspect 3 (STATE_DIGEST) fits most spikes", block)
        self.assertIn("[spike] frame profile window with frames over 33 ms (guest): 7", block)

    def test_141_follow_stops_from_the_timelines(self):
        text, _data = self.run_review(list(self.zips()))
        block = text.split("== #141")[1].split("== #142")[0]
        self.assertIn("guest had Follow Partner on", block)
        self.assertIn("elsewhere: follower in corvus, partner in hyperspace", block)
        self.assertIn("before/at: guest", block)
        self.assertIn("Coop mirror fleet moved to location hyperspace", block)
        self.assertRegex(block, r"far: \d+ units from the partner at most; follower moved 0")
        self.assertIn("switched off: own corvus, partner corvus", block)

    def test_142_pause_that_held_both_is_put_down_to_the_guest_screen(self):
        text, _data = self.run_review(list(self.zips()))
        block = text.split("== #142")[1].split("== #140")[0]
        self.assertIn("both paused together 1; host alone 1; guest alone 0", block)
        self.assertIn("1 x guest screen", block)
        self.assertIn("21:05:20 both paused 20s (guest screen)", block)

    def test_132_record_mode_checks(self):
        text, _data = self.run_review(list(self.zips()))
        block = text.split("== #132")[1].split("== #139")[0]
        self.assertIn("host: REC1 record-mode line x1, coop DEBUG lines 1", block)
        self.assertIn("no DEBUG lines: per-logger levels", block)        # the guest's log has none
        self.assertIn("REC2 7 shot lines (campaign 7 shots, spacing median 60s); 7 .jpg", block)
        self.assertIn("REC3 shot cost median 22", block)
        self.assertIn("REC4 5/6 pictures are whole JPEGs; broken: coop_rec_", block)

    def test_every_match_names_the_nearest_pictures_on_both_sides(self):
        text, _data = self.run_review(list(self.zips()))
        screen = text.split("source=SCREEN paused=true")[1].splitlines()[1]
        self.assertRegex(screen, r"pictures: host coop_rec_\d+_0004\.jpg \([+-]0s\), guest coop_rec_\d+_0004\.jpg \(\+\d+s\)")

    def test_136_load_and_crash(self):
        text, _data = self.run_review(list(self.zips()))
        block = text.split("== #136")[1].split("== #132")[0]
        self.assertIn("host: Nexerelin loaded; loaded a campaign", block)
        text, _data = self.run_review(list(self.zips(crash=True)))
        block = text.split("== #136")[1].split("== #132")[0]
        self.assertIn("CRASHED on a bare Nex_ command", block)
        self.assertIn("[crash] bare Nex_ command missing", block)

    def test_build_stamp_from_a_report_in_the_zip(self):
        extra = {"collected-20261129-2205/drive-20261129/report.json": json.dumps({"build": "0.2.2 abcdef123456-dirty"})}
        text, _data = self.run_review(list(self.zips(host_extra=extra)))
        block = text.split("== Build")[1].split("== #136")[0]
        self.assertIn("build field: 0.2.2 abcdef123456-dirty (DIRTY build)", block)
        self.assertIn("Both logs share session REV-TEST-1", block)

    def test_no_build_stamp_says_so(self):
        text, _data = self.run_review(list(self.zips()))
        self.assertIn("no build stamp in this log", text)

    def test_noted_times(self):
        text, _data = self.run_review(list(self.zips()), at=["21:05:20"])
        block = text.split("== Around william's noted times")[1]
        self.assertIn("host 21:05:20 Coop guest pause intent applied source=SCREEN paused=true", block)
        self.assertIn("pictures: host coop_rec_", block)

    def test_other_problem_lines(self):
        text, _data = self.run_review(list(self.zips()))
        self.assertIn("host: desync x1", text.split("== Other problem lines")[1])

    def test_rolled_log_is_read_oldest_first_as_its_own_launch(self):
        folder = tempfile.mkdtemp(prefix="rolled-", dir=self.root)
        log, timelines, shots = Z.build_host()
        older = "1000 [main] INFO  com.fs.starfarer.StarfarerLauncher  - Starting Starsector 0.98.5a-RC9 launcher\n" \
                "5000 [Thread-3] INFO  coop.net.CoopNetPump  - Coop an older launch line\n"
        path = Z.write_zip(os.path.join(folder, "a.zip"), "1", log, timelines, shots, rolled=older)
        _text, data = self.run_review([path])
        launches = data["sides"]["host"]["launches"]
        self.assertEqual(len(launches), 2)
        self.assertEqual(launches[0]["anchor"], "")        # the older launch has no time anchor
        self.assertEqual(launches[1]["anchor"], "selftest")

    def test_zip_entries_outside_the_folder_are_skipped(self):
        folder = tempfile.mkdtemp(prefix="slip-", dir=self.root)
        work = tempfile.mkdtemp(prefix="work-", dir=folder)
        path = os.path.join(folder, "bad.zip")
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("../escaped.txt", "x")
            archive.writestr("/abs.txt", "x")
            archive.writestr("c/host/starsector.log", "1000 [main] INFO  x  - Starting Starsector 0.98.5a-RC9\n")
        review.review([path], workdir=work)
        self.assertFalse(os.path.exists(os.path.join(folder, "escaped.txt")))
        self.assertFalse(os.path.exists(os.path.join(work, "escaped.txt")))

    def test_cli_writes_text_and_json(self):
        host_zip, guest_zip = self.zips()
        out = tempfile.mkdtemp(prefix="out-", dir=self.root)
        buffer = io.StringIO()
        with contextlib.redirect_stdout(buffer):
            code = cli.main(["review", host_zip, guest_zip, "--out", out, "--at", "21:03:20,21:05:20", "--show", "0"])
        self.assertEqual(code, 0)
        self.assertIn("== #141", buffer.getvalue())
        with open(os.path.join(out, "review.json")) as handle:
            data = json.load(handle)
        self.assertEqual(set(data["issues"]), {"136", "132", "139", "141", "142", "140"})
        self.assertTrue(os.path.isfile(os.path.join(out, "review.txt")))

    def test_cli_with_nothing_to_read(self):
        folder = tempfile.mkdtemp(prefix="empty-", dir=self.root)
        path = os.path.join(folder, "empty.zip")
        with zipfile.ZipFile(path, "w") as archive:
            archive.writestr("collected-1/host/readme.txt", "nothing")
        buffer = io.StringIO()
        with contextlib.redirect_stdout(buffer):
            code = cli.main(["review", path])
        self.assertEqual(code, 1)
        self.assertIn("no starsector.log, state timeline or record-shots folder inside", buffer.getvalue())

    def test_utc_offset_override(self):
        text, data = self.run_review(list(self.zips()), zone=-300)
        self.assertEqual(data["zoneMinutes"], -300)
        self.assertIn("given with --utc-offset", text)
        self.assertIn("from 2026-11-30 00:00:01", text)


if __name__ == "__main__":
    unittest.main()
