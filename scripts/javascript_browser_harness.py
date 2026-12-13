#!/usr/bin/env python3
"""
Serve a JavaScript-port browser bundle and capture CN1SS/browser logs.
"""

from __future__ import annotations

import argparse
import http.server
import json
import mimetypes
import socketserver
import sys
import threading
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path


PROBE_JS = r"""
(function() {
  function stringify(value) {
    if (typeof value === 'string') {
      return value;
    }
    try {
      return JSON.stringify(value);
    } catch (err) {
      return String(value);
    }
  }

  var logSendDisabled = false;
  var logQueue = '';
  var logFlushScheduled = false;

  function flushLogs() {
    logFlushScheduled = false;
    if (logSendDisabled || !logQueue) {
      return;
    }
    var payload = logQueue;
    logQueue = '';
    try {
      if (navigator.sendBeacon) {
        var blob = new Blob([payload], { type: 'text/plain' });
        if (navigator.sendBeacon('/__cn1__/log', blob)) {
          return;
        }
      }
    } catch (err) {}
    fetch('/__cn1__/log', {
      method: 'POST',
      headers: { 'Content-Type': 'text/plain' },
      body: payload,
      keepalive: true
    }).catch(function() {
      logSendDisabled = true;
    });
  }

  function send(line) {
    if (logSendDisabled) {
      return;
    }
    logQueue += String(line) + "\n";
    if (!logFlushScheduled) {
      logFlushScheduled = true;
      setTimeout(flushLogs, 50);
    }
  }

  var screenshotStartSent = false;
  function detectPhaseMarkerFromConsole(line) {
    if (line.indexOf('CN1SS:INFO:suite starting test=') >= 0 && !screenshotStartSent) {
      screenshotStartSent = true;
      send('PARPAR:DIAG:SCREENSHOT_START:source=cn1ss_suite_start');
    }
  }

  ['log', 'warn', 'error'].forEach(function(level) {
    var original = console[level];
    console[level] = function() {
      var line = Array.prototype.map.call(arguments, stringify).join(' ');
      send(line);
      detectPhaseMarkerFromConsole(line);
      if (original) {
        original.apply(console, arguments);
      }
    };
  });

  window.addEventListener('error', function(event) {
    send('BROWSER:ERROR:' + stringify(event.message || event.error || event));
  });
  window.addEventListener('unhandledrejection', function(event) {
    send('BROWSER:REJECTION:' + stringify(event.reason || event));
  });

  var lastState = '';
  setInterval(function() {
    var state = 'initialized=' + (!!window.cn1Initialized) + ' started=' + (!!window.cn1Started);
    if (state !== lastState) {
      lastState = state;
      send('BROWSER:STATE:' + state);
    }
    if (window.__parparError) {
      send('BROWSER:PARPAR_ERROR:' + stringify(window.__parparError));
    }
    if (window.__parparResult) {
      send('BROWSER:PARPAR_RESULT:' + stringify(window.__parparResult));
    }
  }, 1000);

  send('BROWSER:READY');
  send('PARPAR:DIAG:BOOT:probe=ready');
})();
"""


class HarnessState:
    def __init__(self, serve_dir: Path, log_file: Path, finished_marker: str,
                 base_path: str = "/", proxy_hits_file: Path | None = None):
        self.serve_dir = serve_dir
        self.log_file = log_file
        self.finished_marker = finished_marker
        self.finished = threading.Event()
        self.base_path = base_path
        self.proxy_hits_file = proxy_hits_file
        self.hits_lock = threading.Lock()

    def record_proxy_hit(self, method: str, target: str, status: int) -> None:
        if self.proxy_hits_file is None:
            return
        with self.hits_lock:
            with self.proxy_hits_file.open("a", encoding="utf-8") as out:
                out.write(f"{method} {status} {target}\n")

    def append_log(self, text: str) -> None:
        self.log_file.parent.mkdir(parents=True, exist_ok=True)
        with self.log_file.open("a", encoding="utf-8") as out:
            out.write(text)
        if self.finished_marker and self.finished_marker in text:
            self.finished.set()


# WebAssembly.instantiateStreaming rejects a response whose Content-Type is not
# application/wasm, and older Python releases have no mapping for the extension.
mimetypes.add_type("application/wasm", ".wasm")


def create_handler(state: HarnessState):
    class Handler(http.server.SimpleHTTPRequestHandler):
        def __init__(self, *args, **kwargs):
            super().__init__(*args, directory=str(state.serve_dir), **kwargs)

        def log_message(self, fmt: str, *args) -> None:
            sys.stderr.write("[javascript-browser-harness] " + (fmt % args) + "\n")

        def _strip_base_path(self) -> bool:
            # The page is served under state.base_path (e.g. /myapp/), the way a
            # WAR is served under its context path, so a URL the bundle resolves
            # against the server root instead of the page 404s here as it would
            # in Tomcat. Only the harness's own /__cn1__/ endpoints live at root.
            if self.path.startswith("/__cn1__/") or state.base_path == "/":
                return True
            if self.path.startswith(state.base_path):
                self.path = "/" + self.path[len(state.base_path):]
                return True
            if self.path + "/" == state.base_path:
                self.send_response(301)
                self.send_header("Location", state.base_path)
                self.end_headers()
                return False
            self.send_error(404, "outside " + state.base_path)
            return False

        def _cors_proxy(self, method: str) -> bool:
            # The minimal CORS proxy protocol the generated wrappers serve
            # (JavaScriptProxyPackager): <page dir>/cn1-cors-proxy?_target=<url>.
            # The request is forwarded to _target and the body passed back from
            # the page's own origin. Every hit is recorded so the run fails when
            # the app never routed its cross-origin request through here.
            parsed = urllib.parse.urlsplit(self.path)
            if parsed.path != "/cn1-cors-proxy":
                return False
            targets = urllib.parse.parse_qs(parsed.query).get("_target")
            if not targets or not targets[0].startswith(("http://", "https://")):
                self.send_error(400, "missing _target")
                return True
            target = targets[0]
            length = int(self.headers.get("Content-Length", "0") or "0")
            body = self.rfile.read(length) if length > 0 else None
            headers = {PROXIED_HEADER: "1"}
            for name in ("Content-Type", "Accept", "Authorization"):
                if self.headers.get(name):
                    headers[name] = self.headers[name]
            request = urllib.request.Request(target, data=body, headers=headers, method=method)
            try:
                with urllib.request.urlopen(request, timeout=30) as response:
                    status = response.status
                    content_type = response.headers.get("Content-Type", "application/octet-stream")
                    payload = response.read()
            except urllib.error.HTTPError as err:
                status = err.code
                content_type = err.headers.get("Content-Type", "text/plain")
                payload = err.read()
            except Exception as err:  # noqa: BLE001 - report any upstream failure
                status = 502
                content_type = "text/plain; charset=utf-8"
                payload = ("cn1-cors-proxy: " + str(err)).encode("utf-8")
            state.record_proxy_hit(method, target, status)
            sys.stderr.write(f"[javascript-browser-harness] CORS proxy {method} {target} -> {status}\n")
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)
            return True

        def do_HEAD(self) -> None:
            if self._strip_base_path():
                super().do_HEAD()

        def do_GET(self) -> None:
            if not self._strip_base_path():
                return
            if self._cors_proxy("GET"):
                return
            if self.path == "/__cn1__/probe.js":
                payload = PROBE_JS.encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/javascript; charset=utf-8")
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)
                return
            if self.path == "/__cn1__/health":
                payload = json.dumps({"ready": True}).encode("utf-8")
                self.send_response(200)
                self.send_header("Content-Type", "application/json; charset=utf-8")
                self.send_header("Content-Length", str(len(payload)))
                self.end_headers()
                self.wfile.write(payload)
                return
            super().do_GET()

        def do_POST(self) -> None:
            if not self._strip_base_path():
                return
            if self._cors_proxy("POST"):
                return
            if self.path != "/__cn1__/log":
                self.send_error(404)
                return
            length = int(self.headers.get("Content-Length", "0"))
            data = self.rfile.read(length).decode("utf-8", errors="replace")
            state.append_log(data)
            self.send_response(204)
            self.end_headers()

    return Handler


CROSS_ORIGIN_BODY = b"cn1-cors-proxy-ok"
# The headless browser runs with --disable-web-security
# (run-javascript-headless-browser.mjs), so a DIRECT cross-origin request is not
# refused there. The second origin therefore answers its real body only when
# the request arrived through the harness proxy, which adds this header.
PROXIED_HEADER = "X-CN1-Harness-Proxied"
DIRECT_BODY = b"cn1-cors-direct-not-proxied"


class CrossOriginHandler(http.server.BaseHTTPRequestHandler):
    """A second origin (another port) that sends NO CORS headers.

    A real browser refuses to hand its responses to the page directly. The CI
    browser does not enforce that, so the app reads CROSS_ORIGIN_BODY only when
    the request went through the page's own cn1-cors-proxy (PROXIED_HEADER).
    """

    def log_message(self, fmt: str, *args) -> None:
        sys.stderr.write("[javascript-browser-harness:cross-origin] " + (fmt % args) + "\n")

    def do_GET(self) -> None:
        if urllib.parse.urlsplit(self.path).path != "/cn1-cors-target":
            self.send_error(404)
            return
        body = CROSS_ORIGIN_BODY if self.headers.get(PROXIED_HEADER) == "1" else DIRECT_BODY
        self.send_response(200)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--serve-dir", required=True)
    parser.add_argument("--log-file", required=True)
    parser.add_argument("--url-file", required=True)
    parser.add_argument("--finished-marker", default="CN1SS:SUITE:FINISHED")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=0)
    parser.add_argument("--base-path", default="/",
                        help="URL path the page is served under, e.g. /myapp/")
    parser.add_argument("--proxy-hits-file",
                        help="append one line per cn1-cors-proxy request")
    parser.add_argument("--cross-origin-url-file",
                        help="start a CORS-less second origin and write its probe URL here")
    args = parser.parse_args()

    base_path = "/" + args.base_path.strip("/") + "/" if args.base_path.strip("/") else "/"
    state = HarnessState(Path(args.serve_dir), Path(args.log_file), args.finished_marker,
                         base_path,
                         Path(args.proxy_hits_file) if args.proxy_hits_file else None)
    handler = create_handler(state)

    class ThreadingTCPServer(socketserver.ThreadingMixIn, socketserver.TCPServer):
        allow_reuse_address = True
        daemon_threads = True

    if args.cross_origin_url_file:
        cross = ThreadingTCPServer((args.host, 0), CrossOriginHandler)
        threading.Thread(target=cross.serve_forever, daemon=True).start()
        Path(args.cross_origin_url_file).write_text(
            f"http://{args.host}:{cross.server_address[1]}/cn1-cors-target", encoding="utf-8")

    with ThreadingTCPServer((args.host, args.port), handler) as httpd:
        url = f"http://{args.host}:{httpd.server_address[1]}{base_path}"
        Path(args.url_file).write_text(url, encoding="utf-8")
        print(url, flush=True)
        try:
            httpd.serve_forever()
        except KeyboardInterrupt:
            return 0
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
