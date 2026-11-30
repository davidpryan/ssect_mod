"""Two fake games behind real loopback sockets, speaking the mod's bridge protocol, for the drive tests.

The world runs on a fake clock that the runner's sleep() advances, so a whole run (load, lobby, session,
teleport, battle, join, fly, after) takes well under a second. The fakes answer the same verbs with the
same shapes as coop.debug.CoopTestDrive / CoopTestHarness / CoopAgentCommands, and refuse the same way
(a wrong token, a non-combat verb during a battle).
"""

import base64
import copy
import json
import socket
import socketserver
import threading
import zlib

TOKEN = {"host": "host-secret", "guest": "guest-secret"}
COMBAT_VERBS = {"hello", "combat", "combatscript", "harness", "connect", "notice", "screenshot", "screenshotget",
                "burst", "burstget"}
# The verbs the drive runner added after the first Mac build; a build from before them refuses them the
# way the game does.
NEW_VERBS = {"notice", "moveaway", "screenshot", "screenshotget", "burst", "burstget"}
# coop.debug.CoopBridgeAccess.CAMPAIGN_VERBS: refused unless the launch line says verbs=test,campaign.
CAMPAIGN_VERBS = {"wallet", "xp", "storypoints", "gift", "rep", "intel", "cargo", "market", "dock", "trade",
                  "factionshare", "blueprint", "savedesign", "production", "missionseed"}
# coop.debug.CoopBridgeAccess.FULL_VERBS: refused unless the launch line's list includes full.
FULL_VERBS = {"testcampaign", "seed", "option", "refit"}
# Ship variants the fake games can build (coop.debug.CoopTestSeed checks each before it adds any).
VARIANTS = {"wolf_Assault": ("wolf", "Wolf"), "lasher_CS": ("lasher", "Lasher"), "kite_Standard": ("kite", "Kite")}
# The shared-faction verbs (coop.debug.CoopTestFactionShare); a build from before them does not know them.
FACTION_VERBS = {"factionshare", "blueprint", "savedesign", "production"}
# Every weapon blueprint the fake games have; both start knowing the first two.
WEAPONS = ("hvd", "lightmortar", "gauss", "heavymauler")
# The fake market's prices for one unit: what the player pays, and what it gets back.
BUY_PRICE = 26
SELL_PRICE = 14
# The game's burst pages (coop.debug.CoopTestBurst).
BURST_ROWS_PER_FETCH = 1000
BURST_EVENTS_PER_FETCH = 2000
BURST_SHOTS_PER_FETCH = 8


class World:
    """Both games' state on one fake clock."""

    def __init__(self, host_idle=False, never_hand_over=False, deploy_after=3.0, old_stage=False,
                 start_together=False, guest_moves_after=None, wallet_lag=0.0, no_view=False,
                 stream_only=False, old_build=False, shots_fail=False, no_bursts=False, burst_never_ends=False,
                 jerk_frame=40, real_clock_bursts=False, campaign_verbs=True, rules=None, xp_not_shared=False,
                 fit_lost=False, rep_stuck=False, stock_not_synced=False, no_bounty=False, one_ship=False,
                 partner_ui=False, after_pages=("recovery", "loot"), own_lost=False, loot_sticks=False,
                 person_closes_after=None, faction_verbs=True, designs_not_shared=False, digest_drift=False,
                 convo=True, loot_has_options=False, no_post_battle=False, full_verbs=True, marked=False,
                 partner_here=True, inventory=True, inventory_stale=False, knowledge=True, knowledge_drift=False,
                 refit_not_shared=False, option_not_shared=False, auto_deploy="applied", battle_xp=0,
                 battle_xp_not_shared=False, no_variants=()):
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
        # The shared-campaign half: a bridge on the plain test list refuses the campaign verbs; the host's
        # rules in force; and bugs to plant: a share that never reaches the other game, a ship gift that
        # loses its D-mods, standings that never reach the guest, a guest trade the host's shop never sees.
        self.campaign_verbs = campaign_verbs
        self.rules = {"coop.archonMode": True, "coop.sharedTreasury": True, "coop.sharedXp": True,
                      "coop.sharedStoryPoints": True, "coop.guestQuests": True, "coop.sharedBlueprints": True,
                      "coop.sharedDesigns": True, "coop.sharedProduction": True, "coop.sharedAdmins": True,
                      "coop.sharedMissions": True}
        self.rules.update(rules or {})
        self.xp_not_shared = xp_not_shared
        self.fit_lost = fit_lost
        self.rep_stuck = rep_stuck
        self.stock_not_synced = stock_not_synced
        self.no_bounty = no_bounty
        # The partner line and arrow (the UI helpers branch): False for a build without them, True for
        # a working one, "stale" for one whose line never says "beside you".
        self.partner_ui = partner_ui
        # The host's post-battle pages after a win, in vanilla's order (FleetInteractionDialogPluginImpl):
        # "victory" (Continue after victory text), "recovery" (Consider ship recovery / Continue), "loot" (Pick
        # through the wreckage, then its loot screen), "leave" (Leave, when there is no loot). own_lost: one of
        # the host's own ships was disabled, so declining recovery is the person's call. loot_sticks: closing the
        # loot screen from the bridge does nothing. person_closes_after: seconds after a YOUR TURN about the
        # post-battle screens until the "person" finishes them (recovers, closes the loot screen).
        self.after_pages = list(after_pages)
        self.after_page = 0
        self.own_lost = own_lost
        self.loot_sticks = loot_sticks
        self.person_closes_after = person_closes_after
        self.after_presses = []
        self.lost_for_good = False
        # The first Mac run: the loot screen up, yet the dialog answered hasOptions true.
        self.loot_has_options = loot_has_options
        # A build from before the post-battle report: the dialog says nothing about the host's own losses.
        self.no_post_battle = no_post_battle
        self.encounter_presses = []
        # The expanded run (coopbot full, coop.debug.CoopTestSeed and friends): False for a launch line without
        # the full list; whether the campaign carries the test mark and the partner runs on this computer (the
        # seed's gates); the partner inventory view (False: a build without it; "off": the rule off) and a view
        # stuck on the hold it first saw; the shared knowledge (False: a build without it) and the guest missing
        # one place; a refit the guest's copy never shows; a rule change that never reaches the guest; what the
        # battle's auto-deploy says ("applied" deploys at once; anything else leaves the deployment screen up);
        # experience the battle gives the host (and the guest with shared experience, unless planted otherwise);
        # variants this build does not have.
        self.full_verbs = full_verbs
        self.marked = marked
        self.seeded = ""
        self.partner_here = partner_here
        self.inventory = inventory
        self.inventory_stale = inventory_stale
        self.knowledge = knowledge
        self.knowledge_drift = knowledge_drift
        self.refit_not_shared = refit_not_shared
        self.option_not_shared = option_not_shared
        self.guest_rule_lag = {}               # rule -> the value the guest still sees
        self.option_log = []                   # (key, value) the host was asked to set
        self.auto_deploy = auto_deploy
        self.auto_deploy_asked = False
        self.battle_xp = battle_xp
        self.battle_xp_not_shared = battle_xp_not_shared
        self.no_variants = set(no_variants)
        self.mirror_hidden = {}                # memberId -> hullmod the guest's copy does not show yet
        # The shared faction: False for a build without its verbs; a host design that never reaches the
        # guest; and administrators that never agree (a digest that stays apart).
        self.faction_verbs = faction_verbs
        self.designs_not_shared = designs_not_shared
        self.digest_drift = digest_drift
        self.blueprints = {g: {"hvd", "lightmortar"} for g in ("host", "guest")}
        self.designs = {"host": [], "guest": []}
        self.orders = {"host": {}, "guest": {}}
        self.next_design = 1
        # Listen in (coop.convo): True works; False is a build without the convo verb; "deaf" opens a copy
        # that never fills; "sticky" ignores Stop listening; "lost" never delivers a suggestion.
        self.convo = convo
        self.listening = {"host": None, "guest": None}
        self.listen_at = {"host": 0.0, "guest": 0.0}
        self.suggestion = {"host": "", "guest": ""}
        self.pending = []                     # (at, fn): a change on its way to the other game
        self.wallet = {"host": 64000, "guest": 32000}
        self.merged = False
        self.xp = {"host": 12000, "guest": 12000}
        self.story_points = {"host": 3, "guest": 3}
        self.supplies = {"host": 100, "guest": 80}
        self.relations = {g: {"hegemony": 0.0, "tritachyon": -0.15, "pirates": -0.5} for g in ("host", "guest")}
        self.next_member = 100
        self.ships = {"host": [self._ship("h1", "Hammer", "eagle", flagship=True, officer=True)],
                      "guest": [self._ship("g1", "Spear", "lasher", flagship=True, officer=True)]}
        if not one_ship:
            self.ships["guest"] += [self._ship("g2", "Broken", "hound", officer=True),
                                    self._ship("g3", "Mule", "buffalo", dmods=["degraded_engines"], hull=0.8)]
        self.markets = {"jangala": {"name": "Jangala", "locationId": "system:corvus", "x": 500.0, "y": 0.0},
                        "sindria": {"name": "Sindria", "locationId": "system:askonia", "x": 9500.0, "y": 0.0}}
        self.stock = {"host": {"jangala": {"supplies": 120, "fuel": 300}, "sindria": {"supplies": 60, "fuel": 90}},
                      "guest": {}}
        self.docked = {"host": None, "guest": None}
        self.jumping = {"host": None, "guest": None}
        self.stock_ready_at = None
        self.trades = []                      # (game, market, commodity, quantity)
        self.saved_at = None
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

    @staticmethod
    def _ship(member, name, hull_id, flagship=False, officer=False, dmods=None, hull=1.0):
        dmods = list(dmods or [])
        return {"memberId": member, "shipName": f"ISS {name}", "hullId": hull_id, "flagship": flagship,
                "officer": officer, "hullmods": sorted(["heavyarmor"] + dmods), "dmods": dmods, "smods": [],
                "weapons": {"WS 001": "lightmortar"}, "wings": [], "hullFraction": hull, "cr": 0.7}

    def _later(self, delay, fn):
        self.pending.append((self.t + delay, fn))

    def _settle(self):
        settled = self.session and (self.session_at is None or self.t - self.session_at >= self.wallet_lag)
        if settled and not self.merged:
            self.wallet["guest"] = self.wallet["host"]
            self.merged = True

    def advance(self, seconds):
        with self.lock:
            self.t += seconds
            due = [p for p in self.pending if p[0] <= self.t]
            self.pending = [p for p in self.pending if p[0] > self.t]
            for _, fn in due:
                fn()
            self._settle()
            for game, until in self.jumping.items():
                if until is not None and self.t >= until[0]:
                    market = self.markets[until[1]]
                    pos = self.host_pos if game == "host" else self.guest_pos
                    pos.update({"locationId": market["locationId"], "x": market["x"] + 400, "y": market["y"]})
                    self.jumping[game] = None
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
        if self.auto_deploy_asked and self.auto_deploy == "applied":
            return self.combat_at is not None
        return self.combat_at is not None and self.combat_elapsed() >= self.deploy_after

    def _end_battle(self):
        if self.battle_xp and self.combat_at is not None:
            self.xp["host"] += self.battle_xp
            if self.rules.get("coop.sharedXp") and not self.battle_xp_not_shared:
                self._later(2.0, lambda: self.xp.__setitem__("guest", self.xp["guest"] + self.battle_xp))
        self.combat_at = None
        self.dialog = "after"
        self.after_page = 0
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
            if ((self.old_build and cmd in NEW_VERBS) or (self.no_bursts and cmd in ("burst", "burstget"))
                    or (not self.campaign_verbs and cmd in CAMPAIGN_VERBS)
                    or (not self.full_verbs and cmd in FULL_VERBS)):
                return {"ok": False, "error": f"SecurityException: verb '{cmd}' is not allowed here "
                                              "(coop.debug.bridge.verbs=test)"}
            combat = name == "host" and self.in_combat()
            if combat and cmd not in COMBAT_VERBS:
                return {"ok": False, "error": "SecurityException: busy: a battle is on screen"}
            fn = getattr(self, f"v_{cmd}", None)
            if (cmd in FACTION_VERBS and not self.faction_verbs) or (cmd == "convo" and self.convo is False):
                fn = None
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
                "driveVersion": 1, "verbs": sorted(self._verbs())}

    def _verbs(self):
        verbs = set(COMBAT_VERBS) | {"status", "archon", "ships", "lobby", "dialog", "press", "battle", "cleanup",
                                     "ability", "pause", "save", "moveaway", "missions", "convo"}
        if self.campaign_verbs:
            verbs |= CAMPAIGN_VERBS
        if self.full_verbs:
            verbs |= FULL_VERBS
        return verbs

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
        self._settle()
        rules = dict(self.rules, **(self.guest_rule_lag if name == "guest" else {}))
        extra = {}
        if self.inventory:
            other = self._other(name)
            seen = {"host": 100, "guest": 80}[other] if self.inventory_stale else self.supplies[other]
            extra["inventory"] = {"ruleOn": self.inventory != "off", "viewOn": True, "sent": 3,
                                  "partner": {"supplies": seen, "credits": self.wallet[other], "stacks": 2}
                                  if self.session else None}
        if self.knowledge:
            discovered = 29 if self.knowledge_drift and name == "guest" else 30
            extra["knowledge"] = {"mine": {"abilities": ["coop_ally", "coop_follow", "transponder"], "systems": 12,
                                           "discovered": discovered}, "partner": None}
        return {"inForce": rules, "policy": {k: str(v).lower() for k, v in self.rules.items()},
                **extra, "credits": self.wallet[name], "supplies": self.supplies[name],
                "stats": {"xp": self.xp[name], "storyPoints": self.story_points[name], "level": 10},
                "relations": dict(self.relations[name]), "jointMode": "CO_ADMIRALS",
                "abilities": {"coop_teleport": {"present": True, "usable": True}},
                **({"partnerUi": self._partner_ui(name)} if self.partner_ui else {})}

    def _partner_ui(self, name):
        me, them = (self.host_pos, self.guest_pos) if name == "host" else (self.guest_pos, self.host_pos)
        where = them["locationId"].split(":")[-1].title()
        same = me["locationId"] == them["locationId"]
        distance = ((me["x"] - them["x"]) ** 2 + (me["y"] - them["y"]) ** 2) ** 0.5 if same else None
        beside = same and distance <= 600 and self.partner_ui != "stale"  # PR #31: beside within 600 su
        partner = "Guest" if name == "host" else "Host"
        line = f"Partner {partner} · " + ("beside you" if beside else f"{where}, {distance / 1000:.1f}k su E"
                                          if same else where)
        return {"line": True, "arrow": True, "live": self.session, "located": True, "name": partner,
                "location": where, "sameLocation": same, "distance": distance, "hudLine": line,
                "arrowLabel": "" if beside else f"{partner} {where}"}

    # ---- shared campaign verbs (CoopTestHarness, CoopAgentCommands, CoopTestCampaign) ----------------
    @staticmethod
    def _other(name):
        return "guest" if name == "host" else "host"

    def _share(self, table, name, delta, rule, broken=False):
        table[name] += delta
        if self.rules.get(rule) and not broken:
            other = self._other(name)
            self._later(2.0, lambda: table.__setitem__(other, table[other] + delta))

    def v_wallet(self, name, args):
        self._settle()
        before = self.wallet[name]
        if "add" in args:
            self._share(self.wallet, name, int(args["add"]), "coop.sharedTreasury")
        return {"before": before, "after": self.wallet[name]}

    def v_xp(self, name, args):
        add = int(args.get("add", 0))
        if add <= 0:
            raise ValueError("xp add must be positive")
        before = {"xp": self.xp[name]}
        self._share(self.xp, name, add, "coop.sharedXp", broken=self.xp_not_shared)
        return {"before": before, "after": {"xp": self.xp[name]}}

    def v_storypoints(self, name, args):
        add = int(args.get("add", 0))
        if add == 0 or self.story_points[name] + add < 0:
            raise ValueError("storypoints add must not be 0 or spend more than there is")
        before = self.story_points[name]
        self._share(self.story_points, name, add, "coop.sharedStoryPoints")
        return {"before": before, "after": self.story_points[name]}

    # ---- shared faction (coop.debug.CoopTestFactionShare) ----------------------------------------------
    def _faction_rule(self, rule, apply, broken=False):
        if self.rules.get(rule) and not broken:
            self._later(2.0, apply)

    @staticmethod
    def _digest(value):
        return format(zlib.crc32(repr(value).encode()), "x")

    def v_factionshare(self, name, args):
        sources = {
            "bp": sorted(self.blueprints[name]), "design": sorted(self.designs[name]),
            "prod": sorted(self.orders[name].items()),
            "admin": name if self.digest_drift else "roster"}
        rules = {"bp": "coop.sharedBlueprints", "design": "coop.sharedDesigns", "prod": "coop.sharedProduction",
                 "admin": "coop.sharedAdmins"}
        out = {"sources": {src: {"enabled": bool(self.rules.get(rules[src])), "running": True,
                                 "waitingForHost": False, "sections": 1, "digest": self._digest(state),
                                 "pendingApplies": 0} for src, state in sources.items()},
               "blueprints": {"weapons": len(self.blueprints[name])},
               "designs": list(self.designs[name]),
               "production": {"gatheringPoint": "market_eos",
                              "orders": [f"{t}:{spec}:{n}" for (t, spec), n in sorted(self.orders[name].items())]},
               "admins": {"roster": []}}
        if args.get("kind") and args.get("id"):
            out["knows"] = args["id"] in self.blueprints[name]
        return out

    def v_blueprint(self, name, args):
        if args.get("kind") != "weapon":
            raise ValueError("the fake knows only weapon blueprints")
        known = self.blueprints[name]
        bp = args.get("id")
        if args.get("forget"):
            known.discard(bp)
            return {"kind": "weapon", "id": bp, "known": False}
        bp = bp or next((w for w in WEAPONS if w not in known), None)
        if bp is None:
            raise ValueError("the player faction already knows every weapon")
        known.add(bp)
        other = self._other(name)
        self._faction_rule("coop.sharedBlueprints", lambda: self.blueprints[other].add(bp))
        return {"kind": "weapon", "id": bp, "known": True}

    def v_savedesign(self, name, args):
        other = self._other(name)
        remove = args.get("remove")
        if remove:
            rows = [r for r in self.designs[name] if r.split("|")[-1] == remove]
            for row in rows:
                self.designs[name].remove(row)
            self._faction_rule("coop.sharedDesigns", lambda: self.designs.__setitem__(
                other, [r for r in self.designs[other] if r.split("|")[-1] != remove]))
            return {"removed": bool(rows), "variantId": remove}
        hull = next(s["hullId"] for s in self.ships[name] if s["flagship"])
        variant = f"svd_{hull}_{self.next_design}"
        self.next_design += 1
        row = f"{hull}|{len(self.designs[name])}|{variant}"
        self.designs[name].append(row)
        self._faction_rule("coop.sharedDesigns", lambda: self.designs[other].append(row),
                           broken=self.designs_not_shared)
        return {"hull": hull, "slot": int(row.split("|")[1]), "variantId": variant}

    def v_production(self, name, args):
        kind = args.get("type") or "WEAPON"
        spec = args.get("specId") or sorted(self.blueprints[name])[0]
        quantity = int(args.get("quantity") or 0)
        if not 1 <= quantity <= 5:
            raise ValueError("quantity must be 1 to 5")
        book = self.orders[name]
        key = (kind, spec)
        book[key] = book.get(key, 0) + (-quantity if args.get("cancel") else quantity)
        if book[key] <= 0:
            del book[key]
        other = self._other(name)
        copy_now = dict(book)
        self._faction_rule("coop.sharedProduction", lambda: self.orders.__setitem__(other, dict(copy_now)))
        return {"type": kind, "specId": spec, "count": book.get(key, 0)}

    def v_ships(self, name, args):
        if args.get("fleet") == "partner":
            if not self.session:
                raise ValueError("no partner fleet mirror in this campaign")
            rows = copy.deepcopy(self.ships[self._other(name)])
            for row in rows:
                hidden = self.mirror_hidden.get(row["memberId"])
                if hidden and hidden in row["hullmods"]:
                    row["hullmods"].remove(hidden)
                row["memberId"] = "mirror-" + row["memberId"]
            return {"fleet": "partner", "count": len(rows), "ships": rows}
        return {"fleet": "own", "count": len(self.ships[name]), "ships": copy.deepcopy(self.ships[name])}

    # ---- the expanded run (coop.debug.CoopTestSeed, CoopTestHarness option and refit) -------------------
    def _test_state(self):
        return {"marked": self.marked, "mark": "marked by the full test run on c206.03.01" if self.marked else "",
                "seeded": self.seeded, "sessionActive": self.session, "partnerOnThisComputer": self.partner_here}

    def _gate(self, need_mark):
        if not self.session:
            raise ValueError("no live co-op session: the test run seeds only once both games are connected")
        if not self.partner_here:
            raise ValueError("the partner's game is on another computer: test seeding runs only with both games "
                             "on this computer, so it never reaches real play")
        if need_mark and not self.marked:
            raise ValueError("this campaign is not marked as a test campaign: the runner marks it first "
                             "(testcampaign mark=true), and only on a test save or a copy")

    def v_testcampaign(self, name, args):
        out = self._test_state()
        if not args.get("mark"):
            return out
        if self.marked:
            return dict(out, markedNow=False)
        self._gate(False)
        self.marked = True
        return dict(self._test_state(), markedNow=True)

    def v_seed(self, name, args):
        self._gate(True)
        credits = int(args.get("credits", 0))
        units = dict(args.get("commodities") or {})
        variants = list(args.get("ships") or [])
        for v in variants:
            if v not in VARIANTS or v in self.no_variants:
                raise ValueError(f"no ship variant {v}")
        if not (credits or units or variants):
            raise ValueError("seed needs credits, commodities or ships")
        before = self.wallet[name]
        if credits:
            self._share(self.wallet, name, credits, "coop.sharedTreasury")
        cargo = {}
        for item, n in units.items():
            if item == "supplies":
                self.supplies[name] += int(n)
                cargo[item] = self.supplies[name]
            else:
                cargo[item] = int(n)
        added = []
        for v in variants:
            self.next_member += 1
            hull, title = VARIANTS[v]
            ship = self._ship(f"s{self.next_member}", f"{title} {self.next_member}", hull)
            ship["variantId"] = v
            self.ships[name].append(ship)
            added.append(copy.deepcopy(ship))
        parts = [f"{credits} credits"] if credits else []
        parts += [f"{n} {i}" for i, n in units.items()] + ([f"{len(added)} ships"] if added else [])
        self.seeded = ", ".join(parts)
        return {"creditsBefore": before, "creditsAfter": self.wallet[name], "cargo": cargo, "ships": added,
                "seededTotal": self.seeded}

    def v_option(self, name, args):
        if name != "host":
            raise ValueError("option is host-only; the guest's view of the policy is read-only")
        key, value = args["key"], str(args["value"]).lower() == "true"
        before = str(self.rules.get(key, False)).lower()
        self.option_log.append((key, str(args["value"])))
        if self.option_not_shared:
            self.guest_rule_lag.setdefault(key, self.rules.get(key, False))
        self.rules[key] = value
        return {"key": key, "before": before, "effective": str(value).lower(), "changed": before != str(value).lower(),
                "version": len(self.option_log), "inForce": value}

    def v_refit(self, name, args):
        hullmod = args["addHullmod"]
        ship = next((s for s in self.ships[name] if s["memberId"] == args.get("memberId")), None)
        if ship is None or ship["flagship"]:
            raise ValueError("no such non-flagship ship")
        had = hullmod in ship["hullmods"]
        ship["hullmods"] = sorted(set(ship["hullmods"]) | {hullmod})
        member = ship["memberId"]
        self.mirror_hidden[member] = hullmod
        if not self.refit_not_shared:
            self._later(2.0, lambda: self.mirror_hidden.pop(member, None))
        return {"alreadyHad": had, "ship": copy.deepcopy(ship)}

    def v_gift(self, name, args):
        if not self.session:
            raise ValueError("no partner exchange installed (no session?)")
        other = self._other(name)
        if "memberId" in args:
            ship = next((s for s in self.ships[name] if s["memberId"] == args["memberId"]), None)
            if ship is None or len(self.ships[name]) < 2:
                raise ValueError("no such ship, or the last ship stays with you")
            self.ships[name].remove(ship)
            arrived = copy.deepcopy(ship)
            self.next_member += 1
            arrived.update({"memberId": f"m{self.next_member}", "flagship": False, "officer": False})
            if self.fit_lost:
                arrived.update({"dmods": [], "hullmods": ["heavyarmor"]})
            self._later(1.0, lambda: self.ships[other].append(arrived))
            return {"canSend": True, "sent": True, "ship": ship}
        quantity = int(args.get("quantity", 0))
        if self.supplies[name] < quantity:
            raise ValueError(f"only {self.supplies[name]} supplies aboard")
        self.supplies[name] -= quantity
        self._later(1.0, lambda: self.supplies.__setitem__(other, self.supplies[other] + quantity))
        return {"canSend": True, "sent": True, "commodity": "supplies", "quantity": float(quantity)}

    def v_rep(self, name, args):
        if name != "host":
            raise ValueError("rep is host-only")
        faction, value = args["factionId"], float(args["value"])
        before = self.relations["host"][faction]
        self.relations["host"][faction] = value
        if not self.rep_stuck:
            self._later(12.0, lambda: self.relations["guest"].__setitem__(faction, value))
        return {"factionId": faction, "before": before, "after": value}

    def v_intel(self, name, args):
        rows = []
        if not self.no_bounty and (name == "host" or self.rules.get("coop.guestQuests")):
            rows.append({"class": "PersonBountyIntel" if name == "host" else "CoopPersonBountyIntel",
                         "title": "Personal Bounty - Jane Doe"})
        return {"filter": args.get("filter", ""), "count": len(rows), "intel": rows}

    # ---- shared missions (coop.debug.CoopTestMissions) -----------------------------------------------
    # Bugs to plant after construction: a mission that never reaches the partner, or one that reaches it
    # and never ends there.
    mission_lost = False
    mission_sticks = False

    def _missions(self):
        if not hasattr(self, "mission_seeded"):
            self.mission_seeded = []                       # (owner, record)
            self.mission_entries = {"host": [], "guest": []}
        return self.mission_entries

    def v_missionseed(self, name, args):
        entries = self._missions()
        other = "guest" if name == "host" else "host"
        action = args.get("action", "add")
        if action == "add":
            record = {"id": f"com.fs.starfarer.api.impl.campaign.intel.SystemBountyIntel@{int(self.t * 1000)}",
                      "class": "SystemBountyIntel", "kind": "BOUNTY", "stage": "ACTIVE",
                      "title": "Jangala - System Bounty", "isEnding": False}
            self.mission_seeded.append((name, record))
            if self.rules.get("coop.sharedMissions") and not self.mission_lost:
                self._later(4.0, lambda: entries[other].append(dict(record)))
            return {"action": "add", "marketId": "jangala", "market": "Jangala", "baseBounty": 1500,
                    "managed": True, "seeded": len(self.mission_seeded)}
        if action == "end":
            ended = [r for owner, r in self.mission_seeded if owner == name]
            self.mission_seeded = [(o, r) for o, r in self.mission_seeded if o != name]

            def end_there():
                for row in entries[other]:
                    if any(row["id"] == r["id"] for r in ended):
                        row.update({"stage": "ENDED", "isEnding": True})
            if not self.mission_sticks:
                self._later(4.0, end_there)
            return {"action": "end", "ended": len(ended)}
        raise ValueError(f"action must be add or end, got {action}")

    def v_missions(self, name, args):
        entries = self._missions()
        own = [r for owner, r in self.mission_seeded if owner == name]
        return {"policy": bool(self.rules.get("coop.sharedMissions")), "own": own,
                "partner": [dict(r) for r in entries[name]], "entries": [dict(r) for r in entries[name]],
                "partnerReceived": True, "credited": 0}

    def v_dock(self, name, args):
        if not self.session:
            raise ValueError("dock needs a session past the lobby")
        wanted = args.get("marketId")
        if self.listening[name]:
            raise ValueError("close the open dialog first")
        if self.docked[name]:
            if not wanted or wanted == self.docked[name]:
                return {"marketId": self.docked[name], "marketName": self.markets[self.docked[name]]["name"],
                        "docked": True, "already": True}
            raise ValueError("close the open dialog first")
        if self.jumping[name]:
            return {"jumping": True, "docked": False}
        pos = self.host_pos if name == "host" else self.guest_pos
        if wanted:
            market_id = wanted
        else:
            here = [m for m, v in self.markets.items() if v["locationId"] == pos["locationId"]]
            market_id = here[0] if here else (sorted(self.markets)[0] if args.get("jump") else None)
            if market_id is None:
                raise ValueError("no market here trades with the player")
        market = self.markets[market_id]
        if market["locationId"] != pos["locationId"]:
            if not args.get("jump"):
                raise ValueError(f"{market['name']} is in {market['locationId']}; pass jump:true")
            self.jumping[name] = (self.t + 3.0, market_id)
            return {"marketId": market_id, "marketName": market["name"], "jumping": True, "docked": False}
        pos.update({"x": market["x"] + 400, "y": market["y"]})
        self.docked[name] = market_id
        if name == "guest":
            self.stock["guest"][market_id] = copy.deepcopy(self.stock["host"][market_id])
            self.stock_ready_at = self.t + 1.0
        return {"marketId": market_id, "marketName": market["name"], "locationId": market["locationId"],
                "docked": True, "jumping": False}

    MARKET_OPTIONS = ["Trade or hire", "Visit the bar", "Leave"]

    def _own_convo(self, name):
        market_id = self.docked.get(name)
        if not self.session or not market_id:
            return None
        return {"dialogId": f"{name[0]}-1", "rev": 3, "state": "OPEN", "full": True,
                "title": self.markets[market_id]["name"], "screen": "", "person": "", "paraCount": 3,
                "lastPara": "The docks are busy.", "options": list(self.MARKET_OPTIONS),
                "enabled": [True] * len(self.MARKET_OPTIONS), "pickSeq": 0, "pickIndex": -1, "pickText": ""}

    def v_convo(self, name, args):
        if not self.session:
            return {"active": False}
        other = self._other(name)
        rule = self.rules.get("coop.archonMode", True) and self.rules.get("coop.listenIn", True)
        partner = self._own_convo(other) if rule else None
        if self.listening[name] and (partner is None or partner["dialogId"] != self.listening[name]):
            self.listening[name] = None
        out = {"active": True}
        if "listen" in args:
            want = bool(args["listen"])
            if want == bool(self.listening[name]):
                result = "already"
            elif want:
                result = ("Guest is not in a conversation." if partner is None
                          else "Close your own screen first." if self.docked[name] else "ok")
                if result == "ok":
                    self.listening[name] = partner["dialogId"]
                    self.listen_at[name] = self.t
            else:
                result = "ok"
                if self.convo != "sticky":
                    self.listening[name] = None
            out["listenResult"] = result
        if "suggest" in args:
            index = int(args["suggest"])
            ok = bool(self.listening[name]) and partner is not None and 0 <= index < len(partner["options"])
            if ok and self.convo != "lost":
                text = partner["options"][index]
                self._later(0.5, lambda: self.suggestion.__setitem__(other, text))
            out["suggested"] = ok
        shown = bool(self.listening[name])
        filled = shown and self.t - self.listen_at[name] >= 0.5 and self.convo != "deaf"
        mirror = dict(partner) if filled else (dict(partner, paraCount=0, options=[]) if shown else None)
        out.update({"ruleOn": rule, "keyWanted": partner is not None, "listening": shown,
                    "listeningTo": self.listening[name] or "", "lastEnd": "",
                    "partnerListening": bool(self.listening[other]), "lastSuggestion": self.suggestion[name],
                    "own": self._own_convo(name), "partner": partner, "mirror": mirror, "mirrorShown": shown})
        return out

    def v_market(self, name, args):
        stock = self.stock[name].get(args.get("marketId"))
        if stock is None:
            return {"stocked": False}
        return {"stocked": True, "items": [{"kind": "COMMODITY", "itemId": k, "quantity": v} for k, v in stock.items()]}

    def v_trade(self, name, args):
        market_id = self.docked[name]
        if market_id is None:
            raise ValueError("dock at a market first (dock)")
        if name == "guest" and self.t < self.stock_ready_at:
            raise ValueError(f"still waiting for the host's stock of {market_id}")
        quantity = int(args["quantity"])
        item = args.get("commodity") or "supplies"
        shop = self.stock[name][market_id]
        before = shop[item]
        shop[item] -= quantity
        price = abs(quantity) * (BUY_PRICE if quantity > 0 else SELL_PRICE)
        self._share(self.wallet, name, -price if quantity > 0 else price, "coop.sharedTreasury")
        if name == "guest" and not self.stock_not_synced:
            host_shop = self.stock["host"][market_id]
            self._later(1.0, lambda: host_shop.__setitem__(item, host_shop[item] - quantity))
        self.trades.append((name, market_id, item, quantity))
        return {"marketId": market_id, "commodity": item, "quantity": quantity, "price": price,
                "shopBefore": float(before), "shopAfter": float(shop[item])}

    def v_save(self, name, args):
        if name == "guest" and not args.get("force"):
            raise ValueError("an unforced guest save is refused")
        if self.docked[name] or (name == "host" and self.dialog is not None):
            raise ValueError("autosave() is silently skipped unless the campaign is on screen with no dialog open")
        self.saved_at = self.t
        return {"requested": True, "performed": True, "role": name.upper()}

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
        if (name == "host" and args.get("yourTurn") and self.person_closes_after is not None
                and self.dialog == "after" and ("post-battle" in text or "loot screen" in text or "recover" in text)):
            self._later(self.person_closes_after, self.person_finishes_after)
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
        self.auto_deploy_asked = bool(args.get("autoDeploy"))
        self.dialog = "encounter"
        return {"fleetId": "fleet-1", "dialogShown": True}

    def v_dialog(self, name, args):
        if self.session and self.docked.get(name):
            market = self.markets[self.docked[name]]
            if args.get("dismiss"):
                self.docked[name] = None
                return {"open": True, "dismissed": True, "options": []}
            return {"open": True, "plugin": "RuleBasedInteractionDialogPluginImpl", "targetName": market["name"],
                    "options": []}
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
            if args.get("select") or args.get("dismiss"):
                raise ValueError("no interaction dialog open")
            return {"open": False}
        if self.dialog == "after":
            return self._after_dialog(args)
        # Vanilla: Move in to engage (ENGAGE) opens the pre-combat page, whose Continue
        # (CONTINUE_INTO_BATTLE) starts the battle (FleetInteractionDialogPluginImpl.updatePreCombat).
        present = (["CONTINUE_INTO_BATTLE", "SELECT_FLAGSHIP"] if self.dialog == "precombat"
                   else ["OPEN_COMM", "ENGAGE", "LEAVE"])
        select = args.get("select")
        if select:
            if select not in present:
                raise ValueError(f"no option {select}")
            self.encounter_presses.append(select)
            if select == "ENGAGE":
                self.dialog = "precombat"
            elif select == "CONTINUE_INTO_BATTLE":
                self.dialog = None
                self.combat_at = self.t + 1.0
            elif select == "LEAVE":
                self.dialog = None
            return {"open": True, "selected": select}
        return {"open": True, "options": present, "hasOptions": True,
                "plugin": "com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl"}

    AFTER_OPTIONS = {"victory": ["CONTINUE_FROM_VICTORY_TRIGGERS"], "recovery": ["RECOVERY_SELECT", "RECOVERY_CONTINUE"],
                     "loot": ["CONTINUE_LOOT"], "lootscreen": [], "leave": ["LEAVE"]}

    def _after_page_name(self):
        return self.after_pages[self.after_page] if self.after_page < len(self.after_pages) else None

    def _after_next(self):
        self.after_page += 1
        if self._after_page_name() is None:
            self.dialog = None

    def _after_dialog(self, args):
        page = self._after_page_name()
        present = list(self.AFTER_OPTIONS[page])
        plugin = "com.fs.starfarer.api.impl.campaign.FleetInteractionDialogPluginImpl"
        select = args.get("select")
        if select:
            if select not in present:
                raise ValueError(f"no option {select} on {plugin}")
            self.after_presses.append(select)
            if select == "RECOVERY_SELECT":
                raise ValueError("the runner must not open the recovery picker")
            if select == "RECOVERY_CONTINUE" and self.own_lost:
                self.lost_for_good = True
            if select == "CONTINUE_LOOT":
                self.after_pages.insert(self.after_page + 1, "lootscreen")
            self._after_next()
            return {"open": True, "selected": select, "openAfter": self.dialog is not None}
        if args.get("closeCore"):
            self.after_presses.append("closeCore")
            if page == "lootscreen" and not self.loot_sticks:
                self._after_next()
            return {"open": True, "closedCore": True, "openAfter": self.dialog is not None}
        return {"open": True, "options": present,
                "hasOptions": bool(present) or (page == "lootscreen" and self.loot_has_options), "plugin": plugin,
                **({} if self.no_post_battle else {"postBattle": {"ownLost": 1 if self.own_lost else 0, "won": True}})}

    def person_finishes_after(self):
        """The person goes through the rest of the post-battle screens by hand."""
        if self.dialog == "after":
            self.own_lost = False
            self.dialog = None

    def v_combat(self, name, args):
        if name != "host" or not self.in_combat():
            return {"inCombat": False, "lastRun": "ended" if self.dialog == "after" else ""}
        flying = self.flying()
        return {"inCombat": True, "elapsed": round(self.combat_elapsed()), "player": 2 if self.deployed() else 0,
                "allies": 1, "enemies": 2, "deploymentDialog": not self.deployed(),
                "player2ShipId": "ship-7" if flying else "",
                "autoDeploy": self.auto_deploy if self.auto_deploy_asked else ""}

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
