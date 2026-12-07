"""Offline checks of release-testflight.py: python3 -m unittest discover -s scripts/cn1-device-runtime/store"""
import importlib.util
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
        values = rt.release_settings("7.0.290", 2, "/c.p12", "pw", "/p.mobileprovision")
        out = rt.stamp(rt.SETTINGS.read_text(encoding="utf-8"), values)
        for key, value in values.items():
            self.assertEqual(1, out.count("\n" + key + "="), key)
            self.assertIn("\n%s=%s\n" % (key, value), out)

    def test_release_versions_only(self):
        self.assertTrue(rt.VERSION.match("7.0.290"))
        for bad in ("7.0.290-SNAPSHOT", "v7.0.290", "7.0", "1.0.0.1"):
            self.assertFalse(rt.VERSION.match(bad), bad)

    def test_upload_builds_are_told_apart(self):
        self.assertTrue(rt.is_upload({"name": "App Store upload: Codename One Instant"}))
        self.assertFalse(rt.is_upload({"name": "Codename One Instant"}))


if __name__ == "__main__":
    unittest.main()
