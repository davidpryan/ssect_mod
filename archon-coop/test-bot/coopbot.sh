#!/bin/sh
# Runs the test bot from any folder, e.g.  ./coopbot.sh doctor
HERE="$(cd "$(dirname "$0")" && pwd)"
PYTHONPATH="$HERE${PYTHONPATH:+:$PYTHONPATH}" exec python3 -B -m coopbot "$@"
