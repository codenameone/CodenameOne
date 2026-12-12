#!/usr/bin/env python3
"""Print the Java snippets of the given chapters that still lack a Python twin.

For each one: the tag, the twin file to write, the Java region and the context
its wrapper class supplies (fields and the enclosing method's signature), so a
twin can be written without opening the wrapper. Imports are omitted: the
wrappers import whole packages, and lint-python-twins.py checks every
``from java.<pkg> import <Name>`` a twin writes.

Usage: python-twin-worklist.py <chapter.asciidoc>...
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GUIDE = ROOT / "docs/developer-guide"
SNIPPETS = ROOT / "docs/demos/common/src/main/python/developer_guide/snippets"
INCLUDE = re.compile(r"^include::([^\[]+\.java)\[tag=([^,\]]+)")


def main(argv):
    for name in argv[1:]:
        chapter = GUIDE / name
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
            if twin.exists():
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
            indent = min((len(l) - len(l.lstrip()) for l in region if l.strip()), default=0)
            print("=== %s -> %s (%s)" % (tag, twin.relative_to(ROOT), name))
            print("--- context: " + " | ".join(c for c in context if c not in ("{", "}"))[:600])
            print("\n".join(l[indent:] for l in region))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
