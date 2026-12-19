#!/bin/bash
# Rust vs ParparVM (native C build of com.bench.Bench / CommonWorkloads) vs HotSpot.
# Interleaved rounds on one machine; ratios are within this series only. Any checksum
# mismatch aborts before ratios are printed.
#
#   run.sh [rounds]     (default 5)
#
# Needs: cargo, clang, Maven, JDK_8_HOME (JDK 8). Maven uses the checkout's own repo.
set -e
cd "$(dirname "$0")"
ROUNDS="${1:-5}"
BENCH="$(cd .. && pwd)"
J8="${JDK_8_HOME:?set JDK_8_HOME to a JDK 8 home}"
export MAVEN_OPTS="-Dmaven.repo.local=$(cd ../../.. && pwd)/maven/.m2-repo ${MAVEN_OPTS:-}"
export CN1_BENCH_CFLAGS="${CN1_BENCH_CFLAGS--flto=thin}"

cargo build --release
mkdir -p "$BENCH/target/host-classes"
(cd "$BENCH" && ./translate-and-build.sh Bench target/bench-bin)
"$J8/bin/javac" -nowarn -encoding UTF-8 -d "$BENCH/target/host-classes" \
    "$BENCH/src/com/bench/Bench.java" "$BENCH/common/src/main/java/com/bench/CommonWorkloads.java"

python3 - "$PWD/target/release/bench" "$BENCH/target/bench-bin" "$J8/bin/java" "$BENCH/target/host-classes" "$ROUNDS" <<'PY'
import subprocess, re, sys, json, statistics, math, platform
rust, pvm, java, cp, rounds = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4], int(sys.argv[5])
def run(cmd):
    p = subprocess.run(cmd, capture_output=True, text=True)
    if p.returncode != 0:
        # A round that died would otherwise leave this arm fewer samples than the
        # others, and the ratios would compare different round counts.
        sys.stderr.write(p.stderr)
        sys.exit(f"benchmark process failed ({p.returncode}): {cmd[0]}")
    out = p.stdout
    r = {}
    for m in re.finditer(r'BENCH (\w+) rep \d+ ns=(\d+) checksum=(-?\d+)', out):
        d = r.setdefault(m.group(1), {"ns": [], "ck": set()})
        d["ns"].append(int(m.group(2))); d["ck"].add(m.group(3))
    return r
arms = {"rust": [rust], "parparvm": [pvm], "hotspot": [java, "-cp", cp, "com.bench.Bench"]}
ms = {a: {} for a in arms}; ck = {a: {} for a in arms}
for rnd in range(rounds):
    for a, cmd in arms.items():          # interleaved: rust, parparvm, hotspot per round
        for k, v in run(cmd).items():
            ms[a].setdefault(k, []).append(statistics.median(v["ns"]) / 1e6)  # per-process median of reps
            ck[a].setdefault(k, set()).update(v["ck"])
    print(f"round {rnd+1}/{rounds} done", flush=True)
names = list(ms["rust"])
bad = [n for n in names for a in arms if ck[a].get(n) != ck["hotspot"].get(n) or len(ck[a][n]) != 1]
if bad:
    print("CHECKSUM MISMATCH, ratios meaningless:", sorted(set(bad))); sys.exit(1)
med = {a: {n: statistics.median(ms[a][n]) for n in names} for a in arms}
rows = {n: {"checksum": next(iter(ck["rust"][n])), **{a + "_ms": round(med[a][n], 3) for a in arms},
            "cn1_over_rust": med["parparvm"][n] / med["rust"][n],
            "hotspot_over_rust": med["hotspot"][n] / med["rust"][n]} for n in names}
gm = lambda key: math.exp(sum(math.log(r[key]) for r in rows.values()) / len(rows))
res = {"rounds": rounds, "machine": platform.platform() + " " + platform.machine(),
       "workloads": rows, "geomean_cn1_over_rust": gm("cn1_over_rust"), "geomean_hotspot_over_rust": gm("hotspot_over_rust")}
res["toolchains"] = {
  "rustc": subprocess.run(["rustc", "--version"], capture_output=True, text=True).stdout.strip(),
  "clang": subprocess.run(["clang", "--version"], capture_output=True, text=True).stdout.splitlines()[0],
  "java": subprocess.run([java, "-version"], capture_output=True, text=True).stderr.splitlines()[0]}
json.dump(res, open("results.json", "w"), indent=2)
print(f"{'workload':20}{'rust':>10}{'parparvm':>10}{'hotspot':>10}{'cn1/rust':>10}{'hs/rust':>9}")
for n, r in rows.items():
    print(f"{n:20}{r['rust_ms']:10.1f}{r['parparvm_ms']:10.1f}{r['hotspot_ms']:10.1f}{r['cn1_over_rust']:10.2f}{r['hotspot_over_rust']:9.2f}")
print(f"geomean cn1/rust {res['geomean_cn1_over_rust']:.3f}  hotspot/rust {res['geomean_hotspot_over_rust']:.3f}")
PY
