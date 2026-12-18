#!/usr/bin/env python3
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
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
# You should have received a copy of the GNU General Public License version
# 2 along with this work; if not, write to the Free Software Foundation,
# Inc., 51 Franklin St, Fifth Floor, Boston, MA 02110-1301 USA.
#
# Please contact Codename One through http://www.codenameone.com/ if you
# need additional information or have any questions.
#
"""Judges the reports verify-screens.sh collected.

    verify-screens.py <reports dir> <accepted file>

Fails on any finding of severity error that the accepted file does not name, on a
screen that could not be verified, on fewer screens than MIN_SCREENS (a tour that
silently stopped would otherwise pass), and on an accepted line that no longer
matches anything, so the list cannot outlive what it excuses.

An accepted line is

    <rule> <screen> <condition> <text> -- <reason>

where screen and condition may be *, and text is a fragment of the finding's
message or component ("-" for any). The reason is required.
"""
import glob
import json
import os
import sys

MIN_SCREENS = 40
# A report that lists no conditions found nothing because it looked at nothing.
CONDITIONS = ("light-portrait", "dark-portrait", "light-landscape")


def accepted(path):
    out = []
    for n, line in enumerate(open(path, encoding="utf-8"), 1):
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        rule, _, reason = line.partition(" -- ")
        parts = rule.split(None, 3)
        if len(parts) != 4 or not reason.strip():
            sys.exit("%s:%d: expected '<rule> <screen> <condition> <text> -- <reason>'" % (path, n))
        out.append({"at": n, "rule": parts[0], "screen": parts[1], "condition": parts[2],
                    "text": parts[3].strip(), "used": False})
    return out


def excused(rules, rule, screen, condition, text):
    hit = False
    for a in rules:
        if a["rule"] == rule and a["screen"] in ("*", screen) \
                and a["condition"] in ("*", condition) \
                and (a["text"] == "-" or a["text"] in text):
            a["used"] = True
            hit = True
    return hit


def main():
    reports, accept = sys.argv[1], sys.argv[2]
    rules = accepted(accept)
    files = sorted(glob.glob(os.path.join(reports, "*", "report.json")))
    failures = []
    toured = [n.strip() for n in open(os.path.join(reports, "screens.txt"), encoding="utf-8") if n.strip()]
    for screen in toured:
        if not os.path.exists(os.path.join(reports, screen, "report.json")):
            failures.append("%s: the tour showed it and the verifier wrote no report (see %s.out)"
                            % (screen, screen))
    for f in files:
        screen = os.path.basename(os.path.dirname(f))
        report = json.load(open(f, encoding="utf-8"))
        if "failed" in report:
            failures.append("%s: could not be verified: %s" % (screen, report["failed"]))
            continue
        seen = [c.get("name") for c in report.get("conditions", [])]
        for needed in CONDITIONS:
            if needed not in seen:
                failures.append("%s: was not checked in %s" % (screen, needed))
        for c in report.get("conditions", []):
            for x in c.get("findings", []):
                if x.get("severity") != "error":
                    continue
                text = "%s | %s" % (x.get("component", ""), x.get("message", ""))
                if not excused(rules, x["id"], screen, c["name"], text):
                    failures.append("%s [%s] %s: %s" % (screen, c["name"], x["id"], text))
    if len(files) < MIN_SCREENS:
        failures.append("only %d screens were verified; the tour has at least %d" % (len(files), MIN_SCREENS))
    for a in rules:
        if not a["used"]:
            failures.append("%s:%d accepts nothing any more; delete the line" % (accept, a["at"]))
    for line in failures:
        print(line)
    print("%d screens verified, %d problems" % (len(files), len(failures)))
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
