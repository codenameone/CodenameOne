# Grid variant of orders_inner.py (many frameworks; every server on 18080 except actix; stderr kept; check mode).
# Container halves of the orders benchmark (same split as inner.py: `agent` inside the capped
# server container, `load` in an oha sidecar sharing its network namespace).
#   orders_inner.py agent <arm> <binary>      orders_inner.py load <arm>
import json, os, subprocess, sys, time, urllib.request, urllib.error
SH = "/share"; PHASE_S = int(os.environ.get("PHASE_S", "6"))
PHASES = [(m, p, c) for m, p in (("GET", "/hello"), ("POST", "/orders"), ("GET", "/orders/500"), ("GET", "/orders?limit=100")) for c in (1, 8, 32, 64)]
# The server's cores and the load generator's. One oha core tops out near 175k requests a second, below what the
# fastest servers answer, so the generator gets two.
SRV_CORES = os.environ.get("SRV_CORES", "0,1"); LOAD_CORES = os.environ.get("LOAD_CORES", "2,3")
def body(n=20, sku="SKU-WIDGET-%06d", qty=2):
    return json.dumps({"customer": "Ada Lovelace", "email": "ada@example.com",
        "address": {"street": "12 Analytical Engine Way", "city": "London", "region": "Greater London", "postalCode": "N1 9GU", "country": "GB"},
        "lines": [{"sku": (sku % j) if "%" in sku else sku, "description": "Widget number %d for the difference engine" % j, "quantity": qty, "unitPrice": 9.5 + j} for j in range(n)]}, separators=(",", ":"))
def put(path, v):    # the shared directory is a VM mount that briefly misses a file the host just deleted
    for _ in range(100):
        try:
            open(path, "w").write(v); return
        except OSError: time.sleep(0.05)
    open(path, "w").write(v)
def rss_kb(pid):
    try:
        for l in open("/proc/%d/status" % pid):
            if l.startswith("VmRSS:"): return int(l.split()[1])
    except Exception: pass
    return 0
def pss_kb(pid):
    try:
        for l in open("/proc/%d/smaps_rollup" % pid):
            if l.startswith("Pss:"): return int(l.split()[1])
    except Exception: pass
    return 0
def ticks(pid):
    try: f = open("/proc/%d/stat" % pid).read().rsplit(")", 1)[1].split(); return int(f[11]) + int(f[12])
    except Exception: return 0
def oom_kills():
    try:
        for l in open("/sys/fs/cgroup/memory.events"):
            if l.startswith("oom_kill "): return int(l.split()[1])
    except Exception: pass
    return 0
def call(port, method, path, data=None):
    req = urllib.request.Request("http://127.0.0.1:%d%s" % (port, path), data=data, method=method, headers={"content-type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=10) as r: return r.status, r.read()
    except urllib.error.HTTPError as e: return e.code, b""
    except Exception: return None, b""
def agent(arm, binary):
    port = 18091 if arm.startswith("actix") else 18080
    k0 = oom_kills(); t = time.perf_counter()
    errf = open("/tmp/srv-err.log", "w"); p = subprocess.Popen(["taskset", "-c", SRV_CORES, binary], cwd="/tmp", stdout=subprocess.DEVNULL, stderr=errf)
    r = {"startup_ms": None}
    while time.perf_counter() - t < 60:
        if call(port, "GET", "/hello")[0] == 200: r["startup_ms"] = (time.perf_counter() - t) * 1000; break
        if p.poll() is not None: break     # killed (e.g. by the cgroup) before it ever answered
        time.sleep(0.005)
    put(SH + "/ready", "1")
    time.sleep(2.0); r["idle_rss_mb"] = rss_kb(p.pid) / 1024.0; r["idle_pss_mb"] = pss_kb(p.pid) / 1024.0
    peaks = {}; allpeak = 0; peakpss = 0; last = ""; t0 = k0t = 0; n = 0
    while not os.path.exists(SH + "/done"):
        v = rss_kb(p.pid); allpeak = max(allpeak, v)
        try: ph = open(SH + "/phase").read().strip()
        except Exception: ph = ""
        if ph: peaks[ph] = max(peaks.get(ph, 0), v)
        n += 1
        if n % 5 == 0: peakpss = max(peakpss, pss_kb(p.pid))
        if ph == "steady" and last != "steady": k0t = ticks(p.pid); t0 = time.perf_counter()
        if last == "steady" and ph != "steady":
            r["steady_cpu_pct"] = (ticks(p.pid) - k0t) / os.sysconf("SC_CLK_TCK") / (time.perf_counter() - t0) * 100; r["steady_pss_mb"] = pss_kb(p.pid) / 1024.0
        last = ph
        time.sleep(0.02)
    r["peak_rss_mb"] = allpeak / 1024.0; r["peak_pss_mb"] = peakpss / 1024.0; r["peak_rss_mb_by_phase"] = {k: v / 1024.0 for k, v in peaks.items()}
    r["server_exit"] = p.poll(); r["oom_kills"] = oom_kills() - k0
    try: r["java_oom"] = open("/tmp/srv-err.log", errors="replace").read().count("OutOfMemory")
    except Exception: r["java_oom"] = 0
    if p.poll() is None: p.terminate(); p.wait()
    json.dump(r, open(SH + "/result.json", "w"))
def oha(port, method, path, c, secs, data=None):
    cmd = ["taskset", "-c", LOAD_CORES, "oha", "--no-tui", "--output-format", "json", "-z", "%ds" % secs, "-c", str(c), "-m", method]
    if data: cmd += ["-H", "content-type: application/json", "-d", data]
    o = subprocess.run(cmd + ["http://127.0.0.1:%d%s" % (port, path)], capture_output=True, text=True).stdout
    try:
        j = json.loads(o); sc = j.get("statusCodeDistribution", {}); lp = j["latencyPercentiles"]
        errs = sum(v for k, v in j.get("errorDistribution", {}).items() if "deadline" not in k); allr = sum(sc.values()) + errs
        # only 200s count: oha's requestsPerSec includes 4xx/5xx and refused connections (a dead server "does" 136k req/s of ECONNREFUSED)
        return {"rps": j["summary"]["requestsPerSec"] * sc.get("200", 0) / allr if allr else 0.0, "rps_all": j["summary"]["requestsPerSec"], "p50_ms": lp["p50"] * 1000, "p99_ms": lp["p99"] * 1000, "ok": sc.get("200", 0),
                "other": sum(v for k, v in sc.items() if k != "200"), "errors": sum(v for k, v in j.get("errorDistribution", {}).items() if "deadline" not in k)}
    except Exception: return {"rps": 0.0, "p50_ms": None, "p99_ms": None, "ok": 0, "other": 0, "errors": -1}
def checks(port):
    c = {"expected_post_total": sum(2 * (9.5 + j) for j in range(20)), "expected_get_total": sum((1 + j % 5) * (9.5 + j) for j in range(20))}
    s, b = call(port, "POST", "/orders", body().encode()); j = json.loads(b) if s == 200 else {}
    c["post_ok"] = s; c["post_total"] = j.get("total"); c["post_lines"] = len(j.get("lines", []))
    c["post_bad_sku"] = call(port, "POST", "/orders", body(sku="").encode())[0]
    c["post_bad_qty"] = call(port, "POST", "/orders", body(qty=0).encode())[0]
    s, b = call(port, "GET", "/orders/500"); c["get_ok"] = s; c["get_total"] = json.loads(b).get("total") if s == 200 else None
    c["get_missing"] = call(port, "GET", "/orders/999999")[0]
    s, b = call(port, "GET", "/orders?limit=100"); c["list_n"] = len(json.loads(b)) if s == 200 else None
    c["list_ids_ok"] = [o["id"] for o in json.loads(b)] == list(range(1, 101)) if s == 200 else None
    c["list_default_n"] = len(json.loads(call(port, "GET", "/orders")[1] or b"[]"))
    c["post_bytes"] = len(body()); c["list_bytes"] = len(b)
    return c
def load(arm):
    port = 18091 if arm.startswith("actix") else 18080
    while not os.path.exists(SH + "/ready"): time.sleep(0.01)
    time.sleep(1.3)
    ci = os.environ.get("CELL_I"); data = body(); res = {}
    if ci == "check":
        res["checks"] = checks(port); put(SH + "/done", "1")
        while not os.path.exists(SH + "/result.json"): time.sleep(0.01)
        time.sleep(0.05); r = json.load(open(SH + "/result.json")); r.update(res); print(json.dumps(r)); return
    if ci is not None:    # one cell on a fresh server: a cell is never judged by what an earlier one did to the heap
        if ci == "steady":
            oha(port, "POST", "/orders", 4, 2, data); put(SH + "/phase", "steady")
            subprocess.run(["taskset", "-c", LOAD_CORES, "oha", "-q", "200", "-z", "10s", "--no-tui", "-c", "4", "-m", "POST", "-H", "content-type: application/json", "-d", data,
                            "http://127.0.0.1:%d/orders" % port], capture_output=True)
            put(SH + "/phase", ""); time.sleep(0.2); put(SH + "/done", "1")
        else:
            m, p, c = PHASES[int(ci)]; oha(port, m, p, 4, 2, data if m == "POST" else None); put(SH + "/phase", "cell")
            res["cell"] = oha(port, m, p, c, PHASE_S, data if m == "POST" else None)
            res["cell"]["server_alive"] = call(port, "GET", "/hello")[0] == 200
            put(SH + "/phase", ""); put(SH + "/done", "1")
        while not os.path.exists(SH + "/result.json"): time.sleep(0.01)
        time.sleep(0.05); r = json.load(open(SH + "/result.json")); r.update(res); print(json.dumps(r)); return
    if ci == "check":
        res["checks"] = checks(port); put(SH + "/done", "1")
        while not os.path.exists(SH + "/result.json"): time.sleep(0.01)
        time.sleep(0.05); r = json.load(open(SH + "/result.json")); r.update(res); print(json.dumps(r)); return
    res = {"checks": checks(port)}
    for m, p, c in ((x[0], x[1], 4) for x in PHASES[::4]): oha(port, m, p, c, 2, data if m == "POST" else None)   # warm-up per endpoint
    for m, p, c in PHASES:
        name = "%s_%s_c%d" % (m, p.split("?")[0].strip("/").replace("/", "_") + ("_list" if "?" in p else ""), c)
        open(SH + "/phase", "w").write(name)
        res[name] = oha(port, m, p, c, PHASE_S, data if m == "POST" else None)
        if res[name]["errors"] != 0 or res[name]["other"]: res[name]["server_alive"] = call(port, "GET", "/orders/1")[0] == 200
    put(SH + "/phase", "steady")     # a busy gateway: 200 req/s for 10 s on POST /orders; CPU% and PSS of the server
    subprocess.run(["taskset", "-c", LOAD_CORES, "oha", "-q", "200", "-z", "10s", "--no-tui", "-c", "4", "-m", "POST", "-H", "content-type: application/json", "-d", data,
                    "http://127.0.0.1:%d/orders" % port], capture_output=True)
    put(SH + "/phase", "")
    time.sleep(0.2)
    put(SH + "/done", "1")
    while not os.path.exists(SH + "/result.json"): time.sleep(0.01)
    time.sleep(0.05)
    r = json.load(open(SH + "/result.json")); r.update(res); print(json.dumps(r))
if sys.argv[1] == "agent": agent(sys.argv[2], sys.argv[3])
else: load(sys.argv[2])
