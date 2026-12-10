#!/usr/bin/env python3
"""Are We Fast Yet (AWFY), unmodified, on Codename One Python against CPython,
CPython's JIT and PyPy.

The method follows Laurence Tratt's "Adapting CPython for yk" (2026), so the
numbers mean what Python implementers expect them to mean:

- The suite is someone else's: AWFY's Python port, fetched at a pinned commit
  and never edited. The one construct a closed-world build refuses
  (run.py's __import__/getattr lookup) is replaced by an override beside it
  (overlay/), which names the same classes.
- The thirteen programs and the sizes of his table: AWFY's standard
  arguments, ten in-process iterations each.
- Every number is from many process executions, reported as a mean with a
  bootstrapped 99% confidence interval -- never "best of".
- The headline is the whole process's wall clock, start-up included; each
  iteration's own time is kept, so warm-up is visible rather than hidden.
- CPython and CPython's JIT are ONE binary (python-build-standalone, built
  with PGO, LTO and --enable-experimental-jit=yes-off), with and without
  PYTHON_JIT=1; every run of the JIT arm confirms the JIT really was on.

A development machine is never quiet, so nothing here trusts absolute time.
The arms run interleaved -- every round runs every arm once per benchmark,
in a rotating order -- so background load lands on all of them alike, and
the figure that matters is the ratio to CPython within one round, whose CI
is bootstrapped from those per-round ratios.

    awfy.py --python PY [--pypy PYPY] [--cn1 BINARY] [--cn1-jvm CMD]
            [--rounds 5] [--iterations 10] [--scale 1.0] [--bench NAME ...]
            [--json out.json] [--md out.md]
    awfy.py --stage DIR        fetch the suite and write the tree a build reads
    awfy.py --size --python PY time one CPython iteration of every benchmark

--cn1 is a native binary built from the staged tree (PY_TREE=DIR
build_parparvm.sh harness, or container/awfy.sh, which does both).
"""
import argparse
import json
import os
import platform
import random
import re
import shutil
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
REPO_URL = "https://github.com/smarr/are-we-fast-yet.git"
# Bumping this is a deliberate re-baseline: the report prints it.
COMMIT = "23a67e76d396e0e28e877dbe3cff766f61b1b523"

# Tratt's table: AWFY's standard inner iterations (rebench.conf, and the
# yk-benchmarks haste_python.toml he ran). Havlak is in AWFY but not in his
# table; it is built and can be asked for by name.
SIZES = {
    "Bounce": 1500, "CD": 250, "DeltaBlue": 12000, "Json": 100, "List": 1500,
    "Mandelbrot": 500, "NBody": 250000, "Permute": 1000, "Queens": 1000,
    "Richards": 100, "Sieve": 3000, "Storage": 1000, "Towers": 600,
}
EXTRA = {"Havlak": 1500}
ITERATION = re.compile(r": iterations=1 runtime: (\d+)us")
JIT_PROBE = "import sys; j = getattr(sys, '_jit', None); print(int(bool(j and j.is_enabled())))"


def stage(dest, cache=None):
    """Writes the AWFY Python tree at COMMIT plus the overlay to dest."""
    cache = cache or os.path.join(HERE, "..", "target", "awfy-src")
    if not os.path.isdir(os.path.join(cache, ".git")):
        os.makedirs(cache, exist_ok=True)
        subprocess.run(["git", "init", "-q", cache], check=True)
        subprocess.run(["git", "-C", cache, "remote", "add", "origin", REPO_URL], check=True)
    have = subprocess.run(["git", "-C", cache, "rev-parse", "-q", "--verify", COMMIT + "^{commit}"],
                          stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL).returncode == 0
    if not have:
        subprocess.run(["git", "-C", cache, "fetch", "-q", "--depth", "1", "origin", COMMIT], check=True)
    subprocess.run(["git", "-C", cache, "checkout", "-q", "--force", COMMIT], check=True)
    if os.path.exists(dest):
        shutil.rmtree(dest)
    shutil.copytree(os.path.join(cache, "benchmarks", "Python"), dest)
    for extra in ("build.sh",):
        p = os.path.join(dest, extra)
        if os.path.exists(p):
            os.remove(p)
    shutil.copytree(os.path.join(HERE, "overlay"), dest, dirs_exist_ok=True)
    return dest


class Arm(object):
    def __init__(self, name, cmd, env=None, jit=None):
        self.name, self.cmd, self.env, self.jit = name, cmd, env, jit

    def argv(self, src, bench, iterations, size):
        return self.cmd(src) + [bench, str(iterations), str(size)]


def python_arm(name, py, jit):
    env = dict(os.environ)
    env.pop("PYTHON_JIT", None)
    if jit:
        env["PYTHON_JIT"] = "1"
    return Arm(name, lambda src: [py, "-s", os.path.join(src, "harness.py")], env, jit)


def execute(arm, src, bench, iterations, size):
    """One process execution: wall seconds, per-iteration microseconds, peak
    RSS bytes. Raises when the program fails, which includes AWFY's own
    result check."""
    argv = arm.argv(src, bench, iterations, size)
    start = time.perf_counter()
    proc = subprocess.Popen(argv, cwd=src, env=arm.env, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    out, err = proc.communicate()
    wall = time.perf_counter() - start
    text = out.decode("utf-8", "replace")
    if proc.returncode != 0:
        raise RuntimeError("%s %s failed (%d):\n%s%s" % (arm.name, bench, proc.returncode, text[-1500:],
                                                         err.decode("utf-8", "replace")[-3000:]))
    iters = [int(m) for m in ITERATION.findall(text)]
    if len(iters) != iterations:
        raise RuntimeError("%s %s printed %d iterations, expected %d:\n%s"
                           % (arm.name, bench, len(iters), iterations, text[-1500:]))
    return wall, iters


def measure_rss(arm, src, bench, iterations, size):
    """Peak resident set of one execution, read from wait4 for that child."""
    argv = arm.argv(src, bench, iterations, size)
    proc = subprocess.Popen(argv, cwd=src, env=arm.env, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    _, status, usage = os.wait4(proc.pid, 0)
    proc.returncode = os.waitstatus_to_exitcode(status)
    if proc.returncode != 0:
        # A failed run's peak says nothing about the program.
        raise RuntimeError("%s %s exited with %d while measuring memory" % (arm.name, bench, proc.returncode))
    return usage.ru_maxrss if sys.platform == "darwin" else usage.ru_maxrss * 1024


def jit_enabled(arm):
    p = subprocess.run(arm.cmd("")[:1] + ["-c", JIT_PROBE], env=arm.env, stdout=subprocess.PIPE, check=True)
    return p.stdout.strip() == b"1"


def mean(xs):
    return sum(xs) / float(len(xs))


def geomean(xs):
    import math
    return math.exp(mean([math.log(x) for x in xs]))


def bootstrap(xs, stat=mean, n=10000, level=0.99, seed=7):
    """(stat, low, high) of xs with a percentile bootstrap CI."""
    rnd = random.Random(seed)
    k = len(xs)
    if k < 2:
        return stat(xs), stat(xs), stat(xs)
    samples = sorted(stat([xs[rnd.randrange(k)] for _ in range(k)]) for _ in range(n))
    lo = samples[int((1 - level) / 2 * n)]
    hi = samples[min(n - 1, int((1 + level) / 2 * n))]
    return stat(xs), lo, hi


def run(args, arms, src):
    benches = args.bench or sorted(SIZES)
    sizes = dict(SIZES, **EXTRA)
    data = {b: {a.name: [] for a in arms} for b in benches}
    failed = {}
    for r in range(args.rounds):
        for a in arms:
            if a.jit is not None and jit_enabled(a) != a.jit:
                raise RuntimeError("%s: the JIT is %s, expected %s" % (a.name, not a.jit, a.jit))
        for i, b in enumerate(benches):
            size = max(1, int(sizes[b] * args.scale))
            # Rotate the order every round and benchmark, so no arm always
            # runs straight after another's cache and thermal footprint.
            k = (r + i) % len(arms)
            for a in arms[k:] + arms[:k]:
                if b in failed.get(a.name, {}):
                    continue
                try:
                    wall, iters = execute(a, src, b, args.iterations, size)
                except RuntimeError as e:
                    # A wrong answer or a crash is a result too: the cell
                    # says so, and the other arms and programs still run.
                    failed.setdefault(a.name, {})[b] = str(e).strip().splitlines()[-1][:200]
                    sys.stderr.write("round %d %-10s %-12s FAILED\n%s\n" % (r + 1, b, a.name, e))
                    continue
                data[b][a.name].append({"wall": wall, "iters": iters})
                sys.stderr.write("round %d %-10s %-12s %8.3fs\n" % (r + 1, b, a.name, wall))
    rss = {}
    if args.rss:
        for b in benches:
            size = max(1, int(sizes[b] * args.scale))
            rss[b] = {a.name: measure_rss(a, src, b, args.iterations, size)
                      for a in arms if b not in failed.get(a.name, {})}
    return benches, data, rss, failed


def summarize(benches, data, arms, base="cpython"):
    out = {}
    for b in benches:
        entry = {}
        for a in arms:
            runs = data[b][a.name]
            if not runs or not data[b][base]:
                entry[a.name] = None
                continue
            walls = [x["wall"] for x in runs]
            per_iter = [mean([x["iters"][j] for x in runs]) / 1000.0 for j in range(len(runs[0]["iters"]))]
            e = {"wall_s": bootstrap(walls), "iter_ms": per_iter}
            if a.name != base:
                ratios = [x["wall"] / y["wall"] for x, y in zip(runs, data[b][base])]
                e["ratio"] = bootstrap(ratios)
                # The steady state, without start-up and first-iteration warm-up.
                steady = [mean(x["iters"][1:] or x["iters"]) / mean(y["iters"][1:] or y["iters"])
                          for x, y in zip(runs, data[b][base])]
                e["steady_ratio"] = bootstrap(steady)
            entry[a.name] = e
        out[b] = entry
    return out


def fmt_ci(t, digits=2):
    m, lo, hi = t
    return ("%." + str(digits) + "f [%." + str(digits) + "f, %." + str(digits) + "f]") % (m, lo, hi)


def cell(e, key, digits=2):
    return "fails" if e is None else fmt_ci(e[key], digits)


def render(report, arms):
    s = report["summary"]
    names = [a.name for a in arms]
    others = [n for n in names if n != "cpython"]
    w = []
    w.append("# Are We Fast Yet: Codename One Python vs CPython, CPython JIT, PyPy\n")
    w.append("AWFY `%s`, unmodified (one strict-mode override, `overlay/`). %d process executions "
             "per cell, %d in-process iterations, arms interleaved. Machine: %s. "
             "Every figure is a mean with a bootstrapped 99%% confidence interval.\n"
             % (report["commit"][:12], report["rounds"], report["iterations"], report["machine"]))
    for n, v in report["arms"].items():
        w.append("- **%s**: %s" % (n, v))
    w.append("\n## Wall clock relative to CPython (lower is faster)\n")
    w.append("Whole process, start-up and warm-up included -- Tratt's headline measure. "
             "Ratios are per round, so they hold on a busy machine.\n")
    w.append("| benchmark | " + " | ".join(others) + " |")
    w.append("|---|" + "---:|" * len(others))
    geo = {n: [] for n in others}
    for b in report["benchmarks"]:
        cells = []
        for n in others:
            if s[b][n] is None:
                cells.append("fails")
                continue
            r = s[b][n]["ratio"]
            geo[n].append(r[0])
            cells.append(fmt_ci(r))
        w.append("| %s | %s |" % (b, " | ".join(cells)))
    w.append("| **geometric mean** (programs that pass) | %s |" % " | ".join(
        "**%.2f** (%d/%d)" % (geomean(geo[n]), len(geo[n]), len(report["benchmarks"])) if geo[n] else "-"
        for n in others))
    w.append("\n## Steady state relative to CPython\n")
    w.append("Mean of iterations 2..N, so start-up and the first (warm-up) iteration are out. "
             "This is where a JIT looks its best.\n")
    w.append("| benchmark | " + " | ".join(others) + " |")
    w.append("|---|" + "---:|" * len(others))
    for b in report["benchmarks"]:
        w.append("| %s | %s |" % (b, " | ".join(cell(s[b][n], "steady_ratio") for n in others)))
    w.append("\n## Wall clock, seconds\n")
    w.append("Absolute time on a machine that was not quiet: read the ratios, not these.\n")
    w.append("| benchmark | " + " | ".join(names) + " |")
    w.append("|---|" + "---:|" * len(names))
    for b in report["benchmarks"]:
        w.append("| %s | %s |" % (b, " | ".join(cell(s[b][n], "wall_s", 3) for n in names)))
    if report.get("rss"):
        w.append("\n## Peak resident memory, MB (one execution)\n")
        w.append("| benchmark | " + " | ".join(names) + " |")
        w.append("|---|" + "---:|" * len(names))
        for b in report["benchmarks"]:
            w.append("| %s | %s |" % (b, " | ".join("%.1f" % (report["rss"][b][n] / 1048576.0) if n in report["rss"][b] else "fails" for n in names)))
    w.append("\n## Per-iteration time, ms (mean over executions)\n")
    w.append("The warm-up curve. An AOT binary should be flat from the first iteration.\n")
    for b in report["benchmarks"]:
        w.append("- **%s**: " % b + "; ".join(
            "%s %s" % (n, " ".join("%.0f" % x for x in s[b][n]["iter_ms"])) for n in names if s[b][n]))
    if report["failed"]:
        w.append("\n## Failures\n")
        for n, cells in sorted(report["failed"].items()):
            for b, why in sorted(cells.items()):
                w.append("- **%s %s**: %s" % (n, b, why))
    return "\n".join(w) + "\n"


def describe(cmd, env=None):
    try:
        p = subprocess.run(cmd + ["-c", "import sys,platform;print(platform.python_implementation(), "
                                  "sys.version.split()[0])"], env=env, stdout=subprocess.PIPE, check=True)
        return p.stdout.decode().strip()
    except Exception:
        return " ".join(cmd)


def size_pass(args, src):
    arm = python_arm("cpython", args.python, False)
    for b in sorted(dict(SIZES, **EXTRA)):
        size = dict(SIZES, **EXTRA)[b]
        wall, iters = execute(arm, src, b, 1, size)
        print("%-10s size %-7d one iteration %8.1f ms, process %.2f s" % (b, size, iters[0] / 1000.0, wall))


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--stage", metavar="DIR")
    p.add_argument("--src", help="an already staged tree (default: stage one under target/)")
    p.add_argument("--size", action="store_true")
    p.add_argument("--python")
    p.add_argument("--pypy")
    p.add_argument("--cn1", help="native binary built from the staged tree")
    p.add_argument("--cn1-jvm", help="command running the JVM build (a JIT itself: never the headline)")
    p.add_argument("--rounds", type=int, default=5)
    p.add_argument("--iterations", type=int, default=10)
    p.add_argument("--scale", type=float, default=1.0, help="multiplies every size; reported")
    p.add_argument("--bench", action="append")
    p.add_argument("--rss", action="store_true", help="one more execution per cell for peak memory")
    p.add_argument("--json")
    p.add_argument("--md")
    args = p.parse_args()
    if args.stage:
        print(stage(args.stage))
        return 0
    src = args.src or stage(os.path.join(HERE, "..", "target", "awfy-tree"))
    src = os.path.abspath(src)
    if not args.python:
        p.error("--python is required")
    if args.size:
        size_pass(args, src)
        return 0
    arms = [python_arm("cpython", args.python, False), python_arm("cpython_jit", args.python, True)]
    desc = {"cpython": describe([args.python]) + " (" + args.python + ")",
            "cpython_jit": "the same binary with PYTHON_JIT=1"}
    if args.pypy:
        arms.append(Arm("pypy", lambda s, py=args.pypy: [py, os.path.join(s, "harness.py")]))
        desc["pypy"] = describe([args.pypy])
    if args.cn1:
        binary = os.path.abspath(args.cn1)
        env = dict(os.environ, CN1_DISPLAY="headless")
        arms.append(Arm("cn1", lambda s, b=binary: [b], env))
        desc["cn1"] = "Codename One Python, native: Python -> Java -> ParparVM C -> clang -O3 (%s)" % binary
    if args.cn1_jvm:
        jvm = args.cn1_jvm.split()
        arms.append(Arm("cn1_jvm", lambda s, c=jvm: list(c)))
        desc["cn1_jvm"] = "Codename One Python on HotSpot (a JIT; for reference only)"
    benches, data, rss, failed = run(args, arms, src)
    report = {
        "commit": COMMIT, "rounds": args.rounds, "iterations": args.iterations, "scale": args.scale,
        "machine": "%s %s, %d CPUs" % (platform.system(), platform.machine(), os.cpu_count() or 0),
        "arms": desc, "benchmarks": benches,
        "sizes": {b: max(1, int(dict(SIZES, **EXTRA)[b] * args.scale)) for b in benches},
        "raw": data, "rss": rss, "failed": failed, "summary": summarize(benches, data, arms),
    }
    md = render(report, arms)
    if args.json:
        with open(args.json, "w") as f:
            json.dump(report, f, indent=1, sort_keys=True)
    if args.md:
        with open(args.md, "w") as f:
            f.write(md)
    sys.stdout.write(md)
    return 0


if __name__ == "__main__":
    sys.exit(main())
