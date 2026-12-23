#!/usr/bin/env python3
"""Usage: aggregate.py runs.jsonl results.json RESULTS.md  -- RESULTS.md = head.md (hand-written analysis) + table + notes."""
import json, os, statistics as st, sys
HERE = os.path.dirname(os.path.abspath(__file__))
runs, sizes = [], {}
for l in open(sys.argv[1]):
    d = json.loads(l)
    if 'sizes' in d: sizes = d['sizes']
    else: runs.append(d)
LABEL = {'codenameone': 'Codename One', 'electron': 'Electron', 'tauri': 'Tauri', 'swing': 'Swing', 'javafx': 'JavaFX',
         'qt': 'Qt 6', 'fyne': 'Fyne', 'avalonia': 'Avalonia', 'flutter': 'Flutter'}
ORDER = list(LABEL)
FW = [f for f in ORDER if f in sizes]
# Hand-written application source per arm (non-blank lines), counted from the files in this directory.
SRC = {'codenameone': ['cn1/src_BenchApp.java'], 'electron': ['electron/index.html', 'electron/main.js', 'electron/preload.js'],
       'tauri': ['tauri/src/index.html', 'tauri/src-tauri/src/main.rs'], 'swing': ['swing/BenchApp.java'],
       'javafx': ['javafx/BenchFx.java'], 'qt': ['qt/main.cpp'], 'fyne': ['fyne/main.go'],
       'avalonia': ['avalonia/Program.cs'], 'flutter': ['flutter/lib/main.dart']}
def loc(fw):
    n = 0
    for p in SRC[fw]:
        try: n += sum(1 for l in open(os.path.join(HERE, p)) if l.strip())
        except OSError: return None
    return n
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
out = {'sizes': sizes, 'loc': {f: loc(f) for f in FW}, 'metrics': {}, 'errors': [r for r in runs if 'error' in r]}
for name, key, mode, _ in M:
    out['metrics'][name] = {}
    for fw in FW:
        v = vals(fw, key, mode)
        if key.endswith('_kb'): v = [x / 1024 for x in v]
        out['metrics'][name][fw] = stat(v)
json.dump(out, open(sys.argv[2], 'w'), indent=1)
def med(name, fw, p=1):
    s = out['metrics'][name].get(fw); return None if not s else s['median']
rows = []  # (label, {fw: median}, decimals)
for k, label in [('unpacked_bytes', 'Unpacked size (MB)'), ('tar_gz_bytes', 'Compressed .tar.gz (MB)')]:
    rows.append((label, {f: sizes[f][k] / 1048576 for f in FW}, 1))
for name, _, _, label in M:
    rows.append((label, {f: med(name, f) for f in FW}, 2 if 'cpu' in name else 1))
rows.append(('App source (non-blank lines)', {f: out['loc'][f] for f in FW}, 0))
def num(x, p): return 'n/a' if x is None else '%.*f' % (p, x)
def ratio(x, base): return 'n/a' if x is None or not base else '%.1fx' % (x / base)
L = ['## Medians over %d interleaved rounds' % max([len(vals(f, 'start_ms', 'warm')) for f in FW]), '',
     'Each cell is the median. The second table divides each arm by Codename One (1.0x; above 1 is worse than Codename One).', '',
     '| Metric | ' + ' | '.join(LABEL[f] for f in FW) + ' |', '|---|' + '---|' * len(FW)]
for label, d, p in rows:
    L.append('| %s | %s |' % (label, ' | '.join(num(d[f], p) for f in FW)))
L += ['', '| Ratio to Codename One | ' + ' | '.join(LABEL[f] for f in FW) + ' |', '|---|' + '---|' * len(FW)]
for label, d, p in rows:
    L.append('| %s | %s |' % (label, ' | '.join(ratio(d[f], d.get('codenameone')) for f in FW)))
L += ['', 'Min-max per metric is in results.json. Errors: %d runs.' % len(out['errors'])]
for e in out['errors'][:6]: L.append('- %s %s round %s: %s' % (e['framework'], e['mode'], e.get('round'), e['error']))
head = open(os.path.join(HERE, 'head.md')).read() if os.path.exists(os.path.join(HERE, 'head.md')) else '# Desktop app benchmark\n'
notes = open(os.path.join(HERE, 'notes.md')).read() if os.path.exists(os.path.join(HERE, 'notes.md')) else ''
open(sys.argv[3], 'w').write(head.rstrip() + '\n\n' + '\n'.join(L) + '\n\n' + notes)
print('\n'.join(L))
