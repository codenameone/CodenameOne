#!/usr/bin/env python3
import json, statistics as st, sys
runs, sizes = [], {}
for l in open(sys.argv[1]):
    d = json.loads(l)
    if 'sizes' in d: sizes = d['sizes']
    else: runs.append(d)
NOTES = "Notes and limits\n\n- Host: Apple silicon Mac, podman machine (12 vCPU, 48 GiB), arm64 Debian bookworm, Xvfb 1280x800, software GL. Numbers are from a VM and a virtual display; only the ratios travel. Caches for cold runs are dropped in the VM by run.sh.\n- Method follows scripts/embedded/bench/run.sh: PSS and RSS from smaps_rollup summed over the app's whole process tree (Electron main, zygote, GPU, renderer, utility; Tauri plus the WebKit web and network processes). Start is measured from exec to a wall-clock first-frame marker the app prints itself (Codename One: first paint; Electron and Tauri: second animation frame after the list renders).\n- Cold and warm start come from separate runs; memory columns are from the warm runs.\n- Sizes: the unpacked application directory or executable, and its .tar.gz. Tauri and Codename One rely on system GTK, WebKitGTK and X11 (not counted); Electron ships Chromium. No installer is built: Tauri is a cargo release build, not the tauri CLI bundler.\n- Codename One is the native Linux desktop build (ParparVM to C, GTK window), not a packaged JVM. The binary links the optional webkit2gtk, but nothing here opens a WebView.\n- Tauri idle CPU of about 78% is measured: WebKitGTK under Xvfb with software rendering keeps repainting. Probably a property of this environment (no GPU, no compositor); it may be lower on a real desktop and was not investigated or tuned. No framework got extra flags beyond --no-sandbox for Electron as root.\n- Not measured: macOS or Windows builds, a real GPU, installers (.deb, .dmg, .msi), battery.\n"
FW = ['codenameone', 'electron', 'tauri']
def vals(fw, key, mode=None):
    return [r[key] for r in runs if r['framework'] == fw and key in r and (mode is None or r['mode'] == mode)]
def stat(v): return {'median': st.median(v), 'min': min(v), 'max': max(v), 'n': len(v)} if v else None
M = [('cold_start_ms', 'start_ms', 'cold', 'Cold start to first frame (ms)'),
     ('warm_start_ms', 'start_ms', 'warm', 'Warm start to first frame (ms)'),
     ('idle_pss_mb', 'idle_pss_kb', 'warm', 'Idle PSS, whole app (MB)'),
     ('idle_rss_mb', 'idle_rss_kb', 'warm', 'Idle RSS, whole app (MB)'),
     ('filtered_pss_mb', 'filtered_pss_kb', 'warm', 'PSS after 50 filters (MB)'),
     ('filtered_rss_mb', 'filtered_rss_kb', 'warm', 'RSS after 50 filters (MB)'),
     ('idle_cpu_pct', 'idle_cpu_pct', 'warm', 'Idle CPU (% of one core)'),
     ('processes', 'procs', 'warm', 'Processes')]
out = {'sizes': sizes, 'metrics': {}, 'errors': [r for r in runs if 'error' in r]}
for name, key, mode, _ in M:
    out['metrics'][name] = {}
    for fw in FW:
        v = vals(fw, key, mode)
        if key.endswith('_kb'): v = [x / 1024 for x in v]
        out['metrics'][name][fw] = stat(v)
json.dump(out, open(sys.argv[2], 'w'), indent=1)
def cell(s, p=1): return 'n/a' if not s else '%.*f (%.*f-%.*f)' % (p, s['median'], p, s['min'], p, s['max'])
L = ['# Desktop app benchmark: Codename One vs Electron vs Tauri', '',
     'Median over %d interleaved rounds, (min-max) in brackets. Last column: Electron / Codename One and Tauri / Codename One.' % max([len(vals(f, 'start_ms', 'warm')) for f in FW]), '',
     '| Metric | Codename One | Electron | Tauri | Electron / CN1 | Tauri / CN1 |', '|---|---|---|---|---|---|']
def ratio(a, b): return 'n/a' if not a or not b or not b['median'] else '%.1fx' % (a['median'] / b['median'])
for fw_key, label in [('unpacked_bytes', 'Unpacked size (MB)'), ('tar_gz_bytes', 'Compressed .tar.gz (MB)')]:
    s = {f: {'median': sizes[f][fw_key] / 1048576, 'min': sizes[f][fw_key] / 1048576, 'max': sizes[f][fw_key] / 1048576} for f in FW if f in sizes}
    L.append('| %s | %s | %s | %s | %s | %s |' % (label, *[('%.1f' % s[f]['median']) if f in s else 'n/a' for f in FW], ratio(s.get('electron'), s.get('codenameone')), ratio(s.get('tauri'), s.get('codenameone'))))
for name, _, _, label in M:
    m = out['metrics'][name]
    L.append('| %s | %s | %s | %s | %s | %s |' % (label, cell(m['codenameone'], 2 if 'cpu' in name else 1), cell(m['electron'], 2 if 'cpu' in name else 1), cell(m['tauri'], 2 if 'cpu' in name else 1), ratio(m['electron'], m['codenameone']), ratio(m['tauri'], m['codenameone'])))
L += ['', 'Errors: %d runs.' % len(out['errors']), '', NOTES]
open(sys.argv[3], 'w').write('\n'.join(L))
print('\n'.join(L))
