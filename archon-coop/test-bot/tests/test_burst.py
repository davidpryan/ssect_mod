import json
import os
import tempfile
import unittest

from coopbot import burst


def _rows(n=120, speed=0.2, jump_at=None, jump=6.0, cam_follows=False, shot_every=0, dt=1000 / 60):
    rows = []
    for i in range(n):
        t = i * dt
        x = 1000.0 + speed * t + (jump if i == jump_at else 0.0)
        v = {"mirror.x": x, "mirror.y": 0.0, "cam.x": x if cam_follows else 0.0, "cam.y": 0.0, "cam.zoom": 1.0,
             "focus": 1}
        row = {"frame": i, "tMs": t, "dtMs": 0.0 if i == 0 else dt, "where": "campaign", "v": v}
        if shot_every and i % shot_every == 0:
            row["shot"] = True
        rows.append(row)
    return rows


class TrackTest(unittest.TestCase):
    def test_steady_motion_has_no_jerks(self):
        t = burst.track(_rows(), "mirror.x", "mirror.y", "cam.x", "cam.y", "cam.zoom")
        self.assertEqual(0, t["jerkFrames"])
        self.assertAlmostEqual(200.0, t["screenSpeedMedianPx"], places=0)
        self.assertLess(t["offMaxPx"], 0.01)

    def test_one_frame_off_the_path_is_found(self):
        t = burst.track(_rows(jump_at=40), "mirror.x", "mirror.y", "cam.x", "cam.y", "cam.zoom")
        self.assertGreaterEqual(t["jerkFrames"], 1)
        self.assertIn(40, [j["frame"] for j in t["worstJerks"]])
        self.assertAlmostEqual(6.0, t["offMaxPx"], places=0)

    def test_a_long_frame_at_steady_speed_is_not_a_jerk(self):
        rows = _rows()
        for r in rows[60:]:
            r["tMs"] += 50
            r["v"]["mirror.x"] += 0.2 * 50
        rows[60]["dtMs"] += 50
        t = burst.track(rows, "mirror.x", "mirror.y", "cam.x", "cam.y", "cam.zoom")
        self.assertEqual(0, t["jerkFrames"], "speed held over a slow frame looks smooth, only less often")

    def test_a_camera_that_follows_leaves_nothing_moving_on_screen(self):
        t = burst.track(_rows(cam_follows=True, jump_at=40), "mirror.x", "mirror.y", "cam.x", "cam.y", "cam.zoom")
        self.assertEqual(0, t["jerkFrames"])
        self.assertLess(t["screenSpeedMedianPx"], 1.0)

    def test_the_frame_after_a_picture_is_left_out(self):
        rows = _rows(shot_every=4)
        for i in range(1, len(rows), 4):
            rows[i]["dtMs"] += 30          # the picture's cost
            for r in rows[i:]:
                r["tMs"] += 30
        timing = burst.frame_timing(rows)
        self.assertEqual(0, timing["hitches"])
        self.assertAlmostEqual(1000 / 60, timing["dtMedianMs"], places=1)
        self.assertEqual(30, timing["pictureFrames"])


class ClampTest(unittest.TestCase):
    def test_frames_the_engine_clamped_are_counted(self):
        rows = _rows(n=10)
        for r in rows:
            r["v"]["amount"] = 1 / 60
        rows[5]["dtMs"] = 50.0
        rows[5]["v"]["amount"] = 1 / 30
        timing = burst.frame_timing(rows)
        self.assertEqual(1, timing["clampedFrames"])
        self.assertAlmostEqual(50 - 1000 / 30, timing["clockLostMs"], places=1)


class TimelineTest(unittest.TestCase):
    def test_the_cursor_rate_comes_from_the_rows(self):
        rows = []
        cursor = 100.0
        for i in range(60):
            rate = 1.0 if i < 30 else 1.02 if i < 40 else 0.96 if i < 50 else 1.0
            if i == 55:
                cursor += 1.0     # a re-seat
            cursor += rate / 60
            rows.append({"frame": i, "tMs": i * 16.7, "dtMs": 16.7,
                         "v": {"tl.cursor": cursor, "tl.gameDt": 1 / 60, "tl.latest": cursor + 0.15,
                               "mirror.coasting": 1 if i == 45 else 0, "mirror.samples": 6}})
        tl = burst.timeline(rows, [{"kind": "snapshot.in", "v": {"added": 0}}, {"kind": "snapshot.in", "v": {"added": 1}}])
        rates = tl["cursorRates"]
        self.assertEqual(10, rates["catchUp"])
        self.assertEqual(10, rates["slowDown"])
        self.assertEqual(1, rates["jump"])
        self.assertEqual(1, tl["seats"])
        self.assertEqual(1, tl["coastingFrames"])
        self.assertEqual(1, tl["staleSnapshots"])
        self.assertAlmostEqual(150.0, tl["leadMedianMs"], places=0)
        self.assertNotIn("timescales", tl, "a build without the timeline's own timescale reports none")


class IntervalsTest(unittest.TestCase):
    def test_gaps_and_jitter_between_snapshots(self):
        events = [{"kind": "snapshot.in", "tMs": t, "v": {"sentGameTimeMillis": s}}
                  for t, s in ((0, 1000), (50, 1050), (100, 1100), (260, 1150), (270, 1200))]
        out = burst.intervals(events, "snapshot.in", "sentGameTimeMillis")
        self.assertEqual(5, out["count"])
        self.assertEqual(160, out["gapMaxMs"])
        self.assertEqual(50, out["stampGapMedianMs"])
        self.assertGreater(out["arrivalJitterP95Ms"], 50)
        self.assertEqual(0, out["outOfOrder"])


class SaveTest(unittest.TestCase):
    def test_a_burst_is_saved_as_csv_pictures_and_a_summary(self):
        with tempfile.TemporaryDirectory() as tmp:
            rows = _rows(jump_at=40, shot_every=4)
            fetched = {"status": {"state": "done"}, "rows": rows,
                       "events": [{"kind": "snapshot.in", "frame": 0, "tMs": 0, "v": {"x": 1, "added": 1}}],
                       "shots": [{"n": 1, "frame": 0, "tMs": 0.0, "jpegBase64": "/9j/4A=="},
                                 {"n": 2, "frame": 4, "tMs": 66.7, "jpegBase64": "not base64!"}]}
            summary = burst.save(os.path.join(tmp, "b", "host"), "host", fetched)
            folder = os.path.join(tmp, "b", "host")
            with open(os.path.join(folder, "trace.csv"), encoding="utf-8") as handle:
                header = handle.readline().strip().split(",")
            self.assertEqual(["frame", "tMs", "dtMs", "where", "shot"], header[:5])
            self.assertIn("mirror.x", header)
            self.assertTrue(os.path.isfile(os.path.join(folder, "events.csv")))
            self.assertEqual(["001-t00000ms.jpg"], os.listdir(os.path.join(folder, "frames")))
            with open(os.path.join(folder, "summary.json"), encoding="utf-8") as handle:
                saved = json.load(handle)
            self.assertEqual(summary["line"], saved["line"])
            self.assertIn("partner fleet", summary["line"])
            self.assertGreaterEqual(saved["tracks"]["mirror"]["jerkFrames"], 1)
            burst.write_index(os.path.join(tmp, "bursts"), [{"name": "b", "about": "test", "at": "12:00",
                                                              "dir": "b", "windows": {"host": summary}}], "now")
            with open(os.path.join(tmp, "bursts", "index.html"), encoding="utf-8") as handle:
                page = handle.read()
            self.assertIn("b/host/frames/001-t00000ms.jpg", page)
            self.assertIn("play", page)


if __name__ == "__main__":
    unittest.main()
