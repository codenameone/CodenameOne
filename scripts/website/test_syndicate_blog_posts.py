#!/usr/bin/env python3

import datetime as dt
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

from merge_syndication_json import MergeConflict, merge_value


SCRIPT_DIR = Path(__file__).resolve().parent
MODULE_PATH = SCRIPT_DIR / "syndicate_blog_posts.py"
COMMIT_SCRIPT = SCRIPT_DIR / "commit_syndication_state.sh"

spec = importlib.util.spec_from_file_location("syndicate_blog_posts", MODULE_PATH)
syndicate = importlib.util.module_from_spec(spec)
assert spec.loader is not None
sys.modules[spec.name] = syndicate
spec.loader.exec_module(syndicate)
# Tests never fetch the live guide anchor map.
syndicate._guide_routes_cache = {}


class WeeklyPreviewHeadingTest(unittest.TestCase):
    def test_heading_is_retitled_and_prose_is_not(self):
        body = ("Intro.\n\n## Coming This Week\n\n- **Saturday:** a post\n\n"
                "Nothing called Coming This Week in prose changes.\n")
        got = syndicate.retitle_weekly_preview(body)
        self.assertIn("## Last Week on the Codename One Blog\n", got)
        self.assertNotIn("## Coming This Week", got)
        self.assertIn("Nothing called Coming This Week in prose changes.", got)

    def test_syndicated_body_carries_the_new_heading(self):
        post = syndicate.Post(path=Path("x.md"), slug="weekly", title="Weekly", date=dt.date(2026, 11, 20),
                              front_matter={}, body="Intro.\n\n## Coming This Week\n\n- a post\n")
        self.assertIn("## Last Week on the Codename One Blog", syndicate.render_syndicated_body(post, [], dt.date(2026, 11, 27)))


class RelativeTimeAndGuideLinksTest(unittest.TestCase):
    def _post(self, body):
        return syndicate.Post(path=Path("x.md"), slug="weekly", title="Weekly", date=dt.date(2026, 12, 4),
                              front_matter={}, body=body)

    def test_more_this_week_is_retitled(self):
        got = syndicate.render_syndicated_body(self._post("Intro.\n\n## More This Week\n\nStuff.\n"), [], dt.date(2026, 12, 11))
        self.assertIn("## More From This Release", got)
        self.assertNotIn("More This Week", got)

    def test_relative_time_gets_a_dateline(self):
        got = syndicate.render_syndicated_body(self._post("This week the backend got small.\n"), [], dt.date(2026, 12, 11))
        self.assertTrue(got.startswith("*Originally published on [codenameone.com](https://www.codenameone.com/blog/weekly/) on December 4, 2026.*"))

    def test_relative_time_wrapped_across_lines_gets_a_dateline(self):
        got = syndicate.render_syndicated_body(self._post("This\nweek the backend got small.\n"), [], dt.date(2026, 12, 11))
        self.assertTrue(got.startswith("*Originally published on"))

    def test_no_dateline_without_relative_time(self):
        got = syndicate.render_syndicated_body(self._post("A timeless post.\n"), [], dt.date(2026, 12, 11))
        self.assertNotIn("Originally published", got)

    def test_guide_anchor_resolves_to_chapter(self):
        routes = {"deploy-shared-server": "/developer-guide/deployment/#deploy-shared-server"}
        got = syndicate.render_syndicated_body(self._post("See [it](/developer-guide/#deploy-shared-server) and [x](/developer-guide/#unknown).\n"),
                                               [], dt.date(2026, 12, 11), guide_routes=routes)
        self.assertIn("(https://www.codenameone.com/developer-guide/deployment/#deploy-shared-server)", got)
        self.assertIn("(https://www.codenameone.com/developer-guide/#unknown)", got)


class DraftDiscoveryTest(unittest.TestCase):
    def test_draft_sharing_a_date_never_displaces_the_published_post(self):
        with tempfile.TemporaryDirectory() as directory:
            blog = Path(directory)
            (blog / "a-draft.md").write_text(
                "---\ntitle: Draft\ndate: '2026-10-30'\ndraft: true\n---\nbody\n", encoding="utf-8")
            (blog / "b-live.md").write_text(
                "---\ntitle: Live\ndate: '2026-10-30'\n---\nbody\n", encoding="utf-8")
            posts = syndicate.discover_posts(blog)
            self.assertEqual(["b-live"], [p.slug for p in posts])


class MermaidPngTest(unittest.TestCase):
    def test_every_mermaid_diagram_a_post_shows_has_a_png_for_syndication(self):
        missing = set()
        for path in syndicate.BLOG_DIR.glob("*.md"):
            for diagram in syndicate.mermaid_diagrams(path.read_text(encoding="utf-8")):
                ref = syndicate.mermaid_png_ref(diagram)
                if not syndicate.svg_local_path(ref).exists():
                    missing.add(f"{path.name}: {ref}")
        self.assertEqual(set(), missing,
                         "run scripts/website/rasterize_blog_svgs.py: no platform renders Mermaid")

    def test_diagram_syndicates_as_our_own_png(self):
        posts = syndicate.discover_posts(syndicate.BLOG_DIR)
        post = next(p for p in posts if p.slug == "review-ai-generated-code-visually")
        body = syndicate.render_syndicated_body(post, posts, dt.date(2026, 12, 15))
        self.assertIn(f"![Diagram]({syndicate.SITE_BASE_URL}/blog/mermaid/", body)
        self.assertNotIn("mermaid.ink", body)
        self.assertNotIn("sequenceDiagram", body)

    def test_a_diagram_without_a_png_refuses_the_post(self):
        with self.assertRaises(ValueError):
            syndicate.render_mermaid_as_images("{{< mermaid >}}\ngraph LR\n NoPngYet --> X\n{{< /mermaid >}}")

    def test_the_name_ignores_surrounding_whitespace(self):
        self.assertEqual(syndicate.mermaid_png_ref("graph LR\n A-->B"),
                         syndicate.mermaid_png_ref("\n  graph LR\n A-->B\n"))


class SvgFallbackTest(unittest.TestCase):
    def test_every_svg_a_post_shows_has_a_png_for_syndication(self):
        import re
        missing = set()
        for path in syndicate.BLOG_DIR.glob("*.md"):
            for ref in re.findall(r'(?:src="|\]\()(/[^")\s]+)\.svg[")]', path.read_text(encoding="utf-8")):
                if syndicate.svg_local_path(ref + ".svg").exists() and not syndicate.svg_local_path(ref + ".png").exists():
                    missing.add(ref + ".svg")
        self.assertEqual(set(), missing, "run scripts/website/rasterize_blog_svgs.py: DEV cannot show an SVG")

    def test_flutter_charts_syndicate_as_png(self):
        posts = syndicate.discover_posts(syndicate.BLOG_DIR)
        post = next(p for p in posts if p.slug == "flutter-better-in-java")
        body = syndicate.render_syndicated_body(post, posts, dt.date(2026, 11, 7))
        self.assertIn("/blog/release-2026-10-30/flutter-memory.png", body)
        self.assertNotIn("flutter-memory.svg", body)


class SyndicatedMediaTest(unittest.TestCase):
    def test_tab_bar_article_keeps_both_playable_videos(self):
        posts = syndicate.discover_posts(syndicate.BLOG_DIR)
        post = next(p for p in posts if p.slug == "ios27-glass-from-measurements")
        body = syndicate.render_syndicated_body(post, posts, dt.date(2026, 10, 12))

        self.assertEqual(2, body.count("<video controls playsinline"))
        for filename in ("light.mp4", "dark-tabs.mp4"):
            url = f"{syndicate.SITE_BASE_URL}/blog/ios27-measured-glass/{filename}"
            self.assertIn(f'<source src="{url}" type="video/mp4">', body)
            self.assertIn(f'<a href="{url}">Download the ', body)
        for filename in ("light-poster.jpg", "dark-poster.jpg"):
            self.assertIn(
                f'poster="{syndicate.SITE_BASE_URL}/blog/ios27-measured-glass/{filename}"',
                body,
            )
        self.assertNotRegex(body, r'(?:src|poster|href)=["\']/')
        self.assertNotIn("guide-block", body)

    def test_html_urls_preserve_markup_and_support_attribute_styles(self):
        body = (
            '<VIDEO controls SRC = "/clip.mp4" POSTER=\'/poster.jpg\'>\n'
            '<source src=/clip.webm type="video/webm">\n'
            '<a class="download" href = "/clip.mp4?x=1&amp;y=2">Download</a>\n'
            '</VIDEO>\n<img alt="Preview > image" src="/preview.jpg">'
        )
        expected = body
        for url in ("/clip.mp4", "/poster.jpg", "/clip.webm", "/preview.jpg"):
            expected = expected.replace(url, syndicate.SITE_BASE_URL + url)
        self.assertEqual(expected, syndicate.absolutize_links(body))
        self.assertEqual(expected, syndicate.absolutize_links(expected))

    def test_external_urls_and_non_url_attributes_are_unchanged(self):
        body = (
            '<video src="https://media.example/clip.mp4" poster="//cdn.example/poster.jpg">'
            '<source src="data:video/mp4;base64,AAAA"></video>\n'
            '<img data-src="/lazy.jpg" alt="src=\'/example.jpg\'" src="//cdn.example/a.jpg">\n'
            '<a href="#section" title="href=\'/example\'">Section</a>\n'
            '<a href="mailto:help@example.com">Email</a>\n'
            '[External](//example.com/post) ![Image](//cdn.example/a.jpg)'
        )
        self.assertEqual(body, syndicate.absolutize_links(body))

    def test_existing_markdown_links_still_become_absolute(self):
        self.assertEqual(
            f'[Post]({syndicate.SITE_BASE_URL}/blog/post/) '
            f'![Image]({syndicate.SITE_BASE_URL}/blog/image.jpg)',
            syndicate.absolutize_links('[Post](/blog/post/) ![Image](/blog/image.jpg)'),
        )


class DevToRecoveryTest(unittest.TestCase):
    def setUp(self):
        self.post = syndicate.Post(
            path=Path("post.md"),
            slug="lost-state",
            title="Lost State",
            date=dt.date(2026, 7, 8),
            front_matter={"url": "/blog/lost-state/"},
            body="Body",
        )

    @mock.patch.object(syndicate, "find_devto_article_by_canonical")
    @mock.patch.object(syndicate, "http_post_json")
    def test_duplicate_canonical_recovers_existing_article(self, post_json, find_article):
        post_json.side_effect = syndicate.HttpJsonError(
            "https://dev.to/api/articles",
            422,
            '{"error":"Canonical url has already been taken."}',
        )
        recovered = {
            "id": 123,
            "url": "https://dev.to/codenameone/lost-state-123",
            "syndicated_at": "2026-07-15T14:58:28+00:00",
            "recovered": True,
        }
        find_article.return_value = recovered

        result = syndicate.publish_to_devto(self.post, "Body", "api-key")

        self.assertEqual(recovered, result)
        find_article.assert_called_once_with(self.post.canonical_url, "api-key")

    @mock.patch.object(syndicate, "find_devto_article_by_canonical")
    @mock.patch.object(syndicate, "http_post_json")
    def test_unrelated_http_error_is_not_hidden(self, post_json, find_article):
        error = syndicate.HttpJsonError(
            "https://dev.to/api/articles", 401, '{"error":"unauthorized"}'
        )
        post_json.side_effect = error

        with self.assertRaises(syndicate.HttpJsonError) as raised:
            syndicate.publish_to_devto(self.post, "Body", "api-key")

        self.assertIs(error, raised.exception)
        find_article.assert_not_called()

    @mock.patch.object(syndicate, "http_get_json")
    def test_lookup_matches_canonical_url_without_trailing_slash(self, get_json):
        get_json.side_effect = [
            [
                {
                    "id": 123,
                    "url": "https://dev.to/codenameone/lost-state-123",
                    "canonical_url": self.post.canonical_url.rstrip("/"),
                    "published_at": "2026-07-15T14:58:28+00:00",
                }
            ]
        ]

        result = syndicate.find_devto_article_by_canonical(
            self.post.canonical_url, "api-key"
        )

        self.assertEqual(123, result["id"])
        self.assertTrue(result["recovered"])


class RecoveredStateMergeTest(unittest.TestCase):
    def state(self, **fields):
        return {"posts": {"same-post": {"devto": fields}}}

    def test_same_article_keeps_recorded_timestamp_and_recovery_metadata(self):
        remote = self.state(id=123, url="https://dev.to/same-post",
                            syndicated_at="2026-10-03T17:35:08+00:00")
        local = self.state(id=123, url="https://dev.to/same-post",
                           syndicated_at="2026-10-03T17:35:07Z", recovered=True)
        merged = merge_value({"posts": {}}, local, remote)
        self.assertEqual(remote["posts"]["same-post"]["devto"]["syndicated_at"],
                         merged["posts"]["same-post"]["devto"]["syndicated_at"])
        self.assertTrue(merged["posts"]["same-post"]["devto"]["recovered"])

    def test_different_or_missing_article_identity_still_conflicts(self):
        remote = self.state(id=123, url="https://dev.to/same-post", syndicated_at="old")
        for identity in ({"id": 456, "url": "https://dev.to/same-post"},
                         {"id": 123, "url": "https://dev.to/another-post"},
                         {"url": "https://dev.to/same-post"},
                         {"id": 123}):
            with self.subTest(identity=identity), self.assertRaises(MergeConflict):
                merge_value({"posts": {}}, self.state(**identity, syndicated_at="new"), remote)

    def test_other_metadata_conflicts_are_not_hidden(self):
        remote = self.state(id=123, url="https://dev.to/same-post", published=True)
        local = self.state(id=123, url="https://dev.to/same-post", published=False)
        with self.assertRaises(MergeConflict):
            merge_value({"posts": {}}, local, remote)

    def test_unrelated_timestamp_conflicts_are_not_hidden(self):
        with self.assertRaises(MergeConflict):
            merge_value({}, {"id": 123, "url": "same", "syndicated_at": "new"},
                        {"id": 123, "url": "same", "syndicated_at": "old"})


class StateCommitRaceTest(unittest.TestCase):
    def git(self, cwd, *args):
        return subprocess.run(
            ["git", *args],
            cwd=cwd,
            check=True,
            text=True,
            capture_output=True,
        )

    def write_state_files(self, repo, state_text="{}\n", queue_text="{}\n"):
        website = repo / "scripts" / "website"
        website.mkdir(parents=True, exist_ok=True)
        (website / "syndication-state.json").write_text(state_text, encoding="utf-8")
        (website / "syndication-queue.json").write_text(queue_text, encoding="utf-8")

    def test_state_commit_rebases_when_default_branch_advanced(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            root = Path(temp_dir)
            remote = root / "remote.git"
            seed = root / "seed"
            runner = root / "runner"
            concurrent = root / "concurrent"
            verify = root / "verify"

            self.git(root, "init", "--bare", "--initial-branch=master", str(remote))
            self.git(root, "clone", str(remote), str(seed))
            self.git(seed, "config", "user.name", "Test")
            self.git(seed, "config", "user.email", "test@example.com")
            self.write_state_files(seed)
            (seed / "README.md").write_text("initial\n", encoding="utf-8")
            self.git(seed, "add", ".")
            self.git(seed, "commit", "-m", "initial")
            self.git(seed, "push", "origin", "master")

            self.git(root, "clone", str(remote), str(runner))
            self.git(root, "clone", str(remote), str(concurrent))

            (concurrent / "README.md").write_text("concurrent\n", encoding="utf-8")
            self.git(concurrent, "config", "user.name", "Test")
            self.git(concurrent, "config", "user.email", "test@example.com")
            self.git(concurrent, "add", "README.md")
            self.git(concurrent, "commit", "-m", "advance master")
            self.git(concurrent, "push", "origin", "master")

            self.write_state_files(runner, '{"recorded": true}\n')
            subprocess.run(
                ["bash", str(COMMIT_SCRIPT)],
                cwd=runner,
                check=True,
                text=True,
                capture_output=True,
                env={
                    "PATH": os.environ["PATH"],
                    "GITHUB_REF_NAME": "master",
                },
            )

            self.git(root, "clone", str(remote), str(verify))
            self.assertEqual(
                "concurrent\n", (verify / "README.md").read_text(encoding="utf-8")
            )
            self.assertEqual(
                {"recorded": True},
                json.loads(
                    (
                        verify / "scripts" / "website" / "syndication-state.json"
                    ).read_text(encoding="utf-8")
                ),
            )

    def test_state_commit_merges_concurrent_platform_updates(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            root = Path(temp_dir)
            remote = root / "remote.git"
            seed = root / "seed"
            runner = root / "runner"
            concurrent = root / "concurrent"
            verify = root / "verify"

            self.git(root, "init", "--bare", "--initial-branch=master", str(remote))
            self.git(root, "clone", str(remote), str(seed))
            self.git(seed, "config", "user.name", "Test")
            self.git(seed, "config", "user.email", "test@example.com")
            self.write_state_files(
                seed,
                '{"posts": {"same-post": {}}}\n',
                '{"tasks": []}\n',
            )
            self.git(seed, "add", ".")
            self.git(seed, "commit", "-m", "initial")
            self.git(seed, "push", "origin", "master")

            self.git(root, "clone", str(remote), str(runner))
            self.git(root, "clone", str(remote), str(concurrent))

            self.write_state_files(
                concurrent,
                json.dumps(
                    {
                        "posts": {
                            "same-post": {
                                "devto": {
                                    "id": 123,
                                    "url": "https://dev.to/same-post",
                                    "syndicated_at": "2026-10-03T17:35:08+00:00",
                                },
                                "hashnode": {
                                    "url": "https://hashnode.example/same-post"
                                }
                            }
                        }
                    }
                )
                + "\n",
                json.dumps(
                    {
                        "tasks": [
                            {
                                "id": "linkedin:same-post",
                                "site": "linkedin",
                            }
                        ]
                    }
                )
                + "\n",
            )
            self.git(concurrent, "config", "user.name", "Test")
            self.git(concurrent, "config", "user.email", "test@example.com")
            self.git(
                concurrent,
                "add",
                "scripts/website/syndication-state.json",
                "scripts/website/syndication-queue.json",
            )
            self.git(concurrent, "commit", "-m", "record hashnode")
            self.git(concurrent, "push", "origin", "master")

            self.write_state_files(
                runner,
                json.dumps(
                    {
                        "posts": {
                            "same-post": {
                                "devto": {
                                    "id": 123,
                                    "url": "https://dev.to/same-post",
                                    "syndicated_at": "2026-10-03T17:35:07Z",
                                    "recovered": True,
                                },
                                "foojay": {"url": "https://foojay.io/same-post"},
                            }
                        }
                    }
                )
                + "\n",
                json.dumps(
                    {
                        "tasks": [
                            {
                                "id": "medium:same-post",
                                "site": "medium",
                            }
                        ]
                    }
                )
                + "\n",
            )
            subprocess.run(
                ["bash", str(COMMIT_SCRIPT)],
                cwd=runner,
                check=True,
                text=True,
                capture_output=True,
                env={
                    "PATH": os.environ["PATH"],
                    "GITHUB_REF_NAME": "master",
                },
            )

            self.git(root, "clone", str(remote), str(verify))
            state = json.loads(
                (verify / "scripts" / "website" / "syndication-state.json").read_text(
                    encoding="utf-8"
                )
            )
            self.assertEqual(
                {"devto", "foojay", "hashnode"},
                set(state["posts"]["same-post"]),
            )
            self.assertEqual("2026-10-03T17:35:08+00:00",
                             state["posts"]["same-post"]["devto"]["syndicated_at"])
            self.assertTrue(state["posts"]["same-post"]["devto"]["recovered"])
            queue = json.loads(
                (verify / "scripts" / "website" / "syndication-queue.json").read_text(
                    encoding="utf-8"
                )
            )
            self.assertEqual(
                {"linkedin:same-post", "medium:same-post"},
                {task["id"] for task in queue["tasks"]},
            )


if __name__ == "__main__":
    unittest.main()


class FenceAttributeTest(unittest.TestCase):
    def test_code_langs_blocks_get_a_text_label_per_language(self):
        from syndicate_blog_posts import label_code_langs
        body = ('```java\nout\n```\n{{< code-langs >}}\n```java\nint x;\n```\n'
                '```python\nx = 1\n```\n{{< /code-langs >}}')
        self.assertEqual('```java\nout\n```\n\n**Java**\n\n```java\nint x;\n```\n'
                         '**Python**\n\n```python\nx = 1\n```\n', label_code_langs(body))

    def test_hugo_fence_attributes_are_stripped(self) -> None:
        sys.path.insert(0, str(Path(__file__).resolve().parent))
        from syndicate_blog_posts import strip_fence_attributes

        body = '```java {class="cn1-no-try"}\nint x;\n```\n\n```kotlin\nval y = 1\n```'
        self.assertEqual('```java\nint x;\n```\n\n```kotlin\nval y = 1\n```', strip_fence_attributes(body))
