#!/usr/bin/env python3
"""Unit tests for claude-pre-push-hook.py (run by check-workflows.yml).

The hook must see every ordinary way an agent pushes, and must NOT fire on
commands that merely mention pushing: a hook that blocks `git commit -m "push
fix"` or a heredoc'd script gets switched off, and then it guards nothing.
"""
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
HOOK = os.path.join(HERE, "claude-pre-push-hook.py")
spec = importlib.util.spec_from_file_location("hook", HOOK)
hook = importlib.util.module_from_spec(spec)
spec.loader.exec_module(hook)

PUSHES = [
    "git push", "git push origin HEAD", "git push -u origin topic", "git -C . push",
    "/usr/bin/git push", "git -c a=b push --force-with-lease origin HEAD",
    'bash -c "git push"', "(git push)", "echo $(git push)", "env git push",
    "command git push", "time git push", "git push -o ci.skip origin",
    "gh pr create --fill", 'gh pr create --title x --body "$(cat body.md)"',
    "bash -c 'echo $(git push)'", 'echo "it\'s $(git push)"', "echo '$x' \"$(git push)\"",
    'out=$(git push 2>&1); echo "$out"', 'out="$(git push origin HEAD)"', "out=`git push`", 'echo "$(git push)"', 'cd "$UNSET_DIR" && git push', "cat <<EOF\nhi\nEOF\ngit push",
    "for b in a; do git push origin $b; done", "if true; then git push; fi",
    "echo a#b; git push", "sudo -u bob git push", "nice -n 5 git push", 'git -C "dir with space" push', "git  --no-pager push",
]
NOT_PUSHES = [
    "git status", 'git commit -m "push it"', "git log --grep push",
    "scripts/pre-push-gates.sh > log 2>&1",
    'git commit -qam "Pre-push gate: a, b" && scripts/pre-push-gates.sh; echo $?',
    "python3 - <<'EOF'\ns = '''unterminated\nprint('git push origin x')\nEOF\necho ok",
    "git commit -F - <<'EOF'\nfix: git push is gated now\nEOF",
    "printf '%s\\n' '$(git push)'", 'echo "\\$(git push)"', "echo '`git push`'", 'echo \\`git push\\`',
    "git push --dry-run", "git push origin --delete topic",
]


def run_hook(command, cwd):
    data = json.dumps({"tool_name": "Bash", "tool_input": {"command": command}, "cwd": cwd})
    return subprocess.run([sys.executable, HOOK], input=data, capture_output=True, text=True).returncode


def git(cwd, *args):
    return subprocess.check_output(("git", "-C", cwd) + args, text=True).strip()


class ParseTest(unittest.TestCase):
    def test_pushes_are_seen(self):
        for command in PUSHES:
            self.assertTrue(list(hook.pushes(command, HERE)), command)

    def test_mentions_are_not_pushes(self):
        for command in NOT_PUSHES:
            found = list(hook.pushes(command, HERE)) if hook.LOOSE_PUSH.search(hook.strip_heredocs(command)) else []
            self.assertFalse(found, command)


class StampTest(unittest.TestCase):
    """End to end in a scratch repository that looks like a checkout."""

    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.repo = self.tmp.name
        git(self.repo, "init", "-q", "-b", "topic")
        os.makedirs(os.path.join(self.repo, "scripts"))
        open(os.path.join(self.repo, hook.GATE), "w").close()
        git(self.repo, "add", "-A")
        git(self.repo, "-c", "user.email=t@t", "-c", "user.name=t", "-c", "commit.gpgsign=false",
            "commit", "-qm", "x")
        self.sha = git(self.repo, "rev-parse", "HEAD")
        self.stamp = os.path.join(self.repo, ".git", hook.STAMP)

    def tearDown(self):
        self.tmp.cleanup()

    def record(self, line):
        with open(self.stamp, "a") as handle:
            handle.write(line + "\n")

    def test_blocks_without_a_pass(self):
        self.assertEqual(2, run_hook("git push origin topic", self.repo))

    def test_allows_a_recorded_pass(self):
        self.record(self.sha + " quick 0")
        self.assertEqual(0, run_hook("git push -u origin topic", self.repo))

    def test_shell_expanded_refspec_checks_head(self):
        self.assertEqual(2, run_hook("git push origin $b", self.repo))

    def test_java_needs_full(self):
        self.record(self.sha + " quick 1")
        self.assertEqual(2, run_hook("git push", self.repo))
        self.record(self.sha + " full 1")
        self.assertEqual(0, run_hook("git push", self.repo))

    def test_other_repositories_are_not_judged(self):
        with tempfile.TemporaryDirectory() as other:
            git(other, "init", "-q")
            self.assertEqual(0, run_hook("cd %s && git push" % other, self.repo))

    def test_a_commit_in_the_same_command(self):
        self.record(self.sha + " quick 0")
        self.assertEqual(0, run_hook("git fetch origin master && git branch -a && git push", self.repo))
        for first in ("gh pr checkout 5", "git symbolic-ref HEAD refs/heads/other", "git branch -f topic HEAD", "git fetch . HEAD:topic", "git update-ref refs/heads/topic HEAD", "git commit -qam x", "git checkout other", "git -c a=b merge x", "bash -c 'git commit -m x'"):
            for push in ("git push", "git push origin topic", "gh pr create --fill"):
                self.assertEqual(2, run_hook(first + " && " + push, self.repo), first)
            self.assertEqual(0, run_hook("git push; " + first, self.repo), first)
            self.assertEqual(0, run_hook(first + "; git push origin :old", self.repo), first)
        for inner in ('"$(git push origin topic 2>&1)"', "$(git push origin topic)"):  # which runs first
            self.assertEqual(0, run_hook("git commit --allow-empty -m " + inner, self.repo), inner)
        self.assertEqual(0, run_hook("git status && git log -1 && git push", self.repo))
        with tempfile.TemporaryDirectory() as other:
            git(other, "init", "-q")
            self.assertEqual(0, run_hook("git -C %s commit -m x; git push" % other, self.repo))

    def test_garbage_input_is_allowed(self):
        result = subprocess.run([sys.executable, HOOK], input="not json", capture_output=True, text=True)
        self.assertEqual(0, result.returncode)


if __name__ == "__main__":
    unittest.main()
