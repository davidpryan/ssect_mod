import contextlib
import io
import json
import os
import tempfile
import unittest
import zipfile

from coopbot import bridge, cli, drive
from tests import fakes
from tests.fakebridge import TOKEN, FakeGames, World, free_port


class _NoInput:
    def isatty(self):
        return False


def _run(world, games, out_dir, **kw):
    steps = kw.pop("steps", None)
    host = bridge.Bridge("host", games.port("host"), token=kw.pop("host_token", TOKEN["host"]), verbs="test",
                         timeout=0.4)
    guest = bridge.Bridge("guest", games.port("guest"), token=TOKEN["guest"], verbs="test", timeout=0.4)
    out = io.StringIO()
    run = drive.Run(host, guest, out_dir, console=drive.Console(out=out, stdin=_NoInput()),
                    clock=lambda: world.t, sleep=world.advance,
                    collect=lambda: ("/tmp/logs", {"host": 0, "guest": 0}), **kw)
    code = run.run(steps)
    return code, run, out.getvalue()


def _statuses(run):
    return {s["step"]: s["status"] for s in run.steps}


class DriveTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.out = os.path.join(self.tmp.name, "report")

    def tearDown(self):
        self.tmp.cleanup()

    def start(self, **world_kw):
        world = World(**world_kw)
        games = FakeGames(world)
        self.addCleanup(games.close)
        return world, games

    def test_a_healthy_session_passes_every_step(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        statuses = _statuses(run)
        self.assertEqual(0, code, text)
        for step in drive.STEP_ORDER:
            self.assertEqual(drive.PASS, statuses.get(step), f"{step}: {text}")
        self.assertIn("pressed ready in the guest lobby", text)
        self.assertIn("pressed start in the host lobby", text)
        self.assertIn("pressed ENGAGE on the host's encounter", text)
        self.assertIn("YOUR TURN in the HOST window: deploy your ships", text)
        self.assertIn("YOUR TURN in the GUEST window: fly the ship", text)
        self.assertEqual("view", world.view or "view")
        self.assertIsNone(world.dialog, "the runner left the host's post-battle dialog open")
        self.assertGreaterEqual(world.cleanups, 2)
        self.assertTrue(world.battle_args.get("unpause"), "the runner asks the battle to start by itself")
        with open(os.path.join(self.out, "report.json"), encoding="utf-8") as handle:
            saved = json.load(handle)
        self.assertEqual([s["step"] for s in saved["steps"]], drive.STEP_ORDER)
        self.assertTrue(os.path.isfile(os.path.join(self.out, "report.md")))

    def test_each_game_shows_the_step_and_says_your_turn_in_the_window_that_needs_the_person(self):
        world, games = self.start()
        _run(world, games, self.out, fight_seconds=20)
        for game in ("host", "guest"):
            lines = [t for g, t, _ in world.notices if g == game]
            self.assertIn("Coop test run, step 3 of 10: connecting the two games", lines)
            self.assertTrue(lines[-1].startswith("Coop test run finished: 10 pass, 0 fail"), lines[-1])
        turns = [(g, t) for g, t, turn in world.notices if turn]
        self.assertIn(("host", "YOUR TURN in this window: deploy your ships and press Done; the battle then starts "
                               "by itself"), turns)
        self.assertTrue(any(g == "guest" and t.startswith("YOUR TURN in this window: fly the ship") for g, t in turns))
        self.assertIn(("guest", "Waiting on the HOST window: deploy your ships and press Done; the battle then "
                                "starts by itself", False), world.notices)
        after_deploy = world.notices[world.notices.index(("host", "YOUR TURN in this window: deploy your ships and "
                                                                  "press Done; the battle then starts by itself", True)) + 2:]
        self.assertIn(("host", "Coop test run, step 6 of 10: a test battle on the host", False), after_deploy,
                      "once the person has done it, the window goes back to the step's line")

    def test_both_games_take_screenshots_at_each_step_and_through_the_battle(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        self.assertEqual(0, code, text)
        labels = [(s["window"], s["label"]) for s in run.shots]
        for label in ("campaign-loaded", "lobby", "session-live", "encounter", "deployment", "battle-start",
                      "join-prompt", "join-flying", "battle-view", "post-battle", "after"):
            self.assertIn(("host", label), labels)
            self.assertIn(("guest", label), labels)
        self.assertTrue(any(label.startswith("battle-0") for _, label in labels), "shots every few seconds in battle")
        files = sorted(os.listdir(os.path.join(self.out, "shots")))
        self.assertIn("index.html", files)
        first = next(s for s in run.shots if s["label"] == "deployment" and s["window"] == "host")
        self.assertEqual("battle", first["where"])
        with open(os.path.join(self.out, first["file"]), "rb") as handle:
            self.assertTrue(handle.read().startswith(b"\xff\xd8"), "a JPEG, as the game sent it")
        with open(os.path.join(self.out, "shots", "index.html"), encoding="utf-8") as handle:
            self.assertIn(os.path.basename(first["file"]), handle.read())
        with open(os.path.join(self.out, "report.md"), encoding="utf-8") as handle:
            self.assertIn("## Screenshots", handle.read())
        with open(os.path.join(self.out, "report.json"), encoding="utf-8") as handle:
            self.assertEqual(len(run.shots), len(json.load(handle)["shots"]))

    def test_the_report_folder_is_zipped_with_its_screenshots(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        self.assertEqual(self.out + ".zip", run.zip_path)
        self.assertIn(f"Zipped for sending: {self.out}.zip", text)
        with zipfile.ZipFile(run.zip_path) as archive:
            names = archive.namelist()
        self.assertIn("report/report.md", names)
        self.assertIn("report/shots/index.html", names)
        self.assertTrue(any(n.startswith("report/shots/") and n.endswith(".jpg") for n in names))

    def test_shots_and_the_zip_can_be_turned_off(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, fight_seconds=20, shots=False, zip_report=False)
        self.assertEqual(0, code, text)
        self.assertNotIn("screenshot", {cmd for _, cmd, _ in world.calls})
        self.assertFalse(os.path.exists(self.out + ".zip"))

    def test_a_driver_that_cannot_take_screenshots_costs_the_pictures_not_the_run(self):
        world, games = self.start(shots_fail=True)
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        self.assertEqual(0, code, text)
        self.assertTrue(run.shots and all(s["state"] == "failed" for s in run.shots))
        with open(os.path.join(self.out, "report.md"), encoding="utf-8") as handle:
            self.assertIn("not taken: failed, this graphics driver has no framebuffer blit", handle.read())

    def test_an_older_build_runs_without_notices_moves_or_screenshots(self):
        world, games = self.start(old_build=True)
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        self.assertEqual(0, code, text)
        self.assertEqual([], run.shots and [s for s in run.shots if s.get("file")])
        self.assertEqual(1, text.count("the host build takes no in-game screenshots"))
        self.assertEqual(1, text.count("the guest build takes no in-game screenshots"))
        self.assertEqual({"host", "guest"}, set(run._no_notice))
        first_connect = next(i for i, (_, cmd, _) in enumerate(world.calls) if cmd == "connect")
        later = [cmd for _, cmd, _ in world.calls[first_connect:] if cmd in ("notice", "screenshot", "moveaway")]
        self.assertEqual([], later, "after one refusal per game the runner stops asking")

    def test_an_open_lobby_is_not_a_live_session_even_when_the_game_says_so(self):
        # The first Mac run (2026-11-28): the build said session_live at the handshake while the lobby
        # still waited, the runner never pressed Ready or Start, and every later step hit the lobby.
        world, games = self.start(old_stage=True)
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        statuses = _statuses(run)
        self.assertEqual(0, code, text)
        self.assertIn("pressed ready in the guest lobby", text)
        self.assertIn("pressed start in the host lobby", text)
        self.assertEqual(drive.PASS, statuses["battle"], text)

    def test_the_shared_wallet_gets_time_to_settle_after_the_lobby(self):
        world, games = self.start(wallet_lag=8.0)
        code, run, text = _run(world, games, self.out, steps=["games", "connect", "session"])
        self.assertEqual(drive.PASS, _statuses(run)["session"], text)
        self.assertIn("wallets match (64000)", next(s for s in run.steps if s["step"] == "session")["detail"])

    def test_a_wallet_that_never_settles_fails_the_session(self):
        world, games = self.start(wallet_lag=10_000.0)
        code, run, text = _run(world, games, self.out, steps=["games", "connect", "session"])
        session = next(s for s in run.steps if s["step"] == "session")
        self.assertEqual(drive.FAIL, session["status"], text)
        self.assertIn("wallets differ: host 64000, guest 32000", session["detail"])

    def test_fleets_on_one_spot_are_moved_apart_by_the_guest_game_before_the_teleport(self):
        world, games = self.start(start_together=True)
        code, run, text = _run(world, games, self.out, steps=["games", "connect", "teleport"])
        self.assertIn("moved the guest fleet 3000 units away from the host", text)
        self.assertNotIn("YOUR TURN in the GUEST window", text)
        self.assertEqual(drive.PASS, _statuses(run)["teleport"], text)
        moved = next(a for g, cmd, a in world.calls if cmd == "moveaway")
        self.assertEqual((100.0, 100.0), (moved["fromX"], moved["fromY"]), "away from where the host's fleet is")
        labels = [s["label"] for s in run.shots if s["window"] == "guest"]
        self.assertLess(labels.index("teleport-before"), labels.index("teleport-after"))

    def test_an_older_build_asks_the_person_to_move_the_fleets_apart(self):
        world, games = self.start(start_together=True, guest_moves_after=5.0, old_build=True)
        code, run, text = _run(world, games, self.out, steps=["games", "connect", "teleport"])
        self.assertIn("YOUR TURN in the GUEST window: the fleets are on the same spot", text)
        self.assertEqual(drive.PASS, _statuses(run)["teleport"], text)

    def test_fleets_that_stay_on_one_spot_leave_the_teleport_untested(self):
        world, games = self.start(start_together=True, old_build=True)
        code, run, text = _run(world, games, self.out, steps=["games", "connect", "teleport"])
        teleport = next(s for s in run.steps if s["step"] == "teleport")
        self.assertEqual(drive.WARN, teleport["status"], text)
        self.assertIn("not tested", teleport["detail"])

    def test_without_a_battle_the_after_step_asks_for_no_post_battle_screen(self):
        world, games = self.start()
        world.t = 5
        world.guest_ready = True
        world.session = True
        world.dialog = "stuck"
        code, run, text = _run(world, games, self.out, steps=["battle", "after"])
        statuses = _statuses(run)
        self.assertEqual(drive.FAIL, statuses["battle"])
        self.assertIn("close the open dialog first", next(s for s in run.steps if s["step"] == "battle")["detail"])
        self.assertEqual(drive.WARN, statuses["after"], text)
        self.assertNotIn("finish the post-battle screens", text)
        self.assertLess(world.t, 30, "the after step waited on a dialog no battle opened")

    def test_a_build_without_the_battle_view_has_player_2_fly_on_the_host_screen(self):
        world, games = self.start(no_view=True)
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        self.assertEqual(0, code, text)
        self.assertIn("YOUR TURN in the HOST window: player 2 flies on the host's screen", text)
        self.assertEqual(drive.PASS, _statuses(run)["fly"], text)
        self.assertEqual("", world.view)

    def test_a_build_with_only_the_stream_flies_with_watch_and_fly(self):
        world, games = self.start(stream_only=True)
        code, run, text = _run(world, games, self.out, fight_seconds=20)
        self.assertEqual(0, code, text)
        self.assertIn("using 'Watch and fly'", text)
        self.assertIn("YOUR TURN in the GUEST window: fly the ship", text)
        self.assertEqual(drive.PASS, _statuses(run)["fly"], text)

    def test_the_runner_only_sends_test_list_verbs(self):
        world, games = self.start()
        _run(world, games, self.out, fight_seconds=10)
        sent = {cmd for _, cmd, _ in world.calls}
        # CoopBridgeAccess.TEST_VERBS
        allowed = {"hello", "connect", "status", "screen", "harness", "archon", "ships", "feed", "lobby", "dialog",
                   "press", "battle", "combatscript", "cleanup", "combat", "ability", "pause", "save", "mark",
                   "notice", "moveaway", "screenshot", "screenshotget"}
        self.assertTrue(sent <= allowed, sent - allowed)

    def test_a_host_that_stops_running_is_named_as_the_connect_failure(self):
        world, games = self.start(host_idle=True)
        code, run, text = _run(world, games, self.out, connect_wait=30)
        statuses = _statuses(run)
        self.assertEqual(1, code)
        self.assertEqual(drive.FAIL, statuses["connect"])
        connect = next(s for s in run.steps if s["step"] == "connect")
        self.assertIn("HOST game stopped answering", connect["detail"])
        self.assertNotIn("battle", statuses, "nothing after a failed connect runs")
        self.assertEqual(drive.PASS, statuses["logs"], "the logs are still collected")

    def test_a_wrong_token_never_counts_as_a_loaded_game(self):
        world, games = self.start()
        code, run, text = _run(world, games, self.out, host_token="guessed", load_wait=20)
        statuses = _statuses(run)
        self.assertEqual(drive.FAIL, statuses["games"])
        self.assertIn("token", next(s for s in run.steps if s["step"] == "games")["detail"])

    def test_a_ship_the_host_never_hands_over_fails_the_join(self):
        world, games = self.start(never_hand_over=True)
        code, run, text = _run(world, games, self.out, fight_seconds=60)
        self.assertEqual(drive.FAIL, _statuses(run)["join"], text)

    def test_a_subset_of_steps_runs_only_those(self):
        world, games = self.start()
        world.t = 5
        world.guest_ready = True
        world.session = True
        code, run, text = _run(world, games, self.out, steps=drive.parse_steps("session,teleport"))
        self.assertEqual(["session", "teleport", "logs"], [s["step"] for s in run.steps])
        self.assertEqual(0, code, text)

    def test_teleport_can_be_turned_off(self):
        world, games = self.start()
        world.t = 5
        world.session = True
        code, run, text = _run(world, games, self.out, steps=["teleport"], teleport=False)
        self.assertEqual(drive.SKIP, _statuses(run)["teleport"])

    def test_preflight_fails_on_a_missing_token_or_a_shared_port(self):
        world, games = self.start()
        out = io.StringIO()
        host = bridge.Bridge("host", 7801, token=None, verbs="test")
        guest = bridge.Bridge("guest", 7802, token="x", verbs="test")
        run = drive.Run(host, guest, None, console=drive.Console(out=out, stdin=_NoInput()))
        self.assertEqual(drive.FAIL, run.step_preflight())
        run = drive.Run(bridge.Bridge("host", 7801, token="a", verbs="test"),
                        bridge.Bridge("guest", 7801, token="b", verbs="test"), None,
                        console=drive.Console(out=out, stdin=_NoInput()))
        self.assertEqual(drive.FAIL, run.step_preflight())

    def test_parse_steps(self):
        self.assertEqual(drive.STEP_ORDER, drive.parse_steps(None))
        self.assertEqual(["connect", "session", "teleport"], drive.parse_steps("connect-teleport"))
        self.assertEqual(["battle", "logs"], drive.parse_steps("battle, logs"))
        with self.assertRaises(ValueError):
            drive.parse_steps("dance")


class ShipPickTest(unittest.TestCase):
    def test_the_guest_prefers_its_own_ship_on_the_field_and_presses_it_without_the_hull_figure(self):
        ships = ["Deploy and fly ISS Anvil (Falcon), from reserve, 12 deployment points, your ship",
                 "Fly ISS Spear (Lasher), hull 100%", "Fly ISS Hammer (Eagle), hull 87%, your ship"]
        pick = drive.choose_ship(ships)
        self.assertEqual(ships[2], pick)
        self.assertEqual("Fly ISS Hammer (Eagle)", drive.press_text(pick, ships))

    def test_two_ships_with_one_name_are_pressed_by_the_whole_label(self):
        ships = ["Fly ISS Twin (Wolf), hull 100%", "Fly ISS Twin (Wolf), hull 40%"]
        self.assertEqual(ships[1], drive.press_text(ships[1], ships))

    def test_without_an_own_ship_the_first_offered_is_taken(self):
        ships = ["Fly ISS Spear (Lasher), hull 100%", "Deploy and fly ISS X (Y), from reserve, 3 deployment points"]
        self.assertEqual(ships[0], drive.choose_ship(ships))


class BridgeClientTest(unittest.TestCase):
    def test_nothing_listening_is_bridge_down(self):
        b = bridge.Bridge("host", free_port(), token="t", timeout=0.3)
        with self.assertRaises(bridge.BridgeDown):
            b.call("hello")
        data, why = b.poll("hello")
        self.assertIsNone(data)
        self.assertIn("not answering", why)

    def test_a_refusal_is_bridge_refused_with_the_games_reason(self):
        world = World()
        world.t = 5
        games = FakeGames(world)
        self.addCleanup(games.close)
        b = bridge.Bridge("host", games.port("host"), token="wrong", timeout=0.5)
        with self.assertRaises(bridge.BridgeRefused) as caught:
            b.call("hello")
        self.assertIn("token", str(caught.exception))

    def test_the_request_carries_the_token_and_an_id(self):
        b = bridge.Bridge("host", 7801, token="abc")
        first = json.loads(b.request_line("status"))
        second = json.loads(b.request_line("lobby", {"press": "ready"}))
        self.assertEqual("abc", first["token"])
        self.assertEqual(1, first["id"])
        self.assertEqual(2, second["id"])
        self.assertEqual({"press": "ready"}, second["args"])


def _bridged_app(root, name, port, token, verbs="test", role="-Dcoop.hostPort=7777"):
    flags = f"{role} -Dcoop.debug.bridge={port} -Dcoop.debug.bridge.token={token} -Dcoop.debug.bridge.verbs={verbs}"
    script = fakes.MAC_SCRIPT.replace("-Dcoop.hostPort=9999", flags)
    return fakes.mac_app(root, name, script=script)


class LaunchLineTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = self.tmp.name

    def tearDown(self):
        self.tmp.cleanup()

    def test_the_port_token_and_verbs_come_from_the_launch_line(self):
        app = _bridged_app(self.root, "Starsector.app", 7801, "f00d")
        port, token, verbs, source = bridge.settings_from_app(app)
        self.assertEqual((7801, "f00d", "test"), (port, token, verbs))
        self.assertTrue(source.endswith("starsector_mac.sh"))
        b = bridge.from_app("host", app)
        self.assertEqual(7801, b.port)

    def test_a_copy_without_the_bridge_says_how_to_turn_it_on(self):
        app = fakes.mac_app(self.root, "Starsector.app")
        with self.assertRaises(cli.BotError) as caught:
            bridge.from_app("guest", app)
        self.assertIn("coop-mac.sh bridge guest on", str(caught.exception))

    def test_the_bridge_command_prints_one_answer(self):
        world = World()
        world.t = 5
        games = FakeGames(world)
        self.addCleanup(games.close)
        host = _bridged_app(self.root, "Host.app", games.port("host"), TOKEN["host"])
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = cli.main(["bridge", "--host", host, "host", "connect"])
        self.assertEqual(0, code)
        self.assertEqual("HOST", json.loads(out.getvalue())["role"])
        with contextlib.redirect_stdout(io.StringIO()):
            code = cli.main(["bridge", "--host", host, "host", "lobby", "press=ready"])
        self.assertEqual(0, code)
        self.assertIn(("host", "lobby", {"press": "ready"}), world.calls)


if __name__ == "__main__":
    unittest.main()
