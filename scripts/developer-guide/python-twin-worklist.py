#!/usr/bin/env python3
"""Print the Java snippets of the given chapters that still lack a Python twin.

For each one: the tag, the twin file to write, the Java region and the context
its wrapper class supplies (fields and the enclosing method's signature), so a
twin can be written without opening the wrapper. Imports are omitted: the
wrappers import whole packages, and lint-python-twins.py checks every
``from java.<pkg> import <Name>`` a twin writes.

Usage: python-twin-worklist.py [--part K/N] <chapter.asciidoc>...

--part K/N prints only the K-th of N equal slices of the entries, so a long
chapter can be split between runs.
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GUIDE = ROOT / "docs/developer-guide"
SNIPPETS = ROOT / "docs/demos/common/src/main/python/developer_guide/snippets"
INCLUDE = re.compile(r"^include::([^\[]+\.java)\[tag=([^,\]]+)")


COMMON = None
SEEN = []
PART = None
TOTAL = {}
JAVA_ONLY = {l.split()[0] for l in (Path(__file__).with_name("python-twin-java-only.txt")).read_text().splitlines()
             if l.strip() and not l.startswith("#")}
CALLOUT = re.compile(r"<(\d+)>\s*$")


def callouts(lines):
    return [m.group(1) for m in (CALLOUT.search(l) for l in lines) if m]


def main(argv):
    global COMMON
    for name in argv[1:]:
        chapter = GUIDE / name
        del SEEN[:]
        java = False
        for line in chapter.read_text(encoding="utf-8").splitlines():
            if line.startswith("[source,java"):
                java = True
                continue
            m = INCLUDE.match(line) if java else None
            if line.strip() not in ("----", ""):
                java = False
            if not m:
                continue
            rel, tag = m.groups()
            twin = SNIPPETS / (tag.replace("-", "_") + ".py")
            SEEN.append(tag)
            if PART and (len(SEEN) - 1) * PART[1] // TOTAL.get(name, 1 << 30) != PART[0] - 1:
                continue
            if twin.exists() or tag in JAVA_ONLY:
                continue
            source = (chapter.parent / rel).resolve().read_text(encoding="utf-8").splitlines()
            region, context, inside = [], [], False
            for src in source:
                if "tag::%s[]" % tag in src:
                    inside = True
                elif "end::%s[]" % tag in src:
                    inside = False
                elif inside:
                    if not re.search(r"//\s*(tag|end)::", src):
                        region.append(src)
                elif src.strip() and not src.startswith(("import ", "package ", "/*", " *", "//")) \
                        and not re.search(r"//\s*(tag|end)::", src):
                    context.append(src.strip())
            if not any(l.strip() for l in region):
                continue  # an empty Java region needs no twin
            statics = [l for l in source if l.startswith("import static")]
            context = [c for c in context if c not in ("{", "}")]
            if COMMON is None:
                # The fields every generated wrapper declares, printed once.
                COMMON = [c for c in context if c.endswith(";")]
                print("### Fields every wrapper has (use them as function parameters when a snippet "
                      "needs them): " + " ".join(COMMON))
            own = [c for c in context if c not in COMMON and not c.startswith("class ")]
            indent = min((len(l) - len(l.lstrip()) for l in region if l.strip()), default=0)
            print("=== %s -> %s (%s)" % (tag, twin.relative_to(ROOT), name))
            if statics:
                print("--- static imports: " + " ".join(statics))
            if own:
                print("--- context: " + " | ".join(own)[:600])
            marks = callouts(region)
            if marks:
                print("--- callouts (keep each as '# <n>' on the matching Python line): " + " ".join(marks))
            print("\n".join(l[indent:] for l in region))
    return 0


def run(argv):
    global PART
    if len(argv) > 2 and argv[1] == "--part":
        k, n = (int(x) for x in argv[2].split("/"))
        argv = [argv[0]] + argv[3:]
        # Count every entry of each chapter first, so slices are fixed.
        for name in argv[1:]:
            TOTAL[name] = len(re.findall(r"^include::[^\[]+\.java\[tag=", (GUIDE / name).read_text(encoding="utf-8"), re.M))
        PART = (k, n)
    return main(argv)


if __name__ == "__main__":
    sys.exit(run(sys.argv))
