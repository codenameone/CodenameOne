#!/usr/bin/env python3
"""Syndicate Codename One Hugo blog posts to dev.to.

Selects the oldest blog post under ``docs/website/content/blog`` that:

* has a ``date`` strictly after the eligibility floor (default: 2026-04-30),
* is at least ``--min-age-days`` old (default: 7),
* has not yet been syndicated to a given target platform.

For each unsyndicated platform on the chosen post the script POSTs the
content with ``canonical_url`` pointing back at the original on
``www.codenameone.com`` and records the resulting URL / id in
``scripts/website/syndication-state.json``.

Hashnode used to be driven from here too, but Hashnode shut down their
free public GraphQL API on 2026-05-13 and moved it behind a paid /
allow-listed offering. Hashnode is now syndicated through the saved-browser
flow in ``syndicate_browser_posts.py``.

Designed to run from a daily GitHub Action with only the Python standard
library available.
"""

from __future__ import annotations

import argparse
import datetime as dt
import hashlib
import json
import os
import re
import sys
import http.client
import urllib.error
import urllib.request
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable


REPO_ROOT = Path(__file__).resolve().parents[2]
BLOG_DIR = REPO_ROOT / "docs" / "website" / "content" / "blog"
STATE_FILE = REPO_ROOT / "scripts" / "website" / "syndication-state.json"
SITE_BASE_URL = "https://www.codenameone.com"

ELIGIBILITY_FLOOR = dt.date(2026, 4, 30)  # posts must be strictly newer than this
MIN_AGE_DAYS = 7

# Leave the background to the host theme so the aside works in dark mode.
CN1_BLURB = (
    '<aside style="border-left: 4px solid #007aff; '
    'padding: 14px 18px; margin: 24px 0; border-radius: 4px; font-size: 0.95em;">'
    "<strong>What is Codename One?</strong> Codename One is an open-source "
    "framework for building native iOS, Android, desktop, and web apps from a "
    "single Java or Kotlin codebase. Learn more at "
    '<a href="https://www.codenameone.com/">codenameone.com</a>.</aside>'
)

# Hugo-only tail blocks that should not be syndicated.
_HUGO_FOOTER_RE = re.compile(r"\n\s*---\s*\n+##\s*Discussion\b.*\Z", re.DOTALL | re.IGNORECASE)
_HUGO_SHORTCODE_RE = re.compile(r"\{\{<[^>]*>\}\}|\{\{%[^%]*%\}\}")

# Paired Mermaid shortcode: {{< mermaid >}} <diagram> {{< /mermaid >}} (and the
# {{% mermaid %}} variant). The website renders these client-side with
# mermaid.js, which the syndication targets cannot do. We must handle these
# before _HUGO_SHORTCODE_RE runs: that regex only strips the open/close tags and
# would otherwise leave the diagram source ("flowchart LR ...") inline as raw
# text in the syndicated post.
_MERMAID_BLOCK_RE = re.compile(
    r"\{\{[<%]\s*mermaid\b[^%>]*[%>]\}\}(.*?)\{\{[<%]\s*/\s*mermaid\s*[%>]\}\}",
    re.DOTALL,
)

# Each diagram is syndicated as a PNG we render and host ourselves
# (rasterize_blog_svgs.py), named by a hash of its source so an edited diagram
# gets a new file. It used to be a mermaid.ink link: DEV's image proxy fetched
# one while mermaid.ink failed, cached the failure, and showed "image no longer
# exists" in place of the diagram for good.
MERMAID_PNG_DIR = "/blog/mermaid"

DEVTO_TAGS = ["java", "mobile", "android", "ios"]

DEFAULT_PLATFORMS = "devto"


@dataclass
class Post:
    path: Path
    slug: str
    title: str
    date: dt.date
    front_matter: dict[str, Any]
    body: str

    @property
    def canonical_url(self) -> str:
        url_field = self.front_matter.get("url")
        if isinstance(url_field, str) and url_field.startswith("/"):
            return f"{SITE_BASE_URL}{url_field}"
        return f"{SITE_BASE_URL}/blog/{self.slug}/"

    @property
    def is_draft(self) -> bool:
        return str(self.front_matter.get("draft", "")).strip().lower() == "true"

    @property
    def cover_image(self) -> str | None:
        match = re.search(r"!\[[^\]]*\]\((/blog/[^)\s]+)\)", self.body)
        if match:
            return f"{SITE_BASE_URL}{match.group(1)}"
        return None


@dataclass
class State:
    raw: dict[str, Any] = field(default_factory=dict)

    @classmethod
    def load(cls, path: Path) -> "State":
        if not path.exists():
            return cls(raw={"posts": {}})
        with path.open("r", encoding="utf-8") as handle:
            data = json.load(handle)
        if "posts" not in data or not isinstance(data["posts"], dict):
            data["posts"] = {}
        return cls(raw=data)

    def save(self, path: Path) -> None:
        ordered = {key: self.raw[key] for key in ("_comment", "posts") if key in self.raw}
        for key, value in self.raw.items():
            if key not in ordered:
                ordered[key] = value
        with path.open("w", encoding="utf-8") as handle:
            json.dump(ordered, handle, indent=2, sort_keys=False)
            handle.write("\n")

    def is_syndicated(self, slug: str, platform: str) -> bool:
        post = self.raw["posts"].get(slug)
        if not post:
            return False
        entry = post.get(platform)
        return bool(entry and entry.get("url"))

    def record(self, slug: str, platform: str, payload: dict[str, Any]) -> None:
        post = self.raw["posts"].setdefault(slug, {})
        post[platform] = payload


def parse_front_matter(text: str) -> tuple[dict[str, Any], str]:
    """Parse the small subset of YAML front matter the blog uses.

    The site's posts use simple ``key: value`` pairs (no nesting, no lists),
    so a hand-rolled parser keeps this script dependency-free.
    """
    if not text.startswith("---\n"):
        raise ValueError("missing front matter")
    end = text.find("\n---\n", 4)
    if end == -1:
        raise ValueError("unterminated front matter")
    block = text[4:end]
    body = text[end + len("\n---\n") :]

    fm: dict[str, Any] = {}
    current_key: str | None = None
    current_lines: list[str] | None = None

    for raw_line in block.splitlines():
        if current_key is not None and (raw_line.startswith(" ") or raw_line.startswith("\t") or raw_line == ""):
            current_lines.append(raw_line)
            continue
        if current_lines is not None and current_key is not None:
            fm[current_key] = _coerce_scalar("\n".join(current_lines).strip())
            current_key = None
            current_lines = None

        match = re.match(r"^([A-Za-z0-9_]+):\s*(.*)$", raw_line)
        if not match:
            continue
        key, value = match.group(1), match.group(2)
        if value == "":
            current_key = key
            current_lines = []
        else:
            fm[key] = _coerce_scalar(value)

    if current_lines is not None and current_key is not None:
        fm[current_key] = _coerce_scalar("\n".join(current_lines).strip())

    return fm, body


def _coerce_scalar(value: str) -> Any:
    stripped = value.strip()
    if len(stripped) >= 2 and stripped[0] == stripped[-1] and stripped[0] in ("'", '"'):
        inner = stripped[1:-1]
        if stripped[0] == "'":
            inner = inner.replace("''", "'")
        return inner
    if stripped.lower() in ("true", "false"):
        return stripped.lower() == "true"
    return stripped


def parse_post(path: Path) -> Post | None:
    text = path.read_text(encoding="utf-8")
    try:
        fm, body = parse_front_matter(text)
    except ValueError:
        return None
    date_value = fm.get("date")
    if not isinstance(date_value, str):
        return None
    try:
        date = dt.date.fromisoformat(date_value[:10])
    except ValueError:
        return None
    slug = fm.get("slug") or path.stem
    title = fm.get("title") or slug
    return Post(path=path, slug=slug, title=str(title), date=date, front_matter=fm, body=body)


def discover_posts(blog_dir: Path) -> list[Post]:
    posts: list[Post] = []
    for path in sorted(blog_dir.glob("*.md")):
        if path.name.startswith("_"):
            continue
        post = parse_post(path)
        # Hugo does not publish a draft, so its canonical URL is a 404. A draft
        # sharing a date with the real post once sorted first by file name and
        # was syndicated in its place on every platform.
        if post is not None and not post.is_draft:
            posts.append(post)
    posts.sort(key=lambda p: p.date)
    return posts


def canonical_is_live(post: Post, timeout: float = 20.0) -> bool:
    """True when the post's canonical page answers 200: the last check before
    anything is published elsewhere pointing at it."""
    request = urllib.request.Request(post.canonical_url, method="HEAD",
                                     headers={"User-Agent": USER_AGENT})
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.status == 200
    except (urllib.error.URLError, OSError):
        return False


def select_candidate(
    posts: list[Post],
    state: State,
    platforms: list[str],
    today: dt.date,
    floor: dt.date,
    min_age_days: int,
    platform_filters: dict[str, Callable[[Post], bool]] | None = None,
) -> Post | None:
    """Pick the oldest eligible post still pending on at least one platform.

    ``platform_filters`` maps a platform name to a predicate deciding whether
    that platform wants a given post at all (e.g. foojay only takes the weekly
    Friday post). A post a platform does not want is treated as already
    satisfied for that platform, so it can never block the rotation.
    """
    cutoff = today - dt.timedelta(days=min_age_days)

    def pending(post: Post, platform: str) -> bool:
        wanted = platform_filters.get(platform) if platform_filters else None
        if wanted is not None and not wanted(post):
            return False
        return not state.is_syndicated(post.slug, platform)

    for post in posts:
        if post.date <= floor:
            continue
        if post.date > cutoff:
            continue
        if not any(pending(post, p) for p in platforms):
            continue
        return post
    return None


_RELATIVE_LINK_RE = re.compile(r"(\]\()(/(?!/)[^)\s]+)(\))")
# Keep the original HTML and its attributes intact; only rewrite URL values.
# Match whole quoted values so a '>' or attribute-like text inside one cannot
# be mistaken for the end of a tag or for another attribute.
_HTML_LINK_TAG_RE = re.compile(
    r'''<(?:a|img|video|source)\b(?:[^'">]|"[^"]*"|'[^']*')*>''',
    re.IGNORECASE,
)
_HTML_ATTRIBUTE_RE = re.compile(
    r'''([\w:-]+)(\s*=\s*)("[^"]*"|'[^']*'|[^\s>]+)'''
)


def absolutize_html_links(body: str) -> str:
    """Keep HTML media and fallback links on the source site after syndication."""
    def attribute(match: re.Match[str]) -> str:
        name, assignment, value = match.groups()
        if name.lower() not in {"href", "src", "poster"}:
            return match.group(0)
        quote = value[0] if value[0] in "\"'" else ""
        url = value[1:-1] if quote else value
        if not url.startswith("/") or url.startswith("//"):
            return match.group(0)
        return f"{name}{assignment}{quote}{SITE_BASE_URL}{url}{quote}"

    return _HTML_LINK_TAG_RE.sub(
        lambda tag: _HTML_ATTRIBUTE_RE.sub(attribute, tag.group(0)), body
    )


def absolutize_links(body: str) -> str:
    body = _RELATIVE_LINK_RE.sub(lambda m: f"{m.group(1)}{SITE_BASE_URL}{m.group(2)}{m.group(3)}", body)
    return absolutize_html_links(body)


def insert_blurb(body: str, blurb: str) -> str:
    """Insert ``blurb`` after the first non-image paragraph (i.e. after the fold)."""
    lines = body.split("\n")
    n = len(lines)
    i = 0
    # skip leading blank lines
    while i < n and lines[i].strip() == "":
        i += 1
    # skip a leading header image (a paragraph that is just a markdown image)
    if i < n and re.match(r"^!\[[^\]]*\]\([^)]+\)\s*$", lines[i].strip()):
        i += 1
        while i < n and lines[i].strip() == "":
            i += 1
    # skip the first paragraph of body text
    while i < n and lines[i].strip() != "":
        i += 1
    # i now points at the blank line (or EOF) following the first text paragraph
    insertion = ["", blurb, ""]
    return "\n".join(lines[:i] + insertion + lines[i:])


def mermaid_png_ref(diagram: str) -> str:
    """Site-relative path of the PNG rendered for a Mermaid ``diagram``.

    ``diagram`` is the block's source as _MERMAID_BLOCK_RE captures it; it is
    stripped here so the renderer and the syndicator name the same file.
    """
    digest = hashlib.sha256(diagram.strip().encode("utf-8")).hexdigest()[:16]
    return f"{MERMAID_PNG_DIR}/{digest}.png"


def mermaid_diagrams(body: str) -> list[str]:
    """The non-empty diagram sources of every Mermaid block in ``body``."""
    return [m.group(1).strip() for m in _MERMAID_BLOCK_RE.finditer(body) if m.group(1).strip()]


def render_mermaid_as_images(body: str) -> str:
    """Replace Hugo Mermaid shortcode blocks with rendered-image Markdown.

    Each ``{{< mermaid >}}...{{< /mermaid >}}`` block becomes a Markdown image
    pointing at the PNG rasterize_blog_svgs.py rendered for it on our own site,
    so syndicated readers see the chart instead of its raw source. The
    replacement sits between the surrounding blank lines of the original block,
    so it renders as a standalone image. A diagram with no PNG refuses the
    post: publishing a broken image is worse than publishing it a day later,
    and the blog-prose gate keeps that from reaching master.
    """
    def repl(match: "re.Match[str]") -> str:
        diagram = match.group(1).strip()
        if not diagram:
            return ""
        ref = mermaid_png_ref(diagram)
        if not svg_local_path(ref).exists():
            raise ValueError(f"no PNG for a Mermaid diagram ({ref}); "
                             "run scripts/website/rasterize_blog_svgs.py")
        return f"![Diagram]({ref})"

    return _MERMAID_BLOCK_RE.sub(repl, body)


# The {{< post-link path="/blog/x" text="..." >}} shortcode links to another
# post *only if that post exists in the current build*. On the website the daily
# rebuild resolves it into a real link once the target's publish date arrives;
# before then it renders as plain text. Syndication must do the same resolution
# here, because _HUGO_SHORTCODE_RE would otherwise strip the whole shortcode --
# link *and* its visible text -- leaving a dangling "the walkthrough is in ."
# sentence in the syndicated copy.
_POST_LINK_RE = re.compile(
    r"\{\{<\s*post-link\b([^>]*)>\}\}|\{\{%\s*post-link\b([^%]*)%\}\}",
    re.IGNORECASE,
)


def _shortcode_attr(attrs: str, name: str) -> str | None:
    match = re.search(rf'\b{name}\s*=\s*"([^"]*)"', attrs)
    return match.group(1) if match else None


def render_post_links(body: str, posts: list[Post], today: dt.date) -> str:
    """Resolve ``post-link`` shortcodes to real Markdown links (or plain text).

    Mirrors the Hugo shortcode: a link is emitted only when the target post
    exists and is already published as of ``today`` (production builds exclude
    future-dated posts); otherwise the shortcode's ``text`` is emitted bare, so
    a still-unpublished forward reference never becomes a 404.
    """
    by_path: dict[str, Post] = {}
    for post in posts:
        keys = {f"/blog/{post.slug}", f"/blog/{post.path.stem}"}
        url_field = post.front_matter.get("url")
        if isinstance(url_field, str) and url_field.startswith("/"):
            keys.add(url_field)
        for key in keys:
            by_path.setdefault(key.rstrip("/"), post)

    def repl(match: "re.Match[str]") -> str:
        attrs = match.group(1) if match.group(1) is not None else match.group(2)
        path = _shortcode_attr(attrs, "path")
        text = _shortcode_attr(attrs, "text") or ""
        if not path:
            return text
        target = by_path.get(path.rstrip("/"))
        if target is not None and target.date <= today:
            return f"[{text or target.title}]({target.canonical_url})"
        return text

    return _POST_LINK_RE.sub(repl, body)


# Hugo code-fence attributes (```java {class="cn1-no-try"}) drive website-only
# behaviour such as hiding the playground "Try it" button. Other platforms do not
# understand them: dev.to treats the whole info string as the language and drops
# highlighting. Keep the language, drop the attribute block.
_FENCE_ATTRS_RE = re.compile(r"^([ \t]*(?:`{3,}|~{3,})[ \t]*[\w+#.-]*)[ \t]*\{[^}\n]*\}[ \t]*$", re.MULTILINE)


def strip_fence_attributes(body: str) -> str:
    return _FENCE_ATTRS_RE.sub(r"\1", body)


# {{< code-langs >}} holds the same listing in several languages. The website
# labels each block with CSS, which no syndication target has, so the label is
# written out as a line of text above its fence.
_CODE_LANGS_RE = re.compile(r"\{\{<\s*code-langs\s*>\}\}(.*?)\{\{<\s*/\s*code-langs\s*>\}\}", re.DOTALL)
_CODE_LANG_FENCE_RE = re.compile(r"^```(java|kotlin|python)[ \t]*$", re.MULTILINE)
_CODE_LANG_LABELS = {"java": "Java", "kotlin": "Kotlin", "python": "Python"}


def label_code_langs(body: str) -> str:
    def block(match: re.Match[str]) -> str:
        return _CODE_LANG_FENCE_RE.sub(
            lambda m: f"**{_CODE_LANG_LABELS[m.group(1)]}**\n\n```{m.group(1)}", match.group(1))

    return _CODE_LANGS_RE.sub(block, body)


_SVG_REF_RE = re.compile(r'(src="|\]\()(/[^")\s]+)\.svg(?=[")])')


def svg_local_path(ref: str) -> Path:
    """Where the file behind a site-relative ``/....svg`` reference lives."""
    if ref.startswith("/developer-guide/img/"):
        return REPO_ROOT / "docs/developer-guide/img" / ref.removeprefix("/developer-guide/img/")
    return REPO_ROOT / "docs/website/static" / ref.lstrip("/")


def prefer_png_over_svg(body: str) -> str:
    """Point every SVG image at the PNG rendered beside it.

    DEV's image proxy serves an SVG as image/webp, which no browser draws, so
    the Flutter post's charts were blank there. rasterize_blog_svgs.py writes
    the PNGs, and a test fails when a post's SVG has none.
    """
    def swap(match: re.Match[str]) -> str:
        if svg_local_path(match[2] + ".png").exists():
            return f"{match[1]}{match[2]}.png"
        return match[0]
    return _SVG_REF_RE.sub(swap, body)


_WEEKLY_PREVIEW_HEADING_RE = re.compile(r"^(#{2,3})[ \t]+Coming This Week[ \t]*$", re.M)


def retitle_weekly_preview(body: str) -> str:
    """The weekly release post previews the coming week under "Coming This
    Week". A syndicated copy goes out days later, when those posts are already
    out, so the heading would read wrong there; only the heading line changes,
    never prose that mentions the phrase."""
    return _WEEKLY_PREVIEW_HEADING_RE.sub(r"\1 Last Week on the Codename One Blog", body)


_WEEKLY_MORE_HEADING_RE = re.compile(r"^(#{2,3})[ \t]+More This Week[ \t]*$", re.M)
_RELATIVE_TIME_RE = re.compile(r"\b(?:this\s+week|today|tomorrow|next\s+(?:week|friday))\b", re.I)


_WEEKLY_MORE_LINK_RE = re.compile(r"\]\(#more-this-week\)")


def retitle_weekly_more(body: str) -> str:
    """The weekly post's "More This Week" section is read days later elsewhere.

    A renamed heading has a new anchor, so the post's own links to the section
    are moved with it. Foojay's editor had to repair one by hand.
    """
    body, renamed = _WEEKLY_MORE_HEADING_RE.subn(r"\1 More From This Release", body)
    if renamed:
        body = _WEEKLY_MORE_LINK_RE.sub("](#more-from-this-release)", body)
    return body


def dateline(post: Post, body: str) -> str:
    """Prefix the original publication date when the prose uses relative time.

    "This week", "tomorrow" and "next Friday" are written for the day a post
    goes out on codenameone.com. Syndicated copies appear a week or more
    later, where those words point at the wrong days; a dateline anchors them
    without rewriting the author's prose."""
    if not _RELATIVE_TIME_RE.search(body):
        return body
    when = f"{post.date:%B} {post.date.day}, {post.date.year}"
    line = f"*Originally published on [codenameone.com]({post.canonical_url}) on {when}.*"
    return f"{line}\n\n{body}"


GUIDE_ANCHORS_URL = f"{SITE_BASE_URL}/developer-guide/anchors.json"
_GUIDE_ANCHOR_LINK_RE = re.compile(r"(\]\(|href=[\"'])(?:https://www\.codenameone\.com)?/developer-guide/#([A-Za-z0-9_.:-]+)")
_guide_routes_cache: dict[str, str] | None = None


def load_guide_routes(strict: bool = False) -> dict[str, str]:
    """The site's anchor -> chapter map, written by the guide build.

    /developer-guide/#id works on codenameone.com only through a script that
    reads this map; a reader without it, a crawler, or an editor checking the
    link lands on the index page. Fetched from the live site because the file
    is generated, never committed. An empty map leaves every link as written."""
    global _guide_routes_cache
    if _guide_routes_cache is None:
        try:
            req = urllib.request.Request(GUIDE_ANCHORS_URL, headers={"User-Agent": "CodenameOneBlogSyndicator/1.0"})
            with urllib.request.urlopen(req, timeout=30) as resp:
                data = json.loads(resp.read().decode("utf-8"))
            _guide_routes_cache = {k: v for k, v in data.items() if isinstance(v, str)} if isinstance(data, dict) else {}
        except (OSError, ValueError, TypeError, http.client.HTTPException) as error:
            # A truncated body raises IncompleteRead, an HTTPException.
            if strict:
                # Foojay's retry must rebuild the bytes already on its branch,
                # so a submission never goes out with links a later attempt
                # would resolve differently.
                raise RuntimeError(f"Developer guide anchor map unavailable: {error}") from error
            _guide_routes_cache = {}
    return _guide_routes_cache


def resolve_guide_anchors(body: str, routes: dict[str, str]) -> str:
    def repl(m: "re.Match[str]") -> str:
        target = routes.get(m.group(2))
        if not target or not target.startswith("/developer-guide/"):
            return m.group(0)
        return f"{m.group(1)}{SITE_BASE_URL}{target}"
    return _GUIDE_ANCHOR_LINK_RE.sub(repl, body)


_NEXT_DAY_TEASER_RE = re.compile(
    r"[ \t]*\b(?:Tomorrow|Next\s+(?:week|Friday)):\s*\[[^\]]+\]\([^)]+\)\.?[ \t]*$")


def drop_next_day_teaser(body: str) -> str:
    """Drop a closing "Tomorrow: [next post](...)" sentence.

    It points at the day after the post went out on codenameone.com, which
    a syndicated copy read a week later has long passed. Only the sentence
    goes, never the paragraph it ends."""
    lines = body.rstrip("\n").split("\n")
    lines[-1] = _NEXT_DAY_TEASER_RE.sub("", lines[-1]).rstrip()
    return "\n".join(lines)


def render_syndicated_body(post: Post, posts: list[Post] | None = None, today: dt.date | None = None,
                           guide_routes: dict[str, str] | None = None, with_dateline: bool = True,
                           strict_guide_routes: bool = False) -> str:
    body = post.body.strip("\n")
    body = _HUGO_FOOTER_RE.sub("", body)
    body = render_mermaid_as_images(body)
    body = strip_fence_attributes(body)
    body = label_code_langs(body)
    body = render_post_links(body, posts or [], today or dt.date.today())
    body = retitle_weekly_preview(body)
    body = retitle_weekly_more(body)
    body = _HUGO_SHORTCODE_RE.sub("", body).rstrip()
    body = prefer_png_over_svg(body)
    if guide_routes is None and _GUIDE_ANCHOR_LINK_RE.search(body):
        # Only a post that links into the guide pays for the live lookup.
        guide_routes = load_guide_routes(strict=strict_guide_routes)
    body = resolve_guide_anchors(body, guide_routes or {})
    body = absolutize_links(body)
    body = drop_next_day_teaser(body)
    body = insert_blurb(body, CN1_BLURB)
    if with_dateline:
        body = dateline(post, body)
    return body


USER_AGENT = "CodenameOneBlogSyndicator/1.0 (+https://github.com/codenameone/CodenameOne)"


class HttpJsonError(RuntimeError):
    """An HTTP error from a JSON endpoint, carrying the status code and body."""

    def __init__(self, url: str, status: int, detail: str) -> None:
        super().__init__(f"{url} returned HTTP {status}: {detail}")
        self.status = status
        self.detail = detail


def http_post_json(url: str, headers: dict[str, str], payload: dict[str, Any]) -> dict[str, Any]:
    data = json.dumps(payload).encode("utf-8")
    request = urllib.request.Request(url, data=data, method="POST")
    request.add_header("Content-Type", "application/json")
    request.add_header("User-Agent", USER_AGENT)
    request.add_header("Accept", "application/json")
    for key, value in headers.items():
        request.add_header(key, value)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            body = response.read().decode("utf-8")
    except urllib.error.HTTPError as err:
        detail = err.read().decode("utf-8", errors="replace")
        raise HttpJsonError(url, err.code, detail) from err
    if not body:
        return {}
    return json.loads(body)


def http_get_json(url: str, headers: dict[str, str]) -> Any:
    request = urllib.request.Request(url, method="GET")
    request.add_header("User-Agent", USER_AGENT)
    request.add_header("Accept", "application/json")
    for key, value in headers.items():
        request.add_header(key, value)
    try:
        with urllib.request.urlopen(request, timeout=60) as response:
            body = response.read().decode("utf-8")
    except urllib.error.HTTPError as err:
        detail = err.read().decode("utf-8", errors="replace")
        raise HttpJsonError(url, err.code, detail) from err
    if not body:
        return {}
    return json.loads(body)


def find_devto_article_by_canonical(canonical_url: str, api_key: str) -> dict[str, Any] | None:
    """Return the caller's already-published dev.to article for ``canonical_url``.

    Used to self-heal when a POST is rejected with "Canonical url has already
    been taken" -- the post is live on dev.to but its URL was never recorded in
    our state (e.g. a prior run published it but failed before committing state).
    Looking the article up lets us record it and advance the rotation instead of
    wedging on the same post forever.
    """
    target = canonical_url.rstrip("/")
    page = 1
    while page <= 20:  # Hard stop prevents an unexpected API response from paging forever.
        articles = http_get_json(
            f"https://dev.to/api/articles/me/all?per_page=100&page={page}",
            headers={"api-key": api_key, "Accept": "application/vnd.forem.api-v1+json"},
        )
        if not isinstance(articles, list) or not articles:
            break
        for article in articles:
            if str(article.get("canonical_url") or "").rstrip("/") == target:
                return {
                    "id": article.get("id"),
                    "url": article.get("url") or article.get("canonical_url"),
                    "syndicated_at": article.get("published_at")
                    or dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
                    "recovered": True,
                }
        page += 1
    return None


def publish_to_devto(post: Post, body_markdown: str, api_key: str, draft: bool = False) -> dict[str, Any]:
    payload: dict[str, Any] = {
        "article": {
            "title": post.title,
            "body_markdown": body_markdown,
            "published": not draft,
            "canonical_url": post.canonical_url,
            "tags": DEVTO_TAGS,
            "description": str(post.front_matter.get("description") or "")[:250] or None,
        }
    }
    cover = post.cover_image
    if cover:
        payload["article"]["main_image"] = cover
    payload["article"] = {k: v for k, v in payload["article"].items() if v is not None}

    try:
        response = http_post_json(
            "https://dev.to/api/articles",
            headers={"api-key": api_key, "Accept": "application/vnd.forem.api-v1+json"},
            payload=payload,
        )
    except HttpJsonError as err:
        # A 422 "Canonical url has already been taken" means this post is already
        # live on dev.to but we never recorded it. Recover its URL so the caller
        # records it and the rotation advances, instead of failing every run.
        if err.status == 422 and "canonical url has already been taken" in err.detail.lower():
            existing = find_devto_article_by_canonical(post.canonical_url, api_key)
            if existing:
                return existing
        raise
    article_id = response.get("id")
    # The URL field on dev.to returns the public canonical URL of the article,
    # but for unpublished drafts that URL 404s for anyone who is not the author.
    # In draft mode point users at the dashboard, where the draft is editable.
    if draft and article_id:
        url = f"https://dev.to/dashboard/{article_id}/edit"
    else:
        url = response.get("url") or response.get("canonical_url")
    return {
        "id": article_id,
        "url": url,
        "syndicated_at": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
    }


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--dry-run", action="store_true", help="Do not call any APIs; print what would happen.")
    parser.add_argument("--draft-mode", action="store_true",
                        help="Create as draft (dev.to: published=false; Hashnode: createDraft) instead of publishing. Useful for verifying formatting without going live.")
    parser.add_argument(
        "--platforms",
        default=DEFAULT_PLATFORMS,
        help=f"Comma-separated subset of platforms to consider (default: {DEFAULT_PLATFORMS}).",
    )
    parser.add_argument(
        "--today",
        default=None,
        help="Override today's date (YYYY-MM-DD). Useful for testing.",
    )
    parser.add_argument(
        "--floor",
        default=ELIGIBILITY_FLOOR.isoformat(),
        help=f"Posts must be dated strictly after this date (default: {ELIGIBILITY_FLOOR.isoformat()}).",
    )
    parser.add_argument(
        "--min-age-days",
        type=int,
        default=MIN_AGE_DAYS,
        help=f"Minimum post age in days before syndicating (default: {MIN_AGE_DAYS}).",
    )
    parser.add_argument(
        "--blog-dir",
        default=str(BLOG_DIR),
        help="Directory containing Hugo blog posts.",
    )
    parser.add_argument(
        "--state-file",
        default=str(STATE_FILE),
        help="Path to syndication state JSON.",
    )
    return parser.parse_args(argv)


def is_platform_configured(platform: str) -> bool:
    if platform == "devto":
        return bool(os.environ.get("DEVTO_API_KEY"))
    return False


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    today = dt.date.fromisoformat(args.today) if args.today else dt.date.today()
    floor = dt.date.fromisoformat(args.floor)
    requested_platforms = [p.strip() for p in args.platforms.split(",") if p.strip()]
    blog_dir = Path(args.blog_dir)
    state_file = Path(args.state_file)

    if args.dry_run:
        platforms = requested_platforms
    else:
        platforms = []
        for platform in requested_platforms:
            if is_platform_configured(platform):
                platforms.append(platform)
            else:
                # Skipping an unconfigured platform here (instead of failing) keeps
                # the candidate selector from getting stuck on a post that can never
                # be fully syndicated. Once the missing creds appear, the next run
                # picks up where this one left off.
                print(f"[{platform}] credentials not configured; skipping platform.")

    if not platforms:
        print("No platforms are configured; nothing to do.")
        return 0

    posts = discover_posts(blog_dir)
    state = State.load(state_file)
    candidate = select_candidate(posts, state, platforms, today, floor, args.min_age_days)
    if candidate is None:
        print("No syndication candidate found today.")
        return 0

    print(f"Selected post: {candidate.slug} (date={candidate.date.isoformat()})")
    body_markdown = render_syndicated_body(candidate, posts, today)

    any_change = False
    failures: list[str] = []

    for platform in platforms:
        if state.is_syndicated(candidate.slug, platform):
            print(f"  [{platform}] already syndicated; skipping.")
            continue
        if args.dry_run:
            print(f"  [{platform}] dry run — would publish {len(body_markdown)} chars, canonical {candidate.canonical_url}")
            continue
        try:
            if platform == "devto":
                result = publish_to_devto(
                    candidate, body_markdown, os.environ["DEVTO_API_KEY"],
                    draft=args.draft_mode,
                )
            else:
                raise RuntimeError(f"unknown platform: {platform}")
        except Exception as err:  # noqa: BLE001 — surface any failure as per-platform
            print(f"  [{platform}] FAILED: {err}", file=sys.stderr)
            failures.append(platform)
            continue

        if not result.get("url"):
            print(f"  [{platform}] response missing URL: {result}", file=sys.stderr)
            failures.append(platform)
            continue

        state.record(candidate.slug, platform, result)
        any_change = True
        print(f"  [{platform}] published: {result['url']}")

    if any_change:
        state.save(state_file)
        print(f"Updated state file: {state_file}")

    if failures:
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
