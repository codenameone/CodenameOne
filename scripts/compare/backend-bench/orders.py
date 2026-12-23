# Orders (realistic JSON service) benchmark driver: native ParparVM server vs native Actix, one
# capped Linux container, arms interleaved per round, load-calibrated rounds.
#   WORK=<dir with bin/ordersbench-cn1, bin/ordersbench-actix, share/> python3 -I orders.py <rounds>
import json, os, re, statistics, subprocess, sys, time, platform
ROUNDS = int(sys.argv[1]); HERE = os.path.dirname(os.path.abspath(__file__)); WORK = os.environ["WORK"]; IMAGE = "localhost/cn1-headless"
ARMS = [("cn1", "/tmp/ordersbench-cn1"), ("actix", "/tmp/ordersbench-actix")]
def sh(cmd):
    r = subprocess.run(cmd, capture_output=True, text=True)
    if r.returncode: raise SystemExit("FAILED %s\n%s" % (cmd, (r.stdout + r.stderr)[-1500:]))
    return r.stdout
def calib():
    t = time.perf_counter(); sh(["awk", "BEGIN{for(i=0;i<30000000;i++)s+=i*i}"]); return time.perf_counter() - t
def container_round(tag, order):
    out = {}; name = "ob-srv-" + tag
    sh(["podman", "run", "-d", "--rm", "--name", name, "--cpus", "3", "--memory", "128m", "-v", WORK + "/bin:/bin2:ro", "-v", WORK + "/share:/share",
        IMAGE, "sh", "-c", "cp /bin2/* /tmp/ && chmod +x /tmp/ordersbench-* && sleep 3600"])
    try:
        for _ in range(200):
            if subprocess.run(["podman", "exec", name, "sh", "-c", "test -x /tmp/ordersbench-actix && test -x /tmp/ordersbench-cn1 && sleep 0.5"]).returncode == 0: break
            time.sleep(0.1)
        for arm, binary in order:
            for f in os.listdir(WORK + "/share"):
                if f != "orders_inner.py": os.remove(os.path.join(WORK + "/share", f))
            ag = subprocess.Popen(["podman", "exec", name, "python3", "/share/orders_inner.py", "agent", arm, binary])
            r = subprocess.run(["podman", "run", "--rm", "--network", "container:" + name, "-v", WORK + "/share:/share", "-e", "PHASE_S=6", IMAGE,
                                "python3", "/share/orders_inner.py", "load", arm], capture_output=True, text=True)
            if r.returncode: open(WORK + "/share/done", "w").write("1")   # never leave the agent waiting
            ag.wait()
            try: out[arm] = json.loads(r.stdout.strip().splitlines()[-1])
            except Exception: raise SystemExit("arm %s failed: %s" % (arm, r.stderr[-800:]))
        out["_cgroup_memory_events"] = subprocess.run(["podman", "exec", name, "cat", "/sys/fs/cgroup/memory.events"], capture_output=True, text=True).stdout.split()
    finally: subprocess.run(["podman", "rm", "-f", name], capture_output=True)
    return out
sh(["cp", os.path.join(HERE, "orders_inner.py"), WORK + "/share/orders_inner.py"])
rounds = []
for rnd in range(1, ROUNDS + 1):
    R = {"round": rnd, "load_avg_1m": os.getloadavg()[0], "calib_s": [calib()]}
    order = ARMS if rnd % 2 else ARMS[::-1]      # alternate which arm goes first
    R["order"] = [a for a, _ in order]
    R["container"] = container_round("r%d" % rnd, order)
    R["calib_s"].append(calib()); R["calib_max_s"] = max(R["calib_s"]); rounds.append(R)
    print("round %d/%d done (load %.1f, calib %.2fs)" % (rnd, ROUNDS, R["load_avg_1m"], R["calib_max_s"]), flush=True)
    json.dump({"rounds": rounds}, open(os.path.join(HERE, "orders-results.partial.json"), "w"), indent=1)
fast = min(r["calib_max_s"] for r in rounds); kept = [r for r in rounds if r["calib_max_s"] <= 1.5 * fast]
def med(f):
    v = [x for x in (f(r) for r in kept) if x is not None]
    return statistics.median(v) if v else None
phases = [k for k in kept[0]["container"]["cn1"] if re.match(r"(POST|GET)_", k)]
M = {a: {"idle_rss_mb": med(lambda r: r["container"][a]["idle_rss_mb"]), "peak_rss_mb": med(lambda r: r["container"][a]["peak_rss_mb"]),
         "startup_ms": med(lambda r: r["container"][a]["startup_ms"]), "idle_pss_mb": med(lambda r: r["container"][a]["idle_pss_mb"]), "peak_pss_mb": med(lambda r: r["container"][a]["peak_pss_mb"]), "steady_cpu_pct": med(lambda r: r["container"][a]["steady_cpu_pct"]), "steady_pss_mb": med(lambda r: r["container"][a]["steady_pss_mb"]), "oom_kills": sum(r["container"][a]["oom_kills"] for r in kept), "rounds_with_oom": sum(1 for r in kept if r["container"][a]["oom_kills"]),
         "phases": {p: {"rps": med(lambda r: r["container"][a][p]["rps"]), "p50_ms": med(lambda r: r["container"][a][p]["p50_ms"]),
                        "p99_ms": med(lambda r: r["container"][a][p]["p99_ms"]), "peak_rss_mb": med(lambda r: r["container"][a]["peak_rss_mb_by_phase"].get(p, 0)),
                        "dead_rounds": sum(1 for r in kept if r["container"][a][p].get("server_alive") is False), "bad_rounds": sum(1 for r in kept if r["container"][a][p]["errors"] or r["container"][a][p]["other"])} for p in phases}}
     for a, _ in ARMS}
out = {"rounds_run": ROUNDS, "rounds_kept": [r["round"] for r in kept], "rounds_dropped": [r["round"] for r in rounds if r not in kept],
       "calibration_fastest_s": fast, "host": platform.platform(), "medians": M, "samples": rounds}
json.dump(out, open(os.path.join(HERE, "orders-results.json"), "w"), indent=1); print("done", out["rounds_kept"])
