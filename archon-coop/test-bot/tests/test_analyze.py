import json
import os
import tempfile
import unittest

from coopbot import analyze, logscan, selftest
from tests import recordings as R

# Which check each breakage must fail. Others may fail too only where listed.
EXPECT = {
    "guest_purchase_lost": {"treasury"},
    "double_xp": {"xp"},
    "rules_stuck": {"rules", "treasury"},
    "follow_far": {"follow"},
    "no_allies": {"battles"},
    "stock_fit": {"loadout"},
    "market_owner": {"markets"},
    "supplies_lost": {"exchange"},
    "step_failed": {"storypoints", "script"},
    "early_quit": {"script"},
    "storypoint_twice": {"storypoints"},
}


def lines(path):
    with open(path) as handle:
        return handle.read().splitlines()


class AnalyzeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def grade(self, breaks=(), chunk_size=300, folder=None):
        root = folder or tempfile.mkdtemp(dir=self.root)
        host_dir, guest_dir = R.write(root, R.session(breaks), chunk_size=chunk_size)
        host_log, guest_log = R.write_logs(root)
        host, guest = selftest.load(host_dir), selftest.load(guest_dir)
        return {c["name"]: c for c in analyze.analyze(host, guest, lines(host_log), lines(guest_log))}

    def test_a_healthy_session_passes_every_check_it_can_judge(self):
        checks = self.grade()
        failed = {k: v["detail"] for k, v in checks.items() if v["status"] == analyze.FAIL}
        self.assertEqual({}, failed)
        for name in ("session", "rules", "treasury", "xp", "storypoints", "follow", "exchange", "loadout",
                     "battles", "markets", "script"):
            self.assertEqual(analyze.PASS, checks[name]["status"], name)

    def test_each_breakage_fails_its_own_check(self):
        for broken, names in EXPECT.items():
            with self.subTest(broken=broken):
                checks = self.grade((broken,))
                failed = {k for k, v in checks.items() if v["status"] == analyze.FAIL}
                self.assertTrue(names & failed, f"{broken}: expected one of {names}, failed {failed}")
                self.assertLessEqual(failed, names, f"{broken} also failed {failed - names}")

    def test_details_name_the_numbers(self):
        self.assertIn("-567", self.grade(("guest_purchase_lost",))["treasury"]["detail"])
        self.assertIn("+3000", self.grade(("double_xp",))["xp"]["detail"])
        self.assertIn("persean", self.grade(("market_owner",))["markets"]["detail"])

    def test_small_chunks_merge_into_the_same_timeline(self):
        checks = self.grade(chunk_size=40)
        self.assertEqual(analyze.PASS, checks["treasury"]["status"])
        self.assertEqual(analyze.PASS, checks["script"]["status"])

    def test_a_truncated_chunk_is_skipped_not_fatal(self):
        root = tempfile.mkdtemp(dir=self.root)
        host_dir, _ = R.write(root, R.session(), chunk_size=40)
        with open(os.path.join(host_dir, f"coop_selftest_{R.T0}_1.json.data"), "w") as handle:
            handle.write('{"samples": [')
        timeline = selftest.load(host_dir)
        self.assertGreater(len(timeline.samples), 100)

    def test_one_shared_saves_folder_is_split_by_role(self):
        root = tempfile.mkdtemp(dir=self.root)
        data = R.session()
        host_dir, guest_dir = R.write(root, data)
        shared = os.path.join(root, "shared")
        os.makedirs(shared)
        for folder, run in ((host_dir, R.T0), (guest_dir, R.T0 + 1)):
            for name in os.listdir(folder):
                with open(os.path.join(folder, name)) as src, \
                        open(os.path.join(shared, name.replace(str(R.T0), str(run))), "w") as dst:
                    dst.write(src.read())
        host, guest = selftest.load(shared, role="HOST"), selftest.load(shared, role="GUEST")
        self.assertEqual(("HOST", "GUEST"), (host.role, guest.role))
        self.assertNotEqual(host.run_id, guest.run_id)
        self.assertEqual(analyze.PASS, analyze.check_session(host, guest)["status"])

    def test_record_mode_still_compares_wallets_and_says_the_script_did_not_run(self):
        root = tempfile.mkdtemp(dir=self.root)
        data = R.session(mode="record")
        data["marks"] = {"host": [], "guest": []}
        host_dir, guest_dir = R.write(root, data)
        checks = {c["name"]: c for c in analyze.analyze(selftest.load(host_dir), selftest.load(guest_dir))}
        self.assertEqual(analyze.NOT_SEEN, checks["script"]["status"])
        self.assertEqual(analyze.PASS, checks["treasury"]["status"])
        self.assertIn("matched", checks["treasury"]["detail"])

    def test_no_session_stops_after_the_session_check(self):
        root = tempfile.mkdtemp(dir=self.root)
        data = R.session()
        for side in ("host", "guest"):
            for sample in data["samples"][side]:
                sample["session"] = False
        host_dir, guest_dir = R.write(root, data)
        checks = analyze.analyze(selftest.load(host_dir), selftest.load(guest_dir))
        self.assertEqual(analyze.FAIL, checks[0]["status"])
        self.assertIn("-Dcoop.selftest", checks[0]["detail"])
        self.assertEqual(["session", "host log", "guest log"], [c["name"] for c in checks])

    @staticmethod
    def host_run(run_id, credits, seeded=True):
        """A host run; seeded says the save already had a shared session (a reload, not a new campaign)."""
        t = selftest.Timeline(run_id=str(run_id), folder="x", role="HOST")
        t.samples = [{"t": run_id + i * 2000, "session": True, "credits": credits(i),
                      "persistent": {"coop.sharedTreasury.seeded": "true" if seeded or i else None},
                      "inForce": {"coop.sharedTreasury": True}} for i in range(40)]
        return t

    def test_reload_with_a_doubled_wallet_fails(self):
        run = self.host_run
        same = analyze.check_reload([run(1000, lambda i: 150_000), run(10_000_000, lambda i: 150_000)])
        doubled = analyze.check_reload([run(1000, lambda i: 150_000),
                                        run(10_000_000, lambda i: 150_000 if i < 5 else 300_000)])
        self.assertEqual(analyze.PASS, same["status"])
        self.assertEqual(analyze.FAIL, doubled["status"])
        self.assertEqual(analyze.NOT_SEEN, analyze.check_reload([run(1000, lambda i: 1)])["status"])

    def test_a_ship_lost_in_battle_is_noted_and_the_hosts_copy_must_catch_up(self):
        # Second Mac session: the guest's Wolf was destroyed, then the guest retreated.
        def lost(host_caught_up):
            data = R.session()
            end = R.ms(R.BATTLE[1])
            for sample in data["samples"]["guest"]:
                if sample["t"] > end:
                    sample["fleetSize"] = 1
                    if "ships" in sample:
                        sample["ships"] = sample["ships"][:1]
            for sample in data["samples"]["host"]:
                sample["abilities"]["coop_ally"]["active"] = True  # the host's ships join the guest's fight
                if sample["t"] > end + 20_000 and "partnerShips" in sample and not host_caught_up:
                    continue
                if sample["t"] > end and "partnerShips" in sample:
                    sample["partnerShips"] = sample["partnerShips"][:1]
            return data
        for caught_up, status in ((True, analyze.PASS), (False, analyze.FAIL)):
            with self.subTest(caught_up=caught_up):
                root = tempfile.mkdtemp(dir=self.root)
                host_dir, guest_dir = R.write(root, lost(caught_up))
                host, guest = selftest.load(host_dir), selftest.load(guest_dir)
                guest.battles, host.battles = host.battles, []  # make it the guest's battle
                check = analyze.check_battles(host, guest)
                self.assertEqual(status, check["status"], check["detail"])
                self.assertIn("1 ship(s) fewer (lost: wolf)", check["detail"])

    def test_a_new_campaign_after_an_old_one_is_not_a_reload(self):
        # Second Mac session: a fresh campaign starts unseeded at 32,000 and merges to 64,000.
        fresh = self.host_run(10_000_000, lambda i: 32_000 if i < 5 else 64_000, seeded=False)
        check = analyze.check_reload([self.host_run(1000, lambda i: 9_995), fresh])
        self.assertEqual(analyze.NOT_SEEN, check["status"])

    def test_the_host_following_the_guest_is_judged_too(self):
        def swapped(breaks=()):
            data = R.session(breaks)
            for host_s, guest_s in zip(data["samples"]["host"], data["samples"]["guest"]):
                host_s["x"], guest_s["x"] = guest_s["x"], host_s["x"]
                host_s["abilities"], guest_s["abilities"] = guest_s["abilities"], host_s["abilities"]
            return data
        for breaks, status in (((), analyze.PASS), (("follow_far",), analyze.FAIL)):
            with self.subTest(breaks=breaks):
                root = tempfile.mkdtemp(dir=self.root)
                host_dir, guest_dir = R.write(root, swapped(breaks))
                check = analyze.check_follow(selftest.load(host_dir), selftest.load(guest_dir))
                self.assertEqual(status, check["status"], check["detail"])
                self.assertTrue(check["detail"].startswith("host followed"), check["detail"])

    def test_market_translation_pairs_the_players_base(self):
        host = {"coop_base_1": {"marketId": "coop_base_1", "factionId": "player", "size": 3}}
        guest = {"coop_local_9": {"marketId": "coop_local_9", "factionId": "player", "size": 3}}
        self.assertEqual([], analyze.market_differences(host, guest, {"coop_base_1": "coop_local_9"}))
        self.assertEqual(2, len(analyze.market_differences(host, guest, {})))

    def test_window_keeps_a_baseline_and_only_the_window_marks(self):
        root = tempfile.mkdtemp(dir=self.root)
        host_dir, guest_dir = R.write(root, R.session())
        host, guest = selftest.load(host_dir), selftest.load(guest_dir)
        start = R.ms(R.SCRIPT + 30)
        cut_host = analyze.window(host, start, R.ms(R.SCRIPT + 60))
        cut_guest = analyze.window(guest, start, R.ms(R.SCRIPT + 60))
        self.assertEqual(["wallet-baseline", "host-credits"], [m["step"] for m in cut_host.marks])
        self.assertLess(cut_host.samples[0]["t"], start)
        treasury = analyze.check_treasury(cut_host, cut_guest)
        self.assertEqual(analyze.PASS, treasury["status"])
        self.assertIn("host-credits", treasury["detail"])
        self.assertNotIn("guest-credits", treasury["detail"])

    def test_log_evidence_is_found_by_row(self):
        root = tempfile.mkdtemp(dir=self.root)
        host_log, guest_log = R.write_logs(root, host_extra="9 [x] WARN Coop refused guest market owner m1 -> pirates\n")
        found = analyze.evidence(lines(host_log), lines(guest_log))
        self.assertIn(5, found)
        self.assertIn(29, found)
        self.assertEqual("guest", found[5][0][1])
        failing = analyze.evidence(lines(host_log), lines(guest_log), analyze.FAIL_EVIDENCE)
        self.assertIn(23, failing)

    def test_problem_lines_fail_the_log_check(self):
        root = tempfile.mkdtemp(dir=self.root)
        host_log, guest_log = R.write_logs(root, guest_extra="9 [x] ERROR Coop desync in fleet sync\n")
        checks = analyze.check_logs(lines(host_log), lines(guest_log))
        self.assertEqual([analyze.PASS, analyze.FAIL], [c["status"] for c in checks])
        self.assertIn("desync", checks[1]["detail"])

    def test_a_one_credit_rounding_gap_is_not_a_mismatch(self):
        # william's session: a fleet wipe took 20% of 28,032, leaving 22,425.6. The mod compares
        # whole credits rounded down (22,425 on both); the old recorder rounded the guest to 22,426.
        root = tempfile.mkdtemp(dir=self.root)
        data = R.session(mode="record")
        data["marks"] = {"host": [], "guest": []}
        for sample in data["samples"]["guest"]:
            if sample["t"] >= R.ms(R.SCRIPT + 100):
                sample["credits"] += 1
        host_dir, guest_dir = R.write(root, data)
        treasury = analyze.check_treasury(selftest.load(host_dir), selftest.load(guest_dir))
        self.assertEqual(analyze.PASS, treasury["status"], treasury["detail"])

    def test_a_real_wallet_gap_still_fails(self):
        root = tempfile.mkdtemp(dir=self.root)
        data = R.session(mode="record")
        data["marks"] = {"host": [], "guest": []}
        for sample in data["samples"]["guest"]:
            if sample["t"] >= R.ms(R.SCRIPT + 100):
                sample["credits"] += 2
        host_dir, guest_dir = R.write(root, data)
        self.assertEqual(analyze.FAIL, analyze.check_treasury(selftest.load(host_dir), selftest.load(guest_dir))["status"])

    def test_a_partner_quitting_on_purpose_is_not_a_problem(self):
        host = ["9 [coop-session-leave-watchdog] INFO coop.net.CoopNetPump - Coop told the partner this player is leaving (menu); no reconnect grace is owed on the far side"]
        guest = ["9 [Thread-3] WARN coop.net.CoopNetPump - Coop peer disconnected; session reset, awaiting reconnect as GUEST",
                 "9 [Thread-3] INFO coop.net.CoopNetPump - Coop desync dialog closed (COOP-SESSION)"]
        checks = analyze.check_logs(host, guest)
        self.assertEqual([analyze.PASS, analyze.PASS], [c["status"] for c in checks], checks)
        self.assertIn("left on purpose", checks[1]["detail"])
        lost = analyze.check_logs([], guest[:1])
        self.assertEqual(analyze.FAIL, lost[1]["status"], "an unexplained disconnect still counts")

    def test_an_exception_with_java_module_frames_is_found(self):
        # The RC9 fast-forward failure: frames start with java.base/, which the old pattern missed.
        lines = ["95944 [Thread-3] WARN  coop.time.CoopFastForwardLock  - Failed to resolve campaign fast-forward handles",
                 "java.lang.NoSuchMethodException: no such method: com.fs.starfarer.settings.StarfarerSettings.if(boolean)void/invokeStatic",
                 "\tat java.base/java.lang.invoke.MemberName.makeAccessException(MemberName.java:976)",
                 "\tat java.base/java.lang.invoke.MethodHandles$Lookup.findStatic(MethodHandles.java:2588)",
                 "\tat coop.time.CoopFastForwardLock.resolveEngineHandles(CoopFastForwardLock.java:284)",
                 "\tat coop.net.CoopNetPump.syncFastForwardLock(CoopNetPump.java:7197)",
                 "95950 [Thread-3] INFO  coop.net.CoopNetPump - next"]
        found = logscan.problems(lines)
        self.assertEqual(["exception"], [f["kind"] for f in found])
        self.assertIn("CoopFastForwardLock", "\n".join(found[0]["context"]))

    def test_a_connect_retry_the_log_already_explains_is_not_a_problem(self):
        # The first Mac run's only guest finding: the guest dialled before the host was listening.
        lines = ["136906 [Thread-3] WARN  coop.net.CoopNetService  - Coop TCP guest failed to connect to "
                 "127.0.0.1:7777; will retry",
                 "java.net.ConnectException: Connection refused",
                 "\tat java.base/sun.nio.ch.Net.pollConnect(Native Method)",
                 "\tat java.base/sun.nio.ch.SocketChannelImpl.finishConnect(SocketChannelImpl.java:946)",
                 "\tat coop.net.CoopNetService.pollConnect(CoopNetService.java:512)",
                 "136950 [Thread-3] INFO  coop.net.CoopNetPump - next"]
        self.assertEqual([], logscan.problems(lines))
        lines[0] = "136906 [Thread-3] WARN  coop.net.CoopNetService  - Coop TCP guest gave up"
        self.assertEqual(["exception"], [f["kind"] for f in logscan.problems(lines)], "without the retry it counts")

    def test_the_files_the_analyzer_reads_match_the_mods_names(self):
        # CoopSelfTestPlan.fileName("123", 0) is "coop_selftest_123_0.json"; writeJSONToCommon adds ".data".
        for name in ("coop_selftest_123_0.json.data", "coop_selftest_123_markets.json.data", "coop_selftest_123_0.json"):
            self.assertTrue(selftest.FILE.search(name), name)
        self.assertFalse(selftest.FILE.search("coop_options.json.data"))


if __name__ == "__main__":
    unittest.main()
