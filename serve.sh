#!/bin/sh
# Starts FinTrack at http://localhost:8383 (also works in Termux on Android)
cd "$(dirname "$0")" && exec python3 tools/serve.py "$@"
