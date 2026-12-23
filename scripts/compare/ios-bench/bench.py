#!/usr/bin/env python3
"""Drives ONE iOS simulator with simctl only. Per round and app (rotating order):
terminate, launch, time the app's /frame call (first frame), wait 4 s, read the physical footprint (idle),
release the app's held /go call so it runs 50 filter changes, wait for /done, footprint again."""
import http.server, json, os, re, subprocess, sys, threading, time

HERE = os.path.dirname(os.path.abspath(__file__)); B = HERE + "/build"
DEV = os.environ.get("BENCH_DEVICE", "0E472C6A-9375-4774-9EF0-B2CAA3ECC9FB"); ROUNDS = int(os.environ.get("ROUNDS", "5"))
APPS = {
  "Codename One": ("com.example.bench", B + "/cn1-iphonesimulator/Bench.app"),
  "SwiftUI": ("com.bench.swiftui", B + "/swift-iphonesimulator/SwiftBench.app"),
  "React Native": ("com.bench.rn", B + "/rn-dd-iphonesimulator/Build/Products/Release-iphonesimulator/RNBench.app"),
}
ev = {k: threading.Event() for k in ("frame", "go_in", "release", "done")}; ts = {}

class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        w = self.path.strip("/")
        if w == "frame": ts["frame"] = time.time(); ev["frame"].set()
        elif w == "go": ev["go_in"].set(); ev["release"].wait(60)
        elif w == "done": ev["done"].set()
        self.send_response(200); self.send_header("Content-Length", "2"); self.end_headers(); self.wfile.write(b"ok")

def sh(*a): return subprocess.run(a, capture_output=True, text=True)
def footprint(pid):
    o = sh("footprint", "-p", str(pid)).stdout
    m = re.search(r"Footprint:\s+([\d.]+)\s*(KB|MB|GB)", o)
    if not m: m = re.search(r"phys_footprint:\s+([\d.]+)\s*(KB|MB|GB)", o)
    if not m: return None
    return float(m.group(1)) * {"KB": 1 / 1024, "MB": 1, "GB": 1024}[m.group(2)]

def run_once(name):
    bid = APPS[name][0]
    for e in ev.values(): e.clear()
    sh("xcrun", "simctl", "terminate", DEV, bid); time.sleep(1)
    t0 = time.time()
    out = sh("xcrun", "simctl", "launch", DEV, bid)
    m = re.search(r": (\d+)", out.stdout)
    if not m: return None
    pid = int(m.group(1))
    if not ev["frame"].wait(30): sh("xcrun", "simctl", "terminate", DEV, bid); return None
    r = {"cold_ms": (ts["frame"] - t0) * 1000}
    time.sleep(4); ev["go_in"].wait(10)
    r["idle_mb"] = footprint(pid); ev["release"].set()
    if not ev["done"].wait(60): return None
    time.sleep(2); r["after_mb"] = footprint(pid)
    sh("xcrun", "simctl", "terminate", DEV, bid)
    return r

def main():
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 18765), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    st = sh("xcrun", "simctl", "bootstatus", DEV, "-b")   # boots if needed, once
    for n, (b, app) in APPS.items(): sh("xcrun", "simctl", "install", DEV, app)
    names = list(APPS)
    for n in names: run_once(n)   # warm-up: first launch after install is not representative
    out = open(B + "/runs.jsonl", "w")
    for rd in range(ROUNDS):
        order = names[rd % len(names):] + names[:rd % len(names)]
        for n in order:
            r = run_once(n)
            print(rd, n, r, flush=True)
            if r: out.write(json.dumps(dict(r, round=rd, app=n)) + "\n"); out.flush()
if __name__ == "__main__": main()
