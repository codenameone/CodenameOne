#!/usr/bin/env python3
"""Which Java snippets of the developer guide have a Python twin.

The Python guide (scripts/developer-guide/python_twins.rb) shows a block's
Python twin when docs/demos/common/src/main/python/developer_guide/snippets/
<tag>.py exists, and the Java otherwise, titled "Java". This lists, per
chapter, the tags still without a twin, and fails when a chapter that was
complete (listed in python-twin-complete.txt) loses one.

Usage: python-twin-coverage.py [--summary]
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GUIDE = ROOT / "docs/developer-guide"
SNIPPETS = ROOT / "docs/demos/common/src/main/python/developer_guide/snippets"
COMPLETE = Path(__file__).with_name("python-twin-complete.txt")
# Snippets with no Python form, each with its reason (a Python class cannot
# extend a Java class, for one): the guide shows them as Java on purpose.
JAVA_ONLY = Path(__file__).with_name("python-twin-java-only.txt")
INCLUDE = re.compile(r"^include::([^\[]+\.java)\[tag=([^,\]]+)")
CALLOUT = re.compile(r"<(\d+)>\s*$")


def region(path, tag, comment):
    lines, inside = [], False
    for line in path.read_text(encoding="utf-8").splitlines():
        if re.search(comment + r"\s*tag::%s\[\]" % re.escape(tag), line):
            inside = True
        elif re.search(comment + r"\s*end::%s\[\]" % re.escape(tag), line):
            break
        elif inside and not re.search(comment + r"\s*(tag|end)::", line):
            lines.append(line)
    return lines


def callouts(lines):
    return [m.group(1) for m in (CALLOUT.search(l) for l in lines) if m]


def chapter_tags(path):
    tags, java = [], False
    for line in path.read_text(encoding="utf-8").splitlines():
        if line.startswith("[source,java"):
            java = True
        elif java:
            m = INCLUDE.match(line)
            if m:
                java_file = (path.parent / m.group(1)).resolve()
                body = region(java_file, m.group(2), "//") if java_file.exists() else ["?"]
                if any(l.strip() for l in body):  # an empty Java region needs no twin
                    tags.append((m.group(2), body))
                java = False
            elif line.strip() not in ("----", ""):
                java = False
    return tags


def java_only_chapters():
    """Chapters the master file includes only in the Java edition."""
    gated, inside = set(), False
    for line in (GUIDE / "developer-guide.asciidoc").read_text(encoding="utf-8").splitlines():
        if line.startswith("ifndef::lang-python[]"):
            inside = True
        elif line.startswith("endif::"):
            inside = False
        elif inside:
            m = re.match(r"include::([^\[]+)\[", line)
            if m:
                gated.add(m.group(1))
    return gated


def main(argv):
    complete = set()
    if COMPLETE.exists():
        complete = {l.strip() for l in COMPLETE.read_text().splitlines() if l.strip() and not l.startswith("#")}
    java_only = {l.split()[0] for l in JAVA_ONLY.read_text().splitlines()
                 if l.strip() and not l.startswith("#")} if JAVA_ONLY.exists() else set()
    total = ported = 0
    failures = []
    gated = java_only_chapters()
    for chapter in sorted(list(GUIDE.glob("*.asciidoc")) + list(GUIDE.glob("*.adoc"))):
        if chapter.name in gated:
            continue
        tags = chapter_tags(chapter)
        if not tags:
            continue
        missing = []
        for tag, body in tags:
            twin = SNIPPETS / (tag.replace("-", "_") + ".py")
            if tag in java_only:
                continue
            if not twin.exists():
                missing.append(tag)
                continue
            # The guide's callout list follows the block; the twin must carry
            # the same <n> marks or asciidoctor reports them missing.
            want, got = callouts(body), callouts(region(twin, tag, "#"))
            if want != got:
                failures.append("%s: callouts %s in Java, %s in the twin" % (twin.name, want, got))
        total += len(tags)
        ported += len(tags) - len(missing)
        if missing and chapter.name in complete:
            failures.append("%s was complete; no twin for %s" % (chapter.name, ", ".join(missing)))
        if "--summary" not in argv and missing:
            print("%-50s %4d/%-4d %s" % (chapter.name, len(tags) - len(missing), len(tags),
                                         " ".join(missing[:3]) + (" ..." if len(missing) > 3 else "")))
    print("Python twins: %d of %d Java snippets" % (ported, total))
    for failure in failures:
        print("FAILED: " + failure, file=sys.stderr)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
