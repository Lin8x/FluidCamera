#!/usr/bin/env bash
# Runs a window test on a virtual screen with a window manager and its own D-Bus: linux/tests/run.sh <test.py> <args…>
set -euo pipefail
XDG_RUNTIME_DIR="$(mktemp -d)"; export XDG_RUNTIME_DIR; chmod 700 "$XDG_RUNTIME_DIR"
export HOME="$XDG_RUNTIME_DIR/home" PYTHONDONTWRITEBYTECODE=1; mkdir -p "$HOME"
Xvfb :77 -screen 0 1920x1080x24 +extension GLX >/dev/null 2>&1 & x=$!
export DISPLAY=:77
for _ in $(seq 50); do xdpyinfo >/dev/null 2>&1 && break; sleep 0.1; done
openbox >/dev/null 2>&1 & w=$!
trap 'kill $w $x 2>/dev/null || true; rm -rf "$XDG_RUNTIME_DIR"' EXIT
sleep 0.5
dbus-run-session -- python3 -W ignore "$@"
