import json
import os
import tempfile
import unittest

from coopbot import checklist
from tests import recordings as R

PLAN = os.path.join(os.path.dirname(checklist.__file__), "plan.md")


class PlanTest(unittest.TestCase):
    def test_the_bots_copy_of_the_plan_has_every_row(self):
        with open(PLAN) as handle:
            rows = checklist.parse_plan(handle.read())
        self.assertEqual(list(range(1, 32)), [r.number for r in rows])
        self.assertIn("Shared treasury", rows[1].do)

    def test_rows_are_picked_by_list_and_range(self):
        rows = [checklist.Row(n, f"do {n}", "p", "f") for n in range(1, 11)]
        self.assertEqual([2, 3, 8, 9, 10], [r.number for r in checklist.pick_rows(rows, "2,3,8-10")])
        self.assertEqual(10, len(checklist.pick_rows(rows, None)))

    def test_only_the_first_plan_table_is_read(self):
        text = ("| # | Do this | Pass | Fail |\n| --- | --- | --- | --- |\n| 1 | a | b | c |\n\n"
                "| # | Other | x | y |\n| 9 | no | no | no |\n")
        self.assertEqual([1], [r.number for r in checklist.parse_plan(text)])

    def test_the_fuller_plan_file_wins(self):
        with tempfile.TemporaryDirectory() as folder:
            short = "| # | Do this | Pass | Fail |\n| --- | --- | --- | --- |\n| 1 | a | b | c |\n"
            with open(os.path.join(folder, "TEST_PLAN_MAC.md"), "w") as handle:
                handle.write(short)
            with open(os.path.join(folder, "INSTALL_AND_TEST.md"), "w") as handle:
                handle.write(short + "| 2 | d | e | f |\n")
            self.assertTrue(checklist.find_plan(near=folder).endswith("INSTALL_AND_TEST.md"))

    def test_junit_results_are_counted(self):
        with tempfile.TemporaryDirectory() as repo:
            folder = os.path.join(repo, "build", "test-results", "test")
            os.makedirs(folder)
            with open(os.path.join(folder, "TEST-coop.XTest.xml"), "w") as handle:
                handle.write('<testsuite name="coop.XTest" tests="3" failures="1" errors="0">'
                             '<testcase name="a" classname="coop.XTest"></testcase>'
                             '<testcase name="b" classname="coop.XTest"><failure message="x"/></testcase>'
                             '<testcase name="c" classname="coop.XTest"></testcase></testsuite>')
            self.assertEqual((3, 1, ["XTest.b"]), checklist.junit_summary(repo))
            self.assertIsNone(checklist.junit_summary(os.path.join(repo, "nothing")))


class WalkThroughTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        root = self.tmp.name
        self.host_common, self.guest_common = R.write(root, R.session(("guest_purchase_lost",)))
        self.host_log, self.guest_log = R.write_logs(root)
        self.sources = checklist.Sources(self.host_log, self.guest_log, self.host_common, self.guest_common)
        self.out = os.path.join(root, "out", "checklist")
        os.makedirs(os.path.dirname(self.out))

    def tearDown(self):
        self.tmp.cleanup()

    def walk(self, row_numbers, answers, clock_seconds, on_enter=None):
        with open(PLAN) as handle:
            rows = checklist.pick_rows(checklist.parse_plan(handle.read()), row_numbers)
        answers, times, said = list(answers), [R.ms(s) for s in clock_seconds], []

        def ask(prompt):
            if prompt.startswith("Enter when done") and on_enter:
                on_enter.pop(0)()
            return answers.pop(0)
        results = checklist.run(rows, self.sources, self.out, PLAN, {"started": "now"}, ask=ask,
                                say=said.append, now_ms=lambda: times.pop(0), sleep=lambda s: None,
                                wait_timeout=0)
        return results, said

    def append(self, path, line):
        def go():
            with open(path, "a") as handle:
                handle.write(line + "\n")
        return go

    def test_rows_get_the_files_verdict_and_the_person_decides(self):
        storage = self.append(self.guest_log, "9 [x] INFO Coop storage: refunded this side's storage fee of 300")
        results, said = self.walk(
            "2,5,10",
            ["", "", "note on 2", "", "", "", "", "", "f", "flagship stayed AI"],
            [R.SCRIPT + 30, R.SCRIPT + 70, 0, 0, 0, 0],
            on_enter=[lambda: None, storage, lambda: None])
        by_row = {r["row"]: r for r in results}
        self.assertEqual("fail", by_row[2]["suggested"], "the guest's -567 never reached the host")
        self.assertEqual("fail", by_row[2]["result"])
        self.assertEqual("pass", by_row[5]["suggested"])
        self.assertIsNone(by_row[10]["suggested"], "row 10 is eyes only")
        self.assertEqual("fail", by_row[10]["result"])
        self.assertEqual("flagship stayed AI", by_row[10]["note"])
        self.assertTrue(any("p, f or n" in line for line in said))
        with open(self.out + ".json") as handle:
            saved = json.load(handle)
        self.assertEqual([2, 5, 10], [r["row"] for r in saved["results"]])
        with open(self.out + ".md") as handle:
            self.assertIn("| 10 |", handle.read())

    def test_skip_and_quit_keep_what_was_done(self):
        results, _ = self.walk("2,3,6", ["s", "q"], [0, 0, 0])
        self.assertEqual([(2, "not run")], [(r["row"], r["result"]) for r in results])
        with open(self.out + ".json") as handle:
            self.assertEqual(1, len(json.load(handle)["results"]))

    def test_a_row_window_sees_only_its_own_lines(self):
        old = self.append(self.host_log, "9 [x] WARN Coop desync in fleet sync")
        old()   # written before the row starts: not this row's problem
        results, _ = self.walk("6", ["", "", ""], [R.SCRIPT + 90, R.SCRIPT + 140])
        self.assertEqual("pass", results[0]["suggested"])
        self.assertFalse(any("desync" in n for n in results[0]["notes"]))

    def test_a_problem_during_the_row_suggests_fail(self):
        desync = self.append(self.host_log, "9 [x] WARN Coop desync in fleet sync")
        results, _ = self.walk("6", ["", "", ""], [R.SCRIPT + 90, R.SCRIPT + 140], on_enter=[desync])
        self.assertEqual("fail", results[0]["suggested"])

    def test_quitting_and_reconnecting_is_not_a_problem_on_row_4(self):
        drop = self.append(self.host_log, "9 [x] WARN Coop peer disconnected: closed")
        results, _ = self.walk("4", ["", "p", ""], [0, 0], on_enter=[drop])
        self.assertFalse(any("peer-disconnected" in n for n in results[0]["notes"]))


if __name__ == "__main__":
    unittest.main()
