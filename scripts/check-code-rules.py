#!/usr/bin/env python3
#
# Copyright (c) 2026, Codename One and/or its affiliates. All rights reserved.
# DO NOT ALTER OR REMOVE COPYRIGHT NOTICES OR THIS FILE HEADER.
# This code is free software; you can redistribute it and/or modify it
# under the terms of the GNU General Public License version 2 only, as
# published by the Free Software Foundation.  Codename One designates this
# particular file as subject to the "Classpath" exception as provided
# in the LICENSE file that accompanied this code.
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
"""Runs our own code rules over the whole tree. Any finding fails.

    scripts/check-code-rules.py                every tracked .java file
    scripts/check-code-rules.py PATH ...       just these files or directories
    scripts/check-code-rules.py --self-test    every rule finds its fixture, and only that
    scripts/check-code-rules.py --count        findings per rule and top directory

The rules are in scripts/code-rules/java.xml, with the defect each one comes from.

An exception is a comment on the line of the finding, and says why:

    if (at + n > table.length) { //NOPMD RangeCheckOverflow - both are under 64

It names the rule, so it hides nothing else, and it fails without a reason. One that
excuses nothing any more fails too. There is no baseline file.
"""

import argparse
import collections
import hashlib
import os
import re
import subprocess
import sys
import tempfile
from xml.etree import ElementTree

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
HOME = os.path.join(ROOT, "scripts", "code-rules")
RULES = os.path.join(HOME, "java.xml")
TARGET = os.path.join(HOME, "target")

# Whole directories that are not judged. Each needs a reason.
SKIPPED = {
    "CodenameOne/src/com/codename1/gaming/physics/box2d/": "adapted copy of JBox2D",
    "vm/JavaCompiler/tests/negative/": "wrong on purpose: what our compiler has to reject",
}

# Templates: ${package} and #if lines are not Java until a project is made from them.
TEMPLATES = "/archetype-resources/"

# A rule about one class library is judged only where sources are compiled against it.
# Everywhere else the JDK's is the right one, and only its erasure reaches a device.
ONLY_IN = {
    "GenericWeakReference": ("CodenameOne/src/", "vm/backend/", "vm/JavaAPI/", "Ports/CLDC11/"),
}

# A rule about the cost of what grows with its input is not judged in what runs once on a
# developer's machine over a handful of names, or in a test.
NOT_IN = {
    "StringGrowthInLoop": re.compile(r"/tests?/|^(Samples|CodenameOneDesigner|vm/JavaCompiler/tests|vm/tests)/"
                                     r"|^maven/(build-engine|codenameone-maven-plugin|javadoc-hugo-doclet)/"
                                     r"|^vm/backend/demo/|^scripts/purchase-test-app/|/androidx/constraintlayout/core/"),
}

# PMD resolves types from the sources of one file, and stops at a nested generic type it
# cannot see. These are therefore NOT CHECKED. A new one fails until it is looked at, and
# so does a row PMD can read again.
NOT_CHECKED = {
    "maven/android-compat/src/main/java/androidx/constraintlayout/widget/ConstraintLayout.java",
    "maven/core-unittests/src/test/java/com/codename1/coverage/CoverageTest.java",
    "maven/dart-runtime/src/main/java/dart/async/Future.java",
    "maven/dart-runtime/src/main/java/dart/async/SinkTransformer.java",
    "maven/dart-runtime/src/main/java/dart/async/Stream.java",
    "maven/dart-runtime/src/main/java/dart/convert/JsonCodec.java",
    "maven/flutter-runtime/src/main/java/com/codename1/flutter/widgets/SelectableText.java",
    "maven/javafx-compat/src/main/java/com/codename1/fxcompat/runtime/ContentBindings.java",
    "maven/javafx-compat/src/test/java/com/codename1/fxcompat/ObservableMapSetTest.java",
}

# PMD must not judge the exceptions itself: a bare NOPMD would silence our rules too.
MARKER = "cn1-pmd-suppression-is-off"
EXCEPTION = re.compile(r"NOPMD\s+(?P<rules>\w+(?:\s*,\s*\w+)*)(?P<reason>\s+-+\s*\S.*)?")


def rule_names():
    with open(RULES, encoding="utf-8") as f:
        return re.findall(r'<rule name="(\w+)"', f.read())


def classpath():
    """The jars of the PMD that pom.xml names, resolved once for each version of the pom."""
    pom = os.path.join(HOME, "pom.xml")
    with open(pom, "rb") as f:
        stamp = hashlib.sha256(f.read()).hexdigest()[:16]
    cached = os.path.join(TARGET, "classpath-" + stamp)
    if os.path.exists(cached):
        with open(cached) as f:
            jars = f.read().strip()
        if all(os.path.exists(j) for j in jars.split(os.pathsep)):
            return jars
    os.makedirs(TARGET, exist_ok=True)
    command = ["mvn", "-q", "-B", "-f", pom, "dependency:build-classpath",
               "-Dmdep.outputFile=" + cached]
    own = os.path.join(ROOT, "maven", ".m2-repo")
    if os.path.isdir(own):
        command.append("-Dmaven.repo.local=" + own)
    subprocess.run(command, check=True)
    with open(cached) as f:
        return f.read().strip()


def pmd(files, cache=None):
    """[(path, first line, last line, rule, message)] of the files."""
    os.makedirs(TARGET, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=TARGET) as tmp:
        listing = os.path.join(tmp, "files")
        report = os.path.join(tmp, "report.xml")
        with open(listing, "w", encoding="utf-8") as f:
            f.write("\n".join(files))
        command = ["java", "-Xmx3g", "-Xss16m", "-cp", classpath(), "net.sourceforge.pmd.cli.PmdCli", "check",
                   "--file-list", listing, "-R", RULES, "-f", "xml", "-r", report,
                   "--suppress-marker", MARKER, "--no-progress", "--no-fail-on-violation",
                   "-t", os.environ.get("CN1_CODE_RULES_THREADS", "4")]
        command += ["--cache", cache] if cache else ["--no-cache"]
        done = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        if not os.path.exists(report):
            sys.exit("PMD wrote no report (status %d):\n%s" % (done.returncode, done.stdout[-4000:]))
        with open(report, encoding="utf-8") as f:
            data = ElementTree.parse(f).getroot()
    # A file PMD could not read, or a rule that broke on one, is not a clean file.
    space = {"p": data.tag[1:].split("}")[0]}
    broken = [(e.get("filename") or e.get("rule"), e.get("msg", "").split("\n")[0])
              for kind in ("error", "configerror") for e in data.findall("p:" + kind, space)]
    found = [(f.get("name"), int(v.get("beginline")), int(v.get("endline")), v.get("rule"), v.text.strip())
             for f in data.findall("p:file", space) for v in f.findall("p:violation", space)]
    return found, broken


def exceptions(path, ours):
    """{line: ({rule}, has a reason)} of the comments that name one of our rules."""
    out = {}
    with open(path, encoding="utf-8", errors="replace") as f:
        for number, line in enumerate(f, 1):
            m = EXCEPTION.search(line) if "NOPMD" in line else None
            if m:
                named = {r.strip() for r in m.group("rules").split(",")} & ours
                if named:
                    out[number] = (named, bool(m.group("reason")))
    return out


def judge(files, found):
    """What fails: findings with no exception, and exceptions that are wrong themselves."""
    ours = set(rule_names())
    by_file = collections.defaultdict(list)
    for f in found:
        by_file[os.path.abspath(f[0])].append(f)
    failures = []
    for path in files:
        excused = exceptions(path, ours)
        used = set()
        for _, first, last, rule, message in by_file.get(os.path.abspath(path), []):
            at = next((n for n in range(first, last + 1) if n in excused and rule in excused[n][0]), None)
            if at is None:
                failures.append((path, first, rule, message))
            else:
                used.add((at, rule))
        for number, (named, reason) in excused.items():
            for rule in sorted(named):
                if (number, rule) not in used:
                    failures.append((path, number, rule, "This exception excuses nothing: delete it."))
                elif not reason:
                    failures.append((path, number, rule,
                                     "This exception gives no reason: //NOPMD %s - <why it is right here>." % rule))
    return sorted(set(failures))


def tracked(paths):
    listed = subprocess.run(["git", "ls-files", "-z", "--"] + (paths or ["*.java"]), cwd=ROOT, check=True,
                            stdout=subprocess.PIPE).stdout.decode("utf-8").split("\0")
    return [os.path.join(ROOT, p) for p in listed
            if p.endswith(".java") and not p.startswith(tuple(SKIPPED)) and TEMPLATES not in p
            and os.path.isfile(os.path.join(ROOT, p))]


def self_test():
    failed = []
    names = rule_names()
    fixtures = os.path.join(HOME, "fixtures")
    with tempfile.TemporaryDirectory() as tmp:
        files, expected = [], set()
        for name in names:
            source = os.path.join(fixtures, name + ".java.txt")
            if not os.path.exists(source):
                failed.append("%s has no fixture" % name)
                continue
            with open(source, encoding="utf-8") as f:
                text = f.read()
            target = os.path.join(tmp, name + ".java")
            with open(target, "w", encoding="utf-8") as f:
                f.write(text)
            files.append(target)
            bad = [n for n, line in enumerate(text.split("\n"), 1) if line.rstrip().endswith("// BAD")]
            if not bad:
                failed.append("%s: its fixture marks no line // BAD" % name)
            expected |= {(name, n) for n in bad}

        # The handling of exceptions, on a rule whose finding is known.
        cases = os.path.join(tmp, "Cases.java")
        check = "        if (a + n > size) { }"
        lines = ["class Cases {", "    int size;", "    void m(int a, int n) {",
                 check + " //NOPMD RangeCheckOverflow - small table",
                 check + " //NOPMD RangeCheckOverflow",
                 check + " //NOPMD",
                 check + " //NOPMD SomeOtherRule - reason",
                 "        n++; //NOPMD RangeCheckOverflow - nothing here", "    }", "}"]
        with open(cases, "w", encoding="utf-8") as f:
            f.write("\n".join(lines))
        found, broken = pmd(files + [cases])
        failed += ["%s: %s" % b for b in broken]
        got = {(os.path.basename(p)[:-5], line) for p, line, _, rule, _ in found
               if os.path.basename(p) == rule + ".java"}
        failed += ["%s missed line %d of its fixture" % x for x in sorted(expected - got)]
        failed += ["%s found line %d of its fixture, which is right" % x for x in sorted(got - expected)]
        judged = [(line, message.split(":")[0]) for _, line, _, message in judge([cases], found)]
        want = [5, 6, 7, 8]
        if [line for line, _ in judged] != want:
            failed.append("exceptions: lines %s fail, expected %s" % ([line for line, _ in judged], want))
        orphans = {f[:-9] for f in os.listdir(fixtures) if f.endswith(".java.txt")} - set(names)
        failed += ["fixture %s has no rule" % f for f in sorted(orphans)]
    for f in failed:
        print("FAILED " + f)
    print("%d rules, %s" % (len(names), "%d failures" % len(failed) if failed else "all find their fixtures"))
    return 1 if failed else 0


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("paths", nargs="*")
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--count", action="store_true")
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    files = tracked(args.paths)
    if not files:
        sys.exit("No tracked .java file is named by: %s" % " ".join(args.paths))
    found, broken = pmd(files, None if args.paths else os.path.join(TARGET, "pmd.cache"))
    found = [f for f in found
             if os.path.relpath(f[0], ROOT).startswith(ONLY_IN.get(f[3], ("",)))
             and not (f[3] in NOT_IN and NOT_IN[f[3]].search(os.path.relpath(f[0], ROOT)))]
    failures = judge(files, found)
    if args.count:
        table = collections.Counter((r, "/".join(os.path.relpath(p, ROOT).split("/")[:2]))
                                    for p, _, r, _ in failures)
        for (rule, where), n in sorted(table.items(), key=lambda x: (x[0][0], -x[1])):
            print("%6d  %-24s %s" % (n, rule, where))
    else:
        for path, line, rule, message in failures:
            print("%s:%d: %s: %s" % (os.path.relpath(path, ROOT), line, rule, message))
    unread = {os.path.relpath(p, ROOT): why for p, why in broken}
    broken = ["%s: %s" % (p, why) for p, why in sorted(unread.items()) if p not in NOT_CHECKED]
    broken += ["%s: PMD reads it, take it out of NOT_CHECKED" % p for p in sorted(NOT_CHECKED)
               if os.path.join(ROOT, p) in files and p not in unread]
    for b in broken:
        print("NOT READ " + b)
    print("%d files, %d findings, %d not read, %d listed as not checked"
          % (len(files), len(failures), len(broken), len(NOT_CHECKED & set(unread))))
    return 1 if failures or broken else 0


if __name__ == "__main__":
    sys.exit(main())
