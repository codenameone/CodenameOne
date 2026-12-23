#!/usr/bin/env python3
"""Offline regressions for Foojay bundles and retry-safe editorial submission."""

import datetime as dt
import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

import syndicate_blog_posts
from syndicate_blog_posts import Post, State, select_candidate
from dataclasses import replace
from syndicate_foojay_posts import (
    UPSTREAM, accepts, existing_pr, foojay_catalog, figure_grids_to_galleries, publishable_image, foojay_description, galleries, related_posts,
    render_body, build_bundle, fork_missing_upstream_workflow_commit, main, pr_result, read_image, submit_bundle,
)

FRIDAY = dt.date(2026, 9, 4)
TODAY = dt.date(2026, 9, 11)
JPEG = b"\xff\xd8\xff" + b"test-image"


def post(slug="friday", date=FRIDAY):
    return Post(Path(f"{slug}.md"), slug, 'Java: "A useful feature"', date,
                {"description": "A source-grounded feature description.", "author": "Shai Almog"},
                '![A phone beside a laptop](/blog/cover.jpg)\n\n'
                'Intro with a [guide](/guide/).\n\n'
                '## Example\n\n```java\nString example = "![fake](/blog/missing.png)";\n```\n\n'
                '{{< mermaid >}}\ngraph LR\n A --> B\n{{< /mermaid >}}\n\n'
                '---\n\n## Discussion\nWebsite-only comments.')


def pr(state="open", merged_at=None):
    return {"number": 42, "html_url": "https://github.com/foojayio/website/pull/42",
            "state": state, "merged_at": merged_at,
            "head": {"repo": {"full_name": "writer/website"}}}


# Bundles resolve guide links through the live site; tests stay offline.
syndicate_blog_posts._guide_routes_cache = {}


class BundleTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        (self.root / "blog").mkdir()
        (self.root / "blog/cover.jpg").write_bytes(JPEG)

    def test_bundle_matches_foojay_template_and_preserves_content(self):
        files = build_bundle(post(), [], TODAY, self.root)
        self.assertEqual(2, len(files))
        text = files["draft/friday/index.md"].decode()
        self.assertIn('authors: ["shai-almog"]', text)
        self.assertIn('categories: ["Java Core", "Codename One"]', text)
        self.assertNotIn('---\n\n\n', text)
        self.assertIn('date: "2026-09-11"', text)
        self.assertIn('canonical: "https://www.codenameone.com/blog/friday/"', text)
        self.assertIn('title: ' + json.dumps(post().title), text)
        self.assertIn('```mermaid\ngraph LR\n A --> B\n```', text)
        self.assertNotIn('mermaid.ink', text)
        self.assertNotIn('{{<', text)
        self.assertNotIn('Website-only comments', text)
        self.assertIn('[guide](https://www.codenameone.com/guide/)', text)
        # Foojay shows image: as the hero, so the body must not repeat it.
        self.assertNotIn('A phone beside a laptop', text)
        self.assertIn('String example = "![fake]', text)
        self.assertEqual(JPEG, next(data for path, data in files.items() if path.endswith('.jpg')))

    def test_submission_date_is_stable_across_retries(self):
        self.assertEqual(build_bundle(post(), [], TODAY, self.root),
                         build_bundle(post(), [], TODAY + dt.timedelta(days=1), self.root))

    def test_description_is_short_and_yaml_safe(self):
        p = post()
        p.front_matter['description'] = 'Quoted "words": ' + 'many words ' * 30
        text = build_bundle(p, [], TODAY, self.root)['draft/friday/index.md'].decode()
        description = json.loads(next(line.split(': ', 1)[1] for line in text.splitlines()
                                      if line.startswith('description: ')))
        self.assertLess(len(description), 160)
        self.assertTrue(description.endswith('...'))

    def test_same_filename_different_urls_do_not_collide(self):
        (self.root / 'other').mkdir()
        (self.root / 'other/cover.jpg').write_bytes(JPEG + b'2')
        p = post()
        p.body += '\n![Different diagram](/other/cover.jpg)'
        # Append before the website footer, which is intentionally stripped.
        p.body = p.body.replace('---\n\n## Discussion\nWebsite-only comments.', '')
        files = build_bundle(p, [], TODAY, self.root)
        self.assertEqual(3, len(files))

    def test_section_links_follow_the_retitled_heading(self):
        p = post()
        p.body = p.body.replace("---\n\n## Discussion", "[Jump](#more-this-week) and [again](#a-plan-that-works).\n\n"
                                "## More This Week\n\nStuff.\n\n## A plan, that *works*!\n\nMore.\n\n---\n\n## Discussion")
        text = build_bundle(p, [], TODAY, self.root)["draft/friday/index.md"].decode()
        self.assertIn("[Jump](#more-from-this-release)", text)
        self.assertIn("## More From This Release", text)

    def test_link_to_a_missing_section_fails_before_submission(self):
        p = post()
        p.body = p.body.replace("---\n\n## Discussion",
                                "[Jump](#no-such-section).\n\n```\n[code](#not-a-link)\n```\n\n---\n\n## Discussion")
        with self.assertRaisesRegex(ValueError, "#no-such-section$"):
            build_bundle(p, [], TODAY, self.root)

    def test_invalid_input_fails_before_submission(self):
        for slug in ['../escape', 'bad/slug']:
            with self.subTest(slug=slug), self.assertRaises(ValueError):
                build_bundle(post(slug), [], TODAY, self.root)
        p = post()
        p.front_matter['author'] = 'Someone Else'
        with self.assertRaisesRegex(ValueError, 'author mapping'):
            build_bundle(p, [], TODAY, self.root)
        p = post()
        p.body = 'No preview image'
        with self.assertRaisesRegex(ValueError, 'preview image'):
            build_bundle(p, [], TODAY, self.root)
        (self.root / 'blog/cover.jpg').write_bytes(b'<html>not an image</html>')
        with self.assertRaisesRegex(ValueError, 'still JPEG or PNG'):
            build_bundle(post(), [], TODAY, self.root)

    def test_missing_and_oversize_images_fail(self):
        with self.assertRaises(FileNotFoundError):
            read_image('https://www.codenameone.com/blog/missing.jpg', self.root)
        with patch('syndicate_foojay_posts.MAX_IMAGE_BYTES', 3):
            with self.assertRaisesRegex(ValueError, '4 MB'):
                build_bundle(post(), [], TODAY, self.root)

    def test_image_cannot_escape_static_root(self):
        with self.assertRaisesRegex(ValueError, 'escapes'):
            read_image('https://www.codenameone.com/%2e%2e/secret.png', self.root)

    def test_friday_delay_and_legacy_wordpress_state_are_preserved(self):
        friday = post()
        thursday = post('thursday', FRIDAY - dt.timedelta(days=1))
        state = State.load(self.root / 'state.json')
        args = ([thursday, friday], state, ['foojay'])
        floor = dt.date(2026, 4, 30)
        self.assertIsNone(select_candidate(*args, TODAY - dt.timedelta(days=1), floor, 7,
                                           platform_filters={'foojay': accepts}))
        self.assertEqual(friday, select_candidate(*args, TODAY, floor, 7,
                                                  platform_filters={'foojay': accepts}))
        state.record('friday', 'foojay', {'url': 'https://foojay.io/wp-admin/post.php?post=123'})
        self.assertIsNone(select_candidate(*args, TODAY, floor, 7,
                                           platform_filters={'foojay': accepts}))


class FoojayEditorialTest(unittest.TestCase):
    """What Foojay's editors changed by hand on foojayio/website#564."""

    def test_description_keeps_whole_sentences(self):
        text = ("A new app's backend is either serverless or a server of your own. Five Codename One "
                "backends fit on one $5 server, so your own server now costs about a dollar a month per "
                "app. The real difference is the bill you can't predict.")
        got = foojay_description(text)
        self.assertTrue(got.startswith("Five Codename One backends"), got)
        self.assertTrue(got.endswith("per app."), got)
        self.assertLess(len(got), 160)

    def test_weekly_schedule_and_teaser_are_dropped(self):
        body = ("Intro.\n\n## Coming This Week\n\n- **Saturday:** [A](/blog/a/).\n\n"
                "<div class=\"release-screenshots\">\n<figure><img src=\"x.png\" alt=\"X\" /></figure>\n</div>\n\n"
                "## Next\n\nClosing words. Tomorrow: [faster reads](/blog/reads/).\n")
        got = render_body(replace(post(), body=body), [], TODAY)
        self.assertNotIn("Coming This Week", got)
        self.assertNotIn("Last Week", got)
        self.assertNotIn("release-screenshots", got)
        self.assertNotIn("Tomorrow", got)
        self.assertNotIn("Originally published", got)
        self.assertIn("Closing words.", got)

    def test_adjacent_images_share_a_gallery(self):
        got = galleries(["![One](a.png)", "![Two](b.png)", "", "![Three](c.png)", "```", "![Code](d.png)", "```"])
        self.assertEqual(['{{< gallery cols="2" >}}', "a.png | One", "b.png | Two", "{{< /gallery >}}", "",
                          '{{< gallery cols="1" >}}', "c.png | Three", "{{< /gallery >}}",
                          "```", "![Code](d.png)", "```"], got)

    def test_figure_grid_becomes_a_gallery(self):
        html = ('<div class="release-screenshots" style="x">\n'
                '<figure style="margin:0"><a href="/blog/a/"><img src="https://x/a.png" alt="Alt A" /></a>'
                '<figcaption>Cap A.</figcaption></figure>\n</div>\n')
        self.assertEqual('{{< gallery cols="1" >}}\nhttps://x/a.png | Cap A. | Alt A\n{{< /gallery >}}\n',
                         figure_grids_to_galleries(html))

    def test_related_posts_come_from_earlier_foojay_posts_and_are_pruned(self):
        def mk(slug, title, day):
            return replace(post(slug), title=title, date=dt.date(2026, 9, day), front_matter={"description": title})
        me = replace(mk("me", "A Java server for a dollar per month", 20), body="See [it](/blog/linked/).")
        posts = [me, mk("linked", "Unrelated words", 1), mk("server", "Why another Java server per month", 2),
                 mk("other", "Painting pixels", 3), mk("unsent", "Java server dollar month", 4)]
        state = Mock()
        state.is_syndicated.side_effect = lambda slug, platform: slug != "unsent"
        self.assertEqual(["linked", "server"], related_posts(me, posts, state))


try:
    import PIL  # noqa: F401
    HAVE_PIL = True
except ImportError:  # CI's syndication job does not install Pillow
    HAVE_PIL = False


class ImageHandlingTest(unittest.TestCase):
    @unittest.skipUnless(HAVE_PIL, "Pillow not installed")
    def test_upright_image_keeps_its_bytes(self):
        from io import BytesIO
        from PIL import Image
        out = BytesIO()
        Image.new("RGB", (40, 20)).save(out, "JPEG")
        self.assertEqual(out.getvalue(), publishable_image("p.jpg", out.getvalue())[1])

    @unittest.skipUnless(HAVE_PIL, "Pillow not installed")
    def test_exif_orientation_is_applied(self):
        from io import BytesIO
        from PIL import Image
        img = Image.new("RGB", (2000, 1000), (200, 10, 10))
        exif = Image.Exif()
        exif[0x0112] = 6
        out = BytesIO()
        img.save(out, "JPEG", exif=exif)
        _name, data = publishable_image("p.jpg", out.getvalue())
        self.assertEqual((800, 1600), Image.open(BytesIO(data)).size)

    def test_opener_sharing_cover_file_name_is_kept_and_tables_untouched(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "blog").mkdir()
            (root / "other").mkdir()
            (root / "blog/cover.jpg").write_bytes(JPEG)
            (root / "other/cover.jpg").write_bytes(JPEG)
            p = replace(post(), body="![Diagram](/other/cover.jpg)\n\nText.\n\n"
                        "| Link | What |\n|---|---|\nhttps://example.com/docs | Documentation\n\n"
                        "![Cover](/blog/cover.jpg)\n")
            text = build_bundle(p, [], TODAY, root)["draft/friday/index.md"].decode()
        self.assertIn("Diagram", text)
        self.assertIn("https://example.com/docs | Documentation", text)

    def test_published_catalog_filters_related_posts_in_frontmatter_only(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            (root / "blog").mkdir()
            (root / "blog/cover.jpg").write_bytes(JPEG)
            me = replace(post("me", dt.date(2026, 9, 25)), title="Java server dollar month",
                         body="![C](/blog/cover.jpg)\n\n```yaml\nrelated_posts: [old]\n```\n")
            older = [replace(post(s, dt.date(2026, 9, d)), title="Java server dollar month")
                     for s, d in (("old", 1), ("live", 2))]
            state = Mock()
            state.is_syndicated.return_value = True
            text = build_bundle(me, [me, *older], TODAY, root, state, {"live"})["draft/me/index.md"].decode()
        self.assertIn('related_posts: ["live"]', text)
        self.assertIn("related_posts: [old]", text)


class RetryReplayTest(unittest.TestCase):
    def test_existing_branch_reads_catalog_at_its_own_base(self):
        calls = {
            "repos/me/website/git/ref/heads/cn1-syndication/friday": {"object": {"sha": "tip"}},
            "repos/me/website/git/commits/tip": {"parents": [{"sha": "base"}]},
            "repos/me/website/git/commits/base": {"tree": {"sha": "oldtree"}},
            f"repos/{UPSTREAM}/git/trees/oldtree?recursive=1": {"tree": [
                {"path": "content/posts/2026/09/01/old/index.md"}]},
        }
        github = Mock()
        github.api.side_effect = lambda endpoint, *a, **k: calls[endpoint]
        self.assertEqual({"old"}, foojay_catalog(github, post(), "me/website"))

    def test_existing_pr_is_found_without_rendering(self):
        github = Mock()
        github.api.return_value = [{"head": {"repo": {"full_name": "me/website"}}, "state": "open",
                                    "number": 7, "html_url": "https://x/7"}]
        self.assertEqual(7, existing_pr(post(), "me/website", github)["id"])


class DeveloperGuideImageTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.docs = Path(self.temp.name) / "docs"
        self.static = self.docs / "website/static"
        self.source = self.docs / "developer-guide/img"
        (self.static / "blog").mkdir(parents=True)
        self.source.mkdir(parents=True)
        (self.static / "blog/cover.jpg").write_bytes(JPEG)
        (self.source / "settings.png").write_bytes(b"guide-image")

    def test_bundle_reads_guide_source_without_website_build(self):
        p = post()
        p.body = '![Cover](/blog/cover.jpg)\n![Settings](/developer-guide/img/settings.png)'
        with patch('syndicate_foojay_posts.urllib.request.urlopen') as network:
            files = build_bundle(p, [], TODAY, self.static)
        self.assertIn(b"guide-image", files.values())
        self.assertRegex(files['draft/friday/index.md'].decode(),
                         r'\{\{< gallery cols="1" >\}\}\nsettings-[0-9a-f]{10}\.png \| Settings\n\{\{< /gallery >\}\}')
        network.assert_not_called()

    def test_generated_static_image_takes_precedence(self):
        generated = self.static / "developer-guide/img/settings.png"
        generated.parent.mkdir(parents=True)
        generated.write_bytes(b"generated-image")
        self.assertEqual(b"generated-image", read_image(
            'https://www.codenameone.com/developer-guide/img/settings.png', self.static))

    def test_source_lookup_rejects_traversal_and_symlinks(self):
        (self.docs / "developer-guide/private.png").write_bytes(b"private")
        (self.source / "outside.png").symlink_to(self.docs / "developer-guide/private.png")
        for path in ['%2e%2e/private.png', 'outside.png']:
            with self.subTest(path=path), self.assertRaisesRegex(ValueError, 'escapes'):
                read_image('https://www.codenameone.com/developer-guide/img/' + path,
                           self.static)


class SubmissionTest(unittest.TestCase):
    # Every main(['--submit']) test patches GitHub, existing_pr and
    # foojay_catalog: unpatched they reach the real gh CLI, which passes on a
    # logged-in machine and fails in CI, where the job has no GH_TOKEN.
    def fake(self, *, existing=None, duplicate=False, ref=None, branch_tree=None):
        github = Mock()

        def api(endpoint, payload=None, **kwargs):
            if '/pulls?' in endpoint:
                return existing or []
            if payload is not None:
                if endpoint.endswith('/pulls'):
                    return pr()
                return {'sha': 'created'}
            if endpoint == 'repos/' + UPSTREAM:
                return {'default_branch': 'main'}
            if endpoint == 'repos/writer/website':
                return {'permissions': {'push': True}, 'source': {'full_name': UPSTREAM}}
            if '/commits/main' in endpoint:
                return {'sha': 'base', 'commit': {'tree': {'sha': 'tree'}}}
            if '/contents/content/authors/' in endpoint:
                return {'name': '_index.md'}
            if '/git/trees/tree?' in endpoint:
                return {'tree': [{'path': 'content/posts/2026/09/01/friday/index.md'}] if duplicate else []}
            if '/git/ref/heads/' in endpoint:
                return ref
            if '/git/commits/retry' in endpoint:
                return {'tree': {'sha': 'retry'}}
            if '/git/trees/retry?' in endpoint:
                return branch_tree
            if '/compare/' in endpoint:
                return {'files': [{'filename': 'draft/friday/index.md', 'status': 'added'}]}
            raise AssertionError(f'Unexpected API call: {endpoint}')
        github.api.side_effect = api
        return github

    def test_existing_pr_recovers_lost_state_without_writes(self):
        github = self.fake(existing=[pr()])
        result = submit_bundle(post(), {}, 'writer/website', github)
        self.assertEqual('submitted', result['status'])
        self.assertFalse(result['published'])
        self.assertEqual(1, github.api.call_count)

    def test_closed_unmerged_pr_requires_review(self):
        github = self.fake(existing=[pr('closed')])
        with self.assertRaisesRegex(RuntimeError, 'closed without merging'):
            submit_bundle(post(), {}, 'writer/website', github)
        self.assertEqual(1, github.api.call_count)

    def test_merged_draft_is_not_claimed_public(self):
        result = pr_result(pr('closed', '2026-09-11T12:00:00Z'))
        self.assertEqual('merged', result['status'])
        self.assertFalse(result['published'])

    def test_new_submission_uses_atomic_bundle_commit_and_regular_pr(self):
        github = self.fake()
        files = {'draft/friday/index.md': b'article', 'draft/friday/cover.jpg': JPEG}
        result = submit_bundle(post(), files, 'writer/website', github)
        self.assertEqual('submitted', result['status'])
        writes = [call.args for call in github.api.call_args_list if len(call.args) > 1]
        self.assertEqual(['merge-upstream', 'blobs', 'blobs', 'trees', 'commits', 'refs', 'pulls'],
                         [args[0].rsplit('/', 1)[1] for args in writes])
        self.assertEqual(('repos/writer/website/merge-upstream', {'branch': 'main'}), writes[0])
        self.assertEqual('tree', writes[3][1]['base_tree'])
        self.assertEqual(set(files), {entry['path'] for entry in writes[3][1]['tree']})
        self.assertEqual(['base'], writes[4][1]['parents'])
        self.assertEqual('refs/heads/cn1-syndication/friday', writes[5][1]['ref'])
        self.assertFalse(writes[-1][1]['draft'])
        self.assertEqual('writer:cn1-syndication/friday', writes[-1][1]['head'])
        self.assertIn(post().canonical_url, writes[-1][1]['body'])

    def test_failed_fork_sync_does_not_block_submission(self):
        github = self.fake()
        submit_api = github.api.side_effect

        def api(endpoint, payload=None, **kwargs):
            if endpoint.endswith('/merge-upstream'):
                raise RuntimeError('gh: Not Found (HTTP 404)')
            return submit_api(endpoint, payload, **kwargs)
        github.api.side_effect = api
        files = {'draft/friday/index.md': b'article'}
        result = submit_bundle(post(), files, 'writer/website', github)
        self.assertEqual('submitted', result['status'])
        writes = [call.args for call in github.api.call_args_list if len(call.args) > 1]
        self.assertFalse(writes[-1][1]['draft'])
        self.assertEqual('writer:cn1-syndication/friday', writes[-1][1]['head'])
        self.assertIn(post().canonical_url, writes[-1][1]['body'])

    def test_diverged_fork_is_force_reset_to_upstream(self):
        github = self.fake()
        submit_api = github.api.side_effect
        resets = []

        def api(endpoint, payload=None, **kwargs):
            if endpoint.endswith('/merge-upstream'):
                raise RuntimeError('gh: There are merge conflicts (HTTP 409)')
            if endpoint == 'repos/writer/website/git/refs/heads/main':
                resets.append((payload, kwargs.get('method')))
                return {}
            return submit_api(endpoint, payload, **kwargs)
        github.api.side_effect = api
        result = submit_bundle(post(), {'draft/friday/index.md': b'article'}, 'writer/website', github)
        self.assertEqual('submitted', result['status'])
        self.assertEqual([({'sha': 'base', 'force': True}, 'PATCH')], resets)

    def test_duplicate_migrated_article_prevents_writes(self):
        github = self.fake(duplicate=True)
        with self.assertRaisesRegex(RuntimeError, 'already contains'):
            submit_bundle(post(), {}, 'writer/website', github)
        self.assertTrue(all(len(call.args) == 1 for call in github.api.call_args_list))

    def test_partial_branch_is_not_submitted_or_overwritten(self):
        github = self.fake(ref={'object': {'sha': 'retry'}}, branch_tree={'tree': []})
        with self.assertRaisesRegex(RuntimeError, 'differs'):
            submit_bundle(post(), {'draft/friday/index.md': b'article'}, 'writer/website', github)
        self.assertTrue(all(len(call.args) == 1 for call in github.api.call_args_list))

    def test_complete_branch_recovers_crash_before_pr(self):
        data = b'article'
        blob_sha = hashlib.sha1(b'blob 7\0' + data).hexdigest()
        github = self.fake(ref={'object': {'sha': 'retry'}}, branch_tree={'tree': [
            {'path': 'draft/friday/index.md', 'sha': blob_sha, 'type': 'blob'}]})
        submit_bundle(post(), {'draft/friday/index.md': data}, 'writer/website', github)
        writes = [call.args[0] for call in github.api.call_args_list if len(call.args) > 1]
        self.assertEqual(['repos/' + UPSTREAM + '/pulls'], writes)

    def test_branch_with_unrelated_changes_is_not_submitted(self):
        data = b'article'
        blob_sha = hashlib.sha1(b'blob 7\0' + data).hexdigest()
        github = self.fake(ref={'object': {'sha': 'retry'}}, branch_tree={'tree': [
            {'path': 'draft/friday/index.md', 'sha': blob_sha, 'type': 'blob'}]})
        normal = github.api.side_effect
        github.api.side_effect = lambda endpoint, *args, **kwargs: (
            {'files': [{'filename': 'hugo.toml', 'status': 'modified'}]}
            if '/compare/' in endpoint else normal(endpoint, *args, **kwargs))
        with self.assertRaisesRegex(RuntimeError, 'outside the article bundle'):
            submit_bundle(post(), {'draft/friday/index.md': data}, 'writer/website', github)
        self.assertTrue(all(len(call.args) == 1 for call in github.api.call_args_list))

    def test_failed_submission_leaves_state_unchanged(self):
        with tempfile.TemporaryDirectory() as directory:
            state_path = Path(directory) / 'state.json'
            State(raw={'posts': {}}).save(state_path)
            before = state_path.read_bytes()
            with patch('syndicate_foojay_posts.discover_posts', return_value=[post()]), \
                 patch.dict('os.environ', {'GITHUB_ACTIONS': 'false'}), \
                 patch('syndicate_foojay_posts.build_bundle', return_value={}), \
                 patch('syndicate_foojay_posts.GitHub'), \
                 patch('syndicate_foojay_posts.existing_pr', return_value=None), \
                 patch('syndicate_foojay_posts.foojay_catalog', return_value=set()), \
                 patch('syndicate_foojay_posts.canonical_is_live', return_value=True), \
                 patch('syndicate_foojay_posts.submit_bundle', side_effect=RuntimeError('API failure')):
                self.assertEqual(2, main(['--submit', '--today', str(TODAY), '--state-file', str(state_path)]))
            self.assertEqual(before, state_path.read_bytes())

    def test_success_records_pr_and_preserves_other_platforms(self):
        with tempfile.TemporaryDirectory() as directory:
            state_path = Path(directory) / 'state.json'
            State(raw={'posts': {'friday': {'devto': {'url': 'https://dev.to/example'}}}}).save(state_path)
            with patch('syndicate_foojay_posts.discover_posts', return_value=[post()]), \
                 patch.dict('os.environ', {'GITHUB_ACTIONS': 'false'}), \
                 patch('syndicate_foojay_posts.build_bundle', return_value={}), \
                 patch('syndicate_foojay_posts.GitHub'), \
                 patch('syndicate_foojay_posts.existing_pr', return_value=None), \
                 patch('syndicate_foojay_posts.foojay_catalog', return_value=set()), \
                 patch('syndicate_foojay_posts.canonical_is_live', return_value=True), \
                 patch('syndicate_foojay_posts.submit_bundle', return_value=pr_result(pr())):
                self.assertEqual(0, main(['--submit', '--today', str(TODAY), '--state-file', str(state_path)]))
            saved = State.load(state_path).raw['posts']['friday']
            self.assertEqual('https://dev.to/example', saved['devto']['url'])
            self.assertEqual('submitted', saved['foojay']['status'])
            self.assertFalse(saved['foojay']['published'])

    def test_dead_canonical_page_is_never_submitted(self):
        with tempfile.TemporaryDirectory() as directory, \
             patch('syndicate_foojay_posts.discover_posts', return_value=[post()]), \
             patch.dict('os.environ', {'GITHUB_ACTIONS': 'false'}), \
             patch('syndicate_foojay_posts.build_bundle', return_value={}), \
             patch('syndicate_foojay_posts.GitHub'), \
             patch('syndicate_foojay_posts.existing_pr', return_value=None), \
             patch('syndicate_foojay_posts.foojay_catalog', return_value=set()), \
             patch('syndicate_foojay_posts.canonical_is_live', return_value=False), \
             patch('syndicate_foojay_posts.submit_bundle') as submit:
            self.assertEqual(2, main(['--submit', '--today', str(TODAY),
                                      '--state-file', str(Path(directory) / 'state.json')]))
            submit.assert_not_called()

    def test_ci_missing_token_fails_before_preparing_or_submitting(self):
        with tempfile.TemporaryDirectory() as directory, \
             patch('syndicate_foojay_posts.discover_posts', return_value=[post()]), \
             patch.dict('os.environ', {'GITHUB_ACTIONS': 'true', 'FOOJAY_GITHUB_TOKEN': ''}), \
             patch('syndicate_foojay_posts.build_bundle') as bundle, \
             patch('syndicate_foojay_posts.GitHub') as github:
            self.assertEqual(2, main(['--submit', '--today', str(TODAY),
                                      '--state-file', str(Path(directory) / 'state.json')]))
            bundle.assert_not_called()
            github.assert_not_called()

    def test_dry_run_never_reads_images_or_calls_github(self):
        with tempfile.TemporaryDirectory() as directory, \
             patch('syndicate_foojay_posts.discover_posts', return_value=[post()]), \
             patch('syndicate_foojay_posts.build_bundle') as bundle, \
             patch('syndicate_foojay_posts.GitHub') as github:
            path = Path(directory) / 'state.json'
            self.assertEqual(0, main(['--dry-run', '--today', str(TODAY), '--state-file', str(path)]))
            bundle.assert_not_called()
            github.assert_not_called()
            self.assertFalse(path.exists())


class ForkWorkflowDiagnosisTest(unittest.TestCase):
    def _github(self, status: str | None) -> Mock:
        def api(endpoint, payload=None, *, optional=False):
            if "commits?path=.github/workflows" in endpoint:
                return [] if status is None else [{"sha": "wf" * 20}]
            if endpoint.startswith("repos/fork/website/commits/"):
                return {"sha": "fork" * 10}
            if "/compare/" in endpoint:
                return {"status": status}
            raise AssertionError(endpoint)
        github = Mock()
        github.api.side_effect = api
        return github

    def test_fork_behind_upstream_workflow_change_is_named(self) -> None:
        head = {"default_branch": "main"}
        for status in ("behind", "diverged"):
            self.assertEqual("wf" * 20, fork_missing_upstream_workflow_commit(
                self._github(status), "fork/website", head, "base"))

    def test_fork_containing_workflow_change_is_not_blamed(self) -> None:
        head = {"default_branch": "main"}
        for status in ("ahead", "identical", None):
            self.assertIsNone(fork_missing_upstream_workflow_commit(
                self._github(status), "fork/website", head, "base"))
        self.assertIsNone(fork_missing_upstream_workflow_commit(
            self._github("behind"), "foojayio/website", head, "base"))


if __name__ == '__main__':
    unittest.main()
