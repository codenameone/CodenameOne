#!/usr/bin/env python3
"""Which source snippets of the developer guide have a twin in a language.

An edition with snippets in docs/developer-guide/languages.json shows a block's
twin when <snippets dir>/<tag><extension> exists, and the source otherwise,
titled with the source language's name (scripts/developer-guide/
guide_languages.rb). This lists, per chapter the edition renders, the tags
still without a twin, and fails when a chapter listed in the language's
"complete" file loses one, or a twin's callouts drift from the source.

Usage: snippet-twin-coverage.py --language <id> [--summary]
"""
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
GUIDE = ROOT / "docs/developer-guide"
sys.path.insert(0, str(Path(__file__).resolve().parent))
import guide_languages  # noqa: E402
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


def chapter_tags(path, lang_id):
    """The Java snippets a chapter shows this language. A snippet inside an
    [only=...] open block the language is not in is never rendered for it."""
    tags, java = [], False
    pending = hidden = False
    for line in path.read_text(encoding="utf-8").splitlines():
        if hidden:
            hidden = line.strip() != "--"
            continue
        m = re.match(r"\[only=(?:\"([^\"]*)\"|([^\]\"]*))\]\s*$", line)
        if m:
            only = m.group(1) or m.group(2)
            pending = not guide_languages.selected(only, lang_id)
            continue
        if pending:
            pending = False
            if line.strip() == "--":
                hidden = True
                continue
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


def dropped_chapters(lang_id):
    """Chapters the main file includes with an only= this language is not in."""
    dropped = set()
    for line in (GUIDE / "developer-guide.asciidoc").read_text(encoding="utf-8").splitlines():
        m = re.match(r"include::([^\[]+)\[([^\]]*)\]", line)
        if m:
            only = guide_languages.only_attribute(m.group(2))
            if only and not guide_languages.selected(only, lang_id):
                dropped.add(m.group(1))
    return dropped


def listed(path):
    if not path or not path.exists():
        return set()
    return {l.split()[0] for l in path.read_text(encoding="utf-8").splitlines()
            if l.strip() and not l.startswith("#")}


def main(argv):
    if "--language" not in argv:
        print(__doc__, file=sys.stderr)
        return 2
    lang_id = argv[argv.index("--language") + 1]
    lang = guide_languages.language(lang_id)
    snippets = lang.get("snippets")
    if not snippets:
        print("%s has no snippet twins in %s" % (lang_id, guide_languages.REGISTRY), file=sys.stderr)
        return 2
    twins = ROOT / snippets["dir"]
    complete = listed(ROOT / snippets["complete"] if "complete" in snippets else None)
    source_only = listed(ROOT / snippets["source_only"] if "source_only" in snippets else None)
    total = ported = 0
    failures = []
    gated = dropped_chapters(lang_id)
    for chapter in sorted(list(GUIDE.glob("*.asciidoc")) + list(GUIDE.glob("*.adoc"))):
        if chapter.name in gated:
            continue
        tags = chapter_tags(chapter, lang_id)
        if not tags:
            continue
        missing = []
        for tag, body in tags:
            twin = twins / (tag.replace("-", "_") + snippets["extension"])
            if tag in source_only:
                continue
            if not twin.exists():
                missing.append(tag)
                continue
            # The guide's callout list follows the block; the twin must carry
            # the same <n> marks or asciidoctor reports them missing.
            want, got = callouts(body), callouts(region(twin, tag, re.escape(snippets["comment"])))
            if want != got:
                failures.append("%s: callouts %s in the source, %s in the twin" % (twin.name, want, got))
        total += len(tags)
        ported += len(tags) - len(missing)
        if missing and chapter.name in complete:
            failures.append("%s was complete; no twin for %s" % (chapter.name, ", ".join(missing)))
        if "--summary" not in argv and missing:
            print("%-50s %4d/%-4d %s" % (chapter.name, len(tags) - len(missing), len(tags),
                                         " ".join(missing[:3]) + (" ..." if len(missing) > 3 else "")))
    print("%s twins: %d of %d source snippets" % (lang["name"], ported, total))
    for failure in failures:
        print("FAILED: " + failure, file=sys.stderr)
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
