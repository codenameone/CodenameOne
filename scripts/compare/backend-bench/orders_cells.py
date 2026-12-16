# Orders benchmark, one FRESH server process per (endpoint, connections) cell, same container limits and pinning as orders.py.
# Complements the sequential run, where the Codename One server is OOM-killed under the 128 MB cap partway through.
#   WORK=<dir> python3 -I orders_cells.py <rounds>
import json, os, statistics, subprocess, sys, time, importlib.util, platform
HERE = os.path.dirname(os.path.abspath(__file__)); WORK = os.environ["WORK"]; ROUNDS = int(sys.argv[1]); IMAGE = "localhost/cn1-headless"
ARMS = [("cn1", "/tmp/ordersbench-cn1"), ("actix", "/tmp/ordersbench-actix")]
NAMES = ["%s_%s_c%d" % (m, p.split("?")[0].strip("/").replace("/", "_") + ("_list" if "?" in p else ""), c)
         for m, p in (("GET", "/hello"), ("POST", "/orders"), ("GET", "/orders/500"), ("GET", "/orders?limit=100")) for c in (1, 8, 32, 64)]
def sh(cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode: raise SystemExit("FAILED %s\n%s" % (cmd, (r.stdout + r.stderr)[-1500:]))
    return r.stdout
def calib():
    t = time.perf_counter(); sh(["awk", "BEGIN{for(i=0;i<30000000;i++)s+=i*i}"]); return time.perf_counter() - t
def cell(name, arm, binary, ci):
    for f in os.listdir(WORK + "/share"):
        if f != "orders_inner.py": os.remove(os.path.join(WORK + "/share", f))
    time.sleep(0.5)
    ag = subprocess.Popen(["podman", "exec", name, "python3", "/share/orders_inner.py", "agent", arm, binary])
    r = subprocess.run(["podman", "run", "--rm", "--network", "container:" + name, "-v", WORK + "/share:/share", "-e", "PHASE_S=5", "-e", "CELL_I=%s" % ci, IMAGE,
                        "python3", "/share/orders_inner.py", "load", arm], capture_output=True, text=True)
    if r.returncode: open(WORK + "/share/done", "w").write("1"); open(WORK + "/share/result.json", "w").write("{}")
    ag.wait()
    try: return json.loads(r.stdout.strip().splitlines()[-1])
    except Exception: return {"failed": True}
sh(["cp", os.path.join(HERE, "orders_inner.py"), WORK + "/share/orders_inner.py"])
rounds = []
for rnd in range(1, ROUNDS + 1):
    R = {"round": rnd, "load_avg_1m": os.getloadavg()[0], "calib_s": [calib()], "cells": {}}
    name = "oc-srv-r%d" % rnd
    sh(["podman", "run", "-d", "--rm", "--name", name, "--cpus", "3", "--memory", "128m", "-v", WORK + "/bin:/bin2:ro", "-v", WORK + "/share:/share", IMAGE,
        "sh", "-c", "cp /bin2/* /tmp/ && chmod +x /tmp/ordersbench-* && sleep 7200"])
    try:
        time.sleep(3)
        for i, nm in enumerate(NAMES + ["steady"]):
            for arm, b in (ARMS if (rnd + i) % 2 else ARMS[::-1]):     # alternate which arm goes first
                R["cells"].setdefault(arm, {})[nm] = cell(name, arm, b, "steady" if nm == "steady" else i)
    finally: subprocess.run(["podman", "rm", "-f", name], capture_output=True)
    R["calib_s"].append(calib()); R["calib_max_s"] = max(R["calib_s"]); rounds.append(R)
    print("round %d/%d done (calib %.2fs)" % (rnd, ROUNDS, R["calib_max_s"]), flush=True)
    json.dump({"rounds": rounds}, open("/tmp/orders-cells.partial.json", "w"))
fast = min(r["calib_max_s"] for r in rounds); kept = [r for r in rounds if r["calib_max_s"] <= 1.5 * fast]
def med(a, nm, f):
    v = [f(r["cells"][a][nm]) for r in kept]; v = [x for x in v if x is not None]; return statistics.median(v) if v else None
M = {a: {nm: {"rps": med(a, nm, lambda c: c["cell"]["rps"] if "cell" in c else None), "p50_ms": med(a, nm, lambda c: c["cell"]["p50_ms"] if "cell" in c else None),
              "p99_ms": med(a, nm, lambda c: c["cell"]["p99_ms"] if "cell" in c else None),
              "peak_rss_mb": med(a, nm, lambda c: c.get("peak_rss_mb_by_phase", {}).get("cell")),
              "oom_rounds": sum(1 for r in kept if r["cells"][a][nm].get("oom_kills")), "dead_rounds": sum(1 for r in kept if r["cells"][a][nm].get("cell", {}).get("server_alive") is False)} for nm in NAMES}
     for a, _ in ARMS}
for a, _ in ARMS:
    M[a]["steady"] = {"cpu_pct": med(a, "steady", lambda c: c.get("steady_cpu_pct")), "pss_mb": med(a, "steady", lambda c: c.get("steady_pss_mb")),
                      "oom_rounds": sum(1 for r in kept if r["cells"][a]["steady"].get("oom_kills"))}
json.dump({"rounds_run": ROUNDS, "rounds_kept": [r["round"] for r in kept], "rounds_dropped": [r["round"] for r in rounds if r not in kept],
           "host": platform.platform(), "medians": M, "samples": rounds}, open(os.path.join(HERE, "orders-cells-results.json"), "w"), indent=1)
print("done")
