"""Burst captures: a few seconds of every frame in one game, saved and measured for jerkiness.

The game (coop.debug.CoopTestBurst) keeps one trace row per drawn frame: when it was drawn, how long
since the frame before, and what the code drawing it noted (this game's fleet or ship, the camera, the
partner's mirror fleet as placed this frame and the timeline that placed it, the battle view's picture
clock), plus events between frames (each fleet snapshot sent or received, each battle-view frame) and a
small picture every few frames. This module saves one game's burst as files and works out the numbers
that say whether motion on its screen was smooth:

    trace.csv     one row per frame, a column per noted value
    events.csv    one row per event
    frames/       the pictures, named by their time in the burst
    summary.json  the measurements below

"Off the smooth path" compares each frame's on-screen step with the steady motion around it (the median
velocity of the 15 frames around it): a frame that moves a ship 3 px more or less than its neighbours
did is a visible stutter even at a steady frame rate. Frames that took a picture are left out, since
the picture costs the frame a few milliseconds.
"""

import base64
import binascii
import csv
import html
import json
import math
import os
import statistics

# A frame whose on-screen step is this many pixels off the steady motion around it counts as a jerk.
JERK_PX = 1.5
# Frames either side of a frame that set its "steady motion".
SMOOTH_WINDOW = 7
# A frame this much longer than the median frame (and at least HITCH_MIN_MS) is a hitch.
HITCH_FACTOR = 2.0
HITCH_MIN_MS = 25.0
# Things that move slower than this on screen (px/s) are standing still for the jerk count.
MOVING_PX_PER_S = 20.0

# What moves in which kind of frame, and in which camera: (name, x key, y key, camera x, camera y, zoom).
CAMPAIGN_TRACKS = [
    ("mirror", "mirror.x", "mirror.y", "cam.x", "cam.y", "cam.zoom"),
    ("own", "own.x", "own.y", "cam.x", "cam.y", "cam.zoom"),
]
BATTLE_TRACKS = [
    ("own", "own.x", "own.y", "cam.x", "cam.y", "cam.zoom"),
    # Player 2's ship as the fighting game draws it natively: the reference for the guest's view.
    ("player2", "p2.x", "p2.y", "cam.x", "cam.y", "cam.zoom"),
]
VIEW_TRACKS = [
    ("pilot", "view.pilotX", "view.pilotY", "view.camX", "view.camY", "view.zoom"),
]


def _pct(values, q):
    if not values:
        return None
    ordered = sorted(values)
    k = (len(ordered) - 1) * q
    lo, hi = math.floor(k), math.ceil(k)
    return ordered[lo] if lo == hi else ordered[lo] + (ordered[hi] - ordered[lo]) * (k - lo)


def _r(value, places=2):
    return None if value is None else round(value, places)


def _value(row, key):
    v = (row.get("v") or {}).get(key)
    return v if isinstance(v, (int, float)) and math.isfinite(v) else None


def frame_timing(rows):
    """Frames, their rate and the long ones, leaving out the frame after each picture."""
    dts = [r.get("dtMs") or 0.0 for i, r in enumerate(rows) if i > 0 and not rows[i - 1].get("shot")]
    dts = [d for d in dts if d > 0]
    if not rows:
        return {"frames": 0}
    span = (rows[-1].get("tMs") or 0.0) - (rows[0].get("tMs") or 0.0)
    median = statistics.median(dts) if dts else None
    limit = max(HITCH_MIN_MS, HITCH_FACTOR * median) if median else None
    # The engine clamps a campaign frame's advance to 1/30 s: a window drawing slower than that runs its
    # game clock (and the stamps it sends) slow. "amount" is the advance the game used for the frame.
    clamped = lost = 0.0
    for i, r in enumerate(rows):
        amount = _value(r, "amount")
        if i == 0 or amount is None or rows[i - 1].get("shot") or _value(r, "paused") == 1:
            continue
        behind = (r.get("dtMs") or 0.0) - amount * 1000.0
        if behind > 2.0:
            clamped += 1
            lost += behind
    return {"frames": len(rows), "seconds": _r(span / 1000.0, 3),
            "clampedFrames": int(clamped), "clockLostMs": _r(lost),
            "fps": _r((len(rows) - 1) / (span / 1000.0), 1) if span > 0 else None,
            "dtMedianMs": _r(median), "dtP95Ms": _r(_pct(dts, 0.95)), "dtMaxMs": _r(max(dts) if dts else None),
            "hitches": sum(1 for d in dts if limit and d > limit), "hitchOverMs": _r(limit),
            "pictureFrames": sum(1 for r in rows if r.get("shot"))}


def track(rows, xk, yk, camx=None, camy=None, zoomk=None):
    """How smoothly one thing moved on this game's screen (and in the world) over the burst."""
    steps = []   # (dt seconds, screen dx, screen dy, world speed)
    prev = None
    for i, r in enumerate(rows):
        x, y = _value(r, xk), _value(r, yk)
        if x is None or y is None:
            prev = None
            continue
        cx = _value(r, camx) if camx else 0.0
        cy = _value(r, camy) if camy else 0.0
        zoom = _value(r, zoomk) if zoomk else 1.0
        if cx is None or cy is None:
            cx = cy = None
        if not zoom or zoom <= 0:
            zoom = 1.0
        here = {"frame": r.get("frame"), "x": x, "y": y,
                "sx": None if cx is None else (x - cx) / zoom, "sy": None if cy is None else (y - cy) / zoom,
                "shotBefore": i > 0 and bool(rows[i - 1].get("shot"))}
        if prev is not None and here["frame"] == prev["frame"] + 1 and not here["shotBefore"]:
            dt = (r.get("dtMs") or 0.0) / 1000.0
            if dt > 0:
                screen = here["sx"] is not None and prev["sx"] is not None
                steps.append({"frame": here["frame"], "dt": dt,
                              "wvx": (x - prev["x"]) / dt, "wvy": (y - prev["y"]) / dt,
                              "svx": (here["sx"] - prev["sx"]) / dt if screen else None,
                              "svy": (here["sy"] - prev["sy"]) / dt if screen else None,
                              "zoom": zoom})
        prev = here
    if not steps:
        return {"frames": 0}
    use_screen = all(s["svx"] is not None for s in steps)
    vx = [s["svx"] if use_screen else s["wvx"] / s["zoom"] for s in steps]
    vy = [s["svy"] if use_screen else s["wvy"] / s["zoom"] for s in steps]
    offs = []
    jerks = []
    for i, s in enumerate(steps):
        lo, hi = max(0, i - SMOOTH_WINDOW), min(len(steps), i + SMOOTH_WINDOW + 1)
        mx = statistics.median(vx[lo:hi])
        my = statistics.median(vy[lo:hi])
        steady = math.hypot(mx, my)
        off = math.hypot(vx[i] - mx, vy[i] - my) * s["dt"]
        offs.append(off)
        if off > JERK_PX and (steady >= MOVING_PX_PER_S or math.hypot(vx[i], vy[i]) >= MOVING_PX_PER_S):
            jerks.append({"frame": s["frame"], "offPx": _r(off), "steadyPxPerS": _r(steady, 1)})
    world_speed = [math.hypot(s["wvx"], s["wvy"]) for s in steps]
    screen_speed = [math.hypot(a, b) for a, b in zip(vx, vy)]
    return {"frames": len(steps), "camera": use_screen,
            "worldSpeedMedian": _r(statistics.median(world_speed), 1),
            "screenSpeedMedianPx": _r(statistics.median(screen_speed), 1),
            "offMedianPx": _r(statistics.median(offs)), "offP95Px": _r(_pct(offs, 0.95)), "offMaxPx": _r(max(offs)),
            "jerkFrames": len(jerks), "jerkOverPx": JERK_PX, "worstJerks": sorted(jerks, key=lambda j: -j["offPx"])[:8]}


def intervals(events, kind, stamp=None):
    """Gaps between events of one kind (as they reached this game), and between their own stamps."""
    picked = [e for e in events if e.get("kind") == kind]
    if not picked:
        return {"count": 0}
    gaps = [b["tMs"] - a["tMs"] for a, b in zip(picked, picked[1:])]
    out = {"count": len(picked)}
    if gaps:
        out.update({"gapMedianMs": _r(statistics.median(gaps)), "gapP95Ms": _r(_pct(gaps, 0.95)),
                    "gapMaxMs": _r(max(gaps))})
    if stamp:
        stamps = [(e.get("v") or {}).get(stamp) for e in picked]
        pairs = [(a, b, sa, sb) for a, b, sa, sb in zip(picked, picked[1:], stamps, stamps[1:])
                 if isinstance(sa, (int, float)) and isinstance(sb, (int, float))]
        if pairs:
            stamp_gaps = [sb - sa for _, _, sa, sb in pairs]
            jitter = [(b["tMs"] - a["tMs"]) - (sb - sa) for a, b, sa, sb in pairs]
            out.update({"stampGapMedianMs": _r(statistics.median(stamp_gaps)),
                        "arrivalJitterP95Ms": _r(_pct([abs(j) for j in jitter], 0.95)),
                        "outOfOrder": sum(1 for g in stamp_gaps if g < 0)})
    return out


def timeline(rows, events):
    """The partner mirror's timeline on the watching game: how far ahead its newest sample was, how
    often it ran out (coasting), and how fast its cursor moved against the game clock each frame.

    The rate is worked out from the rows (change in tl.cursor over tl.gameDt), so it is there whether
    or not the game's timeline reports its own timescale: about 1 steady, a little over 1 catching up,
    a little under 1 slowing down, and a jump when the cursor was re-seated."""
    leads = []
    rates = {"steady": 0, "catchUp": 0, "slowDown": 0, "stopped": 0, "jump": 0}
    reported = {}
    coasting = 0
    samples = []
    stream = []
    seen = 0
    prev = None
    for r in rows:
        cursor, latest = _value(r, "tl.cursor"), _value(r, "tl.latest")
        if cursor is None:
            prev = None
            continue
        seen += 1
        if latest is not None:
            leads.append((latest - cursor) * 1000.0)
        dt = _value(r, "tl.gameDt")
        if prev is not None and r.get("frame") == prev[0] + 1 and dt is not None:
            if dt <= 0:
                rates["stopped"] += 1
            else:
                rate = (cursor - prev[1]) / dt
                if rate < -1e-6 or rate > 1.5:
                    rates["jump"] += 1
                elif rate > 1.005:
                    rates["catchUp"] += 1
                elif rate < 0.995:
                    rates["slowDown"] += 1
                else:
                    rates["steady"] += 1
        prev = (r.get("frame"), cursor)
        scale = _value(r, "tl.timescale")
        if scale is not None:
            key = f"{scale:g}"
            reported[key] = reported.get(key, 0) + 1
        if _value(r, "mirror.coasting") == 1:
            coasting += 1
        n = _value(r, "mirror.samples")
        if n is not None:
            samples.append(n)
        sr = _value(r, "tl.streamRate")
        if sr is not None:
            stream.append(sr)
    if not seen:
        return {"frames": 0}
    stale = sum(1 for e in events if e.get("kind") == "snapshot.in" and (e.get("v") or {}).get("added") == 0)
    refused = sum(1 for e in events if e.get("kind") == "snapshot.refused")
    out = {"frames": seen, "cursorRates": rates, "seats": rates["jump"], "coastingFrames": coasting,
           "leadMinMs": _r(min(leads) if leads else None),
           "leadMedianMs": _r(statistics.median(leads) if leads else None),
           "samplesMin": min(samples) if samples else None, "staleSnapshots": stale, "refusedSnapshots": refused}
    if reported:
        out["timescales"] = reported
    if stream:
        out["streamRateMedian"] = _r(statistics.median(stream), 3)
        out["streamRateMin"] = _r(min(stream), 3)
        out["streamRateMax"] = _r(max(stream), 3)
    return out


def view_clock(rows):
    """The battle view's picture clock on the watching game: coasted frames and the two frames it blended."""
    picked = [r for r in rows if _value(r, "view.nowMillis") is not None or _value(r, "view.alpha") is not None]
    if not picked:
        return {"frames": 0}
    coasted = sum(1 for r in picked if _value(r, "view.coasted") == 1)
    shown = [_value(r, "view.shownAt") for r in picked]
    back = sum(1 for a, b in zip(shown, shown[1:]) if a is not None and b is not None and b < a)
    delays = [_value(r, "view.delayMs") for r in picked if _value(r, "view.delayMs") is not None]
    jitter = [_value(r, "view.jitterMs") for r in picked if _value(r, "view.jitterMs") is not None]
    out = {"frames": len(picked), "coastedFrames": coasted, "clockWentBack": back,
           "delayMedianMs": _r(statistics.median(delays) if delays else None)}
    if jitter:
        out["jitterMedianMs"] = _r(statistics.median(jitter))
    return out


def summarize(window, status, rows, events):
    where = sorted({r.get("where") or "" for r in rows})
    focus = [_value(r, "focus") for r in rows if _value(r, "focus") is not None]
    out = {"window": window, "where": where, "timing": frame_timing(rows),
           "focusShare": _r(sum(focus) / len(focus)) if focus else None,
           "followOn": any(_value(r, "follow.on") == 1 for r in rows),
           "pausedFrames": sum(1 for r in rows if _value(r, "paused") == 1),
           "tracks": {}, "events": {}, "status": status}
    kinds = sorted({e.get("kind") for e in events})
    for kind in kinds:
        stamp = {"snapshot.in": "sentGameTimeMillis", "snapshot.out": "sentGameTimeMillis",
                 "view.frame": "wallMillis", "view.sent": "wallMillis"}.get(kind)
        out["events"][kind] = intervals(events, kind, stamp)
    tracks = CAMPAIGN_TRACKS if "campaign" in where else []
    if "battle" in where:
        tracks = tracks + BATTLE_TRACKS
    tracks = tracks + VIEW_TRACKS
    for name, xk, yk, cx, cy, zk in tracks:
        t = track(rows, xk, yk, cx, cy, zk)
        if t.get("frames"):
            out["tracks"][name] = t
    tl = timeline(rows, events)
    if tl.get("frames"):
        out["timeline"] = tl
    vc = view_clock(rows)
    if vc.get("frames"):
        out["viewClock"] = vc
    commands = {}
    for r in rows:
        cmd = _value(r, "follow.cmd")
        if cmd is not None:
            name = {0: "none", 1: "steer", 2: "release"}.get(int(cmd), str(cmd))
            commands[name] = commands.get(name, 0) + 1
    if commands:
        out["followCommands"] = commands
    return out


def line(summary):
    """One sentence for the report: frame rate, then how smooth what moved looked."""
    t = summary.get("timing") or {}
    if not t.get("frames"):
        return f"{summary['window']}: no frames recorded"
    bits = [f"{summary['window']}: {t['frames']} frames at {t.get('fps')} fps (median {t.get('dtMedianMs')} ms, "
            f"{t.get('hitches')} over {t.get('hitchOverMs')} ms)"]
    if t.get("clampedFrames"):
        bits.append(f"{t['clampedFrames']} frames advanced less than they took (game clock "
                    f"{t.get('clockLostMs')} ms behind)")
    names = {"mirror": "partner fleet", "own": "own fleet" if "campaign" in summary.get("where", []) else "own ship",
             "pilot": "flown ship", "player2": "player 2's ship"}
    for name, tr in summary.get("tracks", {}).items():
        if (tr.get("screenSpeedMedianPx") or 0) < MOVING_PX_PER_S and (tr.get("worldSpeedMedian") or 0) < 1:
            continue
        bits.append(f"{names.get(name, name)} {tr['jerkFrames']} of {tr['frames']} frames off a smooth path by "
                    f"over {JERK_PX:g} px (worst {tr['offMaxPx']} px)")
    tl = summary.get("timeline")
    if tl:
        rates = tl.get("cursorRates") or {}
        bits.append(f"mirror coasting {tl['coastingFrames']} frames, re-seats {tl['seats']}, cursor catching up "
                    f"{rates.get('catchUp', 0)} / slowing {rates.get('slowDown', 0)} frames, newest sample "
                    f"{tl['leadMinMs']}..{tl['leadMedianMs']} ms ahead"
                    + (f", stream rate {tl['streamRateMedian']}" if tl.get("streamRateMedian") is not None else ""))
    sin = summary.get("events", {}).get("snapshot.in")
    if sin and sin.get("count"):
        bits.append(f"snapshots in every {sin.get('gapMedianMs')} ms (worst gap {sin.get('gapMaxMs')} ms)")
    vc = summary.get("viewClock")
    if vc:
        bits.append(f"battle view coasted {vc['coastedFrames']} frames")
    if summary.get("focusShare") is not None:
        bits.append(f"window focused {round(summary['focusShare'] * 100)}% of frames")
    return "; ".join(bits)


def save(folder, window, fetched):
    """Writes one game's burst (trace.csv, events.csv, frames/, summary.json) and returns its summary."""
    os.makedirs(folder, exist_ok=True)
    rows, events, shots = fetched.get("rows") or [], fetched.get("events") or [], fetched.get("shots") or []
    keys = sorted({k for r in rows for k in (r.get("v") or {})})
    with open(os.path.join(folder, "trace.csv"), "w", newline="", encoding="utf-8") as handle:
        out = csv.writer(handle)
        out.writerow(["frame", "tMs", "dtMs", "where", "shot"] + keys)
        for r in rows:
            v = r.get("v") or {}
            out.writerow([r.get("frame"), r.get("tMs"), r.get("dtMs"), r.get("where"), 1 if r.get("shot") else 0]
                         + [v.get(k, "") for k in keys])
    event_keys = sorted({k for e in events for k in (e.get("v") or {})})
    with open(os.path.join(folder, "events.csv"), "w", newline="", encoding="utf-8") as handle:
        out = csv.writer(handle)
        out.writerow(["kind", "frame", "tMs"] + event_keys)
        for e in events:
            v = e.get("v") or {}
            out.writerow([e.get("kind"), e.get("frame"), e.get("tMs")] + [v.get(k, "") for k in event_keys])
    saved = []
    for s in shots:
        try:
            raw = base64.b64decode(s.get("jpegBase64") or "", validate=True)
        except (ValueError, binascii.Error):
            raw = b""
        if not raw:
            continue
        frames = os.path.join(folder, "frames")
        os.makedirs(frames, exist_ok=True)
        name = f"{int(s.get('n') or len(saved) + 1):03d}-t{int(round(s.get('tMs') or 0)):05d}ms.jpg"
        with open(os.path.join(frames, name), "wb") as handle:
            handle.write(raw)
        saved.append({"file": f"frames/{name}", "frame": s.get("frame"), "tMs": s.get("tMs")})
    summary = summarize(window, fetched.get("status") or {}, rows, events)
    summary["pictures"] = saved
    summary["line"] = line(summary)
    if fetched.get("error"):
        summary["error"] = fetched["error"]
    with open(os.path.join(folder, "summary.json"), "w", encoding="utf-8") as handle:
        json.dump(summary, handle, indent=2, sort_keys=True)
    return summary


def write_index(folder, bursts, started):
    """bursts/index.html: each burst's pictures from both games side by side, played back at the speed
    they were taken, with the measurements under them."""
    os.makedirs(folder, exist_ok=True)
    blocks = []
    for b in bursts:
        panes = []
        for window, summary in (b.get("windows") or {}).items():
            pics = summary.get("pictures") or []
            base = f"{b['dir']}/{window}/"
            frames = json.dumps([{"src": base + p["file"], "t": p.get("tMs") or 0} for p in pics])
            first = html.escape(base + pics[0]["file"]) if pics else ""
            img = (f'<img data-frames="{html.escape(frames)}" src="{first}" alt="{html.escape(window)} burst">'
                   if pics else '<div class="miss">no pictures</div>')
            panes.append(f'<figure>{img}<figcaption><b>{html.escape(window.upper())}</b> '
                         f'<span class="t"></span><br>{html.escape(summary.get("line") or "")}<br>'
                         f'<a href="{html.escape(base)}trace.csv">trace.csv</a> '
                         f'<a href="{html.escape(base)}events.csv">events.csv</a> '
                         f'<a href="{html.escape(base)}summary.json">summary.json</a></figcaption></figure>')
        blocks.append(f'<section><h2>{html.escape(b["name"])} <small>{html.escape(b.get("about") or "")} '
                      f'({html.escape(b.get("at") or "")})</small></h2>'
                      f'<button type="button">play</button><div class="row">{"".join(panes)}</div></section>')
    script = ("document.querySelectorAll('section').forEach(function(sec){"
              "var imgs=[].slice.call(sec.querySelectorAll('img[data-frames]'));"
              "var btn=sec.querySelector('button');var timer=null;"
              "function stop(){if(timer){clearInterval(timer);timer=null;}btn.textContent='play';}"
              "btn.addEventListener('click',function(){if(timer){stop();return;}btn.textContent='pause';"
              "var start=performance.now();timer=setInterval(function(){var now=performance.now()-start;var live=0;"
              "imgs.forEach(function(img){var f=JSON.parse(img.dataset.frames);var pick=f[0];"
              "for(var i=0;i<f.length;i++){if(f[i].t-f[0].t<=now){pick=f[i];}}"
              "if(pick&&img.getAttribute('src')!==pick.src){img.src=pick.src;}"
              "var cap=img.parentNode.querySelector('.t');if(cap&&pick){cap.textContent=Math.round(pick.t)+' ms';}"
              "if(now<f[f.length-1].t-f[0].t){live++;}});if(!live){stop();}},16);});});")
    page = ("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
            "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
            "<title>Coop motion bursts</title><style>"
            "body{margin:0;padding:16px;background:#111418;color:#d8dde3;font:14px -apple-system,Helvetica,Arial,sans-serif}"
            "h1{font-size:18px;margin:0 0 12px}h2{font-size:16px;margin:18px 0 6px}h2 small{color:#8a96a3;font-weight:normal}"
            ".row{display:grid;grid-template-columns:repeat(auto-fit,minmax(320px,1fr));gap:14px}"
            "figure{margin:0;background:#1b2027;border-radius:6px;overflow:hidden}"
            "img{display:block;width:100%;height:auto}figcaption{padding:6px 8px;font-size:12px;line-height:1.5}"
            "a{color:#7fb3ff;margin-right:8px}button{font:inherit;padding:4px 14px;margin-bottom:8px}"
            ".miss{padding:40px 8px;color:#e0a060;text-align:center}"
            "</style></head><body>"
            f"<h1>Coop test run {html.escape(started)}: motion bursts</h1>"
            "<p>Each burst records every frame both games drew for a few seconds. Play shows the pictures at "
            "the speed they were taken; the numbers come from every frame, not only the pictured ones.</p>"
            + "".join(blocks) + f"<script>{script}</script></body></html>\n")
    with open(os.path.join(folder, "index.html"), "w", encoding="utf-8") as handle:
        handle.write(page)
