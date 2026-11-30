"""coop-mac.sh saves (issue #36): which save to load, from the game's own co-op save index.

Runs the real script against a fake app. What this cannot cover: the index the game writes on a
real Mac (CoopSaveIndex), and Starsector's Load Game list itself. Those are live checks.
"""

import json
import os
import subprocess
import tempfile
import time
import unittest

from tests import fakes

REPO = os.path.abspath(os.path.join(os.path.dirname(__file__), "..", "..", ".."))
COOP_MAC = os.path.join(REPO, "archon-coop", "mac", "coop-mac.sh")


def row(cid, folder, name, level, date, saved_at, role="GUEST", seed="MN-42"):
    return {"campaignId": cid, "saveDirName": folder, "characterName": name, "level": level,
            "gameDateTimestamp": 1, "gameDate": date, "savedAtMillis": saved_at,
            "role": role, "seedString": seed}


def local(millis):
    return time.strftime("%Y-%m-%d %H:%M", time.localtime(millis / 1000.0))


class MacSavesTest(unittest.TestCase):

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.app = fakes.mac_app(self.tmp.name)
        os.makedirs(os.path.join(self.app, "mods"))
        self.saves = os.path.join(self.app, "saves")
        os.makedirs(os.path.join(self.saves, "common"))
        self.index = os.path.join(self.saves, "common", "coop_saves.json.data")

    def tearDown(self):
        self.tmp.cleanup()

    def folders(self, *names):
        for name in names:
            os.makedirs(os.path.join(self.saves, name))

    def write_index(self, rows):
        with open(self.index, "w", encoding="utf-8") as handle:
            json.dump({"version": 1, "saves": rows}, handle)

    def run_saves(self):
        before = self.snapshot()
        result = subprocess.run(["bash", COOP_MAC, "saves", self.app], capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(before, self.snapshot(), "saves reads only")
        return result.stdout

    def snapshot(self):
        seen = {}
        for base, _dirs, files in os.walk(self.app):
            for name in files:
                path = os.path.join(base, name)
                with open(path, "rb") as handle:
                    seen[path] = handle.read()
        return seen

    def test_the_newest_campaigns_newest_save_is_the_one_to_load(self):
        self.folders("save_old_1", "save_new_1", "save_new_2", "save_other_1")
        old_at, new_at, newer_at, other_at = 1_700_000_000_000, 1_700_000_500_000, 1_700_000_900_000, 1_600_000_000_000
        self.write_index([
            row("camp-a", "save_old_1", "Ayo", 3, "Cycle 206, Kerenth 1", old_at),
            row("camp-a", "save_new_2", "Ayo", 5, "Cycle 206, Kerenth 20", newer_at),
            row("camp-a", "save_new_1", "Ayo", 4, "Cycle 206, Kerenth 12", new_at),
            row("camp-b", "save_other_1", "Bea", 9, "Cycle 207, Ashra 3", other_at, role="HOST", seed="MN-7"),
        ])

        text = self.run_saves()

        first, _, rest = text.partition("Older co-op campaigns")
        self.assertIn("To carry on your latest co-op campaign, use Load Game and pick:", first)
        self.assertIn("Ayo, level 5, Cycle 206, Kerenth 20, saved %s" % local(newer_at), first)
        self.assertIn("played as guest, seed MN-42, folder saves/save_new_2", first)
        self.assertNotIn("Kerenth 12", text, "only each campaign's newest save")
        self.assertIn("Bea, level 9, Cycle 207, Ashra 3", rest)
        self.assertIn("played as host, seed MN-7, folder saves/save_other_1", rest)
        self.assertIn("If the two saves are from\ndifferent points, the game says which one to load", text)

    def test_a_save_whose_folder_is_gone_is_skipped(self):
        self.folders("save_kept")
        self.write_index([
            row("camp-a", "save_kept", "Ayo", 4, "Cycle 206, Kerenth 12", 1_700_000_000_000),
            row("camp-a", "save_deleted", "Ayo", 6, "Cycle 206, Kerenth 30", 1_700_000_900_000),
        ])

        text = self.run_saves()

        self.assertIn("folder saves/save_kept", text)
        self.assertNotIn("save_deleted", text)
        self.assertNotIn("Older co-op campaigns", text)

    def test_every_folder_gone_says_so(self):
        self.write_index([row("camp-a", "save_deleted", "Ayo", 6, "Cycle 206, Kerenth 30", 1)])

        text = self.run_saves()

        self.assertIn("is still in the saves folder", text)
        self.assertIn("Use Load Game and pick your newest co-op save", text)

    def test_no_index_yet(self):
        text = self.run_saves()

        self.assertIn("No co-op saves yet", text)
        self.assertIn("coop_saves.json.data is not there", text)

    def test_an_unreadable_index_is_left_alone(self):
        with open(self.index, "w", encoding="utf-8") as handle:
            handle.write("{not json")

        text = self.run_saves()

        self.assertIn("Could not read", text)
        self.assertIn("Nothing was changed.", text)

    def test_a_row_without_a_campaign_id_or_folder_name(self):
        self.write_index([
            row("", "x", "Nobody", 1, "", 5),
            row("camp-a", "", "Ayo", 2, "", 0),
        ])

        text = self.run_saves()

        self.assertNotIn("Nobody", text, "a row without a campaign id is never offered")
        self.assertIn("Ayo, level 2, an unknown game date, saved at an unknown time", text)
        self.assertNotIn("folder saves/", text)


if __name__ == "__main__":
    unittest.main()
