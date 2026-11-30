"""The drive run's shared-campaign checks: what the two players share outside a battle.

Step shared (right after the session check) changes one thing at a time in one game and looks for it in
the other: the shared wallet, story points and experience, a Partner Exchange gift of supplies and of a
ship (each sent back again), a nudge of the host's standing with one faction (and back), the host's
person bounties on the guest's intel screen, one vanilla system bounty the host posts, which must
show on the guest's intel screen as the host's and end there when the host ends it (shared missions),
and the shared faction: a blueprint the guest learns, a ship design the host saves (removed again on
the guest) and a custom production order the guest places (cancelled again on the host), then both
games' shared-faction digests. With a rule off, it checks the other game did NOT follow.

Step trade (after the battle) docks each game at the same market in turn and makes one small trade there
(buy five, sell them back): the other game's wallet must follow both, and a guest's trade must reach the
host's shop. While the guest is docked, the host also listens in on the guest's market dialog (Listen in,
coop.listenIn): the host's copy must open with the guest's text and options, a suggestion from the copy must
reach the guest, and Stop listening must close the copy. Step save has the host save and checks both games are still in one session; the end of the
run looks for the guest's paired autosave in its log.

Every change is small and undone again, apart from 200 experience (vanilla cannot take experience back)
and the tariff on the trades, so a run leaves the campaign much as it found it. The verbs are on the
bridge's campaign list, -Dcoop.debug.bridge.verbs=test,campaign, which coop-mac.sh bridge both on writes.
A game whose bridge answers only the test list skips these steps and says how to turn them on.

Mixed into drive.Run; it uses the run's bridges, wait, shot, record and console.
"""

import os

PASS, FAIL, SKIP, WARN = "pass", "FAIL", "skipped", "warn"

# Mirrors coop.debug.CoopBridgeAccess.CAMPAIGN_VERBS.
CAMPAIGN_VERBS = frozenset({"wallet", "xp", "storypoints", "gift", "rep", "intel", "cargo", "market", "dock",
                            "trade", "factionshare", "blueprint", "savedesign", "production", "missionseed"})
# The shared-faction rules (coop.colony.CoopFactionShare's sources) and each source's wire id.
FACTION_SOURCES = {"bp": "coop.sharedBlueprints", "design": "coop.sharedDesigns",
                   "prod": "coop.sharedProduction", "admin": "coop.sharedAdmins"}
FACTION_NAMES = {"bp": "blueprints", "design": "saved designs", "prod": "production orders",
                 "admin": "administrators"}
ENABLE_HINT = ("run coop-mac.sh bridge both on again and restart both games: it now also allows the campaign "
               "checks (verbs=test,campaign)")

# Seconds a change gets to reach the other game; with a rule off, how long the other game must stay put;
# standings ride the host's snapshot every 30 s, so they get longer.
SHARE_WAIT = 20.0
QUIET_WAIT = 6.0
REP_WAIT = 45.0
DOCK_WAIT = 40.0
STOCK_WAIT = 10.0
# Listen in: how long the host gets to hear of the guest's dialog, to fill its copy, and to see the
# suggestion land on the guest (headers go out every half second, the copy's views every tenth).
HEAR_WAIT = 8.0
COPY_WAIT = 8.0
SUGGEST_WAIT = 5.0
SAVE_SETTLE = 8.0
# A side reads its missions every 2 s and the partner reconciles every 3 s, so a mission crosses in ~5 s.
MISSION_WAIT = 20.0
# The small amounts the checks move, then move back.
WALLET_STEP = 500
XP_STEP = 100
GIFT_SUPPLIES = 10
REP_STEP = 0.01
TRADE_UNITS = 5
# Factions whose standing the check nudges, the first one both games list.
REP_FACTIONS = ("hegemony", "tritachyon", "persean", "sindrian_diktat", "luddic_church", "independent")
# What the guest's log says once it took the host's paired autosave (coop.save.CoopSaveCheckpoint).
PAIRED_SAVE_LINE = "Coop coordinated autosave performed"
# Fields of a `ships` row that a gift must carry over unchanged.
SHIP_FIT = ("hullId", "hullmods", "dmods", "smods", "weapons", "wings")


class CampaignSteps:
    """The shared, trade and save steps, and the per-check rows they leave in the report."""

    # How much the supplies gift sends and the trades buy; the full run (coopbot/fullrun.py) moves more.
    gift_supplies = GIFT_SUPPLIES
    trade_units = TRADE_UNITS

    # ---- bookkeeping ------------------------------------------------------------------------------

    def _check(self, name, status, detail):
        """One row of the report's campaign checks; returns (name, status, detail) for the step's line."""
        self.checks.append({"step": self._step, "check": name, "status": status, "detail": detail})
        mark = {PASS: "ok", FAIL: "FAIL", SKIP: "skip", WARN: "warn"}.get(status, status)
        self.console.line(f"      {mark:<4} {name}: {detail}")
        return name, status, detail

    def _record_checks(self, step, results, evidence=None):
        statuses = [status for _, status, _ in results]
        status = (FAIL if FAIL in statuses else WARN if WARN in statuses else PASS if PASS in statuses else SKIP)
        failed = [f"{name}: {detail}" for name, s, detail in results if s in (FAIL, WARN)]
        summary = ", ".join(f"{name} {'ok' if s == PASS else s}" for name, s, _ in results)
        detail = summary + (". " + "; ".join(failed) if failed else "")
        return self.record(step, status, detail, evidence if evidence is not None else
                           {"checks": [c for c in self.checks if c["step"] == step]})

    def _campaign_refusal(self):
        """None when both games allow the campaign verbs, else why not. Asks each game once per run."""
        if self._campaign_why != "unasked":
            return self._campaign_why
        why = None
        for b in self.bridges():
            listed = (b.verbs or "all").lower()
            parts = {p.strip() for p in listed.split(",")}
            if listed != "all" and "campaign" not in parts and not CAMPAIGN_VERBS <= parts:
                why = f"the {b.name} bridge answers verbs={b.verbs}; {ENABLE_HINT}"
                break
            data, err = b.poll("wallet")
            if data is None:
                if err and "is not allowed here" in err:
                    why = f"the {b.name} game refuses the campaign verbs; {ENABLE_HINT}"
                elif err and "unknown command" in err:
                    why = f"the {b.name} game's build has no campaign verbs (older than the runner)"
                else:
                    why = f"the {b.name} game did not answer: {err}"
                break
        self._campaign_why = why
        return why

    # ---- reading both games -----------------------------------------------------------------------

    def _pair(self, read, verb="archon"):
        """{"host": v, "guest": v} through read(answer) of both games' archon answers, or None."""
        h, _ = self.host.poll(verb)
        g, _ = self.guest.poll(verb)
        if not h or not g:
            return None
        hv, gv = read(h), read(g)
        if hv is None or gv is None:
            return None
        return {"host": hv, "guest": gv}

    def _watch(self, read, want, timeout, what):
        """Polls read() until want(value) holds: (last value, seconds it took or None, how)."""
        start = self.clock()
        last = {}

        def check():
            value = read()
            last["v"] = value
            return value if value is not None and want(value) else None

        got, how = self.wait(check, timeout, lambda: f"waiting for {what}")
        took = round(self.clock() - start, 1) if got is not None else None
        return (got if got is not None else last.get("v")), took, how

    def _idle(self, seconds):
        """Lets the games run for a while (s and q still work)."""
        _, how = self.wait(lambda: None, seconds)
        return how

    # ---- step: shared -----------------------------------------------------------------------------

    def step_shared(self):
        if not self.campaign_on:
            return self.record("shared", SKIP, "turned off (--no-campaign)")
        why = self._campaign_refusal()
        if why:
            return self.record("shared", SKIP, why)
        h, herr = self.host.poll("archon")
        g, gerr = self.guest.poll("archon")
        if not h or not g:
            return self.record("shared", WARN, f"could not read both games' shared state: {herr or gerr}")
        force = h.get("inForce") or {}
        results = [
            self._mirrored("wallet", lambda a: a.get("credits"), "wallet", WALLET_STEP,
                           bool(force.get("coop.sharedTreasury")), "credits", first="guest", tol=1),
            self._mirrored("story points", lambda a: (a.get("stats") or {}).get("storyPoints"), "storypoints", 1,
                           bool(force.get("coop.sharedStoryPoints")), "story points", first="host", tol=0),
            self._experience(bool(force.get("coop.sharedXp"))),
            self._supplies_gift(),
            self._ship_gift(),
            self._standing(),
            self._bounties(bool(force.get("coop.guestQuests"))),
            self._missions(bool(force.get("coop.sharedMissions"))),
            *self._faction_share(force),
        ]
        self.shot("shared")
        return self._record_checks("shared", results)

    def _mirrored(self, name, read, verb, delta, shared, units, first, tol):
        """A number one rule keeps equal in both games: +delta in `first`; with the rule on, the other
        game must follow, and taking it back there must reach `first`. With it off, the other must stay."""
        a, b = (self.guest, self.host) if first == "guest" else (self.host, self.guest)
        start = self._pair(read)
        if start is None:
            return self._check(name, WARN, f"could not read the {units} in both games")
        data, why = a.poll(verb, add=delta)
        if data is None:
            return self._check(name, SKIP if _missing_verb(why) else FAIL,
                               f"the {a.name} game would not add {delta:+} {units}: {why}")
        moved = {a.name: start[a.name] + delta, b.name: start[b.name] + (delta if shared else 0)}
        if shared:
            seen, took, how = self._watch(lambda: self._pair(read), lambda v: _all_near(v, moved, tol), SHARE_WAIT,
                                          f"the {b.name}'s {units} to follow")
        else:
            self._idle(QUIET_WAIT)
            seen, took = self._pair(read), None
        followed = seen is not None and _all_near(seen, moved, tol)
        # Back again: from the other game when the rule is on and it followed (the rule's other
        # direction), otherwise from the game that made the change.
        back = b if shared and followed else a
        undo, uwhy = back.poll(verb, add=-delta)
        restored = None
        if undo is not None:
            restored, _, _ = self._watch(lambda: self._pair(read), lambda v: _all_near(v, start, tol),
                                         SHARE_WAIT if shared else QUIET_WAIT, f"the {units} to return")
        returned = restored is not None and _all_near(restored, start, tol)
        rule = "on" if shared else "off"
        if shared and not followed:
            status, text = FAIL, (f"the {b.name}'s {units} stayed at {_val(seen, b.name)} {SHARE_WAIT:.0f} s after "
                                  f"the {a.name}'s {delta:+} (expected {moved[b.name]})")
        elif not shared and not followed:
            status, text = FAIL, (f"the rule is off, yet the {b.name}'s {units} went from {start[b.name]} to "
                                  f"{_val(seen, b.name)} after the {a.name}'s {delta:+}")
        elif shared:
            status, text = PASS, (f"{a.name} {delta:+} reached the {b.name} in {took} s, and the {b.name}'s "
                                  f"{-delta:+} reached the {a.name}")
            if not returned:
                status = FAIL
                text = (f"{a.name} {delta:+} reached the {b.name} in {took} s, but the {b.name}'s {-delta:+} did not "
                        f"reach the {a.name} (now host {_val(restored, 'host')}, guest {_val(restored, 'guest')}, "
                        f"started at {start['host']} / {start['guest']})")
        else:
            status, text = PASS, (f"the rule is off: the {b.name}'s {units} stayed at {start[b.name]} while the "
                                  f"{a.name}'s moved by {delta:+}")
        if status != FAIL and not returned:
            status = WARN
            text += f"; taking it back left host {_val(restored, 'host')}, guest {_val(restored, 'guest')}" + (
                f" ({uwhy})" if uwhy else "")
        return self._check(name, status, f"rule {rule}; {text}")

    def _experience(self, shared):
        """+XP_STEP on the host, then on the guest; with shared experience the other must gain the same.
        Not taken back: vanilla has no way to lose experience."""
        name = "experience"
        read = lambda a: (a.get("stats") or {}).get("xp")  # noqa: E731
        notes = []
        for a, b in ((self.host, self.guest), (self.guest, self.host)):
            before = self._pair(read)
            if before is None:
                return self._check(name, WARN, "could not read the experience in both games")
            data, why = a.poll("xp", add=XP_STEP)
            if data is None:
                return self._check(name, SKIP if _missing_verb(why) else FAIL,
                                   f"the {a.name} game would not add {XP_STEP} experience: {why}")
            gained = ((data.get("after") or {}).get("xp") or 0) - ((data.get("before") or {}).get("xp") or 0)
            if gained <= 0:
                return self._check(name, WARN, f"the {a.name}'s experience did not rise after +{XP_STEP} "
                                               "(at the level cap?), so the share could not be seen")
            want = {a.name: before[a.name] + gained, b.name: before[b.name] + (gained if shared else 0)}
            if shared:
                seen, took, _ = self._watch(lambda: self._pair(read), lambda v: _all_near(v, want, 0.5), SHARE_WAIT,
                                            f"the {b.name}'s experience to follow")
            else:
                self._idle(QUIET_WAIT)
                seen, took = self._pair(read), None
            if seen is None or not _all_near(seen, want, 0.5):
                if shared:
                    return self._check(name, FAIL, f"rule on; the {b.name}'s experience stayed at {_val(seen, b.name)} "
                                                   f"{SHARE_WAIT:.0f} s after the {a.name} gained {gained:g}")
                return self._check(name, FAIL, f"rule off, yet the {b.name}'s experience went from {before[b.name]} "
                                               f"to {_val(seen, b.name)}")
            notes.append(f"{a.name} +{gained:g} reached the {b.name} in {took} s" if shared else
                         f"{a.name} +{gained:g}, the {b.name} stayed put")
        return self._check(name, PASS, f"rule {'on' if shared else 'off'}; " + "; ".join(notes))

    def _supplies_gift(self):
        """Partner Exchange: gift_supplies supplies from the guest to the host, then back."""
        name = "supplies gift"
        read = lambda a: a.get("supplies")  # noqa: E731
        start = self._pair(read)
        if start is None:
            return self._check(name, WARN, "could not read both fleets' supplies")
        if start["guest"] < self.gift_supplies + 5:
            return self._check(name, SKIP, f"the guest has only {start['guest']} supplies to give")
        legs = []
        for giver, taker in ((self.guest, self.host), (self.host, self.guest)):
            now = self._pair(read) or start
            data, why = giver.poll("gift", commodity="supplies", quantity=self.gift_supplies)
            if data is None or not data.get("sent"):
                return self._check(name, SKIP if _missing_verb(why) else FAIL,
                                   f"the {giver.name}'s Partner Exchange did not send {self.gift_supplies} supplies: "
                                   f"{why or 'it says it cannot send right now'}")
            want = {giver.name: now[giver.name] - self.gift_supplies, taker.name: now[taker.name] + self.gift_supplies}
            # Fleets eat supplies while time runs, so a unit or two either way is the day passing.
            seen, took, _ = self._watch(lambda: self._pair(read), lambda v: _all_near(v, want, 2), SHARE_WAIT,
                                        f"the supplies to reach the {taker.name}")
            if seen is None or not _all_near(seen, want, 2):
                return self._check(name, FAIL, f"the {taker.name} still has {_val(seen, taker.name)} supplies "
                                               f"{SHARE_WAIT:.0f} s after the {giver.name} sent {self.gift_supplies} "
                                               f"(expected about {want[taker.name]})")
            legs.append(f"{giver.name} to {taker.name} in {took} s")
        return self._check(name, PASS, f"{self.gift_supplies} supplies went " + " and back ".join(legs))

    def _ship_gift(self):
        """Partner Exchange: a spare ship from the guest to the host, then back; its fit must survive both."""
        name = "ship gift"
        g, gwhy = self.guest.poll("ships")
        h, hwhy = self.host.poll("ships")
        if g is None or h is None:
            return self._check(name, WARN, f"could not read both fleets: {gwhy or hwhy}")
        rows = g.get("ships") or []
        spare = [s for s in rows if not s.get("flagship") and not s.get("officer")]
        if len(rows) < 2 or not spare:
            return self._check(name, SKIP, "the guest has no spare ship without an officer to hand over")
        ship = spare[-1]
        label = f"{ship.get('shipName')} ({ship.get('hullId')})"
        arrived, why = self._send_ship(self.guest, self.host, ship, h)
        if arrived is None:
            return self._check(name, FAIL, why)
        lost = _fit_diff(ship, arrived)
        g_now, _ = self.guest.poll("ships")
        back, bwhy = self._send_ship(self.host, self.guest, arrived, g_now or {"ships": []})
        lost_back = _fit_diff(ship, back) if back else []
        if lost or lost_back:
            return self._check(name, FAIL, f"{label} changed on the way: "
                               + ", ".join(sorted(set(lost) | set(lost_back))) + " differ from what the guest gave")
        if back is None:
            return self._check(name, WARN, f"{label} reached the host with its fit, D-mods and damage, but did not "
                                           f"come back: {bwhy}")
        return self._check(name, PASS, f"{label} went to the host and back with its fit, D-mods and damage intact")

    def _send_ship(self, giver, taker, ship, taker_before):
        """(the taker's new row for that ship, None) or (None, why)."""
        known = {s.get("memberId") for s in taker_before.get("ships") or []}
        data, why = giver.poll("gift", memberId=ship.get("memberId"))
        if data is None or not data.get("sent"):
            return None, (f"the {giver.name}'s Partner Exchange did not send {ship.get('shipName')}: "
                          f"{why or 'it says it cannot send right now'}")

        def new_row():
            answer, _ = taker.poll("ships")
            for row in (answer or {}).get("ships") or []:
                if row.get("memberId") not in known and row.get("hullId") == ship.get("hullId"):
                    return row
            return None

        row, _, _ = self._watch(new_row, lambda r: r is not None, SHARE_WAIT,
                                f"{ship.get('shipName')} to reach the {taker.name}")
        if row is None:
            return None, (f"no {ship.get('hullId')} arrived in the {taker.name}'s fleet {SHARE_WAIT:.0f} s after the "
                          f"{giver.name} gave {ship.get('shipName')}")
        return row, None

    def _standing(self):
        """The host's standing with one faction, +REP_STEP and back; the guest's must follow both."""
        name = "standing"
        h, herr = self.host.poll("archon")
        g, gerr = self.guest.poll("archon")
        hr, gr = (h or {}).get("relations"), (g or {}).get("relations")
        if not hr or gr is None:
            return self._check(name, SKIP, "these builds report no faction standings (older than the runner)"
                               if h and g else f"could not read both games: {herr or gerr}")
        faction = next((f for f in REP_FACTIONS if f in hr and f in gr), None) or sorted(hr)[0]
        before = hr[faction]
        target = round(before + REP_STEP if before <= 0.9 else before - REP_STEP, 3)
        read = lambda a: (a.get("relations") or {}).get(faction)  # noqa: E731
        data, why = self.host.poll("rep", factionId=faction, value=target)
        if data is None:
            return self._check(name, SKIP if _missing_verb(why) else FAIL,
                               f"the host would not change its standing with {faction}: {why}")
        seen, took, _ = self._watch(lambda: self._pair(read), lambda v: abs(v["guest"] - target) <= 0.002, REP_WAIT,
                                    f"the guest's standing with {faction} to follow")
        self.host.poll("rep", factionId=faction, value=before)
        back, _, _ = self._watch(lambda: self._pair(read), lambda v: abs(v["guest"] - before) <= 0.002, REP_WAIT,
                                 f"the guest's standing with {faction} to return")
        if seen is None or abs(seen["guest"] - target) > 0.002:
            return self._check(name, FAIL, f"the host set {faction} {before:+.2f} -> {target:+.2f}; the guest still "
                                           f"shows {_val(seen, 'guest')} after {REP_WAIT:.0f} s")
        if back is None or abs(back["guest"] - before) > 0.002:
            return self._check(name, WARN, f"the guest followed {faction} to {target:+.2f} in {took} s but not back to "
                                           f"{before:+.2f} (shows {_val(back, 'guest')})")
        return self._check(name, PASS, f"the host's standing with {faction} went {before:+.2f} -> {target:+.2f} and "
                                       f"back; the guest followed in {took} s")

    def _bounties(self, guest_quests):
        """The host's person bounties appear on the guest's intel screen (Guest's own quests and bounties)."""
        name = "bounties"
        h, why = self.host.poll("intel", filter="bounty", limit=50)
        if h is None:
            return self._check(name, SKIP if _missing_verb(why) else WARN, f"could not read the host's intel: {why}")
        titles = sorted({str(r.get("title")) for r in h.get("intel") or []
                         if str(r.get("title", "")).startswith("Personal Bounty - ")})
        if not titles:
            return self._check(name, SKIP, "the host has no person bounty on its intel screen right now")
        if not guest_quests:
            return self._check(name, SKIP, f"the host has {len(titles)} person bounties, but Guest's own quests and "
                                           "bounties is off, so the guest is not meant to see them")

        def guest_titles():
            g, _ = self.guest.poll("intel", filter="bounty", limit=50)
            return None if g is None else {str(r.get("title")) for r in g.get("intel") or []}

        seen, _, _ = self._watch(guest_titles, lambda s: set(titles) <= s, 10.0, "the host's bounties on the guest")
        missing = [t for t in titles if t not in (seen or set())]
        if missing:
            return self._check(name, FAIL, f"the guest's intel screen lacks {len(missing)} of the host's "
                                           f"{len(titles)} person bounties: " + "; ".join(missing))
        if len(titles) == 1:
            return self._check(name, PASS, f"the host's person bounty is on the guest's intel screen ({titles[0]})")
        return self._check(name, PASS, f"all {len(titles)} of the host's person bounties are on the guest's intel "
                                       f"screen ({titles[0]}, ...)")

    def _missions(self, shared):
        """Shared missions: a vanilla system bounty the host posts (missionseed) shows on the guest's
        intel screen as the host's, and ends there once the host ends it."""
        name = "missions"
        if not shared:
            return self._check(name, SKIP, "Shared missions and bounties is off, so the guest is not meant to see "
                                           "the host's missions")
        h, why = self.host.poll("missionseed", action="add")
        if h is None:
            return self._check(name, SKIP if _missing_verb(why) else WARN,
                               f"the host could not post a system bounty to watch: {why}")
        market = str(h.get("market") or h.get("marketId") or "a market")

        def entries():
            g, _ = self.guest.poll("missions")
            if g is None:
                return None
            return [r for r in g.get("entries") or [] if r.get("class") == "SystemBountyIntel"]

        def live(rows):
            return [r for r in rows or [] if r.get("stage") == "ACTIVE" and not r.get("isEnding")]

        seen, took, _ = self._watch(entries, lambda rows: bool(live(rows)), MISSION_WAIT,
                                    "the host's system bounty on the guest")
        shown = live(seen)
        if not shown:
            self.host.poll("missionseed", action="end")
            return self._check(name, FAIL, f"the host posted a system bounty at {market}, but the guest's intel "
                                           f"screen did not show it within {MISSION_WAIT:.0f} s")
        ids = {r.get("id") for r in shown}
        title = str(shown[0].get("title") or "the bounty")
        ended_by_host, ewhy = self.host.poll("missionseed", action="end")
        if ended_by_host is None:
            return self._check(name, WARN, f"the host's bounty at {market} reached the guest in {took} s ({title}), "
                                           f"but the host could not end it again: {ewhy}")
        gone, took_end, _ = self._watch(entries, lambda rows: not [r for r in live(rows) if r.get("id") in ids],
                                        MISSION_WAIT, "the bounty to end on the guest")
        if [r for r in live(gone) if r.get("id") in ids]:
            return self._check(name, FAIL, f"the host's bounty at {market} reached the guest in {took} s ({title}), "
                                           f"but it was still live there {MISSION_WAIT:.0f} s after the host ended it")
        return self._check(name, PASS, f"the host's system bounty at {market} reached the guest in {took} s "
                                       f"({title}) and ended there {took_end} s after the host ended it")

    # ---- the partner line and arrow (teleport step) -----------------------------------------------

    def _partner_line(self, moment, positions):
        """With the fleets apart ("apart") or side by side ("together"): both games' partner line under
        the link HUD (archon's partnerUi). Apart, it names the partner's location and does not say
        beside you; together, it says beside you. None, and no row, on a build without the line."""
        h, _ = self.host.poll("archon")
        g, _ = self.guest.poll("archon")
        rows = {"host": (h or {}).get("partnerUi"), "guest": (g or {}).get("partnerUi")}
        if not any(rows.values()):
            return None
        problems, seen = [], []
        distance = (positions or {}).get("distance")
        for name, ui in rows.items():
            if not ui:
                problems.append(f"the {name} reports no partner line")
                continue
            line = str(ui.get("hudLine") or "")
            arrow = str(ui.get("arrowLabel") or "")
            seen.append(f"{name}: '{line}'" + (f", arrow '{arrow}'" if arrow else ", no arrow"))
            if not ui.get("live") or not ui.get("located"):
                problems.append(f"the {name}'s partner line is not live and located (live={ui.get('live')}, "
                                f"located={ui.get('located')})")
            elif moment == "apart":
                where = str(ui.get("location") or "")
                if where and where not in line:
                    problems.append(f"the {name}'s line does not name {where}: '{line}'")
                if "beside you" in line:
                    problems.append(f"the {name}'s line says beside you with the fleets "
                                    f"{distance if distance is None else round(distance)} units apart")
            elif "beside you" not in line:
                problems.append(f"the {name}'s line does not say beside you: '{line}'")
            if moment == "together" and arrow:
                problems.append(f"the {name} still shows the partner arrow ('{arrow}') with the fleets side by side")
        label = f"partner line ({moment})"
        if problems:
            return self._check(label, FAIL, "; ".join(problems))
        return self._check(label, PASS, "; ".join(seen) + (" (the shot just before shows it)"))

    # ---- the shared faction (coop.colony.CoopFactionShare) ----------------------------------------

    def _faction_share(self, force):
        """Blueprints, a saved design and a production order cross between the games; then the digests."""
        h, why = self.host.poll("factionshare")
        if h is None:
            if _missing_verb(why):
                return [self._check("shared faction", SKIP, "this build has no shared-faction verbs (older "
                                                            "than the shared colonies and designs work)")]
            return [self._check("shared faction", WARN, f"could not read the host's shared faction: {why}")]
        on = {src: bool(force.get(rule)) for src, rule in FACTION_SOURCES.items()}
        return [self._blueprint_share(on["bp"]), self._design_share(on["design"]),
                self._production_share(on["prod"]), self._faction_digests(on)]

    def _faction(self, bridge, **args):
        data, _ = bridge.poll("factionshare", **args)
        return data

    def _knows(self, bridge, blueprint):
        data = self._faction(bridge, kind="weapon", id=blueprint)
        return None if data is None else bool(data.get("knows"))

    def _blueprint_share(self, shared):
        """The guest learns one weapon blueprint; the host must know it too (or, rule off, must not)."""
        name = "blueprint"
        data, why = self.guest.poll("blueprint", kind="weapon")
        if data is None or not data.get("id"):
            return self._check(name, SKIP if _missing_verb(why) or "already knows" in (why or "") else FAIL,
                               f"the guest could not learn a weapon blueprint: {why}")
        bp = data["id"]
        try:
            if shared:
                seen, took, _ = self._watch(lambda: self._knows(self.host, bp), bool, SHARE_WAIT,
                                            f"the host to learn the {bp} blueprint")
                if not seen:
                    return self._check(name, FAIL, f"the guest learned the {bp} blueprint and the host still does "
                                                   f"not know it {SHARE_WAIT:.0f} s later")
                return self._check(name, PASS, f"the guest learned the {bp} blueprint; the host knew it {took} s "
                                               f"later")
            self._idle(QUIET_WAIT)
            if self._knows(self.host, bp):
                return self._check(name, FAIL, f"coop.sharedBlueprints is off, yet the host learned {bp} from the "
                                               f"guest")
            return self._check(name, PASS, f"the rule is off: the host did not learn the guest's {bp} blueprint")
        finally:
            self._forget_blueprint(bp)

    def _forget_blueprint(self, blueprint):
        """Takes the check's blueprint back off both games. The shared set is a union that a sync never
        shrinks, so each game forgets it, the host first (whose last copy already went out)."""
        for _ in range(2):
            for b in (self.host, self.guest):
                b.poll("blueprint", kind="weapon", id=blueprint, forget=True)
            self._idle(QUIET_WAIT)
            if not self._knows(self.host, blueprint) and not self._knows(self.guest, blueprint):
                return True
        self.console.line(f"      note: the {blueprint} weapon blueprint is still known after the check")
        return False

    def _designs(self, bridge):
        data = self._faction(bridge)
        return None if data is None else list(data.get("designs") or [])

    def _has_design(self, bridge, variant):
        rows = self._designs(bridge)
        return None if rows is None else any(row.split("|")[-1] == variant for row in rows)

    def _design_share(self, shared):
        """The host saves its flagship as a design; the guest must see it, and removing it there must
        reach the host (rule off: the guest must not see it)."""
        name = "saved design"
        data, why = self.host.poll("savedesign")
        if data is None or not data.get("variantId"):
            quiet = _missing_verb(why) or any(t in (why or "") for t in ("no empty design slot", "no flagship"))
            return self._check(name, SKIP if quiet else FAIL, f"the host could not save its flagship as a design: "
                                                              f"{why}")
        variant, hull = data["variantId"], data.get("hull")
        try:
            if not shared:
                self._idle(QUIET_WAIT)
                if self._has_design(self.guest, variant):
                    return self._check(name, FAIL, f"coop.sharedDesigns is off, yet the guest got the host's "
                                                   f"{hull} design")
                return self._check(name, PASS, f"the rule is off: the host's {hull} design stayed on the host")
            seen, took, _ = self._watch(lambda: self._has_design(self.guest, variant), bool, SHARE_WAIT,
                                        f"the host's {hull} design to reach the guest")
            if not seen:
                return self._check(name, FAIL, f"the host saved a {hull} design ({variant}) and the guest's refit "
                                               f"designs still lack it {SHARE_WAIT:.0f} s later")
            gone, why = self.guest.poll("savedesign", remove=variant)
            if gone is None or not gone.get("removed"):
                return self._check(name, FAIL, f"the {hull} design reached the guest in {took} s, but the guest "
                                               f"could not remove it: {why or 'not found there'}")
            still, took_back, _ = self._watch(lambda: self._has_design(self.host, variant), lambda v: v is False,
                                              SHARE_WAIT, f"the guest's removal to reach the host")
            if still is not False:
                return self._check(name, FAIL, f"the guest removed the {hull} design and the host still has it "
                                               f"{SHARE_WAIT:.0f} s later")
            return self._check(name, PASS, f"a {hull} design saved on the host reached the guest in {took} s; "
                                           f"removing it on the guest reached the host in {took_back} s")
        finally:
            for b in (self.host, self.guest):
                if self._has_design(b, variant):
                    b.poll("savedesign", remove=variant)

    def _orders(self, bridge, prefix):
        data = self._faction(bridge)
        if data is None:
            return None
        lines = (data.get("production") or {}).get("orders") or []
        return sum(int(line.rsplit(":", 1)[1]) for line in lines if line.startswith(prefix))

    def _production_share(self, shared):
        """The guest orders one weapon in custom production; the host's book must show it, and cancelling it
        there must reach the guest (rule off: the host's book must stay as it was)."""
        name = "production order"
        data, why = self.guest.poll("production", quantity=1)
        if data is None or not data.get("specId"):
            quiet = _missing_verb(why) or "knows no" in (why or "")
            return self._check(name, SKIP if quiet else FAIL, f"the guest could not place a production order: "
                                                              f"{why}")
        kind, spec, count = data.get("type", "WEAPON"), data["specId"], int(data.get("count") or 0)
        prefix = f"{kind}:{spec}:"
        cancelled = False
        try:
            if not shared:
                self._idle(QUIET_WAIT)
                host_count = self._orders(self.host, prefix)
                if host_count is not None and host_count >= count:
                    return self._check(name, FAIL, f"coop.sharedProduction is off, yet the host's book shows the "
                                                   f"guest's {spec} order")
                return self._check(name, PASS, f"the rule is off: the guest's {spec} order stayed on the guest")
            seen, took, _ = self._watch(lambda: self._orders(self.host, prefix), lambda v: v == count, SHARE_WAIT,
                                        f"the guest's {spec} order to reach the host")
            if seen != count:
                return self._check(name, FAIL, f"the guest ordered {spec} (now {count}) and the host's book shows "
                                               f"{_num(seen)} {SHARE_WAIT:.0f} s later")
            cancel, why = self.host.poll("production", type=kind, specId=spec, quantity=1, cancel=True)
            cancelled = cancel is not None
            if not cancelled:
                return self._check(name, FAIL, f"the order reached the host in {took} s, but the host could not "
                                               f"cancel it: {why}")
            back, took_back, _ = self._watch(lambda: self._orders(self.guest, prefix), lambda v: v == count - 1,
                                             SHARE_WAIT, "the host's cancel to reach the guest")
            if back != count - 1:
                return self._check(name, FAIL, f"the host cancelled the {spec} order and the guest's book still "
                                               f"shows {_num(back)} {SHARE_WAIT:.0f} s later")
            return self._check(name, PASS, f"a {spec} order placed on the guest reached the host in {took} s; "
                                           f"cancelling it on the host reached the guest in {took_back} s")
        finally:
            if not cancelled:
                self.guest.poll("production", type=kind, specId=spec, quantity=1, cancel=True)

    def _faction_digests(self, on):
        """Each shared-faction source in force holds the same state on both games."""
        name = "faction state in step"
        live = [src for src, is_on in on.items() if is_on]
        if not live:
            return self._check(name, SKIP, "every shared-faction rule is off")

        def read():
            h, g = self._faction(self.host), self._faction(self.guest)
            if h is None or g is None:
                return None
            return {src: (((h.get("sources") or {}).get(src) or {}).get("digest"),
                          ((g.get("sources") or {}).get(src) or {}).get("digest")) for src in live}

        seen, took, _ = self._watch(read, lambda v: all(a and a == b for a, b in v.values()), SHARE_WAIT,
                                    "both games' shared faction to match")
        if seen is None:
            return self._check(name, WARN, "could not read both games' shared faction")
        differ = [FACTION_NAMES[src] for src, (a, b) in seen.items() if not a or a != b]
        if differ:
            return self._check(name, FAIL, "the two games hold different " + ", ".join(differ) + " "
                               f"{SHARE_WAIT:.0f} s after the last change")
        return self._check(name, PASS, ", ".join(FACTION_NAMES[src] for src in live) + " match on both games")

    # ---- step: trade ------------------------------------------------------------------------------

    def step_trade(self):
        if not self.campaign_on:
            return self.record("trade", SKIP, "turned off (--no-campaign)")
        why = self._campaign_refusal()
        if why:
            return self.record("trade", SKIP, why)
        for b in self.bridges():
            d, _ = b.poll("dialog")
            if d and d.get("open"):
                return self.record("trade", SKIP, f"a dialog is open in the {b.name.upper()} window "
                                                  f"({d.get('plugin') or 'unknown'}), so no market was opened")
        h, _ = self.host.poll("archon")
        shared = bool(((h or {}).get("inForce") or {}).get("coop.sharedTreasury"))
        docked, why = self._dock(self.guest, None)
        if not docked:
            return self.record("trade", SKIP if _missing_verb(why) else WARN,
                               f"the guest could not dock at a market: {why}")
        market = docked["marketId"]
        self.shot("guest-docked")
        results = [self._listen_in(docked), self._trade_at(self.guest, docked, shared)]
        self.guest.poll("dialog", dismiss=True)
        # The guest's claim on the market is released when its game sees the dialog gone.
        self._idle(2.0)
        host_docked, why = self._dock(self.host, market)
        if host_docked:
            self.shot("host-docked")
            results.append(self._trade_at(self.host, host_docked, shared))
            self.host.poll("dialog", dismiss=True)
        else:
            results.append(self._check("host trade", WARN, f"the host could not dock at "
                                                           f"{docked.get('marketName') or market}: {why}"))
        self.shot("traded")
        return self._record_checks("trade", results, {"market": docked,
                                                       "checks": [c for c in self.checks if c["step"] == "trade"]})

    def _convo(self, bridge, **args):
        data, _ = bridge.poll("convo", **args)
        return data or {}

    def _listen_in(self, docked):
        """The host listens in on the guest's market dialog, suggests an option, and stops."""
        name = "listen in"
        where = docked.get("marketName") or docked["marketId"]
        first, why = self.host.poll("convo")
        if first is None:
            return self._check(name, SKIP if _missing_verb(why) else WARN,
                               f"the host has no convo verb ({why})" if _missing_verb(why)
                               else f"the host did not answer convo: {why}")
        if not first.get("active") or not first.get("ruleOn"):
            return self._check(name, SKIP, "Listen in is off on the host (coop.listenIn, or Archon mode)")
        heard, took, how = self._watch(lambda: self._convo(self.host).get("partner"),
                                       lambda p: bool(p) and p.get("state") != "ENDED", HEAR_WAIT,
                                       "the host to hear of the guest's dialog")
        if not heard or heard.get("state") == "ENDED":
            return self._check(name, FAIL, f"the guest is docked at {where}, but the host never heard of its "
                                           f"dialog ({how})")
        try:
            started = self._convo(self.host, listen=True)
            if started.get("listenResult") not in ("ok", "already"):
                return self._check(name, FAIL, "the host could not start listening: "
                                               f"{started.get('listenResult') or 'no answer'}")
            copy, took, how = self._watch(
                lambda: self._convo(self.host),
                lambda c: bool(c.get("mirrorShown")) and (c.get("mirror") or {}).get("paraCount", 0) > 0,
                COPY_WAIT, "the host's copy of the guest's dialog")
            mirror = (copy or {}).get("mirror") or {}
            if not (copy or {}).get("mirrorShown") or not mirror.get("paraCount"):
                return self._check(name, FAIL, f"the host's copy of the guest's dialog at {where} never filled "
                                               f"(shown={bool((copy or {}).get('mirrorShown'))}, "
                                               f"lines={mirror.get('paraCount', 0)}; {how})")
            own = self._convo(self.guest).get("own") or {}
            self.shot("host-listening")
            if mirror.get("options") != own.get("options"):
                return self._check(name, FAIL, f"the copy shows options {mirror.get('options')}, the guest has "
                                               f"{own.get('options')}")
            if not self._convo(self.guest).get("partnerListening"):
                return self._check(name, FAIL, "the copy is open, but the guest's game does not know the host "
                                               "is listening")
            enabled = [i for i, on in enumerate(mirror.get("enabled") or []) if on]
            if not enabled:
                return self._check(name, WARN, f"the copy followed the guest at {where}, but it has no enabled "
                                               "option to suggest")
            pick = mirror["options"][enabled[0]]
            sent = self._convo(self.host, suggest=enabled[0])
            if not sent.get("suggested"):
                return self._check(name, FAIL, f"the host's copy refused to suggest '{pick}'")
            got, _, how = self._watch(lambda: self._convo(self.guest).get("lastSuggestion"),
                                      lambda s: s == pick, SUGGEST_WAIT, "the suggestion to reach the guest")
            if got != pick:
                return self._check(name, FAIL, f"the host suggested '{pick}', the guest heard "
                                               f"'{got or 'nothing'}' ({how})")
            detail = (f"the host's copy followed the guest at {where} ({mirror.get('paraCount')} lines, "
                      f"{len(mirror.get('options') or [])} options) in {took}s and the suggestion '{pick}' "
                      "reached the guest")
        finally:
            self._convo(self.host, listen=False)
        closed, _, how = self._watch(lambda: self._convo(self.host), lambda c: not c.get("mirrorShown"),
                                     COPY_WAIT, "the host's copy to close")
        if (closed or {}).get("mirrorShown"):
            return self._check(name, FAIL, f"{detail}, but Stop listening left the copy open ({how})")
        return self._check(name, PASS, detail + "; Stop listening closed the copy")

    def _dock(self, bridge, market_id):
        """(the dock answer once the dialog is open, None) or (None, why). Open means open on two polls
        running: the host's interaction gate closes a dock dialog again while the partner still holds a
        claim on that market, and the next ask then opens it again."""
        args = {"jump": True}
        if market_id:
            args["marketId"] = market_id
        state = {"why": "", "jumped": False}

        def check():
            data, why = bridge.poll("dock", **args)
            state["why"] = why or ""
            if data and data.get("jumping"):
                state["jumped"] = True
            if data and data.get("docked") and data.get("already"):
                return data
            if why and _final_dock_refusal(why):
                return {"refused": why}
            return None

        got, how = self.wait(check, DOCK_WAIT, lambda: f"docking the {bridge.name} at a market"
                             + (" (jumping there first)" if state["jumped"] else ""))
        if got and got.get("docked"):
            self.console.line(f"      the {bridge.name} docked at {got.get('marketName') or got.get('marketId')}")
            return got, None
        return None, (got or {}).get("refused") or state["why"] or how

    def _trade_once(self, bridge, quantity, commodity=None):
        """The trade answer, waiting while the guest still waits for the host's stock: (data, why)."""
        args = {"quantity": quantity}
        if commodity:
            args["commodity"] = commodity
        state = {}

        def check():
            data, why = bridge.poll("trade", **args)
            state["why"] = why
            if data is not None:
                return data
            if why and "still waiting" not in why:
                return {"refused": why}
            return None

        got, how = self.wait(check, STOCK_WAIT, lambda: f"the {bridge.name}'s market stock to arrive")
        if got and "refused" not in got:
            return got, None
        return None, (got or {}).get("refused") or state.get("why") or how

    def _stock(self, bridge, market_id):
        """{commodity: quantity} of that market's open shop in that game, or None when it has none."""
        data, _ = bridge.poll("market", marketId=market_id)
        if not data or data.get("stocked") is False:
            return None
        return {i.get("itemId"): i.get("quantity") for i in data.get("items") or [] if i.get("kind") == "COMMODITY"}

    def _trade_at(self, bridge, docked, shared):
        """Buy trade_units at the docked market, then sell them back; the other wallet (and, for the
        guest, the host's shop) must follow both."""
        name = f"{bridge.name} trade"
        other = self.host if bridge is self.guest else self.guest
        market = docked["marketId"]
        where = docked.get("marketName") or market
        wallets = lambda: self._pair(lambda a: a.get("credits"))  # noqa: E731
        start = wallets()
        host_shop = self._stock(self.host, market) if bridge is self.guest else None
        bought, why = self._trade_once(bridge, self.trade_units)
        if bought is None:
            return self._check(name, SKIP if _missing_verb(why) else FAIL,
                               f"the {bridge.name} could not buy at {where}: {why}")
        item, price = bought.get("commodity"), int(bought.get("price") or 0)
        problems = []
        if abs((bought.get("shopBefore") or 0) - self.trade_units - (bought.get("shopAfter") or 0)) > 0.01:
            problems.append(f"its own shop went {bought.get('shopBefore')} -> {bought.get('shopAfter')}")
        problems += self._follow(bridge, other, start, -price, shared, "the buy")
        host_seen = []
        if host_shop is not None and item in host_shop:
            host_seen.append(host_shop[item])
            got, _, _ = self._watch(lambda: self._stock(self.host, market),
                                    lambda s: s.get(item) == host_shop[item] - self.trade_units, SHARE_WAIT,
                                    f"the host's {item} at {where} to drop")
            host_seen.append((got or {}).get(item))
            if (got or {}).get(item) != host_shop[item] - self.trade_units:
                problems.append(f"the host's shop still has {(got or {}).get(item)} {item} after the guest bought "
                                f"{self.trade_units} (expected {host_shop[item] - self.trade_units})")
        mid = wallets() or start
        sold, swhy = self._trade_once(bridge, -self.trade_units, item)
        if sold is None:
            return self._check(name, WARN if not problems else FAIL,
                               "; ".join(problems + [f"bought {self.trade_units} {item} for {price}, but could not sell "
                                                     f"them back: {swhy}"]))
        refund = int(sold.get("price") or 0)
        problems += self._follow(bridge, other, mid, refund, shared, "the sale")
        if len(host_seen) == 2:
            got, _, _ = self._watch(lambda: self._stock(self.host, market),
                                    lambda s: s.get(item) == host_shop[item], SHARE_WAIT,
                                    f"the host's {item} at {where} to return")
            host_seen.append((got or {}).get(item))
            if (got or {}).get(item) != host_shop[item]:
                problems.append(f"the host's shop has {(got or {}).get(item)} {item} after the guest sold them back "
                                f"(expected {host_shop[item]})")
        text = f"bought {self.trade_units} {item} at {where} for {price} and sold them back for {refund}"
        if host_seen:
            text += "; the host's shop went " + " -> ".join(str(v) for v in host_seen)
        text += (f"; the {other.name}'s wallet followed both" if shared
                 else f"; separate wallets, the {other.name}'s stayed put")
        if problems:
            return self._check(name, FAIL, f"{text}, but " + "; ".join(problems))
        return self._check(name, PASS, text)

    def _follow(self, bridge, other, start, delta, shared, what):
        """Problems with both wallets after `delta` credits in `bridge`'s game (and in the other's if shared)."""
        if start is None:
            return ["could not read both wallets"]
        want = {bridge.name: start[bridge.name] + delta, other.name: start[other.name] + (delta if shared else 0)}
        if shared:
            seen, _, _ = self._watch(lambda: self._pair(lambda a: a.get("credits")), lambda v: _all_near(v, want, 1),
                                     SHARE_WAIT, f"the {other.name}'s wallet to follow {what}")
        else:
            self._idle(QUIET_WAIT)
            seen = self._pair(lambda a: a.get("credits"))
        if seen is not None and _all_near(seen, want, 1):
            return []
        return [f"after {what} ({delta:+} credits) the wallets read host {_val(seen, 'host')}, guest "
                f"{_val(seen, 'guest')} (expected {want['host']} / {want['guest']})"]

    # ---- step: save -------------------------------------------------------------------------------

    def step_save(self):
        data, why = self.host.poll("save")
        if data is None:
            if _missing_verb(why):
                return self.record("save", SKIP, f"this build cannot save from the bridge: {why}")
            return self.record("save", WARN, f"the host did not save: {why}")
        self.facts["saved"] = True
        self._idle(SAVE_SETTLE)
        problems, evidence, summary = self._session_view()
        self.shot("saved")
        if problems:
            return self.record("save", FAIL, "after the host's save: " + "; ".join(problems), evidence)
        return self.record("save", PASS, f"the host saved; {SAVE_SETTLE:.0f} s later both games are still in one "
                                         f"session ({summary}). The guest's paired autosave is looked for in its log "
                                         "at the end", evidence)

    def _paired_save(self, folder):
        """After a save this run: the check row for the guest's paired autosave, from its collected log."""
        if not self.facts.get("saved"):
            return None
        path = os.path.join(folder or "", "guest", "starsector.log")
        try:
            with open(path, encoding="utf-8", errors="replace") as handle:
                text = handle.read()
        except OSError:
            return self._check("guest paired save", SKIP, "the guest's log was not collected")
        if PAIRED_SAVE_LINE in text:
            return self._check("guest paired save", PASS, f"the guest's log says '{PAIRED_SAVE_LINE}'")
        return self._check("guest paired save", FAIL, f"the host saved, but the guest's log has no "
                                                      f"'{PAIRED_SAVE_LINE}' line")


def _all_near(values, want, tol):
    return all(abs((values.get(k) or 0) - v) <= tol + 1e-9 for k, v in want.items())


def _val(values, key):
    return "?" if not values else values.get(key, "?")


def _fit_diff(a, b):
    """The fit fields of two `ships` rows that differ; hull damage within 2% counts as the same."""
    if not b:
        return []
    out = [k for k in SHIP_FIT if a.get(k) != b.get(k)]
    if abs((a.get("hullFraction") or 0) - (b.get("hullFraction") or 0)) > 0.02:
        out.append("hull damage")
    return out


def _num(value):
    return "?" if value is None else value


def _missing_verb(why):
    return bool(why) and ("unknown command" in why or "is not allowed here" in why)


def _final_dock_refusal(why):
    """A dock refusal that asking again will not change."""
    return _missing_verb(why) or any(text in why for text in (
        "no market", "hostile", "not an open market", "has no", "no planet or station", "is in "))
