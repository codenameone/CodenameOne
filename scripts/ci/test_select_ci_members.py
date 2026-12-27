#!/usr/bin/env python3
"""Unit tests for select-ci-members.py (run by check-workflows.yml)."""
import importlib.util
import json
import os
import re
import subprocess
import sys
import tempfile
import textwrap
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("sel", os.path.join(HERE, "select-ci-members.py"))
sel = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sel)
MEMBERS = json.loads(sel.MEMBERS.read_text())


class SelectTest(unittest.TestCase):
    def test_globs(self):
        self.assertTrue(sel.matches(["CodenameOne/src/**"], ["CodenameOne/src/a/b.java"]))
        self.assertFalse(sel.matches(["scripts/*.sh"], ["scripts/a/b.sh"]))
        self.assertTrue(sel.matches(["scripts/*.sh"], ["scripts/b.sh"]))
        self.assertTrue(sel.matches(["**/*.md"], ["README.md"]))

    def test_last_match_wins(self):
        pats = ["CodenameOne/src/**", "!CodenameOne/src/**/*.md"]
        self.assertFalse(sel.matches(pats, ["CodenameOne/src/a/x.md"]))
        self.assertTrue(sel.matches(pats, ["CodenameOne/src/a/x.md", "CodenameOne/src/a/x.java"]))

    def test_member_filters(self):
        r = sel.select(MEMBERS, "pull_request", ["Ports/iOSPort/src/a.java"])
        self.assertTrue(r["scripts-ios"])
        self.assertFalse(r["scripts-android"])
        # No paths at all (blog-prose) runs on every pull request.
        self.assertTrue(sel.select(MEMBERS, "pull_request", ["README.md"])["blog-prose"])
        # developer-guide-docs never had a push trigger.
        self.assertFalse(sel.select(MEMBERS, "push", ["docs/developer-guide/a.adoc"])["developer-guide-docs"])

    def test_unknown_or_self_runs_everything(self):
        for files in (None, [".github/workflows/ci.yml"], ["scripts/ci/select-ci-members.py"]):
            self.assertTrue(all(sel.select(MEMBERS, "pull_request", files).values()), files)
        self.assertTrue(all(sel.select(MEMBERS, "workflow_dispatch", ["README.md"]).values()))

    def test_every_member_is_called_by_ci(self):
        root = sel.ROOT
        ci = (root / ".github/workflows/ci.yml").read_text()
        for m in MEMBERS:
            self.assertIn("uses: ./.github/workflows/%s.yml" % m, ci)
            wf = (root / (".github/workflows/%s.yml" % m)).read_text()
            self.assertIn("workflow_call:", wf, m)
            self.assertNotIn("\n  pull_request:", wf, m)

    def test_syndication_bookkeeping_does_not_restart_master(self):
        # Each of these cancels its own master run in progress when a push starts it.
        ignored = ("    paths-ignore:\n"
                   "      - 'scripts/website/syndication-state.json'\n"
                   "      - 'scripts/website/syndication-queue.json'\n")
        for name in ("ci", "codeql", "publish-master-snapshot"):
            wf = (sel.ROOT / (".github/workflows/%s.yml" % name)).read_text()
            push = wf.split("\n  push:\n", 1)[1].split("\nconcurrency:", 1)[0]
            self.assertIn(ignored, push, name)
            # On the push trigger alone: a pull request is judged whatever it touches.
            self.assertEqual(1, wf.count("paths-ignore:"), name)

    def test_client_samples_are_dealt_over_the_shards_once_each(self):
        # Runs samples.yml's own selection script, as the nightly does.
        wf = (sel.ROOT / ".github/workflows/samples.yml").read_text()
        script = textwrap.dedent(wf.split("python3 - <<'EOF'\n", 1)[1].split("\n        EOF\n", 1)[0])
        env = dict(os.environ, EVENT="schedule", BASE="")
        for name in ("PATHS", "KINDS"):
            env[name] = re.search(r"^        %s: '(.*)'$" % name, wf, re.M).group(1)
        with tempfile.TemporaryDirectory() as tmp:
            env["GITHUB_OUTPUT"] = os.path.join(tmp, "out")
            subprocess.check_output([sys.executable, "-c", script], env=env)
            with open(env["GITHUB_OUTPUT"]) as f:
                out = dict(line.rstrip("\n").split("=", 1) for line in f)
        shards = json.loads(out["client-e2e-shards"])
        dealt = [s for shard in shards for s in shard["samples"].split()]
        self.assertEqual(["a", "b"], [shard["shard"] for shard in shards])
        self.assertEqual(sorted(json.loads(env["KINDS"])["client-e2e"]), sorted(dealt))
        # A step that asked `select` instead of its own shard would run in both.
        job = wf.split("\n  client-e2e:\n", 1)[1].split("\n  web:\n", 1)[0]
        self.assertNotIn("needs.select.outputs.samples", job)
        self.assertEqual(sorted(dealt), sorted(set(re.findall(r"contains\(matrix\.samples, ' (\S+) '\)", job))))


if __name__ == "__main__":
    unittest.main()
