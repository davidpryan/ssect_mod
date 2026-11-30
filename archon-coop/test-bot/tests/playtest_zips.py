"""Made-up `coop-mac.sh logs` zips of a two-Mac record-mode session, for `coopbot review` (issue #144).

Every line, number and picture here is invented. On two Macs each zip keeps that Mac's own game in
`collected-<time>/host/` whatever its role (the guest Mac runs /Applications/Starsector.app too), with
an empty `guest/` folder beside it, exactly as `coopbot collect` writes it.

The story, in seconds after the host's launch (host clock; the guest Mac's clock runs GUEST_AHEAD
seconds ahead and its game started GUEST_LAUNCH seconds later):

- 60: the guest joins (session REV-TEST-1); the guest's log shows an inbound burst.
- record shots every 60 s on both sides; the guest receives a state digest every 60 s from 90 (the
  host's send is not logged).
- the guest logs a record hitch 300 ms after each of its own shots (record mode is to blame).
- 130-200: the guest has Follow Partner on and stays close; 200-240 the host is in hyperspace and the
  guest stays behind (partner elsewhere); 240-300 both back in one system, the guest far away and not
  moving; 300 the guest switches Follow Partner off.
- 320-340: the guest opens a screen; the host logs the SCREEN pause intent; both paused.
- 400-410: the host pauses alone.
"""

import calendar
import datetime
import json
import os
import zipfile

ZONE_MINUTES = -480                      # the Macs' local time is UTC-8
LOCAL_START = datetime.datetime(2026, 11, 29, 21, 0, 0)    # host launch, Mac local time
HOST_LAUNCH = (calendar.timegm(LOCAL_START.timetuple()) - ZONE_MINUTES * 60) * 1000
GUEST_LAUNCH = 5                         # the guest game started 5 s after the host's
GUEST_AHEAD = 2.5                        # the guest Mac's clock is 2.5 s ahead
SESSION = "REV-TEST-1"
LENGTH = 460
JPEG = b"\xff\xd8\xff\xe0" + b"fake-jpeg-bytes" * 4 + b"\xff\xd9"


def host_ms(second):
    return HOST_LAUNCH + int(second * 1000)


def guest_ms(second):
    """A moment (in host-launch seconds) as the guest Mac's clock reads it."""
    return HOST_LAUNCH + int((second + GUEST_AHEAD) * 1000)


class Log:
    def __init__(self, launch_wall):
        self.launch_wall = launch_wall
        self.rows = []

    def add(self, wall, text, level="INFO", logger="coop.net.CoopNetPump", thread="Thread-3"):
        rel = int(wall - self.launch_wall)
        self.rows.append((rel, f"{rel} [{thread}] {level:<5} {logger}  - {text}"))

    def text(self):
        return "\n".join(line for _rel, line in sorted(self.rows, key=lambda r: r[0])) + "\n"


def _positions(side, second):
    """(loc, x, y, follow on) of each fleet at a second (host-launch seconds)."""
    if side == "host":
        if 200 <= second < 240:
            return "hyperspace", 5000.0, 5000.0, False
        x = 0.0 + (second - 130) * 20 if second >= 130 else 0.0
        return "corvus", x, 0.0, False
    follow = 130 <= second < 300
    if second < 130:
        return "corvus", -300.0, 0.0, False
    if second < 200:
        return "corvus", (second - 130) * 20 - 200.0, 0.0, follow
    return "corvus", 1200.0, 0.0, follow        # stuck behind from 200 on


def _paused(side, second):
    if 320 <= second < 340:
        return True
    return side == "host" and 400 <= second < 410


def _timeline(side, run_id, clock):
    samples = []
    for second in range(20, LENGTH, 2):
        loc, x, y, follow = _positions(side, second)
        live = second >= 60
        samples.append({"t": clock(second), "role": side.upper(), "session": live,
                        "sessionId": SESSION if live else "", "paused": _paused(side, second) and live,
                        "loc": loc, "x": x, "y": y,
                        "abilities": {"coop_follow": {"active": follow, "activeOrInProgress": follow}}})
    return {"run": run_id, "mode": "record", "role": side.upper(), "samples": samples, "marks": [], "battles": []}


def build_host(crash=False):
    log = Log(host_ms(0))
    log.add(host_ms(1), "Starting Starsector 0.98.5a-RC9 launcher", logger="com.fs.starfarer.StarfarerLauncher",
            thread="main")
    log.add(host_ms(8), "Coop game version check: mod built for 0.98.5a-RC9, game is 0.98.5a-RC9",
            logger="coop.CoopModPlugin", thread="main")
    log.add(host_ms(9), "Nexerelin sector manager ready", logger="exerelin.campaign.SectorManager", thread="main")
    record_run = str(host_ms(14.5))
    log.add(host_ms(15), f"Coop record mode on (run {record_run}): debug logging, the state timeline, and a screenshot"
            f" every 60 s on the map and 20 s in battle into saves/common/coop_rec_{record_run}_*.jpg.b64.data",
            logger="coop.debug.CoopRecordMode")
    selftest_run = str(host_ms(15.2))
    log.add(int(selftest_run), f"Coop selftest record on: writing saves/common/coop_selftest_{selftest_run}_0.data at"
            " /Applications/Starsector.app/saves/common/x", level="WARN", logger="coop.debug.CoopSelfTest")
    log.add(host_ms(16), "Coop TCP host listening on port 7777", logger="coop.net.CoopNetService")
    log.add(host_ms(60), f"Coop handshake accepted sessionId={SESSION}")
    log.add(host_ms(61), "Coop net HOST outbound HANDSHAKE_RESULT seq=4")
    log.add(host_ms(62), "Coop sent MISSION_SET missions=3", logger="coop.missions.CoopSharedMissions")
    log.add(host_ms(63), "Coop sent BOUNTY_SET bounties=1", logger="coop.campaign.CoopCampaignReplicator")
    shots = []
    for n, second in enumerate(range(80, LENGTH, 60)):
        log.add(host_ms(second), f"Coop record shot {n} (campaign)", logger="coop.debug.CoopRecordMode")
        shots.append((f"coop_rec_{record_run}_{n:04d}.jpg", host_ms(second)))
    log.add(host_ms(81), "Coop debug detail line", level="DEBUG", logger="coop.net.CoopNetPump")
    log.add(host_ms(320.5), "Coop guest pause intent applied source=SCREEN paused=true intentSeq=7")
    log.add(host_ms(340.5), "Coop guest pause intent applied source=SCREEN paused=false intentSeq=8")
    log.add(host_ms(350), "Coop desync detected on RELATIONS (made up)", level="WARN")
    if crash:
        log.add(host_ms(9.5), "Command [Nex_GrantAutonomy] not found in packages: "
                "com.fs.starfarer.api.impl.campaign.rulecmd, lunalib.backend.cmds", level="ERROR",
                logger="com.fs.starfarer.campaign.rules.Expression", thread="main")
    timeline = _timeline("host", selftest_run, host_ms)
    return log.text(), {f"coop_selftest_{selftest_run}_0.json.data": timeline}, shots


def build_guest(crash=False, spikes="shot"):
    """spikes: "shot" (a record hitch 300 ms after each guest shot) or "digest" (a profile window with
    a slow frame right after each state digest, as an older build with -Dcoop.debug.frameProfile logs)."""
    start = guest_ms(GUEST_LAUNCH)
    log = Log(start)
    log.add(start + 1000, "Starting Starsector 0.98.5a-RC9 launcher", logger="com.fs.starfarer.StarfarerLauncher",
            thread="main")
    log.add(start + 3000, "Nexerelin sector manager ready", logger="exerelin.campaign.SectorManager", thread="main")
    if crash:
        log.add(start + 4000, "Command [Nex_GrantAutonomy] not found in packages: "
                "com.fs.starfarer.api.impl.campaign.rulecmd, lunalib.backend.cmds", level="ERROR",
                logger="com.fs.starfarer.campaign.rules.Expression", thread="main")
        return log.text(), {}, []
    record_run = str(guest_ms(19.5))
    log.add(guest_ms(20), f"Coop record mode on (run {record_run}): debug logging", logger="coop.debug.CoopRecordMode")
    selftest_run = str(guest_ms(20.1))
    log.add(int(selftest_run), f"Coop selftest record on: writing saves/common/coop_selftest_{selftest_run}_0.data at"
            " /Applications/Starsector.app/saves/common/x", level="WARN", logger="coop.debug.CoopSelfTest")
    log.add(guest_ms(55), "Coop TCP guest connected to 192.168.1.20:7777", logger="coop.net.CoopNetService")
    log.add(guest_ms(60.05), f"Coop handshake accepted sessionId={SESSION}")
    for i in range(200):
        log.add(guest_ms(60.1 + i * 0.02), f"Coop net GUEST inbound WORLD_DELTA seq={10 + i}")
    log.add(guest_ms(64), "Coop received MISSION_SET missions=3", logger="coop.missions.CoopSharedMissions")
    for n, second in enumerate(range(90, LENGTH, 60)):
        log.add(guest_ms(second + 0.05), f"Coop net GUEST inbound STATE_DIGEST seq={100 + n}")
        if spikes == "digest":
            log.add(guest_ms(second + 1), "Coop frame profile window=5000.0ms frames=290 over16.7ms=3 over33ms=1"
                    f" frameMax={60 + n}.5ms frameAvg=9.1ms heapUsedDelta=1.0MB(approx) | top5 total/max/calls: none",
                    logger="coop.util.CoopFrameProfiler")
    shots = []
    for n, second in enumerate(range(110, LENGTH, 60)):
        log.add(guest_ms(second), f"Coop record shot {n} (campaign), 180 KB written in 22 ms",
                logger="coop.debug.CoopRecordMode")
        if spikes == "shot":
            log.add(guest_ms(second + 0.3), f"Coop record hitch: {140 + n} ms between campaign frames; last record job:"
                    " shot 300 ms ago", logger="coop.debug.CoopRecordMode")
        shots.append((f"coop_rec_{record_run}_{n:04d}.jpg", guest_ms(second)))
    log.add(guest_ms(200.5), "Coop mirror fleet moved to location hyperspace", logger="coop.fleet.CoopFleetMirror")
    log.add(guest_ms(295), "Coop interpolation delay -> 180 ms (peer 20 Hz, jitter sigma 35 ms)")
    timeline = _timeline("guest", selftest_run, guest_ms)
    return log.text(), {f"coop_selftest_{selftest_run}_0.json.data": timeline}, shots


def _zip_time(wall):
    """A zip entry's date_time: the Mac's local time, no zone."""
    moment = datetime.datetime.fromtimestamp(wall / 1000 + ZONE_MINUTES * 60, datetime.timezone.utc)
    return moment.timetuple()[:6]


def write_zip(path, stamp, log_text, timelines, shots, broken_shot=None, rolled=None, extra=None):
    """One Mac's zip, laid out as `coop-mac.sh logs` makes it. Returns path."""
    top = f"collected-{stamp}"
    with zipfile.ZipFile(path, "w") as archive:
        archive.writestr(zipfile.ZipInfo(f"{top}/guest/"), b"")
        if rolled is not None:
            archive.writestr(f"{top}/host/starsector.log.1", rolled)
        archive.writestr(f"{top}/host/starsector.log", log_text)
        for name, data in timelines.items():
            archive.writestr(f"{top}/host/{name}", json.dumps(data))
        archive.writestr(f"{top}/host/coop_options.json.data", "{}")
        for name, wall in shots:
            info = zipfile.ZipInfo(f"{top}/host/record-shots/{name}", date_time=_zip_time(wall))
            archive.writestr(info, JPEG[:10] if name == broken_shot else JPEG)
        for name, data in (extra or {}).items():
            archive.writestr(name, data)
    return path


def session_zips(root, crash=False, host_extra=None, spikes="shot"):
    """(host Mac zip, guest Mac zip) under root (a fresh folder per test)."""
    os.makedirs(root, exist_ok=True)
    log, timelines, shots = build_host(crash=crash)
    host = write_zip(os.path.join(root, "coop-logs-macA.zip"), "20261129-2205", log, timelines, shots,
                     extra=host_extra)
    log, timelines, shots = build_guest(crash=crash, spikes=spikes)
    broken = shots[1][0] if len(shots) > 1 else None
    guest = write_zip(os.path.join(root, "coop-logs-macB.zip"), "20261129-2206", log, timelines, shots,
                      broken_shot=broken)
    return host, guest
