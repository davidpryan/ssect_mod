"""Two fake games behind real loopback sockets, speaking the mod's bridge protocol, for the drive tests.

The world runs on a fake clock that the runner's sleep() advances, so a whole run (load, lobby, session,
teleport, battle, join, fly, after) takes well under a second. The fakes answer the same verbs with the
same shapes as coop.debug.CoopTestDrive / CoopTestHarness / CoopAgentCommands, and refuse the same way
(a wrong token, a non-combat verb during a battle).
"""

import base64
import json
import socket
import socketserver
import threading

TOKEN = {"host": "host-secret", "guest": "guest-secret"}
COMBAT_VERBS = {"hello", "combat", "combatscript", "harness", "connect", "notice", "screenshot", "screenshotget",
                "burst", "burstget"}
# The verbs the drive runner added after the first Mac build; a build from before them refuses them the
# way the game does.
NEW_VERBS = {"notice", "moveaway", "screenshot", "screenshotget", "burst", "burstget"}
# The game's burst pages (coop.debug.CoopTestBurst).
BURST_ROWS_PER_FETCH = 1000
BURST_EVENTS_PER_FETCH = 2000
BURST_SHOTS_PER_FETCH = 8


class World:
    """Both games' state on one fake clock."""

    def __init__(self, host_idle=False, never_hand_over=False, deploy_after=3.0, old_stage=False,
                 start_together=False, guest_moves_after=None, wallet_lag=0.0, no_view=False,
                 stream_only=False, old_build=False, shots_fail=False, no_bursts=False, burst_never_ends=False,
                 jerk_frame=40, real_clock_bursts=False):
        self.lock = threading.RLock()
        self.t = 0.0
        self.host_idle = host_idle            # the host stops answering once the guest connects (the old bug)
        self.never_hand_over = never_hand_over
        self.deploy_after = deploy_after
        # The first Mac build: `connect` said session_live at the handshake, with the lobby still open.
        self.old_stage = old_stage
        # A new game puts both fleets on the same spot; the "person" moves the guest away after a while.
        self.guest_moves_after = guest_moves_after
        # Seconds after the lobby releases before the guest's wallet takes the host's pot.
        self.wallet_lag = wallet_lag
        # A build without the battle view and the stream (main before those PRs merge).
        self.no_view = no_view
        # A build with the battle stream ("Watch and fly") but not the battle view.
        self.stream_only = stream_only
        # A build from before notice / moveaway / screenshot: they are refused as not allowed.
        self.old_build = old_build
        # Every screenshot comes back failed (a driver with no framebuffer blit).
        self.shots_fail = shots_fail
        # A build with screenshots but without the burst verbs (PR #25's).
        self.no_bursts = no_bursts
        # A window that stops drawing mid-burst: the burst never ends by itself.
        self.burst_never_ends = burst_never_ends
        # The frame of each burst where the moving fleet jumps 6 units off its path (None: smooth).
        self.jerk_frame = jerk_frame
        # The CLI runs on the real clock while this world's clock stands still: bursts end at once.
        self.real_clock_bursts = real_clock_bursts
        self.bursts = {}                      # game -> the latest burst
        self.burst_log = []                   # (game, label, seconds, fps, where)
        self.follow = {"host": False, "guest": False}
        self.pauses = []
        self.notices = []                     # (game, text, yourTurn)
        self.battle_args = None
        self.shots = {}                       # id -> {"game", "label", "gets"}
        self.next_shot = 1
        self.session_at = None
        self.guest_ready = False
        self.session = False
        self.guest_pos = {"locationId": "system:askonia", "x": 9000.0, "y": 0.0}
        self.host_pos = {"locationId": "system:corvus", "x": 100.0, "y": 100.0}
        if start_together:
            self.guest_pos = dict(self.host_pos)
        self.asked_to_move_at = None
        self.dialog = None                    # host encounter: None, "encounter", "after"
        self.combat_at = None
        self.engaged_at = None
        self.fight = 90.0
        self.join_page = None                 # None, "pick", "asking", "flying"
        self.asked_at = None
        self.view = ""
        self.cleanups = 0
        self.calls = []

    def advance(self, seconds):
        with self.lock:
            self.t += seconds
            if (self.guest_moves_after is not None and self.session
                    and self.guest_pos["locationId"] == self.host_pos["locationId"]
                    and abs(self.guest_pos["x"] - self.host_pos["x"]) < 1500):
                self.asked_to_move_at = self.asked_to_move_at if self.asked_to_move_at is not None else self.t
                if self.t - self.asked_to_move_at >= self.guest_moves_after:
                    self.guest_pos = {"locationId": self.host_pos["locationId"], "x": self.host_pos["x"] + 6000,
                                      "y": self.host_pos["y"]}

    # ---- derived state -----------------------------------------------------------------------------
    def loaded(self, name):
        return self.t >= (1.0 if name == "host" else 2.0)

    def guest_tcp(self):
        return self.loaded("host") and self.loaded("guest")

    def in_combat(self):
        if self.combat_at is None or self.t < self.combat_at:
            return False
        if self.combat_elapsed() >= self.fight + 10:
            self._end_battle()
            return False
        return True

    def combat_elapsed(self):
        return 0.0 if self.combat_at is None else self.t - self.combat_at

    def deployed(self):
        return self.combat_at is not None and self.combat_elapsed() >= self.deploy_after

    def _end_battle(self):
        self.combat_at = None
        self.dialog = "after"
        self.join_page = None
        self.view = ""

    def flying(self):
        if self.join_page == "asking" and not self.never_hand_over and self.t - self.asked_at >= 1.0:
            self.join_page = "flying"
        return self.join_page == "flying"

    # ---- one request -------------------------------------------------------------------------------
    def handle(self, name, request):
        with self.lock:
            self.calls.append((name, request.get("cmd"), request.get("args")))
            if request.get("token") != TOKEN[name]:
                return {"ok": False, "error": "SecurityException: bad or missing token"}
            cmd = request.get("cmd")
            args = request.get("args") or {}
            if not self.loaded(name):
                return None   # title screen: the bridge does not exist yet
            if name == "host" and self.host_idle and self.guest_tcp() and not self.session:
                return "hang"
            if (self.old_build and cmd in NEW_VERBS) or (self.no_bursts and cmd in ("burst", "burstget")):
                return {"ok": False, "error": f"SecurityException: verb '{cmd}' is not allowed here "
                                              "(coop.debug.bridge.verbs=test)"}
            combat = name == "host" and self.in_combat()
            if combat and cmd not in COMBAT_VERBS:
                return {"ok": False, "error": "SecurityException: busy: a battle is on screen"}
            fn = getattr(self, f"v_{cmd}", None)
            if fn is None:
                return {"ok": False, "error": f"IllegalArgumentException: unknown command: {cmd}"}
            try:
                return {"ok": True, "data": fn(name, args)}
            except ValueError as ex:
                return {"ok": False, "error": f"IllegalStateException: {ex}"}

    # ---- verbs -------------------------------------------------------------------------------------
    def v_hello(self, name, args):
        return {"campaignLoaded": True, "role": name.upper(), "player": name.title(), "sessionActive": self.session,
                "handshakeDone": self.guest_tcp(),
                "keepsRunningInBackground": True, "state": "COMBAT" if self.in_combat() and name == "host" else "CAMPAIGN",
                "driveVersion": 1}

    def v_connect(self, name, args):
        if self.session or (self.old_stage and self.guest_tcp()):
            stage = "session_live"
        elif name == "host":
            stage = "lobby" if self.guest_tcp() else "host_waiting"
        else:
            stage = "lobby" if self.guest_tcp() else "guest_connecting"
        actions = []
        if not self.session:
            if name == "guest":
                actions = ["notready"] if self.guest_ready else ["ready"]
            elif self.guest_tcp():
                actions = ["start"] if self.guest_ready else ["startanyway"]
        link = {"tcpConnected": self.guest_tcp(), "listening": name == "host",
                "connectHost": "127.0.0.1", "connectPort": 7777}
        return {"stage": stage, "lobbyActions": actions, "lobbyOpen": not self.session, "link": link,
                "hint": "fake", "role": name.upper(), "handshakeDone": self.guest_tcp(),
                "sessionActive": self.session or (self.old_stage and self.guest_tcp())}

    def v_lobby(self, name, args):
        press = args.get("press")
        if press == "ready" and name == "guest" and not self.session:
            self.guest_ready = True
            return {"open": True, "pressed": True}
        if press == "start" and name == "host" and self.guest_ready:
            self.session = True
            self.session_at = self.t
            return {"open": True, "pressed": True}
        return {"open": not self.session, "pressed": False}

    def v_status(self, name, args):
        pos = self.host_pos if name == "host" else self.guest_pos
        # As CoopAgentCommands.status: sessionActive turns true at the handshake, sessionPlaying at the release.
        handshake = self.guest_tcp()
        return {"role": name.upper(), "sessionActive": handshake, "sessionPlaying": self.session,
                "sessionId": "S1" if handshake else "",
                "paused": False, "clock": {"date": "c206.03.01"}, "playerFleet": dict(pos)}

    def v_archon(self, name, args):
        settled = self.session and (self.session_at is None or self.t - self.session_at >= self.wallet_lag)
        credits = 64000 if name == "host" or settled else 32000
        return {"inForce": {"coop.archonMode": True, "coop.sharedTreasury": True}, "credits": credits,
                "jointMode": "CO_ADMIRALS",
                "abilities": {"coop_teleport": {"present": True, "usable": True}}}

    def v_ability(self, name, args):
        if args.get("abilityId") == "coop_teleport" and name == "guest" and self.session:
            self.guest_pos = {"locationId": self.host_pos["locationId"], "x": self.host_pos["x"] + 300,
                              "y": self.host_pos["y"]}
        if args.get("abilityId") == "coop_follow":
            if "on" in args:
                self.follow[name] = bool(args.get("on"))
            return {"abilityId": "coop_follow", "active": self.follow[name]}
        return {"abilityId": args.get("abilityId"), "active": False}

    def v_pause(self, name, args):
        self.pauses.append((name, args.get("on")))
        return {"role": name.upper(), "requested": bool(args.get("on")), "changed": True, "effectivePaused": False}

    def v_moveaway(self, name, args):
        if not self.session:
            raise ValueError("moveaway needs a session past the lobby")
        pos = self.guest_pos if name == "guest" else self.host_pos
        distance = float(args.get("distance", 3000))
        fx, fy = float(args.get("fromX", pos["x"])), float(args.get("fromY", pos["y"]))
        dx, dy = pos["x"] - fx, pos["y"] - fy
        length = (dx * dx + dy * dy) ** 0.5
        ux, uy = (dx / length, dy / length) if length > 1 else (1.0, 0.0)
        pos.update({"x": pos["x"] + ux * distance, "y": pos["y"] + uy * distance})
        return {"locationId": pos["locationId"], "x": round(pos["x"]), "y": round(pos["y"]), "distance": distance,
                "travel": bool(args.get("travel"))}

    def v_notice(self, name, args):
        text = " ".join(str(args.get("text", "")).split())[:160]
        self.notices.append((name, text, bool(args.get("yourTurn"))))
        return {"shown": text, "yourTurn": bool(args.get("yourTurn")) and bool(text), "messaged": False}

    def v_screenshot(self, name, args):
        shot_id = self.next_shot
        self.next_shot += 1
        self.shots[shot_id] = {"game": name, "label": str(args.get("label", "")), "gets": 0,
                               "combat": name == "host" and self.in_combat()}
        return {"id": shot_id, "label": args.get("label", ""), "state": "COMBAT" if self.shots[shot_id]["combat"]
                else "CAMPAIGN", "width": args.get("width", 1280), "battleLayer": self.shots[shot_id]["combat"]}

    def v_screenshotget(self, name, args):
        shot = self.shots.get(args.get("id"))
        if shot is None or shot["game"] != name:
            return {"id": args.get("id"), "state": "unknown", "error": "no such shot"}
        shot["gets"] += 1
        where = "battle" if shot["combat"] else "campaign"
        if shot["gets"] == 1:
            return {"id": args.get("id"), "state": "pending", "label": shot["label"], "where": ""}
        if self.shots_fail:
            return {"id": args.get("id"), "state": "failed", "label": shot["label"], "where": where,
                    "error": "this graphics driver has no framebuffer blit"}
        jpeg = b"\xff\xd8\xff\xe0" + f"fake {name} {shot['label']}".encode() + b"\xff\xd9"
        return {"id": args.get("id"), "state": "ready", "label": shot["label"], "where": where, "width": 1280,
                "height": 800, "sourceWidth": 2560, "sourceHeight": 1600, "takenAt": 0,
                "jpegBase64": base64.b64encode(jpeg).decode("ascii")}

    def v_burst(self, name, args):
        if args.get("stop"):
            b = self.bursts.get(name)
            if b:
                b["end"] = min(b["end"], self.t)
                b["stopped"] = True
            return self._burst_status(name)
        seconds = float(args.get("seconds", 4))
        fps = float(args.get("fps", 15))
        if not 0 < seconds <= 15:
            raise ValueError("seconds must be over 0 and at most 15")
        where = "battle" if name == "host" and self.in_combat() else "campaign"
        rows, events, shots = self._burst_frames(name, seconds, fps, where)
        previous = self.bursts.get(name, {}).get("no", 0)
        self.bursts[name] = {"no": previous + 1, "label": str(args.get("label", "")), "start": self.t,
                             "end": self.t + seconds, "rows": rows, "events": events, "shots": shots, "where": where,
                             "stopped": False}
        self.burst_log.append((name, str(args.get("label", "")), seconds, fps, where))
        return self._burst_status(name)

    def _burst_status(self, name):
        b = self.bursts.get(name)
        if b is None:
            return {"burst": 0, "label": "", "state": "idle", "rows": 0, "shots": 0, "events": 0, "where": "",
                    "width": 640}
        recording = (self.t < b["end"] and not self.real_clock_bursts) or (self.burst_never_ends and not b["stopped"])
        share = 1.0 if not recording else 0.0
        return {"burst": b["no"], "label": b["label"], "state": "recording" if recording else "done",
                "rows": int(len(b["rows"]) * share), "shots": int(len(b["shots"]) * share),
                "events": int(len(b["events"]) * share), "where": b["where"], "width": 640}

    def v_burstget(self, name, args):
        out = self._burst_status(name)
        b = self.bursts.get(name)
        rows = b["rows"][:out["rows"]] if b else []
        events = b["events"][:out["events"]] if b else []
        shots = b["shots"][:out["shots"]] if b else []
        r, e, s = int(args.get("rowFrom", 0)), int(args.get("eventFrom", 0)), int(args.get("shotFrom", 0))
        n = max(0, min(BURST_SHOTS_PER_FETCH, int(args.get("maxShots", BURST_SHOTS_PER_FETCH))))
        out.update({"rowFrom": r, "rowList": rows[r:r + BURST_ROWS_PER_FETCH],
                    "eventFrom": e, "eventList": events[e:e + BURST_EVENTS_PER_FETCH],
                    "shotFrom": s, "shotList": shots[s:s + n]})
        return out

    def _burst_frames(self, name, seconds, fps, where):
        """60 frames a second of a partner fleet (or flown ship) moving at 200 units a second, with one
        frame jumped off its path, snapshots every three frames and a picture every 60/fps frames."""
        rows, events, shots = [], [], []
        every = max(1, round(60 / fps)) if fps > 0 else 0
        view = name == "guest" and self.view == "view" and self.in_combat()
        for i in range(int(seconds * 60)):
            t = i * 1000.0 / 60.0
            jump = 6.0 if self.jerk_frame is not None and i == self.jerk_frame else 0.0
            x = 1000.0 + 0.2 * t + jump
            v = {"paused": 0, "focus": 1 if name == "guest" else 0, "cam.x": 0.0, "cam.y": 0.0, "cam.zoom": 1.0,
                 "follow.on": 1 if self.follow["host"] and name == "host" else 0}
            if where == "battle":
                v.update({"own.x": 500.0, "own.y": 0.0, "combatSeconds": t / 1000.0, "amount": 1 / 60})
                if self.flying():
                    v.update({"p2.x": x, "p2.y": 0.0, "p2.facing": 0.0})
            else:
                v.update({"own.x": 0.0, "own.y": 0.0, "mirror.x": x, "mirror.y": 0.0,
                          "tl.gameDt": 1 / 60, "tl.cursor": 100.0 + t / 1000.0, "tl.latest": 100.15 + t / 1000.0,
                          "tl.delay": 0.2, "tl.deadZone": 0.05, "mirror.samples": 8, "mirror.newest": 100.15 + t / 1000.0,
                          "mirror.coasting": 0})
            if view:
                v.update({"view.pilotX": x, "view.pilotY": 0.0, "view.camX": 0.0, "view.camY": 0.0, "view.zoom": 1.0,
                          "view.nowMillis": 5000 + t, "view.shownAt": 4800 + t, "view.alpha": 0.5, "view.coasted": 0,
                          "view.delayMs": 200})
            shot = bool(every) and i % every == 0
            rows.append({"frame": i, "tMs": round(t, 3), "dtMs": 0.0 if i == 0 else round(1000 / 60, 3),
                         "where": where, "v": v, **({"shot": True} if shot else {})})
            if i % 3 == 0:
                events.append({"kind": "snapshot.in", "frame": i, "tMs": round(t, 3),
                               "v": {"sentGameTimeMillis": 100000 + t, "x": x, "y": 0.0, "added": 1}})
            if shot:
                jpeg = b"\xff\xd8\xff\xe0" + f"burst {name} {i}".encode() + b"\xff\xd9"
                shots.append({"n": len(shots) + 1, "frame": i, "tMs": round(t, 3), "width": 640, "height": 400,
                              "jpegBase64": base64.b64encode(jpeg).decode("ascii")})
        return rows, events, shots

    def v_cleanup(self, name, args):
        self.cleanups += 1
        return {"removed": 0}

    def v_battle(self, name, args):
        if name != "host":
            raise ValueError("battle is host-side")
        if not self.session or self.dialog is not None:
            raise ValueError("close the open dialog first")
        self.fight = float(args.get("killEnemiesAfter", 6))
        self.battle_args = dict(args)
        self.dialog = "encounter"
        return {"fleetId": "fleet-1", "dialogShown": True}

    def v_dialog(self, name, args):
        if not self.session:
            # The co-op lobby is an interaction dialog with no fleet-encounter options.
            if args.get("select"):
                raise ValueError("no option " + str(args.get("select")))
            return {"open": True, "options": []}
        if name == "host" and self.dialog == "stuck":
            if args.get("select"):
                raise ValueError("no option " + str(args.get("select")))
            return {"open": True, "options": []}
        if name != "host" or self.dialog is None:
            if args.get("select"):
                raise ValueError("no interaction dialog open")
            return {"open": False}
        present = ["OPEN_COMM", "ENGAGE", "LEAVE"] if self.dialog == "encounter" else ["CONTINUE_LOOT", "LEAVE"]
        select = args.get("select")
        if select:
            if select not in present:
                raise ValueError(f"no option {select}")
            if select == "ENGAGE":
                self.dialog = None
                self.combat_at = self.t + 1.0
            elif select == "LEAVE":
                self.dialog = None
            return {"open": True, "selected": select}
        return {"open": True, "options": present}

    def v_combat(self, name, args):
        if name != "host" or not self.in_combat():
            return {"inCombat": False, "lastRun": "ended" if self.dialog == "after" else ""}
        flying = self.flying()
        return {"inCombat": True, "elapsed": round(self.combat_elapsed()), "player": 2 if self.deployed() else 0,
                "allies": 1, "enemies": 2, "deploymentDialog": not self.deployed(),
                "player2ShipId": "ship-7" if flying else ""}

    def v_combatscript(self, name, args):
        return {"armed": self.in_combat(), "lastRun": "enemiesKilled=2 ended=true"}

    def v_press(self, name, args):
        if name != "guest":
            return {"open": False, "dialog": "", "options": []}
        if self.join_page is None and self.in_combat() and self.deployed():
            self.join_page = "pick"
        flying = self.flying()
        if self.join_page is None:
            out = {"open": False, "dialog": "", "options": []}
        elif self.join_page in ("pick",):
            out = {"open": True, "dialog": "Join battle (pick)",
                   "options": ["(disabled) Deploy and fly ISS Broken (Hound), from reserve, 5 deployment points",
                               "Fly ISS Spear (Lasher), hull 100%",
                               "Fly ISS Hammer (Eagle), hull 87%, your ship",
                               "Watch and fly", "Not this battle"]}
        elif self.join_page == "asking":
            out = {"open": True, "dialog": "Join battle (asking)", "options": ["Back to the list"]}
        else:
            title = "Join battle (flying)" + (" (battle view open)" if self.view == "view" else
                                              " (stream)" if self.view == "stream" else "")
            views = ([] if self.no_view else ["Watch and fly"] if self.stream_only
                     else ["Fly it from here (battle view)", "Watch and fly"])
            out = {"open": True, "dialog": title,
                   "options": views + ["Pick another ship", "Stop flying (the AI takes the ship back)", "Close"]}
        text = args.get("text")
        if not text:
            return out
        pressed = False
        if self.join_page == "pick" and text == "Fly ISS Hammer (Eagle)":
            self.join_page = "asking"
            self.asked_at = self.t
            pressed = True
        elif flying and self.no_view:
            pass
        elif flying and self.stream_only and text != "Watch and fly":
            pass
        elif flying and text == "Fly it from here (battle view)":
            self.view = "view"
            pressed = True
        elif flying and text == "Watch and fly":
            self.view = "stream"
            pressed = True
        out["pressed"] = pressed
        return out


class _Handler(socketserver.StreamRequestHandler):
    def handle(self):
        line = self.rfile.readline()
        if not line:
            return
        try:
            request = json.loads(line.decode("utf-8"))
        except ValueError:
            return
        answer = self.server.world.handle(self.server.game, request)
        if answer is None:
            # Title screen: nothing listens. Closing without a word is the closest a live socket gets.
            return
        if answer == "hang":
            # An idle window: the connection sits unanswered until the client gives up.
            try:
                self.request.settimeout(2.0)
                self.request.recv(1)
            except OSError:
                pass
            return
        self.wfile.write((json.dumps(answer) + "\n").encode("utf-8"))


class _Server(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


class FakeGames:
    """Starts the two fake bridges on free loopback ports."""

    def __init__(self, world):
        self.world = world
        self.servers = {}
        for game in ("host", "guest"):
            server = _Server(("127.0.0.1", 0), _Handler)
            server.world = world
            server.game = game
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            self.servers[game] = server

    def port(self, game):
        return self.servers[game].server_address[1]

    def close(self):
        for server in self.servers.values():
            server.shutdown()
            server.server_close()


def free_port():
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]
