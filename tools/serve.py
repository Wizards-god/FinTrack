#!/usr/bin/env python3
"""Runs FinTrack on this computer at http://localhost:8383 (reachable from this device only).

Usage: python3 tools/serve.py [--port 8383]

It serves public/ with the same headers and the same page addresses as the Vercel deployment (both
read straight from vercel.json, rule by rule), so anything that works here also works on
fintrack.parjanya.me.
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


def read_vercel_config():
    with open(os.path.join(PROJECT_ROOT, "vercel.json"), encoding="utf-8") as config_file:
        return json.load(config_file)


def header_rules(config):
    """The "headers" rules from vercel.json, as a list of (source pattern, [(name, value), ...])."""
    rules = []
    for rule in config.get("headers", []):
        headers = [(header["key"], header["value"])
                   for header in rule["headers"]
                   if header["key"] not in SKIPPED_HEADERS]
        rules.append((rule["source"], headers))
    return rules


def rewrite_rules(config):
    """The "rewrites" rules from vercel.json, as a list of (source pattern, destination path)."""
    return [(rule["source"], rule["destination"]) for rule in config.get("rewrites", [])]


VERCEL_CONFIG = read_vercel_config()
HEADER_RULES = header_rules(VERCEL_CONFIG)
REWRITE_RULES = rewrite_rules(VERCEL_CONFIG)

# The special parts of a vercel.json "source" pattern that FinTrack uses (see source_matches).
SPECIAL_PART = re.compile(r"(\(\.\*\)|:\w+\([^)]*\))")


def source_matches(source, path):
    """Whether a vercel.json "source" pattern covers a request path such as "/sw.js".

    Vercel understands a much richer pattern language. This handles the forms FinTrack uses:
      - "(.*)" stands for anything, so "/(.*)" covers every path;
      - ":name(one|two)" stands for any of the words listed, so "/:page(overview|activity)" covers
        "/overview" and "/activity";
      - everything else has to match exactly, so "/sw.js" covers only that one file.
    """
    pattern = ""
    for piece in SPECIAL_PART.split(source):
        if piece == "(.*)":
            pattern += "(.*)"
        elif piece.startswith(":"):
            pattern += piece[piece.index("("):]  # ":page(overview|activity)" → "(overview|activity)"
        else:
            pattern += re.escape(piece)
    return re.fullmatch(pattern, path) is not None


def rewritten(path):
    """The file vercel.json says to serve for this path ("/insights" → "/index.html"), or the path itself."""
    for source, destination in REWRITE_RULES:
        if source_matches(source, path):
            return destination
    return path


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

    def send_head(self):
        # Each page of the app has its own address (/insights, /activity?q=uber), and they all get
        # index.html, the same as on Vercel. The address bar still shows the page's own address.
        address = urllib.parse.urlsplit(self.path)
        file_path = rewritten(address.path)
        if file_path != address.path:
            self.path = file_path + (f"?{address.query}" if address.query else "")
        # A file that doesn't exist gets 404.html with a 404 status, the same as on Vercel.
        if not os.path.exists(self.translate_path(self.path)):
            return self.send_not_found_page()
        return super().send_head()

    def send_not_found_page(self):
        """Answers with public/404.html and status 404, or the plain 404 if that page is missing."""
        page = os.path.join(self.directory, "404.html")
        if not os.path.isfile(page):
            self.send_error(404)
            return None
        body = open(page, "rb")
        self.send_response(404)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(os.fstat(body.fileno()).st_size))
        self.end_headers()
        return body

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


class Server(http.server.ThreadingHTTPServer):
    """Answers each request on its own thread.

    Python lets only 5 connections wait to be answered by default. A browser opening the app asks for
    about 60 small files at once, and the smoke test (tests/smoke) opens several browsers together, so
    with 5 the computer starts refusing connections and pages fail to load. 128 is plenty.
    """
    request_queue_size = 128

    def handle_error(self, request, client_address):
        # A browser that closes a page before a file has finished sending isn't a problem worth a
        # traceback in the terminal; anything else still gets one.
        if isinstance(sys.exc_info()[1], (ConnectionAbortedError, ConnectionResetError, BrokenPipeError)):
            return
        super().handle_error(request, client_address)


class IPv6Server(Server):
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
    with Server(("127.0.0.1", port), handler) as server:
        also_serve_on_ipv6_loopback(port, handler)
        print(f"FinTrack running at http://localhost:{port}  (Ctrl+C to stop)")
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass


if __name__ == "__main__":
    main()
