# Orders benchmark across many frameworks: a FRESH server process per (endpoint, connections) cell, same limits and pinning as
# orders_cells.py (container --cpus 3 --memory 128m, server on cores 0,1, oha on core 2), arm order rotated per (round, cell).
#   WORK=<dir with apps/<arm>/run launchers> python3 -I orders_grid.py <rounds> <arm,arm,...> [check]
# `check` runs the conformance requests once against each arm instead of benchmarking.
import json, os, statistics, subprocess, sys, time, platform
HERE = os.path.dirname(os.path.abspath(__file__)); WORK = os.environ["WORK"]; ROUNDS = int(sys.argv[1]); ARMS = sys.argv[2].split(","); CHECK = len(sys.argv) > 3 and sys.argv[3] == "check"
IMAGE = "localhost/cn1-headless"; PHASE_IDX = [4, 5, 7, 8, 9, 11, 12, 13, 15]     # POST / GET one / list at c1, c8, c64
NAMES = {i: "%s_%s_c%d" % (m, p.split("?")[0].strip("/").replace("/", "_") + ("_list" if "?" in p else ""), c) for i, (m, p, c) in enumerate(
    (m, p, c) for m, p in (("GET", "/hello"), ("POST", "/orders"), ("GET", "/orders/500"), ("GET", "/orders?limit=100")) for c in (1, 8, 32, 64))}
CELLS = [(NAMES[i], i) for i in PHASE_IDX] + [("steady", "steady")]
ENVS = [x for k in ("SRV_CORES", "LOAD_CORES") if k in os.environ for x in ("-e", "%s=%s" % (k, os.environ[k]))]
def sh(cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode: raise SystemExit("FAILED %s\n%s" % (cmd, (r.stdout + r.stderr)[-1500:]))
    return r.stdout
def calib():
    t = time.perf_counter(); sh(["awk", "BEGIN{for(i=0;i<30000000;i++)s+=i*i}"]); return time.perf_counter() - t
def calib_vm(name):
    # The same loop on three of the benchmark's own cores at once, inside the VM: a host building something else slows
    # these long before it slows one loop on the host, and such a round used to pass the filter.
    t = time.perf_counter(); sh(["podman", "exec", name, "sh", "-c", "for c in 0 2 3; do taskset -c $c awk 'BEGIN{for(i=0;i<30000000;i++)s+=i*i}' & done; wait"]); return time.perf_counter() - t
def cell(name, arm, ci):
    for f in os.listdir(WORK + "/share"):
        if f != "grid_inner.py": os.remove(os.path.join(WORK + "/share", f))
    time.sleep(0.5)
    ag = subprocess.Popen(["podman", "exec"] + ENVS + [name, "python3", "/share/grid_inner.py", "agent", arm, "/arms/%s/run" % arm])
    r = subprocess.run(["podman", "run", "--rm", "--network", "container:" + name, "-v", WORK + "/share:/share", "-e", "PHASE_S=5"] + ENVS + [ "-e", "CELL_I=%s" % ci, IMAGE,
                        "python3", "/share/grid_inner.py", "load", arm], capture_output=True, text=True)
    if r.returncode: open(WORK + "/share/done", "w").write("1"); open(WORK + "/share/result.json", "w").write("{}")
    ag.wait()
    try: return json.loads(r.stdout.strip().splitlines()[-1])
    except Exception: return {"failed": True}
def start(tag):
    name = os.environ.get("NAME_PREFIX", "") + "grid-srv-" + tag
    sh(["podman", "run", "-d", "--rm", "--name", name, "--cpus", "3", "--memory", "128m", "-v", WORK + "/apps:/apps:ro", "-v", WORK + "/share:/share", IMAGE,
        "sh", "-c", "mkdir /arms && cp -r /apps/. /arms/ && touch /arms/.ready && sleep 7200"])
    for _ in range(600):
        if subprocess.run(["podman", "exec", name, "test", "-e", "/arms/.ready"]).returncode == 0: break
        time.sleep(0.5)
    return name
os.makedirs(WORK + "/share", exist_ok=True); sh(["cp", os.path.join(HERE, "grid_inner.py"), WORK + "/share/grid_inner.py"])
if CHECK:
    name = start("check")
    try:
        for a in ARMS: print(a, json.dumps(cell(name, a, "check").get("checks")), flush=True)
    finally: subprocess.run(["podman", "rm", "-f", name], capture_output=True)
    sys.exit(0)
rounds = []
for rnd in range(1, ROUNDS + 1):
    R = {"round": rnd, "load_avg_1m": os.getloadavg()[0], "calib_s": [calib()], "cells": {}}
    name = start("r%d" % rnd)
    try:
        for i, (nm, ci) in enumerate(CELLS):
            k = (rnd + i) % len(ARMS); R["calib_s"].append(calib_vm(name))
            for arm in ARMS[k:] + ARMS[:k]:       # rotate which arm goes first, per (round, cell)
                R["cells"].setdefault(arm, {})[nm] = cell(name, arm, ci)
    finally: subprocess.run(["podman", "rm", "-f", name], capture_output=True)
    R["calib_s"].append(calib()); R["calib_max_s"] = max(R["calib_s"]); rounds.append(R)
    print("round %d/%d done (calib %.2fs)" % (rnd, ROUNDS, R["calib_max_s"]), flush=True)
    json.dump({"rounds": rounds}, open(WORK + "/grid.partial.json", "w"))
fast = min(r["calib_max_s"] for r in rounds); kept = [r for r in rounds if r["calib_max_s"] <= 1.5 * fast]
def vals(a, nm, f): return [x for x in (f(r["cells"][a][nm]) for r in kept) if x is not None]
def med(a, nm, f):
    v = vals(a, nm, f); return statistics.median(v) if v else None
def bad(c): return bool(c.get("failed") or c.get("oom_kills") or c.get("java_oom") or c.get("cell", {}).get("server_alive") is False)
M = {}
for a in ARMS:
    allc = [r["cells"][a][nm] for r in kept for nm, _ in CELLS]
    M[a] = {"startup_ms": statistics.median([c["startup_ms"] for c in allc if c.get("startup_ms")] or [0]) or None,
            "idle_rss_mb": statistics.median([c["idle_rss_mb"] for c in allc if "idle_rss_mb" in c] or [0]) or None,
            "idle_pss_mb": statistics.median([c["idle_pss_mb"] for c in allc if "idle_pss_mb" in c] or [0]) or None,
            "oom_cells": sum(1 for c in allc if bad(c)), "cells_run": len(allc)}
    for nm, _ in CELLS[:-1]:
        M[a][nm] = {"rps": med(a, nm, lambda c: c["cell"]["rps"] if "cell" in c else None), "p50_ms": med(a, nm, lambda c: c["cell"]["p50_ms"] if "cell" in c else None),
                    "p99_ms": med(a, nm, lambda c: c["cell"]["p99_ms"] if "cell" in c else None), "peak_rss_mb": med(a, nm, lambda c: c.get("peak_rss_mb_by_phase", {}).get("cell")),
                    "bad_rounds": sum(1 for r in kept if bad(r["cells"][a][nm]) or r["cells"][a][nm].get("cell", {}).get("other") or r["cells"][a][nm].get("cell", {}).get("errors"))}
    M[a]["steady"] = {"cpu_pct": med(a, "steady", lambda c: c.get("steady_cpu_pct")), "pss_mb": med(a, "steady", lambda c: c.get("steady_pss_mb")),
                      "oom_rounds": sum(1 for r in kept if bad(r["cells"][a]["steady"]))}
out = {"rounds_run": ROUNDS, "rounds_kept": [r["round"] for r in kept], "rounds_dropped": [r["round"] for r in rounds if r not in kept], "host": platform.platform(), "arms": ARMS, "medians": M, "samples": rounds}
json.dump(out, open(os.environ.get("OUT", os.path.join(HERE, "orders-grid-results.json")), "w"), indent=1); print("done", out["rounds_kept"])
