#!/usr/bin/env python3
"""Runs FinTrack on this computer at http://localhost:8383 (reachable from this device only).

Usage: python3 tools/serve.py [--port 8383]

It serves public/ with the same headers as the Vercel deployment (read straight from vercel.json,
rule by rule), so anything that works here also works on fintrack.parjanya.me.
"""
import functools
import http.server
import json
import os
import re
import socket
import sys
import threading
import urllib.parse

PROJECT_ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_PORT = 8383

# Headers from vercel.json that aren't sent here. HSTS only means something over HTTPS, and
# localhost is plain HTTP.
SKIPPED_HEADERS = {"Strict-Transport-Security"}


def header_rules():
    """The "headers" rules from vercel.json, as a list of (source pattern, [(name, value), ...])."""
    with open(os.path.join(PROJECT_ROOT, "vercel.json"), encoding="utf-8") as config_file:
        config = json.load(config_file)
    rules = []
    for rule in config.get("headers", []):
        headers = [(header["key"], header["value"])
                   for header in rule["headers"]
                   if header["key"] not in SKIPPED_HEADERS]
        rules.append((rule["source"], headers))
    return rules


HEADER_RULES = header_rules()


def source_matches(source, path):
    """Whether a vercel.json "source" pattern covers a request path such as "/sw.js".

    Vercel understands a much richer pattern language. This handles the two forms FinTrack uses:
    "(.*)" stands for anything, and everything else has to match exactly. So "/(.*)" covers every
    path, and "/sw.js" covers only that one file.
    """
    literal_pieces = source.split("(.*)")
    pattern = "(.*)".join(re.escape(piece) for piece in literal_pieces)
    return re.fullmatch(pattern, path) is not None


def headers_for(path):
    """Every vercel.json header for this path, as {name: value}. If two rules set the same header, the later rule wins."""
    headers = {}
    for source, rule_headers in HEADER_RULES:
        if source_matches(source, path):
            headers.update(rule_headers)
    return headers


class Handler(http.server.SimpleHTTPRequestHandler):
    # Python's defaults get a few of these types wrong, and browsers refuse modules served with the wrong one.
    extensions_map = {
        **http.server.SimpleHTTPRequestHandler.extensions_map,
        ".js": "text/javascript",
        ".webmanifest": "application/manifest+json",
        ".json": "application/json",
    }

    def end_headers(self):
        path = urllib.parse.urlsplit(self.path).path  # "/sw.js?v=2" → "/sw.js", as Vercel matches it
        headers = headers_for(path)
        # Always serve the files as they are right now, unless vercel.json says otherwise for this
        # path (sw.js gets "no-cache"). Either way there's only ever one Cache-Control header.
        headers.setdefault("Cache-Control", "no-store")
        for name, value in headers.items():
            self.send_header(name, value)
        super().end_headers()

    def log_message(self, format, *args):
        pass  # keep the terminal quiet


class IPv6Server(http.server.ThreadingHTTPServer):
    """The same server, listening on an IPv6 address."""
    address_family = socket.AF_INET6


def also_serve_on_ipv6_loopback(port, handler):
    """Answers on ::1 (IPv6's name for this computer) too, in the background.

    Browsers try "localhost" over IPv6 first. With nothing listening there, Windows takes a moment to
    give up and fall back to 127.0.0.1, on every connection, which makes the app slow to open here.
    ::1 is still this computer only. If the computer has no IPv6, this quietly does nothing.
    """
    try:
        server = IPv6Server(("::1", port), handler)
    except OSError:
        return
    threading.Thread(target=server.serve_forever, daemon=True).start()


def main():
    port = int(sys.argv[sys.argv.index("--port") + 1]) if "--port" in sys.argv else DEFAULT_PORT
    handler = functools.partial(Handler, directory=os.path.join(PROJECT_ROOT, "public"))
    # 127.0.0.1 and ::1, not 0.0.0.0: other devices on the network can't reach it.
    with http.server.ThreadingHTTPServer(("127.0.0.1", port), handler) as server:
        also_serve_on_ipv6_loopback(port, handler)
        print(f"FinTrack running at http://localhost:{port}  (Ctrl+C to stop)")
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
