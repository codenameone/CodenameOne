#!/usr/bin/env python3
"""In-container harness. Usage: bench.py <rounds> > runs.jsonl   (needs --privileged).

Per round, per arm, per N in (1000, 5000, 20000): one run of BENCH_DUR seconds (default 60). The app measures
frame intervals, simulation-step time and (JVM) GC itself and prints one RESULT line; this harness adds start
time, memory (PSS/RSS of the whole process tree at first frame + 20 s, i.e. mid-run) and sizes. The N=1000 run
of each arm is preceded by a page cache drop and gives the cold start; the others are warm."""
import json, os, re, signal, subprocess, sys, time

N_LIST = tuple(int(x) for x in os.environ.get('BENCH_NS', '1000,5000,20000').split(','))
DUR = int(os.environ.get('BENCH_DUR', '60'))
APPS = {
    'codenameone': (['/w/cn1build/BenchGame'], '/w/cn1build/BenchGame', '/src/cn1.java'),
    'libgdx': (['java', '-jar', '/w/libgdx/target/game-1.jar'], '/w/libgdx/target/game-1.jar', '/src/gdx.java'),
    'godot-gdscript': (['/w/godot-bin/godot', '--display-driver', 'x11', '--rendering-driver', 'opengl3', '--path', '/w/godot'],
                       '/w/godot-bin/godot', '/src/main.gd'),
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
    os.sync()
    try:
        open('/proc/sys/vm/drop_caches', 'w').write('3'); return
    except OSError:
        pass
    if not os.path.isdir('/ctl'): return
    # Clear the previous acknowledgement first, or every drop after the first returns at once.
    if os.path.exists('/ctl/ack'): os.remove('/ctl/ack')
    open('/ctl/req', 'w').close()
    t = time.time()
    while not os.path.exists('/ctl/ack') and time.time() - t < 4: time.sleep(0.05)
    if os.path.exists('/ctl/ack'): os.remove('/ctl/ack')

def run(name, n, cold):
    cmd = APPS[name][0]
    if cold: drop_caches()
    log = '/tmp/%s.log' % name
    lf = open(log, 'w')
    env = dict(os.environ, BENCH_N=str(n), BENCH_DUR=str(DUR), WGPU_BACKEND='gl', LIBGL_ALWAYS_SOFTWARE='1')
    t0 = time.time()
    pr = subprocess.Popen(cmd, stdout=lf, stderr=subprocess.STDOUT, env=env, preexec_fn=os.setsid)
    res = {'framework': name, 'n': n, 'cold': cold}
    ff = None
    while time.time() - t0 < 60 and ff is None and pr.poll() is None:
        m = re.search(r'first_frame_epoch_ms=(\d+)', open(log).read())
        if m: ff = int(m.group(1)) / 1000.0
        time.sleep(0.02)
    if ff is None:
        res['error'] = 'no first frame: ' + open(log).read()[-300:].replace('\n', ' | ')
        try: os.killpg(pr.pid, signal.SIGKILL)
        except Exception: pass
        return res
    res['start_ms'] = round((ff - t0) * 1000)
    d = ff + 20 - time.time()
    if d > 0: time.sleep(d)
    res['pss_kb'], res['rss_kb'] = mem(tree(pr.pid)); res['procs'] = len(tree(pr.pid))
    end = time.time() + DUR + 60
    while time.time() < end and pr.poll() is None: time.sleep(0.2)
    m = re.search(r'RESULT (\{.*\})', open(log).read())
    if m: res.update(json.loads(m.group(1)))
    else: res['error'] = 'no RESULT: ' + open(log).read()[-300:].replace('\n', ' | ')
    try: os.killpg(pr.pid, signal.SIGKILL)
    except Exception: pass
    pr.wait(); time.sleep(1)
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
    print(json.dumps({'sizes': info, 'skipped': [k for k in APPS if k not in apps]}), flush=True)
    for r in range(rounds):
        # The host is never quiet: record its load average with every round.
        print(json.dumps({'round_load': r + 1, 'loadavg': open('/proc/loadavg').read().split()[:3]}), flush=True)
        for n in apps:
            for N in N_LIST:
                x = run(n, N, N == N_LIST[0]); x['round'] = r + 1
                print(json.dumps(x), flush=True)
    xv.kill()

main()
