"""A made-up two-copy session in the self-test's file format, healthy unless told what to break.

The timing follows CoopSelfTestPlan: the session goes live, the script starts 20 s later, and the
steps run at the plan's offsets. The host writes its wallet to the guest every 15 s.
"""

import json
import os

T0 = 1_764_300_000_000
LIVE = 10          # seconds after T0 that the session is up
SCRIPT = LIVE + 20  # script start (SETTLE_SECONDS)
LENGTH = SCRIPT + 380
COVERED = ["coop.sharedTreasury", "coop.sharedXp", "coop.sharedStoryPoints", "coop.freeRespec", "coop.allyRecovery"]
STEPS = {  # name: (side, offset)
    "archon-on": ("host", 0), "wallet-baseline": ("host", 30), "host-credits": ("host", 35),
    "guest-credits": ("guest", 65), "host-xp": ("host", 95), "guest-xp": ("guest", 125),
    "host-storypoint": ("host", 155), "guest-storypoint": ("guest", 185),
    "host-gift-supplies": ("host", 215), "guest-gift-supplies": ("guest", 245), "guest-refit": ("guest", 275),
    "wallet-restore": ("host", 335), "archon-restore": ("host", 345), "host-done": ("host", 355),
    "guest-done": ("guest", 355),
}
BATTLE = (SCRIPT + 160, SCRIPT + 190)
BREAKS = {"guest_purchase_lost", "double_xp", "rules_stuck", "follow_far", "no_allies", "stock_fit",
          "market_owner", "supplies_lost", "step_failed", "early_quit", "storypoint_twice"}


def ms(seconds):
    return T0 + int(seconds * 1000)


def _ships(refit):
    hullmods = ["reinforcedhull"] if refit else []
    return [
        {"memberId": "g1", "hullId": "eagle", "flagship": True, "hullmods": ["heavyarmor"], "dmods": [],
         "weapons": {"WS0001": "heavymauler"}, "wings": [], "hullFraction": 1.0, "officer": True},
        {"memberId": "g2", "hullId": "wolf", "flagship": False, "hullmods": hullmods, "dmods": [],
         "weapons": {"WS0001": "lightmg"}, "wings": [], "hullFraction": 1.0, "officer": False},
    ]


def session(breaks=(), mode="script"):
    unknown = set(breaks) - BREAKS
    assert not unknown, unknown
    breaks = set(breaks)
    end = LENGTH - (200 if "early_quit" in breaks else 0)
    state = {
        "host": {"credits": 150_000, "xp": 40_000, "sp": 5, "supplies": 200, "rules": False},
        "guest": {"credits": 150_000, "xp": 40_000, "sp": 5, "supplies": 120, "rules": False},
    }
    pending = []   # (due second, side, key, delta or value, kind)
    marks = {"host": [], "guest": []}
    baseline = None
    refit_done_at = None
    samples = {"host": [], "guest": []}
    battles = []

    def later(at, side, key, value, kind="add"):
        pending.append((at, side, key, value, kind))

    for second in range(0, end + 1):
        # Scripted steps.
        for name, (side, offset) in STEPS.items():
            if SCRIPT + offset != second or second > end:
                continue
            other = "guest" if side == "host" else "host"
            ok, detail = True, "{}"
            if name == "archon-on":
                state["host"]["rules"] = True
                if "rules_stuck" not in breaks:
                    later(second + 4, "guest", "rules", True, "set")
            elif name == "archon-restore":
                state["host"]["rules"] = False
                later(second + 4, "guest", "rules", False, "set")
            elif name == "wallet-baseline":
                baseline = state["host"]["credits"]
            elif name in ("host-credits", "guest-credits"):
                amount = 1234 if side == "host" else -567
                state[side]["credits"] += amount
                if side == "guest" and "guest_purchase_lost" not in breaks:
                    later(second + 2, "host", "credits", amount)
            elif name == "wallet-restore":
                state["host"]["credits"] += baseline - state["host"]["credits"]
            elif name in ("host-xp", "guest-xp"):
                state[side]["xp"] += 1500
                later(second + 3, other, "xp", 3000 if "double_xp" in breaks else 1500)
            elif name in ("host-storypoint", "guest-storypoint"):
                delta = 1 if side == "host" else -1
                if name == "guest-storypoint" and "step_failed" in breaks:
                    ok, detail = False, "java.lang.IllegalStateException: no story points to spend"
                else:
                    state[side]["sp"] += delta
                    later(second + 3, other, "sp", delta * (2 if "storypoint_twice" in breaks else 1))
            elif name in ("host-gift-supplies", "guest-gift-supplies"):
                state[side]["supplies"] -= 10
                if "supplies_lost" not in breaks:
                    later(second + 3, other, "supplies", 10)
            elif name == "guest-refit":
                refit_done_at = second
                detail = json.dumps({"hullId": "wolf", "memberId": "g2", "addHullmod": "reinforcedhull",
                                     "alreadyHad": False}, separators=(",", ":"))
            marks[side].append({"t": ms(second), "step": name, "ok": ok, "detail": detail})
        # Battle XP for the host at the end of its battle, shared to the guest.
        if second == BATTLE[1] + 2:
            state["host"]["xp"] += 800
            later(second + 3, "guest", "xp", 800)
        # Deliveries.
        for item in [p for p in pending if p[0] == second]:
            _at, side, key, value, kind = item
            if kind == "set":
                state[side][key] = value
            else:
                state[side][key] += value
            pending.remove(item)
        # The host writes its wallet to the guest every 15 s.
        if second >= LIVE and (second - LIVE) % 15 == 0 and state["host"]["rules"] and state["guest"]["rules"]:
            state["guest"]["credits"] = state["host"]["credits"]
        if second % 2:
            continue
        host_x = 1000.0 + 20.0 * second
        for side in ("host", "guest"):
            st = state[side]
            in_force = {"coop.archonMode": st["rules"], "coop.jointCommand": False}
            in_force.update({key: st["rules"] for key in COVERED})
            x = host_x if side == "host" else host_x - (1500.0 if "follow_far" in breaks else 150.0)
            sample = {
                "t": ms(second), "role": "HOST" if side == "host" else "GUEST", "session": second >= LIVE,
                "sessionId": "s-1" if second >= LIVE else "", "paused": False, "timestamp": second * 1000,
                "date": "c206.03.01", "loc": "hyperspace", "x": x, "y": 500.0,
                "inForce": in_force, "jointMode": "CO_ADMIRALS" if st["rules"] else "OFF", "policyVersion": 3,
                "credits": st["credits"], "supplies": st["supplies"], "fleetSize": 2,
                "abilities": {"coop_follow": {"active": side == "guest"}, "coop_ally": {"active": side == "guest"}},
                "stats": {"xp": st["xp"], "level": st["xp"] // 10_000, "storyPoints": st["sp"]},
                "treasuryRunning": st["rules"], "persistent": True,
            }
            if second % 30 == 0 and side == "guest":
                sample["ships"] = _ships(refit_done_at is not None and second > refit_done_at)
            if second % 30 == 16 and side == "host":
                mirrored_refit = (refit_done_at is not None and second - 10 > refit_done_at
                                  and "stock_fit" not in breaks)
                sample["partnerShips"] = _ships(mirrored_refit)
            samples[side].append(sample)
        if BATTLE[0] <= second <= BATTLE[1]:
            battles.append({"battle": "b1", "t": ms(second), "elapsed": second - BATTLE[0], "player": 5,
                            "allies": 0 if "no_allies" in breaks else 3, "enemies": 4, "playerReserves": 0,
                            "enemyReserves": 0, "paused": False, "deploymentDialog": False, "goal": "BATTLE"})
    return {"samples": samples, "marks": marks, "battles": battles, "mode": mode, "end": end,
            "markets": _markets("market_owner" in breaks)}


def _markets(broken):
    host = [{"marketId": "jangala", "name": "Jangala", "factionId": "hegemony", "size": 6},
            {"marketId": "chicomoztoc", "name": "Chicomoztoc", "factionId": "hegemony", "size": 7},
            {"marketId": "coop_base_1", "name": "Archon Base", "factionId": "player", "size": 3}]
    guest = [dict(m) for m in host[:2]] + [{"marketId": "coop_local_9", "name": "Archon Base",
                                            "factionId": "player", "size": 3}]
    if broken:
        guest[0]["factionId"] = "persean"
    return {"host": {"t": ms(LENGTH - 30), "role": "HOST", "markets": host, "baseMarketIds": {}},
            "guest": {"t": ms(LENGTH - 28), "role": "GUEST", "markets": guest,
                      "baseMarketIds": {"coop_base_1": "coop_local_9"}}}


def write(root, data, run_id=None, chunk_size=300):
    """Writes saves/common for both copies under root/host and root/guest. Returns (host dir, guest dir)."""
    run_id = run_id or str(T0)
    out = []
    for side in ("host", "guest"):
        common = os.path.join(root, side, "saves", "common")
        os.makedirs(common, exist_ok=True)
        samples = data["samples"][side]
        chunks = [samples[i:i + chunk_size] for i in range(0, len(samples), chunk_size)] or [[]]
        for index, chunk in enumerate(chunks):
            body = {"format": 1, "runId": run_id, "chunk": index, "mode": data["mode"],
                    "role": "HOST" if side == "host" else "GUEST", "why": "timer", "samples": chunk,
                    "marks": data["marks"][side] if index == len(chunks) - 1 else [],
                    "battles": data["battles"] if side == "host" and index == len(chunks) - 1 else []}
            with open(os.path.join(common, f"coop_selftest_{run_id}_{index}.json.data"), "w") as handle:
                json.dump(body, handle)
        with open(os.path.join(common, f"coop_selftest_{run_id}_markets.json.data"), "w") as handle:
            json.dump(data["markets"][side], handle)
        out.append(common)
    return tuple(out)


HOST_LOG = """\
1000 [main] INFO  com.fs.starfarer.StarfarerLauncher  - Starting Starsector 0.98.5a-RC9 launcher
5000 [Thread-3] WARN  coop.debug.CoopSelfTest  - Coop selftest script on: writing saves/common/coop_selftest_{run}_0.json.data; the script changes credits
6000 [Thread-3] INFO  coop.net.CoopNetPump  - Coop handshake accepted from 127.0.0.1
7000 [Thread-3] INFO  coop.campaign.CoopSharedTreasury  - Coop shared treasury: first session, merging 100000 + 50000
9000 [Thread-3] INFO  coop.debug.CoopSelfTest  - Coop selftest step host-done ok: {{}}
"""

GUEST_LOG = """\
1000 [main] INFO  com.fs.starfarer.StarfarerLauncher  - Starting Starsector 0.98.5a-RC9 launcher
4000 [Thread-3] INFO  coop.net.CoopNetPump  - Coop handshake accepted by 127.0.0.1:7777
5000 [Thread-3] WARN  coop.debug.CoopSelfTest  - Coop selftest script on: writing saves/common/coop_selftest_{run}_0.json.data; the script changes credits
8000 [Thread-3] INFO  coop.campaign.CoopCampaignReplicator  - Coop partner officer XP: Jane Doe on ISS Wolf gained 120 XP in the partner's battle
8100 [Thread-3] INFO  coop.campaign.CoopStorage  - Coop storage: refunded this side's storage fee of 300
"""


def write_logs(root, run_id=None, host_extra="", guest_extra=""):
    run_id = run_id or str(T0)
    paths = []
    for side, text, extra in (("host", HOST_LOG, host_extra), ("guest", GUEST_LOG, guest_extra)):
        path = os.path.join(root, side, "starsector.log")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w") as handle:
            handle.write(text.format(run=run_id) + extra)
        paths.append(path)
    return tuple(paths)
