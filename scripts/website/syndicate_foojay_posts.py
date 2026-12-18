#!/usr/bin/env python3
"""Prepare or submit Friday digests using Foojay's GitHub article-bundle workflow.

Reuses the existing discovery, seven-day delay, body renderer and state file.
The default is an offline dry run; --submit creates a PR for editorial review.
See foojay-syndication.md for token/fork setup and migration behavior.
"""

from __future__ import annotations

import argparse
import base64
import datetime as dt
import hashlib
import json
import os
import re
import subprocess
import sys
import urllib.parse
import urllib.request
from dataclasses import replace
from io import BytesIO
from pathlib import Path
from typing import Any

from syndicate_blog_posts import (
    BLOG_DIR, ELIGIBILITY_FLOOR, MIN_AGE_DAYS, REPO_ROOT,
    STATE_FILE, USER_AGENT, Post, State, _MERMAID_BLOCK_RE, canonical_is_live,
    discover_posts, render_syndicated_body, select_candidate,
)

UPSTREAM = "foojayio/website"
AUTHOR = "shai-almog"
MAX_IMAGE_BYTES = 4_000_000  # Foojay scripts/validate/Frontmatter.java
MAX_HERO_BYTES = 800_000
MAX_BUNDLE_BYTES = 15_000_000
STATIC_DIR = REPO_ROOT / "docs/website/static"
IMAGE_RE = re.compile(r'(!\[[^\]]*\]\()([^\s)]+)([^)]*\))')
HTML_IMAGE_RE = re.compile(r'(<img\b[^>]*\bsrc=["\'])([^"\']+)(["\'])', re.I)
# Foojay's categories for posts about Codename One (template/categories.md).
# Names must match that list exactly: "Java" is not one, and an editor renamed
# it to "Java Core" by hand on every submission.
CATEGORIES = ["Java Core", "Codename One"]
_ANCHOR_LINK_RE = re.compile(r"\]\(#([^)\s]+)\)")
_HEADING_RE = re.compile(r"^#{2,6}[ \t]+(.+?)[ \t]*$")
_EXPLICIT_ID_RE = re.compile(r"""\bid=["']([^"']+)["']|\{#([^}\s]+)\}""")
MAX_RELATED = 6
MAX_DESCRIPTION = 159
# Foojay's editors cap the long edge and turn a large PNG into a JPEG before
# publishing (.claude/skills/foojay-schedule-posts-single/resize_images.py).
MAX_IMAGE_EDGE = 1600
PNG_TO_JPEG_BYTES = 100_000
_WEEKLY_SECTION_RE = re.compile(
    r"^## (?:Coming This Week|Last Week on the Codename One Blog)[ \t]*\n.*?(?=^## |\Z)", re.M | re.S)
_LONE_IMAGE_RE = re.compile(r"^!\[([^\]]*)\]\(([^\s)]+)\)\s*$")
_FIGURE_GRID_RE = re.compile(r'^<div class="release-screenshots"[^>]*>\n(.*?)^</div>[ \t]*$', re.M | re.S)
_FIGURE_RE = re.compile(r'<figure\b.*?</figure>', re.S)
_STOPWORDS = set("""a an and are as at be by for from how in into is it its of on or that the this to
your you we our with without what why when who will can new one app apps java codename""".split())


def accepts(post: Post) -> bool:
    return post.date.weekday() == 4


def validate_slug(slug: str) -> None:
    if not re.fullmatch(r"[a-z0-9]+(?:-[a-z0-9]+)*", slug):
        raise ValueError(f"Invalid Foojay article slug: {slug!r}")


def render_body(post: Post, posts: list[Post], today: dt.date) -> str:
    # Foojay supports native Mermaid fences. Convert before the shared renderer
    # would replace CN1's shortcode with an externally hosted diagram image.
    body = _MERMAID_BLOCK_RE.sub(
        lambda m: "\n```mermaid\n" + m.group(1).strip() + "\n```\n", post.body,
    )
    # Foojay prints "originally published" from canonical:, and its editors
    # drop the week's schedule, which is stale by the time the post runs.
    body = render_syndicated_body(replace(post, body=body), posts, today, with_dateline=False,
                                  strict_guide_routes=True)
    return _WEEKLY_SECTION_RE.sub("", body)


def heading_anchor(title: str) -> str:
    """The anchor a Markdown heading gets: lower case, punctuation dropped,
    spaces to hyphens. Link text and emphasis markers do not take part."""
    title = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", title)
    title = re.sub(r"[^\w\- ]", "", title.lower())
    return title.strip().replace(" ", "-")


def check_anchor_links(lines: list[str]) -> None:
    """Fail on a link to a section the article does not have.

    The body Foojay receives is not the body the blog publishes: sections are
    dropped and headings renamed on the way, and a link that worked on the blog
    can be left pointing at nothing. An editor found one in review.
    """
    anchors: set[str] = set()
    links: list[str] = []
    fence = None
    for line in lines:
        marker = re.match(r"^ {0,3}(`{3,}|~{3,})", line)
        if marker:
            if fence is None:
                fence = marker.group(1)
            elif marker.group(1)[0] == fence[0] and len(marker.group(1)) >= len(fence):
                fence = None
            continue
        if fence is not None:
            continue
        heading = _HEADING_RE.match(line)
        if heading:
            anchors.add(heading_anchor(_EXPLICIT_ID_RE.sub("", heading.group(1))))
        for found in _EXPLICIT_ID_RE.finditer(line):
            anchors.add(found.group(1) or found.group(2))
        links.extend(_ANCHOR_LINK_RE.findall(line))
    missing = sorted({link for link in links if link not in anchors})
    if missing:
        raise ValueError("Foojay body links to sections it does not have: "
                         + ", ".join("#" + link for link in missing))


def absolutize_url(url: str) -> str:
    return urllib.parse.urljoin("https://www.codenameone.com/", url.strip())


def foojay_description(text: str) -> str:
    """Whole sentences under Foojay's 160 character limit, never a cut one.

    The earliest run of sentences that fits and says something (100+
    characters) wins; otherwise the longest that fits. Only a description
    with no sentence short enough is cut, at a word."""
    if len(text) <= MAX_DESCRIPTION:
        return text
    sentences = re.split(r"(?<=[.!?])\s+", text)
    runs = []
    for i in range(len(sentences)):
        for j in range(i + 1, len(sentences) + 1):
            run = " ".join(sentences[i:j])
            if len(run) > MAX_DESCRIPTION:
                break
            runs.append((i, run))
    substantial = [run for _i, run in runs if len(run) >= 100]
    if substantial:
        return substantial[0]
    if runs:
        return max((run for _i, run in runs), key=len)
    return text[:MAX_DESCRIPTION - 3].rsplit(" ", 1)[0] + "..."


def _words(post: Post) -> set[str]:
    text = f"{post.title} {post.front_matter.get('description') or ''}".lower()
    return {w for w in re.findall(r"[a-z0-9]+", text) if len(w) > 2 and w not in _STOPWORDS}


def related_posts(post: Post, posts: list[Post], state: State | None) -> list[str]:
    """Earlier posts already on Foojay, most related first.

    Foojay's editors add up to six genuinely related posts to every article.
    A post this one links to comes first; the rest rank by words shared
    with the title and description, newest first on a tie."""
    if state is None:
        return []
    on_foojay = {p.slug: p for p in posts
                 if p.slug != post.slug and p.date < post.date and state.is_syndicated(p.slug, "foojay")}
    linked = [slug for slug in on_foojay if f"/blog/{slug}/" in post.body]
    mine = _words(post)
    scored = sorted(((len(mine & _words(p)), p.date, slug) for slug, p in on_foojay.items()
                     if slug not in linked), reverse=True)
    ranked = linked + [slug for score, _date, slug in scored if score >= 2]
    return ranked[:MAX_RELATED]


def _gallery(items: list[tuple[str, str]]) -> list[str]:
    cols = min(len(items), 3)
    return ([f'{{{{< gallery cols="{cols}" >}}}}'] +
            [f"{name} | {caption.replace('|', '-')}" for name, caption in items] +
            ["{{< /gallery >}}"])


def galleries(lines: list[str]) -> list[str]:
    """Bare body images become Foojay gallery shortcodes, which enlarge on click.

    Adjacent images share one gallery, as Foojay's editors group them."""
    out: list[str] = []
    group: list[tuple[str, str]] = []
    fence: str | None = None
    for line in lines:
        marker = re.match(r"^\s*(`{3,}|~{3,})", line)
        if marker:
            value = marker.group(1)
            if fence is None:
                fence = value
            elif value[0] == fence[0] and len(value) >= len(fence):
                fence = None
        image = None if fence is not None or marker else _LONE_IMAGE_RE.match(line)
        if image and "://" not in image.group(2):
            group.append((image.group(2), image.group(1)))
            continue
        if group:
            out += _gallery(group)
            group = []
        out.append(line)
    if group:
        out += _gallery(group)
    return out


def figure_grids_to_galleries(body: str) -> str:
    """A raw HTML screenshot grid becomes a gallery: figcaption is the caption,
    alt the description. The shortcode has no links; the text nearby has them."""
    def repl(m: "re.Match[str]") -> str:
        items = []
        for fig in _FIGURE_RE.findall(m.group(1)):
            src = re.search(r'\bsrc=["\']([^"\']+)', fig)
            if not src:
                continue
            alt = re.search(r'\balt=["\']([^"\']*)', fig)
            cap = re.search(r"<figcaption>(.*?)</figcaption>", fig, re.S)
            caption = re.sub(r"<[^>]+>", "", cap.group(1)).strip() if cap else ""
            items.append(f"{src.group(1)} | {caption or (alt.group(1) if alt else '')}"
                         + (f" | {alt.group(1)}" if alt and caption else ""))
        if not items:
            return m.group(0)
        return "\n".join([f'{{{{< gallery cols="{min(len(items), 3)}" >}}}}', *items, "{{< /gallery >}}"])
    return _FIGURE_GRID_RE.sub(repl, body)


def published_slugs(tree: dict) -> set[str]:
    return {m.group(1) for item in tree["tree"]
            if (m := re.fullmatch(r"content/posts/(?:[^/]+/)*([^/]+)/index\.(?:md|adoc)", item["path"]))}


def foojay_catalog(github: Any, post: Post, head_repo: str) -> set[str]:
    """The slugs Foojay had published when this submission was first built.

    Foojay's validator fails a PR whose related_posts names a slug it does not
    have. A retry after a crash must rebuild the bytes already on the branch,
    so when the branch exists its own base commit is the catalog, not today's
    upstream, which may have published another of the related posts since."""
    validate_slug(post.slug)
    branch = f"cn1-syndication/{post.slug}"
    ref = github.api(f"repos/{head_repo}/git/ref/heads/{branch}", optional=True)
    if ref:
        commit = github.api(f"repos/{head_repo}/git/commits/{ref['object']['sha']}")
        parents = commit.get("parents") or []
        if len(parents) != 1:
            raise RuntimeError(f"Existing {branch} is not a single bundle commit; review it before retrying")
        tree_sha = github.api(f"repos/{head_repo}/git/commits/{parents[0]['sha']}")["tree"]["sha"]
    else:
        base = github.api(f"repos/{UPSTREAM}")["default_branch"]
        tree_sha = github.api(f"repos/{UPSTREAM}/commits/{base}")["commit"]["tree"]["sha"]
    tree = github.api(f"repos/{UPSTREAM}/git/trees/{tree_sha}?recursive=1")
    if tree.get("truncated"):
        raise RuntimeError("Foojay tree was truncated; cannot list published posts")
    return published_slugs(tree)


def publishable_image(name: str, data: bytes) -> tuple[str, bytes]:
    """Cap the long edge and turn a large PNG into a JPEG, as Foojay's editors
    do before publishing. Without Pillow the image goes as it is."""
    if not name.lower().endswith((".png", ".jpg", ".jpeg")):
        return name, data
    try:
        from PIL import Image, ImageOps
    except ImportError:
        return name, data
    try:
        img = Image.open(BytesIO(data))
        img.load()
    except (OSError, ValueError, Image.DecompressionBombError):
        return name, data  # read_image and the cover checks judge the bytes
    # Re-encoding drops the EXIF orientation tag, so a phone photo would
    # come out sideways unless the pixels are rotated first.
    # exif_transpose always returns a copy, so ask the tag itself; an image
    # that needs no turn keeps its bytes (and a small APNG its frames).
    turned = img.getexif().get(0x0112, 1) not in (0, 1)
    if turned:
        rotated = ImageOps.exif_transpose(img)
        img.close()
        img = rotated
    with img:
        to_jpeg = name.lower().endswith(".png") and len(data) > PNG_TO_JPEG_BYTES
        if max(img.size) <= MAX_IMAGE_EDGE and not to_jpeg and not turned:
            return name, data
        if max(img.size) > MAX_IMAGE_EDGE:
            img.thumbnail((MAX_IMAGE_EDGE, MAX_IMAGE_EDGE), Image.LANCZOS)
        out = BytesIO()
        if to_jpeg or name.lower().endswith((".jpg", ".jpeg")):
            if img.mode in ("RGBA", "LA", "P"):
                rgba = img.convert("RGBA")
                flat = Image.new("RGB", rgba.size, (255, 255, 255))
                flat.paste(rgba, mask=rgba.split()[-1])
                img = flat
            img.convert("RGB").save(out, "JPEG", quality=85, optimize=True, progressive=True)
            return re.sub(r"\.png$", ".jpg", name, flags=re.I), out.getvalue()
        img.save(out, "PNG", optimize=True)
        return name, out.getvalue()


def read_image(url: str, static_dir: Path) -> bytes:
    parsed = urllib.parse.urlsplit(url)
    if parsed.scheme not in {"http", "https"}:
        raise ValueError(f"Unsupported image URL: {url}")
    if parsed.netloc in {"www.codenameone.com", "codenameone.com"}:
        root = static_dir.resolve()
        relative = urllib.parse.unquote(parsed.path).lstrip("/")
        local = (root / relative).resolve()
        if not local.is_relative_to(root):
            raise ValueError("Image path escapes the static directory")
        if not local.exists() and relative.startswith("developer-guide/img/"):
            # build.sh copies guide assets here when building the website;
            # syndication runs without that build, so read their tracked source.
            guide_root = (root.parent.parent / "developer-guide/img").resolve()
            local = (guide_root / relative.removeprefix("developer-guide/img/")).resolve()
            if not local.is_relative_to(guide_root):
                raise ValueError("Image path escapes the developer guide image directory")
        data = local.read_bytes()
    else:
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(request, timeout=60) as response:
            data = response.read(MAX_IMAGE_BYTES + 1)
    if not data or len(data) > MAX_IMAGE_BYTES:
        raise ValueError(f"Image is empty or exceeds Foojay's 4 MB limit: {url}")
    return data


def build_bundle(post: Post, posts: list[Post], today: dt.date,
                 static_dir: Path = STATIC_DIR, state: State | None = None,
                 published: set[str] | None = None) -> dict[str, bytes]:
    validate_slug(post.slug)
    if str(post.front_matter.get("author", "")).strip() != "Shai Almog":
        raise ValueError("Foojay author mapping is only configured for Shai Almog")
    description = " ".join(str(post.front_matter.get("description") or "").split())
    if not description or not post.title.strip():
        raise ValueError("Foojay requires a title and description")
    description = foojay_description(description)
    if not post.cover_image:
        raise ValueError("Foojay requires a preview image")
    files: dict[str, bytes] = {}
    names: dict[str, str] = {}

    def bundle_image(url: str) -> str:
        if url in names:
            return names[url]
        parsed = urllib.parse.urlsplit(url)
        suffix = Path(parsed.path).suffix.lower()
        if suffix not in {".jpg", ".jpeg", ".png", ".gif", ".webp", ".svg", ".avif"}:
            raise ValueError(f"Unsupported image format: {url}")
        # URL digest avoids collisions between different images with the same name.
        stem = re.sub(r"[^a-zA-Z0-9_-]", "-", Path(parsed.path).stem)[:80]
        name = f"{stem}-{hashlib.sha256(url.encode()).hexdigest()[:10]}{suffix}"
        name, files_data = publishable_image(name, read_image(url, static_dir))
        files[name] = files_data
        names[url] = name
        return name

    cover = bundle_image(post.cover_image)
    cover_data = files[cover]
    is_jpeg = cover_data.startswith(b"\xff\xd8\xff")
    is_png = cover_data.startswith(b"\x89PNG\r\n\x1a\n")
    if not (is_jpeg or is_png) or (is_png and b"acTL" in cover_data):
        raise ValueError("Foojay preview image must be a still JPEG or PNG")
    if len(cover_data) > MAX_HERO_BYTES:
        raise ValueError("Compress the Foojay preview below 800 KB (recommended: below 300 KB)")
    body = figure_grids_to_galleries(render_body(post, posts, today))
    # The layout shows image: as the hero; the same picture opening the body
    # would show it twice.
    opener = body.lstrip("\n").split("\n", 1)
    first = _LONE_IMAGE_RE.match(opener[0])
    # Whole URLs: another picture can share the cover's file name.
    if first and absolutize_url(first.group(2)) == absolutize_url(post.cover_image):
        body = opener[1] if len(opener) > 1 else ""
    # Leave code examples alone; URLs there are source code, not image assets.
    fence: str | None = None
    lines = []
    in_gallery = False
    for line in body.splitlines():
        marker = re.match(r"^\s*(`{3,}|~{3,})", line)
        if marker:
            value = marker.group(1)
            if fence is None:
                fence = value
            elif value[0] == fence[0] and len(value) >= len(fence):
                fence = None
            lines.append(line)
            continue
        if fence is None:
            line = IMAGE_RE.sub(lambda m: m[1] + bundle_image(m[2]) + m[3], line)
            line = HTML_IMAGE_RE.sub(lambda m: m[1] + bundle_image(m[2]) + m[3], line)
            if line.startswith("{{< gallery"):
                in_gallery = True
            elif line.startswith("{{< /gallery"):
                in_gallery = False
            # Only inside a gallery: a table row can start with a URL too.
            gallery_line = in_gallery and re.match(r"^(https?://\S+)( \|.*)$", line)
            if gallery_line:
                line = bundle_image(gallery_line.group(1)) + gallery_line.group(2)
            if re.match(r"^#\s", line):
                raise ValueError("Foojay body headings must start at H2")
        lines.append(line)
    lines = galleries(lines)
    # One blank line after the frontmatter, which the join below supplies.
    while lines and not lines[0].strip():
        lines.pop(0)
    check_anchor_links(lines)
    fields = {
        "title": post.title, "date": (post.date + dt.timedelta(days=MIN_AGE_DAYS)).isoformat(), "description": description,
        "authors": [AUTHOR], "image": cover, "categories": CATEGORIES,
    }
    related = related_posts(post, posts, state)
    if published is not None:
        related = [slug for slug in related if slug in published]
    if related:
        fields["related_posts"] = related
    fields["canonical"] = post.canonical_url
    # JSON scalars/arrays are valid YAML and correctly escape quotes/newlines.
    frontmatter = "\n".join(f"{key}: {json.dumps(value, ensure_ascii=False)}"
                            for key, value in fields.items())
    files["index.md"] = ("---\n" + frontmatter + "\n---\n\n" +
                         "\n".join(lines) + "\n").encode("utf-8")
    if sum(map(len, files.values())) > MAX_BUNDLE_BYTES:
        raise ValueError("Foojay article bundle exceeds the 15 MB budget")
    return {f"draft/{post.slug}/{name}": data for name, data in files.items()}


class GitHub:
    """Use the authenticated gh CLI; credentials never enter command arguments."""

    def api(self, endpoint: str, payload: dict | None = None,
            *, optional: bool = False, method: str = "POST") -> Any:
        command = ["gh", "api", "--hostname", "github.com", endpoint]
        if payload is not None:
            command += ["--method", method, "--input", "-"]
        env = os.environ.copy()
        if env.get("FOOJAY_GITHUB_TOKEN"):
            env["GH_TOKEN"] = env["FOOJAY_GITHUB_TOKEN"]
        result = subprocess.run(command, input=json.dumps(payload) if payload is not None else None,
                                text=True, capture_output=True, env=env, timeout=120)
        if result.returncode:
            if optional and "HTTP 404" in result.stderr:
                return None
            raise RuntimeError(f"GitHub request failed ({endpoint}): {result.stderr.strip()}")
        return json.loads(result.stdout)


def pr_result(pr: dict) -> dict:
    if pr.get("state") == "closed" and not pr.get("merged_at"):
        raise RuntimeError(f"Foojay PR was closed without merging; review it before retrying: {pr['html_url']}")
    if not pr.get("html_url") or not pr.get("number"):
        raise RuntimeError("GitHub response missing pull-request URL/number")
    return {
        "id": pr["number"], "url": pr["html_url"], "pull_request_url": pr["html_url"],
        "status": "merged" if pr.get("merged_at") else "submitted",
        "published": False,  # merging a draft bundle is not public publication
        "syndicated_at": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
    }


def sync_fork(github: Any, head_repo: str, branch: str) -> bool:
    """Fast-forward the fork's default branch to upstream before branching.

    A submission branch is built on upstream's head, so a fork that lags an
    upstream ``.github/workflows`` change cannot take the branch without
    workflow permission (see ``fork_missing_upstream_workflow_commit``).
    Syncing first keeps the fork current; it is a no-op when already in sync.
    The fork exists only to carry submission branches, so its default branch
    is never anyone's work: when it has diverged (merge-upstream answers 409,
    which happened every week once old submission commits landed on it) it is
    force-reset to upstream's head. A reset that still fails is reported and
    the submission proceeds -- it only fails if the branch then really needs
    the missing commits.
    """
    if head_repo == UPSTREAM:
        return True
    try:
        result = github.api(f"repos/{head_repo}/merge-upstream", {"branch": branch})
    except Exception as err:  # noqa: BLE001
        try:
            upstream_sha = github.api(f"repos/{UPSTREAM}/commits/{branch}")["sha"]
            github.api(f"repos/{head_repo}/git/refs/heads/{branch}",
                       {"sha": upstream_sha, "force": True}, method="PATCH")
        except Exception as reset_err:  # noqa: BLE001
            print(f"[foojay] WARNING: could not sync {head_repo}:{branch} with {UPSTREAM}: {err}; "
                  f"force reset failed too: {reset_err}", file=sys.stderr)
            return False
        print(f"[foojay] {head_repo}:{branch} had diverged; force-reset to {UPSTREAM} {upstream_sha[:10]}")
        return True
    message = (result or {}).get("message") if isinstance(result, dict) else None
    if message:
        print(f"[foojay] {head_repo}: {message}")
    return True


def fork_missing_upstream_workflow_commit(github: Any, head_repo: str, head: dict,
                                          base_sha: str) -> str | None:
    """Return the newest upstream workflow commit the fork lacks, if any.

    A branch on the fork points at a commit built on upstream's head; when the
    fork has not synced past an upstream change to ``.github/workflows``,
    creating that ref adds workflow files to the fork, which GitHub refuses
    for a token without workflow permission -- reporting it as a plain 404.
    That failed every daily run from 2026-09-25 after Foojay edited its
    workflows on 09-22..24 while the fork sat at 09-18.
    """
    if head_repo == UPSTREAM:
        return None
    try:
        latest = github.api(f"repos/{UPSTREAM}/commits?path=.github/workflows&sha={base_sha}&per_page=1")
        if not latest:
            return None
        fork_branch = head.get("default_branch") or "main"
        fork_head = github.api(f"repos/{head_repo}/commits/{fork_branch}")["sha"]
        comparison = github.api(f"repos/{UPSTREAM}/compare/{latest[0]['sha']}...{fork_head}")
    except Exception:  # noqa: BLE001 -- diagnosis only; the caller re-raises the original error
        return None
    return None if comparison.get("status") in ("ahead", "identical") else latest[0]["sha"]


def existing_pr(post: Post, head_repo: str, github: Any) -> dict | None:
    """Recover a successful submission even if CN1's state commit was lost.

    Asked before the bundle is rendered, so a guide map or image host that
    is down cannot stop a retry from recording a PR that already exists."""
    validate_slug(post.slug)
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", head_repo):
        raise ValueError("FOOJAY_HEAD_REPO must be owner/repository")
    branch = f"cn1-syndication/{post.slug}"
    query = urllib.parse.urlencode({"state": "all", "head": f"{head_repo.split('/')[0]}:{branch}", "per_page": 100})
    for pr in github.api(f"repos/{UPSTREAM}/pulls?{query}"):
        if (pr.get("head", {}).get("repo") or {}).get("full_name", "").lower() == head_repo.lower():
            return pr_result(pr)
    return None


def submit_bundle(post: Post, files: dict[str, bytes], head_repo: str,
                  github: GitHub) -> dict:
    validate_slug(post.slug)
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", head_repo):
        raise ValueError("FOOJAY_HEAD_REPO must be owner/repository")
    branch = f"cn1-syndication/{post.slug}"
    pr = existing_pr(post, head_repo, github)
    if pr:
        return pr

    upstream = github.api(f"repos/{UPSTREAM}")
    head = github.api(f"repos/{head_repo}")
    if not head.get("permissions", {}).get("push"):
        raise RuntimeError(f"Token needs Contents write access to {head_repo}; see foojay-syndication.md")
    if head_repo != UPSTREAM and (head.get("source") or {}).get("full_name") != UPSTREAM:
        raise RuntimeError(f"{head_repo} must be a fork of {UPSTREAM}")
    base = upstream["default_branch"]
    commit = github.api(f"repos/{UPSTREAM}/commits/{base}")
    base_sha = commit["sha"]
    base_tree = commit["commit"]["tree"]["sha"]
    github.api(f"repos/{UPSTREAM}/contents/content/authors/{AUTHOR}/_index.md?ref={base_sha}")
    tree = github.api(f"repos/{UPSTREAM}/git/trees/{base_tree}?recursive=1")
    if tree.get("truncated"):
        raise RuntimeError("Foojay tree was truncated; cannot safely check for duplicate article slugs")
    for item in tree["tree"]:
        path = item["path"]
        if (path.startswith("content/posts/") or path.startswith("draft/")) and re.search(
                rf"/{re.escape(post.slug)}/index\.(md|adoc)$", path):
            raise RuntimeError(f"Foojay already contains {path}; reconcile state before submitting")

    # A deterministic branch also recovers a crash after commit but before PR.
    ref = github.api(f"repos/{head_repo}/git/ref/heads/{branch}", optional=True)
    if ref:
        # Never overwrite a branch or silently submit a partial/different bundle.
        branch_commit = github.api(f"repos/{head_repo}/git/commits/{ref['object']['sha']}")
        branch_tree = github.api(f"repos/{head_repo}/git/trees/{branch_commit['tree']['sha']}?recursive=1")
        expected = {path: hashlib.sha1(b"blob " + str(len(data)).encode() + b"\0" + data).hexdigest()
                    for path, data in files.items()}
        actual = {item["path"]: item["sha"] for item in branch_tree["tree"]
                  if item["path"].startswith(f"draft/{post.slug}/") and item["type"] == "blob"}
        if branch_tree.get("truncated") or actual != expected:
            raise RuntimeError(f"Existing {branch} differs from the prepared bundle; review it before retrying")
        comparison = github.api(f"repos/{head_repo}/compare/{base_sha}...{branch}")
        changed = comparison.get("files", [])
        if (len(changed) >= 300 or {item['filename'] for item in changed} != set(files)
                or any(item['status'] != 'added' for item in changed)):
            raise RuntimeError(f"Existing {branch} changes files outside the article bundle; review it before retrying")
    else:
        # Every check has passed; sync only now so a refused submission writes nothing.
        sync_fork(github, head_repo, head.get("default_branch") or base)
        entries = []
        for path, data in sorted(files.items()):
            blob = github.api(f"repos/{head_repo}/git/blobs", {
                "content": base64.b64encode(data).decode("ascii"), "encoding": "base64",
            })
            entries.append({"path": path, "mode": "100644", "type": "blob", "sha": blob["sha"]})
        new_tree = github.api(f"repos/{head_repo}/git/trees", {"base_tree": base_tree, "tree": entries})
        new_commit = github.api(f"repos/{head_repo}/git/commits", {
            "message": f"Submit article: {post.title}", "tree": new_tree["sha"], "parents": [base_sha],
        })
        try:
            github.api(f"repos/{head_repo}/git/refs", {"ref": f"refs/heads/{branch}", "sha": new_commit["sha"]})
        except RuntimeError as err:
            missing = fork_missing_upstream_workflow_commit(github, head_repo, head, base_sha)
            if missing:
                raise RuntimeError(
                    f"{head_repo} lacks upstream workflow change {missing[:10]}, so the new branch "
                    "would add .github/workflows files to the fork; GitHub refuses that (as HTTP 404) "
                    "unless the token has workflow permission, and the automatic sync failed too. "
                    "Sync the fork "
                    f"(gh repo sync {head_repo} --source {UPSTREAM}) or grant FOOJAY_GITHUB_TOKEN "
                    "Workflows: write; see foojay-syndication.md"
                ) from err
            raise
    pr = github.api(f"repos/{UPSTREAM}/pulls", {
        "title": post.title, "head": f"{head_repo.split('/')[0]}:{branch}", "base": base, "draft": False,
        "body": (f"Submit **{post.title}** by Shai Almog for editorial review.\n\n"
                 f"Originally published at {post.canonical_url}\n\n"
                 f"The article and its images are in `draft/{post.slug}/`. "
                 "Frontmatter includes the original canonical URL and the existing "
                 "`shai-almog` author profile. The date is a suggested day; "
                 "please set it when moving the bundle into the publication folder."),
    })
    return pr_result(pr)


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--submit", action="store_true", help="Create a Foojay editorial PR and record it.")
    mode.add_argument("--dry-run", action="store_true", help="Print the candidate without network calls (default).")
    parser.add_argument("--output-dir", type=Path, help="Prepare a reviewable bundle here; may fetch remote body images.")
    parser.add_argument("--today", type=dt.date.fromisoformat, default=dt.date.today())
    parser.add_argument("--blog-dir", type=Path, default=BLOG_DIR)
    parser.add_argument("--static-dir", type=Path, default=STATIC_DIR)
    parser.add_argument("--state-file", type=Path, default=STATE_FILE)
    parser.add_argument("--head-repo", default=os.environ.get("FOOJAY_HEAD_REPO") or UPSTREAM)
    args = parser.parse_args(argv)
    if args.dry_run and args.output_dir:
        parser.error("Use --output-dir by itself to prepare a bundle; --dry-run is offline selection only")
    try:
        posts = discover_posts(args.blog_dir)
        state = State.load(args.state_file)
        post = select_candidate(posts, state, ["foojay"], args.today,
                                ELIGIBILITY_FLOOR, MIN_AGE_DAYS,
                                platform_filters={"foojay": accepts})
        if post is None:
            print("[foojay] No eligible Friday digest awaiting submission.")
            return 0
        print(f"[foojay] Selected {post.slug}; canonical {post.canonical_url}")
        if not args.submit and not args.output_dir:
            print(f"[foojay] Dry run: would prepare draft/{post.slug}/ and open an editorial PR.")
            return 0
        if args.submit and os.environ.get("GITHUB_ACTIONS") == "true" and not os.environ.get("FOOJAY_GITHUB_TOKEN"):
            raise RuntimeError("Set FOOJAY_GITHUB_TOKEN: the workflow GITHUB_TOKEN cannot write to Foojay or a fork")
        published = None
        if args.submit:
            github = GitHub()
            found = existing_pr(post, args.head_repo, github)
            if found:
                state.record(post.slug, "foojay", found)
                state.save(args.state_file)
                print(f"[foojay] {found['status']}: {found['url']} (recovered existing PR)")
                return 0
            published = foojay_catalog(github, post, args.head_repo)
        files = build_bundle(post, posts, args.today, args.static_dir, state, published)
        if args.submit and not canonical_is_live(post):
            raise RuntimeError(f"Canonical page is not live: {post.canonical_url}")
        if args.output_dir:
            for relative, data in files.items():
                target = args.output_dir / relative
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
            print(f"[foojay] Prepared {len(files)} files under {args.output_dir / 'draft' / post.slug}")
        if args.submit:
            result = submit_bundle(post, files, args.head_repo, github)
            state.record(post.slug, "foojay", result)
            state.save(args.state_file)
            print(f"[foojay] {result['status']}: {result['url']} (editorial submission, not verified public)")
        return 0
    except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
        print(f"[foojay] FAILED: {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
