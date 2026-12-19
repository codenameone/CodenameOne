#!/usr/bin/env python3
"""Reads build/runs.jsonl and the built apps, writes results.json and RESULTS.md (CN1 wins first, then losses)."""
import json, os, re, statistics as S, subprocess, tempfile, zipfile

def mb(x):
    # Under 0.1 MB one decimal reads as zero (SwiftUI's zip is 41 KB); say KB there.
    return f"{x * 1000:.0f} KB" if 0 < x < 0.1 else f"{x:.1f}"
HERE = os.path.dirname(os.path.abspath(__file__)); B = HERE + "/build"
ARMS = ["Codename One", "SwiftUI", "Flutter", "React Native"]
DEVAPP = {"Codename One": B + "/cn1-iphoneos/Bench.app", "SwiftUI": B + "/swift-iphoneos/SwiftBench.app",
          "Flutter": B + "/flutter_app/build/ios/iphoneos/Runner.app",
          "React Native": B + "/rn-dd-iphoneos/Build/Products/Release-iphoneos/RNBench.app"}
def du_mb(p): return sum(os.path.getsize(os.path.join(d, f)) for d, _, fs in os.walk(p) for f in fs if not os.path.islink(os.path.join(d, f))) / 1e6
def zip_mb(p):  # the .ipa-equivalent: Payload/<app> deflated, which is what an .ipa is
    with tempfile.TemporaryDirectory() as t:
        subprocess.run(["bash", "-c", f"mkdir {t}/Payload && cp -R '{p}' {t}/Payload/ && cd {t} && zip -qry z.ipa Payload"], check=True)
        return os.path.getsize(t + "/z.ipa") / 1e6
def loc(path, exts):
    n = 0
    for l in open(path):
        s = l.strip()
        if s and not s.startswith(("//", "///", "/*", "*", "import ")): n += 1   # imports not counted, as in mobile-bench
    return n
runs = [json.loads(l) for l in open(B + "/runs.jsonl")] if os.path.exists(B + "/runs.jsonl") else []
M = {}  # metric -> arm -> (median, min, max)
def put(m, a, vals):
    vals = [v for v in vals if v is not None]
    if vals: M.setdefault(m, {})[a] = (S.median(vals), min(vals), max(vals))
for a in ARMS:
    app = DEVAPP[a]
    if os.path.exists(app):
        put("App size, device Release, unsigned (MB)", a, [du_mb(app)]); put(".ipa-equivalent zip (MB)", a, [zip_mb(app)])
    r = [x for x in runs if x["app"] == a]
    put("Cold start to first frame, host marker (ms)", a, [x["cold_ms"] for x in r])
    put("Physical footprint at idle (MB)", a, [x["idle_mb"] for x in r])
    put("Physical footprint after 50 filters (MB)", a, [x["after_mb"] for x in r])
src = {"Codename One": "cn1/Bench.java", "SwiftUI": "swiftui/Sources/BenchApp.swift", "Flutter": "flutter/main.dart", "React Native": "rn/App.tsx"}
put("Application code (non-blank, non-comment, non-import lines)", "Codename One", [loc(HERE + "/" + src["Codename One"], 0)])
for a in ARMS[1:]: put("Application code (non-blank, non-comment, non-import lines)", a, [loc(HERE + "/" + src[a], 0)])
json.dump({"runs": runs, "medians": M}, open(HERE + "/results.json", "w"), indent=1)
wins, loss = [], []
for m, d in M.items():
    if "Codename One" not in d: continue
    c = d["Codename One"][0]
    for a, v in d.items():
        if a == "Codename One" or c == 0: continue
        r = v[0] / c
        if r > 1.05: wins.append(f"- {m}: Codename One {mb(c)} against {a} {mb(v[0])} ({r:.2f}x)")
        elif r < 0.95: loss.append(f"- {m}: Codename One {mb(c)} against {a} {mb(v[0])} ({a} is {c / v[0]:.2f}x lower)")
rows = ["| Metric | " + " | ".join(ARMS) + " | SwiftUI / CN1 | Flutter / CN1 | React Native / CN1 |", "|---|" + "---|" * 7]
for m, d in M.items():
    cells = [("%s (%s-%s)" % tuple(mb(x) for x in d[a]) if a in d and d[a][1] != d[a][2] else mb(d[a][0])) if a in d else "n/a" for a in ARMS]
    rat = ["%.2fx" % (d[a][0] / d["Codename One"][0]) if a in d and "Codename One" in d else "n/a" for a in ARMS[1:]]
    rows.append(f"| {m} | " + " | ".join(cells + rat) + " |")
open(HERE + "/table.md", "w").write("Where Codename One is ahead (other / Codename One, above 1 is a win; under 5% left out):\n\n" + "\n".join(wins) +
  "\n\nWhere it is behind:\n\n" + "\n".join(loss) + "\n\n## Medians over interleaved rounds, (min-max)\n\n" + "\n".join(rows) + "\n")
print(open(HERE + "/table.md").read())
