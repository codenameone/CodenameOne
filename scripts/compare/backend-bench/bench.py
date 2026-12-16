import json, os, re, shutil, signal, socket, statistics, subprocess, sys, time, urllib.request, platform

ROUNDS = int(sys.argv[1])
HERE = os.path.dirname(os.path.abspath(__file__))
CN1 = os.path.join(HERE, "cn1"); ACT = os.path.join(HERE, "actix")
REPO = os.environ["CN1_REPO"]; WORK = os.environ["WORK"]          # WORK: scratch dir with cp.txt, bin/, share/
JAVA = os.path.join(os.environ["JAVA_HOME"], "bin")
PORT = {"cn1": 18080, "actix": 18091}
SRC = {"cn1": os.path.join(CN1, "src/main/java/bench/Api.java"), "actix": os.path.join(ACT, "src/lib.rs")}
CP = open(os.path.join(WORK, "cp.txt")).read().strip()            # dependency:build-classpath, computed once
CPTEST = open(os.path.join(WORK, "cptest.txt")).read().strip()
LAUNCHER = os.path.join(REPO, "org/junit/platform/junit-platform-launcher/1.9.3/junit-platform-launcher-1.9.3.jar")
CLASSES = os.path.join(CN1, "target/classes")
JAVAC = [JAVA + "/javac", "-proc:none", "-nowarn", "-source", "8", "-target", "8", "-cp", CLASSES + ":" + CP, "-d", CLASSES, SRC["cn1"]]
RUNNER_DIR = os.path.join(WORK, "runner")
IMAGE = "localhost/cn1-headless"
ARMS_C = [("cn1", "/tmp/cn1"), ("cn1-limit", "/tmp/cn1-limit"), ("actix", "/tmp/actix")]

def sh(cmd, cwd=None):
    r = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True)
    if r.returncode: raise SystemExit("FAILED %s\n%s" % (cmd, (r.stdout + r.stderr)[-1500:]))
    return r.stdout
def timed(cmd, cwd=None):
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
def calib():   # fixed CPU loop, as scripts/embedded/bench/headless/run.sh uses to detect a busy host
    t = time.perf_counter(); sh(["awk", "BEGIN{for(i=0;i<30000000;i++)s+=i*i}"]); return time.perf_counter() - t
def serve_after(cmd, cwd, arm, marker):
    """Spawn the server and time until the new response is served; returns (seconds, proc)."""
    t = time.perf_counter()
    p = subprocess.Popen(cmd, cwd=cwd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, start_new_session=True)
    while time.perf_counter() - t < 60:
        b = get(PORT[arm], "/hello")
        if b and marker in b: return time.perf_counter() - t, p
        time.sleep(0.005)
    kill(p, PORT[arm]); raise SystemExit("never served %s" % marker)

def edit_loop(arm, marker):
    """edit -> compile (javac of the one file / cargo build) -> start -> new response served."""
    if arm == "cn1":
        compile_cmd, run = JAVAC, ([JAVA + "/java", "-cp", CLASSES + ":" + CP, "bench.BackendApplication"], CN1)
    else:
        compile_cmd, run = ["cargo", "build", "-q"], None
    cwd = CN1 if arm == "cn1" else ACT
    edit(arm, marker); c = timed(compile_cmd, cwd)
    if arm == "actix": run = ([os.path.join(ACT, "target/debug/hellobench")], ACT)
    s, p = serve_after(run[0], run[1], arm, marker)
    kill(p, PORT[arm])
    edit(arm, "Hello, v1"); sh(compile_cmd, cwd)       # restore, untimed
    return c, s

def container_round(tag):
    out = {}
    name = "bb-srv-" + tag
    sh(["podman", "run", "-d", "--rm", "--name", name, "--cpus", "2", "--memory", "128m", "-v", WORK + "/bin:/bin2:ro",
        "-v", WORK + "/share:/share", IMAGE, "sh", "-c", "cp /bin2/* /tmp/ && chmod +x /tmp/cn1 /tmp/cn1-limit /tmp/actix && sleep 3600"])
    try:
        for _ in range(200):   # `run -d` returns before the copy and chmod finish; a started binary would be "text file busy"
            if subprocess.run(["podman", "exec", name, "sh", "-c", "test -x /tmp/actix && test -x /tmp/cn1-limit && sleep 0.5"]).returncode == 0: break
            time.sleep(0.1)
        for arm, binary in ARMS_C:
            for f in os.listdir(WORK + "/share"):
                if f != "inner.py": os.remove(os.path.join(WORK + "/share", f))
            ag = subprocess.Popen(["podman", "exec", name, "python3", "/share/inner.py", "agent", arm, binary])
            r = subprocess.run(["podman", "run", "--rm", "--network", "container:" + name, "-v", WORK + "/share:/share",
                                "-e", "PHASE_S=6", IMAGE, "python3", "/share/inner.py", "load", arm], capture_output=True, text=True)
            ag.wait()
            try: out[arm] = json.loads(r.stdout.strip().splitlines()[-1])
            except Exception: raise SystemExit("container arm %s failed: %s" % (arm, r.stderr[-800:]))
        oom = subprocess.run(["podman", "exec", name, "cat", "/sys/fs/cgroup/memory.events"], capture_output=True, text=True).stdout
        out["_cgroup_memory_events"] = oom.split()
    finally:
        subprocess.run(["podman", "rm", "-f", name], capture_output=True)
    return out

for _p in PORT.values():
    if not port_free(_p): raise SystemExit("port %d is in use by something else" % _p)
# ---- one-time, untimed preparation -------------------------------------------------------
shutil.copy(os.path.join(HERE, "inner.py"), WORK + "/share/inner.py")
os.makedirs(RUNNER_DIR, exist_ok=True)
sh([JAVA + "/javac", "-cp", CPTEST + ":" + LAUNCHER, "-d", RUNNER_DIR, os.path.join(CN1, "tools/RunTests.java")])
TESTCMD = {"cn1": ([JAVA + "/java", "-cp", RUNNER_DIR + ":" + CN1 + "/target/test-classes:" + CLASSES + ":" + CPTEST + ":" + LAUNCHER, "RunTests"], CN1),
           "actix": (["cargo", "test", "-q"], ACT)}
edit("cn1", "Hello, v1"); edit("actix", "Hello, v1")
sh(JAVAC); sh(["cargo", "build", "-q"], ACT); sh(["cargo", "test", "-q", "--no-run"], ACT)

rounds = []
for rnd in range(1, ROUNDS + 1):
    R = {"round": rnd, "load_avg_1m": os.getloadavg()[0], "calib_s": [calib()]}
    try:
        for arm in ("cn1", "actix"):            # 1. edit -> new response served, compile and start apart
            c, s = edit_loop(arm, "Hello, r%d" % rnd)
            R.setdefault("edit_compile_s", {})[arm] = c; R.setdefault("edit_start_s", {})[arm] = s
        for arm in ("cn1", "actix"):            # 2. tests already compiled: one untimed run, then the timed one
            sh(*TESTCMD[arm]); R.setdefault("test_s", {})[arm] = timed(*TESTCMD[arm])
        R["calib_s"].append(calib())
        R["container"] = container_round("r%d" % rnd)   # 3. same container, same limits, arms in turn
    finally:
        edit("cn1", "Hello, v1"); edit("actix", "Hello, v1")
    R["calib_s"].append(calib()); R["calib_max_s"] = max(R["calib_s"])
    rounds.append(R); print("round %d/%d done (load %.1f, calib %.2fs)" % (rnd, ROUNDS, R["load_avg_1m"], R["calib_max_s"]), flush=True)
    json.dump({"rounds": rounds}, open(os.path.join(HERE, "results.partial.json"), "w"), indent=1)

fast = min(r["calib_max_s"] for r in rounds)
kept = [r for r in rounds if r["calib_max_s"] <= 1.5 * fast]
def med(f): return statistics.median([f(r) for r in kept])
M = {}
for k in ("edit_compile_s", "edit_start_s", "test_s"):
    M[k] = {a: med(lambda r: r[k][a]) for a in ("cn1", "actix")}
M["edit_total_s"] = {a: med(lambda r: r["edit_compile_s"][a] + r["edit_start_s"][a]) for a in ("cn1", "actix")}
for k in ("idle_rss_mb", "peak_rss_mb", "startup_ms"):
    M[k] = {a: med(lambda r: r["container"][a][k]) for a, _ in ARMS_C}
for k in ("hello_c1", "hello_c8", "alloc_c1", "alloc_c8"):
    M[k + "_rps"] = {a: med(lambda r: r["container"][a][k]["rps"]) for a, _ in ARMS_C}
M["oom_kills_total"] = {a: sum(r["container"][a]["oom_kills"] for r in kept) for a, _ in ARMS_C}
M["rounds_with_request_errors"] = {a: sum(1 for r in kept for k in ("hello_c1", "hello_c8", "alloc_c1", "alloc_c8")
                                          if r["container"][a][k]["errors"] or r["container"][a][k]["other"]) for a, _ in ARMS_C}
out = {"rounds_run": ROUNDS, "rounds_kept": [r["round"] for r in kept], "rounds_dropped": [r["round"] for r in rounds if r not in kept],
       "calibration_fastest_s": fast, "host": platform.platform(), "machine": platform.machine(), "medians": M, "samples": rounds}
json.dump(out, open(os.path.join(HERE, "results.json"), "w"), indent=1)
print(json.dumps(M, indent=1))
