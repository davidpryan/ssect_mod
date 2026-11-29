import io
import json
import os
import tempfile
import unittest

from coopbot import bridge, campaign, drive
from tests.fakebridge import BUY_PRICE, SELL_PRICE, TOKEN, FakeGames, World


class _NoInput:
    def isatty(self):
        return False


class CampaignStepsTest(unittest.TestCase):
    """The shared, trade and save steps against the two fake games, with bugs planted one at a time."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.out = os.path.join(self.tmp.name, "report")

    def tearDown(self):
        self.tmp.cleanup()

    def run_steps(self, steps, verbs="test,campaign", collect=None, together=True, planted=None, **world_kw):
        world = World(**world_kw)
        for key, value in (planted or {}).items():
            setattr(world, key, value)
        world.t = 5
        world.guest_ready = True
        world.session = True
        if together:
            world.guest_pos = {"locationId": world.host_pos["locationId"], "x": world.host_pos["x"] + 300,
                               "y": world.host_pos["y"]}
        games = FakeGames(world)
        self.addCleanup(games.close)
        host = bridge.Bridge("host", games.port("host"), token=TOKEN["host"], verbs=verbs, timeout=0.4)
        guest = bridge.Bridge("guest", games.port("guest"), token=TOKEN["guest"], verbs=verbs, timeout=0.4)
        out = io.StringIO()
        run = drive.Run(host, guest, self.out, console=drive.Console(out=out, stdin=_NoInput()),
                        clock=lambda: world.t, sleep=world.advance, zip_report=False,
                        collect=collect or (lambda: ("/nonexistent", {"host": 0, "guest": 0})))
        run.run(steps)
        return world, run, out.getvalue()

    @staticmethod
    def status(run, step):
        return next(s["status"] for s in run.steps if s["step"] == step)

    @staticmethod
    def check(run, name):
        return next(c for c in run.checks if c["check"] == name)

    def test_every_shared_check_passes_and_leaves_the_campaign_as_it_found_it(self):
        world, run, text = self.run_steps(["shared"])
        self.assertEqual(drive.PASS, self.status(run, "shared"), text)
        for name in ("wallet", "story points", "experience", "supplies gift", "ship gift", "standing", "bounties",
                     "missions", "blueprint", "saved design", "production order", "faction state in step"):
            self.assertEqual(campaign.PASS, self.check(run, name)["status"], f"{name}: {text}")
        self.assertEqual({"host": {"hvd", "lightmortar"}, "guest": {"hvd", "lightmortar"}}, world.blueprints,
                         "the check's blueprint is forgotten on both games again")
        self.assertEqual({"host": [], "guest": []}, world.designs)
        self.assertEqual({"host": {}, "guest": {}}, world.orders)
        self.assertEqual({"host": 64000, "guest": 64000}, world.wallet)
        self.assertEqual({"host": 3, "guest": 3}, world.story_points)
        self.assertEqual({"host": 100, "guest": 80}, world.supplies)
        self.assertEqual(world.relations["host"], world.relations["guest"])
        self.assertEqual(0.0, world.relations["host"]["hegemony"], "the standing is put back")
        self.assertEqual(3, len(world.ships["guest"]), "the ship came back")
        self.assertEqual(1, len(world.ships["host"]))
        self.assertEqual({"host": 12200, "guest": 12200}, world.xp, "experience is the one thing not taken back")
        self.assertIn(("host", "shared"), [(s["window"], s["label"]) for s in run.shots])

    def test_the_report_lists_every_campaign_check(self):
        _, run, _ = self.run_steps(["shared", "trade"])
        with open(os.path.join(self.out, "report.md"), encoding="utf-8") as handle:
            report = handle.read()
        self.assertIn("## Campaign checks", report)
        self.assertIn("| shared | ship gift | pass |", report)
        self.assertIn("| trade | guest trade | pass |", report)
        with open(os.path.join(self.out, "report.json"), encoding="utf-8") as handle:
            self.assertEqual(len(run.checks), len(json.load(handle)["checks"]))

    def test_a_share_that_never_arrives_fails_that_check_and_the_step(self):
        _, run, text = self.run_steps(["shared"], xp_not_shared=True)
        self.assertEqual(drive.FAIL, self.status(run, "shared"))
        row = self.check(run, "experience")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("the guest's experience stayed at 12000", row["detail"])
        self.assertEqual(campaign.PASS, self.check(run, "wallet")["status"], "the other checks still run")

    def test_with_the_rule_off_the_other_wallet_must_stay_put(self):
        world, run, text = self.run_steps(["shared", "trade"], rules={"coop.sharedTreasury": False})
        wallet = self.check(run, "wallet")
        self.assertEqual(campaign.PASS, wallet["status"], text)
        self.assertIn("the rule is off: the host's credits stayed at 64000", wallet["detail"])
        self.assertIn("separate wallets, the host's stayed put", self.check(run, "guest trade")["detail"])
        own_trade = 5 * (BUY_PRICE - SELL_PRICE)
        self.assertEqual({"host": 64000 - own_trade, "guest": 64000 - own_trade}, world.wallet,
                         "each game paid only for its own trade")

    def test_the_shared_faction_crosses_both_ways(self):
        _, run, text = self.run_steps(["shared"])
        self.assertIn("the host knew it", self.check(run, "blueprint")["detail"])
        self.assertIn("removing it on the guest reached the host", self.check(run, "saved design")["detail"])
        self.assertIn("cancelling it on the host reached the guest", self.check(run, "production order")["detail"])
        self.assertIn("blueprints, saved designs, production orders, administrators match",
                      self.check(run, "faction state in step")["detail"], text)

    def test_with_the_faction_rules_off_the_other_game_must_stay_put(self):
        off = {k: False for k in ("coop.sharedBlueprints", "coop.sharedDesigns", "coop.sharedProduction",
                                  "coop.sharedAdmins")}
        world, run, text = self.run_steps(["shared"], rules=off)
        for name in ("blueprint", "saved design", "production order"):
            row = self.check(run, name)
            self.assertEqual(campaign.PASS, row["status"], text)
            self.assertIn("the rule is off", row["detail"])
        self.assertEqual(campaign.SKIP, self.check(run, "faction state in step")["status"])
        self.assertEqual({"host": [], "guest": []}, world.designs, "the host's design is removed again")
        self.assertEqual({"host": {}, "guest": {}}, world.orders, "the guest's order is cancelled again")

    def test_a_design_that_never_reaches_the_guest_fails(self):
        world, run, _ = self.run_steps(["shared"], designs_not_shared=True)
        row = self.check(run, "saved design")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("the guest's refit designs still lack it", row["detail"])
        self.assertEqual(drive.FAIL, self.status(run, "shared"))
        self.assertEqual({"host": [], "guest": []}, world.designs, "cleaned up even after a failure")

    def test_faction_state_that_never_agrees_fails_the_digest_check(self):
        _, run, _ = self.run_steps(["shared"], digest_drift=True)
        row = self.check(run, "faction state in step")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("different administrators", row["detail"])

    def test_a_build_without_the_faction_verbs_skips_that_part(self):
        _, run, text = self.run_steps(["shared"], faction_verbs=False)
        self.assertEqual(campaign.SKIP, self.check(run, "shared faction")["status"])
        self.assertEqual(drive.PASS, self.status(run, "shared"), text)

    def test_a_ship_gift_that_loses_its_d_mods_is_a_failure(self):
        _, run, _ = self.run_steps(["shared"], fit_lost=True)
        row = self.check(run, "ship gift")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("dmods", row["detail"])

    def test_standings_that_never_reach_the_guest_fail(self):
        _, run, _ = self.run_steps(["shared"], rep_stuck=True)
        row = self.check(run, "standing")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("hegemony", row["detail"])

    def test_no_spare_ship_or_bounty_is_a_skip_not_a_failure(self):
        _, run, text = self.run_steps(["shared"], one_ship=True, no_bounty=True)
        self.assertEqual(campaign.SKIP, self.check(run, "ship gift")["status"])
        self.assertEqual(campaign.SKIP, self.check(run, "bounties")["status"])
        self.assertEqual(drive.PASS, self.status(run, "shared"), text)

    def test_the_hosts_mission_reaches_the_guest_and_ends_there(self):
        world, run, text = self.run_steps(["shared"])
        row = self.check(run, "missions")
        self.assertEqual(campaign.PASS, row["status"], text)
        self.assertIn("Jangala", row["detail"])
        self.assertEqual([], world.mission_seeded, "the seeded bounty is ended again")
        self.assertEqual(["ENDED"], [r["stage"] for r in world.mission_entries["guest"]])

    def test_a_mission_that_never_reaches_the_guest_fails_and_is_still_ended(self):
        world, run, _ = self.run_steps(["shared"], planted={"mission_lost": True})
        row = self.check(run, "missions")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("did not show it", row["detail"])
        self.assertEqual([], world.mission_seeded, "the runner ends what it posted even when the check fails")

    def test_a_mission_that_never_ends_on_the_guest_fails(self):
        _, run, _ = self.run_steps(["shared"], planted={"mission_sticks": True})
        row = self.check(run, "missions")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("still live there", row["detail"])

    def test_shared_missions_off_is_a_skip(self):
        world, run, _ = self.run_steps(["shared"], rules={"coop.sharedMissions": False})
        self.assertEqual(campaign.SKIP, self.check(run, "missions")["status"])
        self.assertFalse(any(cmd == "missionseed" for _, cmd, _ in world.calls), "nothing posted with the rule off")

    def test_the_host_listens_in_while_the_guest_is_docked(self):
        world, run, text = self.run_steps(["trade"])
        self.assertEqual(drive.PASS, self.status(run, "trade"), text)
        row = self.check(run, "listen in")
        self.assertEqual(campaign.PASS, row["status"], text)
        self.assertIn("the suggestion 'Trade or hire' reached the guest", row["detail"])
        self.assertIn("Stop listening closed the copy", row["detail"])
        self.assertEqual({"host": None, "guest": None}, world.listening)
        self.assertIn(("host", "convo", {"listen": False}), world.calls)
        self.assertEqual(campaign.PASS, self.check(run, "host trade")["status"], "the host docked after")

    def test_listen_in_is_skipped_on_a_build_without_it_or_with_the_rule_off(self):
        _, run, text = self.run_steps(["trade"], convo=False)
        self.assertEqual(campaign.SKIP, self.check(run, "listen in")["status"], text)
        self.assertEqual(drive.PASS, self.status(run, "trade"), text)
        _, run, text = self.run_steps(["trade"], rules={"coop.listenIn": False})
        row = self.check(run, "listen in")
        self.assertEqual(campaign.SKIP, row["status"], text)
        self.assertIn("Listen in is off", row["detail"])

    def test_a_copy_that_never_fills_fails_and_still_stops_listening(self):
        world, run, text = self.run_steps(["trade"], convo="deaf")
        row = self.check(run, "listen in")
        self.assertEqual(campaign.FAIL, row["status"], text)
        self.assertIn("never filled", row["detail"])
        self.assertIsNone(world.listening["host"], "the finally stopped listening")
        self.assertEqual(campaign.PASS, self.check(run, "host trade")["status"], text)

    def test_a_lost_suggestion_or_a_copy_that_will_not_close_fails(self):
        _, run, text = self.run_steps(["trade"], convo="lost")
        row = self.check(run, "listen in")
        self.assertEqual(campaign.FAIL, row["status"], text)
        self.assertIn("the guest heard 'nothing'", row["detail"])
        _, run, text = self.run_steps(["trade"], convo="sticky")
        row = self.check(run, "listen in")
        self.assertEqual(campaign.FAIL, row["status"], text)
        self.assertIn("Stop listening left the copy open", row["detail"])

    def test_a_guest_trade_the_hosts_shop_never_sees_fails(self):
        world, run, text = self.run_steps(["trade"], stock_not_synced=True)
        row = self.check(run, "guest trade")
        self.assertEqual(campaign.FAIL, row["status"])
        self.assertIn("the host's shop still has 120 supplies", row["detail"])
        self.assertEqual(campaign.PASS, self.check(run, "host trade")["status"])

    def test_each_game_trades_at_the_same_market_and_the_wallets_follow(self):
        world, run, text = self.run_steps(["trade"])
        self.assertEqual(drive.PASS, self.status(run, "trade"), text)
        self.assertEqual([("guest", "jangala", "supplies", 5), ("guest", "jangala", "supplies", -5),
                          ("host", "jangala", "supplies", 5), ("host", "jangala", "supplies", -5)], world.trades)
        cost = 2 * 5 * (BUY_PRICE - SELL_PRICE)
        self.assertEqual({"host": 64000 - cost, "guest": 64000 - cost}, world.wallet)
        self.assertEqual({"supplies": 120, "fuel": 300}, world.stock["host"]["jangala"])
        self.assertEqual({"host": None, "guest": None}, world.docked, "both dock dialogs are closed again")
        self.assertIn("the host's shop went 120 -> 115 -> 120", self.check(run, "guest trade")["detail"])
        labels = {s["label"] for s in run.shots}
        self.assertTrue({"guest-docked", "host-docked", "traded"} <= labels, labels)

    def test_a_market_in_another_system_is_reached_by_a_jump_first(self):
        world, run, text = self.run_steps(["trade"], together=False)
        self.assertEqual(drive.PASS, self.status(run, "trade"), text)
        self.assertEqual("system:askonia", world.host_pos["locationId"], "the host jumped to the guest's market")
        self.assertTrue(all(market == "sindria" for _, market, _, _ in world.trades))

    def test_a_bridge_on_the_plain_test_list_skips_the_campaign_steps_and_says_how_to_turn_them_on(self):
        world, run, text = self.run_steps(["preflight", "shared", "trade"], verbs="test", campaign_verbs=False)
        self.assertEqual(drive.WARN, self.status(run, "preflight"))
        for step in ("shared", "trade"):
            self.assertEqual(drive.SKIP, self.status(run, step))
            self.assertIn("coop-mac.sh bridge both on", next(s for s in run.steps if s["step"] == step)["detail"])
        sent = {cmd for _, cmd, _ in world.calls}
        self.assertFalse(sent & campaign.CAMPAIGN_VERBS, "nothing is asked of a list that refuses it")

    def test_a_game_that_refuses_the_campaign_verbs_is_named(self):
        _, run, _ = self.run_steps(["shared"], campaign_verbs=False)
        detail = next(s for s in run.steps if s["step"] == "shared")["detail"]
        self.assertIn("refuses the campaign verbs", detail)

    def test_no_campaign_turns_both_steps_off(self):
        world, run, _ = self.run_steps(["shared", "trade"])
        self.assertEqual(drive.PASS, self.status(run, "shared"))
        world2 = World()
        out = io.StringIO()
        run2 = drive.Run(bridge.Bridge("host", 1, token="a", verbs="test,campaign"),
                         bridge.Bridge("guest", 2, token="b", verbs="test,campaign"), None,
                         console=drive.Console(out=out, stdin=_NoInput()), clock=lambda: world2.t,
                         sleep=world2.advance, campaign=False)
        self.assertEqual(drive.SKIP, run2.step_shared())
        self.assertEqual(drive.SKIP, run2.step_trade())

    def test_the_save_step_saves_on_the_host_and_the_log_shows_the_guests_paired_save(self):
        folder = os.path.join(self.tmp.name, "logs")
        os.makedirs(os.path.join(folder, "guest"))
        with open(os.path.join(folder, "guest", "starsector.log"), "w", encoding="utf-8") as handle:
            handle.write("INFO Coop save checkpoint 3 received (manual save); autosaving as soon as no screen is open\n"
                         "INFO Coop coordinated autosave performed (checkpoint 3)\n")
        world, run, text = self.run_steps(["save"], collect=lambda: (folder, {"host": 0, "guest": 0}))
        self.assertEqual(drive.PASS, self.status(run, "save"), text)
        self.assertIsNotNone(world.saved_at)
        self.assertEqual(campaign.PASS, self.check(run, "guest paired save")["status"])
        self.assertEqual(drive.PASS, self.status(run, "logs"))

    def test_a_host_save_the_guest_never_pairs_is_flagged_in_the_logs_step(self):
        folder = os.path.join(self.tmp.name, "logs")
        os.makedirs(os.path.join(folder, "guest"))
        with open(os.path.join(folder, "guest", "starsector.log"), "w", encoding="utf-8") as handle:
            handle.write("INFO nothing about saves\n")
        _, run, _ = self.run_steps(["save"], collect=lambda: (folder, {"host": 0, "guest": 0}))
        self.assertEqual(campaign.FAIL, self.check(run, "guest paired save")["status"])
        self.assertEqual(drive.WARN, self.status(run, "logs"))

    def test_the_partner_line_names_the_partners_system_apart_and_says_beside_you_after_the_teleport(self):
        world, run, text = self.run_steps(["teleport"], together=False, partner_ui=True)
        self.assertEqual(drive.PASS, self.status(run, "teleport"), text)
        apart = self.check(run, "partner line (apart)")
        self.assertEqual(campaign.PASS, apart["status"], apart["detail"])
        self.assertIn("host: 'Partner Guest · Askonia'", apart["detail"])
        together = self.check(run, "partner line (together)")
        self.assertEqual(campaign.PASS, together["status"], together["detail"])
        self.assertIn("beside you", together["detail"])

    def test_fleets_on_one_spot_are_moved_far_enough_apart_for_the_arrow(self):
        world, run, text = self.run_steps(["teleport"], partner_ui=True)
        moved = [args for game, cmd, args in world.calls if game == "guest" and cmd == "moveaway"]
        self.assertEqual(drive.MOVEAWAY_DISTANCE, moved[0]["distance"])
        apart = self.check(run, "partner line (apart)")
        self.assertIn("Corvus, 7.", apart["detail"])
        self.assertIn("arrow 'Host Corvus'", apart["detail"])

    def test_a_line_that_never_says_beside_you_turns_the_teleport_into_a_warning(self):
        _, run, _ = self.run_steps(["teleport"], partner_ui="stale")
        self.assertEqual(campaign.FAIL, self.check(run, "partner line (together)")["status"])
        self.assertEqual(drive.WARN, self.status(run, "teleport"))

    def test_a_build_without_the_partner_line_adds_no_row(self):
        _, run, _ = self.run_steps(["teleport"])
        self.assertFalse([c for c in run.checks if c["check"].startswith("partner line")])
        self.assertEqual(drive.PASS, self.status(run, "teleport"))


if __name__ == "__main__":
    unittest.main()
