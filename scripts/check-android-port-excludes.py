#!/usr/bin/env python3
"""The Android port's optional-package excludes must agree in all three builds.

The packages that compile only against libraries the port jar never has (Play
services, newer SDKs) are excluded in maven/android/pom.xml, in build.xml and in
nbproject/project.properties. The Maven build -- the only one PR CI runs -- stays
green with only its own copy updated, while the cloud builder compiles the port
with Ant and fails release-wide: #6374 added appupdate, cast and wallet to the
pom alone and broke the 7.0.286 builder. This compares the three sets.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent


def ant_list(text, source):
    m = re.search(r'excludes="(com/codename1/impl/android/[^"]*)"', text) if source == "build.xml" \
        else re.search(r'^excludes=(.*)$', text, re.M)
    if not m:
        sys.exit("check-android-port-excludes: no excludes list found in " + source)
    return {e.strip() for e in m.group(1).split(",") if e.strip()}


def main():
    pom = (ROOT / "maven/android/pom.xml").read_text(encoding="utf-8")
    maven = set(re.findall(r"<exclude>(com/codename1/impl/android/[^<]+)</exclude>", pom))
    ant = ant_list((ROOT / "Ports/Android/build.xml").read_text(encoding="utf-8"), "build.xml")
    nb = ant_list((ROOT / "Ports/Android/nbproject/project.properties").read_text(encoding="utf-8"),
                  "project.properties")
    failed = False
    for name, s in (("Ports/Android/build.xml", ant), ("Ports/Android/nbproject/project.properties", nb)):
        for missing in sorted(maven - s):
            print("FAIL %s does not exclude %s (maven/android/pom.xml does)" % (name, missing))
            failed = True
        for extra in sorted(s - maven):
            print("FAIL %s excludes %s, maven/android/pom.xml does not" % (name, extra))
            failed = True
    if failed:
        return 1
    print("Android port excludes agree in all three builds (%d entries)" % len(maven))
    return 0


if __name__ == "__main__":
    sys.exit(main())
