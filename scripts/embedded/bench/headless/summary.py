#!/usr/bin/env python3
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
#
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# by Oracle in the LICENSE file that accompanied this code.
#
# This code is distributed in the hope that it will be useful, but WITHOUT
# ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
# FITNESS FOR A PARTICULAR PURPOSE.  See the GNU General Public License
# version 2 for more details (a copy is included in the LICENSE file that
# accompanied this code).
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
"""Median of each arm's runs in the newest series of results.txt.

A series starts at a '#' header line; rows are
  arm phase start_ms idle_pss_kb idle_private_kb disk_kb files cpu_pct
  steady_pss_kb req_per_s p99_ms peak_pss_kb
The competitor grid (docs/website/data/compare/evidence.yaml) cites this output.
"""
import os
import statistics
import sys

ALL = "--all" in sys.argv
args = [a for a in sys.argv[1:] if a != "--all"]
path = args[0] if args else os.path.join(os.path.dirname(__file__), "results.txt")
lines = open(path, encoding="utf-8").read().splitlines()
# A series starts at a '#' header; run.sh's calibration and per-round load lines also start with '#' and are not headers.
start = max((i for i, l in enumerate(lines) if l.startswith("#") and not l.startswith(("# calib", "# round"))), default=-1)
if start >= 0:
    print(lines[start])
# The host is a laptop VM that other work shares. run.sh times a fixed bit of CPU
# work before every run ("# calib <arm> <mode> <server-core ms> <load-core ms>");
# a run whose calibration is over 1.3x the series' fastest overlapped other load
# and is dropped, not averaged in. The count kept is printed.
calib = {}
runs = []
# Series written before run.sh timed a calibration have none; their runs are all kept.
pending = None
for line in lines[start + 1:]:
    f = line.split()
    if len(f) == 6 and f[0] == "#" and f[1] == "calib":
        pending = (float(f[4]), float(f[5]))
    elif len(f) == 12 and f[1] in ("cold", "warm"):
        runs.append((f[0], f[1], [float(x) for x in f[2:]], pending))
timed = [r for r in runs if r[3] is not None]
fast = [min(r[3][i] for r in timed) for i in (0, 1)] if timed else [1, 1]
rows = {}
total = {}
for arm, mode, vals, cal in runs:
    total[(arm, mode)] = total.get((arm, mode), 0) + 1
    # --all keeps every run: on a host that is never quiet the filter can keep one run in five.
    if ALL or cal is None or (cal[0] <= 1.3 * fast[0] and cal[1] <= 1.3 * fast[1]):
        rows.setdefault((arm, mode), []).append(vals)
med = {k: [statistics.median(c) for c in zip(*rs)] for k, rs in rows.items()}
print("%-15s %9s %9s %9s %10s %8s %9s" % ("arm", "cold ms", "warm ms", "idle MB", "req/s", "p99 ms", "peak MB"))
for (arm, mode), m in med.items():
    if mode != "warm":
        continue
    cold = med.get((arm, "cold"), [float("nan")])[0]
    print("%-15s %9.0f %9.0f %9.1f %10.0f %8.2f %9.1f" % (arm, cold, m[0], m[1] / 1024, m[7], m[8], m[9] / 1024))
print("# runs kept of run (calibration filter): " + ", ".join("%s %s %d/%d" % (k[0], k[1][0], len(rows.get(k, [])), n) for k, n in total.items()))
loads = [l.split()[4:] for l in lines[start + 1:] if l.startswith("# round ")]
if loads:
    print("# host load average (1/5/15 min) per round: " + "; ".join("/".join(x) for x in loads))
print("# Load figures are the warm runs only (45 s of load before the measured window); cold runs measure start-up.")
