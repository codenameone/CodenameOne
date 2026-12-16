import json, os, re, signal, socket, statistics, subprocess, sys, threading, time, urllib.request, platform

ROUNDS = int(sys.argv[1])
HERE = os.path.dirname(os.path.abspath(__file__))
CN1 = os.path.join(HERE, "cn1"); ACT = os.path.join(HERE, "actix")
REPO = os.environ["CN1_REPO"]
PORT = {"cn1": 18080, "actix": 18081}
SRC = {"cn1": os.path.join(CN1, "src/main/java/bench/Api.java"), "actix": os.path.join(ACT, "src/lib.rs")}
MVN = ["mvn", "-o", "-q", "-B", "-Dmaven.repo.local=" + REPO]
PLUGIN = "com.codenameone:codenameone-maven-plugin:8.0-SNAPSHOT:"
CMD = {
  "test": {"cn1": (MVN + ["test"], CN1), "actix": (["cargo", "test", "-q"], ACT)},
  "dev": {"cn1": (MVN + ["process-classes", PLUGIN + "backend"], CN1), "actix": (["cargo", "run", "-q"], ACT)},
  "release": {"cn1": (MVN + ["-DskipTests", "package", PLUGIN + "backend-package"], CN1),
              "actix": (["cargo", "build", "--release", "-q"], ACT)},
}
BIN = {"cn1": os.path.join(CN1, "target/hellobench"), "actix": os.path.join(ACT, "target/release/hellobench")}

def sh(cmd, cwd):
    r = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True)
    if r.returncode: raise SystemExit("FAILED %s\n%s" % (cmd, (r.stdout + r.stderr)[-1500:]))
def timed(cmd, cwd):
    t = time.perf_counter(); sh(cmd, cwd); return time.perf_counter() - t
def get(port, path):
    try:
        with urllib.request.urlopen("http://127.0.0.1:%d%s" % (port, path), timeout=1) as r: return r.read().decode()
    except Exception: return None
def port_free(p):
    s = socket.socket(); s.settimeout(0.2)
    try: s.connect(("127.0.0.1", p)); return False
    except Exception: return True
    finally: s.close()
def kill(proc, port):
    try: os.killpg(proc.pid, signal.SIGTERM)
    except Exception: pass
    for _ in range(100):
        if port_free(port) and proc.poll() is not None: return
        time.sleep(0.1)
    try: os.killpg(proc.pid, signal.SIGKILL)
    except Exception: pass
    proc.wait()
def edit(arm, new):
    s = open(SRC[arm]).read(); cur = re.search(r"Hello, \w+", s).group(0)
    open(SRC[arm], "w").write(s.replace(cur, new))
def rss_mb(pid):
    kids = subprocess.run(["pgrep", "-P", str(pid)], capture_output=True, text=True).stdout.split()
    tot = 0
    for p in [str(pid)] + kids:
        o = subprocess.run(["ps", "-o", "rss=", "-p", p], capture_output=True, text=True).stdout.strip()
        tot += int(o) if o else 0
    return tot / 1024.0
def start(cmd, cwd):
    return subprocess.Popen(cmd, cwd=cwd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
def wait_for(port, path, marker, limit=120):
    t = time.perf_counter()
    while time.perf_counter() - t < limit:
        b = get(port, path)
        if b and marker in b: return time.perf_counter() - t
        time.sleep(0.01)
    raise SystemExit("never served %s" % marker)
def ab(port, path, n, c):
    o = subprocess.run(["ab", "-k", "-q", "-n", str(n), "-c", str(c), "http://127.0.0.1:%d%s" % (port, path)], capture_output=True, text=True).stdout
    rps = float(re.search(r"Requests per second:\s+([\d.]+)", o).group(1))
    failed = int(re.search(r"Failed requests:\s+(\d+)", o).group(1))
    if failed: raise SystemExit("ab failures on %s: %s" % (path, failed))
    return rps

res = {k: {"cn1": [], "actix": []} for k in
       ["test_s", "edit_to_serving_s", "release_build_s", "startup_s", "idle_rss_mb", "peak_rss_mb", "alloc_rps_c1", "alloc_rps_c8", "hello_rps_c8"]}
loads = []
for arm in ("cn1", "actix"):            # untimed warm-up: dependencies, incremental state
    edit(arm, "Hello, v1"); sh(CMD["release"][arm][0], CMD["release"][arm][1])
for rnd in range(1, ROUNDS + 1):
    loads.append(os.getloadavg()[0])
    try:
        for arm in ("cn1", "actix"):    # 2. warm test runs (untimed first run, then timed)
            sh(*CMD["test"][arm]); res["test_s"][arm].append(timed(*CMD["test"][arm]))
        for arm in ("cn1", "actix"):    # 1. edit -> new response served
            if arm == "actix": sh(["cargo", "build", "-q"], ACT)  # debug build state is warm before the edit
            marker = "Hello, r%d" % rnd
            t = time.perf_counter(); edit(arm, marker)
            p = start(*CMD["dev"][arm])
            try: wait_for(PORT[arm], "/hello", marker); res["edit_to_serving_s"][arm].append(time.perf_counter() - t)
            finally: kill(p, PORT[arm])
            edit(arm, "Hello, v1")
        for arm in ("cn1", "actix"):    # 1b. release build after a one-string edit
            res["release_build_s"][arm].append(timed(*CMD["release"][arm]))
        for arm in ("cn1", "actix"):    # 4 + 3. startup, RSS, load
            port = PORT[arm]
            t = time.perf_counter(); p = start([BIN[arm]], HERE + "/cn1" if arm == "cn1" else HERE)
            try:
                wait_for(port, "/hello", "Hello, v1"); res["startup_s"][arm].append(time.perf_counter() - t)
                time.sleep(1.0); res["idle_rss_mb"][arm].append(rss_mb(p.pid))
                peak = [0.0]; stop = threading.Event()
                def sample():
                    while not stop.is_set(): peak[0] = max(peak[0], rss_mb(p.pid)); time.sleep(0.05)
                th = threading.Thread(target=sample); th.start()
                ab(port, "/alloc", 300, 4)  # warm
                res["alloc_rps_c1"][arm].append(ab(port, "/alloc", 1500, 1))
                res["alloc_rps_c8"][arm].append(ab(port, "/alloc", 4000, 8))
                res["hello_rps_c8"][arm].append(ab(port, "/hello", 20000, 8))
                stop.set(); th.join(); res["peak_rss_mb"][arm].append(max(peak[0], rss_mb(p.pid)))
            finally: kill(p, port)
    finally:
        for arm in ("cn1", "actix"): edit(arm, "Hello, v1")
    print("round %d/%d done" % (rnd, ROUNDS), flush=True)

med = {k: {a: statistics.median(v[a]) for a in v} for k, v in res.items()}
rows = [("Edit to new response served (dev run)", "edit_to_serving_s", "s", "lower"),
        ("Release rebuild after one-string edit", "release_build_s", "s", "lower"),
        ("Unit tests, 5 tests, warm", "test_s", "s", "lower"),
        ("Startup to first response (release)", "startup_s", "s", "lower"),
        ("Idle RSS (release)", "idle_rss_mb", "MB", "lower"),
        ("Peak RSS under load (release)", "peak_rss_mb", "MB", "lower"),
        ("/alloc, 10k objects/request, 1 connection", "alloc_rps_c1", "req/s", "higher"),
        ("/alloc, 10k objects/request, 8 connections", "alloc_rps_c8", "req/s", "higher"),
        ("/hello, 8 connections", "hello_rps_c8", "req/s", "higher")]
lines = ["| Measure | Codename One | Actix Web | CN1 / Actix |", "|---|---|---|---|"]
for name, k, unit, _ in rows:
    c, a = med[k]["cn1"], med[k]["actix"]
    lines.append("| %s | %.3g %s | %.3g %s | %.2fx |" % (name, c, unit, a, unit, c / a))
out = {"rounds": ROUNDS, "host": platform.platform(), "machine": platform.machine(), "load_avg_at_round_start": loads,
       "medians": med, "samples": res}
json.dump(out, open(os.path.join(HERE, "results.json"), "w"), indent=1)
open(os.path.join(HERE, "table.md"), "w").write("\n".join(lines) + "\n")
print("\n".join(lines))
