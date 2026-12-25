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
#
# Holds the app's test pass to the skips it is allowed: every skipped test must be listed,
# with the same reason, in common/src/test/environment-skips.txt, and every report must
# have run tests. A test skipped for any other reason (no display, a missing tool, an
# assumption nobody wrote down) fails the build, as a blanket "skipped=0" check would, but
# without failing on the few tests that cannot run on a Linux runner at all.
#
#   check-test-skips.py <surefire-reports dir> <allowed-skips file>
import glob
import os
import sys
import xml.etree.ElementTree as ET


def allowed(path):
    out = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#"):
                continue
            name, sep, reason = line.partition("|")
            if not sep or not reason.strip():
                sys.exit("%s: no reason given for %s" % (path, line))
            out[name.strip()] = reason.strip()
    return out


def main():
    reports, listed = sys.argv[1], allowed(sys.argv[2])
    files = sorted(glob.glob(os.path.join(reports, "TEST-*.xml")))
    if not files:
        sys.exit("no test reports in " + reports)
    problems = []
    seen = set()
    for path in files:
        suite = ET.parse(path).getroot()
        if suite.get("tests") == "0":
            problems.append("%s ran no tests" % suite.get("name"))
        for case in suite.iter("testcase"):
            skipped = case.find("skipped")
            if skipped is None:
                continue
            # the compiled run names a case "<method> [compiled]"; it is the same test and
            # is allowed the same skip
            method = case.get("name").split("(")[0].replace(" [compiled]", "").strip()
            name = "%s#%s" % (case.get("classname"), method)
            reason = (skipped.get("message") or "").strip()
            if not reason:
                # trimStackTrace=false leaves the message out of the attribute; the
                # body's first line is "...TestAbortedException: Assumption failed: <it>"
                first = (skipped.text or "").strip().split("\n")[0]
                reason = first.split("Assumption failed: ", 1)[-1].strip() \
                    if "Assumption failed: " in first else first
            if reason.startswith("Assumption failed: "):
                reason = reason[len("Assumption failed: "):].strip()
            seen.add(name)
            if name not in listed:
                problems.append("%s was skipped (%s) and is not an allowed skip" % (name, reason))
            elif reason != listed[name]:
                problems.append("%s was skipped for '%s', allowed only for '%s'"
                                % (name, reason, listed[name]))
    for p in problems:
        print(p, file=sys.stderr)
    print("%d skipped, %d problems" % (len(seen), len(problems)))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
