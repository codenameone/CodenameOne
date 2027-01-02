#!/usr/bin/env python3
#
# Copyright (c) 2012, Codename One and/or its affiliates. All rights reserved.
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
"""Mistakes that reviews keep finding, looked for in every Java file with javac's types and one call graph.

  scripts/check-review-rules.py                the whole tree, about a minute; fails on a finding nobody excused
  scripts/check-review-rules.py --explain RULE what one rule means: the bug, an example, when to excuse it
  scripts/check-review-rules.py --list RULE    what one rule says, excused or not ("all" for every rule)
  scripts/check-review-rules.py --count        how often each rule speaks, and how often that is excused
  scripts/check-review-rules.py --self-test    the fixtures, seconds

A finding is fixed, or excused where it is, with the reason why the code is right:

  n = in.read(b); // cn1-rule: ReadsOnce - any part will do, the caller comes back for the rest

The comment stands at the end of the line or on a line of its own above it. One that excuses nothing fails too,
so it goes when the code does. What each rule means is in scripts/review-rules/RULES.md.

Not read: test resources, sources that must not compile, and the files of other projects, which are those that
scripts/copyright-header-exclusions.txt names. The last line of a run says how many that were.

A fixture is scripts/review-rules/fixtures/<path in the tree>.txt, read as if it were at that path. Every line
that ends in "// BAD Rule" must be found by that rule, and nothing else in any fixture.
"""
import argparse
import collections
import difflib
import os
import re
import shutil
import subprocess
import sys
import tempfile

TOP = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RULES = os.path.join(TOP, "scripts/review-rules")
THIRD_PARTY = os.path.join(TOP, "scripts/copyright-header-exclusions.txt")
MEANINGS = os.path.join(RULES, "RULES.md")
CLASSES = os.path.join(RULES, "target/classes")
EXPORTS = ["--add-exports=jdk.compiler/com.sun.tools.javac.%s=ALL-UNNAMED" % p for p in ("api", "tree", "code", "util")]
COMMON = ["CodenameOne/src", "vm/backend/src", "vm/backend/impl/javase"]
SHARED = ["maven/build-engine", "maven/project-model", "maven/build-hint-catalog", "maven/ui-model", "maven/app-advisor",
          "maven/desktop-compat-runtime"]
DEVICE = ["Ports/CLDC11", "vm/JavaAPI"]


# A rule is here once every finding of it in the tree was read, and fixed or excused.
GATE = """
ActsOnOldAnswer AllowedOnceAllowedAlways AnimatesForever AppendsPastTheEnd BracketsByHand CapturedOnce ChangedBeforeTry
ChargesNothing ClippedBeforeQuotes DeviceLacks DropsProblems FalseIsAnything GrowsPieceByPiece JoinsAfterTelling
KeepsOldRows KeywordsByHand LatchOfAllTests LineStartEveryTime NameWithoutUnderscore NeverAnswers NeverNull NotCharged
NotesOnlyFirst NumberedOnArrival OlderReplacesNewer QuotesByHand ReadsOnce RemovesThenRefuses ReservedThenFails
SilentAndUnanswered SizeFromInput SkipsPastTheEnd SumOverflows TimerPastDeadline UnpaidOverload UnsafeCache VisitsAgain
WrapperMissesThis
""".split()
EXCUSE = re.compile(r"//\s*cn1-rule:\s*(\w+)(?:\s+-\s+(\S.*))?")


PARTS = ["**Finds:**", "**Why it is a bug:**", "// bad", "// good", "**Excuse it when:**"]


def meanings(text):
    """What each rule means, {rule: entry}, and what is wrong with the entries."""
    found, wrong, rule, code = {}, [], None, False
    for l in text.splitlines():
        code ^= l.startswith("```")
        m = None if code else re.match(r"## (\S+)\s*$", l)
        if m:
            rule = m.group(1)
            if rule in found:
                wrong.append(rule + " is there twice")
            found[rule] = []
        if rule:
            found[rule].append(l)
    entries = {r: "\n".join(ls).strip() for r, ls in found.items()}
    for r in sorted(set(GATE) - set(entries)):
        wrong.append(r + " has no entry")
    for r in sorted(set(entries) - set(GATE)):
        wrong.append(r + " is no rule")
    for r, entry in entries.items():
        at = [entry.find(p) for p in PARTS]
        if -1 in at or at != sorted(at):
            wrong.append("%s needs, in this order: %s" % (r, ", ".join(PARTS)))
    if list(entries) != sorted(entries):
        wrong.append("the rules are not in alphabetical order")
    return entries, wrong


def read_meanings():
    with open(MEANINGS) as f:
        return meanings(f.read())


def explain(rule):
    entries, _ = read_meanings()
    if rule not in entries:
        near = difflib.get_close_matches(rule.lower(), {r.lower(): r for r in entries}, 3, 0.5)
        names = [r for r in entries if r.lower() in near]
        print("no rule is called %s%s" % (rule, "; did you mean " + " or ".join(names) + "?" if names else ""))
        return 1
    print(entries[rule])
    return 0


def meanings_test():
    """The entries themselves, and that one which is missing, left over, twice or not whole is seen."""
    _, wrong = read_meanings()
    for w in wrong:
        print("RULES.md: " + w)
    whole = "".join("## %s\n%s\n" % (r, "\n".join(PARTS)) for r in sorted(GATE))
    one = "## %s\n%s\n" % (GATE[0], "\n".join(PARTS))
    cases = [(whole, 0), (whole.replace("\n", "\r\n"), 0), (whole + "```\n## NoSuchRule\n```\n", 0), ("", len(GATE)),
             (whole.replace(one, ""), 1), (whole + "## ZNoSuchRule\n" + "\n".join(PARTS), 1), (whole.replace(one, one + one), 1),
             (whole.replace(one, one.replace("// good\n", "")), 1)]
    bad = [i for i, (text, n) in enumerate(cases) if len(meanings(text)[1]) != n]
    if bad:
        print("FAILED  the check of RULES.md, cases %s" % bad)
    return not wrong and not bad


def jdk():
    for home in (os.environ.get("JAVA17_HOME"), os.environ.get("JAVA_HOME")):
        if home and os.path.exists(home + "/jmods/jdk.compiler.jmod"):
            return home
    if sys.platform == "darwin":
        r = subprocess.run(["/usr/libexec/java_home", "-v", "17"], capture_output=True, text=True)
        if r.returncode == 0:
            return r.stdout.strip()
    sys.exit("JDK 17 is needed: set JAVA17_HOME")


def build(home):
    src = os.path.join(RULES, "src/reviewrules")
    files = [os.path.join(src, f) for f in sorted(os.listdir(src)) if f.endswith(".java")]
    made = "\n".join([home] + ["%s %d" % (f, os.stat(f).st_mtime_ns) for f in files])
    stamp = os.path.join(CLASSES, "made-from")
    if os.path.exists(stamp):
        with open(stamp) as f:
            if f.read() == made:
                return
    shutil.rmtree(CLASSES, ignore_errors=True)
    os.makedirs(CLASSES)
    r = subprocess.run([home + "/bin/javac", *EXPORTS, "-nowarn", "-d", CLASSES, *files], capture_output=True, text=True)
    if r.returncode:
        sys.exit(r.stderr)
    with open(stamp, "w") as f:
        f.write(made)


def source_root(top, path):
    """The folder that the package of a file starts in, by what the file says and not by what the folder is called."""
    folder = os.path.dirname(path)
    with open(os.path.join(top, path), errors="replace") as f:
        m = re.search(r"^\s*package\s+([\w.]+)\s*;", f.read(), re.M)
    package = m.group(1).replace(".", "/") if m else ""
    return folder[:-len(package)].rstrip("/") if package and ("/" + folder).endswith("/" + package) else folder


def module(root):
    p = root.split("/")
    if p[0] == "scripts" and len(p) > 2:
        return "/".join(p[:2])
    if root.startswith("vm/backend"):
        return "vm/backend" + ("/impl/" + p[3] if len(p) > 3 and p[2] == "impl" else "" if root == "vm/backend/src" else "/other")
    return "/".join(p[:2]) if p[0] in ("maven", "vm", "docs", "Ports") and len(p) > 1 else p[0]


def units(top):
    """Source path and files of each module."""
    out = subprocess.run(["git", "-C", top, "ls-files", "*.java"], capture_output=True, text=True, check=True).stdout
    files = [f for f in out.split("\n") if f and not f.endswith(("package-info.java", "module-info.java")) and os.path.exists(os.path.join(top, f))]
    roots, modules = collections.defaultdict(list), collections.defaultdict(list)
    for f in files:
        r = source_root(top, f)
        if "/test/resources" not in r and "/tests/negative" not in r:
            roots[r].append(f)
    for r in roots:
        modules[module(r)].append(r)
    result = []
    for m, rs in modules.items():
        path = rs + [c for c in COMMON if c not in rs]
        if m.startswith("maven/"):
            path += [r for s in SHARED if s != m for r in modules.get(s, [])]
        if m.startswith("Ports/"):
            path += [r for r in modules.get("Ports/JavaSE", [])[:1] if r not in path]
        result.append((m, path, [f for r in rs for f in roots[r]]))
    return sorted(result, key=lambda u: -len(u[2]))


def judge(home, lines, threads):
    with tempfile.TemporaryDirectory() as d:
        with open(d + "/list", "w") as f:
            f.write("\n".join(lines) + "\n")
        r = subprocess.run([home + "/bin/java", *EXPORTS, "-Xmx6g", "-XX:-OmitStackTraceInFastThrow", "-Xss16m", "-cp", CLASSES, "reviewrules.Main", d + "/list", d + "/out", str(threads),
                            THIRD_PARTY], capture_output=True, text=True)
        if r.returncode:
            sys.exit(r.stderr[-3000:])
        with open(d + "/out") as f:
            return [l.rstrip("\n").split("\t") for l in f]


def line(top, paths, files, name="base"):
    return "|".join([name, ":".join(paths), ":".join(top + "/" + f for f in files), top])


def self_test(home):
    with tempfile.TemporaryDirectory() as top:
        top = os.path.realpath(top)
        want, files = set(), []
        base = os.path.join(RULES, "fixtures")
        for folder, _, names in os.walk(base):
            for n in sorted(names):
                f = os.path.relpath(os.path.join(folder, n), base)[:-len(".txt")]
                os.makedirs(os.path.join(top, os.path.dirname(f)), exist_ok=True)
                shutil.copy(os.path.join(folder, n), os.path.join(top, f))
                files.append(f)
                with open(os.path.join(top, f)) as t:
                    for i, l in enumerate(t, 1):
                        m = re.search(r"// BAD ([\w ]+)$", l)
                        want |= {(f, i, r) for r in m.group(1).split()} if m else set()
        lines = [line(TOP, [TOP + "/" + p for p in path], fs) for m, path, fs in units(TOP) if m in DEVICE]
        groups = collections.defaultdict(list)
        for f in files:
            groups[source_root(top, f)].append(f)
        lines += [line(top, [top + "/" + r] + [TOP + "/" + c for c in COMMON], fs, "test") for r, fs in groups.items()]
        rules = {w[2] for w in want}
        got = {(x[1], int(x[2]), x[3]) for x in judge(home, lines, 4) if x[0] == "test"}
    for w in sorted(want - got):
        print("MISSED  %s:%d %s" % w)
    for w in sorted(got - want):
        print("EXTRA   %s:%d %s" % w)
    comments = excuse_test()
    explained = meanings_test()
    missing = sorted(set(GATE) ^ rules)
    if missing:
        print("not both in GATE and in a fixture: " + " ".join(missing))
    good = want and got == want and comments and explained and not missing
    print("%d rules, %d places%s" % (len(rules), len(want), "" if good else ": FAILED"))
    return 0 if good else 1


def excuse_test():
    """Which findings a comment excuses, and which comments are no good."""
    source = """a(); // cn1-rule: ReadsOnce - any part will do
// cn1-rule: ReadsOnce - the reason goes on
// in a second line
b();
c(); // cn1-rule: ReadsOnce
d(); // cn1-rule: NoSuchRule - any part will do
e(); // cn1-rule: ReadsOnce - nothing was found here
f();
g(); // cn1-rule: NeverNull - that is another rule
"""
    with tempfile.TemporaryDirectory() as top:
        with open(top + "/A.java", "w") as f:
            f.write(source)
        found = [("A.java", at, "ReadsOnce", "") for at in (1, 4, 5, 8, 9)]
        left, excused, wrong = sort_out(top, ["A.java"], found)
    got = [x[1] for x in left], [x[1] for x in excused], sorted(x[1] for x in wrong)
    if got != ([5, 8, 9], [1, 4], [5, 6, 7, 9]):
        print("FAILED  the comments that excuse: %s" % (got,))
        return False
    return True


def excuses(path, lines):
    """What the comments of a file excuse: {(line, rule)}, and what is wrong with the comments themselves."""
    found, wrong = {}, []
    for i, text in enumerate(lines, 1):
        m = EXCUSE.search(text)
        if not m:
            continue
        at = i
        if not text[:m.start()].strip():
            while at < len(lines) and (at == i or lines[at - 1].strip().startswith("//")):
                at += 1
        if m.group(1) not in GATE:
            wrong.append((path, i, m.group(1), "no such rule"))
        elif not m.group(2) or len(m.group(2).split()) < 3:
            wrong.append((path, i, m.group(1), "say why the code is right: // cn1-rule: %s - <why>" % m.group(1)))
        else:
            found[(at, m.group(1))] = i
    return found, wrong


def sort_out(top, files, found):
    """Findings that nobody excused, excused ones, and comments that are wrong or excuse nothing."""
    by_file = collections.defaultdict(list)
    for path, at, rule, say in found:
        by_file[path].append((at, rule, say))
    left, excused, wrong = [], [], []
    for path in sorted(set(files)):
        with open(os.path.join(top, path), errors="replace") as f:
            text = f.read()
        if path not in by_file and "cn1-rule:" not in text:
            continue
        said, bad = excuses(path, text.split("\n"))
        wrong += bad
        used = set()
        for at, rule, say in by_file[path]:
            (excused if (at, rule) in said else left).append((path, at, rule, say))
            used.add((at, rule))
        wrong += [(path, i, k[1], "excuses nothing; take the comment away") for k, i in said.items() if k not in used]
    return left, excused, wrong


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--explain", metavar="RULE")
    p.add_argument("--list", metavar="RULE")
    p.add_argument("--count", action="store_true")
    p.add_argument("--self-test", action="store_true")
    a = p.parse_args()
    if a.explain:
        return explain(a.explain)
    home = jdk()
    build(home)
    if a.self_test:
        return self_test(home)
    modules = units(TOP)
    found = judge(home, [line(TOP, [TOP + "/" + s for s in path], fs) for _, path, fs in modules], min(10, os.cpu_count() or 4))
    found = [(x[1], int(x[2]), x[3], x[4]) for x in found]
    left, excused, wrong = sort_out(TOP, [f for _, _, fs in modules for f in fs], found)
    if a.list:
        for x in sorted(left + excused):
            if a.list in ("all", x[2]):
                print("%s:%d: %s: %s%s" % (*x, " (excused)" if x in excused else ""))
        return 0
    if a.count:
        for rule in GATE:
            print("%4d open %4d excused  %s" % (sum(x[2] == rule for x in left), sum(x[2] == rule for x in excused), rule))
        return 0
    for x in sorted(left + wrong):
        print("%s:%d: %s: %s" % x)
    entries, _ = read_meanings()
    for rule in sorted({x[2] for x in left}):
        print("\n" + entries[rule])
    if left:
        print("\nThese and all other rules: scripts/review-rules/RULES.md\n")
    with open(THIRD_PARTY) as f:
        others = {l.split(" | ")[0] for l in f if " | " in l and not l.startswith("#")}
    read = {f for _, _, fs in modules for f in fs}
    print("%d open, %d excused, %d comments to correct; %d files read, %d more are of other projects" % (
        len(left), len(excused), len(wrong), len(read - others), len(read & others)))
    if left:
        print("Fix each, or excuse it on its line: // cn1-rule: <Rule> - <why the code is right>")
    return 1 if left or wrong else 0


if __name__ == "__main__":
    sys.exit(main())
