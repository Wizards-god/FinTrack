#!/usr/bin/env python3
"""Runs FinTrack on this computer at http://localhost:8383 (reachable from this device only).

Usage: python3 tools/serve.py [--port 8383]

It serves public/ with the same security headers as the Vercel deployment (read straight from
vercel.json), so anything that works here also works on fintrack.parjanya.me.
"""
import functools
import http.server
import json
import os
import sys

PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_PORT = 8383


def security_headers():
    """The headers vercel.json sets, minus HSTS: it only means something over HTTPS, and localhost is plain HTTP."""
    with open(os.path.join(PROJECT_ROOT, "vercel.json"), encoding="utf-8") as config_file:
        config = json.load(config_file)
    return [(header["key"], header["value"])
            for rule in config.get("headers", [])
            for header in rule["headers"]
            if header["key"] != "Strict-Transport-Security"]


SECURITY_HEADERS = security_headers()


class Handler(http.server.SimpleHTTPRequestHandler):
    # Python's defaults get a few of these types wrong, and browsers refuse modules served with the wrong one.
    extensions_map = {
        **http.server.SimpleHTTPRequestHandler.extensions_map,
        ".js": "text/javascript",
        ".webmanifest": "application/manifest+json",
        ".json": "application/json",
    }

    def end_headers(self):
        for name, value in SECURITY_HEADERS:
            self.send_header(name, value)
        self.send_header("Cache-Control", "no-store")  # always serve the files as they are right now
        super().end_headers()

    def log_message(self, format, *args):
        pass  # keep the terminal quiet


def main():
    port = int(sys.argv[sys.argv.index("--port") + 1]) if "--port" in sys.argv else DEFAULT_PORT
    handler = functools.partial(Handler, directory=os.path.join(PROJECT_ROOT, "public"))
    # 127.0.0.1, not 0.0.0.0: other devices on the network can't reach it.
    with http.server.ThreadingHTTPServer(("127.0.0.1", port), handler) as server:
        print(f"FinTrack running at http://localhost:{port}  (Ctrl+C to stop)")
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
