# Two halves of the container measurement. `agent` runs INSIDE the memory-limited server
# container (one arm at a time, server pinned to core 0, VmRSS sampled every 20 ms).
# `load` runs in a sidecar container that shares the server's network namespace but not its
# memory cgroup (oha buffers every response, so inside the 128 MB cap it was OOM-killed itself),
# pinned to core 1. They talk through files in /share.
#   inner.py agent <arm> <binary>      inner.py load <arm>
import json, os, subprocess, sys, threading, time, urllib.request
SH = "/share"; PHASE_S = int(os.environ.get("PHASE_S", "6"))
def rss_kb(pid):
    try:
        for l in open("/proc/%d/status" % pid):
            if l.startswith("VmRSS:"): return int(l.split()[1])
    except Exception: pass
    return 0
def oom_kills():
    try:
        for l in open("/sys/fs/cgroup/memory.events"):
            if l.startswith("oom_kill "): return int(l.split()[1])
    except Exception: pass
    return 0
def get(port, path):
    try:
        with urllib.request.urlopen("http://127.0.0.1:%d%s" % (port, path), timeout=1) as r: return r.read().decode()
    except Exception: return None
def agent(arm, binary):
    port = 18091 if arm.startswith("actix") else 18080
    k0 = oom_kills(); t = time.perf_counter()
    p = subprocess.Popen(["taskset", "-c", "0", binary], cwd="/tmp", stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    r = {"startup_ms": None}
    while time.perf_counter() - t < 20:
        if get(port, "/hello"): r["startup_ms"] = (time.perf_counter() - t) * 1000; break
        time.sleep(0.005)
    open(SH + "/ready", "w").write("1")
    time.sleep(1.0); r["idle_rss_mb"] = rss_kb(p.pid) / 1024.0
    peak = 0
    while not os.path.exists(SH + "/done"):
        peak = max(peak, rss_kb(p.pid)); time.sleep(0.02)
    r["peak_rss_mb"] = peak / 1024.0; r["server_exit"] = p.poll(); r["oom_kills"] = oom_kills() - k0
    if p.poll() is None: p.terminate(); p.wait()
    json.dump(r, open(SH + "/result.json", "w"))
def oha(port, path, c, secs):
    o = subprocess.run(["taskset", "-c", "1", "oha", "--no-tui", "--output-format", "json", "-z", "%ds" % secs, "-c", str(c),
                        "http://127.0.0.1:%d%s" % (port, path)], capture_output=True, text=True).stdout
    try:
        j = json.loads(o); sc = j.get("statusCodeDistribution", {})
        return {"rps": j["summary"]["requestsPerSec"], "ok": sc.get("200", 0), "other": sum(v for k, v in sc.items() if k != "200"),
                "errors": sum(v for k, v in j.get("errorDistribution", {}).items() if "deadline" not in k)}
    except Exception: return {"rps": 0.0, "ok": 0, "other": 0, "errors": -1}
def load(arm):
    port = 18091 if arm.startswith("actix") else 18080
    while not os.path.exists(SH + "/ready"): time.sleep(0.01)
    time.sleep(1.3)
    oha(port, "/alloc", 4, 2)
    res = {}
    for name, path, c in (("hello_c1", "/hello", 1), ("hello_c8", "/hello", 8), ("alloc_c1", "/alloc", 1), ("alloc_c8", "/alloc", 8)):
        res[name] = oha(port, path, c, PHASE_S)
        if res[name]["errors"] != 0 or res[name]["other"]: res[name]["server_alive"] = get(port, "/hello") is not None
    open(SH + "/done", "w").write("1")
    while not os.path.exists(SH + "/result.json"): time.sleep(0.01)
    time.sleep(0.05)
    r = json.load(open(SH + "/result.json")); r.update(res); print(json.dumps(r))
if sys.argv[1] == "agent": agent(sys.argv[2], sys.argv[3])
else: load(sys.argv[2])
