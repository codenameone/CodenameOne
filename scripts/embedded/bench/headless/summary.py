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

path = sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), "results.txt")
lines = open(path, encoding="utf-8").read().splitlines()
start = max((i for i, l in enumerate(lines) if l.startswith("#")), default=-1)
if start >= 0:
    print(lines[start])
rows = {}
for line in lines[start + 1:]:
    f = line.split()
    if len(f) == 12 and f[1] in ("cold", "warm"):
        rows.setdefault((f[0], f[1]), []).append([float(x) for x in f[2:]])
med = {k: [statistics.median(c) for c in zip(*rs)] for k, rs in rows.items()}
print("%-15s %9s %9s %9s %10s %8s %9s" % ("arm", "cold ms", "warm ms", "idle MB", "req/s", "p99 ms", "peak MB"))
for (arm, mode), m in med.items():
    if mode != "warm":
        continue
    cold = med.get((arm, "cold"), [float("nan")])[0]
    print("%-15s %9.0f %9.0f %9.1f %10.0f %8.2f %9.1f" % (arm, cold, m[0], m[1] / 1024, m[7], m[8], m[9] / 1024))
print("# Load figures are the warm runs only (45 s of load before the measured window); cold runs measure start-up.")
