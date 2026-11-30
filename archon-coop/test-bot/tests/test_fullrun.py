"""coopbot full (coopbot/fullrun.py) end to end against the two fake games, one planted problem at a time."""

import contextlib
import io
import os
import shutil
import subprocess
import tempfile
import unittest

from coopbot import bridge, cli, drive, fullrun
from tests import fakes
from tests.fakebridge import TOKEN, FakeGames, World

COOP_MAC = os.path.join(os.path.dirname(__file__), "..", "..", "mac", "coop-mac.sh")

FULL = "test,campaign,full"


class _NoInput:
    def isatty(self):
        return False


class _Tty:
    def isatty(self):
        return True


class _Answers(drive.Console):
    """A Terminal whose person types the given answers, one per poll, then nothing."""

    def __init__(self, out, answers, when=None):
        super().__init__(out=out, stdin=_Tty())
        self.answers = list(answers)
        self.when = when or (lambda: True)

    def key(self):
        if self.answers and self.when():
            return self.answers.pop(0)
        return ""


def _run(world, games, out_dir, console=None, **kw):
    steps = kw.pop("steps", None)
    host_verbs = kw.pop("host_verbs", FULL)
    host = bridge.Bridge("host", games.port("host"), token=TOKEN["host"], verbs=host_verbs, timeout=0.4)
    guest = bridge.Bridge("guest", games.port("guest"), token=TOKEN["guest"], verbs=kw.pop("guest_verbs", FULL),
                          timeout=0.4)
    out = io.StringIO()
    if console is not None:
        console = console(out)
    kw.setdefault("test_campaign", "yes")
    kw.setdefault("fight_seconds", 20)
    run = fullrun.FullRun(host, guest, out_dir, console=console or drive.Console(out=out, stdin=_NoInput()),
                          clock=lambda: world.t, sleep=world.advance,
                          collect=lambda: ("/tmp/logs", {"host": 0, "guest": 0}), **kw)
    code = run.run(steps)
    return code, run, out.getvalue()


def _asked(world):
    """The runner has read the host's test-campaign state, so its question is up."""
    return any(cmd == "testcampaign" for _, cmd, _ in world.calls)


def _statuses(run):
    return {s["step"]: s["status"] for s in run.steps}


def _step(run, name):
    return next(s for s in run.steps if s["step"] == name)


class FullRunTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.out = os.path.join(self.tmp.name, "report")

    def tearDown(self):
        self.tmp.cleanup()

    def start(self, **world_kw):
        world_kw.setdefault("battle_xp", 400)
        world = World(**world_kw)
        games = FakeGames(world)
        self.addCleanup(games.close)
        return world, games

    # ---- the healthy run --------------------------------------------------------------------------

    def test_a_healthy_test_campaign_passes_every_step_with_nobody_deploying_or_flying(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out)
        statuses = _statuses(run)
        self.assertEqual(0, code, text)
        for step in fullrun.FULL_STEP_ORDER:
            self.assertEqual(drive.PASS, statuses.get(step), f"{step}: {text}")
        self.assertTrue(world.marked)
        self.assertTrue(world.battle_args.get("autoDeploy"), "the full run asks for the auto-deployed battle")
        self.assertNotIn("YOUR TURN in the HOST window: deploy", text)
        self.assertNotIn("YOUR TURN in the GUEST window: fly", text)
        self.assertIn("auto-deploy applied", _step(run, "battle")["detail"])
        self.assertIn("test-only AI", _step(run, "fly")["detail"])
        self.assertIn("both games gained 400 experience", _step(run, "battlexp")["detail"])
        self.assertIn(("host", "jangala", "supplies", fullrun.LARGE_TRADE), world.trades, "the larger trade")
        self.assertIn("75 supplies went", _step(run, "shared")["detail"] + " ".join(
            c["detail"] for c in run.checks if c["check"] == "supplies gift"), "the gift as large as the guest can give")
        self.assertEqual([(fullrun.RULE_KEY, "false"), (fullrun.RULE_KEY, "true")], world.option_log)
        self.assertTrue(world.rules[fullrun.RULE_KEY], "the rule is back where it started")
        seeded = [s for s in world.ships["host"] if s.get("variantId") in fullrun.SEED_SHIPS]
        self.assertEqual(2, len(seeded))
        self.assertIn(fullrun.REFIT_HULLMOD, seeded[-1]["hullmods"])
        self.assertIn("1000000 credits", world.seeded)
        with open(os.path.join(self.out, "report.md"), encoding="utf-8") as handle:
            self.assertTrue(handle.read().startswith("# Coop full test run, "))

    def test_each_game_shows_the_full_runs_step_line(self):
        world, games = self.start()
        _run(world, games, self.out)
        lines = [t for g, t, _ in world.notices if g == "guest"]
        self.assertIn("Coop full test run, step 5 of 21: marking this campaign as a test campaign", lines)
        self.assertIn("Coop full test run, step 14 of 21: a test battle on the host, both fleets deployed by themselves",
                      lines)
        self.assertTrue(lines[-1].startswith("Coop full test run finished: 21 pass, 0 fail"), lines[-1])

    def test_the_full_run_sends_only_test_campaign_and_full_list_verbs(self):
        world, games = self.start()
        _run(world, games, self.out)
        sent = {cmd for _, cmd, _ in world.calls}
        allowed = {"hello", "connect", "status", "screen", "harness", "archon", "ships", "feed", "lobby", "dialog",
                   "press", "battle", "combatscript", "cleanup", "combat", "ability", "pause", "save", "mark",
                   "notice", "moveaway", "screenshot", "screenshotget", "burst", "burstget", "missions", "convo"}
        allowed |= {"wallet", "xp", "storypoints", "gift", "rep", "intel", "cargo", "market", "dock", "trade",
                    "factionshare", "blueprint", "savedesign", "production", "missionseed"}
        allowed |= fullrun.FULL_VERBS
        self.assertTrue(sent <= allowed, sent - allowed)

    def test_the_drive_run_is_unchanged_no_full_verbs_and_no_auto_deploy(self):
        world, games = self.start()
        host = bridge.Bridge("host", games.port("host"), token=TOKEN["host"], verbs=FULL, timeout=0.4)
        guest = bridge.Bridge("guest", games.port("guest"), token=TOKEN["guest"], verbs=FULL, timeout=0.4)
        out = io.StringIO()
        run = drive.Run(host, guest, self.out, console=drive.Console(out=out, stdin=_NoInput()),
                        clock=lambda: world.t, sleep=world.advance, fight_seconds=20)
        run.run()
        sent = {cmd for _, cmd, _ in world.calls}
        self.assertFalse(sent & fullrun.FULL_VERBS, sent & fullrun.FULL_VERBS)
        self.assertNotIn("autoDeploy", world.battle_args)
        self.assertEqual(drive.STEP_ORDER, [s["step"] for s in run.steps])
        self.assertIn("YOUR TURN in the HOST window: deploy your ships", out.getvalue())

    # ---- the test-campaign mark and the seed gates -------------------------------------------------

    def test_without_a_terminal_to_ask_in_nothing_is_marked_or_seeded(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, test_campaign="ask")
        statuses = _statuses(run)
        self.assertFalse(world.marked)
        self.assertEqual(drive.SKIP, statuses["testcampaign"])
        self.assertIn("no Terminal to ask in", _step(run, "testcampaign")["detail"])
        self.assertIn("coop-mac.sh testsave", _step(run, "testcampaign")["detail"])
        self.assertEqual(drive.SKIP, statuses["seed"])
        self.assertEqual(drive.SKIP, statuses["refit"])
        self.assertNotIn("seed", {cmd for _, cmd, _ in world.calls})
        self.assertEqual(drive.PASS, statuses["rules"], "the rule-off check needs no seed")
        self.assertEqual(0, code, text)

    def test_a_yes_in_the_terminal_marks_the_campaign(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, test_campaign="ask",
                               console=lambda out: _Answers(out, ["y"], when=lambda: _asked(world)))
        self.assertTrue(world.marked, text)
        self.assertIn("QUESTION in the Terminal", text)
        self.assertIn("you said it is a test save or a copy", _step(run, "testcampaign")["detail"])
        self.assertEqual(drive.PASS, _statuses(run)["seed"])

    def test_a_no_in_the_terminal_leaves_the_campaign_alone(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, test_campaign="ask",
                               console=lambda out: _Answers(out, ["n"], when=lambda: _asked(world)),
                               steps=["preflight", "games", "connect", "session", "testcampaign", "seed"])
        self.assertFalse(world.marked)
        self.assertIn("you said no", _step(run, "testcampaign")["detail"])
        self.assertEqual(drive.SKIP, _statuses(run)["seed"])

    def test_no_answer_within_five_minutes_is_a_no(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, test_campaign="ask", console=lambda out: _Answers(out, []),
                               steps=["preflight", "games", "connect", "session", "testcampaign"])
        self.assertFalse(world.marked)
        self.assertIn("no answer in 5 minutes", _step(run, "testcampaign")["detail"])

    def test_a_campaign_marked_before_is_not_asked_about_again(self):
        world, games = self.start(marked=True)
        code, run, text = _run(world, games, self.out, test_campaign="no",
                               steps=["preflight", "games", "connect", "session", "testcampaign", "seed"])
        self.assertEqual(drive.PASS, _statuses(run)["testcampaign"])
        self.assertIn("already a test campaign", _step(run, "testcampaign")["detail"])
        self.assertEqual(drive.PASS, _statuses(run)["seed"])
        self.assertNotIn({"mark": True}, [a for _, cmd, a in world.calls if cmd == "testcampaign"])

    def test_a_partner_on_another_computer_refuses_the_mark_in_the_games_own_words(self):
        world, games = self.start(partner_here=False)
        code, run, text = _run(world, games, self.out,
                               steps=["preflight", "games", "connect", "session", "testcampaign", "seed", "refit"])
        self.assertFalse(world.marked)
        self.assertEqual(drive.SKIP, _statuses(run)["testcampaign"])
        self.assertIn("the partner's game is on another computer", _step(run, "testcampaign")["detail"])
        self.assertEqual(drive.SKIP, _statuses(run)["seed"])
        self.assertEqual(drive.SKIP, _statuses(run)["refit"])
        self.assertEqual("", world.seeded)

    def test_without_the_full_list_the_full_steps_are_skipped_with_the_fix(self):
        world, games = self.start(full_verbs=False)
        code, run, text = _run(world, games, self.out, host_verbs="test,campaign", guest_verbs="test,campaign")
        statuses = _statuses(run)
        self.assertEqual(drive.WARN, statuses["preflight"])
        self.assertIn("coop-mac.sh bridge both full", _step(run, "preflight")["detail"])
        for step in ("testcampaign", "seed", "rules", "refit"):
            self.assertEqual(drive.SKIP, statuses[step], step)
            self.assertIn("bridge both full", _step(run, step)["detail"], step)
        self.assertFalse({cmd for _, cmd, _ in world.calls} & fullrun.FULL_VERBS)
        self.assertEqual(drive.PASS, statuses["battle"], "the battle and the rest of the run still go")

    def test_a_game_started_before_the_launch_line_changed_is_named(self):
        world, games = self.start(full_verbs=False)
        code, run, text = _run(world, games, self.out,
                               steps=["preflight", "games", "connect", "session", "testcampaign"])
        self.assertEqual(drive.PASS, _statuses(run)["preflight"], "the launch line says full")
        self.assertIn("started before the launch line changed", _step(run, "testcampaign")["detail"])

    def test_a_seed_with_a_missing_ship_variant_seeds_the_rest_and_warns(self):
        world, games = self.start(no_variants={"wolf_Assault"})
        code, run, text = _run(world, games, self.out,
                               steps=["preflight", "games", "connect", "session", "testcampaign", "seed", "refit"])
        self.assertEqual(drive.WARN, _statuses(run)["seed"], text)
        self.assertIn("no ship was seeded", _step(run, "seed")["detail"])
        self.assertIn("500 supplies", world.seeded)
        self.assertEqual(drive.SKIP, _statuses(run)["refit"], "no seeded ship to refit")

    def test_separate_wallets_keep_the_seeded_credits_on_the_host(self):
        world, games = self.start(rules={"coop.sharedTreasury": False})
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session",
                                                             "testcampaign", "seed"])
        self.assertEqual(drive.PASS, _statuses(run)["seed"], text)
        row = next(c for c in run.checks if c["check"] == "guest wallet")
        self.assertIn("separate wallets", row["detail"])
        self.assertLess(world.wallet["guest"], fullrun.SEED_CREDITS, "the guest's wallet never took the seed")

    # ---- partner inventory and knowledge -----------------------------------------------------------

    def test_a_partner_inventory_view_that_never_updates_fails(self):
        world, games = self.start(inventory_stale=True)
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session",
                                                             "testcampaign", "seed", "inventory"])
        self.assertEqual(drive.FAIL, _statuses(run)["inventory"])
        self.assertIn("guest sees the host's hold: the guest's view shows 100 supplies", _step(run, "inventory")["detail"])

    def test_the_inventory_rule_off_or_a_build_without_it_is_skipped(self):
        for kw, words in (({"inventory": "off"}, "is off"), ({"inventory": False}, "report no partner inventory")):
            world, games = self.start(**kw)
            code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session",
                                                                 "inventory"])
            self.assertEqual(drive.SKIP, _statuses(run)["inventory"], kw)
            self.assertIn(words, _step(run, "inventory")["detail"])

    def test_knowledge_that_stays_apart_is_a_warning_not_a_failure(self):
        world, games = self.start(knowledge_drift=True)
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session",
                                                             "knowledge"])
        self.assertEqual(drive.WARN, _statuses(run)["knowledge"])
        self.assertIn("discovered host 30, guest 29", _step(run, "knowledge")["detail"])
        self.assertEqual(0, code)

    def test_a_build_without_shared_knowledge_is_skipped(self):
        world, games = self.start(knowledge=False)
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session",
                                                             "knowledge"])
        self.assertEqual(drive.SKIP, _statuses(run)["knowledge"])

    # ---- rules off and on -----------------------------------------------------------------------------

    def test_a_rule_change_the_guest_never_sees_fails_and_the_rule_is_put_back(self):
        world, games = self.start(option_not_shared=True)
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session", "rules"])
        self.assertEqual(drive.FAIL, _statuses(run)["rules"])
        self.assertIn("guest True", _step(run, "rules")["detail"])
        self.assertTrue(world.rules[fullrun.RULE_KEY], "put back to its starting value after the failure")
        self.assertEqual(drive.PASS, next(c for c in run.checks if c["check"].endswith("restored"))["status"])

    def test_a_rule_that_started_off_is_left_off(self):
        world, games = self.start(rules={fullrun.RULE_KEY: False})
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session", "rules"])
        self.assertEqual(drive.PASS, _statuses(run)["rules"], text)
        self.assertEqual([(fullrun.RULE_KEY, "false"), (fullrun.RULE_KEY, "true"), (fullrun.RULE_KEY, "false")],
                         world.option_log)
        self.assertFalse(world.rules[fullrun.RULE_KEY])

    def test_with_the_rule_off_the_other_games_story_points_stay_put(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session", "rules"])
        row = next(c for c in run.checks if c["check"] == "story points, rule off")
        self.assertEqual(drive.PASS, row["status"], row)
        self.assertIn("rule off", row["detail"])

    def test_stopping_in_the_middle_of_the_rules_step_still_puts_the_rule_back(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, test_campaign="no",
                               console=lambda out: _Answers(out, ["q"], when=lambda: world.option_log != []),
                               steps=["preflight", "games", "connect", "session", "rules"])
        self.assertIn("stopped", _statuses(run))
        self.assertTrue(world.rules[fullrun.RULE_KEY], text)
        self.assertEqual((fullrun.RULE_KEY, "true"), world.option_log[-1])

    # ---- refit, battle, flying, experience --------------------------------------------------------

    def test_a_refit_the_guests_copy_never_shows_fails(self):
        world, games = self.start(refit_not_shared=True)
        code, run, text = _run(world, games, self.out, steps=["preflight", "games", "connect", "session",
                                                             "testcampaign", "seed", "refit"])
        self.assertEqual(drive.FAIL, _statuses(run)["refit"])
        self.assertIn("still lacks reinforcedhull", _step(run, "refit")["detail"])

    def test_an_auto_deploy_that_fails_falls_back_to_the_person_deploying(self):
        world, games = self.start(auto_deploy="failed: NoSuchMethodException: setPreDeploy", deploy_after=20.0)
        code, run, text = _run(world, games, self.out)
        self.assertEqual(drive.PASS, _statuses(run)["battle"], text)
        self.assertIn("YOUR TURN in the HOST window: deploy your ships", text)
        self.assertIn("auto-deploy failed: NoSuchMethodException", _step(run, "battle")["detail"])
        self.assertIn("so the person deployed", _step(run, "battle")["detail"])

    def test_with_fly_person_the_guest_is_asked_to_fly(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, fly="person")
        self.assertIn("YOUR TURN in the GUEST window: fly the ship", text)
        self.assertNotIn("test-only AI", _step(run, "fly")["detail"])

    def test_battle_experience_the_guest_never_gets_fails(self):
        world, games = self.start(battle_xp_not_shared=True)
        code, run, text = _run(world, games, self.out)
        self.assertEqual(drive.FAIL, _statuses(run)["battlexp"])
        self.assertIn("the host gained 400 and the guest 0", _step(run, "battlexp")["detail"])
        self.assertEqual(1, code)

    def test_a_battle_that_gives_the_host_no_experience_warns(self):
        world, games = self.start(battle_xp=0)
        code, run, text = _run(world, games, self.out)
        self.assertEqual(drive.WARN, _statuses(run)["battlexp"])

    def test_with_shared_experience_off_the_gains_are_reported(self):
        world, games = self.start(rules={"coop.sharedXp": False})
        code, run, text = _run(world, games, self.out)
        self.assertEqual(drive.PASS, _statuses(run)["battlexp"])
        self.assertIn("shared experience is off: the host gained 400, the guest 0", _step(run, "battlexp")["detail"])

    # ---- steps and options --------------------------------------------------------------------------

    def test_parse_steps_takes_the_full_order(self):
        self.assertEqual(["seed", "shared", "inventory", "knowledge", "rules", "refit"],
                         drive.parse_steps("seed-refit", fullrun.FULL_STEP_ORDER))
        with self.assertRaises(ValueError):
            drive.parse_steps("seed")
        self.assertEqual(fullrun.FULL_STEP_ORDER, drive.parse_steps("", fullrun.FULL_STEP_ORDER))

    def test_bad_options_are_refused(self):
        world, games = self.start()
        b = bridge.Bridge("host", games.port("host"))
        for kw in ({"fly": "autopilot"}, {"test_campaign": "maybe"}, {"seed_credits": 9_000_000}):
            with self.assertRaises(ValueError):
                fullrun.FullRun(b, b, None, **kw)

    def test_the_cli_refuses_an_unknown_step_and_too_many_credits(self):
        for argv, words in ((["full", "--steps", "nonsense"], "unknown step"),
                            (["full", "--seed-credits", "6000000"], "--seed-credits must be 0 to 5000000")):
            err = io.StringIO()
            with contextlib.redirect_stderr(err):
                code = cli.main(argv)
            self.assertEqual(2, code)
            self.assertIn(words, err.getvalue())

    def test_the_cli_full_command_has_drives_options_and_its_own(self):
        args = cli.parser().parse_args(["full", "--no-bursts", "--fly", "person", "--test-campaign", "yes",
                                        "--seed-credits", "0", "--steps", "connect-seed"])
        self.assertEqual((True, "person", "yes", 0), (args.no_bursts, args.fly, args.test_campaign, args.seed_credits))
        self.assertIs(cli.cmd_full, args.fn)
        defaults = cli.parser().parse_args(["full"])
        self.assertEqual(("ai", "ask", fullrun.SEED_CREDITS), (defaults.fly, defaults.test_campaign,
                                                              defaults.seed_credits))


@unittest.skipUnless(shutil.which("bash"), "needs bash")
class TestSaveTest(unittest.TestCase):
    """coop-mac.sh testsave on a stand-in app: a labelled copy, the original untouched."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.app = fakes.mac_app(os.path.join(self.tmp.name, "host-root"), "Host.app")
        os.makedirs(os.path.join(self.app, "mods"))
        self.saves = os.path.join(self.app, "saves")
        for n, when in ((390, 1000), (391, 2000)):
            folder = os.path.join(self.saves, f"save_Bob_{n}")
            fakes.write(os.path.join(folder, "campaign.xml"), "<big/>")
            descriptor = fakes.write(os.path.join(folder, "descriptor.xml"),
                                     "<SaveGameData><characterName>Bob</characterName></SaveGameData>")
            os.utime(descriptor, (when, when))

    def tearDown(self):
        self.tmp.cleanup()

    def _testsave(self, *args):
        env = dict(os.environ, COOP_HOST_APP=self.app, COOP_GUEST_APP=os.path.join(self.tmp.name, "no-guest.app"))
        return subprocess.run(["bash", COOP_MAC, "testsave", *args], capture_output=True, text=True, env=env,
                              timeout=60)

    def read(self, folder):
        with open(os.path.join(self.saves, folder, "descriptor.xml"), encoding="utf-8") as handle:
            return handle.read()

    def test_the_newest_save_is_copied_and_labelled(self):
        done = self._testsave("host")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        copies = [d for d in os.listdir(self.saves) if "-testcopy" in d]
        self.assertEqual(1, len(copies), os.listdir(self.saves))
        self.assertTrue(copies[0].startswith("save_Bob-testcopy391_"), copies[0])
        self.assertIn("<characterName>Bob (test copy)</characterName>", self.read(copies[0]))
        self.assertTrue(os.path.isfile(os.path.join(self.saves, copies[0], "campaign.xml")))
        self.assertIn("<characterName>Bob</characterName>", self.read("save_Bob_391"), "the original is unchanged")
        self.assertIn("coop-mac.sh fulltest", done.stdout)

    def test_a_named_save_and_a_missing_one(self):
        done = self._testsave("host", "save_Bob_390")
        self.assertEqual(0, done.returncode, done.stdout + done.stderr)
        self.assertTrue(any(d.startswith("save_Bob-testcopy390_") for d in os.listdir(self.saves)))
        missing = self._testsave("host", "save_nobody_1")
        self.assertNotEqual(0, missing.returncode)
        self.assertIn("no save folder save_nobody_1", missing.stderr)

    def test_a_test_copy_is_not_copied_again(self):
        self._testsave("host", "save_Bob_391")
        (copy,) = [d for d in os.listdir(self.saves) if "-testcopy" in d]
        again = self._testsave("host", copy)
        self.assertEqual(0, again.returncode, again.stderr)
        self.assertIn("is a test copy already", again.stdout)
        self.assertEqual(1, len([d for d in os.listdir(self.saves) if "-testcopy" in d]))


if __name__ == "__main__":
    unittest.main()
