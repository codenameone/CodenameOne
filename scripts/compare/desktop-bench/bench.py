#!/usr/bin/env python3
"""In-container harness. Usage: bench.py <rounds> > runs.jsonl   (needs --privileged).

Per round and framework, one cold run (page cache dropped) and one warm run.
Timeline, relative to the app's own first-frame wall-clock marker (ff):
  ff-t0       cold/warm start to first frame, t0 taken just before exec
  ff+2..ff+5  idle CPU over the whole process tree (utime+stime ticks)
  ff+3        idle memory: PSS and RSS summed over the tree (smaps_rollup)
  filtered+2  memory after 50 filter operations (each app does them itself at ff+6)
Same sampling as scripts/embedded/bench/run.sh, in Python."""
import json, os, re, signal, subprocess, sys, time

TICK = os.sysconf('SC_CLK_TCK')
APPS = {
    'codenameone': (['/w/cn1build/BenchApp'], {'BENCH': '1'}, '/w/cn1build/BenchApp'),
    'electron': (['/w/electron-out/benchapp-linux-arm64/benchapp', '--no-sandbox'], {'BENCH': '1'},
                 '/w/electron-out/benchapp-linux-arm64'),
    'tauri': (['/w/tauri/src-tauri/target/release/bench-app'], {}, '/w/tauri/src-tauri/target/release/bench-app'),
    # Arms from Containerfile.arms; an arm whose build was skipped is left out below.
    'swing': (['/w/swing/benchswing/bin/benchswing'], {'BENCH': '1'}, '/w/swing/benchswing'),
    'javafx': (['/w/javafx/benchfx/bin/benchfx'], {'BENCH': '1'}, '/w/javafx/benchfx'),
    'qt': (['/w/qt/bench-qt'], {'BENCH': '1', 'LD_LIBRARY_PATH': '/w/qt/lib', 'QT_QPA_PLATFORM_PLUGIN_PATH': '/w/qt/platforms',
                                'QT_QPA_PLATFORM': 'xcb'}, '/w/qt'),
    'fyne': (['/w/fyne/bench-fyne'], {'BENCH': '1'}, '/w/fyne/bench-fyne'),
    'avalonia': (['/w/avalonia/bench-avalonia'], {'BENCH': '1'}, '/w/avalonia'),
    'flutter': (['/w/flutter/bench_app'], {'BENCH': '1'}, '/w/flutter'),
}
APPS = {k: v for k, v in APPS.items() if os.path.exists(v[2])}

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

def cpu(pids):
    t = 0
    for p in pids:
        try:
            f = open('/proc/%d/stat' % p).read().rsplit(')', 1)[1].split()
            t += int(f[11]) + int(f[12])
        except Exception:
            pass
    return t

def drop_caches():
    os.sync()
    try:
        open('/proc/sys/vm/drop_caches', 'w').write('3'); return
    except OSError:
        pass
    # Rootless container: ask the host driver (run.sh) to drop the VM's page cache.
    open('/ctl/req', 'w').close()
    while not os.path.exists('/ctl/ack'): time.sleep(0.05)
    os.remove('/ctl/ack')

def now(): return time.time()

def run(name, mode):
    cmd, env, _ = APPS[name]
    if mode == 'cold':
        drop_caches()
    log = '/tmp/%s.log' % name
    lf = open(log, 'w')
    t0 = now()
    pr = subprocess.Popen(cmd, stdout=lf, stderr=subprocess.STDOUT, env=dict(os.environ, **env), preexec_fn=os.setsid)
    def marker(key):
        try:
            m = re.search(key + r'\w*_epoch_ms=(\d+)', open(log).read())
            return int(m.group(1)) / 1000.0 if m else None
        except Exception:
            return None
    ff = None
    while now() - t0 < 40 and ff is None:
        ff = marker('first_frame'); time.sleep(0.02)
    res = {'framework': name, 'mode': mode}
    if ff is None:
        res['error'] = 'no first frame'; os.killpg(pr.pid, signal.SIGKILL); return res
    res['start_ms'] = round((ff - t0) * 1000)
    def at(t):
        d = ff + t - now()
        if d > 0: time.sleep(d)
    at(2.0); pids = tree(pr.pid); c0 = cpu(pids); w0 = now()
    at(3.0); res['idle_pss_kb'], res['idle_rss_kb'] = mem(tree(pr.pid)); res['procs'] = len(tree(pr.pid))
    at(5.0); pids = tree(pr.pid); c1 = cpu(pids); w1 = now()
    res['idle_cpu_pct'] = round((c1 - c0) / TICK / (w1 - w0) * 100, 2)
    d = now()
    while now() - d < 20 and marker('filtered') is None: time.sleep(0.05)
    f = marker('filtered')
    if f is None:
        res['error'] = 'no filter marker'
    else:
        d = f + 2 - now()
        if d > 0: time.sleep(d)
        res['filtered_pss_kb'], res['filtered_rss_kb'] = mem(tree(pr.pid))
    os.killpg(pr.pid, signal.SIGKILL); pr.wait()
    time.sleep(1)
    return res

def size(path):
    if os.path.isfile(path): return os.path.getsize(path)
    return sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(path) for f in fs)

def main():
    rounds = int(sys.argv[1])
    xv = subprocess.Popen(['Xvfb', ':99', '-screen', '0', '1280x800x24'], stderr=subprocess.DEVNULL)
    os.environ['DISPLAY'] = ':99'; time.sleep(2)
    sizes = {}
    for n, (_, _, p) in APPS.items():
        tgz = '/tmp/%s.tar.gz' % n
        subprocess.check_call(['tar', 'czf', tgz, '-C', os.path.dirname(p), os.path.basename(p)])
        sizes[n] = {'unpacked_bytes': size(p), 'tar_gz_bytes': os.path.getsize(tgz)}
    print(json.dumps({'sizes': sizes}), flush=True)
    for r in range(rounds):
        for n in APPS:
            for mode in ('cold', 'warm'):
                x = run(n, mode); x['round'] = r + 1
                print(json.dumps(x), flush=True)
    xv.kill()

main()
