#!/usr/bin/env python3
"""aggregate.py runs.jsonl results.json RESULTS.md"""
import json, os, statistics, sys
runs_p, res_p, md_p = sys.argv[1:4]
HERE = os.path.dirname(os.path.abspath(__file__))
APPS = ["Codename One", "Jetpack Compose", "Flutter", "React Native"]
rows = [json.loads(l) for l in open(runs_p) if l.strip()]
runs = [r for r in rows if "round" in r]; meta = {r["app"]: r for r in rows if "installed" in r}
def loc(path):
    n = 0
    for l in open(os.path.join(HERE, path)):
        l = l.strip()
        if l and not l.startswith(("//", "/*", "*", "///")): n += 1
    return n
LOC = {"Codename One": loc("cn1/Bench.java"), "Jetpack Compose": loc("compose/app/src/main/java/com/bench/compose/MainActivity.kt"),
       "Flutter": loc("flutter/main.dart"), "React Native": loc("rn/App.tsx")}
def med(app, f):
    v = [f(r) for r in runs if r["app"] == app]; v = [x for x in v if x is not None]
    return (statistics.median(v), min(v), max(v)) if v else None
sf = lambda k: (lambda r: (r.get("sf") or {}).get(k))
M = [  # label, per-app getter, unit (lower is better for every row)
    ("APK size (MB)", lambda a: (meta[a]["apk_mb"],) * 3),
    ("Installed code dir, incl. odex/oat (MB)", lambda a: (meta[a]["installed"]["code_dir_mb"],) * 3),
    ("App data dir after the runs (MB)", lambda a: (meta[a]["installed"]["data_dir_mb"],) * 3),
    ("Cold start, am start -W TotalTime (ms)", lambda a: med(a, lambda r: r["cold_ms"])),
    ("PSS at idle (MB)", lambda a: med(a, lambda r: r["idle_pss_mb"])),
    ("PSS after 50 filters (MB)", lambda a: med(a, lambda r: r["pss_after_filters_mb"])),
    ("Scroll: frame interval p90, SurfaceFlinger (ms)", lambda a: med(a, sf("p90_ms"))),
    ("Scroll: frame interval p99, SurfaceFlinger (ms)", lambda a: med(a, sf("p99_ms"))),
    ("Scroll: frames over 1.5x the refresh period (%)", lambda a: med(a, sf("over_1.5x_pct"))),
    ("Scroll: frames over 1.5x the refresh period, swipes 4-20 (%)", lambda a: med(a, lambda r: (r.get("sf_warm") or {}).get("over_1.5x_pct"))),
    ("Scroll: janky frames, gfxinfo (%) [n/a for Flutter]", lambda a: med(a, lambda r: r["scroll"]["janky_pct"] if r["scroll"].get("frames") else None)),
    ("Application code (non-blank, non-comment lines)", lambda a: (LOC[a],) * 3),
]
out = {"rounds": max(r["round"] for r in runs) + 1, "metrics": {}}
lines = ["| Metric | " + " | ".join(APPS) + " | " + " | ".join(a + " / CN1" for a in APPS[1:]) + " |", "|---" * (len(APPS) * 2) + "|"]
wins, losses = [], []
for label, g in M:
    vals = {a: g(a) for a in APPS}
    out["metrics"][label] = {a: ({"median": v[0], "min": v[1], "max": v[2]} if v else None) for a, v in vals.items()}
    cn = vals["Codename One"]; cells = []; rat = []
    for a in APPS:
        v = vals[a]; cells.append("n/a" if not v else ("%.1f" % v[0] if v[1] == v[2] else "%.1f (%.1f-%.1f)" % v))
    for a in APPS[1:]:
        v = vals[a]
        if v and cn and cn[0]:
            x = v[0] / cn[0]; rat.append("%.2fx" % x)
            (wins if x > 1.0 else losses).append((label, a, x, v[0], cn[0]))
        else: rat.append("n/a")
    lines.append("| " + label + " | " + " | ".join(cells) + " | " + " | ".join(rat) + " |")
json.dump(out, open(res_p, "w"), indent=1)
W = ["- %s: Codename One %.1f against %s %.1f (%.2fx)" % (l, c, a, v, x) for l, a, x, v, c in wins if x >= 1.05]
L = ["- %s: Codename One %.1f against %s %.1f (%s is %.2fx lower)" % (l, c, a, v, a, 1 / x) for l, a, x, v, c in losses if 0 < x < 0.95]
body = open(os.path.join(HERE, "NOTES.md")).read() if os.path.exists(os.path.join(HERE, "NOTES.md")) else ""
open(md_p, "w").write("# Mobile app benchmark: Codename One vs Jetpack Compose vs Flutter vs React Native\n\n"
  "Where Codename One is ahead (ratio = other / Codename One, so above 1 is a Codename One win; differences under 5% left out):\n\n" + "\n".join(W) +
  "\n\nWhere it is behind, with the measured distance:\n\n" + ("\n".join(L) or "- none") +
  "\n\n## Medians over %d interleaved rounds, (min-max) in brackets\n\n" % out["rounds"] + "\n".join(lines) + "\n\n" + body)
