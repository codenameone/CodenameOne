#!/usr/bin/env python3
"""Drives one emulator with adb only. Usage: bench.py <apk-dir> <rounds> > runs.jsonl
Per round, per app (interleaved): force-stop + drop caches, `am start -W`, idle PSS,
20 swipes (SurfaceFlinger sampled per swipe) + gfxinfo, 50 filter edits, PSS again."""
import json, re, subprocess, sys, time, os
APKS, ROUNDS = sys.argv[1], int(sys.argv[2])
# name: (package, activity, y of the filter field in px on the 1080x2400 emulator)
APPS = {
    "Codename One": ("com.example.bench", ".BenchStub", 160, "cn1"),
    "Jetpack Compose": ("com.bench.compose", ".MainActivity", 220, "compose"),
    "Flutter": ("com.bench.flbench", ".MainActivity", 210, "flutter"),
    "React Native": ("com.bench.rn", ".MainActivity", 85, "rn"),
}
def adb(*a, timeout=120):
    return subprocess.run(["adb", *a], capture_output=True, text=True, timeout=timeout).stdout
def sh(c, timeout=120): return adb("shell", c, timeout=timeout)
def pss(pkg):
    m = re.search(r"TOTAL PSS:\s+(\d+)", sh("dumpsys meminfo " + pkg))
    return int(m.group(1)) / 1024.0 if m else None
def gfx(pkg):
    o = sh("dumpsys gfxinfo " + pkg)
    g = lambda p: (re.search(p, o) or [None, None])[1]
    r = {"frames": g(r"Total frames rendered: (\d+)"), "janky_pct": g(r"Janky frames: \d+ \(([\d.]+)%\)"),
         "p90": g(r"90th percentile: (\d+)ms"), "p99": g(r"99th percentile: (\d+)ms")}
    return {k: (float(v) if v is not None else None) for k, v in r.items()}
def sf_layers(pkg):
    out = []
    for l in sh("dumpsys SurfaceFlinger --list").splitlines():
        l = l.strip()
        if pkg in l and re.search(r"#\d+$", l) and not l.startswith(("Background", "Bounds", "ActivityRecord")) and " " not in l:
            out.append(l)
    return out
def sf_times(layer):
    rows = sh("dumpsys SurfaceFlinger --latency '%s'" % layer).split("\n")
    try: period = int(rows[0]) / 1e6
    except Exception: return 0, []
    return period, [int(r.split()[1]) / 1e6 for r in rows[1:] if len(r.split()) == 3 and 0 < int(r.split()[1]) < 1 << 62]
def sf_swipe(layers, dumps):
    """Present-time intervals of one swipe's fling, from whichever of the app's layers drew most.
    `dumps` is a list of {layer: (period, times)} read at different moments, unioned by timestamp."""
    best = (0, [])
    for l in layers:
        per = max((d[l][0] for d in dumps), default=0)
        t = sorted(set(x for d in dumps for x in d[l][1]))
        if len(t) > len(best[1]): best = (per, t)
    period, t = best
    return period, [b - a for a, b in zip(t, t[1:]) if 0 < b - a < 200]  # drop idle gaps
def sf_stats(swipes, first=0):
    """SurfaceFlinger keeps only the last 128 presents per layer. One dump after 20 flings (the old
    harness) measured the tail of the last fling or two: always 126 intervals, one slow frame = 0.8
    points. So each swipe is sampled on its own (clear, swipe, dumps at 1.0 s and 2.6 s unioned;
    no app presents while idle, checked) and the intervals of swipes [first:] are pooled."""
    period = max((p for p, _ in swipes), default=0)
    iv = sorted(x for _, s in swipes[first:] for x in s)
    if len(iv) < 10: return {"intervals": len(iv)}
    pct = lambda p: iv[min(len(iv) - 1, int(p * len(iv)))]
    return {"intervals": len(iv), "period_ms": period, "p90_ms": pct(0.90), "p99_ms": pct(0.99),
            "over_1.5x_pct": 100.0 * sum(1 for x in iv if x > 1.5 * period) / len(iv),
            "per_swipe": [[len(s), sum(1 for x in s if x > 1.5 * period)] for _, s in swipes[first:]],
            "saturated_swipes": sum(1 for _, s in swipes[first:] if len(s) >= 250)}
def du(path):
    o = sh("du -sk %s 2>/dev/null | tail -1" % path).split()
    return int(o[0]) / 1024.0 if o else None
adb("root"); time.sleep(2)
sizes = {}
for name, (pkg, act, y, f) in APPS.items():
    apk = os.path.join(APKS, f + ".apk")
    adb("install", "-r", apk)
    sizes[name] = {"apk_mb": os.path.getsize(apk) / 1e6}
def run(name, record):
    pkg, act, y, f = APPS[name]
    sh("am force-stop " + pkg); sh("sync; echo 3 > /proc/sys/vm/drop_caches"); time.sleep(1)
    out = sh("am start -W -n %s/%s" % (pkg, act))
    m = re.search(r"TotalTime: (\d+)", out)
    record["cold_ms"] = int(m.group(1)) if m else None
    time.sleep(5)
    record["idle_pss_mb"] = pss(pkg)
    sh("dumpsys gfxinfo %s reset" % pkg)
    layers = sf_layers(pkg)
    swipes = []
    for _ in range(20):
        for l in layers: sh("dumpsys SurfaceFlinger --latency-clear '%s'" % l)
        sh("input swipe 540 1900 540 700 250")
        dumps = []
        for wait in (1.0, 1.6):  # Codename One's fling outlasts the 128-frame ring: read it mid-fling and settled
            time.sleep(wait); dumps.append({l: sf_times(l) for l in layers})
        swipes.append(sf_swipe(layers, dumps))
    record["scroll"] = gfx(pkg)
    record["sf"] = sf_stats(swipes)
    record["sf_warm"] = sf_stats(swipes, 3)  # swipes 4-20: excludes JIT/first-draw warmup after the cold start
    sh("input tap 540 %d" % y); time.sleep(1)
    sh("for i in $(seq 25); do input keyevent 29; input keyevent 67; done", timeout=300)
    time.sleep(2)
    record["pss_after_filters_mb"] = pss(pkg)
    if record["round"] == 0:  # evidence that the taps and keystrokes reached the filter field
        open(os.path.join(APKS, "filter_%s.png" % f), "wb").write(subprocess.run(["adb", "exec-out", "screencap", "-p"], capture_output=True).stdout)
    sh("am force-stop " + pkg)
def host_load():  # the host is never quiet; record its 1/5/15-minute load average with every run
    o = subprocess.run(["uptime"], capture_output=True, text=True).stdout
    m = re.search(r"load averages?: ([\d.]+),? ([\d.]+),? ([\d.]+)", o)
    return [float(x) for x in m.groups()] if m else None
DEVICE = {"serial": adb("get-serialno").strip(), "model": sh("getprop ro.product.model").strip(),
          "sdk": sh("getprop ro.build.version.sdk").strip(), "abi": sh("getprop ro.product.cpu.abi").strip(),
          "avd": sh("getprop ro.boot.qemu.avd_name").strip()}
for rnd in range(ROUNDS):
    order = list(APPS); order = order[rnd % len(order):] + order[:rnd % len(order)]
    for name in order:
        rec = {"round": rnd, "app": name, "host_load": host_load(), "device": DEVICE}
        run(name, rec); print(json.dumps(rec), flush=True)
# installed size, measured once after the runs (data dir includes caches the runs created)
for name, (pkg, act, y, f) in APPS.items():
    d = sh("pm path %s | head -1 | sed 's/package://;s/base.apk//'" % pkg).strip()
    print(json.dumps({"app": name, "installed": {"code_dir_mb": du(d), "data_dir_mb": du("/data/data/" + pkg)}, **sizes[name]}), flush=True)
