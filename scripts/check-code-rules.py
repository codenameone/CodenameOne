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
    scripts/check-code-rules.py --mutate       plants bugs in copies of real sources; each must be found
    scripts/check-code-rules.py --replay <pr>  how many of CodeRabbit's findings there the rules hit (asks GitHub)
    scripts/check-code-rules.py --count        findings per rule and top directory

The rules are in scripts/code-rules/java.xml, with the defect each one comes from. Those
that need types or paths are classes in scripts/code-rules/src.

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
    # What compiles one program: a throw ends the whole translation.
    "RestoreOutsideFinally": re.compile(r"^maven/(dart|python)-transpiler/|^maven/cil-translator/|^vm/JavaCompiler/"
                                        r"|^vm/(ByteCodeTranslator|benchmarks)/|/luau/"),
    # Reads files of the project it is run in, on a desktop: the author of the file is its user.
    "UnboundedRecursion": re.compile(r"^scripts/(common|initializr|reel/tools|bastion/e2e)/|^maven/(build-engine"
                                     r"|cil-translator|(lottie|svg)-transcoder|python-transpiler)/"
                                     r"|^vm/(ByteCodeTranslator|JavaCompiler)/"),
    # A test waits for its own callbacks before it looks. The two files are printed in the guide, where a
    # comment for this rule would be read: RideCard starts nothing while it is busy, and the
    # WebRTC example makes one call.
    "LateCallback": re.compile(r"/tests?/|^(Samples|vm/tests|vm/benchmarks)/|^scripts/hellocodenameone/"
                               r"|/wayline/rider/RideCard\.java$|/snippets/WebRtcSnippets\.java$"),
    # Reads what the build of the same application wrote, or runs on a developer's machine on
    # that developer's files.
    "InputSizedArray": re.compile(r"/tests?/|^(Samples|vm/ByteCodeTranslator|vm/tests)/|^maven/(cn1-debug-proxy|cil-translator"
                                  r"|python-transpiler|css-compiler)/|/skill/tools/|/androidcompat/runtime/ResTable\.java$"
                                  r"|/ui/util/(Resources|UIBuilder|MutableResource)\.java$"),
    # The end of a test, which ends the process as well.
    "CloseSkipped": re.compile(r"/tests?/"),
    # A test talks to a server it started itself.
    "SecretFollowsRedirect": re.compile(r"/(tests?|e2e)/"),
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


def tool(name):
    """java or javac of a JDK that can run the rules: JAVA_HOME is often the JDK 8 that builds the core."""
    homes = [os.environ.get("JAVA17_HOME"), os.environ.get("JAVA_HOME")]
    if os.path.exists("/usr/libexec/java_home"):
        homes.append(subprocess.run(["/usr/libexec/java_home", "-v", "17"], stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                    text=True, check=False).stdout.strip())
    for home in homes:
        try:
            with open(os.path.join(home or "", "release"), encoding="utf-8") as f:
                version = re.search(r'JAVA_VERSION="(\d+)', f.read())
        except OSError:
            continue
        if version and int(version.group(1)) >= 11:
            return os.path.join(home, "bin", name)
    said = subprocess.run([name, "-version"], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, check=False).stdout
    if re.search(r'(?:version "|javac )1\.', said):
        sys.exit("The rules need JDK 11 or newer: set JAVA17_HOME")
    return name


def rule_classes():
    """The rules that are Java classes, compiled once for each version of their sources."""
    source = os.path.join(HOME, "src", "cn1rules")
    files = sorted(os.path.join(source, f) for f in os.listdir(source) if f.endswith(".java"))
    digest = hashlib.sha256(classpath().encode("utf-8"))
    for path in files + [RULES]:
        with open(path, "rb") as f:
            digest.update(f.read())
    out = os.path.join(TARGET, "rules-" + digest.hexdigest()[:16])
    if not os.path.isdir(out):
        with tempfile.TemporaryDirectory(dir=TARGET) as tmp:
            made = os.path.join(tmp, "classes")
            subprocess.run([tool("javac"), "--release", "11", "-encoding", "UTF-8", "-cp", classpath(), "-d", made] + files,
                           check=True)
            try:
                os.rename(made, out)
            except OSError:  # another run was faster
                if not os.path.isdir(out):
                    raise
    return out


def pmd(files, cache=None):
    """[(path, first line, last line, rule, message)] of the files."""
    os.makedirs(TARGET, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=TARGET) as tmp:
        listing = os.path.join(tmp, "files")
        report = os.path.join(tmp, "report.xml")
        with open(listing, "w", encoding="utf-8") as f:
            f.write("\n".join(files))
        command = [tool("java"), "-Xmx3g", "-Xss16m", "-cp", os.pathsep.join((rule_classes(), classpath())),
                   "net.sourceforge.pmd.cli.PmdCli", "check",
                   "--file-list", listing, "-R", RULES, "-f", "xml", "-r", report,
                   "--suppress-marker", MARKER, "--no-progress", "--no-fail-on-violation",
                   "-t", os.environ.get("CN1_CODE_RULES_THREADS", "4")]
        command += ["--cache", cache] if cache else ["--no-cache"]
        done = subprocess.run(command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        if not os.path.exists(report) or os.path.getsize(report) == 0:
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
        told = [(line, message.split(":")[0]) for _, line, _, message in judge([cases], found)]
        want = [5, 6, 7, 8]
        if [line for line, _ in told] != want:
            failed.append("exceptions: lines %s fail, expected %s" % ([line for line, _ in told], want))
        orphans = {f[:-9] for f in os.listdir(fixtures) if f.endswith(".java.txt")} - set(names)
        failed += ["fixture %s has no rule" % f for f in sorted(orphans)]
        failed += causes()
    for f in failed:
        print("FAILED " + f)
    print("%d rules, %s" % (len(names), "%d failures" % len(failed) if failed else "all find their fixtures"))
    return 1 if failed else 0


def judged(path, rule):
    """Whether this rule is asked about this file, named from the root of the tree."""
    return path.startswith(ONLY_IN.get(rule, ("",))) and not (rule in NOT_IN and NOT_IN[rule].search(path))


def mutate():
    """Plants each bug of mutations.py in a copy of its file and looks for it."""
    sys.path.insert(0, HOME)
    from mutations import MUTATIONS
    failed = ["%s has no mutation" % r for r in sorted(set(rule_names()) - {m[0] for m in MUTATIONS})]
    with tempfile.TemporaryDirectory() as tmp:
        planted = []
        for number, (rule, name, old, new) in enumerate(MUTATIONS):
            with open(os.path.join(ROOT, name), encoding="utf-8", newline="") as f:
                text = f.read()
            if old is None:
                end = text.rstrip().rfind("}")
                changed = text[:end] + new + "\n" + text[end:]
            else:
                changed = text.replace(old, new)
            if changed == text or not judged(name, rule):
                failed.append("%s: nothing to change in %s, or the rule leaves it out" % (rule, name))
                continue
            for kind, body in (("before", text), ("after", changed)):
                target = os.path.join(tmp, str(number), kind, name)
                os.makedirs(os.path.dirname(target))
                with open(target, "w", encoding="utf-8", newline="") as f:
                    f.write(body)
            planted.append((number, rule, name))
        files = [os.path.join(tmp, str(n), kind, name) for n, _, name in planted for kind in ("before", "after")]
        found, broken = pmd(files)
        failed += ["%s: %s" % b for b in broken]
        for number, rule, name in planted:
            count = [len([1 for p, _, r, _ in judge([os.path.join(tmp, str(number), kind, name)], found) if r == rule])
                     for kind in ("before", "after")]
            ok = count[0] == 0 and count[1] > 0
            print("%-8s %-22s %s" % ("caught" if ok else "MISSED", rule, name))
            if not ok:
                failed.append("%s in %s: %d findings before the bug, %d with it" % (rule, name, count[0], count[1]))
    for f in failed:
        print("FAILED " + f)
    print("%d bugs planted, %d failures" % (len(planted), len(failed)))
    return 1 if failed else 0


def replay(prs):
    """Runs the rules over the files as CodeRabbit saw them. A rule hits a finding within five lines of it."""
    def git(*args):
        return subprocess.run(["git", "-C", ROOT] + list(args), capture_output=True)

    findings = []
    for pr in prs:
        out = subprocess.run(["gh", "api", "--paginate", "repos/{owner}/{repo}/pulls/%s/comments?per_page=100" % pr,
                              "--jq", '.[] | select(.user.login | startswith("coderabbit")) | select(.in_reply_to_id == null)'
                              ' | [.original_commit_id, .path, .original_start_line // .original_line, .original_line, .id]'
                              ' | @tsv'], cwd=ROOT, capture_output=True, text=True, check=True).stdout
        findings += [[pr] + line.split("\t") for line in out.splitlines()]
    findings = [f for f in findings if f[2].endswith(".java") and f[4]]
    missing = sorted({f[1] for f in findings if git("cat-file", "-e", f[1]).returncode})
    if missing:
        git("fetch", "--quiet", "--no-tags", "origin", *missing)
    with tempfile.TemporaryDirectory() as tmp:
        files, gone = {}, 0
        for _, commit, name, _, _, _ in findings:
            if (commit, name) in files:
                continue
            text = git("show", commit + ":" + name)
            if text.returncode:
                gone += 1
                continue
            target = os.path.join(tmp, commit, name)
            os.makedirs(os.path.dirname(target), exist_ok=True)
            with open(target, "wb") as f:
                f.write(text.stdout)
            files[commit, name] = target
        found, _ = pmd(sorted(files.values())) if files else ([], [])
        found = [f for f in found if judged(os.path.relpath(f[0], tmp).split(os.sep, 1)[1], f[3])]
        hits, used = collections.Counter(), set()
        for pr, commit, name, first, last, comment in findings:
            near = {f for f in found if f[0] == files.get((commit, name))
                    and int(first or last) - 5 <= f[1] <= int(last) + 5}
            for rule in sorted({f[3] for f in near}):
                hits[rule] += 1
                print("%s  %s:%s  %s  comment %s" % (pr, name, last, rule, comment))
            hits["any"] += bool(near)
            used |= near
        print("%d of %d Java findings hit (%d files could not be read)" % (hits.pop("any", 0), len(findings), gone))
        # The same line in several revisions of a file is one other hit.
        others = {(os.path.relpath(f[0], tmp).split(os.sep, 1)[1], f[3], f[4]) for f in found if f not in used}
        for rule in rule_names():
            print("  %-22s %3d findings, %3d other hits" % (rule, hits[rule], len([o for o in others if o[1] == rule])))
    return 0


def causes():
    """causes.md and causes.tsv name the same causes, and rules that exist."""
    with open(os.path.join(HOME, "causes.md"), encoding="utf-8") as f:
        text = f.read()
    with open(os.path.join(HOME, "causes.tsv"), encoding="utf-8") as f:
        used = {line.split("\t")[0] for line in list(f)[1:]}
    told = set(re.findall(r"^## ([a-z-]+)", text, re.M))
    wrong = ["causes.md and causes.tsv differ about " + c for c in sorted(told ^ used)]
    return wrong + ["causes.md does not name " + r for r in rule_names() if r not in text]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("paths", nargs="*")
    parser.add_argument("--self-test", action="store_true")
    parser.add_argument("--count", action="store_true")
    parser.add_argument("--mutate", action="store_true")
    parser.add_argument("--replay", nargs="+", metavar="PR")
    args = parser.parse_args()
    if args.self_test:
        return self_test()
    if args.mutate:
        return mutate()
    if args.replay:
        return replay(args.replay)
    files = tracked(args.paths)
    if not files:
        sys.exit("No tracked .java file is named by: %s" % " ".join(args.paths))
    found, broken = pmd(files, None if args.paths else rule_classes() + ".cache")
    found = [f for f in found if judged(os.path.relpath(f[0], ROOT), f[3])]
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
