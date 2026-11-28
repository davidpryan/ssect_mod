"""Small helpers shared by every module: Starsector's loose JSON, printing, waiting, hashing."""

import hashlib
import json
import os
import re
import sys
import time


class BotError(Exception):
    """A failure the bot can explain in one sentence. Printed without a traceback."""


def say(message, *, err=False):
    stream = sys.stderr if err else sys.stdout
    stream.write(message + "\n")
    stream.flush()


def expand(path):
    """~ and $VARS expanded, then made absolute. None stays None."""
    if path is None:
        return None
    return os.path.abspath(os.path.expandvars(os.path.expanduser(str(path))))


# ---- Starsector's JSON ------------------------------------------------------------------------

def strip_loose_json(text):
    """Starsector's JSON allows # and // comments and trailing commas; json.loads does not.

    Comments are removed outside strings only, then trailing commas before } or ] are dropped.
    """
    out = []
    i, n = 0, len(text)
    in_string = False
    while i < n:
        c = text[i]
        if in_string:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(text[i + 1])
                i += 2
                continue
            if c == '"':
                in_string = False
            i += 1
            continue
        if c == '"':
            in_string = True
            out.append(c)
            i += 1
            continue
        if c == "#" or (c == "/" and i + 1 < n and text[i + 1] == "/"):
            while i < n and text[i] not in "\r\n":
                i += 1
            continue
        if c == "/" and i + 1 < n and text[i + 1] == "*":
            end = text.find("*/", i + 2)
            i = n if end < 0 else end + 2
            continue
        out.append(c)
        i += 1
    return re.sub(r",(\s*[}\]])", r"\1", "".join(out))


def loads_loose(text):
    return json.loads(strip_loose_json(text))


def load_loose_file(path):
    with open(path, encoding="utf-8", errors="replace") as handle:
        return loads_loose(handle.read())


# ---- waiting ----------------------------------------------------------------------------------

def wait_until(predicate, timeout, every=1.0, clock=time.monotonic, sleep=time.sleep):
    """Calls predicate until it returns something truthy or the timeout passes.

    Returns (value, waited_seconds). value is the last result (falsy on timeout). Exceptions from
    the predicate count as "not yet" and the last one is re-raised only if nothing ever succeeded and
    the deadline passed with every call failing.
    """
    start = clock()
    last_error = None
    value = None
    while True:
        try:
            value = predicate()
            last_error = None
            if value:
                return value, clock() - start
        except Exception as ex:  # noqa: BLE001 - a poll that throws is "not yet"
            last_error = ex
        if clock() - start >= timeout:
            if last_error is not None and not value:
                raise last_error
            return value, clock() - start
        sleep(every)


# ---- files ------------------------------------------------------------------------------------

def tree_digest(root, skip_names=("enabled_mods.json",)):
    """One SHA-256 over every file under root (relative path + bytes), so two copies can be compared."""
    digest = hashlib.sha256()
    for folder, dirs, files in os.walk(root):
        dirs.sort()
        for name in sorted(files):
            if name in skip_names or name == ".DS_Store":
                continue
            path = os.path.join(folder, name)
            rel = os.path.relpath(path, root).replace(os.sep, "/")
            digest.update(rel.encode("utf-8") + b"\0")
            with open(path, "rb") as handle:
                for chunk in iter(lambda: handle.read(1 << 20), b""):
                    digest.update(chunk)
            digest.update(b"\0")
    return digest.hexdigest()


def write_json(path, value):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    tmp = path + ".tmp"
    with open(tmp, "w", encoding="utf-8") as handle:
        json.dump(value, handle, indent=2, sort_keys=True)
        handle.write("\n")
    os.replace(tmp, path)


def read_json(path, default=None):
    try:
        with open(path, encoding="utf-8") as handle:
            return json.load(handle)
    except FileNotFoundError:
        return default


def stamp():
    return time.strftime("%Y%m%d-%H%M%S")
