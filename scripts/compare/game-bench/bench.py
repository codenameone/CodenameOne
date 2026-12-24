#!/usr/bin/env python3
"""In-container harness. Usage: bench.py <rounds> > runs.jsonl   (needs --privileged).

Per round, per arm, per N in (1000, 5000, 20000): one run of BENCH_DUR seconds (default 60). The app measures
frame intervals, simulation-step time and (JVM) GC itself and prints one RESULT line; this harness adds start
time, memory (PSS/RSS of the whole process tree at first frame + 20 s, i.e. mid-run) and sizes. The N=1000 run
of each arm is preceded by a page cache drop and gives the cold start; the others are warm. Whether that drop is
known to have completed is recorded per run (cache_drop), and only a confirmed one counts as a cold start."""
import json, os, re, resource, signal, subprocess, sys, time

N_LIST = tuple(int(x) for x in os.environ.get('BENCH_NS', '1000,5000,20000').split(','))
DUR = int(os.environ.get('BENCH_DUR', '60'))
APPS = {
    'codenameone': (['/w/cn1build/BenchGame'], '/w/cn1build/BenchGame', '/src/cn1.java'),
    'libgdx': (['java', '-jar', '/w/libgdx/target/game-1.jar'], '/w/libgdx/target/game-1.jar', '/src/gdx.java'),
    'godot-csharp': (['/w/godot-mono/godot', '--display-driver', 'x11', '--rendering-driver', 'opengl3', '--path', '/w/godot-cs'],
                     '/w/godot-mono', '/src/Main.cs'),
    'bevy': (['/w/bevy-bin/bench-game'], '/w/bevy-bin/bench-game', '/src/main.rs'),
}

def tree(root):
    kids = {}
    for p in os.listdir('/proc'):
        if p.isdigit():
            try:
                with open('/proc/%s/stat' % p) as f:
                    ppid = int(f.read().rsplit(')', 1)[1].split()[1])
                kids.setdefault(ppid, []).append(int(p))
            except Exception:
                pass
    out, todo = [], [root]
    while todo:
        x = todo.pop(); out.append(x); todo += kids.get(x, [])
    return out

def mem(pids):
    pss = rss = 0
    for p in pids:
        try:
            for l in open('/proc/%d/smaps_rollup' % p):
                if l.startswith('Pss:'): pss += int(l.split()[1])
                elif l.startswith('Rss:'): rss += int(l.split()[1])
        except Exception:
            pass
    return pss, rss

def drop_caches():
    """True only when the drop is known to have completed: the kernel accepted the write, or the host's dropper
    acknowledged a drop that succeeded. A timeout or a failed host drop is False, and the run is not a cold start."""
    os.sync()
    try:
        # The write is what drops the caches; inside 'with' a failure raises here rather than in a destructor.
        with open('/proc/sys/vm/drop_caches', 'w') as f: f.write('3')
        return True
    except OSError:
        pass
    if not os.path.isdir('/ctl'): return False
    # Clear the previous answer first, or every drop after the first returns at once.
    for a in ('/ctl/ack', '/ctl/fail'):
        if os.path.exists(a): os.remove(a)
    open('/ctl/req', 'w').close()
    t = time.time()
    while not (os.path.exists('/ctl/ack') or os.path.exists('/ctl/fail')) and time.time() - t < 10: time.sleep(0.05)
    ok = os.path.exists('/ctl/ack')
    for a in ('/ctl/ack', '/ctl/fail'):
        if os.path.exists(a): os.remove(a)
    return ok

def child_setup():
    # Its own process group, so the whole tree can be killed; and no core dump for any arm, so a crash is
    # recorded (exit) without a dump being written while the next run starts.
    os.setsid()
    resource.setrlimit(resource.RLIMIT_CORE, (0, 0))

def run(name, n, cold):
    cmd = APPS[name][0]
    dropped = drop_caches() if cold else None
    log = '/tmp/%s.log' % name
    lf = open(log, 'w')
    env = dict(os.environ, BENCH_N=str(n), BENCH_DUR=str(DUR), WGPU_BACKEND='gl', LIBGL_ALWAYS_SOFTWARE='1')
    t0 = time.time()
    pr = subprocess.Popen(cmd, stdout=lf, stderr=subprocess.STDOUT, env=env, preexec_fn=child_setup)
    res = {'framework': name, 'n': n, 'cold': cold}
    if cold: res['cache_drop'] = 'done' if dropped else 'unconfirmed'
    ff = None
    while time.time() - t0 < 60 and ff is None and pr.poll() is None:
        m = re.search(r'first_frame_epoch_ms=(\d+)', open(log).read())
        if m: ff = int(m.group(1)) / 1000.0
        time.sleep(0.02)
    if ff is None:
        res['error'] = 'no first frame: ' + open(log).read()[-300:].replace('\n', ' | ')
        try: os.killpg(pr.pid, signal.SIGKILL)
        except Exception: pass
        # Reaped here like a finished run, so the next arm does not start beside a zombie.
        pr.wait(); lf.close()
        return res
    res['start_ms'] = round((ff - t0) * 1000)
    d = ff + 20 - time.time()
    if d > 0: time.sleep(d)
    res['pss_kb'], res['rss_kb'] = mem(tree(pr.pid)); res['procs'] = len(tree(pr.pid))
    end = time.time() + DUR + 60
    while time.time() < end and pr.poll() is None: time.sleep(0.2)
    # How the arm ended by itself: 0, its exit status, or minus the signal that killed it (-11 is a segfault).
    # A run still going at the deadline is killed below and recorded as such.
    rc = pr.poll()
    res['exit'] = rc if rc is not None else 'killed'
    m = re.search(r'RESULT (\{.*\})', open(log).read())
    if m: res.update(json.loads(m.group(1)))
    else: res['error'] = 'no RESULT: ' + open(log).read()[-300:].replace('\n', ' | ')
    try: os.killpg(pr.pid, signal.SIGKILL)
    except Exception: pass
    pr.wait(); lf.close(); time.sleep(1)
    return res

def size(path):
    if os.path.isfile(path): return os.path.getsize(path)
    return sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(path) for f in fs)

def loc(path):
    return sum(1 for l in open(path) if l.strip())

def main():
    rounds = int(sys.argv[1])
    xv = subprocess.Popen(['Xvfb', ':99', '-screen', '0', '1280x800x24', '+extension', 'GLX'], stderr=subprocess.DEVNULL)
    os.environ['DISPLAY'] = ':99'; time.sleep(2)
    sel = os.environ.get('BENCH_ARMS')
    apps = {k: v for k, v in APPS.items() if os.path.exists(v[1]) and (not sel or k in sel.split(','))}
    info = {n: {'unpacked_bytes': size(p), 'loc': loc(src)} for n, (_, p, src) in apps.items()}
    # What this series is: the pacing the Codename One arm ran with (BenchGame.java reads BENCH_CAPPED), and any
    # narrowing of the arms or sizes. aggregate.py reports a capped or narrowed series as a diagnostic one.
    pacing = 'capped' if os.environ.get('BENCH_CAPPED') == '1' else 'uncapped'
    print(json.dumps({'sizes': info, 'skipped': [k for k in APPS if k not in apps], 'pacing': pacing,
                      'arms': sorted(apps), 'ns': list(N_LIST), 'dur': DUR}), flush=True)
    for r in range(rounds):
        # The host is never quiet: record its load average with every round.
        print(json.dumps({'round_load': r + 1, 'loadavg': open('/proc/loadavg').read().split()[:3]}), flush=True)
        for n in apps:
            for N in N_LIST:
                x = run(n, N, N == N_LIST[0]); x['round'] = r + 1
                print(json.dumps(x), flush=True)
    xv.kill()

main()
