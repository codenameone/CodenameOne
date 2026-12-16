#!/usr/bin/env python3
"""Render the PNGs syndication shows in place of SVGs and Mermaid diagrams.

DEV's image proxy (and other platforms) serves an SVG under an image/webp
content type, which no browser draws, so a syndicated chart simply vanishes.
Syndication swaps each SVG for the PNG written beside it here.

A Mermaid diagram is drawn by mermaid.js in the reader's browser on our site,
which no platform runs. Each one gets a PNG under static/blog/mermaid, named by
a hash of its source (syndicate_blog_posts.mermaid_png_ref), rendered with the
same mermaid release and settings as the site's light theme. Syndication links
that PNG on our own site; it once linked mermaid.ink, and DEV cached a failed
fetch from there as "image no longer exists" for good.

test_syndicate_blog_posts fails when a post has an SVG or a diagram without its
PNG. Needs Playwright with Chromium (the syndication runner's venv has both):
    python rasterize_blog_svgs.py            # missing PNGs only
    python rasterize_blog_svgs.py --force    # re-render all
"""

from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

from syndicate_blog_posts import (
    BLOG_DIR, REPO_ROOT, mermaid_diagrams, mermaid_png_ref, svg_local_path,
)

SVG_REF_RE = re.compile(r'(?:src="|\]\()(/[^")\s]+\.svg)[")]')

# The release and settings docs/website/layouts/shortcodes/mermaid.html uses.
MERMAID_URL = "https://cdn.jsdelivr.net/npm/mermaid@10/dist/mermaid.esm.min.mjs"
MERMAID_PAGE = """<!doctype html><html><head><meta charset="utf-8">
<style>html,body{margin:0;background:#fff}#d{display:inline-block;padding:16px;background:#fff}</style>
</head><body><div id="d"></div><script type="module">
import mermaid from "%s";
mermaid.initialize({startOnLoad: false, theme: "default", securityLevel: "loose",
                    fontFamily: "Poppins, system-ui, sans-serif"});
window.cn1Render = async (src) => {
  const {svg} = await mermaid.render("g" + Date.now(), src);
  document.getElementById("d").innerHTML = svg;
  const el = document.querySelector("#d svg");
  if (el.querySelector(".error-icon, .error-text")) throw new Error("Mermaid rendered an error diagram");
  const w = parseFloat(el.style.maxWidth) || el.getBoundingClientRect().width;
  el.style.maxWidth = "none"; el.setAttribute("width", w);
};
window.cn1Ready = true;
</script></body></html>""" % MERMAID_URL


def referenced_svgs(blog_dir: Path = BLOG_DIR) -> list[Path]:
    found = set()
    for path in blog_dir.glob("*.md"):
        for ref in SVG_REF_RE.findall(path.read_text(encoding="utf-8")):
            found.add(svg_local_path(ref))
    return sorted(found)


def blog_diagrams(blog_dir: Path = BLOG_DIR) -> dict[Path, str]:
    """Every Mermaid diagram the posts show, keyed by the PNG it syndicates as."""
    found: dict[Path, str] = {}
    for path in sorted(blog_dir.glob("*.md")):
        for diagram in mermaid_diagrams(path.read_text(encoding="utf-8")):
            found[svg_local_path(mermaid_png_ref(diagram))] = diagram
    return found


def render_svgs(browser, todo: list[Path]) -> None:
    page = browser.new_page(device_scale_factor=2)
    for svg in todo:
        page.goto(svg.resolve().as_uri())
        box = page.evaluate("""() => { const r = document.documentElement.getBoundingClientRect();
                                     return {w: Math.ceil(r.width), h: Math.ceil(r.height)}; }""")
        page.set_viewport_size({"width": max(box["w"], 1), "height": max(box["h"], 1)})
        page.locator("svg").first.screenshot(path=str(svg.with_suffix(".png")), omit_background=False)
        print(f"wrote {svg.with_suffix('.png').relative_to(REPO_ROOT)}")
    page.close()


def render_diagrams(browser, todo: dict[Path, str]) -> None:
    page = browser.new_page(device_scale_factor=2, viewport={"width": 1600, "height": 1200})
    page.set_content(MERMAID_PAGE)
    page.wait_for_function("window.cn1Ready === true")
    for png, diagram in todo.items():
        page.evaluate(f"window.cn1Render({json.dumps(diagram)})")
        png.parent.mkdir(parents=True, exist_ok=True)
        page.locator("#d").screenshot(path=str(png))
        print(f"wrote {png.relative_to(REPO_ROOT)}")
    page.close()


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--force", action="store_true")
    args = parser.parse_args(argv)
    svgs = [svg for svg in referenced_svgs()
            if svg.exists() and (args.force or not svg.with_suffix(".png").exists())]
    diagrams = {png: d for png, d in blog_diagrams().items() if args.force or not png.exists()}
    if not svgs and not diagrams:
        print("Every referenced SVG and Mermaid diagram has a PNG.")
        return 0
    from playwright.sync_api import sync_playwright
    with sync_playwright() as p:
        browser = p.chromium.launch()
        render_svgs(browser, svgs)
        render_diagrams(browser, diagrams)
        browser.close()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
