"""The expanded test run (coopbot full, coop-mac.sh fulltest): the drive run, plus what a seeded test campaign
lets the runner check without anyone at either window.

On top of every drive step it marks the campaign as a test campaign (only after you said it is a test save or
a copy), seeds the host with credits, supplies, fuel and two spare ships, then checks the partner inventory
view, the shared knowledge, one rule switched off and on again (shared story points), a refit on a seeded
ship seen from the guest, a battle that opens with both fleets deployed, the guest's ship flown by the
test-only AI, the battle's experience on both games, and larger gifts and trades.

It needs the bridge's full verb list on the host (coop-mac.sh bridge both full, verbs=test,campaign,full).
The game itself refuses the mark and the seed unless a co-op session is live and the partner's game runs on
this same computer, and refuses the seed on a campaign without the mark, so a full list left on the launch
line of a copy that is then played for real changes nothing. Every step that cannot run says why and is
skipped; a missing answer is never a pass. The rule the run switches off is put back to its starting value
whatever happens. Steps that need a person (quitting and reconnecting, Wi-Fi loss, the tactical map,
Nexerelin screens) stay manual: archon-coop/TEST_RUN_FULL.md.
"""

from coopbot import drive
from coopbot.campaign import GIFT_SUPPLIES, QUIET_WAIT, SHARE_WAIT, _all_near, _missing_verb, _val

PASS, FAIL, SKIP, WARN = drive.PASS, drive.FAIL, drive.SKIP, drive.WARN

FULL_STEP_ORDER = ["preflight", "games", "connect", "session", "testcampaign", "seed", "shared", "inventory",
                   "knowledge", "rules", "refit", "teleport", "motion", "battle", "join", "fly", "after", "battlexp",
                   "trade", "save", "logs"]
FULL_STEP_TITLES = dict(drive.STEP_TITLES, **{
    "testcampaign": "marking this campaign as a test campaign",
    "seed": "seeding the host with credits, cargo and spare ships",
    "inventory": "the partner inventory view in both games",
    "knowledge": "the shared knowledge in both games",
    "rules": "a rule switched off and on again (shared story points)",
    "refit": "a refit on a seeded ship, seen from the guest",
    "battle": "a test battle on the host, both fleets deployed by themselves",
    "fly": "the battle, the guest's ship flown by the test-only AI",
    "battlexp": "the battle's experience in both games",
    "trade": "a larger trade at a market in each game, and listening in",
})

# Mirrors coop.debug.CoopBridgeAccess.FULL_VERBS.
FULL_VERBS = frozenset({"testcampaign", "seed", "option", "refit"})
FULL_HINT = "run coop-mac.sh bridge both full and restart both games (verbs=test,campaign,full)"

# What the seed step gives the host (coop.debug.CoopTestSeed allows at most 5,000,000 credits, 5,000 units of
# a commodity and 4 ships a call). The two hulls are vanilla frigates; a build without one is retried without
# ships.
SEED_CREDITS = 1_000_000
MAX_SEED_CREDITS = 5_000_000
SEED_COMMODITIES = {"supplies": 500, "fuel": 500}
SEED_SHIPS = ["wolf_Assault", "lasher_CS"]
# The refit check's hullmod (Reinforced Bulkheads). Refit cannot take a hullmod off again, so it only goes on a
# ship the run seeded.
REFIT_HULLMOD = "reinforcedhull"
# The rule the rules step switches off and on: one the shared step checks with a number both games show.
RULE_KEY = "coop.sharedStoryPoints"
# Seconds the partner inventory view gets to show the partner's hold (sent every few seconds), the shared
# knowledge to agree, and the person to answer the test-campaign question in the Terminal.
INVENTORY_WAIT = 40.0
KNOWLEDGE_WAIT = 30.0
CONSENT_WAIT = 300.0
# Fleets eat supplies while time runs: a unit or two either way is the day passing.
SUPPLY_TOLERANCE = 2
# The larger gift and trade, once the host is seeded.
LARGE_GIFT = 100
LARGE_TRADE = 50

FLY_CHOICES = ("ai", "person")
CONSENT_CHOICES = ("ask", "yes", "no")


def lists_full(verbs):
    """Whether a launch line's verbs setting includes the full list (or every verb)."""
    parts = {p.strip().lower() for p in (verbs or "all").split(",")}
    return "all" in parts or "full" in parts or FULL_VERBS <= parts


def lists_campaign(verbs):
    parts = {p.strip().lower() for p in (verbs or "all").split(",")}
    return "all" in parts or "campaign" in parts


class FullRun(drive.Run):
    step_order = FULL_STEP_ORDER
    step_titles = FULL_STEP_TITLES
    run_title = "Coop full test run"
    auto_deploy = True

    def __init__(self, host, guest, out_dir, test_campaign="ask", seed_credits=SEED_CREDITS, fly="ai", **kw):
        super().__init__(host, guest, out_dir, **kw)
        if test_campaign not in CONSENT_CHOICES:
            raise ValueError(f"test_campaign must be one of {', '.join(CONSENT_CHOICES)}")
        if fly not in FLY_CHOICES:
            raise ValueError(f"fly must be one of {', '.join(FLY_CHOICES)}")
        if not 0 <= int(seed_credits) <= MAX_SEED_CREDITS:
            raise ValueError(f"seed credits must be 0 to {MAX_SEED_CREDITS}")
        self.test_campaign = test_campaign
        self.seed_credits = int(seed_credits)
        self.fly = fly
        self._full_why = "unasked"

    # ---- the full verb list -----------------------------------------------------------------------

    def _full_refusal(self):
        """None when the host answers the full verbs, else why not (asked once per run)."""
        if self._full_why != "unasked":
            return self._full_why
        why = None
        if not lists_full(self.host.verbs):
            why = f"the host bridge answers verbs={self.host.verbs}, without the full list; {FULL_HINT}"
        else:
            hello, err = self.host.poll("hello")
            listed = (hello or {}).get("verbs")
            if isinstance(listed, list) and not FULL_VERBS <= set(listed):
                why = ("the host game answers without the full verb list (it was started before the launch line "
                       f"changed?); {FULL_HINT}")
            elif hello is None:
                why = f"the host game did not answer: {err}"
        self._full_why = why
        return why

    # 1 ------------------------------------------------------------------------------------------------
    def step_preflight(self):
        problems = []
        for b in (self.host, self.guest):
            if not b.token:
                problems.append(f"{b.name} has no bridge token on its launch line")
            elif not lists_campaign(b.verbs):
                problems.append(f"the {b.name} bridge answers verbs={b.verbs}, so the campaign checks will be "
                                "skipped")
        if self.host.token and not lists_full(self.host.verbs):
            problems.append(f"the host bridge answers verbs={self.host.verbs}, without the full list, so the "
                            "test-campaign mark, seeding, the rule-off and refit checks will be skipped and the "
                            "battle needs the person to deploy")
        if self.host.port == self.guest.port:
            return self.record("preflight", FAIL, f"both copies use bridge port {self.host.port}; "
                               "run coop-mac.sh bridge both full (host 7801, guest 7802)")
        if any("token" in p for p in problems):
            return self.record("preflight", FAIL, "; ".join(problems) + ". Run: coop-mac.sh bridge both full")
        pilot = "the test-only AI" if self.fly == "ai" else "you"
        setup = (f"host on {self.host.port}, guest on {self.guest.port}, tokens set; test campaign mark: "
                 f"{self.test_campaign}; the guest's ship is flown by {pilot}")
        if problems:
            return self.record("preflight", WARN, "; ".join(problems) + f". To fix: {FULL_HINT}. ({setup})")
        return self.record("preflight", PASS, setup)

    # testcampaign ---------------------------------------------------------------------------------------
    def step_testcampaign(self):
        why = self._full_refusal()
        if why:
            return self.record("testcampaign", SKIP, why)
        state, err = self.host.poll("testcampaign")
        if state is None:
            return self.record("testcampaign", SKIP if _missing_verb(err) else WARN,
                               f"the host did not say whether this is a test campaign: {err}")
        self.facts["testCampaign"] = state
        if state.get("marked"):
            seeded = f"; seeded so far: {state.get('seeded')}" if state.get("seeded") else ""
            return self.record("testcampaign", PASS, f"already a test campaign ({state.get('mark')}){seeded}", state)
        yes, how = self._consent()
        if not yes:
            return self.record("testcampaign", SKIP, f"not marked ({how}), so nothing is seeded and the refit check "
                               "is skipped. Make a copy with coop-mac.sh testsave, load it in both games, and run "
                               "again with --test-campaign yes", state)
        marked, err = self.host.poll("testcampaign", mark=True)
        if marked is None or not marked.get("marked"):
            return self.record("testcampaign", SKIP, f"the host game would not mark this campaign: "
                               f"{err or 'it is still unmarked'}", marked or state)
        self.facts["testCampaign"] = marked
        return self.record("testcampaign", PASS, f"marked as a test campaign ({how}): {marked.get('mark')}. Every "
                           "later session on this save says so in orange", marked)

    def _consent(self):
        """(True, how) once the person said this campaign is a test save or a copy, else (False, why not)."""
        if self.test_campaign == "yes":
            return True, "--test-campaign yes"
        if self.test_campaign == "no":
            return False, "--test-campaign no"
        try:
            interactive = self.console.stdin.isatty()
        except (AttributeError, ValueError, OSError):
            interactive = False
        if not interactive:
            return False, "no Terminal to ask in; pass --test-campaign yes for a test save or a copy"
        self.console.line("")
        self.console.line("  >>> QUESTION in the Terminal: is the campaign both games have loaded a test save or a "
                          "copy (coop-mac.sh testsave)? The run marks it as a test campaign for good and seeds it "
                          "with credits, cargo and ships. Type y + Enter for yes, n + Enter for no.")
        for b in self.bridges():
            self._notice(b, "Answer in the runner's Terminal: is this campaign a test save or a copy?", turn=True)
        deadline = self.clock() + CONSENT_WAIT
        try:
            while True:
                key = self.console.key()
                if key == "y":
                    return True, "you said it is a test save or a copy"
                if key in ("n", "s"):
                    return False, "you said no"
                if key == "q":
                    raise drive.Stop()
                if self.clock() >= deadline:
                    return False, f"no answer in {CONSENT_WAIT / 60:.0f} minutes"
                self.sleep(self.every)
        finally:
            self._show_step_line()

    # seed -----------------------------------------------------------------------------------------------
    def step_seed(self):
        why = self._full_refusal()
        if why:
            return self.record("seed", SKIP, why)
        state, err = self.host.poll("testcampaign")
        if not state or not state.get("marked"):
            return self.record("seed", SKIP, "this campaign is not marked as a test campaign, so nothing was seeded"
                               + (f" ({err})" if err else ""))
        start = self._pair(lambda a: {"credits": a.get("credits"), "supplies": a.get("supplies")})
        if start is None:
            return self.record("seed", WARN, "could not read both games' wallets before seeding")
        h, _ = self.host.poll("archon")
        shared = bool(((h or {}).get("inForce") or {}).get("coop.sharedTreasury"))
        args = {"commodities": dict(SEED_COMMODITIES), "ships": list(SEED_SHIPS)}
        if self.seed_credits:
            args["credits"] = self.seed_credits
        notes = []
        data, err = self.host.poll("seed", **args)
        if data is None and err and "no ship variant" in err:
            notes.append(f"this game has no {', '.join(SEED_SHIPS)} ({err}), so no ship was seeded")
            args.pop("ships")
            data, err = self.host.poll("seed", **args)
        if data is None:
            refused = _missing_verb(err) or any(t in (err or "") for t in (
                "not marked", "another computer", "no live co-op session"))
            return self.record("seed", SKIP if refused else FAIL, f"the host game would not seed: {err}")
        self.facts["seed"] = data
        ships = [s for s in data.get("ships") or [] if s.get("memberId")]
        self.facts["seededShips"] = ships
        results = [self._seeded_host(data, args, notes), self._seeded_wallet(start, shared)]
        if self.seed_credits:
            self.trade_units = LARGE_TRADE
        self.shot("seeded")
        return self._record_checks("seed", results, {"seed": data, "shared": shared,
                                                     "checks": [c for c in self.checks if c["step"] == "seed"]})

    def _seeded_host(self, data, args, notes):
        name = "host seeded"
        problems = []
        added = (data.get("creditsAfter") or 0) - (data.get("creditsBefore") or 0)
        if abs(added - args.get("credits", 0)) > 1:
            problems.append(f"its wallet rose by {added}, not {args.get('credits', 0)}")
        cargo = data.get("cargo") or {}
        for item, units in args["commodities"].items():
            if (cargo.get(item) or 0) < units:
                problems.append(f"it holds {cargo.get(item)} {item} after {units} were added")
        asked = len(args.get("ships") or [])
        got = data.get("ships") or []
        if len(got) != asked:
            problems.append(f"{len(got)} of {asked} ships arrived")
        text = (f"+{args.get('credits', 0)} credits, " + ", ".join(f"{u} {i}" for i, u in args["commodities"].items())
                + (f", ships {', '.join(s.get('shipName') or s.get('hullId') or '?' for s in got)}" if got else "")
                + f"; seeded so far: {data.get('seededTotal') or '?'}")
        if problems:
            return self._check(name, FAIL, text + "; but " + "; ".join(problems))
        return self._check(name, WARN if notes else PASS, text + ("; " + "; ".join(notes) if notes else ""))

    def _seeded_wallet(self, start, shared):
        name = "guest wallet"
        if not self.seed_credits:
            return self._check(name, SKIP, "no credits were seeded (--seed-credits 0)")
        read = lambda: self._pair(lambda a: a.get("credits"))  # noqa: E731
        want = {"host": start["host"]["credits"] + self.seed_credits,
                "guest": start["guest"]["credits"] + (self.seed_credits if shared else 0)}
        if shared:
            seen, took, _ = self._watch(read, lambda v: _all_near(v, want, 1), SHARE_WAIT,
                                        "the guest's wallet to follow the seeded credits")
        else:
            self._idle(QUIET_WAIT)
            seen, took = read(), None
        if seen is not None and _all_near(seen, want, 1):
            return self._check(name, PASS, f"the shared wallet took the {self.seed_credits} credits on the guest too, "
                               f"in {took} s" if shared else
                               f"separate wallets: the guest's stayed at {start['guest']['credits']}")
        return self._check(name, FAIL, f"after +{self.seed_credits} on the host the wallets read host "
                           f"{_val(seen, 'host')}, guest {_val(seen, 'guest')} (expected {want['host']} / "
                           f"{want['guest']}, shared wallet {'on' if shared else 'off'})")

    # shared: the larger gift ------------------------------------------------------------------------------
    def _supplies_gift(self):
        """The drive run's gift, larger when the guest has the supplies for it (never smaller than drive's)."""
        start = self._pair(lambda a: a.get("supplies")) or {}
        room = int((start.get("guest") or 0) - 5)
        self.gift_supplies = max(GIFT_SUPPLIES, min(LARGE_GIFT, room))
        return super()._supplies_gift()

    # inventory --------------------------------------------------------------------------------------------
    def step_inventory(self):
        h, herr = self.host.poll("archon")
        g, gerr = self.guest.poll("archon")
        if not h or not g:
            return self.record("inventory", WARN, f"could not read both games: {herr or gerr}")
        if not h.get("inventory") and not g.get("inventory"):
            return self.record("inventory", SKIP, "these builds report no partner inventory (archon.inventory)")
        if (g.get("inventory") or {}).get("ruleOn") is False or (h.get("inventory") or {}).get("ruleOn") is False:
            return self.record("inventory", SKIP, "the partner inventory view is off (coop.partnerInventory, or "
                               "Archon mode off)")
        results = [self._inventory_view(self.guest, self.host), self._inventory_view(self.host, self.guest)]
        self.shot("inventory")
        return self._record_checks("inventory", results)

    def _inventory_view(self, viewer, owner):
        name = f"{viewer.name} sees the {owner.name}'s hold"

        def read():
            v, _ = viewer.poll("archon")
            o, _ = owner.poll("archon")
            if not v or not o:
                return None
            partner = (v.get("inventory") or {}).get("partner")
            return {"seen": (partner or {}).get("supplies") if partner else None, "actual": o.get("supplies")}

        def agree(v):
            return v["seen"] is not None and v["actual"] is not None and \
                abs(v["seen"] - v["actual"]) <= SUPPLY_TOLERANCE

        seen, took, how = self._watch(read, agree, INVENTORY_WAIT, f"the {viewer.name}'s view of the {owner.name}'s "
                                                                    "hold")
        if seen is not None and agree(seen):
            return self._check(name, PASS, f"{seen['seen']} supplies in the view, {seen['actual']} in the "
                               f"{owner.name}'s hold, in {took} s")
        if how == "skip":
            return self._check(name, SKIP, "skipped by you")
        what = "nothing" if not seen or seen["seen"] is None else f"{seen['seen']} supplies"
        return self._check(name, FAIL, f"the {viewer.name}'s view shows {what} {INVENTORY_WAIT:.0f} s on; the "
                           f"{owner.name} holds {_val(seen, 'actual')}")

    # knowledge --------------------------------------------------------------------------------------------
    def step_knowledge(self):
        def mine(a):
            m = (a.get("knowledge") or {}).get("mine")
            if not m:
                return None
            return {"abilities": sorted(m.get("abilities") or []), "systems": m.get("systems"),
                    "discovered": m.get("discovered")}

        first = self._pair(mine)
        if first is None:
            return self.record("knowledge", SKIP, "these builds report no shared knowledge (archon.knowledge), or a "
                               "game did not answer")
        seen, took, how = self._watch(lambda: self._pair(mine), lambda v: v["host"] == v["guest"], KNOWLEDGE_WAIT,
                                      "both games' knowledge to agree")
        seen = seen or first
        if seen["host"] == seen["guest"]:
            k = seen["host"]
            return self.record("knowledge", PASS, f"both games know the same {len(k['abilities'])} abilities, "
                               f"{k['systems']} systems and {k['discovered']} discovered places", seen)
        h, g = seen["host"], seen["guest"]
        diff = []
        only_h = sorted(set(h["abilities"]) - set(g["abilities"]))
        only_g = sorted(set(g["abilities"]) - set(h["abilities"]))
        if only_h:
            diff.append("abilities only the host knows: " + ", ".join(only_h))
        if only_g:
            diff.append("abilities only the guest knows: " + ", ".join(only_g))
        for key in ("systems", "discovered"):
            if h[key] != g[key]:
                diff.append(f"{key} host {h[key]}, guest {g[key]}")
        return self.record("knowledge", WARN if how != "skip" else SKIP,
                           f"after {KNOWLEDGE_WAIT:.0f} s the games still differ: " + "; ".join(diff)
                           + " (a rule off or one side's own discoveries can be why; look before calling it a bug)",
                           seen)

    # rules ------------------------------------------------------------------------------------------------
    def step_rules(self):
        why = self._full_refusal() or self._campaign_refusal()
        if why:
            return self.record("rules", SKIP, why)
        h, err = self.host.poll("archon")
        if not h:
            return self.record("rules", WARN, f"could not read the host's rules: {err}")
        if RULE_KEY not in (h.get("inForce") or {}):
            return self.record("rules", SKIP, f"this build does not report {RULE_KEY} in force")
        original = (h.get("policy") or {}).get(RULE_KEY)
        state = {"set": None, "original": original}
        results = []
        read = lambda a: (a.get("stats") or {}).get("storyPoints")  # noqa: E731
        try:
            off = self._switch_rule("false", state)
            results.append(off)
            if off[1] == PASS:
                results.append(self._mirrored("story points, rule off", read, "storypoints", 1, False,
                                              "story points", first="host", tol=0))
                results.append(self._switch_rule("true", state))
        finally:
            results.append(self._restore_rule(state))
        self.shot("rules")
        return self._record_checks("rules", results)

    def _switch_rule(self, value, state):
        """Sets RULE_KEY on the host and waits for both games' rules in force to show it."""
        on = value == "true"
        name = f"{RULE_KEY} {'on' if on else 'off'}"
        data, why = self.host.poll("option", key=RULE_KEY, value=value)
        if data is None:
            return self._check(name, SKIP if _missing_verb(why) else FAIL, f"the host would not set it: {why}")
        if state["original"] is None:
            state["original"] = data.get("before")
        state["set"] = value
        read = lambda: self._pair(lambda a: (a.get("inForce") or {}).get(RULE_KEY))  # noqa: E731
        seen, took, _ = self._watch(read, lambda v: v["host"] is on and v["guest"] is on, SHARE_WAIT,
                                    f"both games to show {name}")
        if seen and seen["host"] is on and seen["guest"] is on:
            return self._check(name, PASS, f"in force on both games in {took} s")
        return self._check(name, FAIL, f"{SHARE_WAIT:.0f} s after the host set it, in force reads host "
                           f"{_val(seen, 'host')}, guest {_val(seen, 'guest')}")

    def _restore_rule(self, state):
        """Puts RULE_KEY back to its starting value, whatever happened in between."""
        name = f"{RULE_KEY} restored"
        original = state["original"]
        if state["set"] is None:
            return self._check(name, SKIP, "nothing was changed")
        if original is None:
            return self._check(name, WARN, f"the host never said what {RULE_KEY} was at the start; it is now "
                               f"{state['set']}: check it on the Coop Options page")
        if str(original).lower() == state["set"]:
            return self._check(name, PASS, f"back at {original}, as it started")
        data, why = self.host.poll("option", key=RULE_KEY, value=str(original))
        if data is None:
            return self._check(name, FAIL, f"could not set it back to {original} ({why}): it is still "
                               f"{state['set']}; set it on the Coop Options page")
        return self._check(name, PASS, f"set back to {original}, as it started")

    # refit ------------------------------------------------------------------------------------------------
    def step_refit(self):
        why = self._full_refusal()
        if why:
            return self.record("refit", SKIP, why)
        ships = [s for s in self.facts.get("seededShips") or [] if REFIT_HULLMOD not in (s.get("hullmods") or [])]
        if not ships:
            return self.record("refit", SKIP, "no seeded ship to refit (a refit cannot take a hullmod off again, so "
                               "the run only refits a ship it seeded)")
        ship = ships[-1]
        label = f"{ship.get('shipName')} ({ship.get('hullId')})"
        data, err = self.host.poll("refit", addHullmod=REFIT_HULLMOD, memberId=ship["memberId"])
        if data is None:
            return self.record("refit", SKIP if _missing_verb(err) else FAIL,
                               f"the host could not add {REFIT_HULLMOD} to {label}: {err}")
        if REFIT_HULLMOD not in ((data.get("ship") or {}).get("hullmods") or []):
            return self.record("refit", FAIL, f"the host's {label} does not list {REFIT_HULLMOD} after the refit", data)

        def mirrored():
            rows, _ = self.guest.poll("ships", fleet="partner")
            for row in (rows or {}).get("ships") or []:
                if row.get("memberId") == ship["memberId"] or (
                        row.get("shipName") == ship.get("shipName") and row.get("hullId") == ship.get("hullId")):
                    return row
            return None

        row, took, how = self._watch(mirrored, lambda r: r is not None and REFIT_HULLMOD in (r.get("hullmods") or []),
                                     SHARE_WAIT, f"the guest's copy of the host's {label} to show {REFIT_HULLMOD}")
        self.shot("refit")
        evidence = {"host": data.get("ship"), "guestCopy": row}
        if row is not None and REFIT_HULLMOD in (row.get("hullmods") or []):
            return self.record("refit", PASS, f"{REFIT_HULLMOD} went onto the host's {label}; the guest's copy of the "
                               f"host's fleet shows it in {took} s", evidence)
        if how == "skip":
            return self.record("refit", SKIP, "skipped by you", evidence)
        if row is None:
            return self.record("refit", FAIL, f"the guest's copy of the host's fleet has no {label} "
                               f"{SHARE_WAIT:.0f} s after the refit", evidence)
        return self.record("refit", FAIL, f"the guest's copy of the host's {label} still lacks {REFIT_HULLMOD} "
                           f"{SHARE_WAIT:.0f} s after the refit (it lists {', '.join(row.get('hullmods') or [])})",
                           evidence)

    # battle and fly ---------------------------------------------------------------------------------------
    def step_battle(self):
        self.facts["xpBefore"] = self._pair(lambda a: (a.get("stats") or {}).get("xp"))
        return super().step_battle()

    def _open_view(self, text):
        """With --fly ai nobody is asked to fly: the guest opens the view, and the test-only AI flies its ship
        once the pilot has sent nothing for a few seconds (Cooperative Combat's testAiWhenAway, only with the
        test bridge on and both games on this computer)."""
        if self.fly == "person":
            return super()._open_view(text)
        page, _ = self.guest.poll("press")
        offered = (page or {}).get("options")
        if offered is not None and text not in offered:
            text = next((t for t in drive.VIEW_TEXT.values() if t in offered), None)
        self.facts["flyAi"] = True
        self.console.line("      nobody is asked to fly (--fly ai): the test-only AI flies the guest's ship once its "
                          "pilot has sent nothing for a few seconds")
        if not text:
            self.console.line("      this build has no battle view or stream on the join prompt")
            return None
        data, why = self.guest.poll("press", text=text)
        if not data or not data.get("pressed"):
            self.console.line(f"      could not open '{text}' on the guest: {why or (data or {}).get('options')}")
            return None
        self.console.line(f"      opened '{text}' in the guest window")
        if text == drive.VIEW_TEXT["view"]:
            self.wait(lambda: "(battle view open)" in str((self.guest.poll("press")[0] or {}).get("dialog", "")),
                      drive.VIEW_OPEN_WAIT)
        self.shot("battle-view")
        if self.bursts_on and self.out_dir:
            self._burst_due = (self.clock() + drive.VIEW_BURST_DELAY, "battle-view-ai",
                               "the test-only AI flies the guest's ship; the guest watches in its " +
                               ("battle view" if text == drive.VIEW_TEXT["view"] else "stream"))
        return None

    def _fly_note(self):
        if self.facts.get("flyAi"):
            return ("; nobody was asked to fly (--fly ai): the test-only AI was to fly the guest's ship, which the "
                    "screenshots and the host log ('Coop joint remote pilot') show")
        return ""

    # battlexp ---------------------------------------------------------------------------------------------
    def step_battlexp(self):
        before = self.facts.get("xpBefore")
        if not self.facts.get("battleRan"):
            return self.record("battlexp", SKIP, "no battle ran")
        if not before:
            return self.record("battlexp", SKIP, "the experience was not read before the battle")
        h, err = self.host.poll("archon")
        if not h:
            return self.record("battlexp", WARN, f"could not read the host: {err}")
        shared = bool((h.get("inForce") or {}).get("coop.sharedXp"))
        read = lambda: self._pair(lambda a: (a.get("stats") or {}).get("xp"))  # noqa: E731
        now = read()
        if now is None:
            return self.record("battlexp", WARN, "could not read both games' experience after the battle")
        host_gain = now["host"] - before["host"]
        if host_gain <= 0:
            return self.record("battlexp", WARN, f"the host gained no experience from the battle ({before['host']} "
                               f"before, {now['host']} after), so the share could not be seen",
                               {"before": before, "after": now})
        if not shared:
            return self.record("battlexp", PASS, f"shared experience is off: the host gained {host_gain:g}, the "
                               f"guest {now['guest'] - before['guest']:g}", {"before": before, "after": now})
        want = {"host": now["host"], "guest": before["guest"] + host_gain}
        seen, took, how = self._watch(read, lambda v: _all_near(v, want, 1), SHARE_WAIT,
                                      "the guest's experience to follow the battle's")
        seen = seen or now
        guest_gain = seen["guest"] - before["guest"]
        evidence = {"before": before, "after": seen}
        if _all_near(seen, want, 1):
            return self.record("battlexp", PASS, f"both games gained {host_gain:g} experience from the battle",
                               evidence)
        return self.record("battlexp", FAIL if how != "skip" else SKIP,
                           f"shared experience is on, but the host gained {host_gain:g} and the guest {guest_gain:g} "
                           f"{SHARE_WAIT:.0f} s after the battle", evidence)
