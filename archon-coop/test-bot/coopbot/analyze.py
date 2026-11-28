"""Grading a session from files only: the two self-test timelines and the two starsector.log files.

Every check returns pass, fail or "not seen" (the recording has nothing to judge it by, for example
Follow Partner was never switched on). Times are epoch milliseconds from each copy's own clock, which
is the same clock when both copies run on one machine.
"""

import math
import re

from coopbot import logscan

PASS, FAIL, NOT_SEEN = "pass", "fail", "not seen"

COVERED = ["coop.sharedTreasury", "coop.sharedXp", "coop.sharedStoryPoints", "coop.freeRespec", "coop.allyRecovery"]
RULES = ["coop.archonMode"] + COVERED + ["coop.jointCommand"]

SYNC_MS = 25_000          # one 15 s treasury write plus frame and sampling slack
RULE_MS = 20_000
MISMATCH_MS = 20_000      # a difference that lasts longer than this is a failure, not a sync in flight
FOLLOW_LIMIT = 700        # Follow distance default 250 plus room for the host pulling away

# Log lines that are a test plan row's own evidence (row, label, pattern, which side).
EVIDENCE = [
    (5, "storage fee refunded on the guest", r"refunded this side's storage fee", "guest"),
    (12, "partner officer XP", r"Coop partner officer XP: .*gained", "guest"),
    (13, "ship recovery", r"Coop recovery: (recovered|left|the )", "either"),
    (17, "free respec", r"Coop free respec: gave back", "either"),
    (18, "gift", r"Coop gift (received|ship)", "either"),
    (19, "mirrored fit", r"FLEET_REFIT", "either"),
    (9, "partner fleet pulled into a battle", r"Coop ally mirror pulled into a battle", "either"),
    (10, "partner flagship", r"Coop (deployed the partner's flagship|partner flagship)", "either"),
    (11, "joint order", r"Coop joint order ", "either"),
    (20, "partner's tactical map", r"Coop joint map opened", "either"),
    (21, "Nexerelin pass on the guest", r"Coop guest Nexerelin pass removed", "guest"),
    (24, "second NPC fleet put back out", r"Coop put mirror .* back out", "guest"),
    (25, "Nexerelin support off warning", r"Nexerelin is enabled but", "host"),
    (26, "second first-session merge refused", r"refused a second first-session merge", "host"),
    (27, "caught up after a reload", r"Coop .*: caught up by", "either"),
    (29, "officer shares sent", r"sent shares for \d+ partner officer", "either"),
    (29, "officer XP from the partner's battle", r"gained .* XP in the partner's battle", "either"),
    (30, "stale recovery offer dropped", r"dropped \d+ unanswered ship", "either"),
    (31, "storage fee refunded on the guest", r"refunded this side's storage fee", "guest"),
]

# Log lines that are a row's own failure (row, label, pattern, which side).
FAIL_EVIDENCE = [
    (11, "an order was refused", r"\brefused\b.*\border|\border\b.*\brefused\b", "either"),
    (22, "reconnect refused over the content fingerprint", r"fingerprint mismatch|COOP-MODS", "either"),
    (23, "host refused the guest's market owner", r"Coop refused guest market owner", "host"),
]


def result(name, rows, status, detail="", evidence=None):
    return {"name": name, "rows": rows, "status": status, "detail": detail, "evidence": evidence or []}


def _get(sample, *path, default=None):
    value = sample
    for key in path:
        if not isinstance(value, dict):
            return default
        value = value.get(key)
    return default if value is None else value


def _rule(sample, key):
    return bool(_get(sample, "inForce", key, default=False))


def aligned(host, guest, within=3000):
    """[(host sample, guest sample)] in session, paired by nearest time."""
    pairs = []
    guest_samples = guest.session_samples()
    j = 0
    for h in host.session_samples():
        while j + 1 < len(guest_samples) and abs(guest_samples[j + 1]["t"] - h["t"]) <= abs(guest_samples[j]["t"] - h["t"]):
            j += 1
        if guest_samples and abs(guest_samples[j]["t"] - h["t"]) <= within:
            pairs.append((h, guest_samples[j]))
    return pairs


def _credits_equal(a, b):
    # The wallet is a float; the mod compares whole credits rounded down, and older recordings
    # rounded to nearest, so a fraction left by a percentage loss can show as one credit apart.
    return a == b or (a is not None and b is not None and abs(a - b) <= 1)


def mismatch_runs(pairs, value, limit_ms=MISMATCH_MS, same=None):
    """Stretches where value(h) != value(g) longer than limit_ms: [(start, end, h value, g value)]."""
    same = same or (lambda a, b: a == b)
    runs, start, last = [], None, None
    for h, g in pairs:
        if not same(value(h), value(g)):
            if start is None:
                start = (h, g)
            last = (h, g)
        else:
            if start is not None and last[0]["t"] - start[0]["t"] > limit_ms:
                runs.append((start[0]["t"], last[0]["t"], value(last[0]), value(last[1])))
            start = None
    if start is not None and last[0]["t"] - start[0]["t"] > limit_ms:
        runs.append((start[0]["t"], last[0]["t"], value(last[0]), value(last[1])))
    return runs


def _clock(t, origin):
    return f"{(t - origin) / 1000:.0f}s"


def _value_before(timeline, t, key_path):
    before = [s for s in timeline.samples if s["t"] <= t]
    return _get(before[-1], *key_path) if before else None


def _change_after(timeline, t, key_path, base, expected, within=SYNC_MS):
    """(delta, ms) of the first sample after t whose value moved from base, or (None, None)."""
    for sample in timeline.samples:
        if sample["t"] <= t or sample["t"] > t + within:
            continue
        value = _get(sample, *key_path)
        if value is not None and base is not None and value != base:
            delta = value - base
            # Wait for the full amount if the first move is a partial one (another sync is coming).
            if abs(delta - expected) <= 1 or sample["t"] > t + within - 3000:
                return delta, sample["t"] - t
    last = [s for s in timeline.samples if t < s["t"] <= t + within]
    if last and base is not None and _get(last[-1], *key_path) is not None:
        delta = _get(last[-1], *key_path) - base
        return (delta, last[-1]["t"] - t) if delta else (None, None)
    return None, None


# ---- checks -------------------------------------------------------------------------------------

def check_session(host, guest):
    hs, gs = host.session_samples(), guest.session_samples()
    if not hs or not gs:
        return result("session", ["setup"], FAIL, f"live-session samples: host {len(hs)}, guest {len(gs)}. "
                      "Did the lobby start, and did both copies run with -Dcoop.selftest?")
    roles = (host.role, guest.role)
    ids = ({s.get("sessionId") for s in hs} - {""}, {s.get("sessionId") for s in gs} - {""})
    overlap = min(host.end, guest.end) - max(hs[0]["t"], gs[0]["t"])
    problems = []
    if roles != ("HOST", "GUEST"):
        problems.append(f"roles {roles}")
    if not ids[0] & ids[1]:
        problems.append(f"session ids differ {sorted(ids[0])} vs {sorted(ids[1])}")
    if overlap <= 0:
        problems.append("the two recordings do not overlap in time")
    return result("session", ["setup"], FAIL if problems else PASS,
                  "; ".join(problems) or f"one session, {overlap / 60000:.1f} min recorded on both")


def check_rules(host, guest):
    origin = host.start
    checked, failures, changes = 0, [], []
    for key in RULES:
        previous = None
        for sample in host.session_samples():
            value = _rule(sample, key)
            if previous is not None and value != previous:
                checked += 1
                changes.append(sample["t"])
                reached = any(_rule(g, key) == value for g in guest.samples if sample["t"] <= g["t"] <= sample["t"] + RULE_MS)
                if not reached:
                    failures.append(f"{key} -> {value} at {_clock(sample['t'], origin)} never reached the guest")
            previous = value
    archon = [s for s in host.session_samples() if _rule(s, "coop.archonMode")]
    if archon:
        # Each rule under Archon mode has its own switch (on by default), so a rule can be off with
        # Archon mode on. What must hold is that the guest reads every rule the way the host does.
        settled = [(h, g) for h, g in aligned(host, guest) if _rule(h, "coop.archonMode")
                   and g["t"] >= archon[0]["t"] + RULE_MS
                   and not any(0 <= h["t"] - c < RULE_MS for c in changes)]
        differ = sorted({k for h, g in settled for k in COVERED if _rule(g, k) != _rule(h, k)})
        if differ:
            failures.append("with Archon mode on, the guest reads these rules unlike the host: " + ", ".join(differ))
        joint = sorted({f"{h.get('jointMode')} vs {g.get('jointMode')}" for h, g in settled
                        if h.get("jointMode") != g.get("jointMode")})
        if joint:
            failures.append("joint mode under Archon mode, host vs guest: " + "; ".join(joint))
        checked += 1
    if not checked:
        return result("rules", [15], NOT_SEEN, "no rule changed on the host during the recording")
    return result("rules", [15], FAIL if failures else PASS,
                  "; ".join(failures) or f"{checked} rule change(s) reached the guest within {RULE_MS // 1000}s")


def _shared_pairs(host, guest, key):
    return [(h, g) for h, g in aligned(host, guest) if _rule(h, key) and _rule(g, key)]


def check_treasury(host, guest):
    pairs = _shared_pairs(host, guest, "coop.sharedTreasury")
    details, failed = [], False
    if len(pairs) >= 5:
        runs = mismatch_runs(pairs, lambda s: s.get("credits"), same=_credits_equal)
        for start, end, hv, gv in runs:
            failed = True
            details.append(f"wallets differed for {(end - start) / 1000:.0f}s from {_clock(start, host.start)} "
                           f"(host {hv}, guest {gv})")
        if not runs:
            details.append(f"wallets matched across {len(pairs)} paired samples")
    for side, other, step, amount in ((host, guest, "host-credits", 1234), (guest, host, "guest-credits", -567)):
        mark = side.mark(step)
        if not mark or not mark.get("ok"):
            if mark:
                details.append(f"step {step} failed in the game: {mark.get('detail')}")
                failed = True
            continue
        base = _value_before(other, mark["t"], ("credits",))
        delta, ms = _change_after(other, mark["t"], ("credits",), base, amount)
        if delta is not None and abs(delta - amount) <= 1:
            details.append(f"{step}: {amount:+} reached the other copy in {ms / 1000:.0f}s")
        else:
            failed = True
            details.append(f"{step}: the other copy moved {delta if delta is not None else 0:+} "
                           f"instead of {amount:+} within {SYNC_MS // 1000}s")
    if not details:
        return result("treasury", [2, 3], NOT_SEEN, "shared treasury was never on in both copies")
    return result("treasury", [2, 3], FAIL if failed else PASS, "; ".join(details))


def _exact_step(host, guest, steps, key_path, label):
    details, failed = [], False
    for side, other, step, amount in steps:
        mark = side.mark(step)
        if not mark:
            continue
        if not mark.get("ok"):
            details.append(f"step {step} failed in the game: {mark.get('detail')}")
            failed = True
            continue
        base = _value_before(other, mark["t"], key_path)
        delta, ms = _change_after(other, mark["t"], key_path, base, amount)
        if delta == amount:
            details.append(f"{step}: {amount:+} {label} reached the other copy in {ms / 1000:.0f}s")
        else:
            failed = True
            what = "nothing" if delta is None else f"{delta:+}"
            details.append(f"{step}: the other copy got {what} instead of {amount:+} {label}")
    return details, failed


def check_xp(host, guest):
    pairs = _shared_pairs(host, guest, "coop.sharedXp")
    details, failed = [], False
    if len(pairs) >= 5:
        runs = mismatch_runs(pairs, lambda s: _get(s, "stats", "level"), limit_ms=30_000)
        for start, end, hv, gv in runs:
            failed = True
            details.append(f"levels differed for {(end - start) / 1000:.0f}s (host {hv}, guest {gv})")
        if not runs:
            details.append(f"levels matched across {len(pairs)} paired samples")
    more, bad = _exact_step(host, guest, [(host, guest, "host-xp", 1500), (guest, host, "guest-xp", 1500)],
                            ("stats", "xp"), "XP")
    details += more
    failed |= bad
    if not details:
        return result("xp", [6, 7], NOT_SEEN, "shared experience was never on in both copies")
    return result("xp", [6, 7], FAIL if failed else PASS, "; ".join(details))


def check_storypoints(host, guest):
    pairs = _shared_pairs(host, guest, "coop.sharedStoryPoints")
    details, failed = [], False
    if len(pairs) >= 5:
        runs = mismatch_runs(pairs, lambda s: _get(s, "stats", "storyPoints"), limit_ms=30_000)
        for start, end, hv, gv in runs:
            failed = True
            details.append(f"pools differed for {(end - start) / 1000:.0f}s (host {hv}, guest {gv})")
        if not runs:
            details.append(f"pools matched across {len(pairs)} paired samples")
    more, bad = _exact_step(host, guest, [(host, guest, "host-storypoint", 1), (guest, host, "guest-storypoint", -1)],
                            ("stats", "storyPoints"), "story point")
    details += more
    failed |= bad
    if not details:
        return result("storypoints", [16], NOT_SEEN, "shared story points were never on in both copies")
    return result("storypoints", [16], FAIL if failed else PASS, "; ".join(details))


def _active(sample, ability):
    return bool(_get(sample, "abilities", ability, "activeOrInProgress", default=False)
                or _get(sample, "abilities", ability, "active", default=False))


def _pos(sample):
    return sample.get("loc"), float(sample.get("x", 0)), float(sample.get("y", 0))


def check_follow(host, guest):
    """Row 8: whichever copy has Follow Partner on (usually the guest) stays close to the other."""
    pairs = aligned(host, guest)
    outcomes = []
    for name, follower, leader in (("guest", 1, 0), ("host", 0, 1)):
        on = [(p[follower], p[leader]) for p in pairs if _active(p[follower], "coop_follow")]
        if len(on) < 5:
            continue
        same = [(f, l) for f, l in on if f.get("loc") == l.get("loc")]
        moved = sum(math.hypot(_pos(b[1])[1] - _pos(a[1])[1], _pos(b[1])[2] - _pos(a[1])[2])
                    for a, b in zip(same, same[1:]))
        gaps = sorted(math.hypot(_pos(f)[1] - _pos(l)[1], _pos(f)[2] - _pos(l)[2]) for f, l in same[3:])
        leader_name = "host" if name == "guest" else "guest"
        if moved < 300 or not gaps:
            outcomes.append((NOT_SEEN, f"{name} had Follow Partner on, but the {leader_name} only moved {moved:.0f} units"))
            continue
        p90 = gaps[int(len(gaps) * 0.9) - 1] if len(gaps) >= 10 else gaps[-1]
        other_location = len(on) - len(same)
        detail = (f"{name} followed: the {leader_name} flew {moved:.0f} units; the {name} stayed within {p90:.0f} "
                  f"units 90% of the time (median {gaps[len(gaps) // 2]:.0f})"
                  + (f"; {other_location} sample(s) in a different location" if other_location else ""))
        outcomes.append((PASS if p90 <= FOLLOW_LIMIT and other_location <= 3 else FAIL, detail))
    if not outcomes:
        return result("follow", [8], NOT_SEEN, "Follow Partner was not on long enough on either copy to judge")
    judged = [o for o in outcomes if o[0] != NOT_SEEN]
    status = FAIL if any(o[0] == FAIL for o in judged) else PASS if judged else NOT_SEEN
    return result("follow", [8], status, "; ".join(d for _s, d in outcomes))


def _fit(ship):
    return (ship.get("hullId"), tuple(sorted(ship.get("hullmods") or [])), tuple(sorted(ship.get("dmods") or [])),
            tuple(sorted((ship.get("weapons") or {}).items())), tuple(ship.get("wings") or []))


def _snapshots(timeline, key="ships"):
    return [(s["t"], s.get(key)) for s in timeline.samples if isinstance(s.get(key), list)]


def check_exchange(host, guest):
    details, failed = [], False
    for side, other, step in ((host, guest, "host-gift-supplies"), (guest, host, "guest-gift-supplies")):
        mark = side.mark(step)
        if not mark:
            continue
        if not mark.get("ok"):
            failed = True
            details.append(f"step {step} failed in the game: {mark.get('detail')}")
            continue
        base = _value_before(other, mark["t"], ("supplies",))
        delta, ms = _change_after(other, mark["t"], ("supplies",), base, 10, within=30_000)
        if delta is not None and delta >= 10:
            details.append(f"{step}: 10 supplies arrived in {ms / 1000:.0f}s")
        else:
            failed = True
            details.append(f"{step}: the supplies did not arrive within 30s")
    for giver, taker in ((host, guest), (guest, host)):
        given = _snapshots(giver)
        taken = _snapshots(taker)
        for (t0, before), (t1, after) in zip(given, given[1:]):
            gone = {s["memberId"]: s for s in before} .keys() - {s["memberId"] for s in after}
            for member_id in gone:
                ship = next(s for s in before if s["memberId"] == member_id)
                arrivals = []
                for (u0, tb), (u1, ta) in zip(taken, taken[1:]):
                    if u1 < t0 - 5000 or u0 > t1 + 60_000:
                        continue
                    new_ids = {s["memberId"] for s in ta} - {s["memberId"] for s in tb}
                    arrivals += [s for s in ta if s["memberId"] in new_ids and s.get("hullId") == ship.get("hullId")]
                if not arrivals:
                    continue  # sold or lost, not given: nothing on the other side to compare
                arrived = arrivals[0]
                same = _fit(arrived)[:4] == _fit(ship)[:4]
                damage = abs(float(arrived.get("hullFraction", 1)) - float(ship.get("hullFraction", 1))) <= 0.02
                officer = not arrived.get("officer")
                ok = same and damage and officer
                failed |= not ok
                details.append(f"ship gift {ship.get('hullId')}: " + ("same fit, D-mods and damage, no officer" if ok else
                               f"fit same={same}, damage same={damage}, officer left behind={officer}"))
    if not details:
        return result("exchange", [18], NOT_SEEN, "no gift seen in the recording")
    return result("exchange", [18], FAIL if failed else PASS, "; ".join(details))


def check_loadout(host, guest):
    partner = [(t, ships) for t, ships in _snapshots(host, "partnerShips") if ships]
    own = _snapshots(guest)
    if not partner or not own:
        return result("loadout", [19], NOT_SEEN, "the host never recorded the partner's mirrored ships "
                      "(Fight Alongside off on the guest?)")
    mismatched, compared = [], 0
    previous_bad = False
    for t, mirror in partner:
        earlier = [(u, ships) for u, ships in own if t - 45_000 <= u <= t - 2000]
        if not earlier:
            continue
        _u, ships = earlier[-1]
        want = sorted((s.get("hullId"), tuple(sorted(s.get("hullmods") or []))) for s in ships)
        have = sorted((s.get("hullId"), tuple(sorted(s.get("hullmods") or []))) for s in mirror)
        compared += 1
        bad = want != have
        if bad and previous_bad:
            missing = [w for w in want if w not in have][:3]
            mismatched.append(f"at {_clock(t, host.start)} the host's copy lacks {missing}")
        previous_bad = bad
    refit = guest.mark("guest-refit")
    detail = []
    if refit and refit.get("ok"):
        added = re.search(r'"hullId":"([^"]+)"', refit.get("detail", ""))
        hull = added.group(1) if added else None
        mod = "reinforcedhull"

        def carrying(mirror):
            return sum(1 for s in mirror if mod in (s.get("hullmods") or []) and (hull is None or s.get("hullId") == hull))
        before = [carrying(mirror) for t, mirror in partner if t <= refit["t"]]
        after = [carrying(mirror) for t, mirror in partner if refit["t"] < t <= refit["t"] + 75_000]
        seen = bool(after) and max(after) > (before[-1] if before else 0)
        detail.append(f"scripted refit on the guest's {hull or 'ship'}: "
                      + ("seen on the host" if seen else "never seen on the host"))
        if not seen:
            mismatched.append("the scripted refit never reached the host")
    if not compared and not detail:
        return result("loadout", [19], NOT_SEEN, "no overlapping fleet snapshots to compare")
    detail.insert(0, f"{compared} comparison(s) of the guest's fits with the host's copy")
    return result("loadout", [19], FAIL if mismatched else PASS, "; ".join(detail + mismatched))


def _battles(timeline):
    out = {}
    for row in timeline.battles:
        out.setdefault(row.get("battle"), []).append(row)
    return [sorted(rows, key=lambda r: r["t"]) for rows in out.values()]


def _ships_snapshot(timeline, t, after, within):
    """The own-fleet ship list nearest t: the last at or before t, or the first after (within ms)."""
    rows = [(s["t"], s.get("ships")) for s in timeline.samples if isinstance(s.get("ships"), list)]
    if after:
        rows = [r for r in rows if t < r[0] <= t + within]
        return rows[0] if rows else (None, None)
    rows = [r for r in rows if t - within <= r[0] <= t]
    return rows[-1] if rows else (None, None)


def _battle_losses(fighter, partner, who, start, end):
    """(detail or None, mirror_behind): ships the fighter came out of a battle without.

    A ship can leave a fleet in a battle the vanilla way (destroyed and not recovered, which a retreat
    makes certain), so a loss alone is a note, not a failure. What fails is the host's copy of the
    guest's fleet still listing more ships than the guest has, 20 s or more after the battle.
    """
    before_n = _value_before(fighter, start, ("fleetSize",))
    after_rows = [s for s in fighter.samples if end < s["t"] <= end + 60_000 and s.get("fleetSize") is not None]
    if before_n is None or not after_rows:
        return None, False
    after_n = after_rows[0]["fleetSize"]
    if after_n >= before_n:
        return None, False
    _t0, ships_before = _ships_snapshot(fighter, start, after=False, within=120_000)
    t1, ships_after = _ships_snapshot(fighter, end, after=True, within=120_000)
    names = ""
    if ships_before and ships_after is not None:
        left = {sh.get("memberId") for sh in ships_after}
        gone = [sh.get("hullId") or "?" for sh in ships_before if sh.get("memberId") not in left]
        names = f" (lost: {', '.join(gone)})" if gone else ""
    detail = (f"  the {who} came out with {before_n - after_n} ship(s) fewer{names}. Destroyed and not"
              f" recovered is vanilla, and certain after a retreat")
    behind = False
    if who == "guest" and t1 is not None:
        copies = [(s["t"], s.get("partnerShips")) for s in partner.samples
                  if isinstance(s.get("partnerShips"), list) and s["t"] >= end + 20_000]
        if copies:
            n = len(copies[0][1])
            behind = n > after_n
            detail += (f"; the host's copy of the guest's fleet shows {n} ship(s)"
                       + (": STILL HAS THE LOST SHIP" if behind else ", which matches"))
    return detail, behind


def check_battles(host, guest):
    details, failed, seen = [], False, 0
    for fighter, partner, who in ((host, guest, "host"), (guest, host, "guest")):
        for rows in _battles(fighter):
            seen += 1
            start, end = rows[0]["t"], rows[-1]["t"]
            allies = max(r.get("allies", 0) for r in rows)
            p = partner.at(start, within=10_000)
            f = fighter.at(start - 4000, within=15_000)
            alongside = bool(p and _active(p, "coop_ally"))
            close = bool(p and f and p.get("loc") == f.get("loc")
                         and math.hypot(_pos(p)[1] - _pos(f)[1], _pos(p)[2] - _pos(f)[2]) < 1500)
            label = f"{who}'s battle at {_clock(start, host.start)} ({(end - start) / 1000:.0f}s)"
            if alongside and close:
                ok = allies > 0
                details.append(f"{label}: partner alongside and close, {allies} allied ship(s) on the field (check 9)")
            elif p:
                ok = allies == 0
                why = "partner too far away" if alongside else "partner's Fight Alongside off"
                details.append(f"{label}: {why}, {allies} allied ship(s) (check 14)")
            else:
                ok = True
                details.append(f"{label}: no partner sample at the time")
            failed |= not ok
            before_f = _value_before(fighter, start, ("stats", "xp"))
            before_p = _value_before(partner, start, ("stats", "xp"))
            after_f = _value_before(fighter, end + 60_000, ("stats", "xp"))
            after_p = _value_before(partner, end + 60_000, ("stats", "xp"))
            if None not in (before_f, before_p, after_f, after_p) and after_f > before_f:
                gained_f, gained_p = after_f - before_f, after_p - before_p
                shared = bool(f and _rule(f, "coop.sharedXp"))
                if shared:
                    same = abs(gained_f - gained_p) <= max(2, 0.01 * gained_f)
                    failed |= not same
                    details.append(f"  XP: fighter +{gained_f}, partner +{gained_p} with shared XP on (check 7)"
                                   + ("" if same else ": NOT the same"))
                else:
                    details.append(f"  XP: fighter +{gained_f}, partner +{gained_p} (shared XP off)")
            if any(r.get("deploymentDialog") for r in rows):
                details.append("  the deployment screen was up during the battle")
            loss, mirror_behind = _battle_losses(fighter, partner, who, start, end)
            if loss:
                details.append(loss)
            failed |= mirror_behind
    if not seen:
        return result("battles", [7, 9, 14], NOT_SEEN, "no battle recorded")
    return result("battles", [7, 9, 14], FAIL if failed else PASS, "; ".join(details))


def market_differences(host, guest, translated=None):
    """[(marketId, what differs)] between two {marketId: row} maps. translated: {host id: guest id}."""
    translated = translated or {}
    out = []
    guest_by_host_id = dict(guest)
    for wire, local in translated.items():
        if local in guest:
            guest_by_host_id[wire] = guest[local]
    used = set()
    for market_id, row in sorted(host.items()):
        other = guest_by_host_id.get(market_id)
        if other is None:
            out.append((market_id, f"missing on the guest ({row.get('name')})"))
            continue
        used.add(other.get("marketId"))
        if row.get("factionId") != other.get("factionId"):
            out.append((market_id, f"owner {row.get('factionId')} vs {other.get('factionId')}"))
        if row.get("size") != other.get("size"):
            out.append((market_id, f"size {row.get('size')} vs {other.get('size')}"))
    for market_id, row in sorted(guest.items()):
        if market_id not in host and market_id not in used and market_id not in translated.values():
            out.append((market_id, f"only on the guest ({row.get('name')})"))
    return out


def check_markets(host, guest):
    if not host.markets or not guest.markets:
        return result("markets", ["21-23 (base)"], NOT_SEEN, "no market snapshot from one of the copies")
    h = {m.get("marketId"): m for m in host.markets.get("markets") or []}
    g = {m.get("marketId"): m for m in guest.markets.get("markets") or []}
    translated = guest.markets.get("baseMarketIds") or {}
    diffs = market_differences(h, g, translated if isinstance(translated, dict) else {})
    gap = abs((host.markets.get("t") or 0) - (guest.markets.get("t") or 0)) / 1000
    detail = (f"{len(h)} markets compared, snapshots {gap:.0f}s apart; " +
              ("all owners and sizes match" if not diffs else
               "; ".join(f"{m}: {why}" for m, why in diffs[:8]) + (f" (+{len(diffs) - 8} more)" if len(diffs) > 8 else "")))
    return result("markets", ["21-23 (base)"], FAIL if diffs else PASS, detail)


def check_script(host, guest):
    if host.mode != "script" and guest.mode != "script":
        return result("script", ["-"], NOT_SEEN, "recorded with -Dcoop.selftest=record (no scripted steps)")
    failed = [f"{side}: {m.get('step')}: {m.get('detail')}" for side, t in (("host", host), ("guest", guest))
              for m in t.marks if not m.get("ok")]
    done = [t.mark(step) for t, step in ((host, "host-done"), (guest, "guest-done"))]
    missing = [name for name, m in zip(("host", "guest"), done) if m is None]
    detail = f"{len(host.marks)} host and {len(guest.marks)} guest steps"
    if missing:
        detail += "; did not finish on " + ", ".join(missing) + " (the game was closed early?)"
    if failed:
        detail += "; failed: " + "; ".join(failed[:6])
    return result("script", ["-"], FAIL if failed or missing else PASS, detail)


def check_logs(host_lines, guest_lines):
    out = []
    logs = (("host", host_lines, guest_lines), ("guest", guest_lines, host_lines))
    for name, lines, other in logs:
        if lines is None:
            out.append(result(f"{name} log", ["-"], NOT_SEEN, "log not found"))
            continue
        left = [line for line in (other or []) + lines if logscan.LEFT_ON_PURPOSE.search(line)]
        summary = logscan.summarize(lines, allow=("peer-disconnected", "link-died") if left else ())
        counts = summary["problemCounts"]
        evidence = [p["line"][:240] for p in summary["problems"][:8]]
        detail = ", ".join(f"{k} x{v}" for k, v in counts.items()) or f"{summary['lines']} lines, nothing alarming"
        if left:
            detail += "; a player left on purpose, so the disconnect after it is expected"
        out.append(result(f"{name} log", ["-"], FAIL if counts else PASS, detail, evidence))
    return out


def evidence(host_lines, guest_lines, table=None):
    """{row: [(label, side, count, first matching line)]} for the rows with log evidence."""
    out = {}
    for row, label, pattern, side in (EVIDENCE if table is None else table):
        regex = re.compile(pattern)
        for name, lines in (("host", host_lines), ("guest", guest_lines)):
            if lines is None or (side not in ("either", name)):
                continue
            hits = [line for line in lines if regex.search(line)]
            if hits:
                out.setdefault(row, []).append((label, name, len(hits), hits[0].strip()[:240]))
    return out


def check_reload(host_runs):
    """Row 4: after a save, quit and reload, the wallet is what it was (no second first-session merge).

    host_runs: the host's runs oldest first (selftest.load_all). Compares the last shared-treasury
    sample of one run with the wallet 30-60 s into the next run's session.
    """
    details, failed = [], False
    for before, after in zip(host_runs, host_runs[1:]):
        last = [s for s in before.session_samples() if _rule(s, "coop.sharedTreasury")]
        first = after.session_samples()
        if not last or not first:
            continue
        opening = after.samples[0] if after.samples else {}
        if _get(opening, "persistent", "coop.sharedTreasury.seeded") in (None, "", "null"):
            continue  # a new campaign (or a save from before any shared session): not a reload
        settle = [s for s in first if first[0]["t"] + 30_000 <= s["t"] <= first[0]["t"] + 60_000] or first[-1:]
        was, now = last[-1].get("credits"), settle[-1].get("credits")
        if was is None or now is None:
            continue
        doubled = was > 1000 and now >= 1.5 * was
        failed |= doubled
        details.append(f"run {before.run_id} ended at {was:,.0f}, run {after.run_id} settled at {now:,.0f}"
                       + (": the wallet grew by half or more, a second merge?" if doubled else ""))
    if not details:
        return result("reload", [4], NOT_SEEN, "no reload with shared treasury on in the recordings")
    return result("reload", [4], FAIL if failed else PASS, "; ".join(details))


def analyze(host, guest, host_lines=None, guest_lines=None, host_runs=None):
    checks = [check_session(host, guest)]
    if checks[0]["status"] == FAIL and (not host.session_samples() or not guest.session_samples()):
        return checks + check_logs(host_lines, guest_lines)
    for fn in (check_rules, check_treasury, check_xp, check_storypoints, check_follow, check_exchange,
               check_loadout, check_battles, check_markets, check_script):
        try:
            checks.append(fn(host, guest))
        except Exception as ex:  # noqa: BLE001 - one odd recording must not hide the other checks
            checks.append(result(fn.__name__.replace("check_", ""), ["-"], FAIL, f"analyzer error: {ex!r}"))
    if host_runs and len(host_runs) > 1:
        checks.append(check_reload(host_runs))
    return checks + check_logs(host_lines, guest_lines)


def window(timeline, start, end=None, lead_ms=60_000):
    """A copy of timeline cut to [start - lead_ms, end]: the lead keeps a baseline sample before start.

    Marks and battles are cut to [start, end] so a step's own evidence is all that counts.
    """
    from coopbot.selftest import Timeline
    end = end if end is not None else float("inf")
    cut = Timeline(run_id=timeline.run_id, folder=timeline.folder, mode=timeline.mode, role=timeline.role,
                   markets=timeline.markets, files=list(timeline.files))
    cut.samples = [s for s in timeline.samples if start - lead_ms <= s["t"] <= end]
    cut.marks = [m for m in timeline.marks if start <= m.get("t", 0) <= end]
    cut.battles = [b for b in timeline.battles if start <= b.get("t", 0) <= end]
    return cut
