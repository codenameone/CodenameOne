"""Offline checks of release-testflight.py: python3 -m unittest discover -s scripts/cn1-device-runtime/store"""
import importlib.util
import json
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location(
    "release_testflight", Path(__file__).with_name("release-testflight.py"))
rt = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rt)


class StampTest(unittest.TestCase):
    def test_whole_keys_only(self):
        text = "codename1.ios.certificate=\ncodename1.ios.certificatePassword=old\n"
        out = rt.stamp(text, {"codename1.ios.certificate": "/x.p12"})
        self.assertIn("codename1.ios.certificate=/x.p12\n", out)
        self.assertIn("codename1.ios.certificatePassword=old\n", out)

    def test_appends_missing_key(self):
        out = rt.stamp("a=1\n", {"b": "2"})
        self.assertEqual("a=1\nb=2\n", out)

    def test_value_is_literal(self):
        out = rt.stamp("k=v\n", {"k": r"p\1$&"})
        self.assertEqual("k=p\\1$&\n", out)

    def test_committed_settings_carry_every_release_key(self):
        values = rt.release_settings("7.0.290", "/c.p12", "pw", "/p.mobileprovision")
        out = rt.stamp(rt.SETTINGS.read_text(encoding="utf-8"), values)
        for key, value in values.items():
            self.assertEqual(1, out.count("\n" + key + "="), key)
            self.assertIn("\n%s=%s\n" % (key, value), out)
        self.assertEqual("7.0.290", values["codename1.arg.ios.bundleVersion"])
        # The build client parses codename1.version as a float.
        self.assertNotIn("codename1.version", values)

    def test_release_versions_only(self):
        self.assertTrue(rt.VERSION.match("7.0.290"))
        for bad in ("7.0.290-SNAPSHOT", "v7.0.290", "7.0", "1.0.0.1"):
            self.assertFalse(rt.VERSION.match(bad), bad)

    def test_upload_builds_are_told_apart(self):
        self.assertTrue(rt.is_upload({"name": "App Store upload: Codename One Instant"}))
        self.assertFalse(rt.is_upload({"name": "Codename One Instant"}))



class FakeClock:
    def __init__(self):
        self.now = 1000.0

    def time(self):
        return self.now

    def sleep(self, seconds):
        self.now += seconds


class AwaitBuildTest(unittest.TestCase):
    """await_build against a scripted console build list."""

    def run_await(self, pages, want_upload, known=(), timeout=600):
        clock = FakeClock()
        calls = {"n": 0}

        def list_builds(_opener, _base):
            page = pages[min(calls["n"], len(pages) - 1)]
            calls["n"] += 1
            return page

        saved = (rt.cloud.list_builds, rt.time.time, rt.time.sleep)
        rt.cloud.list_builds, rt.time.time, rt.time.sleep = list_builds, clock.time, clock.sleep
        try:
            return rt.await_build(None, "https://x", set(known), want_upload, timeout, interval=30)
        finally:
            rt.cloud.list_builds, rt.time.time, rt.time.sleep = saved

    @staticmethod
    def b(id_, name, status, at=1, files=()):
        return {"id": id_, "name": name, "status": status, "submittedAt": at,
                "artifacts": [{"file": f} for f in files]}

    def test_waits_until_terminal(self):
        app = "Codename One Instant"
        pages = [[], [self.b("n", app, "queued")], [self.b("n", app, "in-progress")],
                 [self.b("n", app, "success")]]
        self.assertEqual("n", self.run_await(pages, False)["id"])

    def test_builds_that_existed_before_are_never_ours(self):
        app = "Codename One Instant"
        pages = [[self.b("old", app, "success", 5)],
                 [self.b("old", app, "success", 5), self.b("new", app, "failed", 9)]]
        got = self.run_await(pages, False, known={"old"})
        self.assertEqual("new", got["id"])
        self.assertEqual("failed", got["status"])

    def test_other_apps_on_the_account_are_ignored(self):
        pages = [[self.b("x", "Some Customer App", "success"),
                  self.b("y", "App Store upload: Some Customer App", "success")],
                 [self.b("x", "Some Customer App", "success"),
                  self.b("me", "Codename One Instant", "success")]]
        self.assertEqual("me", self.run_await(pages, False)["id"])

    def test_upload_and_archive_are_told_apart(self):
        page = [self.b("arch", "Codename One Instant", "success", 1),
                self.b("up", "App Store upload: Codename One Instant", "in-progress", 2)]
        done = [page[0], self.b("up", "App Store upload: Codename One Instant", "success", 2,
                                ("__submission_ok__",))]
        self.assertEqual("arch", self.run_await([page], False)["id"])
        self.assertEqual("up", self.run_await([page, done], True)["id"])

    def test_a_build_listed_without_a_name_is_still_ours(self):
        # The console listed the 7.0.289 retry with an empty name for its whole
        # life (a564aae2, 2026-12-11), and filtering on the name alone waited
        # the full 90 minutes for a build that was right there.
        nameless = dict(self.b("me", "", "success"), platform="ios")
        android = dict(self.b("droid", "", "success", 9), platform="android")
        self.assertEqual("me", self.run_await([[nameless, android]], False)["id"])

    def test_nothing_ever_submitted_fails_with_a_reason(self):
        with self.assertRaises(rt.ReleaseFailure) as ctx:
            self.run_await([[]], False, timeout=120)
        self.assertIn("no iOS build", str(ctx.exception))

    def test_a_build_that_never_finishes_times_out(self):
        pages = [[self.b("n", "Codename One Instant", "in-progress")]]
        with self.assertRaises(rt.ReleaseFailure) as ctx:
            self.run_await(pages, False, timeout=120)
        self.assertIn("still 'in-progress'", str(ctx.exception))


class SubmissionTest(unittest.TestCase):
    """submit_to_testflight / await_submission against scripted console replies."""

    def setUp(self):
        self.clock = FakeClock()
        self.sent = []
        self.replies = []
        self.saved = (rt.cloud.fetch, rt.time.time, rt.time.sleep)

        def fetch(_opener, url, data=None, headers=None):
            self.sent.append((url, data))
            status, body = self.replies[min(len(self.sent), len(self.replies)) - 1]
            return status, json.dumps(body).encode(), {}, url

        rt.cloud.fetch, rt.time.time, rt.time.sleep = fetch, self.clock.time, self.clock.sleep

    def tearDown(self):
        rt.cloud.fetch, rt.time.time, rt.time.sleep = self.saved

    def test_submit_asks_for_a_testflight_upload_of_that_build(self):
        self.replies = [(202, {"id": "sub1", "status": "pending"})]
        self.assertEqual("sub1", rt.submit_to_testflight(None, "https://x", "b42"))
        url, data = self.sent[0]
        self.assertTrue(url.endswith("/api/v2/console/builds/b42/submit"))
        body = json.loads(data)
        self.assertEqual(("APPLE", "BETA", "ios"),
                         (body["store"], body["destination"], body["applePlatform"]))

    def test_a_refused_submit_fails_with_the_status(self):
        self.replies = [(403, {"error": "tier"})]
        with self.assertRaises(rt.ReleaseFailure) as ctx:
            rt.submit_to_testflight(None, "https://x", "b42")
        self.assertIn("HTTP 403", str(ctx.exception))

    def test_waits_while_pending(self):
        other = {"id": "old", "status": "submitted"}
        self.replies = [(200, {"submissions": [{"id": "s", "status": "pending"}, other]}),
                        (200, {"submissions": [{"id": "s", "status": "submitted"}, other]})]
        self.assertEqual("submitted", rt.await_submission(None, "https://x", "s", 600)["status"])

    def test_an_error_is_returned_for_the_caller_to_report(self):
        self.replies = [(200, {"submissions": [{"id": "s", "status": "error",
                                                "errorMessage": "ITMS-90683"}]})]
        self.assertEqual("error", rt.await_submission(None, "https://x", "s", 600)["status"])

    def test_pending_forever_times_out(self):
        self.replies = [(200, {"submissions": [{"id": "s", "status": "pending"}]})]
        with self.assertRaises(rt.ReleaseFailure) as ctx:
            rt.await_submission(None, "https://x", "s", 120)
        self.assertIn("still 'pending'", str(ctx.exception))


class EnvironmentTest(unittest.TestCase):
    def test_signing_secrets_never_reach_maven(self):
        for name in ("CN1_INSTANT_EMAIL", "CN1_INSTANT_PASSWORD", "CN1_INSTANT_IOS_P12_BASE64",
                     "CN1_INSTANT_IOS_P12_PASSWORD", "CN1_INSTANT_IOS_PROVISION_BASE64"):
            self.assertIn(name, rt.cloud.SENSITIVE_ENV)
        import os
        saved = dict(os.environ)
        try:
            os.environ["CN1_INSTANT_IOS_P12_PASSWORD"] = "secret"
            self.assertNotIn("CN1_INSTANT_IOS_P12_PASSWORD", rt.cloud.child_environment())
        finally:
            os.environ.clear()
            os.environ.update(saved)

    def test_missing_secret_names_the_variable(self):
        import os
        saved = os.environ.pop("CN1_INSTANT_EMAIL", None)
        try:
            with self.assertRaises(rt.ReleaseFailure) as ctx:
                rt.require("CN1_INSTANT_EMAIL")
            self.assertIn("CN1_INSTANT_EMAIL", str(ctx.exception))
        finally:
            if saved is not None:
                os.environ["CN1_INSTANT_EMAIL"] = saved


if __name__ == "__main__":
    unittest.main()
