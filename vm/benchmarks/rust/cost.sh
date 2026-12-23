#!/bin/sh
# What the garbage collector costs beside its speed: wall time, CPU time (user + system,
# every thread) and peak resident memory for the whole CommonWorkloads run, Rust against
# Codename One, interleaved rounds. Run ./run.sh first; it builds both binaries.
# Usage: cost.sh [rounds]   (macOS: /usr/bin/time -l; Linux: /usr/bin/time -v)
set -e
cd "$(dirname "$0")"
ROUNDS="${1:-5}"
RUST=target/release/bench
CN1=../target/bench-bin
python3 - "$RUST" "$CN1" "$ROUNDS" <<'PY'
import subprocess, sys, re, statistics, platform, json
rust, cn1, rounds = sys.argv[1], sys.argv[2], int(sys.argv[3])
mac = platform.system() == 'Darwin'
def run(b):
    t = ['/usr/bin/time', '-l' if mac else '-v', b]
    p = subprocess.run(t, capture_output=True, text=True, check=True)
    e = p.stderr
    if mac:
        m = re.search(r'([\d.]+) real\s+([\d.]+) user\s+([\d.]+) sys', e)
        wall, cpu = float(m.group(1)), float(m.group(2)) + float(m.group(3))
        rss = int(re.search(r'(\d+)\s+maximum resident set size', e).group(1)) / 1048576
    else:
        g = lambda k: re.search(k + r':\s*([\d.:]+)', e).group(1)
        w = g(r'Elapsed \(wall clock\) time \(h:mm:ss or m:ss\)').split(':')
        wall = sum(float(x) * 60 ** i for i, x in enumerate(reversed(w)))
        cpu = float(g('User time \\(seconds\\)')) + float(g('System time \\(seconds\\)'))
        rss = int(g('Maximum resident set size \\(kbytes\\)')) / 1024
    return wall, cpu, rss
res = {'Rust': [], 'Codename One': []}
for _ in range(rounds):
    res['Rust'].append(run(rust)); res['Codename One'].append(run(cn1))
out = {k: {m: round(statistics.median(x[i] for x in v), 2) for i, m in enumerate(['wall_s', 'cpu_s', 'peak_rss_mb'])} for k, v in res.items()}
json.dump(out, open('cost.json', 'w'), indent=1)
print('| Arm | Wall (s) | CPU, all threads (s) | Peak RSS (MB) |\n|---|---|---|---|')
for k, v in out.items(): print(f"| {k} | {v['wall_s']} | {v['cpu_s']} | {v['peak_rss_mb']} |")
PY
