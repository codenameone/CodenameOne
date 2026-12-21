#!/usr/bin/env python3
"""Syndicate Codename One Hugo blog posts to sites that have no usable API.

Counterpart to ``syndicate_blog_posts.py``: instead of POSTing to a REST/
GraphQL endpoint, this script drives a real (headless) browser via Playwright
and submits the post through the site's normal authoring UI as a draft for
editorial review. Shares ``Post`` discovery, body rendering, and the
``syndication-state.json`` state file with the API-based script.

Adapters (one class per target site) live at the bottom of this file. Each
adapter exposes a ``login()`` and a ``submit_draft()`` step. Selectors are
kept as constants at the top of each adapter so they are easy to update when
the site changes its UI — which it will, so plan on it.

Usage:

    # First-time setup, watch the browser, take screenshots of the editor:
    python3 scripts/website/syndicate_browser_posts.py \
        --platforms hashnode --validate-only --headed

    # Real syndication (headless, daily-cron style):
    python3 scripts/website/syndicate_browser_posts.py --platforms hashnode

Required env vars per platform (script auto-skips a platform when its creds
are missing, just like the API script):

    hashnode   : a signed-in session, resolved in priority order —
                   1. HASHNODE_STORAGE_STATE env var (base64 Playwright
                      storageState; this is how CI would receive it),
                   2. a persistent file written by
                      ``scripts/website/export_storage_state.py --site hashnode``
                      (under ~/.codenameone/syndication/), reused across shells,
                   3. the live Firefox profile — just stay logged in to
                      Hashnode in Firefox; nothing to export.
                 Locally you normally need none of the above beyond being
                 logged in to Hashnode in Firefox.

DZone and Medium are NOT driven from this Playwright script — both sit
behind aggressive Cloudflare bot detection that cannot be bypassed
reliably from headless automation. They are queued by
``queue_browser_syndication.py`` to ``syndication-queue.json`` and
handled manually from an already-signed-in browser session.

Hashnode used to be driven from the API syndicator (gql.hashnode.com
GraphQL) but Hashnode shut down free public GraphQL access on 2026-05-13
and moved it behind a paid / allow-listed offering, so we drive its
web editor here from a signed-in storage state instead. The Hashnode
adapter is intended to be run locally, not from CI — CI does not hold
the storage-state secret, so the adapter skips itself there. Locally,
the session is resolved automatically (see the per-platform env-var note
above): being logged in to Hashnode in Firefox is enough, so the
platform no longer silently drops out when a shell forgets to export a
secret.

Foojay moved to GitHub article bundles in September 2026; its submission
flow now lives in ``syndicate_foojay_posts.py``.

HackerNoon was previously supported here but removed: HackerNoon
charges business sites for canonical URL support, which makes it
unsuitable for syndication where the canonical link back to the
original is the whole point.
"""

from __future__ import annotations

import argparse
import base64
import datetime as dt
import json
import os
import re
import sys
import tempfile
import time
import urllib.request
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Callable

# Reuse the API-based script's discovery, body rendering, and state machinery.
sys.path.insert(0, str(Path(__file__).resolve().parent))
from syndicate_blog_posts import (  # noqa: E402  (intentional path injection)
    BLOG_DIR,
    ELIGIBILITY_FLOOR,
    MIN_AGE_DAYS,
    Post,
    STATE_FILE,
    State,
    canonical_is_live,
    discover_posts,
    render_syndicated_body,
    select_candidate,
)
from export_storage_state import default_storage_path  # noqa: E402  (sibling on sys.path)


SCREENSHOT_DIR = Path(__file__).resolve().parents[2] / "docs" / "website" / "reports" / "syndication-screenshots"
# DZone and Medium are not driven from this Playwright script — both are
# gated by Cloudflare bot detection that headless browsers cannot pass
# reliably. Their syndication is queued to syndication-queue.json via
# scripts/website/queue_browser_syndication.py and handled manually from
# an already-signed-in browser session.
#
# Hashnode IS driven from here (HashnodeAdapter below) using a signed-in
# session resolved at runtime (env var → persistent file → live Firefox
# profile; see _resolve_hashnode_storage_state). CI holds none of those so
# the platform is skipped automatically in cron runs; the maintainer runs
# the script locally, where a logged-in Firefox session is enough.
DEFAULT_PLATFORMS = "hashnode"

_UA_STR = (
    "Mozilla/5.0 (Macintosh; Intel Mac OS X 13_0) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
)


@dataclass
class AdapterContext:
    post: Post
    body_markdown: str
    headed: bool
    validate_only: bool
    # A draft an earlier failed run left on Hashnode. The retry reopens it
    # instead of clicking "Write", so a failure can never multiply drafts.
    resume_draft_url: str | None = None


# --------------------------------------------------------------------------- #
# Adapters                                                                     #
# --------------------------------------------------------------------------- #


class AdapterError(RuntimeError):
    """Raised when an adapter cannot complete its flow.

    ``draft_url`` names a draft the failed flow left behind, so the next run
    can reopen it rather than start another one.
    """

    def __init__(self, message: str, draft_url: str | None = None) -> None:
        super().__init__(message)
        self.draft_url = draft_url


def _pending_draft_url(state: State, slug: str, platform: str) -> str | None:
    """Return the unpublished draft a previous failed run recorded, if any."""
    post = state.raw.get("posts", {}).get(slug, {})
    entry = post.get(platform) if isinstance(post, dict) else None
    if isinstance(entry, dict) and entry.get("published") is False:
        url = entry.get("draft_url")
        if isinstance(url, str) and re.match(r"^https://hashnode\.com/draft/[0-9a-f]+$", url):
            return url
    return None


def _retryable_failed_draft(state: State, slug: str, platform: str) -> bool:
    """Return True only for an explicitly recorded unpublished draft.

    Older versions recorded a Hashnode draft URL as if it completed the
    platform.  An explicit ``--post-slug`` recovery may retry that draft, but
    normal rotation keeps its existing cadence and does not unexpectedly dump
    every historical draft in one run.
    """
    post = state.raw.get("posts", {}).get(slug, {})
    if not isinstance(post, dict):
        return False
    entry = post.get(platform, {})
    return bool(
        isinstance(entry, dict)
        and entry.get("published") is False
        and entry.get("draft_url")
    )


def _completed_hashnode_result(
    *,
    published_url: str | None,
    draft_url: str,
    cover_set: bool,
    subheading_set: bool,
    tags_set: bool,
    canonical_set: bool,
) -> dict[str, Any]:
    """Build persisted Hashnode state only after a public publish succeeds."""
    if published_url is None or re.search(
        r"^https?://(?:www\.)?hashnode\.com/(?:draft|edit)/", published_url
    ):
        raise AdapterError(
            "Hashnode retained the article as an unpublished draft; "
            f"retry required: {draft_url}",
            draft_url=draft_url,
        )
    return {
        "url": published_url,
        "published": True,
        "draft_url": draft_url,
        "cover_set": cover_set,
        "subheading_set": subheading_set,
        "tags_set": tags_set,
        "canonical_set": canonical_set,
        "syndicated_at": dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds"),
    }


def _find_first(page, selectors: list[str], *, timeout: int = 15000):
    """Try each selector in turn; return the first that becomes visible.

    Adapters list multiple plausible selectors per field so a small UI tweak
    on the target site does not break the run. The first match wins.
    """
    last_error: Exception | None = None
    for selector in selectors:
        try:
            handle = page.wait_for_selector(selector, timeout=timeout, state="visible")
            if handle:
                return handle
        except Exception as err:  # noqa: BLE001 — Playwright TimeoutError, etc.
            last_error = err
            continue
    raise AdapterError(f"none of the selectors matched: {selectors}: {last_error}")


def _trim_for_meta_description(text: str, limit: int = 140) -> str:
    """Trim a description to Yoast's preferred meta-description length, on a word boundary."""
    text = (text or "").strip()
    if len(text) <= limit:
        return text
    truncated = text[:limit].rsplit(" ", 1)[0].rstrip(",.;:")
    return truncated + "…"


def _load_base64_storage_state(env_var: str) -> Path:
    """Decode a base64-encoded storage_state JSON from an env var to a temp file."""
    encoded = os.environ[env_var]
    decoded = base64.b64decode(encoded)
    path = Path(tempfile.gettempdir()) / f"{env_var.lower()}.json"
    path.write_bytes(decoded)
    return path


# Persistent on-disk Hashnode session, written by export_storage_state.py.
# Shared via that module so the producer and this consumer agree on the path.
HASHNODE_STORAGE_FILE = default_storage_path("hashnode")

# Cache so the (possibly disk-touching) resolution runs once per process:
# is_configured() and storage_state_path() are both called per run.
_HASHNODE_STATE_RESOLVED = False
_HASHNODE_STATE_PATH: Path | None = None


def _hashnode_storage_from_firefox() -> Path | None:
    """Build a Playwright storage state live from the local Firefox profile's
    Hashnode cookies. As long as you stay logged in to Hashnode in Firefox,
    no env var and no manual export are needed. Returns a temp-file path, or
    None when Firefox/the profile/a valid session is unavailable (e.g. in CI).
    """
    try:
        from export_storage_state import (  # noqa: E402  (sibling module on sys.path)
            SITE_PROFILES,
            _firefox_storage_state,
            _locate_firefox_profile,
        )
    except Exception:  # noqa: BLE001
        return None
    profile = SITE_PROFILES.get("hashnode")
    if not profile:
        return None
    try:
        cookies_db = _locate_firefox_profile("auto")
        state = _firefox_storage_state(cookies_db, profile["cookie_host_glob"])
    except Exception:  # noqa: BLE001 — no profile, locked DB, read error, etc.
        return None
    if not profile["is_logged_in"](state.get("cookies", [])):
        return None
    path = Path(tempfile.gettempdir()) / "hashnode-storage-state.json"
    path.write_text(json.dumps(state), encoding="utf-8")
    return path


def _storage_file_logged_in(path: Path) -> bool:
    """Whether a saved storage-state file still carries a live Hashnode session."""
    try:
        from export_storage_state import SITE_PROFILES  # noqa: E402
        state = json.loads(path.read_text(encoding="utf-8"))
    except Exception:  # noqa: BLE001 — unreadable/corrupt file is not a session
        return False
    return bool(SITE_PROFILES["hashnode"]["is_logged_in"](state.get("cookies", [])))


def _resolve_hashnode_storage_state() -> Path | None:
    """Resolve a usable Hashnode storage-state file, in priority order:

      1. HASHNODE_STORAGE_STATE env var (base64) — used by CI / explicit override.
      2. A persistent JSON file at HASHNODE_STORAGE_FILE — captured once by
         export_storage_state.py and reused across shell sessions, as long
         as its session cookie has not expired.
      3. The live Firefox profile — just stay logged in to Hashnode in Firefox.

    Returns the path to a storage-state JSON, or None when none is available.
    The result is memoized for the lifetime of the process.
    """
    global _HASHNODE_STATE_RESOLVED, _HASHNODE_STATE_PATH
    if _HASHNODE_STATE_RESOLVED:
        return _HASHNODE_STATE_PATH
    if os.environ.get("HASHNODE_STORAGE_STATE"):
        _HASHNODE_STATE_PATH = _load_base64_storage_state("HASHNODE_STORAGE_STATE")
    elif HASHNODE_STORAGE_FILE.is_file() and _storage_file_logged_in(HASHNODE_STORAGE_FILE):
        _HASHNODE_STATE_PATH = HASHNODE_STORAGE_FILE
    else:
        # A saved file whose session expired must not shadow Firefox: it
        # used to win unconditionally, and every run then drove a
        # signed-out page into a 30s "Write" button timeout.
        _HASHNODE_STATE_PATH = _hashnode_storage_from_firefox()
        if HASHNODE_STORAGE_FILE.is_file() and _HASHNODE_STATE_PATH is not None:
            print(f"  [hashnode] {HASHNODE_STORAGE_FILE} holds no live session; "
                  "using the Firefox profile's session instead.", file=sys.stderr)
        elif HASHNODE_STORAGE_FILE.is_file():
            print(f"  [hashnode] {HASHNODE_STORAGE_FILE} holds no live session and Firefox "
                  "has none either; sign in to Hashnode in Firefox, then run "
                  "export_storage_state.py --site hashnode --from-firefox-profile.",
                  file=sys.stderr)
    _HASHNODE_STATE_RESOLVED = True
    return _HASHNODE_STATE_PATH


def _download_to_temp(url: str) -> Path:
    """Download ``url`` into a temp file, preserving the URL's basename
    so the upload target sees a friendly filename."""
    basename = url.rsplit("/", 1)[-1].split("?", 1)[0] or "cover"
    suffix = "." + basename.rsplit(".", 1)[-1] if "." in basename else ""
    request = urllib.request.Request(url, headers={"User-Agent": _UA_STR})
    with urllib.request.urlopen(request, timeout=60) as response:
        data = response.read()
    fd, path = tempfile.mkstemp(prefix="cn1-syndic-", suffix=suffix)
    try:
        os.write(fd, data)
    finally:
        os.close(fd)
    return Path(path)


def _save_screenshot(page, slug: str, label: str) -> Path:
    SCREENSHOT_DIR.mkdir(parents=True, exist_ok=True)
    stamp = dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    path = SCREENSHOT_DIR / f"{slug}-{label}-{stamp}.png"
    try:
        page.screenshot(path=str(path), full_page=True)
    except Exception:  # noqa: BLE001 — never let a screenshot failure mask the real error
        return path
    return path


class HashnodeAdapter:
    """Hashnode — Playwright + storage-state auth.

    Hashnode shut down free public GraphQL API access on 2026-05-13 and
    moved it behind a paid / allow-listed offering, so we drive the web
    editor directly from a signed-in browser session. Auth is via
    ``HASHNODE_STORAGE_STATE`` (base64-encoded Playwright storageState
    JSON); produce one with::

        python3 scripts/website/export_storage_state.py --site hashnode \\
            --from-firefox-profile

    Flow (verified against the 2026-05 Hashnode UI):

      1. Land on the dashboard and click the "Write" button — Hashnode
         opens its current empty draft slot and redirects to
         /draft/<id>. (Once a draft is published the slot is freed and
         the next click creates a fresh draft, so weekly runs no
         longer overwrite each other.)
      2. Fill the title textarea (placeholder "Article title...", matched case-insensitively) and
         paste the markdown body into the contenteditable editor. The
         leading header-image markdown line is stripped from the body
         because it lives separately as the "Cover" image (see step 3).
      3. Click the "Cover" header button to open the cover popover,
         upload the post's cover image into the file input
         (input[type='file'][accept='image/*']), and wait for the
         upload to finish.
      4. Click the "Subheading" header button to reveal the subheading
         textarea, then fill it with the post's description (trimmed).
      5. Open the publish dialog (the top "Publish" button in the
         header bar — there is a second "Publish" button inside the
         dialog that actually publishes; the dialog one is what we
         click in step 7).
      6. Switch to the Discovery tab, clear any pre-existing tag pills,
         add the five canonical tags (java, mobile-development, ios,
         android, opensource), toggle the "Add a canonical URL" switch
         on if needed, and fill the canonical URL pointing back at
         www.codenameone.com.
      7. Click the in-dialog Publish button. Hashnode publishes the
         post and redirects to the live article URL on the user's
         publication domain (e.g. https://debugagent.com/<slug>);
         that URL is what gets recorded in syndication-state.json.

    Falls back to Close-as-draft if any step in 6–7 fails so the
    editorial work isn't lost — the caller can then publish manually
    from the editor UI.
    """

    name = "hashnode"
    # /create/story 404s on the modern Hashnode UI; the "Write" button on
    # the dashboard is the only entry point that creates a fresh draft
    # bound to the user's primary publication.
    DASHBOARD_URL = "https://hashnode.com/"
    PUBLICATION_URL = os.environ.get(
        "HASHNODE_PUBLICATION_URL", "https://debugagent.com"
    ).rstrip("/")

    # Hashnode re-cased the placeholder to "Article title..." in 2026-10
    # and every run timed out here for two days (issue #6070). Match it
    # case-insensitively (the CSS ``i`` flag) and on any element kind the
    # field could become, rather than pinning one spelling and tag again.
    TITLE_SELECTOR = ", ".join(
        f"{tag}[{attr}^='Article title' i]"
        for tag in ("textarea", "input", "[contenteditable='true']")
        for attr in ("placeholder", "data-placeholder")
    )
    # The first contenteditable that is not the title, in case the title
    # itself turns into one.
    BODY_SELECTOR = (
        "div[contenteditable='true']"
        ":not([placeholder^='Article title' i])"
        ":not([data-placeholder^='Article title' i])"
    )
    # Cover popover trigger has two captions: "Cover" when no cover is
    # set, "Change cover" once one is uploaded. Both buttons share
    # data-slot='popover-trigger'.
    COVER_BUTTON_SELECTORS = [
        "button[data-slot='popover-trigger']:has(span:text-is('Cover'))",
        "button[data-slot='popover-trigger']:has-text('Change cover')",
    ]
    COVER_UPLOAD_IMAGE_BUTTON_SELECTOR = "button:has-text('Upload Image')"
    SUBHEADING_BUTTON_SELECTOR = "button:has(span:text-is('Subheading'))"
    SUBHEADING_TEXTAREA_SELECTOR = "textarea[placeholder='Add a subheading']"
    DIALOG_SELECTOR = "[role='dialog'][data-state='open']"
    DISCOVERY_TAB_SELECTOR = f"{DIALOG_SELECTOR} button[role='tab']:has-text('Discovery')"
    TAGS_INPUT_SELECTOR = f"{DIALOG_SELECTOR} input#editor-tags"
    CANONICAL_TOGGLE_SELECTOR = f"{DIALOG_SELECTOR} button#republish-canonical"
    CANONICAL_INPUT_SELECTOR = (
        f"{DIALOG_SELECTOR} input[placeholder='https://example.com/original-article']"
    )
    CLOSE_DIALOG_SELECTOR = "button:has-text('Close')"
    # The in-dialog Publish button (distinct from the top-bar Publish
    # which just opens the dialog) lives inside the open Radix dialog
    # alongside "Submit for Review" and "Close".
    DIALOG_PUBLISH_SELECTOR = (
        f"{DIALOG_SELECTOR} [data-slot='sheet-footer'] button:text-is('Publish')"
    )

    # The five tags every Codename One syndicated post carries on
    # Hashnode. All five exist as canonical Hashnode tags so a
    # type-the-name + Enter sequence resolves to the right pill.
    TAGS = ["java", "mobile-development", "ios", "android", "opensource"]

    # Max subheading length. Hashnode's textarea does not visibly
    # enforce a limit, but long subheadings clip in card previews and
    # social shares.
    SUBHEADING_MAX = 250

    # Strips the first "header image" paragraph from the rendered body
    # so the cover image isn't duplicated (once as the Cover, once
    # inline at the top of the article).
    _LEADING_COVER_IMAGE_RE = re.compile(
        r"\A\s*!\[[^\]]*\]\([^)\s]+\)\s*\n?",
        re.MULTILINE,
    )

    # Stable copy of the JS used to pick the top-bar "Publish" button (the
    # publish dialog also contains a "Publish" button — clicking that
    # one would actually publish, which we never want).
    _CLICK_TOP_PUBLISH_JS = """
    () => {
        const btns = Array.from(document.querySelectorAll('button'))
            .filter(b => b.innerText && b.innerText.trim() === 'Publish');
        btns.sort((a,b) => a.getBoundingClientRect().top - b.getBoundingClientRect().top);
        if (btns[0]) btns[0].click();
    }
    """

    @staticmethod
    def is_configured() -> bool:
        return _resolve_hashnode_storage_state() is not None

    @staticmethod
    def storage_state_path() -> Path:
        path = _resolve_hashnode_storage_state()
        if path is None:
            raise AdapterError(
                "Hashnode storage state unavailable — set HASHNODE_STORAGE_STATE, "
                f"save a session to {HASHNODE_STORAGE_FILE} via "
                "export_storage_state.py, or log in to Hashnode in Firefox."
            )
        return path

    def login(self, page) -> None:
        # No-op: storage state was loaded into the browser context already.
        return

    def submit_draft(self, page, ctx: AdapterContext) -> dict[str, Any]:
        mod = "Meta" if sys.platform == "darwin" else "Control"

        page.goto(self.DASHBOARD_URL, wait_until="domcontentloaded", timeout=45000)
        page.wait_for_timeout(4000)

        # "Write" opens the user's current draft slot and redirects to
        # /draft/<id>. If the dashboard already auto-redirected us
        # there (Hashnode does this when an in-progress draft is open
        # in another tab), skip the click — wait_for_url would never
        # fire since the URL never changes.
        if ctx.resume_draft_url:
            # Reopen the draft a failed run left behind. Hashnode's Write
            # button happened to reopen it too (2026-12-21), but nothing
            # promises that; going straight to it is what rules out a second
            # copy. The body/title are cleared and refilled below as usual.
            page.goto(ctx.resume_draft_url, wait_until="domcontentloaded", timeout=45000)
            if "/draft/" not in page.url:
                raise AdapterError(
                    f"Recorded Hashnode draft no longer opens: {ctx.resume_draft_url}"
                )
            print(f"  [hashnode] reusing earlier draft {ctx.resume_draft_url}", file=sys.stderr)
        elif "/draft/" not in page.url:
            write = page.locator("button:has-text('Write')").first
            try:
                write.wait_for(state="visible", timeout=30000)
            except Exception:
                # A signed-out session lands on the marketing page, which
                # has no Write button; say so instead of a bare timeout.
                if page.get_by_text("Sign in", exact=True).first.is_visible():
                    raise AdapterError(
                        "Hashnode session is signed out; sign in to Hashnode in Firefox, "
                        "then run export_storage_state.py --site hashnode --from-firefox-profile"
                    ) from None
                raise
            write.click()
            page.wait_for_url("**/draft/*", timeout=30000)
        draft_url = page.url
        # Let the editor hydrate before typing into it — there are two
        # contenteditables to disambiguate (article body vs Hashnode AI
        # textarea) and the title field is also lazy-mounted.
        page.wait_for_timeout(8000)

        # --- Title + body ---
        title_field = page.locator(self.TITLE_SELECTOR).first
        title_field.wait_for(state="visible", timeout=20000)
        title_field.click()
        title_field.fill(ctx.post.title)

        body_editor = page.locator(self.BODY_SELECTOR).first
        body_editor.click()
        # Hashnode reuses the same auto-saved empty draft across
        # consecutive "Write" clicks, so on the second run the body
        # already has whatever we typed last time. Playwright's
        # locator.fill() does not clear a contenteditable, so we
        # manually select-all + delete before pasting.
        page.keyboard.press(f"{mod}+A")
        page.keyboard.press("Delete")
        page.wait_for_timeout(500)
        # Strip the leading cover-image markdown — Hashnode hosts the
        # cover image via the "Cover" button (see _set_cover_image), so
        # leaving it inline at the top of the body would render it
        # twice.
        body_for_paste = self._LEADING_COVER_IMAGE_RE.sub("", ctx.body_markdown, count=1)
        # Hashnode's editor accepts markdown pasted into the body — it
        # tokenizes headings, code fences, links, images, etc. on paste.
        # Clipboard paste is the most robust way to insert a large body
        # without triggering per-keystroke autocomplete or slash-menus.
        page.evaluate("text => navigator.clipboard.writeText(text)", body_for_paste)
        page.keyboard.press(f"{mod}+V")
        # Hashnode autosaves a few seconds after typing stops.
        page.wait_for_timeout(5000)

        # --- Cover image ---
        cover_set = self._set_cover_image(page, ctx)

        # --- Subheading ---
        subheading_set = self._set_subheading(page, ctx)

        if ctx.validate_only:
            shot = _save_screenshot(page, ctx.post.slug, "hashnode-editor")
            return {
                "validated": True,
                "screenshot": str(shot),
                "draft_url": draft_url,
                "cover_set": cover_set,
                "subheading_set": subheading_set,
            }

        # --- Publish-dialog Discovery tab: tags + canonical URL, then publish ---
        canonical_set = False
        tags_set = False
        published_url: str | None = None
        try:
            self._open_publish_dialog_discovery(page)
            expected_public_url = self._public_url_from_discovery(page)
            tags_set = self._set_tags(page, mod)
            canonical_set = self._set_canonical_url(page, ctx.post.canonical_url, mod)
            if tags_set and canonical_set:
                published_url = self._publish_from_dialog(
                    page,
                    draft_url,
                    expected_public_url,
                    ctx.post.canonical_url,
                )
            else:
                print(
                    "  [hashnode] refusing to publish until tags and canonical URL are verified",
                    file=sys.stderr,
                )
        except Exception as err:  # noqa: BLE001 — surface as non-fatal
            print(f"  [hashnode] publish-dialog flow failed (non-fatal): {err}",
                  file=sys.stderr)
        # If publishing failed, leave the post as a draft so the
        # editorial work isn't lost. Hashnode autosaves drafts on Close.
        if published_url is None:
            try:
                page.locator(self.CLOSE_DIALOG_SELECTOR).first.click(timeout=8000)
                page.wait_for_timeout(3000)
            except Exception:  # noqa: BLE001
                pass

        return _completed_hashnode_result(
            published_url=published_url,
            draft_url=draft_url,
            cover_set=cover_set,
            subheading_set=subheading_set,
            tags_set=tags_set,
            canonical_set=canonical_set,
        )

    # ------------------------------------------------------------------ #
    # Step helpers — each returns True on success and False on a
    # recoverable failure so the overall flow can keep going.
    # ------------------------------------------------------------------ #

    def _set_cover_image(self, page, ctx: AdapterContext) -> bool:
        cover_url = ctx.post.cover_image
        if not cover_url:
            return False
        try:
            tmp_path = _download_to_temp(cover_url)
        except Exception as err:  # noqa: BLE001 — cover is best-effort
            print(f"  [hashnode] cover image download failed (non-fatal): {err}",
                  file=sys.stderr)
            return False
        try:
            # Try both empty-state ("Cover") and set-state ("Change
            # cover") selectors so re-runs on a draft with an existing
            # cover still resolve the popover trigger.
            cover_btn = _find_first(page, self.COVER_BUTTON_SELECTORS, timeout=15000)
            cover_btn.click()
            page.wait_for_timeout(2000)
            # Hashnode wraps the <input type='file'> in a custom
            # uploader: Playwright's set_input_files dispatches the
            # change event but the wrapper ignores it. Driving the
            # native file chooser through expect_file_chooser is the
            # only reliable way to upload.
            with page.expect_file_chooser(timeout=10000) as fc_info:
                page.locator(self.COVER_UPLOAD_IMAGE_BUTTON_SELECTOR).first.click()
            fc_info.value.set_files(str(tmp_path))
            # Upload + thumbnail render takes ~3-6 seconds on a small
            # JPEG and the popover closes itself on success.
            page.wait_for_timeout(8000)
            return True
        except Exception as err:  # noqa: BLE001
            print(f"  [hashnode] cover image upload failed (non-fatal): {err}",
                  file=sys.stderr)
            return False
        finally:
            try:
                tmp_path.unlink(missing_ok=True)
            except Exception:  # noqa: BLE001
                pass

    def _set_subheading(self, page, ctx: AdapterContext) -> bool:
        subheading = str(ctx.post.front_matter.get("description") or "").strip()
        if not subheading:
            return False
        if len(subheading) > self.SUBHEADING_MAX:
            subheading = subheading[: self.SUBHEADING_MAX].rsplit(" ", 1)[0].rstrip(",.;:") + "…"
        try:
            # The Subheading button only appears when the subheading
            # textarea is not already shown. If it's missing, the
            # textarea is already there from a prior run on this draft.
            if page.locator(self.SUBHEADING_TEXTAREA_SELECTOR).count() == 0:
                page.locator(self.SUBHEADING_BUTTON_SELECTOR).first.click(timeout=8000)
                page.wait_for_timeout(1500)
            field = page.locator(self.SUBHEADING_TEXTAREA_SELECTOR).first
            field.click()
            # Same fill-vs-React quirk as the canonical URL field.
            field.press("Control+A" if sys.platform != "darwin" else "Meta+A")
            page.keyboard.press("Delete")
            page.keyboard.type(subheading, delay=5)
            return True
        except Exception as err:  # noqa: BLE001
            print(f"  [hashnode] subheading fill failed (non-fatal): {err}",
                  file=sys.stderr)
            return False

    def _open_publish_dialog_discovery(self, page) -> None:
        """Open the publish dialog and switch to the Discovery tab.

        The top-bar Publish click is intermittently swallowed when the
        editor hasn't fully hydrated, so retry until the Discovery tab
        is reachable.
        """
        for _ in range(4):
            page.evaluate(self._CLICK_TOP_PUBLISH_JS)
            page.wait_for_timeout(3000)
            if page.locator(self.DISCOVERY_TAB_SELECTOR).count() > 0:
                break
            page.wait_for_timeout(2000)
        page.locator(self.DISCOVERY_TAB_SELECTOR).first.click(timeout=15000)
        page.wait_for_timeout(2000)

    def _public_url_from_discovery(self, page) -> str:
        """Read Hashnode's saved article slug before publishing."""
        slug_section = page.locator(
            f"{self.DIALOG_SELECTOR} label[for='editor-slug']"
        ).first.locator("xpath=../..").inner_text()
        match = re.search(r"(?:^|\s)/([a-z0-9][a-z0-9-]*)(?:\s|$)", slug_section)
        if not match:
            raise AdapterError(
                f"Could not read Hashnode article slug from {slug_section!r}"
            )
        return f"{self.PUBLICATION_URL}/{match.group(1)}"

    def _set_tags(self, page, mod: str) -> bool:
        try:
            tags_input = page.locator(self.TAGS_INPUT_SELECTOR).first
            tags_input.wait_for(state="visible", timeout=10000)
            # Existing tags render as buttons in a row sibling to the
            # input. Clicking a pill removes it. Synthetic .click() via
            # JS is ignored — Hashnode listens for native pointer
            # events — so we use Playwright's real click and loop on
            # the live count.
            dialog = page.locator(self.DIALOG_SELECTOR).first
            # Since 2026-10 a pill is <span>#tag<button aria-label=
            # "Remove #tag">x</button></span>; before that the pill was
            # itself a "#tag" button. Match the remove button of either.
            selected_pills = dialog.locator("button[aria-label^='Remove #']").or_(
                dialog.locator("button").filter(
                    has_text=re.compile(r"^#[a-z0-9][a-z0-9-]*$")
                )
            )
            for _ in range(20):  # hard cap so we never loop forever
                count = selected_pills.count()
                if count == 0:
                    break
                selected_pills.first.click()
                page.wait_for_timeout(400)
            # Add the canonical tag set. Typing alone + Enter triggers
            # Hashnode's autocomplete and frequently commits a
            # "fuzzy-match" tag (e.g. "java" → "javascript",
            # "opensource" → "opensource-inactive"). Strategy:
            #
            #   1. Type the full tag name.
            #   2. Click the exact-match dropdown suggestion if one is
            #      present (its first line is "#<tag>" followed by a
            #      post-count line).
            #   3. If no exact-match suggestion is available, press Enter
            #      without pressing Escape. Hashnode's 2026-08 editor puts
            #      these fields inside a Radix side sheet where Escape closes
            #      the entire publish dialog.
            #
            # After each iteration verify the target pill landed; if
            # not, retry once more.
            for tag in self.TAGS:
                if self._tag_is_selected(dialog, tag):
                    continue
                for attempt in range(2):
                    # Re-query and fill on every attempt. Selecting a tag
                    # re-renders the tags control and detaches the old input.
                    tags_input = page.locator(self.TAGS_INPUT_SELECTOR).first
                    tags_input.fill(tag, timeout=10000)
                    page.wait_for_timeout(1200)
                    if not self._click_exact_tag_suggestion(page, tag):
                        page.locator(self.TAGS_INPUT_SELECTOR).first.press("Enter")
                    page.wait_for_timeout(1200)
                    if self._tag_is_selected(dialog, tag):
                        break
                    print(f"  [hashnode] tag '{tag}' did not land (attempt {attempt + 1}); retrying",
                          file=sys.stderr)
                else:
                    print(f"  [hashnode] tag '{tag}' could not be added after retry",
                          file=sys.stderr)
                    self._save_dialog_diagnostics(page, f"tag-{tag}")
                    return False
            return all(self._tag_is_selected(dialog, tag) for tag in self.TAGS)
        except Exception as err:  # noqa: BLE001
            print(f"  [hashnode] tag set failed (non-fatal): {err}",
                  file=sys.stderr)
            return False

    def _save_dialog_diagnostics(self, page, label: str) -> None:
        # The failure screenshot is taken after the publish dialog has
        # closed, so it never shows the control that broke. Keep the open
        # dialog's screenshot and markup, which is what a selector fix needs.
        try:
            SCREENSHOT_DIR.mkdir(parents=True, exist_ok=True)
            stamp = dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ")
            base = SCREENSHOT_DIR / f"hashnode-dialog-{label}-{stamp}"
            page.screenshot(path=str(base.with_suffix(".png")), full_page=True)
            html = page.locator(self.DIALOG_SELECTOR).first.evaluate("e => e.outerHTML")
            base.with_suffix(".html").write_text(html, encoding="utf-8")
            print(f"  [hashnode] dialog diagnostics: {base}.png/.html", file=sys.stderr)
        except Exception as err:  # noqa: BLE001 -- diagnostics must not mask the failure
            print(f"  [hashnode] could not save dialog diagnostics: {err}", file=sys.stderr)

    @staticmethod
    def _pill_count(pill_row) -> int:
        return pill_row.locator("button:has-text('#')").count()

    @staticmethod
    def _tag_is_selected(dialog, tag: str) -> bool:
        return bool(dialog.locator("button").evaluate_all(
            "(buttons, wanted) => buttons.some(button => "
            "(button.innerText || '').trim() === wanted"
            " || button.getAttribute('aria-label') === 'Remove ' + wanted)",
            f"#{tag}",
        ))

    @staticmethod
    def _click_exact_tag_suggestion(page, tag: str) -> bool:
        """Click the dropdown suggestion whose first line is exactly ``#<tag>``.

        Matched by content, not utility classes: the 2026-12 editor changed
        the buttons from ``items-start`` to ``items-center``, the old class
        selector found nothing, and every run fell back to Enter, which
        commits the tag only some of the time. A suggestion is a visible
        ``<button>`` whose first ``<span>`` (older markup: first text line)
        reads exactly ``#<tag>``, followed by a post-count span.
        """
        clicked = page.evaluate(
            """
            (tag) => {
                const wanted = '#' + tag;
                const buttons = Array.from(document.querySelectorAll("button"));
                const match = buttons.find(b => {
                    if (b.getAttribute('aria-label')) return false;  // pill remove buttons
                    const r = b.getBoundingClientRect();
                    if (r.width === 0) return false;
                    const span = b.querySelector(':scope > span');
                    const first = span ? span.textContent
                        : (b.innerText || '').split('\\n', 1)[0];
                    return (first || '').trim() === wanted
                        && /posts?\\s*$/i.test((b.innerText || '').trim());
                });
                if (!match) return null;
                const r = match.getBoundingClientRect();
                return {x: r.left + r.width / 2, y: r.top + r.height / 2};
            }
            """,
            tag,
        )
        if not clicked:
            return False
        # Use a real mouse click — Hashnode's React handlers ignore
        # synthetic button.click() in the same way the pills do.
        page.mouse.click(clicked["x"], clicked["y"])
        return True

    def _publish_from_dialog(
        self,
        page,
        draft_url: str,
        expected_public_url: str,
        canonical_url: str,
    ) -> str | None:
        """Click the in-dialog Publish button and wait for the redirect
        to the live article URL. Returns the published URL on success
        or None on failure (the caller falls back to a Close-as-draft
        flow so the editorial work isn't lost).
        """
        try:
            publish_btn = page.locator(self.DIALOG_PUBLISH_SELECTOR).first
            publish_btn.wait_for(state="visible", timeout=8000)
            publish_btn.click()
        except Exception as err:  # noqa: BLE001
            print(f"  [hashnode] in-dialog Publish click failed (non-fatal): {err}",
                  file=sys.stderr)
            return None
        # Hashnode publishes asynchronously: the dialog closes, the
        # backend renders the post, and the page navigates to the
        # public URL (e.g. https://debugagent.com/<slug>). Wait for
        # the URL to leave /draft/ — but cap the wait so a failed
        # publish (e.g. validation error inside the dialog) doesn't
        # block forever.
        try:
            page.wait_for_url(
                lambda url: bool(url) and "/draft/" not in url and url != draft_url,
                timeout=60000,
            )
        except Exception as err:  # noqa: BLE001
            print(f"  [hashnode] publish did not navigate within 60s (non-fatal): {err}",
                  file=sys.stderr)
            return None
        # The first post-publish URL is sometimes an intermediate
        # /publishing/... route while the article finishes building.
        # Let the final URL settle.
        page.wait_for_timeout(3000)
        published_url = page.url
        if "/draft/" in published_url or published_url == draft_url:
            return None
        # Hashnode's 2026-08 editor redirects successful publishes to an
        # authenticated /edit/<post-id> route instead of the public article.
        # Verify the expected publication-domain URL before recording it.
        if re.search(
            r"^https?://(?:www\.)?hashnode\.com/edit/", published_url
        ):
            return (
                expected_public_url
                if self._wait_for_public_article(expected_public_url, canonical_url)
                else None
            )
        return published_url

    @staticmethod
    def _wait_for_public_article(public_url: str, canonical_url: str) -> bool:
        deadline = time.time() + 45
        request = urllib.request.Request(public_url, headers={"User-Agent": _UA_STR})
        while time.time() < deadline:
            try:
                with urllib.request.urlopen(request, timeout=15) as response:
                    body = response.read().decode("utf-8", errors="replace")
                if response.status == 200 and canonical_url in body:
                    return True
            except Exception:  # noqa: BLE001 -- public propagation is retried
                pass
            time.sleep(3)
        return False

    def _set_canonical_url(self, page, canonical_url: str, mod: str) -> bool:
        try:
            # "Add a canonical URL" is now a Radix checkbox button inside
            # the Discovery sheet. Only click when unchecked; clicking a
            # second time would toggle canonical attribution back off.
            if page.locator(self.CANONICAL_INPUT_SELECTOR).count() == 0:
                toggle = page.locator(self.CANONICAL_TOGGLE_SELECTOR).first
                toggle.wait_for(state="visible", timeout=8000)
                if toggle.get_attribute("aria-checked") != "true":
                    toggle.click()
                page.wait_for_timeout(1500)
            canonical_input = page.locator(self.CANONICAL_INPUT_SELECTOR).first
            # Locator.fill() programmatically replaces the value, but
            # Hashnode's React form does not re-render from the
            # resulting input event when a prior value (from an
            # earlier syndication) is already in the field. Select-all
            # + type generates real key events so React picks up the
            # change.
            canonical_input.fill(canonical_url)
            canonical_input.press("Tab")  # blur to flush onBlur handlers
            page.wait_for_timeout(2000)
            return canonical_input.input_value() == canonical_url
        except Exception as err:  # noqa: BLE001
            print(f"  [hashnode] canonical URL set failed (non-fatal): {err}",
                  file=sys.stderr)
            return False


ADAPTERS: dict[str, Callable[[], Any]] = {
    "hashnode": HashnodeAdapter,
}

# How to fix an unconfigured platform, shown in the loud "skipping" banner that
# fires only outside CI (see main()). In CI these skips are expected and stay
# quiet; locally they almost always mean a missing/expired session, which is
# exactly how Hashnode silently fell out of the rotation after #4956.
SETUP_HINTS: dict[str, str] = {
    "hashnode": (
        "log in to Hashnode in Firefox, or capture a session with "
        "`python3 scripts/website/export_storage_state.py --site hashnode --from-firefox-profile`"
    ),
}


def _running_in_ci() -> bool:
    """True when executing inside GitHub Actions (or another CI runner).

    Browser platforms are intentionally skipped in CI because their session
    secrets are not exposed there — that skip is expected and stays quiet.
    A skip during a *local* run, by contrast, almost always means a forgotten
    or expired session, so we surface it loudly instead.
    """
    return bool(os.environ.get("GITHUB_ACTIONS") or os.environ.get("CI"))


# --------------------------------------------------------------------------- #
# Driver                                                                       #
# --------------------------------------------------------------------------- #


def run_adapter(adapter, post: Post, body_markdown: str, headed: bool, validate_only: bool,
                resume_draft_url: str | None = None) -> dict[str, Any]:
    from playwright.sync_api import sync_playwright

    with sync_playwright() as pw:
        launch_kwargs: dict[str, Any] = {"headless": not headed}
        browser = pw.chromium.launch(**launch_kwargs)
        context_kwargs: dict[str, Any] = {
            "viewport": {"width": 1400, "height": 900},
            "user_agent": _UA_STR,
        }
        # Adapters that authenticate via a saved Playwright storageState
        # (Hashnode, and historically Medium/DZone) expose a
        # `storage_state_path()` classmethod that returns a path to the
        # decoded JSON.
        storage_state_method = getattr(adapter, "storage_state_path", None)
        if callable(storage_state_method):
            try:
                context_kwargs["storage_state"] = str(storage_state_method())
            except KeyError as err:
                raise AdapterError(
                    f"{adapter.name} needs a storage-state env var: {err}"
                ) from err
        context = browser.new_context(**context_kwargs)
        # Grant clipboard access so navigator.clipboard.writeText() succeeds.
        try:
            context.grant_permissions(["clipboard-read", "clipboard-write"])
        except Exception:  # noqa: BLE001
            # Firefox and WebKit reject the chromium-only clipboard-* perms.
            # Adapters that need the clipboard fall back to other paths
            # (Quill API, Froala API, execCommand insertHTML), so a refusal
            # here is non-fatal.
            pass

        page = context.new_page()
        ctx = AdapterContext(post=post, body_markdown=body_markdown, headed=headed,
                             validate_only=validate_only, resume_draft_url=resume_draft_url)

        try:
            adapter.login(page)
            result = adapter.submit_draft(page, ctx)
        except Exception as err:  # noqa: BLE001
            shot = _save_screenshot(page, post.slug, f"{adapter.name}-error")
            raise AdapterError(
                f"{adapter.name} flow failed (screenshot: {shot}): {err}",
                draft_url=getattr(err, "draft_url", None),
            ) from err
        finally:
            context.close()
            browser.close()
        return result


def parse_args(argv: list[str]) -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--platforms", default=DEFAULT_PLATFORMS,
                        help=f"Comma-separated platforms (default: {DEFAULT_PLATFORMS}).")
    parser.add_argument("--dry-run", action="store_true",
                        help="No browser launched; just print what would happen.")
    parser.add_argument("--headed", action="store_true",
                        help="Run with a visible browser (for local debugging).")
    parser.add_argument("--validate-only", action="store_true",
                        help="Log in and open the editor, then screenshot and exit without submitting.")
    parser.add_argument("--today", default=None, help="Override today's date (YYYY-MM-DD).")
    parser.add_argument("--floor", default=ELIGIBILITY_FLOOR.isoformat(),
                        help=f"Posts must be dated strictly after this date (default: {ELIGIBILITY_FLOOR.isoformat()}).")
    parser.add_argument("--min-age-days", type=int, default=MIN_AGE_DAYS,
                        help=f"Minimum post age in days (default: {MIN_AGE_DAYS}).")
    parser.add_argument("--blog-dir", default=str(BLOG_DIR))
    parser.add_argument("--state-file", default=str(STATE_FILE))
    parser.add_argument(
        "--post-slug",
        help=(
            "Process one exact eligible post. This may retry an explicitly "
            "recorded unpublished draft without changing normal rotation."
        ),
    )
    return parser.parse_args(argv)


def main(argv: list[str]) -> int:
    args = parse_args(argv)
    today = dt.date.fromisoformat(args.today) if args.today else dt.date.today()
    floor = dt.date.fromisoformat(args.floor)
    requested = [p.strip() for p in args.platforms.split(",") if p.strip()]
    blog_dir = Path(args.blog_dir)
    state_file = Path(args.state_file)

    unknown = [p for p in requested if p not in ADAPTERS]
    if unknown:
        print(f"Unknown platform(s): {unknown}. Known: {sorted(ADAPTERS)}", file=sys.stderr)
        return 1

    adapters: list[Any] = []
    skipped: list[str] = []
    for name in requested:
        adapter = ADAPTERS[name]()
        if args.dry_run or args.validate_only or adapter.is_configured():
            adapters.append(adapter)
        else:
            skipped.append(name)

    if skipped:
        if _running_in_ci():
            # Expected in CI — session secrets are intentionally not exposed
            # there. Keep it to a quiet one-liner per platform.
            for name in skipped:
                print(f"[{name}] credentials not configured; skipping platform (expected in CI).")
        else:
            # Local run: an unconfigured platform almost always means a
            # forgotten/expired session. Make it impossible to miss so a
            # platform can't silently drop out of the rotation again.
            print("!" * 72, file=sys.stderr)
            print(f"WARNING: skipping {len(skipped)} unconfigured platform(s) on a LOCAL run:",
                  file=sys.stderr)
            for name in skipped:
                hint = SETUP_HINTS.get(name, "set its credentials")
                print(f"  - {name}: not configured — {hint}", file=sys.stderr)
            print("These will NOT be syndicated. If that is not intended, configure them and re-run.",
                  file=sys.stderr)
            print("!" * 72, file=sys.stderr)

    if not adapters:
        print("No browser platforms are configured; nothing to do.")
        return 0

    posts = discover_posts(blog_dir)
    state = State.load(state_file)
    platform_names = [a.name for a in adapters]
    platform_filters = {a.name: a.accepts for a in adapters if hasattr(a, "accepts")}
    candidate = None
    if args.post_slug:
        candidate = next((post for post in posts if post.slug == args.post_slug), None)
        if candidate is None:
            print(f"Unknown post slug: {args.post_slug}", file=sys.stderr)
            return 1
        cutoff = today - dt.timedelta(days=args.min_age_days)
        if candidate.date <= floor or candidate.date > cutoff:
            print(
                f"Post {candidate.slug} is not eligible on {today.isoformat()} "
                f"with a {args.min_age_days}-day delay.",
                file=sys.stderr,
            )
            return 1
    else:
        candidate = select_candidate(
            posts,
            state,
            platform_names,
            today,
            floor,
            args.min_age_days,
            platform_filters=platform_filters,
        )
    if candidate is None and not args.validate_only:
        print("No syndication candidate found today.")
        return 0
    if candidate is None and args.validate_only:
        # In validate-only mode, fall back to the newest post so we can still
        # verify selectors even when nothing is technically due.
        candidate = posts[-1]
        print(f"validate-only: using newest post {candidate.slug} for selector verification.")

    print(f"Selected post: {candidate.slug} (date={candidate.date.isoformat()})")
    if not args.validate_only and not canonical_is_live(candidate):
        print(f"Canonical page is not live, refusing to publish: {candidate.canonical_url}",
              file=sys.stderr)
        return 1
    body_markdown = render_syndicated_body(candidate, posts, today)

    any_change = False
    failures: list[str] = []

    for adapter in adapters:
        wanted = platform_filters.get(adapter.name)
        if wanted is not None and not wanted(candidate) and not args.validate_only:
            print(f"  [{adapter.name}] post not accepted by this platform "
                  f"(published {candidate.date.strftime('%A')}); skipping.")
            continue
        if state.is_syndicated(candidate.slug, adapter.name) and not args.validate_only:
            retry_failed_draft = bool(
                args.post_slug
                and _retryable_failed_draft(state, candidate.slug, adapter.name)
            )
            if not retry_failed_draft:
                print(f"  [{adapter.name}] already syndicated; skipping.")
                continue
            print(f"  [{adapter.name}] retrying explicitly recorded unpublished draft.")
        if args.dry_run:
            print(f"  [{adapter.name}] dry run — would publish {len(body_markdown)} chars, "
                  f"canonical {candidate.canonical_url}")
            continue
        try:
            result = run_adapter(
                adapter, candidate, body_markdown, args.headed, args.validate_only,
                resume_draft_url=_pending_draft_url(state, candidate.slug, adapter.name),
            )
        except Exception as err:  # noqa: BLE001
            print(f"  [{adapter.name}] FAILED: {err}", file=sys.stderr)
            failures.append(adapter.name)
            draft_url = getattr(err, "draft_url", None)
            if draft_url and not args.validate_only:
                # No "url" key, so is_syndicated stays False and the normal
                # rotation retries this post -- in the same draft.
                state.record(candidate.slug, adapter.name,
                             {"published": False, "draft_url": draft_url})
                any_change = True
            continue

        if args.validate_only:
            print(f"  [{adapter.name}] validated. {json.dumps(result)}")
            continue

        if not result.get("url"):
            print(f"  [{adapter.name}] response missing URL: {result}", file=sys.stderr)
            failures.append(adapter.name)
            continue

        state.record(candidate.slug, adapter.name, result)
        any_change = True
        print(f"  [{adapter.name}] published: {result['url']}")

    if any_change:
        state.save(state_file)
        print(f"Updated state file: {state_file}")

    if failures:
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
