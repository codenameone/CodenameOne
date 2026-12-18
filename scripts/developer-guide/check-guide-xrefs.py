#!/usr/bin/env python3
"""Report developer guide cross-references that point at nothing.

Asciidoctor does not fail, or even warn, on a dangling internal reference. A
bare ``<<missing>>`` at least renders as the literal text ``[missing]``, which a
reader might notice; but ``<<missing,Some words>>`` renders as an ordinary link
with the right words and a href to an id that does not exist, so it looks
perfectly fine and silently goes nowhere. The introduction shipped two of those
pointing at an "Application Lifecycle" sidebar nobody ever wrote.

Working from the rendered HTML rather than the AsciiDoc source means both forms
are caught, along with anchors declared in any of AsciiDoc's several syntaxes.
"""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
import tempfile
from collections import defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import guide_languages  # noqa: E402
from urllib.parse import unquote

ASCIIDOC_SUFFIXES = {".adoc", ".asciidoc"}
# Only a comment block. A conditional written inside a listing is not displayed
# text -- asciidoctor resolves ifdef/ifeval before block parsing, so it fires from
# in there exactly as it would outside. Measured; an earlier version treated a
# listing as a hiding place and would have skipped a genuinely active directive.
FENCE_RE = re.compile(r"^(/{4,})\s*$")
ID_RE = re.compile(r'\bid="([^"]+)"')
HREF_RE = re.compile(r'href="#([^"]+)"')
# The guide renders as one page, so a RELATIVE href resolves against wherever that
# page happens to be served and reaches nothing that ships with it. Three survived
# from the wiki this book replaced -- link:Images[], link:Fonts[] and
# link:Supported-Properties#text-decoration[] -- naming pages that were never
# carried across, and a reader following one landed on a 404 while every gate
# reported success. Absolute URLs (checked by check-guide-links.py), root-relative
# paths and same-page fragments are all excluded.
RELATIVE_HREF_RE = re.compile(r'href="(?!#|/|[a-zA-Z][a-zA-Z0-9+.-]*:)([^"]+)"')
# Asciidoctor falls back to printing the raw id in brackets when a reference
# resolves to an anchor that carries no title -- an anchor on an image or a
# paragraph rather than on a section. The link works; the sentence reads
# "see [watch-complications]".
RAW_ID_LINK_RE = re.compile(r'<a href="#([^"]+)">\[\1\]</a>')
# Anchor syntaxes, used only to point the reader at the offending source file.
ANCHOR_SOURCE_RE = re.compile(r"<<([^>,]+)")


# The book has ifdef::backend-pdf[] branches, and the PDF is published alongside
# the HTML. Rendering only the default backend drops that content before any
# reference in it can be examined, so a dangling PDF-only xref would ship
# unchecked. Setting the attribute on an HTML render selects exactly the content
# the PDF build includes, without needing asciidoctor-pdf here. The two runs are
# checked SEPARATELY, never pooled: an anchor that exists only in the HTML branch
# must not be allowed to satisfy a reference made in the PDF branch.
# asciidoctor-pdf defines basebackend-pdf alongside backend-pdf, and the guide may
# legitimately test either, so the surrogate defines both. Missing the second one
# meant ifdef::basebackend-pdf[] content vanished from the render that was meant
# to be inspecting it.

# A rendered listing is markup, not links. Rouge wraps each token in a span, so a
# Java string literal such as "location.href=" reaches the HTML as text that ends
# in `href="`, and scanning the whole page for hrefs then reports the rest of the
# highlighted line as a relative URL. Strip listings before looking for links --
# nothing inside one is a cross-reference, and no anchor id is emitted there.
LISTING_RE = re.compile(r"<pre\b[^>]*>.*?</pre>", re.S)


def without_listings(markup: str) -> str:
    return LISTING_RE.sub("", markup)


BACKENDS = (("html", ()), ("pdf", ("backend-pdf", "basebackend-pdf")))
# The surrogate has one blind spot, and it cannot be closed from the command line.
# Setting backend-pdf makes `ifndef::backend-pdf[]` content disappear and
# `ifdef::backend-pdf[]` content appear, which is exactly right -- verified -- and
# is the only form this guide uses. It does NOT undefine `backend-html5`: the HTML
# converter sets that itself, after command-line attributes are applied, so even
# `-a backend-html5!` leaves it defined (measured). Content guarded by
# `ifdef::backend-html5[]` would therefore survive into the surrogate PDF render
# and could satisfy a PDF-only reference that the real asciidoctor-pdf build
# leaves dangling. The guide has no such conditional, so rather than model a
# construct that is not there -- or shell out to asciidoctor-pdf and try to read
# anchors back out of a PDF -- notice if one appears.
# Both spellings of the same thing: the boolean attribute the converter defines,
# and an ifeval comparing the {backend} value. The surrogate can model neither --
# it sets backend-pdf on an HTML render, so backend-html5 stays defined AND
# {backend} still reads "html5".
UNMODELLED_CONDITIONAL_RE = re.compile(
    r"^\s*if(n?def|eval)::.*"
    r"(\bbackend-html5\b|\bbasebackend-html\b|\{backend\}|\{basebackend\})"
)


def reject_unmodelled_conditionals(guide_dir: Path) -> None:
    for path in sorted(guide_dir.rglob("*")):
        if path.suffix not in ASCIIDOC_SUFFIXES or not path.is_file():
            continue
        open_fence: str | None = None
        for number, line in enumerate(path.read_text(encoding="utf-8").split("\n"), 1):
            # A directive inside a comment block is dropped by asciidoctor, so it
            # cannot affect the render and must not abort the gate.
            fence = FENCE_RE.match(line)
            if fence:
                token = fence.group(1)
                if open_fence is None:
                    open_fence = token
                elif token == open_fence:
                    open_fence = None
                continue
            if open_fence is not None:
                continue
            if UNMODELLED_CONDITIONAL_RE.match(line):
                raise SystemExit(
                    f"{path.name}:{number}: this file guards content on the HTML "
                    f"backend attribute. The PDF render here is an HTML render with "
                    f"backend-pdf set, and the converter re-defines backend-html5 "
                    f"afterwards, so that content cannot be excluded and a PDF-only "
                    f"reference into it would pass unchecked. Guard on backend-pdf "
                    f"(ifndef::backend-pdf[]) as the rest of the guide does, or teach "
                    f"this script to drive asciidoctor-pdf."
                )


def render(root: Path, attributes: tuple[str, ...] = (), language: str | None = None) -> str:
    with tempfile.TemporaryDirectory() as tmp:
        out = Path(tmp) / "guide.html"
        # Each language edition through the guide's extension: without it the
        # [only=...] blocks are plain open blocks and their sections vanish.
        command = guide_languages.render_command(language or guide_languages.ids()[0]) + ["--require", "rouge"]
        for attribute in attributes:
            command += ["-a", attribute]
        command += ["-o", str(out), str(root)]
        result = subprocess.run(command, capture_output=True, text=True)
        if result.returncode != 0:
            print(result.stderr, file=sys.stderr)
            raise SystemExit("asciidoctor failed to render the guide")
        return out.read_text(encoding="utf-8")


def packaged_asset(guide_dir: Path, target: str) -> bool:
    """Whether a relative href names a file that ships beside the rendered page.

    A link only works if BOTH published outputs carry the file, so this reproduces
    both filters rather than asking whether the path exists in the repository:

    * the HTML archive copies only the SUBDIRECTORIES of docs/developer-guide next
      to developer-guide.html, and skips `sketch`, so a root-level file such as
      Introduction.asciidoc is never in the zip however much it exists here;
    * the website rsync excludes `sketch/`, `*.asciidoc` and `*.adoc`, so a source
      file nested inside a packaged directory still does not reach the site.

    Getting this wrong in the permissive direction is the expensive one: it
    suppresses a finding for a link readers cannot follow.
    """
    path = target.split("#", 1)[0].split("?", 1)[0]
    if not path:
        return False
    candidate = (guide_dir / unquote(path)).resolve()
    try:
        relative_path = candidate.relative_to(guide_dir)
    except ValueError:
        return False  # escapes the guide directory, so neither output carries it
    if len(relative_path.parts) < 2:
        return False  # a root-level file; the archive copies directories only
    if relative_path.parts[0] == "sketch":
        return False
    if candidate.suffix in ASCIIDOC_SUFFIXES:
        return False  # excluded from the website copy at any depth
    return candidate.is_file()


def source_locations(guide_dir: Path, target: str) -> list[str]:
    """Find where a dangling target is referenced, so the error is actionable."""
    hits = []
    for path in sorted(guide_dir.rglob("*")):
        if path.suffix not in {".adoc", ".asciidoc"} or not path.is_file():
            continue
        for number, line in enumerate(path.read_text(encoding="utf-8").split("\n"), 1):
            for match in ANCHOR_SOURCE_RE.finditer(line):
                if match.group(1).strip() == target:
                    hits.append(f"{path.name}:{number}")
    return hits


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--guide-dir", default="docs/developer-guide", type=Path)
    args = parser.parse_args()

    guide_dir = args.guide_dir.resolve()
    reject_unmodelled_conditionals(guide_dir)
    root = guide_dir / "developer-guide.asciidoc"
    dangling: dict[str, int] = defaultdict(int)
    raw_id_links: dict[str, int] = defaultdict(int)
    relative: dict[str, int] = defaultdict(int)
    branches: dict[str, set[str]] = defaultdict(set)
    anchor_total = 0

    editions = [(f"{lang}/{name}", attributes, lang)
                for lang in guide_languages.ids() for name, attributes in BACKENDS]
    for name, attributes, lang in editions:
        # Strip listings before anything is collected. Ids are read from the same
        # stripped markup as the links: a sample containing id="x" would otherwise
        # register x as a real anchor and let a dangling <<x>> through.
        markup = without_listings(render(root, attributes, lang))
        ids = set(ID_RE.findall(markup))
        anchor_total = max(anchor_total, len(ids))
        for target in HREF_RE.findall(markup):
            if target not in ids:
                dangling[target] += 1
                branches[target].add(name)
        for target in RAW_ID_LINK_RE.findall(markup):
            raw_id_links[target] += 1
            branches[target].add(name)
        for target in RELATIVE_HREF_RE.findall(markup):
            if packaged_asset(guide_dir, target):
                continue
            relative[target] += 1
            branches[target].add(name)

    if not dangling and not raw_id_links and not relative:
        print(
            f"Cross-references OK: {anchor_total} anchors, every internal link "
            f"resolves in both the default and backend-pdf renders."
        )
        return 0

    for target in sorted(dangling):
        where = source_locations(guide_dir, target)
        location = ", ".join(where) if where else "not found in source (generated content?)"
        where_rendered = "/".join(sorted(branches[target])) + " render"
        print(
            f"{location}: <<{target}>> points at an id that does not exist in the "
            f"rendered book ({dangling[target]} reference(s), {where_rendered}).",
            file=sys.stderr,
        )
    for target in sorted(raw_id_links):
        where = source_locations(guide_dir, target)
        location = ", ".join(where) if where else "unknown"
        print(
            f"{location}: <<{target}>> resolves to an anchor with no title, so the "
            f"sentence renders the raw id as \"[{target}]\" "
            f"({raw_id_links[target]} reference(s)). Give the reference link text "
            f"(<<{target},some words>>) or move the anchor onto the section.",
            file=sys.stderr,
        )
    for target in sorted(relative):
        print(
            f"css.asciidoc or elsewhere: link:{target}[] renders as a relative URL "
            f"({relative[target]} reference(s)). The guide is one page, so this "
            f"reaches nothing that ships with it -- use an xref, or an absolute URL "
            f"if the destination really is off-site.",
            file=sys.stderr,
        )
    print(
        f"\n{len(dangling)} dangling, {len(raw_id_links)} untitled and "
        f"{len(relative)} relative cross-reference target(s).",
        file=sys.stderr,
    )
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
