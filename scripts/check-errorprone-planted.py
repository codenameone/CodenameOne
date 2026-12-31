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
"""Plants bugs in copies of core sources and fails unless Error Prone, as the poms set it up, finds each.

    JAVA_HOME=<jdk 17> scripts/check-errorprone-planted.py     (core compiled first)

A check that a pom no longer names, or a misspelled one, reports nothing and looks like clean code.
"""

import os
import re
import subprocess
import sys
import tempfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MODULES = ("core", "backend", "backend-parparvm", "build-engine", "codenameone-maven-plugin")
SOURCE = "CodenameOne/src/com/codename1/util/StringUtil.java"
# check: members added to the class. Each has its mistake once.
PLANTED = {
    "NarrowCalculation": "static long take(long a) { return a; } static long planted(int a) { return take(a * 2); }",
    "IntLongMath": "static long planted(int a, int b) { long r = 0; r = a + b; return r; }",
    "SelfComparison": "static int planted(Integer a) { return a.compareTo(a); }",
    "SelfAssignment": "static int f; static void planted() { f = f; }",
    "ArrayEquals": "static boolean planted(byte[] a, byte[] b) { return a.equals(b); }",
    "BoxedPrimitiveEquality": "static boolean planted(Integer a, Integer b) { return a == b; }",
    "CollectionIncompatibleType": "static boolean planted(java.util.List<String> a, Integer b) { return a.contains(b); }",
    "ModifyCollectionInEnhancedForLoop": "static void planted(java.util.List<String> a) { for (String s : a) { if (s.length() > 3) { a.remove(s); } } }",
    "WaitNotInLoop": "static void planted(Object o) throws InterruptedException { synchronized (o) { o.wait(); } }",
    "DoubleCheckedLocking": "static Object o; static Object planted() { if (o == null) { synchronized (StringUtil.class) { if (o == null) { o = new Object(); } } } return o; }",
    "DeadException": "static void planted(int a) { if (a < 0) { new IllegalArgumentException(\"a\"); } }",
    "InfiniteRecursion": "static int planted(int a) { return planted(a); }",
    "HashtableContains": "static boolean planted(java.util.Hashtable<String, Integer> a, Integer b) { return a.contains(b); }",
    "EqualsHashCode": "static class Planted { public boolean equals(Object o) { return o instanceof Planted; } }",
    "ReturnValueIgnored": "static void planted(String a) { a.trim(); }",
}


def read(path):
    with open(os.path.join(ROOT, path), encoding="utf-8") as f:
        return f.read()


def main():
    java = os.environ.get("JAVA_HOME") or sys.exit("JAVA_HOME has to name a JDK 17")
    failed = ["maven/%s/pom.xml does not use ${errorprone.checks}" % m for m in MODULES
              if not re.search(r"<arg>-Xplugin:ErrorProne [^<]*\$\{errorprone\.checks\}", read("maven/%s/pom.xml" % m))]
    checks = re.search(r"<errorprone\.checks>([^<]*)<", read("maven/pom.xml")).group(1)
    version = re.search(r"<errorprone\.version>([^<]*)<", read("maven/core/pom.xml")).group(1)
    with tempfile.TemporaryDirectory() as work:
        with open(os.path.join(work, "pom.xml"), "w", encoding="utf-8") as f:
            # The version is the one of maven/core/pom.xml, and no other is written here.
            f.write(re.sub(r"\((/?[\w]+)\)", r"<\1>", "(project)(modelVersion)4.0.0(/modelVersion)(groupId)x(/groupId)(artifactId)x(/artifactId)"
                           "(version)1(/version)(dependencies)(dependency)(groupId)com.google.errorprone(/groupId)"
                           "(artifactId)error_prone_core(/artifactId)(version)%s(/version)(/dependency)(/dependencies)(/project)" % version))
        path = os.path.join(work, "cp")
        subprocess.run(["mvn", "-q", "-B", "-f", os.path.join(work, "pom.xml"), "dependency:build-classpath", "-Dmdep.outputFile=" + path], check=True)
        with open(path, encoding="utf-8") as f:
            processors = f.read()
        text = read(SOURCE)
        files = [os.path.join(ROOT, SOURCE)]
        for i, body in enumerate(PLANTED.values()):
            where = os.path.join(work, str(i))
            os.mkdir(where)
            files.append(os.path.join(where, "StringUtil.java"))
            changed = re.sub(r"\npackage [\w.]+;", "\npackage planted%d;\nimport com.codename1.util.*;" % i, "\n" + text, count=1)
            with open(files[-1], "w", encoding="utf-8") as f:
                f.write(changed[:changed.rindex("}")] + "    " + body + "\n}\n")
        flags = ["-J--add-exports=jdk.compiler/com.sun.tools.javac.%s=ALL-UNNAMED" % p
                 for p in "api code comp file main model parser processing tree util".split()]
        flags += ["-J--add-opens=jdk.compiler/com.sun.tools.javac.%s=ALL-UNNAMED" % p for p in ("code", "comp")]
        ran = subprocess.run([os.path.join(java, "bin", "javac")] + flags + [
            "-XDcompilePolicy=simple", "-Xmaxerrs", "1000", "-source", "8", "-target", "8", "-proc:none", "-d", work, "-processorpath", processors,
            "-cp", os.pathsep.join(os.path.join(ROOT, "maven", m, "target", "classes") for m in ("core", "java-runtime", "factory")),
            "-Xplugin:ErrorProne -XepDisableAllChecks " + checks] + files, capture_output=True, text=True, check=False)
    out = ran.stdout + ran.stderr
    if re.search(r"error: (?!\[)(?!warnings)", out) or re.search(re.escape(files[0]) + r":\d+: error", out):
        failed.append("the sources did not compile, or the one as it is has a finding:\n" + out[:3000])
    for i, rule in enumerate(PLANTED):
        ok = re.search(r"/%d/StringUtil\.java:\d+: error: \[%s\]" % (i, rule), out)
        print("%s %s" % ("caught" if ok else "MISSED", rule))
        if not ok:
            failed.append("%s was not found" % rule)
    for f in failed:
        print("FAILED " + f)
    print("%d bugs planted, %d failures" % (len(PLANTED), len(failed)))
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
