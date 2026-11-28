"""A client for the mod's in-game test bridge (CoopAgentBridge), the only way the test runner talks to a game.

The bridge lives inside the coop mod, listens on 127.0.0.1 only, and exists only when the game's launch
line carries -Dcoop.debug.bridge=<port>. `coop-mac.sh bridge APP on` adds that, a random
-Dcoop.debug.bridge.token=<secret> and -Dcoop.debug.bridge.verbs=test,campaign (the runner's verbs only). This
module reads all three back from the same launch line, so nothing has to be copied by hand.

Nothing here touches the Mac: no keys, no mouse, no other app. One newline-delimited JSON request per
connection, answered by the game on its own frame.
"""

import json
import os
import socket
import time

from coopbot import gameinstall
from coopbot.util import BotError

PORT_PROP = "coop.debug.bridge"
TOKEN_PROP = "coop.debug.bridge.token"
VERBS_PROP = "coop.debug.bridge.verbs"


class BridgeDown(Exception):
    """Nothing answered: the game is not running, has not loaded a campaign yet, or its window is idle."""


class BridgeRefused(Exception):
    """The game answered ok:false (an error, a refused verb, a wrong token)."""


class Bridge:
    """One game's bridge. `call` returns the response's data or raises BridgeDown / BridgeRefused."""

    def __init__(self, name, port, token=None, verbs=None, host="127.0.0.1", timeout=6.0, source=""):
        self.name = name
        self.port = int(port)
        self.token = token or None
        self.verbs = verbs or "all"
        self.host = host
        self.timeout = timeout
        self.source = source
        self._next_id = 1

    def describe(self):
        return (f"{self.name}: 127.0.0.1:{self.port}, "
                f"{'token set' if self.token else 'NO token'}, verbs={self.verbs}")

    def request_line(self, cmd, args=None):
        body = {"id": self._next_id, "cmd": cmd, "args": args or {}}
        self._next_id += 1
        if self.token:
            body["token"] = self.token
        return json.dumps(body, separators=(",", ":")) + "\n"

    def call(self, cmd, timeout=None, **args):
        line = self.request_line(cmd, args)
        wait = self.timeout if timeout is None else timeout
        try:
            sock = socket.create_connection((self.host, self.port), timeout=min(wait, 3.0))
        except OSError as ex:
            raise BridgeDown(f"{self.name} game is not answering on port {self.port} ({ex.strerror or ex}); "
                             "it may still be on the title screen (the bridge starts when a campaign loads)")
        try:
            sock.settimeout(wait)
            sock.sendall(line.encode("utf-8"))
            try:
                sock.shutdown(socket.SHUT_WR)
            except OSError:
                pass
            chunks = []
            deadline = time.monotonic() + wait
            while True:
                if time.monotonic() > deadline:
                    raise socket.timeout()
                chunk = sock.recv(65536)
                if not chunk:
                    break
                chunks.append(chunk)
                if b"\n" in chunk:
                    break
        except socket.timeout:
            raise BridgeDown(f"{self.name} game took the connection but did not answer '{cmd}' within "
                             f"{wait:.0f} s: it is loading, or its window has stopped running")
        except OSError as ex:
            raise BridgeDown(f"{self.name} game dropped the connection ({ex})")
        finally:
            try:
                sock.close()
            except OSError:
                pass
        raw = b"".join(chunks).decode("utf-8", errors="replace").strip()
        if not raw:
            raise BridgeDown(f"{self.name} game closed the connection without an answer to '{cmd}'")
        try:
            response = json.loads(raw.splitlines()[0])
        except ValueError:
            raise BridgeRefused(f"{self.name} game sent something that is not JSON: {raw[:200]}")
        if not response.get("ok"):
            raise BridgeRefused(response.get("error") or "refused")
        return response.get("data") or {}

    def poll(self, cmd, **args):
        """`call`, but returns (data, None) or (None, reason) instead of raising."""
        try:
            return self.call(cmd, **args), None
        except (BridgeDown, BridgeRefused) as ex:
            return None, str(ex)


def settings_from_app(path):
    """(port, token, verbs, launch file) from a copy's launch line; port None when the bridge is off."""
    full = os.path.abspath(os.path.expanduser(path))
    if not os.path.exists(full):
        raise BotError(f"no game copy at {full}")
    install = gameinstall.inspect(full)
    if install is None:
        raise BotError(f"could not read the launch line of {full}")
    raw = install.launch.prop(PORT_PROP)
    port = None
    if raw:
        try:
            port = int(raw)
        except ValueError:
            port = None
    if port is not None and not 0 < port < 65536:
        port = None
    return port, install.launch.prop(TOKEN_PROP), install.launch.prop(VERBS_PROP), install.launch.source


def from_app(name, path, timeout=6.0):
    port, token, verbs, source = settings_from_app(path)
    if port is None:
        raise BotError(f"the {name} copy ({path}) has no test bridge on its launch line ({source}). "
                       f"Turn it on with: coop-mac.sh bridge {name} on")
    return Bridge(name, port, token=token, verbs=verbs, timeout=timeout, source=source)
